package com.scfiles.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/** Live colours: changing them in Settings recolours the whole app at once. */
object Palette {
    var amber by mutableStateOf(Color(0xFFF5C518))
    var bg by mutableStateOf(Color(0xFF0B0B12))
    var surface1 by mutableStateOf(Color(0xFF14141F))
    var surface2 by mutableStateOf(Color(0xFF1C1C2A))
}

val Bg: Color get() = Palette.bg
val Surface1: Color get() = Palette.surface1
val Surface2: Color get() = Palette.surface2
val Amber: Color get() = Palette.amber          // the accent colour
val TextC = Color(0xFFEDEDF5)
val Muted = Color(0xFF9A9AB0)

@Composable
fun SCTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Amber, onPrimary = Color.Black,
            background = Bg, onBackground = TextC,
            surface = Surface1, onSurface = TextC,
            surfaceVariant = Surface2, onSurfaceVariant = Muted,
        ),
        content = content,
    )
}
