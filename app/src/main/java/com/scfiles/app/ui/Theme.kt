package com.scfiles.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Bg = Color(0xFF0B0B12)
val Surface1 = Color(0xFF14141F)
val Surface2 = Color(0xFF1C1C2A)
val Amber = Color(0xFFF5C518)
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
