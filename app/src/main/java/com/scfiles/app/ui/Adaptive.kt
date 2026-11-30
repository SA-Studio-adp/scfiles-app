package com.scfiles.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Sizes that adapt to phone / tablet and portrait / landscape. Recomputed automatically when the screen rotates. */
data class Layout(val widthDp: Int, val heightDp: Int) {
    val landscape: Boolean get() = widthDp > heightDp
    val tablet: Boolean get() = widthDp >= 600
    val large: Boolean get() = widthDp >= 840
    val posterWidth: Dp get() = when { large -> 170.dp; tablet -> 145.dp; else -> 120.dp }
    val collectionWidth: Dp get() = when { large -> 340.dp; tablet -> 290.dp; else -> 240.dp }
    val gridMin: Dp get() = when { large -> 150.dp; tablet -> 135.dp; else -> 110.dp }
    /** text-heavy screens (detail, settings...) stay a comfortable reading width on big screens */
    val contentMax: Dp get() = if (tablet) 760.dp else 4000.dp
}

@Composable
fun rememberLayout(): Layout {
    val c = LocalConfiguration.current
    return Layout(c.screenWidthDp, c.screenHeightDp)
}
