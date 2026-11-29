package com.scfiles.app.ui

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.os.Build
import android.util.Rational
import androidx.compose.runtime.mutableStateOf

/** Shared between the activity (Home button / PiP callbacks) and the player screen. */
object Pip {
    /** true while a local video is actually playing: only then Home shrinks it into a window */
    @Volatile var canEnter = false
    @Volatile var aspect = Rational(16, 9)
    val inPip = mutableStateOf(false)

    fun setAspect(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        val r = w.toFloat() / h
        aspect = when {                                   // Android only accepts ratios between 1:2.39 and 2.39:1
            r > 2.39f -> Rational(239, 100)
            r < 0.42f -> Rational(42, 100)
            else -> Rational(w, h)
        }
    }

    fun enter(act: Activity): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        if (!act.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return false
        return runCatching {
            act.enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(aspect).build())
        }.getOrDefault(false)
    }
}
