package com.scfiles.app.ui

import android.Manifest
import android.os.Build
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.scfiles.app.data.*
import kotlinx.coroutines.launch

private val qualityOptions = listOf(0 to "Highest available", 1080 to "1080p", 720 to "720p", 480 to "480p", 360 to "360p")
private val sizeOptions = listOf(0 to "Small", 1 to "Medium", 2 to "Large")

@Composable
fun SettingsScreen(onBack: () -> Unit, onDownloads: () -> Unit, onReport: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by Prefs.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    var cacheBytes by remember { mutableLongStateOf(Repo.cacheBytes(ctx)) }
    var dlBytes by remember { mutableLongStateOf(Downloads.usedBytes(ctx)) }
    fun update(change: (AppSettings) -> AppSettings) { scope.launch { Prefs.updateSettings(change) } }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) Toast.makeText(ctx, "Allow notifications in Android settings to get update alerts", Toast.LENGTH_LONG).show()
    }
    fun toast(msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()

    Box(Modifier.fillMaxSize().background(Bg).statusBarsPadding(), contentAlignment = Alignment.TopCenter) {
    Column(Modifier.fillMaxHeight().widthIn(max = 640.dp)) {
        Row(Modifier.fillMaxWidth().padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextC) }
            Text("Settings", color = TextC, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }

        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
            SettingsGroup("Playback")
            SettingsChoice("Video quality on Wi-Fi", qualityOptions, s.qualityWifi) { v -> update { it.copy(qualityWifi = v) } }
            SettingsChoice("Video quality on mobile data", qualityOptions, s.qualityData) { v -> update { it.copy(qualityData = v) } }
            SettingsChoice("Subtitle size", sizeOptions, s.subtitleSize) { v -> update { it.copy(subtitleSize = v) } }
            SettingsSwitch("Subtitles on by default", "Turns on English (or the first available) subtitles automatically", s.subsDefault) { v -> update { it.copy(subsDefault = v) } }
            SettingsSwitch("Suggest a lower quality when it keeps buffering", "Offers to switch down after repeated stalls", s.autoLowerQuality) { v -> update { it.copy(autoLowerQuality = v) } }
            SettingsSwitch("Keep audio playing in the background", "Lock-screen and notification controls; stops when you close the player", s.backgroundAudio) { v -> update { it.copy(backgroundAudio = v) } }
            SettingsSwitch("Play next episode automatically", "Shows an \"Up next\" countdown when an episode ends", s.autoNext) { v -> update { it.copy(autoNext = v) } }
            SettingsSwitch("Collection theme music", "Plays the theme when you open a collection", s.themeMusic) { v -> update { it.copy(themeMusic = v) } }

            SettingsGroup("Appearance")
            SettingsChoice("Theme", listOf(0 to "Dark", 1 to "AMOLED black"), ThemePrefs.mode) { v -> ThemePrefs.set(v, ThemePrefs.accent) }
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text("Accent colour", color = TextC, fontSize = 15.sp)
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ThemePrefs.accents.forEachIndexed { i, (_, argb) ->
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).background(Color(argb))
                                .border(if (i == ThemePrefs.accent) 3.dp else 0.dp, Color.White, CircleShape)
                                .clickable { ThemePrefs.set(ThemePrefs.mode, i) },
                        )
                    }
                }
            }

            SettingsGroup("Downloads")
            SettingsSwitch("Download over Wi-Fi only", "Saves your mobile data", s.wifiOnlyDownloads) { v -> update { it.copy(wifiOnlyDownloads = v) } }
            SettingsAction("Downloaded videos", Formatter.formatFileSize(ctx, dlBytes) + " used", onDownloads)

            SettingsGroup("Storage")
            SettingsAction("Clear cache", Formatter.formatFileSize(ctx, cacheBytes) + " (posters, cast info, preloaded video)") {
                Repo.clearCache(ctx)
                cacheBytes = Repo.cacheBytes(ctx)
                dlBytes = Downloads.usedBytes(ctx)
                toast("Cache cleared")
            }

            SettingsGroup("Notifications")
            SettingsSwitch("New version alerts", "A notification when an update is available, even when the app is closed (checked every few hours)", s.updateNotifications) { v ->
                update { it.copy(updateNotifications = v) }
                if (v && Build.VERSION.SDK_INT >= 33 && !UpdateNotifier.canPost(ctx)) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            }

            SettingsGroup("Developer")
            SettingsSwitch("Show playback time in the player", "Handy for noting skip-intro times for skips.json", s.showTimestamp) { v -> update { it.copy(showTimestamp = v) } }

            SettingsGroup("About")
            SettingsAction("Version", Updater.versionName(ctx), null)
            SettingsAction("Check for updates", "Looks for a newer version now") {
                scope.launch {
                    runCatching { Updater.check(ctx, manual = true) }.fold(
                        { toast(if (it == null) "You're up to date" else "Update available") },
                        { toast("Couldn't check for updates: ${it.message}") },
                    )
                }
            }
            SettingsAction("Report a problem", "Send the details to the developer", onReport)
        }
    }
    }
}

@Composable
private fun SettingsGroup(title: String) {
    Text(
        title.uppercase(), color = Amber, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 26.dp, bottom = 6.dp),
    )
}

@Composable
private fun SettingsAction(title: String, subtitle: String?, onClick: (() -> Unit)?) {
    Column(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 13.dp),
    ) {
        Text(title, color = TextC, fontSize = 15.sp)
        if (subtitle != null) Text(subtitle, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun SettingsSwitch(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = TextC, fontSize = 15.sp)
            if (subtitle != null) Text(subtitle, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
        }
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = Amber),
        )
    }
}

@Composable
private fun SettingsChoice(title: String, options: List<Pair<Int, String>>, current: Int, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        SettingsAction(title, options.firstOrNull { it.first == current }?.second ?: "") { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (value, label) ->
                DropdownMenuItem(
                    text = { Text(label, color = if (value == current) Amber else TextC) },
                    onClick = { open = false; onPick(value) },
                )
            }
        }
    }
}
