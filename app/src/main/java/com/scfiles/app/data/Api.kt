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

    suspend fun get(url: String): String = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) error("HTTP ${r.code}")
            r.body?.string() ?: error("empty body")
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
