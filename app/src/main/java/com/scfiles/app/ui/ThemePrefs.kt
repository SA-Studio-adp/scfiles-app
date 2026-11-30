package com.scfiles.app.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/** Theme is stored synchronously (SharedPreferences) so the right colours are used from the very first frame. */
object ThemePrefs {
    val accents: List<Pair<String, Long>> = listOf(
        "Gold" to 0xFFF5C518, "Red" to 0xFFFF5A5F, "Blue" to 0xFF4DA3FF,
        "Green" to 0xFF3DDC97, "Purple" to 0xFFB388FF, "Pink" to 0xFFFF7EB6,
    )
    private lateinit var sp: SharedPreferences

    var mode by mutableIntStateOf(0)          // 0 = default dark, 1 = AMOLED black
        private set
    var accent by mutableIntStateOf(0)        // index into [accents]
        private set

    fun load(ctx: Context) {
        sp = ctx.getSharedPreferences("theme", Context.MODE_PRIVATE)
        mode = sp.getInt("mode", 0)
        accent = sp.getInt("accent", 0).coerceIn(accents.indices)
        apply()
    }

    fun set(newMode: Int, newAccent: Int) {
        mode = newMode
        accent = newAccent.coerceIn(accents.indices)
        sp.edit().putInt("mode", mode).putInt("accent", accent).apply()
        apply()
    }

    private fun apply() {
        Palette.amber = Color(accents[accent].second)
        if (mode == 1) {
            Palette.bg = Color(0xFF000000); Palette.surface1 = Color(0xFF0D0D0D); Palette.surface2 = Color(0xFF1A1A1A)
        } else {
            Palette.bg = Color(0xFF0B0B12); Palette.surface1 = Color(0xFF14141F); Palette.surface2 = Color(0xFF1C1C2A)
        }
    }
}
