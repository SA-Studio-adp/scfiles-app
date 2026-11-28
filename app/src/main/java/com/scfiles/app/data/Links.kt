package com.scfiles.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri

/** Share links point at the website; if the app is installed Android opens it instead (App Links). */
object Links {
    const val HOST = "scfiles.vercel.app"

    private fun seg(s: String) = Uri.encode(s)
    fun movie(id: String) = "https://$HOST/movie/${seg(id)}"
    fun series(id: String) = "https://$HOST/series/${seg(id)}"
    fun season(id: String, s: Int) = "https://$HOST/series/${seg(id)}/season/$s"
    fun episode(id: String, s: Int, e: Int) = "https://$HOST/series/${seg(id)}/season/$s/episode/$e"
    fun collection(key: String) = "https://$HOST/collection/${seg(key)}"

    /** Maps an incoming https://scfiles.vercel.app/... link to an in-app route (null = not ours). */
    fun route(uri: Uri): String? {
        val segs = (uri.encodedPath ?: return null).split('/').filter { it.isNotEmpty() }.map { Uri.decode(it) }
        fun id(i: Int) = segs.getOrNull(i)?.let { Uri.encode(it) }
        return when (segs.firstOrNull()) {
            "movie" -> id(1)?.let { "detail?id=$it" }
            "series" -> {
                val s = if (segs.getOrNull(2) == "season") segs.getOrNull(3)?.toIntOrNull() ?: 0 else 0
                id(1)?.let { "detail?id=$it&s=$s" }
            }
            "collection" -> segs.getOrNull(1)?.let { "grid?kind=${Uri.encode("collection:$it")}" }
            "player" -> {
                val s = if (segs.getOrNull(2) == "s") segs.getOrNull(3)?.toIntOrNull() ?: 0 else 0
                val e = if (segs.getOrNull(4) == "e") segs.getOrNull(5)?.toIntOrNull() ?: 0 else 0
                id(1)?.let { "player?id=$it&s=$s&e=$e" }
            }
            else -> null
        }
    }
}

fun shareLink(ctx: Context, title: String, url: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, "$title\nWatch on SC Files: $url")
    }
    ctx.startActivity(Intent.createChooser(send, "Share via").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
