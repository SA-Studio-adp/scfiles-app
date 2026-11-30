package com.scfiles.app.ui

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.scfiles.app.data.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun DownloadsScreen(onBack: () -> Unit, onPlay: (id: String, season: Int, episode: Int) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val list by Prefs.downloads.collectAsStateWithLifecycle(initialValue = emptyList())
    var statuses by remember { mutableStateOf<Map<String, DlStatus>>(emptyMap()) }
    var used by remember { mutableLongStateOf(0L) }
    var confirm by remember { mutableStateOf<DownloadItem?>(null) }
    val online by Net.online.collectAsStateWithLifecycle()

    LaunchedEffect(list) {
        while (true) {
            statuses = list.associate { it.key to Downloads.status(ctx, it) }
            used = Downloads.usedBytes(ctx)
            val busy = statuses.values.any { it.state == DlState.RUNNING || it.state == DlState.QUEUED || it.state == DlState.PAUSED }
            if (!busy) break
            delay(1_000)
        }
    }

    Box(Modifier.fillMaxSize().background(Bg).statusBarsPadding(), contentAlignment = Alignment.TopCenter) {
    Column(Modifier.fillMaxHeight().widthIn(max = 720.dp)) {
        Row(Modifier.fillMaxWidth().padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextC) }
            Text("Downloads", color = TextC, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(Formatter.formatFileSize(ctx, used) + " used", color = Muted, fontSize = 12.sp)
        }

        if (!online) {
            Text("Offline mode · downloaded titles play without a connection", color = Amber, fontSize = 12.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp))
        }
        if (list.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text("Nothing downloaded yet.\nOpen a movie or episode and tap Download to watch it offline.", color = Muted, fontSize = 14.sp)
            }
        } else {
            LazyColumn(contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
                items(list.sortedByDescending { it.ts }, key = { it.key }) { item ->
                    val st = statuses[item.key]
                    val sub = "${item.quality}p · " + when {
                        st == null -> "…"
                        st.state == DlState.DONE -> Formatter.formatFileSize(ctx, st.bytes)
                        st.state == DlState.RUNNING -> "${st.percent}% · ${Formatter.formatFileSize(ctx, st.bytes)} of ${Formatter.formatFileSize(ctx, st.total)}"
                        st.state == DlState.QUEUED -> "starting…"
                        st.state == DlState.PAUSED -> "waiting for network"
                        else -> "failed (${st.note ?: "error"})"
                    }
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable(enabled = st?.state == DlState.DONE) { onPlay(item.id, item.season, item.episode) }
                            .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(item.title, color = TextC, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(sub, color = if (st?.state == DlState.FAILED) Color0xFF6B6B else Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp))
                            if (st != null && (st.state == DlState.RUNNING || st.state == DlState.QUEUED || st.state == DlState.PAUSED)) {
                                LinearProgressIndicator(
                                    progress = { st.percent / 100f }, color = Amber, trackColor = Surface2,
                                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                )
                            }
                        }
                        IconButton(onClick = { confirm = item }) { Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Muted) }
                    }
                    HorizontalDivider(color = Surface2)
                }
            }
        }
    }
    }

    confirm?.let { item ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Delete download?") },
            text = { Text(item.title) },
            confirmButton = { TextButton(onClick = { confirm = null; scope.launch { Downloads.remove(ctx, item) } }) { Text("Delete", color = Amber) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel", color = Muted) } },
        )
    }
}

private val Color0xFF6B6B = androidx.compose.ui.graphics.Color(0xFFFF6B6B)
