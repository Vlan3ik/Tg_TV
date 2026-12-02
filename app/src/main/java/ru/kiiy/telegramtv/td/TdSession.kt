package ru.kiiy.telegramtv.td

import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import ru.kiiy.telegramtv.BuildConfig
import ru.kiiy.telegramtv.data.VideoCard
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

sealed interface LoginState {
    data object Starting : LoginState
    data object Waiting : LoginState
    data class Qr(val link: String) : LoginState
    data class Password(val hint: String, val error: String? = null) : LoginState
    data object Ready : LoginState
    data class Error(val message: String) : LoginState
}

/** Owns one real TDLib client. It never logs phone numbers, QR links or credentials. */
class TdSession(private val context: Context) {
    private val _login = MutableStateFlow<LoginState>(LoginState.Starting)
    val login: StateFlow<LoginState> = _login
    data class Folder(val id: Int, val title: String)
    private val _folders = MutableStateFlow<List<Folder>>(emptyList())
    val folders: StateFlow<List<Folder>> = _folders.asStateFlow()
    private val preferences = context.getSharedPreferences("library", Context.MODE_PRIVATE)
    private val _selectedFolderId = MutableStateFlow(preferences.getInt("folder_id", -1).takeIf { it >= 0 })
    val selectedFolderId: StateFlow<Int?> = _selectedFolderId.asStateFlow()
    private val _videos = MutableStateFlow<List<VideoCard>>(emptyList())
    val videos: StateFlow<List<VideoCard>> = _videos.asStateFlow()
    private val _diagnostic = MutableStateFlow("Подключение к Telegram…")
    val diagnostic: StateFlow<String> = _diagnostic.asStateFlow()
    private val _playPath = MutableStateFlow<String?>(null)
    val playPath: StateFlow<String?> = _playPath.asStateFlow()
    private var requestedFileId: Int? = null
    private val chats = linkedMapOf<Long, String>()
    private var client: Client? = null

    fun start() {
        if (client != null) return
        if (BuildConfig.TG_API_ID == 0 || BuildConfig.TG_API_HASH.isBlank()) {
            _login.value = LoginState.Error("Добавь TG_API_ID и TG_API_HASH в local.properties и пересобери APK")
            return
        }
        val base = File(context.filesDir, "tdlib").apply { mkdirs() }
        client = Client.create({ update -> onUpdate(update) }, { error -> _login.value = LoginState.Error(error.message ?: "Ошибка TDLib") }, { })
        // tdlib-android exposes these as constructor arguments, not TdlibParameters.
        // Keep all device fields real and stable: Telegram uses them for session metadata.
        send(TdApi.SetTdlibParameters(
            false,
            File(base, "database").absolutePath,
            File(base, "files").absolutePath,
            ByteArray(0),
            true, true, true, false,
            BuildConfig.TG_API_ID,
            BuildConfig.TG_API_HASH,
            "ru",
            "Android TV (${Build.MANUFACTURER} ${Build.MODEL})",
            "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            BuildConfig.VERSION_NAME,
        ))
        client?.send(TdApi.GetAuthorizationState(), { result ->
            if (result is TdApi.AuthorizationState) handleAuthorization(result)
            if (result is TdApi.Error) _login.value = LoginState.Error(result.message)
        }, { error -> _login.value = LoginState.Error(error.message ?: "Ошибка TDLib") })
    }

    private fun onUpdate(update: TdApi.Object) {
        when (update) {
            is TdApi.UpdateAuthorizationState -> handleAuthorization(update.authorizationState)
            is TdApi.UpdateChatFolders -> _folders.value = update.chatFolders.map {
                Folder(it.id, it.name.text.text)
            }
            is TdApi.UpdateNewChat -> onChat(update.chat)
            is TdApi.UpdateNewMessage -> onNewMessage(update.message)
            is TdApi.UpdateFile -> if (update.file.id == requestedFileId && update.file.local.isDownloadingCompleted) _playPath.value = update.file.local.path
            is TdApi.UpdateChatPosition -> {
                val list = update.position.list as? TdApi.ChatListFolder
                if (list?.chatFolderId == _selectedFolderId.value) loadChat(update.chatId)
            }
        }
    }

    private fun handleAuthorization(state: TdApi.AuthorizationState) = when (state) {
        is TdApi.AuthorizationStateWaitTdlibParameters -> Unit
        is TdApi.AuthorizationStateWaitPhoneNumber -> send(TdApi.RequestQrCodeAuthentication())
        is TdApi.AuthorizationStateWaitOtherDeviceConfirmation -> _login.value = LoginState.Qr(state.link)
        is TdApi.AuthorizationStateReady -> {
            _diagnostic.value = "Сессия Telegram готова. Получаем папки…"
            Log.i("TgVideoTv", "auth=ready; selectedFolder=${_selectedFolderId.value}")
            _login.value = LoginState.Ready
            discoverFolders()
            _selectedFolderId.value?.let(::syncFolder) ?: discoverConfiguredFolder()
        }
        is TdApi.AuthorizationStateWaitPassword -> _login.value = LoginState.Password(state.passwordHint)
        else -> Unit
    }

    private fun send(request: TdApi.Function<*>) { client?.send(request, { result -> if (result is TdApi.Error) _login.value = LoginState.Error(result.message) }, { error -> _login.value = LoginState.Error(error.message ?: "Ошибка TDLib") }) }
    fun selectFolder(folder: Folder) {
        preferences.edit().putInt("folder_id", folder.id).apply()
        _selectedFolderId.value = folder.id
        syncFolder(folder.id)
    }
    private fun discoverFolders() {
        Log.i("TgVideoTv", "folder-discovery: probing account folders")
        // TDLib normally sends UpdateChatFolders, but some TV/old-session combinations don't.
        // Folder ids are positive, compact account-local ids; probing is read-only and bounded.
        (1..100).forEach { id -> client?.send(TdApi.GetChatFolder(id), { result ->
            if (result is TdApi.ChatFolder) {
                val folder = Folder(id, result.name.text.text)
                _diagnostic.value = "Найдена папка: ${folder.title}"
                Log.i("TgVideoTv", "folder-discovery: id=$id title=${folder.title.take(48)}")
                _folders.value = (_folders.value.filterNot { it.id == id } + folder).sortedBy { it.id }
                if (folder.title.trim().equals("тв", ignoreCase = true)) selectFolder(folder)
            }
            if (result is TdApi.Error && result.code != 400) Log.w("TelegramVideoTv", "Folder $id: ${result.message}")
        }, null) }
    }
    private fun discoverConfiguredFolder() {
        val inviteLink = BuildConfig.TG_FOLDER_INVITE_LINK
        if (inviteLink.isBlank()) { _diagnostic.value = "Нет ссылки на папку в локальной конфигурации"; Log.w("TgVideoTv", "configured-folder: link is absent"); return }
        _diagnostic.value = "Проверяем настроенную папку…"
        Log.i("TgVideoTv", "configured-folder: checking configured invite link")
        client?.send(TdApi.CheckChatFolderInviteLink(inviteLink), { result ->
            if (result is TdApi.ChatFolderInviteLinkInfo) {
                val info = result.chatFolderInfo
                val folder = Folder(info.id, info.name.text.text)
                _diagnostic.value = "Выбрана папка: ${folder.title}"
                Log.i("TgVideoTv", "configured-folder: resolved id=${folder.id} title=${folder.title.take(48)}")
                _folders.value = (_folders.value.filterNot { it.id == folder.id } + folder).sortedBy { it.id }
                if (folder.title.trim().equals("тв", ignoreCase = true)) selectFolder(folder)
            }
            if (result is TdApi.Error) Log.w("TelegramVideoTv", "Configured folder link: ${result.code} ${result.message}")
        }, { error -> Log.w("TelegramVideoTv", "Configured folder transport", error) })
    }
    fun refresh() { _selectedFolderId.value?.let(::syncFolder) }
    private fun syncFolder(folderId: Int) {
        _diagnostic.value = "Синхронизация папки…"
        Log.i("TgVideoTv", "sync: start folder=$folderId")
        chats.clear(); _videos.value = emptyList()
        client?.send(TdApi.GetChatFolder(folderId), { result ->
            if (result is TdApi.ChatFolder) {
                val ids = (result.pinnedChatIds.asList() + result.includedChatIds.asList()).distinct()
                Log.i("TgVideoTv", "sync: folder=$folderId explicitChats=${ids.size}")
                _diagnostic.value = "В папке найдено чатов: ${ids.size}"
                ids.forEach(::loadChat)
                // Dynamic folders (for example "all channels") populate via UpdateNewChat after LoadChats.
                client?.send(TdApi.LoadChats(TdApi.ChatListFolder(folderId), 100), null)
            }
        }, { error -> _login.value = LoginState.Error(error.message ?: "Не удалось загрузить папку") })
    }
    private fun onChat(chat: TdApi.Chat) {
        val folderId = _selectedFolderId.value ?: return
        val isInFolder = chat.positions.any { it.list is TdApi.ChatListFolder && (it.list as TdApi.ChatListFolder).chatFolderId == folderId }
        if (isInFolder) loadChat(chat.id, chat)
    }
    private fun loadChat(chatId: Long, known: TdApi.Chat? = null) {
        if (known != null) { chats[chatId] = known.title; loadHistory(chatId, known.title); return }
        client?.send(TdApi.GetChat(chatId), { result -> if (result is TdApi.Chat) { chats[chatId] = result.title; loadHistory(chatId, result.title) } }, null)
    }
    private fun loadHistory(chatId: Long, title: String) {
        client?.send(TdApi.GetChatHistory(chatId, 0, 0, 60, false), { result ->
            if (result is TdApi.Messages) {
                val mapped = result.messages.mapNotNull { message -> videoFrom(message, title) }
                Log.i("TgVideoTv", "sync: chat=$chatId messages=${result.messages.size} videos=${mapped.size}")
                _diagnostic.value = "Загружено видео: ${_videos.value.size + mapped.size}"
                _videos.value = (_videos.value.filterNot { it.chatId == chatId } + mapped).sortedByDescending { it.publishedAt }
            }
        }, null)
    }
    private fun onNewMessage(message: TdApi.Message) { chats[message.chatId]?.let { title -> videoFrom(message, title)?.let { video -> _videos.value = (_videos.value.filterNot { it.chatId == video.chatId && it.messageId == video.messageId } + video).sortedByDescending { it.publishedAt } } } }
    private fun videoFrom(message: TdApi.Message, channel: String): VideoCard? {
        val content = message.content as? TdApi.MessageVideo ?: return null
        val video = content.video
        return VideoCard(message.chatId, message.id, channel, ru.kiiy.telegramtv.data.VideoTitleFormatter.title(content.caption.text, null, null, video.fileName, channel, message.date.toString()), message.date.toLong() * 1000, video.duration, video.video.id, thumbnailFileId = video.thumbnail?.file?.id)
    }
    fun play(video: VideoCard) {
        requestedFileId = video.fileId; _diagnostic.value = "Скачиваем видео для воспроизведения…"
        client?.send(TdApi.DownloadFile(video.fileId, 32, 0, 1_048_576, false), { result ->
            if (result is TdApi.File) _playPath.value = video.fileId.toString()
            if (result is TdApi.Error) _diagnostic.value = "Не удалось скачать видео: ${result.message}"
        }, { error -> _diagnostic.value = "Ошибка загрузки: ${error.message}" })
    }
    /** Blocks only the Media3 loader thread until TDLib has written this byte window. */
    fun downloadRange(fileId: Int, offset: Long, limit: Int): String? {
        val latch = CountDownLatch(1); var path: String? = null
        client?.send(TdApi.DownloadFile(fileId, 32, offset, limit.toLong(), true), { result ->
            if (result is TdApi.File) path = result.local.path
            latch.countDown()
        }, { latch.countDown() })
        latch.await(30, TimeUnit.SECONDS)
        return path
    }
    fun closePlayer() { requestedFileId = null; _playPath.value = null }
    fun submitTwoFactorPassword(password: String) {
        if (password.isBlank()) return
        val passwordState = _login.value as? LoginState.Password ?: return
        client?.send(TdApi.CheckAuthenticationPassword(password), { result ->
            if (result is TdApi.Error) {
                // TDLib keeps us in WaitPassword. Do not lose the retry screen.
                _login.value = LoginState.Password(
                    passwordState.hint,
                    if (result.message.contains("PASSWORD_HASH_INVALID")) "Неверный пароль. Проверь раскладку и попробуй ещё раз." else result.message,
                )
            }
        }, { error -> _login.value = LoginState.Password(passwordState.hint, "Не удалось проверить пароль: ${error.message}") })
    }
    fun close() { client?.send(TdApi.Close(), null); client = null }
}
