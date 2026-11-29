package com.scfiles.app.data

import android.content.Context
import android.os.Build
import android.text.format.Formatter
import java.io.File

/** The text "Report a problem" sends along: versions, device, network, state and the recent log. */
object Diagnostics {
    fun build(ctx: Context): String {
        val cat = Repo.catalog.value
        return buildString {
            appendLine("App: SC Files ${Updater.versionName(ctx)} (code ${Updater.currentVersionCode(ctx)})")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Network: ${Net.describe(ctx)}")
            appendLine("Catalog: ${cat?.movies?.size ?: "-"} movies, ${cat?.series?.size ?: "-"} series, ${cat?.collections?.size ?: "-"} collections")
            appendLine("Catalog error: ${Repo.error.value ?: "none"}")
            appendLine("Update check: ${Updater.lastStatus}")
            appendLine("Free space: ${Formatter.formatFileSize(ctx, File(ctx.filesDir.path).usableSpace)}")
            appendLine()
            appendLine("--- recent log ---")
            append(AppLog.text(60).ifBlank { "(empty)" })
        }
    }
}
