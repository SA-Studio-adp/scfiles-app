package com.scfiles.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scfiles.app.data.Diagnostics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Collects version / device / network / recent log and sends it with your description through the share sheet (Telegram, mail, ...). */
@Composable
fun ReportScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var note by rememberSaveable { mutableStateOf("") }
    val details by produceState("Collecting…") { value = withContext(Dispatchers.IO) { Diagnostics.build(ctx) } }
    val full = "SC Files problem report\n\n${note.ifBlank { "(no description)" }}\n\n--- details ---\n$details"

    Box(Modifier.fillMaxSize().background(Bg).statusBarsPadding(), contentAlignment = Alignment.TopCenter) {
    Column(Modifier.fillMaxHeight().widthIn(max = 640.dp)) {
        Row(Modifier.fillMaxWidth().padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextC) }
            Text("Report a problem", color = TextC, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }

        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text("What went wrong?", color = TextC, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                value = note, onValueChange = { note = it }, minLines = 3,
                placeholder = { Text("e.g. \"Movie X stops after 2 minutes\"", color = Muted) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Amber, unfocusedBorderColor = Surface2, cursorColor = Amber,
                    focusedTextColor = TextC, unfocusedTextColor = TextC,
                ),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )

            Text("Included automatically", color = TextC, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 20.dp))
            Text("App version, phone model, network type and the recent app log. Nothing about your account or other apps.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
            Box(Modifier.fillMaxWidth().heightIn(max = 260.dp).background(Surface1, RoundedCornerShape(10.dp)).verticalScroll(rememberScrollState()).padding(12.dp)) {
                Text(details, color = Muted, fontSize = 10.sp, lineHeight = 14.sp, fontFamily = FontFamily.Monospace)
            }

            Button(
                onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "SC Files problem report")
                        putExtra(Intent.EXTRA_TEXT, full)
                    }
                    ctx.startActivity(Intent.createChooser(send, "Send report via").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                },
                colors = ButtonDefaults.buttonColors(containerColor = Amber, contentColor = Color.Black),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 20.dp).height(48.dp),
            ) { Text("Send report", fontWeight = FontWeight.Bold) }

            OutlinedButton(
                onClick = {
                    ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("SC Files report", full))
                    Toast.makeText(ctx, "Copied", Toast.LENGTH_SHORT).show()
                },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(46.dp),
            ) { Text("Copy details", color = TextC) }
        }
    }
    }
}
