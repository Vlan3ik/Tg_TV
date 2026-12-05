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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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

@Composable private fun TwoFactorPassword(hint: String, error: String?, submitting: Boolean, submit: (String) -> Unit) = Box(Modifier.fillMaxSize().background(TvColors.Background), Alignment.Center) {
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
        TvButton(onClick = { submit(password); password = "" }, enabled = password.isNotBlank() && !submitting) { Text(if (submitting) "Проверяем…" else "Войти") }
    }
}

@Composable private fun LoadingScreen() = Box(Modifier.fillMaxSize().background(TvColors.Background), Alignment.Center) {
    Text("Подготавливаем безопасное подключение к Telegram…", color = Color.White, style = MaterialTheme.typography.headlineSmall)
}

@Composable private fun ErrorScreen(message: String) = Box(Modifier.fillMaxSize().background(TvColors.Background), Alignment.Center) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Не удалось подключиться", color = Color.White, style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(16.dp)); Text(message, color = Color(0xffd0d0d0))
    }
}

private enum class HomeSection { HOME, PLAYLISTS, FAVORITES, SEARCH }

@Composable private fun QrLogin(link: String) = Box(Modifier.fillMaxSize().background(TvColors.Background), Alignment.Center) {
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
        "search" -> HomeSection.SEARCH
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
        selectedSection == HomeSection.SEARCH -> "search"
        selectedSection == HomeSection.PLAYLISTS -> "playlists"
        selectedSection == HomeSection.FAVORITES -> "favorites"
        normalizedQuery.isNotBlank() -> "search"
        continueCollections.isNotEmpty() -> "continue"
        else -> "new"
    }
    val favoriteCollections = videos.filter { favoriteKeys.contains(videoKey(it)) }.map { video ->
        VideoCollection("favorite:${videoKey(video)}", VideoTitleFormatter.displayTitle(video), video.channel, listOf(video), null)
    }
    val playlistCollections = groupSeriesPlaylists(allCollections).map { it.asCollection() }
    val sectionFocusTarget = when (selectedSection) {
        HomeSection.FAVORITES -> favoriteCollections.firstOrNull()?.let { "favorites" to it.key }
        HomeSection.PLAYLISTS -> playlistCollections.firstOrNull()?.let { "playlists" to it.key }
        HomeSection.SEARCH -> searchCollections.firstOrNull()?.let { "search" to it.key }
        HomeSection.HOME -> when {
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
        HomeSection.SEARCH -> searchCollections
        HomeSection.HOME -> allCollections
    }
    val channelGroups = videos.groupBy { it.chatId }.toList().sortedWith(compareByDescending<Pair<Long, List<VideoCard>>> { pinnedChatIds.contains(it.first) }.thenBy { it.second.first().channel })
    val logicalShelfKeys = when (selectedSection) {
        HomeSection.PLAYLISTS -> listOf("playlists")
        HomeSection.FAVORITES -> listOf("favorites")
        HomeSection.SEARCH -> if (searchCollections.isEmpty()) emptyList() else listOf("search")
        HomeSection.HOME -> buildList {
            if (continueCollections.isNotEmpty()) add("continue")
            if (newCollections.isNotEmpty()) add("new")
            if (historyCollections.isNotEmpty()) add("history")
            if (allCollections.isNotEmpty()) add("all")
            addAll(channelGroups.map { "channel:" + it.first })
        }
    }
    LaunchedEffect(logicalShelfKeys, selectedFolderId, selectedSection) {
        val offset = if (selectedSection == HomeSection.SEARCH) 2 else 1
        shelfNavigation.configure(homeListState, logicalShelfKeys.mapIndexed { index, key -> ShelfNavigation.Target(key, index + offset) })
    }
    BackHandler(enabled = !drawerOpen) { drawerOpen = true }
    LaunchedEffect(drawerOpen) {
        if (!drawerOpen) drawerReturn?.let { (shelfKey, collectionKey) ->
            shelfNavigation.restore(shelfKey, collectionKey)
            drawerReturn = null
        }
    }
    val openedCollection = openedCollectionKey?.let { key -> allCollections.firstOrNull { it.key == key } ?: playlistCollections.firstOrNull { it.key == key } ?: favoriteCollections.firstOrNull { it.key == key } }
    if (openedCollection != null) {
        CollectionScreen(openedCollection, session, session::closeCollection)
        return
    }
    val openDrawer: (String, String) -> Unit = { shelf, key -> drawerReturn = shelf to key; drawerOpen = true }
    val sectionTitle = when (selectedSection) {
        HomeSection.HOME -> "Ваша видеотека"
        HomeSection.PLAYLISTS -> "Плейлисты"
        HomeSection.FAVORITES -> "Избранное"
        HomeSection.SEARCH -> "Поиск"
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xff142332), TvColors.Background), endY = 700f))) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(), state = homeListState,
            contentPadding = PaddingValues(top = 28.dp, bottom = 40.dp),
        ) {
            item(key = "header") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 48.dp).padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("TELEGRAM / ТВ", color = TvColors.Accent, style = MaterialTheme.typography.labelMedium, letterSpacing = 2.sp)
                        Spacer(Modifier.height(6.dp))
                        Text(sectionTitle, color = TvColors.Text, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(selectedFolderTitle ?: "Папка не выбрана", color = TvColors.Text, style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(6.dp))
                        Text("← Меню    ·    OK Смотреть", color = TvColors.Muted, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            when (selectedSection) {
                HomeSection.SEARCH -> {
                    item(key = "search-input") {
                        val searchFocus = remember { FocusRequester() }
                        LaunchedEffect(Unit) { searchFocus.requestFocus() }
                        OutlinedTextField(
                            value = searchQuery, onValueChange = session::setSearchQuery, singleLine = true,
                            placeholder = { Text("Название, канал или описание") },
                            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                            trailingIcon = if (searchQuery.isNotEmpty()) ({ TextButton(onClick = { session.setSearchQuery("") }) { Text("Сбросить") } }) else null,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.padding(horizontal = 48.dp, vertical = 10.dp).fillMaxWidth().focusRequester(searchFocus)
                                .onPreviewKeyEvent { event -> if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionLeft) { drawerOpen = true; true } else false },
                        )
                    }
                    if (normalizedQuery.isBlank()) item { EmptySection("Найдите, что посмотреть", "Введите часть названия, имя канала или слова из описания.") }
                    else if (searchCollections.isEmpty()) item { EmptySection("Ничего не найдено", "Попробуйте другое название или более короткий запрос.") }
                    else item(key = "search") { VideoRow("Найдено: " + searchCollections.size, searchCollections, thumbnailPaths, session::play, { session.openCollection(it.key) }, session::loadMoreAll, lastPlayedKey, scrollStore = session, navigation = shelfNavigation, shelfKey = "search", onOpenDrawer = openDrawer) }
                }
                HomeSection.FAVORITES -> {
                    if (favoriteCollections.isEmpty()) item { EmptySection("Сохраните любимые видео", "Во время просмотра удерживайте OK, чтобы добавить видео в избранное. Назад — открыть меню.") }
                    else item(key = "favorites") { VideoRow("Сохранённые видео", favoriteCollections, thumbnailPaths, session::play, { session.openCollection(it.key) }, {}, lastPlayedKey, scrollStore = session, navigation = shelfNavigation, shelfKey = "favorites", requestStartFocus = initialFocusShelf == "favorites", onOpenDrawer = openDrawer) }
                }
                HomeSection.PLAYLISTS -> {
                    if (playlistCollections.isEmpty()) item { EmptySection("Здесь будут ваши плейлисты", "Публикации с одинаковым названием из одного канала собираются вместе. Назад — открыть меню.") }
                    else item(key = "playlists") { VideoRow("Смотрите по порядку", playlistCollections, thumbnailPaths, session::play, { session.openCollection(it.key) }, {}, lastPlayedKey, scrollStore = session, navigation = shelfNavigation, shelfKey = "playlists", requestStartFocus = initialFocusShelf == "playlists", onOpenDrawer = openDrawer) }
                }
                HomeSection.HOME -> {
                    if (videos.isEmpty()) item(key = "empty") {
                        EmptySection(if (catalogState is ru.kiiy.telegramtv.td.CatalogState.Loading) "Собираем вашу видеотеку…" else "Пока нет видео", "Откройте меню кнопкой Назад, выберите папку Telegram или обновите библиотеку.")
                    }
                    if (continueCollections.isNotEmpty()) item(key = "continue") { VideoRow("Продолжить просмотр", continueCollections, thumbnailPaths, session::play, { session.openCollection(it.key) }, session::loadMoreAll, lastPlayedKey, scrollStore = session, navigation = shelfNavigation, shelfKey = "continue", requestStartFocus = initialFocusShelf == "continue", onOpenDrawer = openDrawer) }
                    if (newCollections.isNotEmpty()) item(key = "new") { VideoRow("Новое для вас", newCollections, thumbnailPaths, session::play, { session.openCollection(it.key) }, session::loadMoreAll, lastPlayedKey, scrollStore = session, navigation = shelfNavigation, shelfKey = "new", requestStartFocus = initialFocusShelf == "new", onOpenDrawer = openDrawer) }
                    if (historyCollections.isNotEmpty()) item(key = "history") { VideoRow("Вы смотрели", historyCollections, thumbnailPaths, session::play, { session.openCollection(it.key) }, session::loadMoreAll, lastPlayedKey, scrollStore = session, navigation = shelfNavigation, shelfKey = "history", onOpenDrawer = openDrawer) }
                    if (allCollections.isNotEmpty()) item(key = "all") { VideoRow("Вся видеотека", allCollections, thumbnailPaths, session::play, { session.openCollection(it.key) }, session::loadMoreAll, lastPlayedKey, scrollStore = session, navigation = shelfNavigation, shelfKey = "all", onOpenDrawer = openDrawer) }
                    channelGroups.forEach { (chatId, items) ->
                        item(key = "channel:" + chatId) { VideoRow(items.first().channel, groupVideoCollections(items), thumbnailPaths, session::play, { session.openCollection(it.key) }, { session.loadMoreChannel(chatId) }, lastPlayedKey, onPinChannel = { session.togglePinnedChannel(chatId) }, channelPinned = pinnedChatIds.contains(chatId), shelfKey = "channel:" + chatId, scrollStore = session, navigation = shelfNavigation, onOpenDrawer = openDrawer) }
                    }
                }
            }
        }
        if (drawerOpen) Dialog(onDismissRequest = { drawerOpen = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxHeight().width(280.dp).background(TvColors.Background).padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("TELEGRAM / ТВ", color = TvColors.Accent, style = MaterialTheme.typography.labelLarge, letterSpacing = 2.sp, modifier = Modifier.padding(vertical = 18.dp))
                    val menuItems = listOf(
                        Triple(HomeSection.HOME, "Главная", Icons.Outlined.Home),
                        Triple(HomeSection.SEARCH, "Поиск", Icons.Outlined.Search),
                        Triple(HomeSection.PLAYLISTS, "Плейлисты", Icons.Outlined.VideoLibrary),
                        Triple(HomeSection.FAVORITES, "Избранное", Icons.Outlined.FavoriteBorder),
                    )
                    menuItems.forEach { (section, label, icon) ->
                        val selected = section == selectedSection
                        TvButton(
                            onClick = { if (!selected) { drawerReturn = null; focusedSection = null; session.setHomeSection(section.name.lowercase()) }; drawerOpen = false },
                            selected = selected,
                            modifier = Modifier.fillMaxWidth().then(if (selected) Modifier.focusRequester(drawerHomeFocus) else Modifier)
                                .onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight) { drawerOpen = false; true } else false },
                        ) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(14.dp)); Text(label, Modifier.weight(1f)) }
                    }
                    Spacer(Modifier.weight(1f))
                    Text(selectedFolderTitle?.let { "Папка: " + it } ?: "Выберите папку", color = TvColors.Muted, style = MaterialTheme.typography.bodySmall)
                    TvButton(onClick = { drawerOpen = false; showFolderChooser = true }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Outlined.FolderOpen, null, Modifier.size(20.dp)); Spacer(Modifier.width(14.dp)); Text("Библиотека", Modifier.weight(1f)) }
                    TvButton(onClick = session::refresh, enabled = selectedFolderId != null && catalogState !is ru.kiiy.telegramtv.td.CatalogState.Loading, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Outlined.Refresh, null, Modifier.size(20.dp)); Spacer(Modifier.width(14.dp)); Text(if (catalogState is ru.kiiy.telegramtv.td.CatalogState.Loading) "Обновляем…" else "Обновить", Modifier.weight(1f)) }
                    Text("→ Вернуться к видео", color = TvColors.Muted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 10.dp))
                }
                LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos { }; runCatching { drawerHomeFocus.requestFocus() } }
            }
        }
        if (showFolderChooser || selectedFolderId == null) Dialog(onDismissRequest = { showFolderChooser = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                FolderChooser(folders, selectedFolderId, { folder -> session.selectFolder(folder); showFolderChooser = false }, diagnostic, session::clearMediaCache, session::logout)
            }
        }
    }
}

@Composable private fun FolderChooser(folders: List<TdSession.Folder>, selectedId: Int?, select: (TdSession.Folder) -> Unit, diagnostic: String, clearCache: () -> Unit, logout: () -> Unit) = Card(Modifier.padding(horizontal = 48.dp).fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xff151823))) {
    var confirmLogout by remember { mutableStateOf(false) }
    Column(Modifier.padding(24.dp)) {
        Text(if (folders.isEmpty()) "Ищем папки Telegram…" else "Выбери папку для просмотра", color = Color.White, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        if (folders.isEmpty()) Text(diagnostic, color = Color(0xffaeb5c9)) else LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(folders) { folder -> TvButton(onClick = { select(folder) }) { Text(if (folder.id == selectedId) "✓ ${folder.title}" else folder.title) } }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvButton(onClick = clearCache) { Text("Очистить кэш") }
            TvButton(onClick = { confirmLogout = true }) { Text("Выйти") }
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

@Composable private fun EmptyLibrary(diagnostic: String, onRetry: () -> Unit) = Card(Modifier.padding(horizontal = 48.dp).fillMaxWidth()) {
    Column(Modifier.padding(24.dp)) {
        Text("Выбери папку Telegram", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(diagnostic)
        Spacer(Modifier.height(14.dp)); TvButton(onClick = onRetry) { Text("Повторить") }
    }
}

@Composable private fun EmptySection(title: String, message: String) = Card(Modifier.padding(horizontal = 48.dp).fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xff151823))) {
    Column(Modifier.padding(24.dp)) {
        Text(title, color = TvColors.Text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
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
    Column(Modifier.padding(top = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = TvColors.Text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
            if (onPinChannel != null) {
                Spacer(Modifier.weight(1f))
                TvButton(onClick = onPinChannel) { Text(if (channelPinned) "★ Закреплён" else "☆ Закрепить") }
            }
        }
        LazyRow(state = listState, contentPadding = PaddingValues(horizontal = 48.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            itemsIndexed(collections, key = { _, collection -> collection.key }) { index, collection ->
                val collectionFocusRequester = itemFocusRequesters.getOrPut(collection.key) { FocusRequester() }
                DisposableEffect(collection.key) { onDispose { itemFocusRequesters.remove(collection.key) } }
                VideoTile(
                    video = collection.cover,
                    onPlay = { if (collection.isAlbum) onOpenCollection(collection) else onPlay(collection.cover) },
                    thumbnailPath = thumbnailPaths[collection.cover.thumbnailFileId],
                    requestInitialFocus = requestStartFocus && collection.key == (scrollStore?.shelfFocusKey(shelfKey) ?: collections.firstOrNull()?.key),
                    collectionSize = collection.items.size,
                    displayTitle = collection.title,
                    displaySubtitle = if (collection.forceCollection) collection.episodeSummary else VideoTitleFormatter.metadata(collection.cover) ?: collection.episodeSummary,
                    onThumbnailNeeded = { collection.cover.thumbnailFileId?.let { scrollStore?.loadThumbnail(it) } },
                    onThumbnailInvalid = { collection.cover.thumbnailFileId?.let { scrollStore?.invalidateThumbnail(it) } },
                    focusRequester = collectionFocusRequester,
                    onFocused = { scrollStore?.saveShelfFocusKey(shelfKey, collection.key) },
                    onDirection = { down ->
                        val canMove = navigation?.hasAdjacent(shelfKey, down) == true
                        if (canMove) coroutineScope.launch { navigation?.move(shelfKey, down) { targetKey -> scrollStore?.shelfFocusKey(targetKey) } }
                        canMove
                    },
                    onOpenDrawer = if (index == 0) ({ onOpenDrawer(shelfKey, collection.key) }) else null,
                )
            }
        }
    }
}

@Composable private fun VideoTile(
    video: VideoCard, onPlay: (VideoCard) -> Unit, thumbnailPath: String? = null,
    requestInitialFocus: Boolean = false, collectionSize: Int = 1,
    displayTitle: String = VideoTitleFormatter.displayTitle(video), displaySubtitle: String? = null,
    focusRequester: FocusRequester = remember { FocusRequester() }, onFocused: () -> Unit = {},
    onDirection: (Boolean) -> Boolean = { false }, onOpenDrawer: (() -> Unit)? = null,
    onThumbnailNeeded: () -> Unit = {}, onThumbnailInvalid: () -> Unit = {},
) {
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(requestInitialFocus) { if (requestInitialFocus) runCatching { focusRequester.requestFocus() } }
    var bitmap by remember(thumbnailPath) { mutableStateOf<Bitmap?>(null) }
    val currentNeeded by rememberUpdatedState(onThumbnailNeeded)
    val currentInvalid by rememberUpdatedState(onThumbnailInvalid)
    LaunchedEffect(thumbnailPath, video.thumbnailFileId) {
        if (thumbnailPath == null) {
            repeat(3) { currentNeeded(); kotlinx.coroutines.delay(6000) }
        } else {
            bitmap = ThumbnailCache.getOrLoad(thumbnailPath)
            if (bitmap == null) currentInvalid()
        }
    }
    val scale by animateFloatAsState(if (focused) 1.035f else 1f, tween(150), label = "card-scale")
    val progress = if (video.durationSec > 0) (video.progressMs.toFloat() / (video.durationSec * 1000f)).coerceIn(0f, 1f) else 0f
    Column(
        modifier = Modifier.width(252.dp).height(250.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(12.dp))
            .background(if (focused) Color(0xff203341) else Color.Transparent)
            .border(if (focused) 2.dp else 0.dp, if (focused) TvColors.Accent else Color.Transparent, RoundedCornerShape(12.dp))
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .focusRequester(focusRequester)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && (event.key == Key.DirectionDown || event.key == Key.DirectionUp)) onDirection(event.key == Key.DirectionDown)
                else if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionLeft && onOpenDrawer != null) { onOpenDrawer(); true }
                else false
            }
            .clickable { onPlay(video) },
    ) {
        Box(Modifier.fillMaxWidth().height(142.dp).clip(RoundedCornerShape(10.dp)).background(TvColors.Surface)) {
            val image = bitmap
            if (image != null) Image(image.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = if (image.width < image.height) ContentScale.Fit else ContentScale.Crop)
            else Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Outlined.PlayCircleOutline, null, Modifier.size(36.dp), tint = TvColors.Muted.copy(alpha = .5f))
                Spacer(Modifier.height(6.dp))
                Text(video.channel, color = TvColors.Muted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .4f)))))
            Text(if (collectionSize > 1) "$collectionSize видео" else formatDuration(video.durationSec),
                color = Color.White, style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = .7f)).padding(horizontal = 6.dp, vertical = 3.dp))
            if (progress > 0f) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = .15f))) {
                Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(TvColors.Accent))
            }
        }
        Column(Modifier.padding(horizontal = 10.dp, vertical = 10.dp)) {
            Text(displayTitle, color = TvColors.Text, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall, lineHeight = 20.sp)
            Spacer(Modifier.height(5.dp))
            Text(displaySubtitle ?: video.channel, color = if (focused) TvColors.Accent else TvColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
            if (displaySubtitle != null) Text(video.channel, color = TvColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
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
        modifier = Modifier.fillMaxSize().background(TvColors.Background),
        state = listState,
        contentPadding = PaddingValues(horizontal = 48.dp, vertical = 34.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            TvButton(onClick = close) { Icon(Icons.Outlined.ArrowBack, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("К видеотеке") }
            Spacer(Modifier.height(20.dp))
            Text(collection.channel, color = TvColors.Accent, style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(8.dp))
            Text(collection.title, color = TvColors.Text, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.dp))
            Text(listOfNotNull(collection.episodeSummary, collection.items.size.toString() + " видео").joinToString(" · "), color = TvColors.Muted)
            if (fullDescription.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                TvButton(onClick = { showDescription = !showDescription }) { Text(if (showDescription) "Скрыть описание" else "Описание") }
                if (showDescription) Text(fullDescription, color = TvColors.Muted, modifier = Modifier.padding(top = 8.dp))
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvButton(onClick = { session.play(resumeVideo, collection.items, collection.items.indexOf(resumeVideo)) }, modifier = Modifier.focusRequester(focusRequester)) {
                    Text(if (resumeVideo.progressMs > 0L && !resumeVideo.completed) "Продолжить" else "Смотреть")
                }
                TvButton(onClick = session::toggleAutoAdvance) { Text(if (autoAdvance) "Автовоспроизведение: вкл" else "Автовоспроизведение: выкл") }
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
                colors = CardDefaults.cardColors(containerColor = if (focused) Color(0xff203341) else TvColors.Surface),
                border = if (focused) BorderStroke(3.dp, TvColors.Accent) else null,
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
                        Text("${itemIndex + 1}", color = TvColors.Accent, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.width(46.dp))
                        Column(Modifier.weight(1f)) {
                            Text(VideoTitleFormatter.itemTitle(video, itemIndex, collection.isAlbum), color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(4.dp)); Text(listOfNotNull(formatDuration(video.durationSec), VideoTitleFormatter.metadata(video)).joinToString(" · "), color = TvColors.Muted)
                        }
                        Text(if (video.completed) "Просмотрено" else if (video.progressMs > 0L) "Продолжить" else "Смотреть", color = TvColors.Muted)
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
    // Bound decoded memory by bytes; file identity changes after TDLib re-downloads.
    private val cache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }
    suspend fun getOrLoad(path: String): Bitmap? = withContext(Dispatchers.IO) {
        val file = File(path)
        if (!file.isFile || file.length() == 0L) return@withContext null
        val key = path + ":" + file.length() + ":" + file.lastModified()
        cache.get(key)?.let { return@withContext it }
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
            val options = BitmapFactory.Options().apply {
                inSampleSize = 1
                while (bounds.outWidth / inSampleSize > 1008 || bounds.outHeight / inSampleSize > 568) inSampleSize *= 2
            }
            BitmapFactory.decodeFile(path, options)?.also { cache.put(key, it) }
        }.getOrNull()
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
                        TvButton(onClick = { playerError = null; player.prepare(); player.playWhenReady = true }) { Text("Повторить") }
                        TvButton(onClick = close) { Text("Закрыть") }
                    }
                }
            }
        }
        AnimatedVisibility(visible = controlsVisible, enter = fadeIn(tween(160)), exit = fadeOut(tween(220)), modifier = Modifier.align(Alignment.TopCenter)) {
            Text(VideoTitleFormatter.displayTitle(request.video), color = Color.White, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 34.dp).padding(horizontal = 230.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (showFavoritePrompt) {
            val target = favoriteTarget ?: request.video
            val targetIsFavorite = favoriteKeys.contains(videoKey(target))
            AlertDialog(
                onDismissRequest = { showFavoritePrompt = false; favoriteTarget = null; if (resumeAfterFavorite) player.playWhenReady = true },
                title = { Text(if (targetIsFavorite) "Удалить из избранного?" else "Добавить в избранное?") },
                text = { Text(VideoTitleFormatter.displayTitle(target)) },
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
