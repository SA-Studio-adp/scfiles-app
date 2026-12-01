package com.scfiles.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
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

/** One offline download (the file itself is managed by Android's DownloadManager). */
@Serializable
data class DownloadItem(
    val key: String,
    val id: String,
    val season: Int = 0,
    val episode: Int = 0,
    val title: String,
    val quality: Int,
    val dmId: Long,
    val file: String,
    val subs: Map<String, String> = emptyMap(),   // language -> local subtitle file
    val ts: Long = 0,
)

data class AppSettings(
    val qualityWifi: Int = 0,            // 0 = highest available, otherwise the highest quality up to this many p
    val qualityData: Int = 720,
    val subtitleSize: Int = 1,           // 0 small, 1 medium, 2 large
    val subsDefault: Boolean = true,     // turn subtitles on automatically
    val themeMusic: Boolean = true,      // collection theme music
    val autoNext: Boolean = true,        // "Up next" countdown after an episode
    val wifiOnlyDownloads: Boolean = true,
    val autoLowerQuality: Boolean = true, // offer a lower quality when playback keeps buffering
    val backgroundAudio: Boolean = true,  // keep playing (audio) when the screen turns off / you leave the app
    val showTimestamp: Boolean = false,   // developer: show the playback time in the player (to note skip-intro markers)
    val updateNotifications: Boolean = true, // notification when a new app version is available
)

object Prefs {
    private lateinit var ctx: Context
    private val PROGRESS = stringPreferencesKey("progress")
    private val WATCHED = stringSetPreferencesKey("watched")
    private val DOWNLOADS = stringPreferencesKey("downloads")
    private val Q_WIFI = intPreferencesKey("s_q_wifi")
    private val Q_DATA = intPreferencesKey("s_q_data")
    private val SUB_SIZE = intPreferencesKey("s_sub_size")
    private val SUBS_DEFAULT = booleanPreferencesKey("s_subs_default")
    private val MUSIC = booleanPreferencesKey("s_music")
    private val AUTO_NEXT = booleanPreferencesKey("s_auto_next")
    private val DL_WIFI = booleanPreferencesKey("s_dl_wifi")
    private val AUTO_LOWER = booleanPreferencesKey("s_auto_lower")
    private val BG_AUDIO = booleanPreferencesKey("s_bg_audio")
    private val SHOW_TS = booleanPreferencesKey("s_show_ts")
    private val UPD_NOTIF = booleanPreferencesKey("s_upd_notif")
    private val ser = ListSerializer(Progress.serializer())
    private val dlSer = ListSerializer(DownloadItem.serializer())

    fun init(c: Context) { ctx = c.applicationContext }

    private fun decode(s: String?): List<Progress> =
        s?.let { runCatching { Api.json.decodeFromString(ser, it) }.getOrNull() } ?: emptyList()

    private fun decodeDl(s: String?): List<DownloadItem> =
        s?.let { runCatching { Api.json.decodeFromString(dlSer, it) }.getOrNull() } ?: emptyList()

    /* ───── watch progress ───── */

    val progress: Flow<List<Progress>> by lazy { ctx.store.data.map { decode(it[PROGRESS]) } }

    suspend fun get(key: String): Progress? = progress.first().firstOrNull { it.key == key }

    /** Subtitle delay (ms) remembered per movie / episode. */
    suspend fun getOffset(key: String): Int = ctx.store.data.first()[intPreferencesKey("off:$key")] ?: 0
    suspend fun setOffset(key: String, ms: Int) { ctx.store.edit { it[intPreferencesKey("off:$key")] = ms } }

    /** Saves a position; finished titles (>95 %) drop out of "Continue watching" and count as watched. */
    suspend fun save(p: Progress) {
        ctx.store.edit { prefs ->
            val rest = decode(prefs[PROGRESS]).filter { it.key != p.key }
            val finished = p.durMs > 0 && p.posMs > p.durMs * 0.95
            val next = if (finished || p.posMs < 15_000) rest else listOf(p.copy(ts = System.currentTimeMillis())) + rest
            prefs[PROGRESS] = Api.json.encodeToString(ser, next.take(40))
            if (finished) prefs[WATCHED] = (prefs[WATCHED] ?: emptySet()) + p.key
        }
    }

    /** "Remove" in Continue watching. */
    suspend fun removeProgress(key: String) {
        ctx.store.edit { prefs -> prefs[PROGRESS] = Api.json.encodeToString(ser, decode(prefs[PROGRESS]).filter { it.key != key }) }
    }

    /** "Mark as watched": leaves Continue watching and gets a check mark. */
    suspend fun markWatched(key: String) {
        ctx.store.edit { prefs ->
            prefs[PROGRESS] = Api.json.encodeToString(ser, decode(prefs[PROGRESS]).filter { it.key != key })
            prefs[WATCHED] = (prefs[WATCHED] ?: emptySet()) + key
        }
    }

    suspend fun unmarkWatched(key: String) {
        ctx.store.edit { prefs -> prefs[WATCHED] = (prefs[WATCHED] ?: emptySet()) - key }
    }

    val watched: Flow<Set<String>> by lazy { ctx.store.data.map { it[WATCHED] ?: emptySet() } }

    /* ───── settings ───── */

    private fun readSettings(p: Preferences) = AppSettings(
        qualityWifi = p[Q_WIFI] ?: 0,
        qualityData = p[Q_DATA] ?: 720,
        subtitleSize = p[SUB_SIZE] ?: 1,
        subsDefault = p[SUBS_DEFAULT] ?: true,
        themeMusic = p[MUSIC] ?: true,
        autoNext = p[AUTO_NEXT] ?: true,
        wifiOnlyDownloads = p[DL_WIFI] ?: true,
        autoLowerQuality = p[AUTO_LOWER] ?: true,
        backgroundAudio = p[BG_AUDIO] ?: true,
        showTimestamp = p[SHOW_TS] ?: false,
        updateNotifications = p[UPD_NOTIF] ?: true,
    )

    val settings: Flow<AppSettings> by lazy { ctx.store.data.map { readSettings(it) } }

    suspend fun settingsNow(): AppSettings = settings.first()

    suspend fun updateSettings(change: (AppSettings) -> AppSettings) {
        ctx.store.edit { p ->
            val n = change(readSettings(p))
            p[Q_WIFI] = n.qualityWifi; p[Q_DATA] = n.qualityData; p[SUB_SIZE] = n.subtitleSize
            p[SUBS_DEFAULT] = n.subsDefault; p[MUSIC] = n.themeMusic; p[AUTO_NEXT] = n.autoNext; p[DL_WIFI] = n.wifiOnlyDownloads
            p[AUTO_LOWER] = n.autoLowerQuality; p[BG_AUDIO] = n.backgroundAudio; p[SHOW_TS] = n.showTimestamp; p[UPD_NOTIF] = n.updateNotifications
        }
    }

    /* ───── downloads list ───── */

    val downloads: Flow<List<DownloadItem>> by lazy { ctx.store.data.map { decodeDl(it[DOWNLOADS]) } }

    suspend fun updateDownloads(change: (List<DownloadItem>) -> List<DownloadItem>) {
        ctx.store.edit { p -> p[DOWNLOADS] = Api.json.encodeToString(dlSer, change(decodeDl(p[DOWNLOADS]))) }
    }
}
