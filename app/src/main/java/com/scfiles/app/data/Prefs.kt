package com.scfiles.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

private val Context.store: DataStore<Preferences> by preferencesDataStore("scfiles")

/** Watch progress. season/episode are 0 for movies. */
@Serializable
data class Progress(
    val key: String,
    val id: String,
    val season: Int = 0,
    val episode: Int = 0,
    val posMs: Long = 0,
    val durMs: Long = 0,
    val ts: Long = 0,
)

object Prefs {
    private lateinit var ctx: Context
    private val PROGRESS = stringPreferencesKey("progress")
    private val ser = ListSerializer(Progress.serializer())

    fun init(c: Context) { ctx = c.applicationContext }

    private fun decode(s: String?): List<Progress> =
        s?.let { runCatching { Api.json.decodeFromString(ser, it) }.getOrNull() } ?: emptyList()

    val progress: Flow<List<Progress>> by lazy { ctx.store.data.map { decode(it[PROGRESS]) } }

    suspend fun get(key: String): Progress? = progress.first().firstOrNull { it.key == key }

    /** Subtitle delay (ms) remembered per movie / episode. */
    suspend fun getOffset(key: String): Int = ctx.store.data.first()[intPreferencesKey("off:$key")] ?: 0
    suspend fun setOffset(key: String, ms: Int) { ctx.store.edit { it[intPreferencesKey("off:$key")] = ms } }

    /** Saves a position; finished titles (>95 %) drop out of "Continue watching". */
    suspend fun save(p: Progress) {
        ctx.store.edit { prefs ->
            val rest = decode(prefs[PROGRESS]).filter { it.key != p.key }
            val finished = p.durMs > 0 && p.posMs > p.durMs * 0.95
            val next = if (finished || p.posMs < 15_000) rest else listOf(p.copy(ts = System.currentTimeMillis())) + rest
            prefs[PROGRESS] = Api.json.encodeToString(ser, next.take(40))
        }
    }
}
