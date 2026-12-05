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
import ru.kiiy.telegramtv.data.LibraryStore
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.ConcurrentHashMap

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
    data class PlayRequest(val video: VideoCard, val positionMs: Long)
    private val _playRequest = MutableStateFlow<PlayRequest?>(null)
    val playRequest: StateFlow<PlayRequest?> = _playRequest.asStateFlow()
    private var requestedFileId: Int? = null
    private val chats = linkedMapOf<Long, String>()
    private data class HistoryCursor(
        var oldestMessageId: Long = 0L,
        var hasMore: Boolean = true,
        var loading: Boolean = false,
    )
    private val historyCursors = mutableMapOf<Long, HistoryCursor>()
    private var syncGeneration = 0
    private var client: Client? = null
    private val library = LibraryStore(context)
    private data class PendingRange(val offset: Long, val limit: Int, val latch: CountDownLatch, var result: DownloadedRange? = null)
    private val pendingRanges = ConcurrentHashMap<Int, PendingRange>()
    private val thumbnailRequests = ConcurrentHashMap.newKeySet<Int>()
    private val thumbnailQueue = ArrayDeque<Int>()
    private var activeThumbnailId: Int? = null
    private var streamingActive = false
    private val thumbnailMonitor = Object()
    private val _thumbnailPaths = MutableStateFlow<Map<Int, String>>(emptyMap())
    val thumbnailPaths: StateFlow<Map<Int, String>> = _thumbnailPaths.asStateFlow()

    init {
        _videos.value = library.loadVideos()
    }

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
            is TdApi.UpdateFile -> {
                val local = update.file.local
                val localSize = local.path.takeIf { it.isNotBlank() }?.let { File(it).length() } ?: 0L
                if (update.file.id == requestedFileId) {
                    Log.i("TgVideoTv", "stream: update file=${update.file.id} size=${update.file.size} path=${local.path} localSize=$localSize prefix=${local.downloadedPrefixSize} completed=${local.isDownloadingCompleted}")
                }
                if (update.file.id == activeThumbnailId && local.path.isNotBlank() && localSize > 0) {
                    _thumbnailPaths.value = _thumbnailPaths.value + (update.file.id to local.path)
                    if (local.isDownloadingCompleted) finishThumbnail(update.file.id)
                }
                pendingRanges[update.file.id]?.let { pending ->
                    val ready = local.path.isNotBlank() && (local.isDownloadingCompleted || local.downloadedPrefixSize >= pending.offset + pending.limit || localSize >= pending.offset + pending.limit)
                    if (ready) {
                        pending.result = DownloadedRange(local.path, update.file.size.toLong())
                        pending.latch.countDown()
                        pendingRanges.remove(update.file.id, pending)
                    }
                }
            }
            is TdApi.UpdateChatPosition -> {
                val list = update.position.list as? TdApi.ChatListFolder
                if (list?.chatFolderId == _selectedFolderId.value) loadChat(update.chatId, syncGeneration, resetHistory = false)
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
                if (_selectedFolderId.value == null && folder.title.trim().equals("тв", ignoreCase = true)) selectFolder(folder)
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
                if (_selectedFolderId.value == null && folder.title.trim().equals("тв", ignoreCase = true)) selectFolder(folder)
            }
            if (result is TdApi.Error) Log.w("TelegramVideoTv", "Configured folder link: ${result.code} ${result.message}")
        }, { error -> Log.w("TelegramVideoTv", "Configured folder transport", error) })
    }
    fun refresh() { _selectedFolderId.value?.let(::syncFolder) }

    /** Loads the next page for every chat currently in the selected folder. */
    fun loadMoreAll() {
        chats.forEach { (chatId, title) -> loadHistoryPage(chatId, title, reset = false, syncGeneration) }
    }

    /** Loads the next page only for one visible channel shelf. */
    fun loadMoreChannel(channel: String) {
        chats.filterValues { it == channel }.forEach { (chatId, title) ->
            loadHistoryPage(chatId, title, reset = false, syncGeneration)
        }
    }
    fun loadThumbnail(fileId: Int) {
        if (fileId <= 0 || client == null || _thumbnailPaths.value.containsKey(fileId) || !thumbnailRequests.add(fileId)) return
        client?.send(TdApi.GetFile(fileId), { result ->
            val file = result as? TdApi.File
            val path = file?.local?.path.orEmpty()
            if (path.isNotBlank() && File(path).length() > 0) {
                publishThumbnail(fileId, path)
                thumbnailRequests.remove(fileId)
            } else {
                synchronized(thumbnailQueue) {
                    thumbnailQueue.addLast(fileId)
                    startNextThumbnailLocked()
                }
            }
        }, { thumbnailRequests.remove(fileId) })
    }

    private fun publishThumbnail(fileId: Int, path: String) {
        _thumbnailPaths.value = _thumbnailPaths.value + (fileId to path)
    }

    private fun startNextThumbnailLocked() {
        if (activeThumbnailId != null || streamingActive) return
        val next = thumbnailQueue.removeFirstOrNull() ?: return
        activeThumbnailId = next
        client?.send(TdApi.DownloadFile(next, 1, 0, 512 * 1024, false), { result ->
            if (result is TdApi.File && result.local.path.isNotBlank() && File(result.local.path).length() > 0) {
                publishThumbnail(next, result.local.path)
                if (result.local.isDownloadingCompleted) finishThumbnail(next)
            }
        }, { finishThumbnail(next) })
    }

    private fun finishThumbnail(fileId: Int) {
        synchronized(thumbnailQueue) {
            if (activeThumbnailId != fileId) return
            thumbnailRequests.remove(fileId)
            activeThumbnailId = null
            synchronized(thumbnailMonitor) { thumbnailMonitor.notifyAll() }
            startNextThumbnailLocked()
        }
    }
    private fun syncFolder(folderId: Int) {
        _diagnostic.value = "Синхронизация папки…"
        Log.i("TgVideoTv", "sync: start folder=$folderId")
        chats.clear()
        historyCursors.clear()
        syncGeneration += 1
        val generation = syncGeneration
        client?.send(TdApi.GetChatFolder(folderId), { result ->
            if (result is TdApi.ChatFolder) {
                val ids = (result.pinnedChatIds.asList() + result.includedChatIds.asList()).distinct()
                Log.i("TgVideoTv", "sync: folder=$folderId explicitChats=${ids.size}")
                _diagnostic.value = "В папке найдено чатов: ${ids.size}"
                ids.forEach { loadChat(it, generation, resetHistory = true) }
                // Dynamic folders (for example "all channels") populate via UpdateNewChat after LoadChats.
                client?.send(TdApi.LoadChats(TdApi.ChatListFolder(folderId), 100), null)
            }
        }, { error -> _login.value = LoginState.Error(error.message ?: "Не удалось загрузить папку") })
    }
    private fun onChat(chat: TdApi.Chat) {
        val folderId = _selectedFolderId.value ?: return
        val isInFolder = chat.positions.any { it.list is TdApi.ChatListFolder && (it.list as TdApi.ChatListFolder).chatFolderId == folderId }
        if (isInFolder) loadChat(chat.id, syncGeneration, chat, resetHistory = false)
    }
    private fun loadChat(chatId: Long, generation: Int, known: TdApi.Chat? = null, resetHistory: Boolean) {
        if (known != null) {
            chats[chatId] = known.title
            loadHistoryPage(chatId, known.title, resetHistory, generation)
            return
        }
        client?.send(TdApi.GetChat(chatId), { result ->
            if (result is TdApi.Chat) {
                chats[chatId] = result.title
                loadHistoryPage(chatId, result.title, resetHistory, generation)
            }
        }, null)
    }

    private fun loadHistoryPage(chatId: Long, title: String, reset: Boolean, generation: Int) {
        val cursor = synchronized(historyCursors) {
            val value = historyCursors.getOrPut(chatId) { HistoryCursor() }
            if (reset) {
                value.oldestMessageId = 0L
                value.hasMore = true
                value.loading = false
            }
            if (generation != syncGeneration || value.loading || !value.hasMore) return
            value.loading = true
            value
        }
        val fromMessageId = cursor.oldestMessageId
        client?.send(TdApi.GetChatHistory(chatId, fromMessageId, 0, 50, false), { result ->
            if (result is TdApi.Messages) {
                val mapped = result.messages.mapNotNull { message -> videoFrom(message, title)?.also(library::upsert) }
                Log.i("TgVideoTv", "sync: chat=$chatId messages=${result.messages.size} videos=${mapped.size}")
                _diagnostic.value = "Загружено видео: ${_videos.value.size + mapped.size}"
                _videos.value = (_videos.value + mapped)
                    .associateBy { it.chatId to it.messageId }
                    .values
                    .sortedByDescending { it.publishedAt }
                val oldest = result.messages.minOfOrNull { it.id } ?: 0L
                synchronized(historyCursors) {
                    cursor.oldestMessageId = oldest.takeIf { it > 0 } ?: cursor.oldestMessageId
                    cursor.hasMore = result.messages.size >= 50 && oldest > 0
                    cursor.loading = false
                }
            }
        }, { synchronized(historyCursors) { cursor.loading = false } })
    }
    private fun onNewMessage(message: TdApi.Message) { chats[message.chatId]?.let { title -> videoFrom(message, title)?.let { video -> library.upsert(video); _videos.value = (_videos.value.filterNot { it.chatId == video.chatId && it.messageId == video.messageId } + video).sortedByDescending { it.publishedAt } } } }
    private fun videoFrom(message: TdApi.Message, channel: String): VideoCard? {
        val content = message.content as? TdApi.MessageVideo ?: return null
        val video = content.video
        val saved = library.progress(message.chatId, message.id)
        Log.i("TgVideoTv", "video: chat=${message.chatId} message=${message.id} videoFile=${video.video.id} thumbnailFile=${video.thumbnail?.file?.id}")
        return VideoCard(message.chatId, message.id, channel, ru.kiiy.telegramtv.data.VideoTitleFormatter.title(content.caption.text, null, null, video.fileName, channel, message.date.toString()), message.date.toLong() * 1000, video.duration, video.video.id, saved?.positionMs ?: 0L, saved?.completed ?: false, video.thumbnail?.file?.id)
    }
    fun play(video: VideoCard) {
        // Do not pre-download media here. The Media3 DataSource owns the current range;
        // this keeps a single TDLib download owner and prevents duplicate native requests.
        synchronized(thumbnailQueue) {
            streamingActive = true
            thumbnailQueue.clear()
            activeThumbnailId?.let { activeId ->
                client?.send(TdApi.CancelDownloadFile(activeId, false), null, null)
                thumbnailRequests.remove(activeId)
                activeThumbnailId = null
            }
            synchronized(thumbnailMonitor) { thumbnailMonitor.notifyAll() }
        }
        requestedFileId = video.fileId
        _diagnostic.value = "Подготавливаем поток…"
        _playRequest.value = PlayRequest(video, library.progress(video.chatId, video.messageId)?.positionMs ?: video.progressMs)
    }
    /** Blocks only the Media3 loader thread until TDLib has written this byte window. */
    data class DownloadedRange(val path: String, val size: Long)
    @Synchronized fun downloadRange(fileId: Int, offset: Long, limit: Int): DownloadedRange? {
        synchronized(thumbnailMonitor) {
            val deadline = System.currentTimeMillis() + 10_000L
            while (activeThumbnailId != null && System.currentTimeMillis() < deadline) {
                thumbnailMonitor.wait(250L)
            }
        }
        val pending = PendingRange(offset, limit, CountDownLatch(1))
        pendingRanges[fileId] = pending
        Log.i("TgVideoTv", "stream: request file=$fileId offset=$offset limit=$limit")
        client?.send(TdApi.GetFile(fileId), { result ->
            if (result is TdApi.File) {
                Log.i("TgVideoTv", "stream: get file=${result.id} size=${result.size} path=${result.local.path} localSize=${result.local.path.takeIf { it.isNotBlank() }?.let { File(it).length() } ?: 0L} prefix=${result.local.downloadedPrefixSize}")
            }
        }, null)
        client?.send(TdApi.DownloadFile(fileId, 32, offset, limit.toLong(), false), { result ->
            if (result is TdApi.File) {
                val local = result.local
                val localSize = local.path.takeIf { it.isNotBlank() }?.let { File(it).length() } ?: 0L
                Log.i("TgVideoTv", "stream: file=${result.id} size=${result.size} path=${local.path} localSize=$localSize prefix=${local.downloadedPrefixSize}")
                if (local.path.isNotBlank() && (local.isDownloadingCompleted || local.downloadedPrefixSize >= offset + limit || localSize >= offset + limit)) {
                    pending.result = DownloadedRange(local.path, result.size.toLong())
                    pending.latch.countDown()
                    pendingRanges.remove(fileId, pending)
                }
            }
        }, { pendingRanges.remove(fileId, pending); pending.latch.countDown() })
        pending.latch.await(30, TimeUnit.SECONDS)
        pendingRanges.remove(fileId, pending)
        return pending.result
    }
    fun saveProgress(video: VideoCard, positionMs: Long, durationMs: Long) {
        val completed = durationMs > 0 && positionMs >= (durationMs * 95 / 100)
        library.saveProgress(video, positionMs, completed)
        _videos.value = _videos.value.map { if (it.chatId == video.chatId && it.messageId == video.messageId) it.copy(progressMs = positionMs, completed = completed) else it }
    }
    fun closePlayer() {
        requestedFileId = null
        streamingActive = false
        _playRequest.value = null
    }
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
    fun close() { client?.send(TdApi.Close(), null); client = null; library.close() }
}
