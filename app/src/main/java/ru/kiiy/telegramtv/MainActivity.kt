package ru.kiiy.telegramtv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import ru.kiiy.telegramtv.ui.TelegramVideoTvApp

@androidx.media3.common.util.UnstableApi
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Color(0xffb7a7ff), onPrimary = Color(0xff1a1230),
                secondary = Color(0xff9ed8d2), background = Color(0xff090b10), surface = Color(0xff151823),
            )) { TelegramVideoTvApp() }
        }
    }
}
