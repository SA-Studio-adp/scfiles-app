package com.scfiles.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.scfiles.app.data.Updater
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Checks for a newer release on every start and shows the update dialog (download + install). */
@Composable
fun UpdateGate() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val info by Updater.available.collectAsStateWithLifecycle()
    val nonce by Updater.nonce.collectAsStateWithLifecycle()
    var dismissed by remember(nonce) { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    /* every time the app starts (and when you come back to it later) ask for a newer release; retry while the network wakes up */
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        scope.launch {
            repeat(3) {
                if (runCatching { Updater.checkIfDue(ctx) }.isSuccess) return@launch
                delay(5_000)
            }
        }
    }

    val i = info
    if (i != null && !dismissed) {
        val mandatory = i.force || Updater.currentVersionCode(ctx) < i.minVersionCode
        AlertDialog(
            onDismissRequest = { if (!mandatory && progress == null) dismissed = true },
            title = { Text("Update available · ${i.versionName}") },
            text = {
                Column {
                    if (i.notes.isNotBlank()) Text(i.notes, color = Muted, fontSize = 14.sp)
                    progress?.let { p ->
                        LinearProgressIndicator(progress = { p }, color = Amber, modifier = Modifier.fillMaxWidth().padding(top = 16.dp))
                        Text("Downloading… ${(p * 100).toInt()}%", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                    }
                    message?.let { Text(it, color = Amber, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp)) }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = progress == null,
                    onClick = {
                        if (!Updater.canInstall(ctx)) {
                            message = "Allow installs from SC Files in the screen that just opened, then come back and tap Update again."
                            Updater.openInstallSettings(ctx)
                        } else {
                            scope.launch {
                                message = null
                                progress = 0f
                                try {
                                    val apk = Updater.download(ctx, i) { progress = it }
                                    progress = null
                                    Updater.install(ctx, apk)
                                } catch (e: Exception) {
                                    progress = null
                                    message = "Update failed: ${e.message}"
                                }
                            }
                        }
                    },
                ) { Text(if (progress == null) "Update" else "Downloading…", color = Amber) }
            },
            dismissButton = {
                if (!mandatory) TextButton(enabled = progress == null, onClick = { dismissed = true }) { Text("Later", color = Muted) }
            },
        )
    }
}
