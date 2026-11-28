package com.scfiles.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

object Api {
    const val BASE = "https://scfiles-backend.onrender.com/api"

    val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    // Render's free tier can take ~50 s to wake up, so the timeouts are generous.
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(60, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    /** Same identity the website uses, so a backend that checks Origin / User-Agent treats the app like the site. */
    private fun request(url: String) = Request.Builder().url(url)
        .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36")
        .header("Accept", "application/json, text/plain, */*")
        .header("Origin", "https://scfiles.vercel.app")
        .header("Referer", "https://scfiles.vercel.app/")
        .build()

    suspend fun get(url: String): String = withContext(Dispatchers.IO) {
        client.newCall(request(url)).execute().use { r ->
            val body = r.body?.string().orEmpty()
            if (!r.isSuccessful) error("HTTP ${r.code} ${body.replace(Regex("\\s+"), " ").take(80)}".trim())
            body
        }
    }

    suspend fun tmdb(path: String): String =
        get("$BASE/tmdb?path=" + URLEncoder.encode(path, "UTF-8"))

    /** Content-Type of a stream (Chromecast needs the mime type up front). Falls back to mp4. */
    suspend fun mimeOf(url: String): String = withContext(Dispatchers.IO) {
        runCatching {
            client.newCall(Request.Builder().url(url).header("Range", "bytes=0-0").build()).execute().use {
                it.header("Content-Type")?.substringBefore(';')?.trim()
            }
        }.getOrNull()?.takeIf { it.startsWith("video/") } ?: "video/mp4"
    }
}
