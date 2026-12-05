package ru.kiiy.telegramtv.td

import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import ru.kiiy.telegramtv.BuildConfig
import ru.kiiy.telegramtv.data.VideoCard
import ru.kiiy.telegramtv.data.LibraryStore
import ru.kiiy.telegramtv.data.AlbumCaptionPart
import ru.kiiy.telegramtv.data.latestAlbumCaption
import ru.kiiy.telegramtv.player.RangeCoverage
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.ConcurrentHashMap
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

sealed interface LoginState {
    data object Starting : LoginState
    data object Waiting : LoginState
    data class Qr(val link: String) : LoginState
    data class Password(val hint: String, val error: String? = null, val submitting: Boolean = false) : LoginState
    data object Ready : LoginState
    data class Error(val message: String) : LoginState
}

sealed interface CatalogState {
    data object Idle : CatalogState
    data object Loading : CatalogState
    data object Ready : CatalogState
    data object Empty : CatalogState
    data class Error(val message: String) : CatalogState
}

/** Owns one real TDLib client. It never logs phone numbers, QR links or credentials. */
class TdSession(private val context: Context) {
    private val _login = MutableStateFlow<LoginState>(LoginState.Starting)
    val login: StateFlow<LoginState> = _login
    data class Folder(val id: Int, val title: String)
    private val _folders = MutableStateFlow<List<Folder>>(emptyList())
    val folders: StateFlow<List<Folder>> = _folders.asStateFlow()
    private val preferences = context.getSharedPreferences("library", Context.MODE_PRIVATE)
    private val activeAccountKey = preferences.getLong("account_id", 0L)
    private val activeDatabaseName = "video-library-$activeAccountKey.db".takeIf { activeAccountKey > 0L && context.getDatabasePath(it).exists() } ?: "video-library.db"
    private val _selectedFolderId = MutableStateFlow(preferences.getInt("folder_id_$activeAccountKey", preferences.getInt("folder_id", -1)).takeIf { it >= 0 })
    val selectedFolderId: StateFlow<Int?> = _selectedFolderId.asStateFlow()
    private val _videos = MutableStateFlow<List<VideoCard>>(emptyList())
    val videos: StateFlow<List<VideoCard>> = _videos.asStateFlow()
    private val _diagnostic = MutableStateFlow("Подключение к Telegram…")
    val diagnostic: StateFlow<String> = _diagnostic.asStateFlow()
    private val _catalogState = MutableStateFlow<CatalogState>(CatalogState.Idle)
    val catalogState: StateFlow<CatalogState> = _catalogState.asStateFlow()
    data class PlayRequest(
        val video: VideoCard,
        val positionMs: Long,
        val queue: List<VideoCard> = listOf(video),
        val index: Int = 0,
    )
    private val _playRequest = MutableStateFlow<PlayRequest?>(null)
    val playRequest: StateFlow<PlayRequest?> = _playRequest.asStateFlow()
    private val _lastPlayedKey = MutableStateFlow<String?>(null)
    val lastPlayedKey: StateFlow<String?> = _lastPlayedKey.asStateFlow()
    private val _openedCollectionKey = MutableStateFlow<String?>(null)
    val openedCollectionKey: StateFlow<String?> = _openedCollectionKey.asStateFlow()
    private val _homeSection = MutableStateFlow(preferences.getString("home_section_$activeAccountKey", preferences.getString("home_section", "home")) ?: "home")
    val homeSection: StateFlow<String> = _homeSection.asStateFlow()
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()
    private val _pinnedChatIds = MutableStateFlow(preferences.getStringSet("pinned_chat_ids_$activeAccountKey", preferences.getStringSet("pinned_chat_ids", emptySet())).orEmpty().mapNotNull { it.toLongOrNull() }.toSet())
    val pinnedChatIds: StateFlow<Set<Long>> = _pinnedChatIds.asStateFlow()
    private val _accountId = MutableStateFlow(activeAccountKey)
    private val _favoriteKeys = MutableStateFlow<Set<String>>(emptySet())
    val favoriteKeys: StateFlow<Set<String>> = _favoriteKeys.asStateFlow()
    private val shelfScrollPositions = ConcurrentHashMap<String, Int>()
    private val shelfFocusKeys = ConcurrentHashMap<String, String>()
    private val _autoAdvance = MutableStateFlow(preferences.getBoolean("auto_advance_$activeAccountKey", preferences.getBoolean("auto_advance", false)))
    val autoAdvance: StateFlow<Boolean> = _autoAdvance.asStateFlow()
    private var requestedFileId: Int? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stateLock = Any()
    private val videoLock = Any()
    private val chats = linkedMapOf<Long, String>()
    private val albumCaptions = mutableMapOf<Pair<Long, Long>, AlbumCaptionPart>()
    private data class HistoryCursor(
        var oldestMessageId: Long = 0L,
        var hasMore: Boolean = true,
        var loading: Boolean = false,
    )
    private val historyCursors = mutableMapOf<Long, HistoryCursor>()
    private var syncGeneration = 0
    private var client: Client? = null
    private val library = LibraryStore(context, activeDatabaseName)
    private data class PendingRange(
        val offset: Long,
        val limit: Int,
        val latch: CountDownLatch,
        @Volatile var result: DownloadedRange? = null,
        @Volatile var cancelled: Boolean = false,
    )
    private val pendingRanges = ConcurrentHashMap<Int, PendingRange>()
    private val thumbnailRequests = ConcurrentHashMap.newKeySet<Int>()
    private val thumbnailQueue = ArrayDeque<Int>()
    @Volatile private var activeThumbnailId: Int? = null
    private var thumbnailGeneration = 0L
    private val invalidThumbnailCounts = ConcurrentHashMap<Int, Int>()
    private var streamingActive = false
    @Volatile private var cacheOptimizationBusy = false
    private var activeStreamFileId: Int? = null
    private val thumbnailMonitor = Object()
    private val _thumbnailPaths = MutableStateFlow<Map<Int, String>>(emptyMap())
    val thumbnailPaths: StateFlow<Map<Int, String>> = _thumbnailPaths.asStateFlow()

    init {
        _favoriteKeys.value = library.loadFavoriteKeys(activeAccountKey)
        loadCachedCatalog(_selectedFolderId.value)
    }

    private fun loadCachedCatalog(folderId: Int?) {
        scope.launch {
            val cached = library.loadVideos(folderId)
            val stillSelected = synchronized(stateLock) { folderId == _selectedFolderId.value }
            if (stillSelected) synchronized(videoLock) {
                if (_videos.value.isEmpty()) mergeVideos(cached, replace = true) else mergeVideos(cached)
            }
            enforceMediaCacheBudget()
        }
    }

    private fun mergeVideos(incoming: List<VideoCard>, replace: Boolean = false) {
        synchronized(videoLock) {
            val base = if (replace) emptyList() else _videos.value
            _videos.value = (base + incoming).associateBy { it.chatId to it.messageId }.values.sortedByDescending { it.publishedAt }
        }
    }

    private fun enforceMediaCacheBudget() {
        synchronized(this) {
            if (streamingActive || cacheOptimizationBusy || client == null) return
            cacheOptimizationBusy = true
        }
        client?.send(
            TdApi.OptimizeStorage(
                512L * 1024L * 1024L, -1, -1, -1,
                arrayOf(TdApi.FileTypeVideo(), TdApi.FileTypeDocument(), TdApi.FileTypeThumbnail()),
                longArrayOf(), longArrayOf(), false, 1000,
            ),
            { result ->
                when (result) {
                    is TdApi.StorageStatistics -> Log.i("TgVideoTv", "media-cache optimize completed: ${result.size} bytes, ${result.count} files removed")
                    is TdApi.Error -> Log.w("TgVideoTv", "media-cache optimize failed: ${result.code} ${result.message}")
                }
                _thumbnailPaths.update { paths -> paths.filterValues { File(it).isFile && File(it).length() > 0L } }
                cacheOptimizationBusy = false
            },
            { error ->
                cacheOptimizationBusy = false
                Log.w("TgVideoTv", "media-cache optimize transport failed", error)
            },
        )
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
            is TdApi.UpdateChatFolders -> {
                val folders = update.chatFolders.map { Folder(it.id, it.name.text.text) }
                _folders.value = folders
                if (_selectedFolderId.value == null) {
                    folders.firstOrNull { it.title.trim().equals("тв", ignoreCase = true) }?.let(::selectFolder)
                }
            }
            is TdApi.UpdateNewChat -> onChat(update.chat)
            is TdApi.UpdateNewMessage -> onNewMessage(update.message)
            is TdApi.UpdateDeleteMessages -> if (update.isPermanent) {
                update.messageIds.forEach { messageId ->
                    library.deleteVideo(update.chatId, messageId)
                    synchronized(videoLock) { _videos.value = _videos.value.filterNot { it.chatId == update.chatId && it.messageId == messageId } }
                }
            }
            is TdApi.UpdateFile -> {
                val local = update.file.local
                val localSize = local.path.takeIf { it.isNotBlank() }?.let { File(it).length() } ?: 0L
                if (update.file.id == requestedFileId) {
                    Log.i("TgVideoTv", "stream: update file=${update.file.id} size=${update.file.size} path=${local.path} localSize=$localSize prefix=${local.downloadedPrefixSize} completed=${local.isDownloadingCompleted}")
                }
                if (_thumbnailPaths.value.containsKey(update.file.id) && (!local.isDownloadingCompleted || localSize <= 0L)) {
                    _thumbnailPaths.update { it - update.file.id }
                }
                if (update.file.id == activeThumbnailId) {
                    if (local.path.isNotBlank() && localSize > 0 && local.isDownloadingCompleted) {
                        publishThumbnail(update.file.id, local.path)
                        finishThumbnail(update.file.id)
                    } else if (!local.isDownloadingActive && !local.isDownloadingCompleted) finishThumbnail(update.file.id)
                }
                pendingRanges[update.file.id]?.let { pending -> completeRangeIfCovered(update.file, pending) }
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
            client?.send(TdApi.GetMe(), { result ->
                val user = result as? TdApi.User ?: return@send
                _accountId.value = user.id
                scope.launch(Dispatchers.IO) { _favoriteKeys.value = library.loadFavoriteKeys(user.id) }
            }, { error -> Log.w("TgVideoTv", "get account failed", error) })
            _selectedFolderId.value?.let(::syncFolder) ?: discoverConfiguredFolder()
        }
        is TdApi.AuthorizationStateWaitPassword -> _login.value = LoginState.Password(state.passwordHint)
        is TdApi.AuthorizationStateClosed -> {
            client = null
            _login.value = LoginState.Waiting
        }
        else -> Unit
    }

    private fun send(request: TdApi.Function<*>) { client?.send(request, { result -> if (result is TdApi.Error) _login.value = LoginState.Error(result.message) }, { error -> _login.value = LoginState.Error(error.message ?: "Ошибка TDLib") }) }
    fun selectFolder(folder: Folder) {
        preferences.edit().putInt("folder_id_${_accountId.value}", folder.id).apply()
        _selectedFolderId.value = folder.id
        synchronized(stateLock) {
            chats.clear()
            historyCursors.clear()
            albumCaptions.clear()
        }
        _videos.value = emptyList()
        loadCachedCatalog(folder.id)
        syncFolder(folder.id)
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
    fun refresh() { _selectedFolderId.value?.let { syncFolder(it, force = true) } }

    /** Loads the next page for every chat currently in the selected folder. */
    fun loadMoreAll() {
        synchronized(stateLock) { chats.toList() }.forEach { (chatId, title) -> loadHistoryPage(chatId, title, reset = false, syncGeneration) }
    }

    /** Loads the next page only for one visible channel shelf. */
    fun loadMoreChannel(chatId: Long) {
        val title = synchronized(stateLock) { chats[chatId] } ?: return
        loadHistoryPage(chatId, title, reset = false, syncGeneration)
    }
    fun loadThumbnail(fileId: Int) {
        if (fileId <= 0 || client == null || streamingActive) return
        val existing = _thumbnailPaths.value[fileId]
        if (existing != null && File(existing).isFile && File(existing).length() > 0L) return
        if (existing != null) _thumbnailPaths.update { it - fileId }
        if (!thumbnailRequests.add(fileId)) return
        client?.send(TdApi.GetFile(fileId), { result ->
            val file = result as? TdApi.File
            val path = file?.local?.path.orEmpty()
            if (path.isNotBlank() && File(path).length() > 0 && file?.local?.isDownloadingCompleted == true) {
                publishThumbnail(fileId, path)
                thumbnailRequests.remove(fileId)
            } else if (result is TdApi.Error) {
                thumbnailRequests.remove(fileId)
            } else synchronized(thumbnailQueue) {
                thumbnailQueue.addLast(fileId)
                startNextThumbnailLocked()
            }
        }, { thumbnailRequests.remove(fileId) })
    }

    fun invalidateThumbnail(fileId: Int) {
        _thumbnailPaths.update { it - fileId }
        // A corrupt file must be fetched again, but never start an endless retry loop.
        val attempts = invalidThumbnailCounts.merge(fileId, 1, Int::plus) ?: 1
        if (attempts <= 2) client?.send(TdApi.DeleteFile(fileId), { loadThumbnail(fileId) }, null)
    }

    private fun publishThumbnail(fileId: Int, path: String) {
        if (File(path).isFile && File(path).length() > 0L) _thumbnailPaths.update { it + (fileId to path) }
    }

    private fun startNextThumbnailLocked() {
        if (activeThumbnailId != null || streamingActive) return
        val next = thumbnailQueue.removeFirstOrNull() ?: return
        activeThumbnailId = next
        val generation = ++thumbnailGeneration
        // The watchdog releases the queue even when TDLib never sends completion.
        scope.launch {
            delay(10000)
            synchronized(thumbnailQueue) {
                if (activeThumbnailId == next && thumbnailGeneration == generation) {
                    client?.send(TdApi.CancelDownloadFile(next, false), null, null)
                    finishThumbnail(next)
                }
            }
        }
        client?.send(TdApi.DownloadFile(next, 1, 0, 0, false), { result ->
            if (result is TdApi.File && result.local.isDownloadingCompleted) {
                publishThumbnail(next, result.local.path)
                finishThumbnail(next)
            } else if (result is TdApi.Error) finishThumbnail(next)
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
    private var activeSyncFolder: Int? = null

    private fun syncFolder(folderId: Int, force: Boolean = false) {
        synchronized(stateLock) {
            if (!force && activeSyncFolder == folderId) return
            activeSyncFolder = folderId
            syncGeneration += 1
        }
        _diagnostic.value = "Синхронизация папки…"
        _catalogState.value = CatalogState.Loading
        Log.i("TgVideoTv", "sync: start folder=$folderId")
        val generation = synchronized(stateLock) { syncGeneration }
        client?.send(TdApi.GetChatFolder(folderId), { result ->
            if (!isCurrent(folderId, generation)) return@send
            if (result is TdApi.ChatFolder) {
                val ids = (result.pinnedChatIds.asList() + result.includedChatIds.asList()).distinct()
                Log.i("TgVideoTv", "sync: folder=$folderId explicitChats=${ids.size}")
                _diagnostic.value = "В папке найдено чатов: ${ids.size}"
                ids.forEach { loadChat(it, generation, resetHistory = true) }
                loadChatsUntilReady(TdApi.ChatListFolder(folderId), folderId, generation)
            } else if (result is TdApi.Error) finishSyncError(result.message)
        }, { error -> if (isCurrent(folderId, generation)) finishSyncError(error.message ?: "Не удалось загрузить папку") })
    }

    private fun loadChatsUntilReady(list: TdApi.ChatList, folderId: Int, generation: Int, attempt: Int = 0) {
        if (!isCurrent(folderId, generation)) return
        if (attempt >= 8) { finishSyncSuccess(); return }
        client?.send(TdApi.LoadChats(list, 100), { result ->
            if (!isCurrent(folderId, generation)) return@send
            if (result is TdApi.Error) {
                if (result.code != 404 && attempt < 7) loadChatsUntilReady(list, folderId, generation, attempt + 1)
                else finishSyncSuccess()
            } else if (attempt < 7) {
                // LoadChats is idempotent; repeated calls let TDLib deliver the next
                // batch of UpdateNewChat events for large dynamic folders.
                loadChatsUntilReady(list, folderId, generation, attempt + 1)
            }
        }, { error -> if (isCurrent(folderId, generation)) finishSyncError(error.message ?: "Не удалось загрузить чаты") })
    }

    private fun isCurrent(folderId: Int, generation: Int): Boolean = synchronized(stateLock) {
        generation == syncGeneration && folderId == _selectedFolderId.value && activeSyncFolder == folderId
    }

    private fun finishSyncError(message: String) {
        _catalogState.value = CatalogState.Error(message)
        _diagnostic.value = "Не удалось обновить библиотеку"
        synchronized(stateLock) { activeSyncFolder = null }
    }

    private fun finishSyncSuccess() {
        if (_catalogState.value !is CatalogState.Error) {
            _catalogState.value = if (_videos.value.isEmpty()) CatalogState.Empty else CatalogState.Ready
        }
    }
    private fun onChat(chat: TdApi.Chat) {
        val folderId = _selectedFolderId.value ?: return
        val isInFolder = chat.positions.any { it.list is TdApi.ChatListFolder && (it.list as TdApi.ChatListFolder).chatFolderId == folderId }
        val generation = synchronized(stateLock) { syncGeneration }
        if (isInFolder && isCurrent(folderId, generation)) loadChat(chat.id, generation, chat, resetHistory = false)
    }
    private fun loadChat(chatId: Long, generation: Int, known: TdApi.Chat? = null, resetHistory: Boolean) {
        if (!isCurrent(_selectedFolderId.value ?: return, generation)) return
        if (known != null) {
            synchronized(stateLock) { chats[chatId] = known.title }
            loadHistoryPage(chatId, known.title, resetHistory, generation)
            return
        }
        client?.send(TdApi.GetChat(chatId), { result ->
            if (result is TdApi.Chat && isCurrent(_selectedFolderId.value ?: return@send, generation)) {
                synchronized(stateLock) { chats[chatId] = result.title }
                loadHistoryPage(chatId, result.title, resetHistory, generation)
            }
        }, { error -> if (isCurrent(_selectedFolderId.value ?: return@send, generation)) finishSyncError(error.message ?: "Не удалось открыть канал") })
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
            if (!isCurrent(_selectedFolderId.value ?: return@send, generation)) return@send
            if (result is TdApi.Messages) {
                result.messages.forEach { message ->
                    messageCaption(message)?.let { caption ->
                        if (message.mediaAlbumId != 0L) rememberAlbumCaption(message, caption)
                    }
                }
                val mapped = result.messages.mapNotNull { message ->
                    videoFrom(message, title, synchronized(stateLock) { albumCaptions[message.chatId to message.mediaAlbumId]?.text })
                }
                if (!isCurrent(_selectedFolderId.value ?: return@send, generation)) return@send
                mapped.forEach { library.upsert(it) }
                Log.i("TgVideoTv", "sync: chat=$chatId messages=${result.messages.size} videos=${mapped.size}")
                mergeVideos(mapped)
                val oldest = result.messages.minOfOrNull { it.id } ?: 0L
                synchronized(historyCursors) {
                    val progressed = oldest > 0 && (fromMessageId == 0L || oldest < fromMessageId)
                    cursor.oldestMessageId = oldest.takeIf { it > 0 } ?: cursor.oldestMessageId
                    cursor.hasMore = result.messages.isNotEmpty() && progressed
                    cursor.loading = false
                }
                _catalogState.value = if (_videos.value.isEmpty()) CatalogState.Empty else CatalogState.Ready
                _diagnostic.value = "Загружено видео: ${_videos.value.size}"
            } else if (result is TdApi.Error) {
                synchronized(historyCursors) { cursor.loading = false }
                if (isCurrent(_selectedFolderId.value ?: return@send, generation)) finishSyncError(result.message)
            }
        }, { error ->
            synchronized(historyCursors) { cursor.loading = false }
            if (isCurrent(_selectedFolderId.value ?: return@send, generation)) finishSyncError(error.message ?: "Не удалось загрузить историю")
        })
    }
    private fun onNewMessage(message: TdApi.Message) {
        val folderId = _selectedFolderId.value ?: return
        val title = synchronized(stateLock) { chats[message.chatId] } ?: return
        messageCaption(message)?.let { caption ->
            if (message.mediaAlbumId != 0L) rememberAlbumCaption(message, caption)
        }
        val video = videoFrom(message, title, synchronized(stateLock) { albumCaptions[message.chatId to message.mediaAlbumId]?.text }) ?: return
        if (video.folderId != folderId) return
        library.upsert(video)
        synchronized(videoLock) {
            _videos.value = (_videos.value.filterNot { it.chatId == video.chatId && it.messageId == video.messageId } + video)
                .sortedByDescending { it.publishedAt }
        }
    }
    private fun videoFrom(message: TdApi.Message, channel: String, albumCaption: String? = null): VideoCard? {
        val media = when (val content = message.content) {
            is TdApi.MessageVideo -> VideoMedia(
                caption = content.caption.text,
                fileName = content.video.fileName,
                fileId = content.video.video.id,
                thumbnailFileId = content.video.thumbnail?.file?.id,
                durationSec = content.video.duration,
            )
            is TdApi.MessageDocument -> {
                val document = content.document
                val isVideo = document.mimeType.startsWith("video/", ignoreCase = true) ||
                    document.fileName.substringAfterLast('.', "").lowercase() in setOf("mp4", "mkv", "webm", "mov", "avi", "m4v")
                if (!isVideo) return null
                VideoMedia(
                    caption = content.caption.text,
                    fileName = document.fileName,
                    fileId = document.document.id,
                    thumbnailFileId = document.thumbnail?.file?.id,
                    durationSec = 0,
                )
            }
            else -> return null
        }
        val saved = library.progress(message.chatId, message.id)
        return VideoCard(
            chatId = message.chatId,
            messageId = message.id,
            channel = channel,
            title = ru.kiiy.telegramtv.data.VideoTitleFormatter.title(media.caption, null, null, media.fileName, channel, publishedDate(message.date)),
            publishedAt = message.date.toLong() * 1000,
            durationSec = media.durationSec,
            fileId = media.fileId,
            progressMs = saved?.positionMs ?: 0L,
            completed = saved?.completed ?: false,
            thumbnailFileId = media.thumbnailFileId,
            folderId = _selectedFolderId.value,
            lastViewedAt = saved?.lastViewedAt ?: 0L,
            albumId = message.mediaAlbumId,
            sourceCaption = media.caption.takeIf { it.isNotBlank() },
            albumCaption = albumCaption,
            sourceFileName = media.fileName,
        )
    }

    private data class VideoMedia(
        val caption: String,
        val fileName: String,
        val fileId: Int,
        val thumbnailFileId: Int?,
        val durationSec: Int,
    )

    private fun messageCaption(message: TdApi.Message): String? = when (val content = message.content) {
        is TdApi.MessageVideo -> content.caption.text.takeIf { it.isNotBlank() }
        is TdApi.MessageDocument -> content.caption.text.takeIf { it.isNotBlank() }
        is TdApi.MessagePhoto -> content.caption.text.takeIf { it.isNotBlank() }
        else -> null
    }

    private fun rememberAlbumCaption(message: TdApi.Message, caption: String) {
        val changed = synchronized(stateLock) {
            val key = message.chatId to message.mediaAlbumId
            val previous = albumCaptions[key]
            val next = latestAlbumCaption(previous, AlbumCaptionPart(message.id, caption))
            albumCaptions[key] = next
            previous?.text != next.text
        }
        if (changed) {
            library.updateAlbumCaption(message.chatId, message.mediaAlbumId, caption)
            synchronized(videoLock) {
                _videos.value = _videos.value.map { video ->
                    if (video.chatId == message.chatId && video.albumId == message.mediaAlbumId) video.copy(albumCaption = caption) else video
                }
            }
        }
    }

    private fun publishedDate(unixSeconds: Int): String = DateTimeFormatter.ofPattern("dd.MM.yyyy")
        .withZone(ZoneId.systemDefault()).format(Instant.ofEpochSecond(unixSeconds.toLong()))
    fun play(video: VideoCard, queue: List<VideoCard> = listOf(video), index: Int = 0) {
        // Do not pre-download media here. The Media3 DataSource owns the current range;
        // this keeps a single TDLib download owner and prevents duplicate native requests.
        synchronized(thumbnailQueue) {
            streamingActive = true
            activeThumbnailId?.let { activeId ->
                thumbnailQueue.addFirst(activeId)
                client?.send(TdApi.CancelDownloadFile(activeId, false), null, null)
                activeThumbnailId = null
                thumbnailGeneration++
            }
            synchronized(thumbnailMonitor) { thumbnailMonitor.notifyAll() }
        }
        requestedFileId = video.fileId
        activeStreamFileId = video.fileId
        _lastPlayedKey.value = "${video.chatId}:${video.messageId}"
        _diagnostic.value = "Подготавливаем поток…"
        val saved = library.progress(video.chatId, video.messageId)
        _playRequest.value = PlayRequest(video, if (saved?.completed == true) 0L else saved?.positionMs ?: video.progressMs, queue, index.coerceIn(0, queue.lastIndex.coerceAtLeast(0)))
    }
    fun playNext() {
        val request = _playRequest.value ?: return
        if (request.index + 1 < request.queue.size) play(request.queue[request.index + 1], request.queue, request.index + 1)
    }
    fun playPrevious() {
        val request = _playRequest.value ?: return
        if (request.index > 0) play(request.queue[request.index - 1], request.queue, request.index - 1)
    }
    fun toggleAutoAdvance() {
        val next = !_autoAdvance.value
        _autoAdvance.value = next
        preferences.edit().putBoolean("auto_advance_${_accountId.value}", next).apply()
    }
    fun openCollection(key: String) { _openedCollectionKey.value = key }
    fun closeCollection() { _openedCollectionKey.value = null }
    fun setHomeSection(section: String) {
        _homeSection.value = section
        preferences.edit().putString("home_section_${_accountId.value}", section).apply()
    }
    fun setSearchQuery(query: String) { _searchQuery.value = query }
    fun shelfScrollIndex(key: String): Int = shelfScrollPositions[key] ?: 0
    fun saveShelfScrollIndex(key: String, index: Int) { shelfScrollPositions[key] = index.coerceAtLeast(0) }
    fun shelfFocusKey(key: String): String? = shelfFocusKeys[key]
    fun saveShelfFocusKey(shelfKey: String, collectionKey: String) { shelfFocusKeys[shelfKey] = collectionKey }
    fun clearMediaCache() {
        val knownIds = synchronized(videoLock) { _videos.value.flatMap { listOfNotNull(it.fileId, it.thumbnailFileId) }.distinct() }
        knownIds.forEach { id -> client?.send(TdApi.DeleteFile(id), null, null) }
        _thumbnailPaths.value = emptyMap()
        enforceMediaCacheBudget()
    }
    fun togglePinnedChannel(chatId: Long) {
        val next = _pinnedChatIds.value.toMutableSet().apply { if (!add(chatId)) remove(chatId) }.toSet()
        _pinnedChatIds.value = next
        preferences.edit().putStringSet("pinned_chat_ids_${_accountId.value}", next.map(Long::toString).toSet()).apply()
    }
    fun isFavorite(video: VideoCard): Boolean = _favoriteKeys.value.contains(videoKey(video))
    fun toggleFavorite(video: VideoCard) {
        val accountId = _accountId.value
        if (accountId == 0L) return
        val key = videoKey(video)
        val next = _favoriteKeys.value.toMutableSet().apply { if (!add(key)) remove(key) }.toSet()
        _favoriteKeys.value = next
        library.setFavorite(accountId, video.chatId, video.messageId, next.contains(key))
    }
    fun logout() {
        _login.value = LoginState.Waiting
        client?.send(TdApi.LogOut(), { result ->
            if (result is TdApi.Error) _login.value = LoginState.Error(result.message)
        }, { error -> _login.value = LoginState.Error(error.message ?: "Не удалось выйти") })
    }
    private fun videoKey(video: VideoCard): String = "${video.chatId}:${video.messageId}"
    /** Blocks only the Media3 loader thread until TDLib has written this byte window. */
    data class DownloadedRange(val path: String, val size: Long)
    @Synchronized fun downloadRange(fileId: Int, offset: Long, limit: Int): DownloadedRange? {
        if (client == null || limit <= 0 || offset < 0) return null
        val pending = PendingRange(offset, limit, CountDownLatch(1))
        pendingRanges[fileId]?.let { previous ->
            previous.cancelled = true
            previous.latch.countDown()
        }
        pendingRanges[fileId] = pending
        Log.i("TgVideoTv", "stream: request file=$fileId offset=$offset limit=$limit")
        client?.send(TdApi.GetFile(fileId), { result ->
            if (result is TdApi.File) {
                completeRangeIfCovered(result, pending)
            } else if (result is TdApi.Error) {
                cancelRange(fileId, pending, result.message)
            }
        }, { error -> cancelRange(fileId, pending, error.message) })
        client?.send(TdApi.DownloadFile(fileId, 32, offset, limit.toLong(), false), { result ->
            if (result is TdApi.File) completeRangeIfCovered(result, pending)
            else if (result is TdApi.Error) cancelRange(fileId, pending, result.message)
        }, { error -> cancelRange(fileId, pending, error.message) })
        pending.latch.await(15, TimeUnit.SECONDS)
        if (pending.result == null) pending.cancelled = true
        pendingRanges.remove(fileId, pending)
        return pending.result
    }

    private fun completeRangeIfCovered(file: TdApi.File, pending: PendingRange) {
        if (pending.cancelled || pendingRanges[file.id] !== pending) return
        val local = file.local
        if (local.path.isNotBlank() && RangeCoverage.covers(file.size.toLong(), local.downloadOffset, local.downloadedPrefixSize, pending.offset, pending.limit.toLong(), local.isDownloadingCompleted)) {
            pending.result = DownloadedRange(local.path, file.size.toLong())
            pending.latch.countDown()
            pendingRanges.remove(file.id, pending)
        }
    }

    private fun cancelRange(fileId: Int, pending: PendingRange, message: String?) {
        if (pendingRanges.remove(fileId, pending)) {
            pending.cancelled = true
            pending.latch.countDown()
            if (!message.isNullOrBlank()) Log.w("TgVideoTv", "stream: range failed: $message")
        }
    }

    fun closeRange(fileId: Int) {
        pendingRanges.remove(fileId)?.let {
            it.cancelled = true
            it.latch.countDown()
        }
        client?.send(TdApi.CancelDownloadFile(fileId, false), null, null)
    }
    fun saveProgress(video: VideoCard, positionMs: Long, durationMs: Long) {
        val completed = durationMs > 0 && positionMs >= (durationMs * 95 / 100)
        library.saveProgress(video, positionMs, completed)
        synchronized(videoLock) {
            _videos.value = _videos.value.map {
                if (it.chatId == video.chatId && it.messageId == video.messageId) it.copy(progressMs = positionMs, completed = completed, lastViewedAt = System.currentTimeMillis()) else it
            }
        }
    }
    fun closePlayer() {
        requestedFileId = null
        streamingActive = false
        pendingRanges.values.forEach { it.cancelled = true; it.latch.countDown() }
        pendingRanges.clear()
        activeStreamFileId = null
        synchronized(thumbnailQueue) { startNextThumbnailLocked() }
        _playRequest.value = null
    }
    fun submitTwoFactorPassword(password: String) {
        if (password.isBlank()) return
        val passwordState = _login.value as? LoginState.Password ?: return
        if (passwordState.submitting) return
        _login.value = passwordState.copy(submitting = true, error = null)
        client?.send(TdApi.CheckAuthenticationPassword(password), { result ->
            if (result is TdApi.Error) {
                // TDLib keeps us in WaitPassword. Do not lose the retry screen.
                _login.value = LoginState.Password(
                    passwordState.hint,
                    if (result.message.contains("PASSWORD_HASH_INVALID")) "Неверный пароль. Проверь раскладку и попробуй ещё раз." else "Не удалось проверить пароль",
                    false,
                )
            }
            if (result is TdApi.Ok) _login.value = LoginState.Ready
        }, { _login.value = LoginState.Password(passwordState.hint, "Не удалось проверить пароль", false) })
    }
    fun close() {
        closePlayer()
        client?.send(TdApi.Close(), null)
        client = null
        scope.cancel()
        library.close()
    }
}
