package ru.kiiy.telegramtv.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import ru.kiiy.telegramtv.player.TdRangeDataSource
import java.io.File
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix
import ru.kiiy.telegramtv.data.VideoCard
import ru.kiiy.telegramtv.td.LoginState
import ru.kiiy.telegramtv.td.TdSession

@Composable
fun TelegramVideoTvApp(context: Context) {
    val session = remember { TdSession(context) }
    DisposableEffect(session) { session.start(); onDispose { session.close() } }
    val playPath by session.playPath.collectAsState()
    if (playPath != null) { PlayerScreen(playPath!!, session, session::closePlayer); return }
    when (val state = session.login.collectAsState().value) {
        is LoginState.Qr -> QrLogin(state.link)
        is LoginState.Password -> TwoFactorPassword(state.hint, state.error, session::submitTwoFactorPassword)
        LoginState.Ready -> VideoHome(session)
        is LoginState.Error -> ErrorScreen(state.message)
        else -> LoadingScreen()
    }
}

@Composable private fun TwoFactorPassword(hint: String, error: String?, submit: (String) -> Unit) = Box(Modifier.fillMaxSize().background(Color(0xff101010)), Alignment.Center) {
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
        Button(onClick = { submit(password); password = "" }, enabled = password.isNotBlank()) { Text("Войти") }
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

@Composable private fun QrLogin(link: String) = Box(Modifier.fillMaxSize().background(Color(0xff101010)), Alignment.Center) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Войти в Telegram", color = Color.White, style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(24.dp))
        Image(bitmap = remember(link) { qrBitmap(link).asImageBitmap() }, contentDescription = "QR-код входа", modifier = Modifier.size(300.dp).background(Color.White).padding(10.dp))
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
    val folders by session.folders.collectAsState()
    val selectedFolderId by session.selectedFolderId.collectAsState()
    val videos by session.videos.collectAsState()
    val diagnostic by session.diagnostic.collectAsState()
    Column(Modifier.fillMaxSize().background(Color(0xff101010)).padding(top = 30.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 54.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Telegram Video TV", color = Color.White, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.weight(1f))
            Button(onClick = { /* search UI follows video index */ }) { Text("⌕ Поиск") }
            Spacer(Modifier.width(12.dp)); Button(onClick = session::refresh, enabled = selectedFolderId != null) { Text("↻ Обновить") }
        }
        Spacer(Modifier.height(30.dp))
        if (selectedFolderId == null) FolderChooser(folders, session::selectFolder, diagnostic) else if (videos.isEmpty()) EmptyLibrary(diagnostic)
        VideoRow("Новые видео", videos.take(15), session::play)
        videos.groupBy { it.channel }.forEach { (channel, items) -> VideoRow(channel, items.take(15), session::play) }
        VideoRow("Солянка", videos.shuffled().take(15), session::play); VideoRow("История просмотра", emptyList(), session::play)
    }
}

@Composable private fun FolderChooser(folders: List<TdSession.Folder>, select: (TdSession.Folder) -> Unit, diagnostic: String) = Card(Modifier.padding(horizontal = 54.dp).fillMaxWidth()) {
    Column(Modifier.padding(24.dp)) {
        Text("Загружаем видеопосты из выбранной папки…", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        if (folders.isEmpty()) Text(diagnostic) else LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(folders) { folder -> Button(onClick = { select(folder) }) { Text(folder.title) } }
        }
    }
}

@Composable private fun EmptyLibrary(diagnostic: String) = Card(Modifier.padding(horizontal = 54.dp).fillMaxWidth()) {
    Column(Modifier.padding(24.dp)) {
        Text("Выбери папку Telegram", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(diagnostic)
    }
}

@Composable private fun VideoRow(title: String, videos: List<VideoCard>, onPlay: (VideoCard) -> Unit) {
    Column(Modifier.padding(top = 22.dp)) {
        Text(title, color = Color.White, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 54.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 54.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(videos) { video -> VideoTile(video, onPlay) }
        }
    }
}

@Composable private fun VideoTile(video: VideoCard, onPlay: (VideoCard) -> Unit) = Card(Modifier.width(260.dp).height(160.dp).focusable().clickable { onPlay(video) }) {
    Column(Modifier.padding(12.dp)) {
        Text(video.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.weight(1f)); Text(video.channel, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable private fun PlayerScreen(path: String, session: TdSession, close: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val player = remember(path) { ExoPlayer.Builder(context).build().apply {
        val source = ProgressiveMediaSource.Factory(TdRangeDataSource.Factory(session, path.toInt())).createMediaSource(MediaItem.fromUri("td://$path"))
        setMediaSource(source); prepare(); playWhenReady = true
    } }
    DisposableEffect(player) { onDispose { player.release() } }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { PlayerView(it).apply { this.player = player; useController = true } }, modifier = Modifier.fillMaxSize())
        Button(onClick = close, modifier = Modifier.align(Alignment.TopStart).padding(24.dp)) { Text("Назад") }
    }
}
