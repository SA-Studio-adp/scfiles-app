package com.scfiles.app.data

import android.content.Context
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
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

    /* The API may repeat ids and the odd entry may not match the model: never let one bad item sink the list. */
    private fun <T> parseList(raw: String, ser: KSerializer<T>): List<T> {
        val arr: JsonArray = when (val root = Api.json.parseToJsonElement(raw)) {
            is JsonArray -> root
            is JsonObject -> (root.values.firstOrNull { it is JsonArray } as? JsonArray) ?: error("unexpected response shape")
            else -> error("unexpected response")
        }
        return arr.mapNotNull { runCatching { Api.json.decodeFromJsonElement(ser, it) }.getOrNull() }
    }

    private fun parseCollections(raw: String): Map<String, MovieCollection> {
        val root = Api.json.parseToJsonElement(raw) as? JsonObject ?: error("unexpected response shape")
        return root.mapNotNull { (k, v) ->
            runCatching { Api.json.decodeFromJsonElement(MovieCollection.serializer(), v) }.getOrNull()?.let { k to it }
        }.toMap()
    }

    private fun parseMovies(raw: String) = parseList(raw, Movie.serializer()).distinctBy { it.id }
    private fun parseSeries(raw: String) = parseList(raw, Series.serializer()).distinctBy { it.id }

    private fun readDisk(): Catalog? {
        fun text(n: String) = runCatching { File(dir, n).readText() }.getOrNull()
        val m = text("movies.json")?.let { runCatching { parseMovies(it) }.getOrNull() }
        val s = text("series.json")?.let { runCatching { parseSeries(it) }.getOrNull() }
        val c = text("collections.json")?.let { runCatching { parseCollections(it) }.getOrNull() }
        if (m == null && s == null && c == null) return null
        return Catalog(m.orEmpty(), s.orEmpty(), c.orEmpty())
    }

    private class Fetched<T>(val raw: String?, val value: T?, val note: String?)

    private suspend fun <T> fetch(name: String, parse: (String) -> T): Fetched<T> =
        try {
            val raw = Api.get("${Api.BASE}/$name")
            Fetched(raw, parse(raw), null)
        } catch (e: Exception) {
            Fetched(null, null, "$name: ${e.message ?: e.javaClass.simpleName}")
        }

    /**
     * Shows the cached catalog instantly (if any), then refreshes from the backend.
     * Each endpoint is independent (like the website): one failing does not hide the others.
     * Returns true when at least one endpoint answered.
     */
    suspend fun load(): Boolean {
        _error.value = null
        if (_catalog.value == null) readDisk()?.let { _catalog.value = it }
        val (m, s, c) = coroutineScope {
            val a = async { fetch("movies") { parseMovies(it) } }
            val b = async { fetch("series") { parseSeries(it) } }
            val d = async { fetch("collections") { parseCollections(it) } }
            Triple(a.await(), b.await(), d.await())
        }
        val prev = _catalog.value
        val anyOk = m.value != null || s.value != null || c.value != null
        val movies = m.value ?: prev?.movies.orEmpty()
        val series = s.value ?: prev?.series.orEmpty()
        val cols = c.value ?: prev?.collections.orEmpty()

        if (!anyOk || (movies.isEmpty() && series.isEmpty() && cols.isEmpty())) {
            if (prev == null) {
                val notes = listOfNotNull(m.note, s.note, c.note)
                _error.value = if (notes.isEmpty()) "The server returned no titles." else notes.joinToString("\n")
                AppLog.add("catalog", _error.value ?: "load failed")
            }
            return prev != null
        }
        _catalog.value = Catalog(movies, series, cols)
        runCatching {
            m.raw?.let { File(dir, "movies.json").writeText(it) }
            s.raw?.let { File(dir, "series.json").writeText(it) }
            c.raw?.let { File(dir, "collections.json").writeText(it) }
        }
        return true
    }

    /* ───────────── TMDB with memory + disk cache ───────────── */

    private suspend fun tmdbRaw(path: String): String? {
        tmdbMem[path]?.let { return it }
        val f = File(File(dir, "tmdb"), path.replace(Regex("[^A-Za-z0-9]"), "_").take(120) + ".json")
        val fresh = f.exists() && System.currentTimeMillis() - f.lastModified() < TMDB_TTL
        if (fresh) runCatching { f.readText() }.getOrNull()?.let { tmdbMem[path] = it; return it }
        return tmdbGate.withPermit {
            try {
                Api.tmdb(path).also {
                    if (!it.trimStart().startsWith("{\"error\"") && !it.contains("\"success\":false")) {
                        tmdbMem[path] = it; runCatching { f.writeText(it) }
                    }
                }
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

    /** Same call the website makes: /movie|tv/{id}/credits */
    suspend fun credits(id: Long, series: Boolean): TmdbCredits? =
        tmdbRaw("/${if (series) "tv" else "movie"}/$id/credits?language=en-US")
            ?.let { runCatching { Api.json.decodeFromString<TmdbCredits>(it) }.getOrNull() }

    /** TMDB posters/metadata + downloaded update files (the catalog itself is kept: it makes the app open offline). */
    fun cacheBytes(ctx: Context): Long =
        File(dir, "tmdb").walkTopDown().filter { it.isFile }.sumOf { it.length() } +
            File(ctx.cacheDir, "updates").walkTopDown().filter { it.isFile }.sumOf { it.length() } +
            MediaCache.bytes(ctx)

    fun clearCache(ctx: Context) {
        tmdbMem.clear()
        MediaCache.clear(ctx)
        File(dir, "tmdb").listFiles()?.forEach { it.delete() }
        File(ctx.cacheDir, "updates").deleteRecursively()
    }

    /** TMDB "recommendations" for a title (TMDB ids). */
    suspend fun recommendationIds(tmdbId: Long, series: Boolean): List<Long> =
        tmdbRaw("/${if (series) "tv" else "movie"}/$tmdbId/recommendations?language=en-US")
            ?.let { runCatching { Api.json.decodeFromString<TmdbResults>(it) }.getOrNull() }
            ?.results?.map { it.id }.orEmpty()

    /**
     * Titles from YOUR catalog that TMDB recommends for the given seed titles. The seeds are interleaved
     * (best of each first) so one favourite does not drown out the others.
     */
    suspend fun recommend(cat: Catalog, seeds: List<Entry>, exclude: Set<String>, max: Int = 20): List<Entry> {
        if (seeds.isEmpty()) return emptyList()
        val movies = cat.movies.filter { it.tmdbId != null }.associateBy { it.tmdbId!! }
        val series = cat.series.filter { it.tmdbId != null }.associateBy { it.tmdbId!! }
        val lists = coroutineScope {
            seeds.map { s -> async { s.series to (s.tmdbId?.let { recommendationIds(it, s.series) }.orEmpty()) } }.awaitAll()
        }
        val out = LinkedHashMap<String, Entry>()
        val longest = lists.maxOfOrNull { it.second.size } ?: 0
        for (rank in 0 until longest) {
            for ((isSeries, ids) in lists) {
                val tid = ids.getOrNull(rank) ?: continue
                val e = if (isSeries) series[tid]?.let { Entry(it.id, it.tmdbId, true, null) }
                        else movies[tid]?.let { Entry(it.id, it.tmdbId, false, it.extras) }
                if (e != null && e.id !in exclude && e.id !in out) out[e.id] = e
                if (out.size >= max) return out.values.toList()
            }
        }
        return out.values.toList()
    }
}
