package com.scfiles.app.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import java.io.File

/** Times in seconds. intro / recap = [start, end]; credits = the moment the credits begin. */
@Serializable
data class SkipMarks(val intro: List<Double>? = null, val recap: List<Double>? = null, val credits: Double? = null)

@Serializable
data class SkipEntry(
    val intro: List<Double>? = null,
    val recap: List<Double>? = null,
    val credits: Double? = null,
    val episodes: Map<String, SkipMarks> = emptyMap(),      // "s1e3" -> markers that override the defaults above
)

/**
 * Markers live in data/skips.json on your website (no backend change, just edit the file and deploy):
 * { "series-id": { "intro": [30, 95], "episodes": { "s1e2": { "intro": [12, 80], "credits": 2540 } } },
 *   "movie-id":  { "credits": 6900 } }
 */
object Skips {
    const val URL = "https://${Links.HOST}/data/skips.json"
    private var cache: Map<String, SkipEntry>? = null

    private suspend fun load(ctx: Context): Map<String, SkipEntry>? {
        cache?.let { return it }
        val file = File(ctx.filesDir, "skips.json")
        fun parse(raw: String): Map<String, SkipEntry>? = runCatching {
            (Api.json.parseToJsonElement(raw) as JsonObject).mapNotNull { (k, v) ->
                runCatching { Api.json.decodeFromJsonElement(SkipEntry.serializer(), v) }.getOrNull()?.let { k to it }
            }.toMap()
        }.getOrNull()
        val fresh = runCatching { Api.get(URL) }.getOrNull()?.let { raw -> parse(raw)?.also { runCatching { file.writeText(raw) } } }
        val result = fresh ?: runCatching { file.readText() }.getOrNull()?.let { parse(it) }
        if (result != null) cache = result
        return result
    }

    suspend fun marks(ctx: Context, id: String, season: Int, episode: Int): SkipMarks? {
        val entry = load(ctx)?.get(id) ?: return null
        val own = if (season > 0) entry.episodes["s${season}e$episode"] else null
        return SkipMarks(own?.intro ?: entry.intro, own?.recap ?: entry.recap, own?.credits ?: entry.credits)
    }
}
