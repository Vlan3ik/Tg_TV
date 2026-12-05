package ru.kiiy.telegramtv.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.view.View
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.activity.compose.BackHandler
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.media3.common.MediaItem
import androidx.media3.common.C
import androidx.media3.common.AudioAttributes
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import ru.kiiy.telegramtv.player.TdRangeDataSource
import java.io.File
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import ru.kiiy.telegramtv.data.VideoCard
import ru.kiiy.telegramtv.data.VideoCollection
import ru.kiiy.telegramtv.data.groupVideoCollections
import ru.kiiy.telegramtv.data.groupSeriesPlaylists
import ru.kiiy.telegramtv.data.VideoTitleFormatter
import ru.kiiy.telegramtv.td.LoginState
import ru.kiiy.telegramtv.td.TdSession
import ru.kiiy.telegramtv.TelegramVideoViewModel

@androidx.media3.common.util.UnstableApi
@Composable
fun TelegramVideoTvApp() {
    val session = viewModel<TelegramVideoViewModel>().session
    val playRequest by session.playRequest.collectAsStateWithLifecycle()
    if (playRequest != null) { PlayerScreen(playRequest!!, session, session::closePlayer); return }
    when (val state = session.login.collectAsStateWithLifecycle().value) {
        is LoginState.Qr -> QrLogin(state.link)
        is LoginState.Password -> TwoFactorPassword(state.hint, state.error, state.submitting, session::submitTwoFactorPassword)
        LoginState.Ready -> VideoHome(session)
        is LoginState.Error -> ErrorScreen(state.message)
        else -> LoadingScreen()
    }
}

@Composable private fun TwoFactorPassword(hint: String, error: String?, submitting: Boolean, submit: (String) -> Unit) = Box(Modifier.fillMaxSize().background(Color(0xff101010)), Alignment.Center) {
    var password by remember { mutableStateOf("") }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(560.dp)) {
        Text("Пароль двухэтапной проверки", color = Color.White, style = MaterialTheme.typography.headlineSmall)
        if (hint.isNotBlank()) { Spacer(Modifier.height(12.dp)); Text("Подсказка: $hint", color = Color(0xffd0d0d0)) }
        if (error != null) { Spacer(Modifier.height(12.dp)); Text(error, color = Color(0xffff6b6b)) }
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Пароль Telegram") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(18.dp))
        Button(onClick = { submit(password); password = "" }, enabled = password.isNotBlank() && !submitting) { Text(if (submitting) "Проверяем…" else "Войти") }
    }
}

@Composable private fun LoadingScreen() = Box(Modifier.fillMaxSize().background(Color(0xff101010)), Alignment.Center) {
    Text("Подготавливаем безопасное подключение к Telegram…", color = Color.White, style = MaterialTheme.typography.headlineSmall)
}

@Composable private fun ErrorScreen(message: String) = Box(Modifier.fillMaxSize().background(Color(0xff101010)), Alignment.Center) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Не удалось подключиться", color = Color.White, style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(16.dp)); Text(message, color = Color(0xffd0d0d0))
    }
}

private enum class HomeSection { HOME, PLAYLISTS, FAVORITES }

@Composable private fun QrLogin(link: String) = Box(Modifier.fillMaxSize().background(Color(0xff101010)), Alignment.Center) {
    var bitmap by remember(link) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(link) { bitmap = withContext(Dispatchers.Default) { qrBitmap(link) } }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Войти в Telegram", color = Color.White, style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(24.dp))
        bitmap?.let { Image(bitmap = it.asImageBitmap(), contentDescription = "QR-код входа", modifier = Modifier.size(300.dp).background(Color.White).padding(10.dp)) }
        Spacer(Modifier.height(20.dp))
        Text("Telegram на телефоне → Настройки → Устройства → Подключить устройство", color = Color(0xffd0d0d0))
    }
}

private fun qrBitmap(text: String): Bitmap {
    val matrix: BitMatrix = MultiFormatWriter().encode(text, BarcodeFormat.QR_CODE, 600, 600)
    return Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888).also { bitmap ->
        for (x in 0 until 600) for (y in 0 until 600) bitmap.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
    }
}

@Composable private fun VideoHome(session: TdSession) {
    val folders by session.folders.collectAsStateWithLifecycle()
    val selectedFolderId by session.selectedFolderId.collectAsStateWithLifecycle()
    val videos by session.videos.collectAsStateWithLifecycle()
    val diagnostic by session.diagnostic.collectAsStateWithLifecycle()
    val catalogState by session.catalogState.collectAsStateWithLifecycle()
    val thumbnailPaths by session.thumbnailPaths.collectAsStateWithLifecycle()
    val lastPlayedKey by session.lastPlayedKey.collectAsStateWithLifecycle()
    val loginState by session.login.collectAsStateWithLifecycle()
    val openedCollectionKey by session.openedCollectionKey.collectAsStateWithLifecycle()
    val searchQuery by session.searchQuery.collectAsStateWithLifecycle()
    val pinnedChatIds by session.pinnedChatIds.collectAsStateWithLifecycle()
    val favoriteKeys by session.favoriteKeys.collectAsStateWithLifecycle()
    val selectedSectionKey by session.homeSection.collectAsStateWithLifecycle()
    val selectedSection = when (selectedSectionKey) {
        "playlists" -> HomeSection.PLAYLISTS
        "favorites" -> HomeSection.FAVORITES
        else -> HomeSection.HOME
    }
    var drawerOpen by remember { mutableStateOf(false) }
    val shelfNavigation = remember { ShelfNavigation() }
    val homeListState = rememberLazyListState()
    val drawerHomeFocus = remember { FocusRequester() }
    var showFolderChooser by remember { mutableStateOf(false) }
    var chooserWasOpen by remember { mutableStateOf(false) }
    var drawerReturn by remember { mutableStateOf<Pair<String, String>?>(null) }
    val selectedFolderTitle = folders.firstOrNull { it.id == selectedFolderId }?.title
    val allCollections = groupVideoCollections(videos)
    val continueCollections = allCollections.filter { collection -> collection.items.any { it.progressMs > 0L && !it.completed } }
    val newCollections = allCollections.filter { collection -> collection.items.any { it.progressMs <= 0L && !it.completed } }
    val historyCollections = allCollections.filter { collection -> collection.items.any { it.lastViewedAt > 0L } }.sortedByDescending { collection -> collection.items.maxOf { it.lastViewedAt } }
    val normalizedQuery = searchQuery.trim().lowercase()
    val searchCollections = if (normalizedQuery.isBlank()) emptyList() else allCollections.filter { collection ->
        sequenceOf(collection.title, collection.channel).plus(collection.items.asSequence().flatMap { item -> sequenceOf(item.title, item.sourceCaption.orEmpty(), item.albumCaption.orEmpty()) })
            .any { it.lowercase().contains(normalizedQuery) }
    }
    val initialFocusShelf = when {
        selectedSection == HomeSection.PLAYLISTS -> "playlists"
        selectedSection == HomeSection.FAVORITES -> "favorites"
        normalizedQuery.isNotBlank() -> "search"
        continueCollections.isNotEmpty() -> "continue"
        else -> "new"
    }
    val favoriteCollections = videos.filter { favoriteKeys.contains(videoKey(it)) }.map { video ->
        VideoCollection("favorite:${videoKey(video)}", video.title, video.channel, listOf(video), null)
    }
    val playlistCollections = groupSeriesPlaylists(allCollections).map { it.asCollection() }
    val sectionFocusTarget = when (selectedSection) {
        HomeSection.FAVORITES -> favoriteCollections.firstOrNull()?.let { "favorites" to it.key }
        HomeSection.PLAYLISTS -> playlistCollections.firstOrNull()?.let { "playlists" to it.key }
        HomeSection.HOME -> when {
            normalizedQuery.isNotBlank() -> searchCollections.firstOrNull()?.let { "search" to it.key }
            continueCollections.isNotEmpty() -> continueCollections.first().let { "continue" to it.key }
            else -> newCollections.firstOrNull()?.let { "new" to it.key }
        }
    }
    var focusedSection by remember { mutableStateOf<HomeSection?>(null) }
    LaunchedEffect(selectedSection, sectionFocusTarget) {
        if (sectionFocusTarget != null && focusedSection != selectedSection) {
            shelfNavigation.restore(sectionFocusTarget.first, sectionFocusTarget.second)
            focusedSection = selectedSection
        }
    }
    val visibleCollections = when (selectedSection) {
        HomeSection.PLAYLISTS -> playlistCollections
        HomeSection.FAVORITES -> favoriteCollections
        HomeSection.HOME -> allCollections
    }
    val visibleThumbnailIds = visibleCollections.mapNotNull { it.cover.thumbnailFileId }.distinct()
    LaunchedEffect(visibleThumbnailIds, loginState) {
        if (loginState == LoginState.Ready) visibleThumbnailIds.forEach(session::loadThumbnail)
    }
    val channelGroups = videos.groupBy { it.chatId }.toList().sortedWith(compareByDescending<Pair<Long, List<VideoCard>>> { pinnedChatIds.contains(it.first) }.thenBy { it.second.first().channel })
    val logicalShelfKeys = if (normalizedQuery.isNotBlank()) listOf("search") else buildList {
        if (continueCollections.isNotEmpty()) add("continue")
        add("new")
        if (historyCollections.isNotEmpty()) add("history")
        add("all")
        addAll(channelGroups.map { "channel:${it.first}" })
    }
    LaunchedEffect(logicalShelfKeys, selectedFolderId, normalizedQuery, showFolderChooser) {
        shelfNavigation.configure(homeListState, if (showFolderChooser || selectedFolderId == null) emptyList() else logicalShelfKeys.mapIndexed { index, key -> ShelfNavigation.Target(key, index + 1) })
    }
    val folderButtonFocus = remember { FocusRequester() }
    BackHandler(enabled = drawerOpen) { drawerOpen = false }
    BackHandler(enabled = showFolderChooser && !drawerOpen) { showFolderChooser = false }
    LaunchedEffect(showFolderChooser) {
        if (chooserWasOpen && !showFolderChooser) {
            kotlinx.coroutines.yield()
            runCatching { folderButtonFocus.requestFocus() }
        }
        chooserWasOpen = showFolderChooser
    }
    LaunchedEffect(drawerOpen) {
        if (drawerOpen) {
            androidx.compose.runtime.withFrameNanos { }
            runCatching { drawerHomeFocus.requestFocus() }
        } else {
            drawerReturn?.let { (shelfKey, collectionKey) ->
                shelfNavigation.restore(shelfKey, collectionKey)
                drawerReturn = null
            }
        }
    }
    val openedCollection = openedCollectionKey?.let { key -> allCollections.firstOrNull { it.key == key } ?: playlistCollections.firstOrNull { it.key == key } ?: favoriteCollections.firstOrNull { it.key == key } }
    if (openedCollection != null) {
        CollectionScreen(openedCollection, session, session::closeCollection)
        return
    }
    Box(Modifier.fillMaxSize().background(Color(0xff101010))) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().focusProperties { canFocus = !drawerOpen },
        state = homeListState,
        contentPadding = PaddingValues(top = 30.dp, bottom = 40.dp),
    ) {
        item(key = "header") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 54.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { drawerOpen = true }) { Text("☰") }
                Spacer(Modifier.width(18.dp))
                Column {
                    Text("Telegram ТВ", color = Color.White, style = MaterialTheme.typography.headlineMedium)
                    Text(selectedFolderTitle?.let { "Выбрано: $it" } ?: "Выбери папку Telegram", color = Color(0xffaeb5c9), style = MaterialTheme.typography.labelLarge)
                }
                Spacer(Modifier.weight(1f))
                OutlinedTextField(value = searchQuery, onValueChange = session::setSearchQuery, singleLine = true, placeholder = { Text("Поиск") }, modifier = Modifier.width(330.dp))
                Spacer(Modifier.width(14.dp))
                Button(modifier = Modifier.focusRequester(folderButtonFocus), onClick = { showFolderChooser = !showFolderChooser }) { Text("Папка") }
                Spacer(Modifier.width(12.dp)); Button(onClick = session::refresh, enabled = selectedFolderId != null) { Text("↻ Обновить") }
            }
        }
        when (selectedSection) {
            HomeSection.FAVORITES -> {
                item(key = "favorites-title") { Text("Избранное", color = Color.White, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 54.dp, vertical = 24.dp)) }
                if (favoriteCollections.isEmpty()) item(key = "favorites-empty") { EmptySection("В избранном пока ничего нет", "Открой ролик и зажми OK, чтобы добавить его сюда.") }
                else item(key = "favorites-row") { VideoRow("Избранные видео", favoriteCollections, thumbnailPaths, session::play, { session.openCollection(it.key) }, {}, lastPlayedKey, scrollStore = session, navigation = shelfNavigation, shelfKey = "favorites", requestStartFocus = initialFocusShelf == "favorites", onOpenDrawer = { shelf, key -> drawerReturn = shelf to key; drawerOpen = true }) }
            }
            HomeSection.PLAYLISTS -> {
                item(key = "playlists-title") { Text("Плейлисты", color = Color.White, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 54.dp, vertical = 24.dp)) }
                if (playlistCollections.isEmpty()) item(key = "playlists-empty") { EmptySection("Плейлистов пока нет", "Объединённые публикации одного тайтла появятся здесь.") }
                else item(key = "playlists-row") { VideoRow("Объединённые серии", playlistCollections, thumbnailPaths, session::play, { session.openCollection(it.key) }, {}, lastPlayedKey, scrollStore = session, navigation = shelfNavigation, shelfKey = "playlists", requestStartFocus = initialFocusShelf == "playlists", onOpenDrawer = { shelf, key -> drawerReturn = shelf to key; drawerOpen = true }) }
            }
            HomeSection.HOME -> {
                if (showFolderChooser || selectedFolderId == null) {
                    item(key = "folder-chooser") { FolderChooser(folders, selectedFolderId, { folder -> session.selectFolder(folder); showFolderChooser = false }, diagnostic, session::clearMediaCache, session::logout) }
                } else if ((catalogState is ru.kiiy.telegramtv.td.CatalogState.Error || catalogState is ru.kiiy.telegramtv.td.CatalogState.Empty) && videos.isEmpty()) {
                    item(key = "empty") { EmptyLibrary(diagnostic, session::refresh) }
                }
                if (normalizedQuery.isNotBlank()) {
                    item(key = "search") { VideoRow("Результаты поиска (${searchCollections.size})", searchCollections, thumbnailPaths, session::play, { session.openCollection(it.key) }, session::loadMoreAll, lastPlayedKey, scrollStore = session, navigation = shelfNavigation, shelfKey = "search", requestStartFocus = initialFocusShelf == "search", onOpenDrawer = { shelf, key -> drawerReturn = shelf to key; drawerOpen = true }) }
                } else {
                    if (continueCollections.isNotEmpty()) item(key = "continue") { VideoRow("Продолжить просмотр", continueCollections, thumbnailPaths, session::play, { session.openCollection(it.key) }, session::loadMoreAll, lastPlayedKey, scrollStore = session, navigation = shelfNavigation, shelfKey = "continue", requestStartFocus = initialFocusShelf == "continue", onOpenDrawer = { shelf, key -> drawerReturn = shelf to key; drawerOpen = true }) }
                    item(key = "new") { VideoRow("Новые и непросмотренные", newCollections, thumbnailPaths, session::play, { session.openCollection(it.key) }, session::loadMoreAll, lastPlayedKey, scrollStore = session, navigation = shelfNavigation, shelfKey = "new", requestStartFocus = initialFocusShelf == "new", onOpenDrawer = { shelf, key -> drawerReturn = shelf to key; drawerOpen = true }) }
                    if (historyCollections.isNotEmpty()) item(key = "history") { VideoRow("История", historyCollections, thumbnailPaths, session::play, { session.openCollection(it.key) }, session::loadMoreAll, lastPlayedKey, scrollStore = session, navigation = shelfNavigation, shelfKey = "history", onOpenDrawer = { shelf, key -> drawerReturn = shelf to key; drawerOpen = true }) }
                    item(key = "all") { VideoRow("Все видео", allCollections, thumbnailPaths, session::play, { session.openCollection(it.key) }, session::loadMoreAll, lastPlayedKey, scrollStore = session, navigation = shelfNavigation, shelfKey = "all", onOpenDrawer = { shelf, key -> drawerReturn = shelf to key; drawerOpen = true }) }
                    channelGroups.forEach { (chatId, items) ->
                        val channel = items.first().channel
                        item(key = "channel:$chatId") { VideoRow(channel, groupVideoCollections(items), thumbnailPaths, session::play, { session.openCollection(it.key) }, { session.loadMoreChannel(chatId) }, lastPlayedKey, onPinChannel = { session.togglePinnedChannel(chatId) }, channelPinned = pinnedChatIds.contains(chatId), shelfKey = "channel:$chatId", scrollStore = session, navigation = shelfNavigation, onOpenDrawer = { shelf, key -> drawerReturn = shelf to key; drawerOpen = true }) }
                    }
                }
            }
        }
    }
    if (drawerOpen) {
        Card(Modifier.fillMaxHeight().width(360.dp).padding(18.dp).onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionRight) { drawerOpen = false; true } else false
        }, colors = CardDefaults.cardColors(containerColor = Color(0xff171b27))) {
            Column(Modifier.fillMaxHeight().padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Навигация", color = Color.White, style = MaterialTheme.typography.headlineSmall)
                Button(
                    modifier = Modifier.fillMaxWidth().focusRequester(drawerHomeFocus),
                    colors = if (selectedSection == HomeSection.HOME) ButtonDefaults.buttonColors(containerColor = Color(0xff5b4aa8)) else ButtonDefaults.buttonColors(),
                    onClick = { drawerReturn = null; session.setHomeSection("home"); drawerOpen = false },
                ) { Text(if (selectedSection == HomeSection.HOME) "✓ Главная" else "Главная") }
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    colors = if (selectedSection == HomeSection.PLAYLISTS) ButtonDefaults.buttonColors(containerColor = Color(0xff5b4aa8)) else ButtonDefaults.buttonColors(),
                    onClick = { drawerReturn = null; session.setHomeSection("playlists"); drawerOpen = false },
                ) { Text(if (selectedSection == HomeSection.PLAYLISTS) "✓ Плейлисты" else "Плейлисты") }
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    colors = if (selectedSection == HomeSection.FAVORITES) ButtonDefaults.buttonColors(containerColor = Color(0xff5b4aa8)) else ButtonDefaults.buttonColors(),
                    onClick = { drawerReturn = null; session.setHomeSection("favorites"); drawerOpen = false },
                ) { Text(if (selectedSection == HomeSection.FAVORITES) "✓ Избранное" else "Избранное") }
            }
        }
    }
    }
}

@Composable private fun FolderChooser(folders: List<TdSession.Folder>, selectedId: Int?, select: (TdSession.Folder) -> Unit, diagnostic: String, clearCache: () -> Unit, logout: () -> Unit) = Card(Modifier.padding(horizontal = 54.dp).fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xff151823))) {
    var confirmLogout by remember { mutableStateOf(false) }
    Column(Modifier.padding(24.dp)) {
        Text(if (folders.isEmpty()) "Ищем папки Telegram…" else "Выбери папку для просмотра", color = Color.White, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        if (folders.isEmpty()) Text(diagnostic, color = Color(0xffaeb5c9)) else LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(folders) { folder -> Button(onClick = { select(folder) }) { Text(if (folder.id == selectedId) "✓ ${folder.title}" else folder.title) } }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = clearCache) { Text("Очистить кэш") }
            Button(onClick = { confirmLogout = true }) { Text("Выйти") }
        }
    }
    if (confirmLogout) AlertDialog(
        onDismissRequest = { confirmLogout = false },
        title = { Text("Выйти из Telegram?") },
        text = { Text("Сессия на телевизоре будет отозвана. История просмотра останется на устройстве.") },
        confirmButton = { TextButton(onClick = { confirmLogout = false; logout() }) { Text("Выйти") } },
        dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Отмена") } },
    )
}

@Composable private fun EmptyLibrary(diagnostic: String, onRetry: () -> Unit) = Card(Modifier.padding(horizontal = 54.dp).fillMaxWidth()) {
    Column(Modifier.padding(24.dp)) {
        Text("Выбери папку Telegram", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(diagnostic)
        Spacer(Modifier.height(14.dp)); Button(onClick = onRetry) { Text("Повторить") }
    }
}

@Composable private fun EmptySection(title: String, message: String) = Card(Modifier.padding(horizontal = 54.dp).fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xff151823))) {
    Column(Modifier.padding(24.dp)) {
        Text(title, color = Color.White, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(message, color = Color(0xffaeb5c9))
    }
}

private class ShelfNavigation {
    data class Row(val state: androidx.compose.foundation.lazy.LazyListState, val requesters: MutableMap<String, FocusRequester>, val collectionKeys: List<String>)
    data class Target(val key: String, val outerIndex: Int)
    data class Pending(val id: Long, val shelfKey: String, val collectionKey: String?)
    private val rows = mutableMapOf<String, Row>()
    private var targets: List<Target> = emptyList()
    private var outerState: androidx.compose.foundation.lazy.LazyListState? = null
    private var nextId = 0L
    val pending = MutableStateFlow<Pending?>(null)

    fun configure(outerState: androidx.compose.foundation.lazy.LazyListState, targets: List<Target>) {
        this.outerState = outerState
        this.targets = targets
    }
    fun register(key: String, row: Row) { rows[key] = row }
    fun unregister(key: String) { rows.remove(key) }
    fun restore(shelfKey: String, collectionKey: String) {
        pending.value = Pending(++nextId, shelfKey, collectionKey)
    }
    fun hasAdjacent(sourceKey: String, down: Boolean): Boolean {
        val source = targets.indexOfFirst { it.key == sourceKey }
        val target = source + if (down) 1 else -1
        return source >= 0 && target in targets.indices
    }
    suspend fun move(sourceKey: String, down: Boolean, savedKeyFor: (String) -> String?): Boolean {
        val source = targets.indexOfFirst { it.key == sourceKey }
        val targetIndex = source + if (down) 1 else -1
        if (source < 0 || targetIndex !in targets.indices) return false
        val target = targets[targetIndex]
        outerState?.scrollToItem(target.outerIndex)
        pending.value = Pending(++nextId, target.key, if (down) null else savedKeyFor(target.key))
        return true
    }
    fun consume(pending: Pending) { if (this.pending.value?.id == pending.id) this.pending.value = null }
}

@Composable private fun VideoRow(title: String, collections: List<VideoCollection>, thumbnailPaths: Map<Int, String>, onPlay: (VideoCard) -> Unit, onOpenCollection: (VideoCollection) -> Unit, onReachEnd: () -> Unit, lastPlayedKey: String? = null, onPinChannel: (() -> Unit)? = null, channelPinned: Boolean = false, shelfKey: String = title, scrollStore: TdSession? = null, navigation: ShelfNavigation? = null, requestStartFocus: Boolean = false, onOpenDrawer: (String, String) -> Unit = { _, _ -> }) {
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = scrollStore?.shelfScrollIndex(shelfKey) ?: 0)
    val itemFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val coroutineScope = androidx.compose.runtime.rememberCoroutineScope()
    val pendingNavigation = navigation?.pending?.collectAsState()?.value
    LaunchedEffect(shelfKey, collections, listState) {
        if (collections.isNotEmpty()) navigation?.register(shelfKey, ShelfNavigation.Row(listState, itemFocusRequesters, collections.map { it.key }))
        else navigation?.unregister(shelfKey)
    }
    DisposableEffect(shelfKey) { onDispose { navigation?.unregister(shelfKey) } }
    LaunchedEffect(pendingNavigation?.id, shelfKey, collections) {
        val pending = pendingNavigation ?: return@LaunchedEffect
        if (pending.shelfKey != shelfKey || collections.isEmpty()) return@LaunchedEffect
        val targetIndex = pending.collectionKey?.let { key -> collections.indexOfFirst { it.key == key } }?.takeIf { it >= 0 } ?: 0
        listState.scrollToItem(targetIndex)
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.any { it.key == collections[targetIndex].key } }.first { it }
        androidx.compose.runtime.withFrameNanos { }
        itemFocusRequesters[collections[targetIndex].key]?.requestFocus()
        navigation?.consume(pending)
    }
    LaunchedEffect(listState, shelfKey) {
        snapshotFlow { listState.firstVisibleItemIndex }.collectLatest { scrollStore?.saveShelfScrollIndex(shelfKey, it) }
    }
    LaunchedEffect(listState, collections.size) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .collectLatest { lastIndex ->
                if (collections.isNotEmpty() && lastIndex >= collections.lastIndex - 2) onReachEnd()
            }
    }
    Column(Modifier.padding(top = 22.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 54.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color.White, style = MaterialTheme.typography.titleLarge)
            if (onPinChannel != null) {
                Spacer(Modifier.weight(1f))
                Button(onClick = onPinChannel) { Text(if (channelPinned) "★ Закреплён" else "☆ Закрепить") }
            }
        }
        LazyRow(state = listState, contentPadding = PaddingValues(horizontal = 54.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(collections, key = { _, collection -> collection.key }) { index, collection ->
                val collectionFocusRequester = itemFocusRequesters.getOrPut(collection.key) { FocusRequester() }
                DisposableEffect(collection.key) { onDispose { itemFocusRequesters.remove(collection.key) } }
                VideoTile(
                    video = collection.cover,
                    onPlay = { if (collection.isAlbum) onOpenCollection(collection) else onPlay(collection.cover) },
                    thumbnailPath = thumbnailPaths[collection.cover.thumbnailFileId],
                    requestInitialFocus = (requestStartFocus && index == 0 && scrollStore?.shelfFocusKey(shelfKey) == null) || (collection.items.any { videoKey(it) == lastPlayedKey } && (title.startsWith("Продолжить") || title.startsWith("Новые"))),
                    collectionSize = collection.items.size,
                    displayTitle = collection.title,
                    displaySubtitle = collection.episodeSummary,
                    focusRequester = collectionFocusRequester,
                    onFocused = { scrollStore?.saveShelfFocusKey(shelfKey, collection.key) },
                    onDirection = { down ->
                        val canMove = navigation?.hasAdjacent(shelfKey, down) == true
                        if (canMove) coroutineScope.launch { navigation?.move(shelfKey, down) { targetKey -> scrollStore?.shelfFocusKey(targetKey) } }
                        canMove
                    },
                    onOpenDrawer = if (collection == collections.firstOrNull()) ({ onOpenDrawer(shelfKey, collection.key) }) else ({}),
                )
            }
        }
    }
}

@Composable private fun VideoTile(video: VideoCard, onPlay: (VideoCard) -> Unit, thumbnailPath: String? = null, requestInitialFocus: Boolean = false, collectionSize: Int = 1, displayTitle: String = video.title, displaySubtitle: String? = null, focusRequester: FocusRequester = remember { FocusRequester() }, onFocused: () -> Unit = {}, onDirection: (Boolean) -> Boolean = { false }, onOpenDrawer: () -> Unit = {}) {
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(requestInitialFocus) { if (requestInitialFocus) focusRequester.requestFocus() }
    var bitmap by remember(thumbnailPath) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(thumbnailPath) { bitmap = thumbnailPath?.let { ThumbnailCache.getOrLoad(it) } }
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, tween(180), label = "card-scale")
    val accent = listOf(Color(0xff273b73), Color(0xff4b2d68), Color(0xff214f56), Color(0xff5b3e2d))[kotlin.math.abs(video.channel.hashCode()) % 4]
    val progress = if (video.durationSec > 0) (video.progressMs.toFloat() / (video.durationSec * 1000f)).coerceIn(0f, 1f) else 0f
    Card(
        modifier = Modifier.width(320.dp).height(196.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .focusRequester(focusRequester)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && (event.key == Key.DirectionDown || event.key == Key.DirectionUp)) onDirection(event.key == Key.DirectionDown)
                else if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionLeft) { onOpenDrawer(); true }
                else false
            }
            .clickable { onPlay(video) },
        colors = CardDefaults.cardColors(containerColor = accent),
        border = if (focused) BorderStroke(3.dp, Color(0xffb7a7ff)) else null,
    ) {
        Box(Modifier.fillMaxSize()) {
            if (bitmap != null) Image(bitmap!!.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xee090b10)))))
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(38.dp).clip(CircleShape).background(Color.White.copy(alpha = .18f)), Alignment.Center) { Text("▶", color = Color.White) }
                    if (collectionSize == 1) {
                        Spacer(Modifier.width(10.dp)); Text(formatDuration(video.durationSec), color = Color(0xffe6e9f4), style = MaterialTheme.typography.labelMedium)
                    } else {
                        Spacer(Modifier.width(12.dp)); Text("$collectionSize видео", color = Color.White, style = MaterialTheme.typography.labelMedium)
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(displayTitle, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                displaySubtitle?.takeIf { it.isNotBlank() }?.let { Text(it, color = Color(0xffded8ff), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium) }
                Spacer(Modifier.height(6.dp)); Text(video.channel, color = Color(0xffc2c7d8), style = MaterialTheme.typography.labelMedium)
                if (progress > 0f) {
                    Spacer(Modifier.height(9.dp))
                    Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = .2f))) {
                        Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(Color(0xffb7a7ff)))
                    }
                }
            }
        }
    }
}

@Composable private fun CollectionScreen(collection: VideoCollection, session: TdSession, close: () -> Unit) {
    BackHandler { close() }
    val focusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val lastPlayedKey by session.lastPlayedKey.collectAsStateWithLifecycle()
    val resumeVideo = collection.items.filter { it.progressMs > 0L && !it.completed }.maxByOrNull { it.lastViewedAt } ?: collection.items.first()
    val autoAdvance by session.autoAdvance.collectAsStateWithLifecycle()
    var showDescription by remember { mutableStateOf(false) }
    val fullDescription = collection.items.mapNotNull { (it.sourceCaption ?: it.albumCaption)?.takeIf(String::isNotBlank) }.distinct().joinToString("\n\n")
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(Color(0xff101010)),
        state = listState,
        contentPadding = PaddingValues(horizontal = 54.dp, vertical = 34.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text(if (collection.isAlbum) "Альбом · ${collection.channel}" else collection.channel, color = Color.White, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text(collection.title, color = Color(0xffc2c7d8), maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (fullDescription.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Button(onClick = { showDescription = !showDescription }) { Text(if (showDescription) "Скрыть описание" else "Описание") }
                if (showDescription) Text(fullDescription, color = Color(0xffc2c7d8), modifier = Modifier.padding(top = 8.dp))
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { session.play(resumeVideo, collection.items, collection.items.indexOf(resumeVideo)) }, modifier = Modifier.focusRequester(focusRequester)) {
                    Text(if (resumeVideo.progressMs > 0L && !resumeVideo.completed) "Продолжить" else "Смотреть")
                }
                Button(onClick = session::toggleAutoAdvance) { Text(if (autoAdvance) "Автовоспроизведение: вкл" else "Автовоспроизведение: выкл") }
            }
        }
        itemsIndexed(collection.items, key = { _, video -> videoKey(video) }) { itemIndex, video ->
            val itemFocusRequester = remember { FocusRequester() }
            LaunchedEffect(lastPlayedKey, videoKey(video)) {
                if (lastPlayedKey == videoKey(video)) itemFocusRequester.requestFocus()
            }
            var focused by remember { mutableStateOf(false) }
            Card(
                modifier = Modifier.fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused }
                    .focusRequester(itemFocusRequester)
                    .clickable { session.play(video, collection.items, collection.items.indexOf(video)) },
                colors = CardDefaults.cardColors(containerColor = Color(0xff171b27)),
                border = if (focused) BorderStroke(3.dp, Color(0xffb7a7ff)) else null,
            ) {
                Column(Modifier.fillMaxWidth().padding(18.dp)) {
                    val postKey = sourcePostKey(video)
                    val previousPostKey = collection.items.getOrNull(itemIndex - 1)?.let(::sourcePostKey)
                    if (collection.forceCollection && (itemIndex == 0 || previousPostKey != postKey)) {
                        val post = collection.sourcePosts.firstOrNull { it.items.any { item -> sourcePostKey(item) == postKey } }
                        Text("Публикация · ${post?.title ?: VideoTitleFormatter.clean(video.sourceCaption).ifBlank { video.title }}${post?.episodeSummary?.let { " · $it" }.orEmpty()}", color = Color(0xffded8ff), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(8.dp))
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("${itemIndex + 1}", color = Color(0xffb7a7ff), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.width(46.dp))
                        Column(Modifier.weight(1f)) {
                            Text(if (collection.isAlbum && !collection.forceCollection) "Видео ${itemIndex + 1}" else video.title, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(4.dp)); Text(formatDuration(video.durationSec), color = Color(0xffc2c7d8))
                        }
                        Text(if (video.completed) "Просмотрено" else if (video.progressMs > 0L) "Продолжить" else "Смотреть", color = Color(0xffc2c7d8))
                    }
                }
            }
        }
    }
    LaunchedEffect(collection.key, lastPlayedKey) {
        val index = collection.items.indexOfFirst { videoKey(it) == lastPlayedKey }
        if (index >= 0) listState.scrollToItem(index + 1) else focusRequester.requestFocus()
    }
}

private fun videoKey(video: VideoCard): String = "${video.chatId}:${video.messageId}"
private fun sourcePostKey(video: VideoCard): String = if (video.albumId != 0L) "${video.chatId}:album:${video.albumId}" else videoKey(video)

private object ThumbnailCache {
    private val cache = LruCache<String, Bitmap>(24)

    suspend fun getOrLoad(path: String): Bitmap? {
        cache.get(path)?.let { return it }
        return withContext(Dispatchers.IO) { BitmapFactory.decodeFile(path) }?.also { cache.put(path, it) }
    }
}

private fun formatDuration(seconds: Int): String {
    if (seconds <= 0) return "Видео"
    val minutes = seconds / 60
    val rest = seconds % 60
    return if (minutes >= 60) "%d:%02d:%02d".format(minutes / 60, minutes % 60, rest) else "%d:%02d".format(minutes, rest)
}

@androidx.media3.common.util.UnstableApi
@Composable private fun PlayerScreen(request: TdSession.PlayRequest, session: TdSession, close: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var controlsVisible by remember { mutableStateOf(true) }
    var playerError by remember { mutableStateOf<String?>(null) }
    var showFavoritePrompt by remember { mutableStateOf(false) }
    var favoriteTarget by remember { mutableStateOf<VideoCard?>(null) }
    var resumeAfterFavorite by remember { mutableStateOf(false) }
    var playerView by remember { mutableStateOf<PlayerView?>(null) }
    var resumeAfterStop by remember { mutableStateOf(true) }
    val autoAdvance by session.autoAdvance.collectAsStateWithLifecycle()
    val favoriteKeys by session.favoriteKeys.collectAsStateWithLifecycle()
    val currentAutoAdvance by rememberUpdatedState(autoAdvance)
    val player = remember("${request.video.chatId}:${request.video.messageId}:${request.video.fileId}") { ExoPlayer.Builder(context).build().apply {
        setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        val source = ProgressiveMediaSource.Factory(TdRangeDataSource.Factory(session, request.video.fileId)).createMediaSource(MediaItem.fromUri("td://${request.video.fileId}"))
        setMediaSource(source); prepare(); playWhenReady = true; seekTo(request.positionMs)
    } }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) { playerError = "Не удалось воспроизвести поток" }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED && player.duration > 0) {
                    session.saveProgress(request.video, player.duration, player.duration)
                    if (currentAutoAdvance) session.playNext()
                }
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    DisposableEffect(lifecycleOwner, player) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    resumeAfterStop = player.isPlaying || player.playWhenReady
                    if (player.duration > 0) session.saveProgress(request.video, player.currentPosition, player.duration)
                    player.pause()
                }
                Lifecycle.Event.ON_START -> if (playerError == null && resumeAfterStop) player.playWhenReady = true
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(Unit) {
        val window = (context as? android.app.Activity)?.window
        window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    LaunchedEffect(player) {
        while (true) {
            kotlinx.coroutines.delay(5000)
            if (player.duration > 0) session.saveProgress(request.video, player.currentPosition, player.duration)
        }
    }
    DisposableEffect(player) { onDispose { if (player.duration > 0) session.saveProgress(request.video, player.currentPosition, player.duration); player.release() } }
    LaunchedEffect(request.video.chatId, request.video.messageId) { playerError = null; controlsVisible = true }
    BackHandler {
        if (controlsVisible) { playerView?.hideController(); controlsVisible = false }
        else { if (player.duration > 0) session.saveProgress(request.video, player.currentPosition, player.duration); close() }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { viewContext ->
                TvPlayerView(viewContext) {
                    favoriteTarget = request.video
                    resumeAfterFavorite = player.playWhenReady
                    player.pause()
                    showFavoritePrompt = true
                }.apply {
                    playerView = this
                    this.player = player
                    useController = true
                    controllerShowTimeoutMs = 4000
                    setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { visibility -> controlsVisible = visibility == View.VISIBLE })
                    requestFocus()
                }
            },
            update = { it.player = player },
            modifier = Modifier.fillMaxSize(),
        )
        if (playerError != null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(playerError!!, color = Color.White, style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { playerError = null; player.prepare(); player.playWhenReady = true }) { Text("Повторить") }
                        Button(onClick = close) { Text("Закрыть") }
                    }
                }
            }
        }
        AnimatedVisibility(visible = controlsVisible, enter = fadeIn(tween(160)), exit = fadeOut(tween(220)), modifier = Modifier.align(Alignment.TopCenter)) {
            Text(request.video.title, color = Color.White, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 34.dp).padding(horizontal = 230.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (showFavoritePrompt) {
            val target = favoriteTarget ?: request.video
            val targetIsFavorite = favoriteKeys.contains(videoKey(target))
            AlertDialog(
                onDismissRequest = { showFavoritePrompt = false; favoriteTarget = null; if (resumeAfterFavorite) player.playWhenReady = true },
                title = { Text(if (targetIsFavorite) "Удалить из избранного?" else "Добавить в избранное?") },
                text = { Text(target.title) },
                confirmButton = { TextButton(onClick = { session.toggleFavorite(target); showFavoritePrompt = false; favoriteTarget = null; if (resumeAfterFavorite) player.playWhenReady = true }) { Text("Да") } },
                dismissButton = { TextButton(onClick = { showFavoritePrompt = false; favoriteTarget = null; if (resumeAfterFavorite) player.playWhenReady = true }) { Text("Отмена") } },
            )
        }
    }
}

@androidx.media3.common.util.UnstableApi
private class TvPlayerView(context: android.content.Context, private val onLongCenter: () -> Unit) : PlayerView(context) {
    private var longCenterHandled = false

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount > 0) {
                if (!longCenterHandled) {
                    longCenterHandled = true
                    onLongCenter()
                }
                return true
            }
            if (event.action == android.view.KeyEvent.ACTION_UP && longCenterHandled) {
                longCenterHandled = false
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }
}
