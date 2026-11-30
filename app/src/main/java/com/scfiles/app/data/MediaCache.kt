package com.scfiles.app.data

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** One shared on-disk cache (256 MB, oldest first out) used by every player. */
@androidx.annotation.OptIn(UnstableApi::class)
object MediaCache {
    private var cache: SimpleCache? = null

    @Synchronized
    fun get(ctx: Context): SimpleCache = cache ?: SimpleCache(
        File(ctx.applicationContext.cacheDir, "media"),
        LeastRecentlyUsedCacheEvictor(256L * 1024 * 1024),
        StandaloneDatabaseProvider(ctx.applicationContext),
    ).also { cache = it }

    fun upstream(): DefaultHttpDataSource.Factory =
        DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true).setConnectTimeoutMs(20_000).setReadTimeoutMs(30_000)

    fun factory(ctx: Context): CacheDataSource.Factory =
        CacheDataSource.Factory()
            .setCache(get(ctx))
            .setUpstreamDataSourceFactory(upstream())
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    /** Downloads the first [bytes] of [url] into the cache so a player that opens it later starts without waiting. */
    suspend fun prefetch(ctx: Context, url: String, bytes: Long): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val source = factory(ctx).createDataSource()
            CacheWriter(source, DataSpec.Builder().setUri(url).setPosition(0).setLength(bytes).build(), null, null).cache()
        }.onFailure { AppLog.e("prefetch", "failed", it) }.isSuccess
    }

    fun bytes(ctx: Context): Long = runCatching { get(ctx).cacheSpace }.getOrDefault(0L)

    fun clear(ctx: Context) {
        runCatching { val c = get(ctx); c.keys.toList().forEach { c.removeResource(it) } }
    }
}
