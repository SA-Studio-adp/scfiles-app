package com.scfiles.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity   // FragmentActivity: needed by the Cast chooser dialog
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.scfiles.app.ui.AppNav
import com.scfiles.app.ui.Pip
import com.scfiles.app.ui.SCTheme

class MainActivity : AppCompatActivity() {
    private var link by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) link = intent?.data      // opened from a shared link
        setContent { SCTheme { AppNav(link) { link = null } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        link = intent.data                                       // app already running, new link tapped
    }

    /** Home button while a video is playing: keep watching in a small window. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Pip.canEnter) Pip.enter(this)
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode)
        Pip.inPip.value = isInPictureInPictureMode
    }
}
