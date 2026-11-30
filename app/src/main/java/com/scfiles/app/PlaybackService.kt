package com.scfiles.app

import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/** Holds the session of the player that is on screen right now. */
object PlaybackHolder {
    @Volatile var session: MediaSession? = null
    @Volatile var service: PlaybackService? = null
}

/**
 * Shows the media notification (play / pause / seek), lock-screen and Bluetooth / headset controls
 * for the video that is playing, and lets audio keep going when the screen turns off.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    override fun onCreate() {
        super.onCreate()
        PlaybackHolder.service = this
        PlaybackHolder.session?.let { runCatching { addSession(it) } }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = PlaybackHolder.session

    override fun onDestroy() {
        if (PlaybackHolder.service === this) PlaybackHolder.service = null
        super.onDestroy()
    }
}
