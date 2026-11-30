package com.scfiles.app.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive

/** One playable file: quality in p (1080, 720 …) and its /dl/ stream url. */
data class Source(val quality: Int, val url: String)

private fun qualityOf(key: String): Int = key.filter { it.isDigit() }.toIntOrNull() ?: 0

fun buildSources(map: Map<String, String>?, single: String?, singleQuality: String?): List<Source> {
    val list = map.orEmpty().mapNotNull { (k, v) ->
        if (v.isBlank()) null else Source(qualityOf(k).takeIf { it > 0 } ?: 720, v)
    }.toMutableList()
    if (list.isEmpty() && !single.isNullOrBlank()) {
        list += Source(singleQuality?.let { qualityOf(it) }?.takeIf { it > 0 } ?: 1080, single)
    }
    return list.distinctBy { it.quality }.sortedByDescending { it.quality }
}

/* ───────────── backend: /api/movies, /api/series, /api/collections ───────────── */

@Serializable
data class Movie(
    val id: String,
    val tmdb_id: JsonPrimitive? = null,          // number or string depending on the entry
    val extras: String? = null,
    val downloads: Map<String, String>? = null,  // { "480": url, "720": url, "1080": url }
    val download: String? = null,                // collection movies: single url + quality
    val quality: String? = null,
    val subtitles: Map<String, String>? = null,  // { "en": url }
) {
    val tmdbId: Long? get() = tmdb_id?.content?.toLongOrNull()
    val sources: List<Source> get() = buildSources(downloads, download, quality)
}

@Serializable
data class Episode(
    val ep_number: Int,
    val links: Map<String, String> = emptyMap(),
    val subtitle: String? = null,
    val subtitles: Map<String, String>? = null,
) {
    val sources: List<Source> get() = buildSources(links, null, null)
    val subs: Map<String, String>
        get() = buildMap {
            subtitle?.takeIf { it.isNotBlank() }?.let { put("en", it) }
            subtitles?.let { putAll(it) }
        }
}

@Serializable
data class Season(val season_number: Int, val episodes: List<Episode> = emptyList())

@Serializable
data class Series(
    val id: String,
    val tmdb_id: JsonPrimitive? = null,
    val seasons: List<Season> = emptyList(),
) {
    val tmdbId: Long? get() = tmdb_id?.content?.toLongOrNull()
}

@Serializable
data class MovieCollection(
    val name: String = "",
    val banner: String? = null,
    @SerialName("bg-music") val bgMusic: String? = null,
    val movies: List<Movie> = emptyList(),
)

/* ───────────── TMDB (through the backend proxy) ───────────── */

@Serializable data class Genre(val name: String = "")

@Serializable
data class TmdbTitle(
    val title: String? = null,
    val name: String? = null,
    val overview: String? = null,
    val tagline: String? = null,
    val poster_path: String? = null,
    val backdrop_path: String? = null,
    val vote_average: Double? = null,
    val release_date: String? = null,
    val first_air_date: String? = null,
    val runtime: Int? = null,
    val episode_run_time: List<Int>? = null,
    val genres: List<Genre>? = null,
) {
    val displayTitle: String get() = title ?: name ?: ""
    val year: String? get() = (release_date ?: first_air_date)?.take(4)?.takeIf { it.length == 4 }
    val minutes: Int? get() = runtime ?: episode_run_time?.firstOrNull()
}

@Serializable
data class TmdbEpisode(
    val episode_number: Int = 0,
    val name: String? = null,
    val overview: String? = null,
    val still_path: String? = null,
    val runtime: Int? = null,
)

@Serializable data class TmdbSeason(val episodes: List<TmdbEpisode> = emptyList())

@Serializable data class TmdbResult(val id: Long = 0)

@Serializable data class TmdbResults(val results: List<TmdbResult> = emptyList())

@Serializable
data class CastMember(val id: Long = 0, val name: String = "", val character: String? = null, val profile_path: String? = null)

@Serializable
data class CrewMember(val id: Long = 0, val name: String = "", val job: String? = null, val profile_path: String? = null)

@Serializable
data class TmdbCredits(val cast: List<CastMember> = emptyList(), val crew: List<CrewMember> = emptyList())

/** A person card: cast member (subtitle = character) or crew (subtitle = their jobs). */
data class Person(val name: String, val subtitle: String?, val photo: String?)

private val KEY_JOBS = listOf(
    "Director", "Writer", "Screenplay", "Story", "Novel", "Creator",
    "Producer", "Executive Producer", "Original Music Composer", "Music", "Director of Photography", "Editor",
)

/** Same cast the website shows (first 14), as cards. */
fun TmdbCredits.castPeople(max: Int = 14): List<Person> =
    cast.filter { it.name.isNotBlank() }.take(max).map { Person(it.name, it.character?.takeIf { c -> c.isNotBlank() }, it.profile_path) }

/** Key crew: director, writers, producers, music, cinematography, editing; one card per person with all their jobs. */
fun TmdbCredits.crewPeople(max: Int = 12): List<Person> =
    crew.filter { it.name.isNotBlank() && it.job in KEY_JOBS }
        .groupBy { it.name }
        .map { (name, items) ->
            val jobs = items.mapNotNull { it.job }.distinct().sortedBy { KEY_JOBS.indexOf(it) }
            Triple(name, jobs, items.firstNotNullOfOrNull { it.profile_path })
        }
        .sortedBy { KEY_JOBS.indexOf(it.second.firstOrNull()) }
        .take(max)
        .map { Person(it.first, it.second.joinToString(" · "), it.third) }


/* ───────────── whole catalog ───────────── */

class Catalog(
    val movies: List<Movie>,
    val series: List<Series>,
    val collections: Map<String, MovieCollection>,
) {
    fun movie(id: String) = movies.firstOrNull { it.id == id }
    fun seriesById(id: String) = series.firstOrNull { it.id == id }
    fun collectionMovie(id: String) = collections.values.flatMap { it.movies }.firstOrNull { it.id == id }
}

/** What a poster card needs. */
data class Entry(val id: String, val tmdbId: Long?, val series: Boolean, val extras: String?)

fun Catalog.entries(): List<Entry> =
    movies.map { Entry(it.id, it.tmdbId, false, it.extras) } +
        series.map { Entry(it.id, it.tmdbId, true, null) }

fun prettyTitle(id: String) = id.replace('-', ' ').replaceFirstChar { it.uppercase() }
fun tmdbImage(path: String?, size: String = "w342") = path?.let { "https://image.tmdb.org/t/p/$size$it" }
