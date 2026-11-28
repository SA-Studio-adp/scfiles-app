package com.scfiles.app.data

import android.content.Context
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.io.File
import java.util.concurrent.ConcurrentHashMap

object Repo {
    private lateinit var dir: File
    private val _catalog = MutableStateFlow<Catalog?>(null)
    val catalog: StateFlow<Catalog?> = _catalog.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val tmdbMem = ConcurrentHashMap<String, String>()
    private val tmdbGate = Semaphore(6)
    private const val TMDB_TTL = 7L * 24 * 3600 * 1000

    fun init(ctx: Context) {
        dir = File(ctx.filesDir, "cache").also { it.mkdirs() }
        File(dir, "tmdb").mkdirs()
    }

    private val movieSer = ListSerializer(Movie.serializer())
    private val seriesSer = ListSerializer(Series.serializer())
    private val colSer = MapSerializer(String.serializer(), MovieCollection.serializer())

    private fun readDisk(): Catalog? = runCatching {
        Catalog(
            Api.json.decodeFromString(movieSer, File(dir, "movies.json").readText()),
            Api.json.decodeFromString(seriesSer, File(dir, "series.json").readText()),
            Api.json.decodeFromString(colSer, File(dir, "collections.json").readText()),
        )
    }.getOrNull()

    /** Shows the cached catalog instantly (if any), then refreshes from the backend. */
    suspend fun load() {
        _error.value = null
        if (_catalog.value == null) readDisk()?.let { _catalog.value = it }
        try {
            val (m, s, c) = coroutineScope {
                val a = async { Api.get("${Api.BASE}/movies") }
                val b = async { Api.get("${Api.BASE}/series") }
                val d = async { Api.get("${Api.BASE}/collections") }
                Triple(a.await(), b.await(), d.await())
            }
            val cat = Catalog(
                Api.json.decodeFromString(movieSer, m),
                Api.json.decodeFromString(seriesSer, s),
                Api.json.decodeFromString(colSer, c),
            )
            _catalog.value = cat
            runCatching {
                File(dir, "movies.json").writeText(m)
                File(dir, "series.json").writeText(s)
                File(dir, "collections.json").writeText(c)
            }
        } catch (e: Exception) {
            if (_catalog.value == null) _error.value = e.message ?: "Could not load"
        }
    }

    /* ───────────── TMDB with memory + disk cache ───────────── */

    private suspend fun tmdbRaw(path: String): String? {
        tmdbMem[path]?.let { return it }
        val f = File(File(dir, "tmdb"), path.replace(Regex("[^A-Za-z0-9]"), "_").take(120) + ".json")
        val fresh = f.exists() && System.currentTimeMillis() - f.lastModified() < TMDB_TTL
        if (fresh) runCatching { f.readText() }.getOrNull()?.let { tmdbMem[path] = it; return it }
        return tmdbGate.withPermit {
            try {
                Api.tmdb(path).also { tmdbMem[path] = it; runCatching { f.writeText(it) } }
            } catch (e: Exception) {
                if (f.exists()) runCatching { f.readText() }.getOrNull() else null   // stale beats nothing
            }
        }
    }

    suspend fun movieMeta(id: Long): TmdbTitle? =
        tmdbRaw("/movie/$id?language=en-US")?.let { runCatching { Api.json.decodeFromString<TmdbTitle>(it) }.getOrNull() }

    suspend fun seriesMeta(id: Long): TmdbTitle? =
        tmdbRaw("/tv/$id?language=en-US")?.let { runCatching { Api.json.decodeFromString<TmdbTitle>(it) }.getOrNull() }

    suspend fun seasonMeta(id: Long, season: Int): TmdbSeason? =
        tmdbRaw("/tv/$id/season/$season?language=en-US")?.let { runCatching { Api.json.decodeFromString<TmdbSeason>(it) }.getOrNull() }
}
