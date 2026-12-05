package ru.kiiy.telegramtv.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

internal object TvColors {
    val Background = Color(0xff0a1018)
    val Surface = Color(0xff17212e)
    val Muted = Color(0xff94a5b8)
    val Accent = Color(0xff8fe3d0)
    val Text = Color(0xfff3f6fa)
}

@Composable
fun TelegramTvTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = darkColorScheme(
        primary = TvColors.Accent, onPrimary = TvColors.Background,
        secondary = TvColors.Accent, background = TvColors.Background,
        surface = TvColors.Surface, onSurface = TvColors.Text,
        surfaceVariant = TvColors.Surface, onSurfaceVariant = TvColors.Muted,
        outline = Color(0xff405166),
    ), content = content)
}

/** A quiet resting state and an unambiguous D-pad focus, shared by every action. */
@Composable
internal fun TvButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Button(
        onClick = onClick, enabled = enabled,
        modifier = modifier.heightIn(min = 44.dp).onFocusChanged { focused = it.isFocused },
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
        border = if (focused) BorderStroke(2.dp, TvColors.Accent) else null,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (focused) TvColors.Text else if (selected) Color(0xff25473f) else TvColors.Surface,
            contentColor = if (focused) TvColors.Background else if (selected) TvColors.Accent else TvColors.Text,
            disabledContainerColor = TvColors.Surface.copy(alpha = .5f),
            disabledContentColor = TvColors.Muted,
        ), content = content,
    )
}
