package com.scfiles.app.data

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File

enum class DlState { QUEUED, RUNNING, PAUSED, DONE, FAILED }

data class DlStatus(val state: DlState, val bytes: Long, val total: Long, val note: String? = null) {
    val percent: Int get() = if (total > 0) ((bytes * 100) / total).toInt().coerceIn(0, 100) else 0
}

/** A finished download: the video file and its subtitle files. */
class DlReady(val file: File, val subs: Map<String, File>)

object Downloads {
    private fun dm(ctx: Context): DownloadManager = ctx.getSystemService(DownloadManager::class.java)!!
    private fun dir(ctx: Context): File? =
        ctx.getExternalFilesDir(Environment.DIRECTORY_MOVIES)?.let { File(it, "scfiles").also { d -> d.mkdirs() } }
    private fun subsDir(ctx: Context): File = File(ctx.filesDir, "dl_subs").also { it.mkdirs() }
    private fun safe(s: String) = s.replace(Regex("[^A-Za-z0-9._-]"), "_")

    /** Queues a download. Android shows the progress notification and keeps going when the app is closed. */
    suspend fun start(
        ctx: Context, key: String, id: String, season: Int, episode: Int, title: String,
        src: Source, subs: Map<String, String>, wifiOnly: Boolean,
    ) {
        val folder = dir(ctx) ?: error("no storage available for downloads")
        Prefs.downloads.first().firstOrNull { it.key == key }?.let { remove(ctx, it) }     // replace an older copy
        val name = "${safe(key)}_${src.quality}p.mp4"
        File(folder, name).delete()

        val req = DownloadManager.Request(Uri.parse(src.url))
            .setTitle("SC Files · $title")
            .setDescription("${src.quality}p")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(ctx, Environment.DIRECTORY_MOVIES, "scfiles/$name")
            .setAllowedNetworkTypes(
                if (wifiOnly) DownloadManager.Request.NETWORK_WIFI
                else DownloadManager.Request.NETWORK_WIFI or DownloadManager.Request.NETWORK_MOBILE,
            )
        val dmId = withContext(Dispatchers.IO) { dm(ctx).enqueue(req) }

        // subtitle files are tiny: fetch them right away so they work offline too
        val savedSubs = withContext(Dispatchers.IO) {
            subs.mapNotNull { (lang, url) ->
                runCatching {
                    val f = File(subsDir(ctx), "${safe(key)}_$lang.sub")
                    f.writeText(Api.get(url))
                    lang to f.name
                }.getOrNull()
            }.toMap()
        }
        Prefs.updateDownloads { list ->
            list.filter { it.key != key } + DownloadItem(key, id, season, episode, title, src.quality, dmId, name, savedSubs, System.currentTimeMillis())
        }
        AppLog.add("download", "queued $key ${src.quality}p")
    }

    suspend fun status(ctx: Context, item: DownloadItem): DlStatus = withContext(Dispatchers.IO) {
        dm(ctx).query(DownloadManager.Query().setFilterById(item.dmId))?.use { c ->
            if (!c.moveToFirst()) return@use DlStatus(DlState.FAILED, 0, 0, "cancelled")
            val st = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val got = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            val reason = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
            when (st) {
                DownloadManager.STATUS_SUCCESSFUL -> DlStatus(DlState.DONE, got, if (total > 0) total else got)
                DownloadManager.STATUS_FAILED -> DlStatus(
                    DlState.FAILED, got, total,
                    if (reason == DownloadManager.ERROR_INSUFFICIENT_SPACE) "not enough storage" else "error $reason",
                )
                DownloadManager.STATUS_PAUSED -> DlStatus(DlState.PAUSED, got, total, "waiting for network")
                DownloadManager.STATUS_PENDING -> DlStatus(DlState.QUEUED, got, total)
                else -> DlStatus(DlState.RUNNING, got, total)
            }
        } ?: DlStatus(DlState.FAILED, 0, 0, "unavailable")
    }

    /** The offline copy of [key], only when it has fully downloaded. */
    suspend fun ready(ctx: Context, key: String): DlReady? {
        val item = Prefs.downloads.first().firstOrNull { it.key == key } ?: return null
        val f = File(dir(ctx) ?: return null, item.file)
        if (!f.exists() || f.length() == 0L) return null
        if (status(ctx, item).state != DlState.DONE) return null
        val subs = item.subs.mapValues { File(subsDir(ctx), it.value) }.filterValues { it.exists() }
        return DlReady(f, subs)
    }

    /** Cancels a running download or deletes a finished one (video + subtitles). */
    suspend fun remove(ctx: Context, item: DownloadItem) = withContext(Dispatchers.IO) {
        runCatching { dm(ctx).remove(item.dmId) }
        dir(ctx)?.let { File(it, item.file).delete() }
        item.subs.values.forEach { File(subsDir(ctx), it).delete() }
        Prefs.updateDownloads { l -> l.filter { it.key != item.key } }
    }

    fun usedBytes(ctx: Context): Long = dir(ctx)?.listFiles()?.sumOf { it.length() } ?: 0L
}
