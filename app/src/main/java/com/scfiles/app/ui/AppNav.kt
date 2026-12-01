package com.scfiles.app.ui

import android.Manifest
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import com.scfiles.app.data.UpdateNotifier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.scfiles.app.data.Entry
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.scfiles.app.data.Links
import com.scfiles.app.data.Net
import com.scfiles.app.data.Prefs
import kotlinx.coroutines.flow.first
import com.scfiles.app.data.Repo

@Composable
fun AppNav(link: Uri? = null, onLinkHandled: () -> Unit = {}) {
    val nav = rememberNavController()
    LaunchedEffect(Unit) {
        var tries = 0
        while (!Repo.load() && tries < 3) { tries++; delay(4_000L * tries) }   // Render free tier: first call can fail while it boots
    }

    fun detail(id: String) = nav.navigate("detail?id=${Uri.encode(id)}")
    fun player(id: String, s: Int, e: Int) = nav.navigate("player?id=${Uri.encode(id)}&s=$s&e=$e")

    NavHost(nav, startDestination = "home") {
        composable("home") {
            HomeScreen(
                onOpen = { e: Entry -> detail(e.id) },
                onCollection = { key -> nav.navigate("grid?kind=${Uri.encode("collection:$key")}") },
                onSearch = { nav.navigate("grid?kind=search") },
                onLibrary = { kind -> nav.navigate("grid?kind=$kind") },
                onResume = { p -> if (p.season > 0) player(p.id, p.season, p.episode) else player(p.id, 0, 0) },
                onDownloads = { nav.navigate("downloads") },
                onSettings = { nav.navigate("settings") },
                onReport = { nav.navigate("report") },
            )
        }
        composable("downloads") {
            DownloadsScreen(onBack = { nav.popBackStack() }, onPlay = { id, s, e -> player(id, s, e) })
        }
        composable("settings") {
            SettingsScreen(
                onBack = { nav.popBackStack() },
                onDownloads = { nav.navigate("downloads") },
                onReport = { nav.navigate("report") },
            )
        }
        composable("report") { ReportScreen(onBack = { nav.popBackStack() }) }
        composable("grid?kind={kind}", arguments = listOf(navArgument("kind") { type = NavType.StringType; defaultValue = "search" })) { b ->
            GridScreen(
                kind = b.arguments?.getString("kind") ?: "search",
                onBack = { nav.popBackStack() },
                onOpen = { e -> detail(e.id) },
                onCollection = { key -> nav.navigate("grid?kind=${Uri.encode("collection:$key")}") },
            )
        }
        composable(
            "detail?id={id}&s={s}",
            arguments = listOf(
                navArgument("id") { type = NavType.StringType; defaultValue = "" },
                navArgument("s") { type = NavType.IntType; defaultValue = 0 },
            ),
        ) { b ->
            DetailScreen(
                id = b.arguments?.getString("id").orEmpty(),
                initialSeason = b.arguments?.getInt("s") ?: 0,
                onBack = { nav.popBackStack() },
                onPlay = { id, s, e -> player(id, s, e) },
                onOpenEntry = { e -> detail(e.id) },
            )
        }
        composable(
            "player?id={id}&s={s}&e={e}",
            arguments = listOf(
                navArgument("id") { type = NavType.StringType; defaultValue = "" },
                navArgument("s") { type = NavType.IntType; defaultValue = 0 },
                navArgument("e") { type = NavType.IntType; defaultValue = 0 },
            ),
        ) { b ->
            val id = b.arguments?.getString("id").orEmpty()
            val s = b.arguments?.getInt("s") ?: 0
            val e = b.arguments?.getInt("e") ?: 0
            PlayerScreen(
                id = id, season = s, episode = e,
                onBack = { nav.popBackStack() },
                onNext = { ns, ne ->
                    nav.popBackStack()
                    player(id, ns, ne)
                },
            )
        }
    }

    UpdateGate()

    /* Android 13+: ask once (after the first catalog load) to allow update / download notifications */
    val appCtx = LocalContext.current
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val catalogLoaded by Repo.catalog.collectAsStateWithLifecycle()
    LaunchedEffect(catalogLoaded != null) {
        val sp = appCtx.getSharedPreferences("app", android.content.Context.MODE_PRIVATE)
        if (catalogLoaded != null && Build.VERSION.SDK_INT >= 33 && !UpdateNotifier.canPost(appCtx) && !sp.getBoolean("asked_notifications", false)) {
            sp.edit().putBoolean("asked_notifications", true).apply()
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /* offline mode: when the connection comes back, refresh the catalog; when the app is opened offline, go straight to the downloads */
    val online by Net.online.collectAsStateWithLifecycle()
    var wasOnline by remember { mutableStateOf(online) }
    LaunchedEffect(online) {
        if (online && !wasOnline) Repo.load()
        wasOnline = online
    }
    LaunchedEffect(Unit) {
        if (link == null && !Net.online.value && Prefs.downloads.first().isNotEmpty()) nav.navigate("downloads")
    }

    /* a tapped https://scfiles.vercel.app/... link */
    LaunchedEffect(link) {
        val uri = link ?: return@LaunchedEffect
        Links.route(uri)?.let { nav.navigate(it) }
        onLinkHandled()
    }
}
