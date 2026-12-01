package com.scfiles.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.Request
import java.io.File

/** version.json, published by the "Build APK" workflow next to every release. */
@Serializable
data class UpdateInfo(
    val versionCode: Long,
    val versionName: String = "",
    val apkUrl: String,
    val notes: String = "",
    val force: Boolean = false,          // true: the dialog cannot be dismissed
    val minVersionCode: Long = 0,        // installed builds older than this are forced to update
)

object Updater {
    /**
     * Where the app looks for updates. GitHub serves "latest release" assets at a stable address (the repo must be public).
     * No public repo? Host version.json + the APK on your site and point this there instead.
     */
    const val MANIFEST_URL = "https://github.com/SA-Studio-adp/scfiles-app/releases/latest/download/version.json"

    val available = MutableStateFlow<UpdateInfo?>(null)
    /** bumped by every check so the dialog re-opens after the user pressed "Later" and then checked manually */
    val nonce = MutableStateFlow(0)

    fun currentVersionCode(ctx: Context): Long =
        PackageInfoCompat.getLongVersionCode(ctx.packageManager.getPackageInfo(ctx.packageName, 0))

    fun versionName(ctx: Context): String =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: ""

    private var lastCheckAt = 0L
    @Volatile var lastStatus: String = "not checked yet"

    /** Human-readable reason, so a failed check says WHY instead of just "failed". */
    private fun explain(e: Exception): String = when {
        e is java.io.IOException && e.message?.startsWith("HTTP") != true -> "no internet connection"
        e.message?.startsWith("HTTP 404") == true ->
            "update file not found (HTTP 404). No release was published yet, or the GitHub repo is private. Open the link in a browser to test: $MANIFEST_URL"
        e.message?.startsWith("HTTP") == true -> "server answered ${e.message}"
        e is kotlinx.serialization.SerializationException -> "version.json is not valid"
        else -> e.message ?: e.javaClass.simpleName
    }

    /** Returns the newer release, or null when up to date. Throws an Exception with a readable message on failure. */
    suspend fun check(ctx: Context, manual: Boolean = false): UpdateInfo? {
        lastCheckAt = System.currentTimeMillis()
        try {
            val raw = withContext(Dispatchers.IO) {
                val req = Request.Builder().url(MANIFEST_URL).header("Cache-Control", "no-cache").build()
                Api.client.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) error("HTTP ${r.code}")
                    r.body?.string().orEmpty()
                }
            }
            val info = Api.json.decodeFromString<UpdateInfo>(raw)
            val newer = info.versionCode > currentVersionCode(ctx)
            available.value = if (newer) info else null
            lastStatus = if (newer) "update ${info.versionName} available" else "up to date"
            if (newer) UpdateNotifier.notify(ctx, info) else UpdateNotifier.cancel(ctx)
            if (manual) nonce.value++
            return if (newer) info else null
        } catch (e: Exception) {
            lastCheckAt = 0L                       // let the next start / resume try again
            lastStatus = "failed: ${explain(e)}"
            AppLog.e("update", "check failed: ${explain(e)}")
            throw Exception(explain(e), e)
        }
    }

    /** Used on every start and every return to the app: at most one check per [gapMs] unless the last one failed. */
    suspend fun checkIfDue(ctx: Context, gapMs: Long = 30 * 60_000L): UpdateInfo? {
        if (System.currentTimeMillis() - lastCheckAt < gapMs) return available.value
        return check(ctx)
    }

    suspend fun download(ctx: Context, info: UpdateInfo, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "SCFiles.apk")
        Api.client.newCall(Request.Builder().url(info.apkUrl).build()).execute().use { r ->
            if (!r.isSuccessful) error("download failed (HTTP ${r.code})")
            val body = r.body ?: error("empty download")
            val total = body.contentLength()
            body.byteStream().use { input ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    var read = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n)
                        read += n
                        if (total > 0) onProgress(read.toFloat() / total)
                    }
                }
            }
        }
        // refuse anything that is not this app
        val pkg = ctx.packageManager.getPackageArchiveInfo(out.path, 0) ?: error("the downloaded file is not a valid APK")
        if (pkg.packageName != ctx.packageName) error("the downloaded APK is a different app")
        out
    }

    fun canInstall(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ctx.packageManager.canRequestPackageInstalls()

    /** "Install unknown apps" switch for this app (Android 8+). */
    fun openInstallSettings(ctx: Context) {
        ctx.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    fun install(ctx: Context, apk: File) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", apk)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
