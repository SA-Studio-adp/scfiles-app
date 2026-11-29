package com.scfiles.app.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.scfiles.app.data.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Download button for one movie or episode: Download → progress → Downloaded ✓.
 * Tap while downloading to cancel, tap when finished to delete.
 */
@Composable
fun DownloadControl(
    key: String, id: String, season: Int, episode: Int, title: String,
    sources: List<Source>, subs: Map<String, String>,
    compact: Boolean, modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val items by Prefs.downloads.collectAsStateWithLifecycle(initialValue = emptyList())
    val settings by Prefs.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val item = items.firstOrNull { it.key == key }
    var status by remember(item?.dmId) { mutableStateOf<DlStatus?>(null) }
    var menu by remember { mutableStateOf(false) }
    var qualityMenu by remember { mutableStateOf(false) }

    /* poll the system download manager while this item is in progress */
    LaunchedEffect(item?.dmId) {
        val current = item
        if (current == null) { status = null; return@LaunchedEffect }
        while (true) {
            val s = Downloads.status(ctx, current)
            status = s
            if (s.state == DlState.DONE || s.state == DlState.FAILED) break
            delay(1_000)
        }
    }

    if (sources.isEmpty()) return

    fun toast(msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()

    fun start(src: Source) {
        scope.launch {
            runCatching { Downloads.start(ctx, key, id, season, episode, title, src, subs, settings.wifiOnlyDownloads) }
                .onSuccess { toast("Download started · ${src.quality}p" + if (settings.wifiOnlyDownloads) " · Wi-Fi only" else "") }
                .onFailure { AppLog.e("download", "start failed key=$key", it); toast("Couldn't start the download: ${it.message}") }
        }
    }

    val st = status
    val state: DlState? = when {
        item == null -> null
        st == null -> DlState.QUEUED
        else -> st.state
    }
    val label = when (state) {
        null -> "Download"
        DlState.QUEUED -> "Starting…"
        DlState.RUNNING -> "Downloading ${st?.percent ?: 0}%"
        DlState.PAUSED -> "Waiting for ${if (settings.wifiOnlyDownloads) "Wi-Fi" else "network"}"
        DlState.DONE -> "Downloaded ✓"
        DlState.FAILED -> "Failed · tap to retry"
    }
    val onTap: () -> Unit = {
        when (state) {
            null -> if (sources.size > 1) qualityMenu = true else start(sources.first())
            else -> menu = true
        }
    }

    Box(modifier) {
        if (compact) {
            val glyph = when (state) {
                null -> "↓"
                DlState.QUEUED, DlState.PAUSED -> "…"
                DlState.RUNNING -> "${st?.percent ?: 0}%"
                DlState.DONE -> "✓"
                DlState.FAILED -> "!"
            }
            IconButton(onClick = onTap) {
                Text(
                    glyph, fontWeight = FontWeight.Bold, fontSize = if (state == DlState.RUNNING) 11.sp else 17.sp,
                    color = when (state) { DlState.DONE -> Amber; DlState.FAILED -> Color(0xFFFF6B6B); else -> Muted },
                )
            }
        } else {
            OutlinedButton(
                onClick = onTap,
                modifier = Modifier.fillMaxWidth().height(46.dp),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, if (state == DlState.DONE) Amber.copy(alpha = 0.6f) else Surface2),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = if (state == DlState.DONE) Amber else TextC),
            ) { Text(label, fontWeight = FontWeight.SemiBold) }
        }

        DropdownMenu(expanded = qualityMenu, onDismissRequest = { qualityMenu = false }) {
            sources.forEach { s ->
                DropdownMenuItem(text = { Text("Download ${s.quality}p") }, onClick = { qualityMenu = false; start(s) })
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (state == DlState.FAILED) {
                DropdownMenuItem(
                    text = { Text("Retry") },
                    onClick = { menu = false; start(sources.firstOrNull { it.quality == item?.quality } ?: sources.first()) },
                )
            }
            DropdownMenuItem(
                text = { Text(if (state == DlState.DONE) "Delete download" else "Cancel download") },
                onClick = {
                    menu = false
                    item?.let { scope.launch { Downloads.remove(ctx, it); toast("Removed") } }
                },
            )
        }
    }
}
