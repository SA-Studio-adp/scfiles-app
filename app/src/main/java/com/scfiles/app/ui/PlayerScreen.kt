package com.scfiles.app.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaSession
import com.scfiles.app.PlaybackHolder
import com.scfiles.app.PlaybackService
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.cast.CastPlayer
import androidx.media3.cast.SessionAvailabilityListener
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.mediarouter.app.MediaRouteButton
import com.google.android.gms.cast.framework.CastButtonFactory
import com.google.android.gms.cast.framework.CastContext
import com.scfiles.app.R
import com.scfiles.app.data.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt

private fun Context.findActivity(): Activity? {
    var c = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}

private class Playable(
    val title: String,
    val sources: List<Source>,
    val subs: Map<String, String>,
    val next: Pair<Int, Int>?,
    val nextSources: List<Source>,
    val tmdbId: Long?,
    val isSeries: Boolean,
)

private fun resolve(cat: Catalog, id: String, season: Int, episode: Int): Playable? {
    if (season > 0) {
        val s = cat.seriesById(id) ?: return null
        val sn = s.seasons.firstOrNull { it.season_number == season } ?: return null
        val ep = sn.episodes.firstOrNull { it.ep_number == episode } ?: return null
        val nextEp = sn.episodes.filter { it.ep_number > episode }.minByOrNull { it.ep_number }
        return Playable("${prettyTitle(id)} · S$season E$episode", ep.sources, ep.subs, nextEp?.let { season to it.ep_number }, nextEp?.sources.orEmpty(), s.tmdbId, true)
    }
    val m = cat.movie(id) ?: cat.collectionMovie(id) ?: return null
    return Playable(prettyTitle(id), m.sources, m.subtitles.orEmpty().filterValues { it.isNotBlank() }, null, emptyList(), m.tmdbId, false)
}

/** cap 0 = best available; otherwise the best quality up to [cap] p (or the lowest one when everything is above it). */
private fun pickQuality(sources: List<Source>, cap: Int): Int {
    if (cap <= 0) return sources.first().quality
    return sources.firstOrNull { it.quality <= cap }?.quality ?: sources.last().quality
}

private val langNames = mapOf("en" to "English", "ta" to "Tamil", "hi" to "Hindi", "te" to "Telugu", "ml" to "Malayalam", "kn" to "Kannada")

private class ExtSub(val lang: String, val label: String, val cues: List<SubCue>)
private class EmbTrack(val group: Tracks.Group, val index: Int, val label: String, val lang: String?) {
    val isEnglish get() = lang?.startsWith("en", ignoreCase = true) == true || label.contains("english", ignoreCase = true)
}

/** Subtitles are ON by default: English first (file, then in-video), otherwise the first track there is. */
private fun defaultChoice(ext: List<ExtSub>, emb: List<EmbTrack>): SubChoice? {
    ext.indexOfFirst { it.lang == "en" }.takeIf { it >= 0 }?.let { return SubChoice.Ext(it) }
    emb.indexOfFirst { it.isEnglish }.takeIf { it >= 0 }?.let { return SubChoice.Emb(it) }
    if (ext.isNotEmpty()) return SubChoice.Ext(0)
    if (emb.isNotEmpty()) return SubChoice.Emb(0)
    return null
}

private sealed interface SubChoice {
    data object Off : SubChoice
    data class Ext(val i: Int) : SubChoice
    data class Emb(val i: Int) : SubChoice
}

private fun trackLabel(f: Format): String =
    f.label?.takeIf { it.isNotBlank() } ?: f.language?.let { langNames[it.take(2)] ?: it.uppercase() } ?: "Track"

/* ───── touch gestures: double-tap seek, swipe brightness / volume, hold for 2x ───── */
private class GestureState { var mode = 0; var level = 0f; var fast = false }   // mode: 0 undecided, -1 ignore, 1 brightness, 2 volume
private class Hud(val text: String, val sticky: Boolean = false)

/** Rebuffering bookkeeping for the "switch to a lower quality?" prompt. */
private class StallState { var wasReady = false; var since = 0L; var ignoreUntil = 0L; val hits = ArrayList<Long>() }

private class SkipTarget(val label: String, val toMs: Long, val isNext: Boolean)

private fun currentBrightness(act: Activity?): Float {
    val b = act?.window?.attributes?.screenBrightness ?: -1f
    if (b >= 0f) return b
    return runCatching { Settings.System.getInt(act!!.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f }.getOrDefault(0.5f)
}

private fun setBrightness(act: Activity?, v: Float) {
    act?.window?.let { w -> val lp = w.attributes; lp.screenBrightness = v.coerceIn(0.02f, 1f); w.attributes = lp }
}

@Composable
fun PlayerScreen(id: String, season: Int, episode: Int, onBack: () -> Unit, onNext: (Int, Int) -> Unit) {
    val catalog by Repo.catalog.collectAsStateWithLifecycle()
    val cat = catalog
    val playable = remember(cat, id, season, episode) { cat?.let { resolve(it, id, season, episode) } }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            cat == null -> Loading()
            playable == null || playable.sources.isEmpty() -> Column(
                Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("No playable source for this title", color = TextC)
                TextButton(onClick = onBack) { Text("Go back", color = Amber) }
            }
            else -> PlayerContent(id, season, episode, playable, onBack, onNext)
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun PlayerContent(id: String, season: Int, episode: Int, p: Playable, onBack: () -> Unit, onNext: (Int, Int) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val key = if (season > 0) "$id:s$season:e$episode" else id

    val settings by Prefs.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val settingsNow by rememberUpdatedState(settings)
    val inPip by Pip.inPip

    var quality by remember(key) { mutableIntStateOf(-1) }          // -1 until the saved preference is known
    val qualityNow by rememberUpdatedState(quality)
    var offline by remember(key) { mutableStateOf<DlReady?>(null) }  // a finished download of this title
    var offlineChecked by remember(key) { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var menuOpen by remember { mutableStateOf(false) }
    var subsDialog by remember { mutableStateOf(false) }
    var hud by remember { mutableStateOf<Hud?>(null) }
    var upNext by remember(key) { mutableStateOf<Int?>(null) }       // seconds left before the next episode starts
    var stallPrompt by remember(key) { mutableStateOf<Int?>(null) }     // quality we suggest switching to
    var stallDismissed by remember(key) { mutableStateOf(false) }
    val stall = remember(key) { StallState() }
    var marks by remember(key) { mutableStateOf<SkipMarks?>(null) }      // intro / recap / credits times
    var skipNow by remember(key) { mutableStateOf<SkipTarget?>(null) }
    var posMs by remember(key) { mutableLongStateOf(0L) }
    var showNextBtn by remember(key) { mutableStateOf(false) }          // "Next episode" button, last 30 s

    /* ───── landscape + immersive while playing ───── */
    DisposableEffect(Unit) {
        val act = ctx.findActivity()
        val ctrl = act?.window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        ctrl?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        ctrl?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            ctrl?.show(WindowInsetsCompat.Type.systemBars())
            act?.window?.let { w -> val lp = w.attributes; lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE; w.attributes = lp }
            Pip.canEnter = false
        }
    }

    /* ───── local player (text rendering is done by our overlay, so the built-in one stays off until a track is chosen) ───── */
    val exo = remember(key) {
        ExoPlayer.Builder(ctx)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(ctx, MediaCache.factory(ctx))))
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(30_000, 90_000, 2_500, 5_000).build())
            .build()
            .also {
                it.trackSelectionParameters = it.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                it.playWhenReady = true
            }
    }

    /* the player currently driving the UI: exo, or the CastPlayer while casting */
    val active = remember(exo) { mutableStateOf<Player>(exo) }
    var castPlayer by remember(exo) { mutableStateOf<CastPlayer?>(null) }
    var castReady by remember { mutableStateOf(false) }
    var started by remember(key) { mutableStateOf(false) }

    suspend fun loadInto(target: Player, pos: Long, play: Boolean) {
        val src = p.sources.firstOrNull { it.quality == qualityNow } ?: p.sources.first()
        val local = offline
        val item = when {
            target is CastPlayer -> MediaItem.Builder().setUri(src.url).setMimeType(Api.mimeOf(src.url))
                .setMediaMetadata(MediaMetadata.Builder().setTitle(p.title).build()).build()
            local != null -> MediaItem.Builder().setUri(Uri.fromFile(local.file))      // offline copy: no network needed
                .setMediaMetadata(MediaMetadata.Builder().setTitle(p.title).build()).build()
            else -> MediaItem.Builder().setUri(src.url)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(p.title).build()).build()
        }
        target.setMediaItem(item, pos)
        target.prepare()
        target.playWhenReady = play
    }

    fun transfer(to: Player, from: Player) {
        val pos = from.currentPosition
        val play = from.playWhenReady
        from.pause(); from.stop()
        active.value = to
        Pip.canEnter = false
        scope.launch { loadInto(to, pos, play) }
    }

    /* what to play: the offline copy if there is one, otherwise the quality you chose in Settings (Wi-Fi vs mobile data) */
    LaunchedEffect(key) {
        offline = Downloads.ready(ctx, key)
        val s = Prefs.settingsNow()
        quality = pickQuality(p.sources, if (Net.isWifi(ctx)) s.qualityWifi else s.qualityData)
        offlineChecked = true
    }

    /* first load resumes the saved position; quality switches keep the current one (also while casting) */
    LaunchedEffect(quality) {
        if (quality < 0) return@LaunchedEffect
        val t = active.value
        val pos = if (!started) (Prefs.get(key)?.posMs ?: 0L) else t.currentPosition
        val play = if (!started) true else t.playWhenReady
        started = true
        loadInto(t, pos, play)
    }

    /* ───── Chromecast ───── */
    LaunchedEffect(exo) {
        runCatching {
            CastContext.getSharedInstance(ctx.applicationContext, Executors.newSingleThreadExecutor())
                .addOnSuccessListener { cc ->
                    castReady = true
                    val cp = CastPlayer(cc)
                    cp.setSessionAvailabilityListener(object : SessionAvailabilityListener {
                        override fun onCastSessionAvailable() = transfer(cp, exo)
                        override fun onCastSessionUnavailable() = transfer(exo, cp)
                    })
                    castPlayer = cp
                    if (cp.isCastSessionAvailable) transfer(cp, exo)
                }
        }
    }

    /* ───── subtitles: files (.srt/.vtt) + tracks inside the video, one overlay, one delay control ───── */
    var ext by remember(key) { mutableStateOf<List<ExtSub>>(emptyList()) }
    var emb by remember(key) { mutableStateOf<List<EmbTrack>>(emptyList()) }
    var choice by remember(key) { mutableStateOf<SubChoice>(SubChoice.Off) }
    var offsetMs by remember(key) { mutableIntStateOf(0) }        // > 0: subtitles appear later
    var cueText by remember { mutableStateOf("") }
    var userChose by remember(key) { mutableStateOf(false) }        // once you pick something yourself, the default stops interfering
    val choiceNow by rememberUpdatedState(choice)
    val offsetNow by rememberUpdatedState(offsetMs)

    LaunchedEffect(key) { offsetMs = Prefs.getOffset(key) }
    LaunchedEffect(offlineChecked) {
        if (!offlineChecked) return@LaunchedEffect
        val local = offline
        val loaded = if (local != null && local.subs.isNotEmpty()) {
            local.subs.entries.mapNotNull { (lang, f) ->
                runCatching { ExtSub(lang, langNames[lang] ?: lang.uppercase(), SubParser.parse(f.readText())) }.getOrNull()
            }
        } else {
            p.subs.entries.map { (lang, url) ->
                async { runCatching { ExtSub(lang, langNames[lang] ?: lang.uppercase(), SubParser.parse(Api.get(url))) }.getOrNull() }
            }.awaitAll().filterNotNull()
        }
        ext = loaded.filter { it.cues.isNotEmpty() }
    }

    /* default: subtitles on as soon as any track is known (re-evaluated when in-video tracks show up) */
    LaunchedEffect(ext, emb, settings.subsDefault) {
        if (userChose || !settings.subsDefault) return@LaunchedEffect
        val best = defaultChoice(ext, emb) ?: return@LaunchedEffect
        if (best != choice) choice = best
    }

    /* the built-in text pipeline is only on while an embedded track is chosen */
    LaunchedEffect(choice, emb) {
        cueText = ""
        val b = exo.trackSelectionParameters.buildUpon()
        when (val c = choice) {
            is SubChoice.Emb -> emb.getOrNull(c.i)?.let { t ->
                b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setOverrideForType(TrackSelectionOverride(t.group.mediaTrackGroup, t.index))
            }
            else -> b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        }
        exo.trackSelectionParameters = b.build()
    }

    /* subtitle file: look the cue up at (position − delay): works for both earlier and later */
    LaunchedEffect(choice, ext, offsetMs, active.value) {
        val c = choice
        if (c !is SubChoice.Ext || active.value !== exo) return@LaunchedEffect
        val cues = ext.getOrNull(c.i)?.cues ?: return@LaunchedEffect
        while (true) {
            cueText = SubParser.at(cues, exo.currentPosition - offsetMs)?.text.orEmpty()
            delay(120)
        }
    }

    /* ───── notification, lock-screen and Bluetooth controls (Android 13+ asks for notification permission once) ───── */
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    DisposableEffect(exo) {
        val session = MediaSession.Builder(ctx, exo).setId("sc${System.nanoTime()}").build()
        PlaybackHolder.session = session
        val svc = PlaybackHolder.service
        if (svc != null) runCatching { svc.addSession(session) }
        else runCatching { ctx.startService(Intent(ctx, PlaybackService::class.java)) }
        onDispose {
            PlaybackHolder.service?.let { runCatching { it.removeSession(session) } }
            if (PlaybackHolder.session === session) PlaybackHolder.session = null
            session.release()
            if (PlaybackHolder.session == null) PlaybackHolder.service?.stopSelf()
        }
    }

    /* ───── slow connection: after repeated stalls offer the next lower quality ───── */
    fun considerLowerQuality() {
        if (stallDismissed || stallPrompt != null || offline != null) return
        if (!settingsNow.autoLowerQuality || active.value !== exo) return
        val lower = p.sources.filter { it.quality < qualityNow }.maxByOrNull { it.quality } ?: return
        stallPrompt = lower.quality
    }
    LaunchedEffect(exo) {                                   // a stall that never ends (10 s+) counts double
        while (true) {
            delay(1_000)
            val now = SystemClock.elapsedRealtime()
            if (stall.since > 0L && now - stall.since > 10_000) {
                stall.since = now
                stall.hits.add(now); stall.hits.add(now)
                considerLowerQuality()
            }
        }
    }

    /* ───── skip intro / recap / credits (times come from data/skips.json on the website) ───── */
    LaunchedEffect(key) { marks = Skips.marks(ctx, id, season, episode) }
    LaunchedEffect(marks, exo) {
        val m = marks ?: return@LaunchedEffect
        while (true) {
            val pl = active.value
            val posS = pl.currentPosition / 1000.0
            val dur = pl.duration
            val recap = m.recap; val intro = m.intro; val credits = m.credits
            skipNow = when {
                recap != null && recap.size >= 2 && posS >= recap[0] && posS < recap[1] - 1 ->
                    SkipTarget("Skip recap", (recap[1] * 1000).toLong(), false)
                intro != null && intro.size >= 2 && posS >= intro[0] && posS < intro[1] - 1 ->
                    SkipTarget("Skip intro", (intro[1] * 1000).toLong(), false)
                credits != null && posS >= credits && dur != C.TIME_UNSET && dur - pl.currentPosition > 8_000L ->
                    SkipTarget(if (p.next != null) "Next episode" else "Skip credits", dur - 500, p.next != null)
                else -> null
            }
            delay(500)
        }
    }
    LaunchedEffect(settings.showTimestamp, exo) {          // developer overlay: read off the time for skips.json
        if (!settings.showTimestamp) return@LaunchedEffect
        while (true) { posMs = active.value.currentPosition; delay(250) }
    }

    /* ───── "Next episode" button: appears when 30 seconds are left ───── */
    LaunchedEffect(exo, p.next) {
        if (p.next == null) return@LaunchedEffect
        while (true) {
            val pl = active.value
            val dur = pl.duration
            val left = if (dur == C.TIME_UNSET || dur <= 0L) Long.MAX_VALUE else dur - pl.currentPosition
            showNextBtn = left in 1L..30_000L
            delay(500)
        }
    }

    /* ───── next episode: fetch its first MBs well before the button appears, so tapping it starts instantly ───── */
    LaunchedEffect(exo, offlineChecked) {
        val nx = p.next ?: return@LaunchedEffect
        if (!offlineChecked || offline != null) return@LaunchedEffect
        while (true) {
            delay(3_000)
            val pl = active.value
            val dur = pl.duration
            if (dur != C.TIME_UNSET && dur > 0 && dur - pl.currentPosition in 1L..100_000L) {
                val nextKey = "$id:s${nx.first}:e${nx.second}"
                if (p.nextSources.isNotEmpty() && Net.online.value && Downloads.ready(ctx, nextKey) == null) {
                    val s = Prefs.settingsNow()
                    val q = pickQuality(p.nextSources, if (Net.isWifi(ctx)) s.qualityWifi else s.qualityData)
                    p.nextSources.firstOrNull { it.quality == q }?.let { MediaCache.prefetch(ctx, it.url, 8L * 1024 * 1024) }
                }
                break
            }
        }
    }

    /* progress, up-next, picture-in-picture state, embedded cues, track list, errors */
    DisposableEffect(exo, castPlayer) {
        val handler = Handler(Looper.getMainLooper())
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                val now = SystemClock.elapsedRealtime()
                if (state == Player.STATE_BUFFERING && stall.wasReady && now > stall.ignoreUntil && stall.since == 0L) stall.since = now
                if (state == Player.STATE_READY) {
                    if (stall.since > 0L) {
                        val took = now - stall.since
                        stall.since = 0L
                        stall.hits.add(now)
                        if (took > 8_000) stall.hits.add(now)
                        stall.hits.removeAll { now - it > 90_000 }
                        if (stall.hits.size >= 2) considerLowerQuality()
                    }
                    stall.wasReady = true
                }
                if (state == Player.STATE_ENDED) {
                    val d = active.value.duration.takeIf { it != C.TIME_UNSET } ?: 0L
                    CoroutineScope(Dispatchers.IO).launch { Prefs.save(Progress(key, id, season, episode, d, d)) }
                    if (p.next != null && settingsNow.autoNext) upNext = 5      // "Up next" countdown, cancellable
                }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                Pip.canEnter = isPlaying && active.value === exo
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) { Pip.setAspect(videoSize.width, videoSize.height) }
            override fun onPlayerError(error: PlaybackException) {
                AppLog.e("player", "${error.errorCodeName} key=$key quality=$qualityNow offline=${offline != null}", error)
                val msg = if (!Net.online.value && offline == null) "You're offline. Downloaded titles play without a connection."
                          else "Playback problem: ${error.errorCodeName}"
                Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
            }
            override fun onTracksChanged(tracks: Tracks) {
                emb = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.flatMap { g ->
                    (0 until g.length).filter { g.isTrackSupported(it) }.map { EmbTrack(g, it, trackLabel(g.getTrackFormat(it)), g.getTrackFormat(it).language) }
                }
            }
            override fun onCues(cueGroup: CueGroup) {
                if (choiceNow !is SubChoice.Emb) return
                val txt = SubParser.clean(cueGroup.cues.joinToString("\n") { it.text?.toString().orEmpty() })
                val d = offsetNow.coerceAtLeast(0).toLong()          // embedded tracks can only be delayed, not advanced
                if (d == 0L) cueText = txt else handler.postDelayed({ cueText = txt }, d)
            }
            override fun onPositionDiscontinuity(o: Player.PositionInfo, n: Player.PositionInfo, reason: Int) {
                handler.removeCallbacksAndMessages(null)
                if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) {
                    stall.ignoreUntil = SystemClock.elapsedRealtime() + 4_000        // buffering after a seek is not a slow connection
                    stall.since = 0L
                }
            }
        }
        exo.addListener(l)
        castPlayer?.addListener(l)
        onDispose {
            handler.removeCallbacksAndMessages(null)
            exo.removeListener(l)
            castPlayer?.removeListener(l)
        }
    }
    DisposableEffect(exo) {
        onDispose {
            val pl = active.value
            val pos = pl.currentPosition; val dur = pl.duration.takeIf { it != C.TIME_UNSET } ?: 0L
            CoroutineScope(Dispatchers.IO).launch { Prefs.save(Progress(key, id, season, episode, pos, dur)) }
            exo.release()
        }
    }
    DisposableEffect(castPlayer) {
        val cp = castPlayer
        onDispose { cp?.setSessionAvailabilityListener(null); cp?.release() }
    }
    LaunchedEffect(exo) {
        while (true) {
            delay(5_000)
            val pl = active.value
            if (pl.isPlaying) Prefs.save(Progress(key, id, season, episode, pl.currentPosition, pl.duration.takeIf { it != C.TIME_UNSET } ?: 0L))
        }
    }

    /* leaving the app / turning the screen off: keep the audio going (notification + lock-screen controls), unless disabled in Settings */
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (active.value === exo && !settingsNow.backgroundAudio) exo.pause() }

    /* "Up next" countdown */
    LaunchedEffect(upNext != null) {
        if (upNext == null) return@LaunchedEffect
        while (true) {
            val n = upNext ?: break
            if (n <= 0) { upNext = null; p.next?.let { onNext(it.first, it.second) }; break }
            delay(1_000)
            if (upNext != null) upNext = n - 1
        }
    }

    /* gesture feedback fades by itself (the 2x speed badge stays while you hold) */
    LaunchedEffect(hud) {
        val h = hud ?: return@LaunchedEffect
        if (h.sticky) return@LaunchedEffect
        delay(850)
        if (hud === h) hud = null
    }

    /* ───── UI ───── */
    Box(Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { c ->
                val pv = PlayerView(c)
                val gs = GestureState()
                val act = c.findActivity()
                val audio = c.getSystemService(AudioManager::class.java)!!
                val detector = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
                    override fun onDoubleTap(e: MotionEvent): Boolean {
                        if (e.y > pv.height * 0.8f) return false                  // the seek bar zone belongs to the controls
                        val pl = active.value
                        val forward = e.x > pv.width / 2f
                        val dur = pl.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
                        pl.seekTo((pl.currentPosition + if (forward) 10_000 else -10_000).coerceIn(0L, dur))
                        hud = Hud(if (forward) "+10 s  ▶▶" else "◀◀  −10 s")
                        return true
                    }

                    override fun onLongPress(e: MotionEvent) {
                        if (active.value !== exo || e.y > pv.height * 0.8f) return
                        gs.fast = true
                        exo.setPlaybackSpeed(2f)
                        hud = Hud("2× speed", sticky = true)
                    }

                    override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                        val start = e1 ?: return false
                        if (gs.mode == 0) {
                            if (start.y > pv.height * 0.8f || start.y < pv.height * 0.1f) { gs.mode = -1; return false }
                            val vertical = abs(e2.y - start.y) > 24 && abs(e2.y - start.y) > abs(e2.x - start.x) * 1.4f
                            if (!vertical) return false
                            if (start.x < pv.width / 2f) { gs.mode = 1; gs.level = currentBrightness(act) }
                            else {
                                gs.mode = 2
                                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                gs.level = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
                            }
                        }
                        if (gs.mode <= 0) return false
                        gs.level = (gs.level + dy / pv.height * 1.3f).coerceIn(0f, 1f)      // dy > 0 when moving up
                        if (gs.mode == 1) {
                            setBrightness(act, gs.level)
                            hud = Hud("Brightness  ${(gs.level * 100).roundToInt()}%")
                        } else {
                            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                            audio.setStreamVolume(AudioManager.STREAM_MUSIC, (gs.level * max).roundToInt(), 0)
                            hud = Hud("Volume  ${(gs.level * 100).roundToInt()}%")
                        }
                        return true
                    }
                })
                // returns false: PlayerView still handles taps (show / hide controls) and its own buttons
                pv.setOnTouchListener { _, ev ->
                    if (ev.actionMasked == MotionEvent.ACTION_DOWN) gs.mode = 0
                    detector.onTouchEvent(ev)
                    if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                        if (gs.fast) { gs.fast = false; exo.setPlaybackSpeed(1f); hud = null }
                    }
                    false
                }
                pv.apply {
                    player = exo
                    useController = true
                    keepScreenOn = true
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShowSubtitleButton(false)             // we have our own subtitle menu (files + embedded + delay)
                    subtitleView?.visibility = View.GONE
                    setShowNextButton(false)
                    setShowPreviousButton(false)
                    setControllerShowTimeoutMs(3_500)
                    setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { v ->
                        controlsVisible = v == View.VISIBLE
                        if (v != View.VISIBLE) menuOpen = false
                    })
                }
            },
            update = { it.player = active.value; it.useController = !inPip },
        )

        if (cueText.isNotBlank() && active.value === exo) {
            val subSp = when (settings.subtitleSize) { 0 -> 15; 2 -> 22; else -> 18 }
            Text(
                cueText,
                color = Color.White, fontSize = subSp.sp, textAlign = TextAlign.Center, lineHeight = (subSp + 6).sp, fontWeight = FontWeight.Medium,
                style = TextStyle(shadow = Shadow(Color.Black, Offset(2f, 2f), 4f)),
                modifier = Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = if (inPip) 8.dp else if (controlsVisible) 92.dp else 28.dp, start = if (inPip) 8.dp else 48.dp, end = if (inPip) 8.dp else 48.dp)
                    .background(Color(0x66000000), RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }

        hud?.let { h ->
            if (!inPip) Text(
                h.text, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 72.dp)
                    .background(Color(0xB3000000), RoundedCornerShape(20.dp)).padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }

        val lowerQ = stallPrompt
        if (lowerQ != null && !inPip) {
            Row(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp)
                    .background(Color(0xE6141414), RoundedCornerShape(14.dp)).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Slow connection · switch to ${lowerQ}p?", color = TextC, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(10.dp))
                TextButton(onClick = { stallPrompt = null; stallDismissed = true }) { Text("Not now", color = Muted) }
                Button(
                    onClick = { quality = lowerQ; stallPrompt = null; stall.hits.clear() },
                    colors = ButtonDefaults.buttonColors(containerColor = Amber, contentColor = Color.Black),
                ) { Text("Switch", fontWeight = FontWeight.Bold) }
            }
        }

        val sk = skipNow
        if (sk != null && upNext == null && !inPip) {
            Button(
                onClick = {
                    if (sk.isNext) {
                        CoroutineScope(Dispatchers.IO).launch { Prefs.markWatched(key) }
                        p.next?.let { onNext(it.first, it.second) }
                    } else active.value.seekTo(sk.toMs)
                    skipNow = null
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xE6FFFFFF), contentColor = Color.Black),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 24.dp, bottom = if (controlsVisible) 96.dp else 40.dp),
            ) { Text(sk.label, fontWeight = FontWeight.Bold) }
        }

        val upcoming = p.next
        if (showNextBtn && upcoming != null && upNext == null && !inPip && sk?.isNext != true) {
            Button(
                onClick = {
                    CoroutineScope(Dispatchers.IO).launch { Prefs.markWatched(key) }
                    showNextBtn = false
                    onNext(upcoming.first, upcoming.second)
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xE6FFFFFF), contentColor = Color.Black),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 24.dp, bottom = if (controlsVisible) 96.dp else 40.dp),
            ) { Text("Next episode  ▶", fontWeight = FontWeight.Bold) }
        }

        if (settings.showTimestamp && !inPip) {
            Text(
                "t = %.1f s".format(posMs / 1000.0), color = Color.White, fontSize = 12.sp,
                modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 76.dp)
                    .background(Color(0xB3000000), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }

        val nx = p.next
        val left = upNext
        if (left != null && nx != null && !inPip) {
            Row(
                Modifier.align(Alignment.BottomEnd).padding(end = 24.dp, bottom = 96.dp)
                    .background(Color(0xE6141414), RoundedCornerShape(14.dp)).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("Up next · S${nx.first} E${nx.second}", color = TextC, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text("Playing in ${left}s", color = Muted, fontSize = 12.sp)
                }
                Spacer(Modifier.width(14.dp))
                TextButton(onClick = { upNext = null }) { Text("Cancel", color = Muted) }
                Button(
                    onClick = { upNext = null; onNext(nx.first, nx.second) },
                    colors = ButtonDefaults.buttonColors(containerColor = Amber, contentColor = Color.Black),
                ) { Text("Play now", fontWeight = FontWeight.Bold) }
            }
        }

        AnimatedVisibility(visible = controlsVisible && !inPip, modifier = Modifier.align(Alignment.TopStart)) {
            Row(
                Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                    .statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White) }
                Text(p.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))

                if (ext.isNotEmpty() || emb.isNotEmpty()) {
                    TextButton(onClick = { subsDialog = true }) {
                        Text(if (choice == SubChoice.Off) "CC" else "CC ●", color = Amber, fontWeight = FontWeight.Bold)
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && active.value === exo) {
                    TextButton(onClick = { ctx.findActivity()?.let { Pip.enter(it) } }) { Text("PiP", color = Amber, fontWeight = FontWeight.Bold) }
                }
                if (castReady) {
                    AndroidView(
                        modifier = Modifier.size(48.dp),
                        factory = { c ->
                            MediaRouteButton(ContextThemeWrapper(c, R.style.CastButtonTheme)).also {
                                CastButtonFactory.setUpMediaRouteButton(c.applicationContext, it)
                            }
                        },
                    )
                }
                if (offline != null) {
                    Text("Offline", color = Amber, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 12.dp))
                } else if (p.sources.size > 1 && quality > 0) {
                    Box {
                        TextButton(onClick = { menuOpen = true }) { Text("${quality}p ▾", color = Amber, fontWeight = FontWeight.Bold) }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            p.sources.forEach { s ->
                                DropdownMenuItem(
                                    text = { Text("${s.quality}p", color = if (s.quality == quality) Amber else TextC) },
                                    onClick = { quality = s.quality; menuOpen = false },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (subsDialog) {
        fun setOffset(v: Int) { offsetMs = v; scope.launch { Prefs.setOffset(key, v) } }
        AlertDialog(
            onDismissRequest = { subsDialog = false },
            confirmButton = { TextButton(onClick = { subsDialog = false }) { Text("Done", color = Amber) } },
            title = { Text("Subtitles") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ChoiceRow("Off", choice == SubChoice.Off) { userChose = true; choice = SubChoice.Off }
                    ext.forEachIndexed { i, s -> ChoiceRow("${s.label}  ·  file", choice == SubChoice.Ext(i)) { userChose = true; choice = SubChoice.Ext(i) } }
                    emb.forEachIndexed { i, t -> ChoiceRow("${t.label}  ·  in video", choice == SubChoice.Emb(i)) { userChose = true; choice = SubChoice.Emb(i) } }

                    HorizontalDivider(Modifier.padding(vertical = 12.dp))
                    Text("Delay  %+.1f s".format(offsetMs / 1000.0), color = TextC, fontWeight = FontWeight.SemiBold)
                    Text("Minus = subtitles earlier, plus = later", color = Muted, fontSize = 12.sp)
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(-500 to "-0.5", -100 to "-0.1", 100 to "+0.1", 500 to "+0.5").forEach { (d, label) ->
                            OutlinedButton(onClick = { setOffset(offsetMs + d) }, contentPadding = PaddingValues(horizontal = 8.dp), modifier = Modifier.weight(1f)) { Text(label, fontSize = 12.sp) }
                        }
                    }
                    TextButton(onClick = { setOffset(0) }) { Text("Reset delay", color = Amber) }
                    if (choice is SubChoice.Emb && offsetMs < 0) {
                        Text("Subtitles inside the video can only be delayed, not shown earlier. Subtitle files (.srt/.vtt) support both.", color = Muted, fontSize = 11.sp)
                    }
                    if (castReady) Text("Subtitles are not shown while casting.", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
                }
            },
        )
    }
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = Amber))
        Spacer(Modifier.width(10.dp))
        Text(label, color = if (selected) Amber else TextC)
    }
}
