package com.scfiles.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import com.scfiles.app.data.*

@Composable
fun DetailScreen(
    id: String, initialSeason: Int = 0, onBack: () -> Unit,
    onPlay: (id: String, season: Int, episode: Int) -> Unit,
    onOpenEntry: (Entry) -> Unit = {},
) {
    val ctx = LocalContext.current
    val layout = rememberLayout()
    val titleState = remember { mutableStateOf("") }
    val catalog by Repo.catalog.collectAsStateWithLifecycle()
    val progress by Prefs.progress.collectAsStateWithLifecycle(initialValue = emptyList())
    val watched by Prefs.watched.collectAsStateWithLifecycle(initialValue = emptySet())
    val scope = rememberCoroutineScope()
    val cat = catalog

    Box(Modifier.fillMaxSize().background(Bg)) {
        if (cat == null) {
            Loading()
        } else {
            val movie = cat.movie(id) ?: cat.collectionMovie(id)
            val series = if (movie == null) cat.seriesById(id) else null
            val tmdbId = movie?.tmdbId ?: series?.tmdbId

            val meta by produceState<TmdbTitle?>(null, id, tmdbId) {
                value = tmdbId?.let { if (series != null) Repo.seriesMeta(it) else Repo.movieMeta(it) }
            }
            val seasons = series?.seasons.orEmpty().sortedBy { it.season_number }
            var seasonSel by rememberSaveable(id, initialSeason) {
                mutableIntStateOf(initialSeason.takeIf { s -> seasons.any { it.season_number == s } } ?: seasons.firstOrNull()?.season_number ?: 1)
            }
            val shownTitle = meta?.displayTitle?.takeIf { it.isNotBlank() } ?: prettyTitle(id)
            SideEffect { titleState.value = shownTitle }
            val seasonMeta by produceState<TmdbSeason?>(null, tmdbId, seasonSel, series != null) {
                value = if (series != null && tmdbId != null) Repo.seasonMeta(tmdbId, seasonSel) else null
            }

            val credits by produceState<TmdbCredits?>(null, tmdbId, series != null) {
                value = tmdbId?.let { Repo.credits(it, series != null) }
            }
            val last = progress.firstOrNull { it.id == id }
            val firstEp = seasons.firstOrNull()?.let { s -> s.episodes.minByOrNull { it.ep_number }?.let { s.season_number to it.ep_number } }

            LazyColumn(
                modifier = Modifier.widthIn(max = layout.contentMax).align(Alignment.TopCenter),
                contentPadding = WindowInsets.navigationBars.asPaddingValues(),
            ) {
                item {
                    // never taller than ~55 % of the screen: a landscape phone or tablet would otherwise show a giant backdrop
                    val backdropH = minOf(minOf(layout.widthDp.toFloat(), layout.contentMax.value) * 10f / 16f, layout.heightDp * 0.55f).dp
                    Box(Modifier.fillMaxWidth().height(backdropH).background(Surface2)) {
                        tmdbImage(meta?.backdrop_path ?: meta?.poster_path, "w780")?.let {
                            AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        }
                        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Bg))))
                    }
                }
                item {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        Text(
                            meta?.displayTitle?.takeIf { it.isNotBlank() } ?: prettyTitle(id),
                            color = TextC, fontSize = 26.sp, fontWeight = FontWeight.Black,
                        )
                        val bits = buildList {
                            meta?.vote_average?.takeIf { it > 0 }?.let { add("★ %.1f".format(it)) }
                            meta?.year?.let { add(it) }
                            meta?.minutes?.takeIf { it > 0 }?.let { add(if (it >= 60) "${it / 60}h ${it % 60}m" else "${it}m") }
                            meta?.genres?.take(3)?.map { it.name }?.takeIf { it.isNotEmpty() }?.let { add(it.joinToString(" · ")) }
                        }
                        if (bits.isNotEmpty()) Text(bits.joinToString("  ·  "), color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))

                        val qualities = (movie?.sources ?: seasons.firstOrNull()?.episodes?.firstOrNull()?.sources).orEmpty()
                        if (qualities.isNotEmpty() || !movie?.extras.isNullOrBlank()) {
                            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                qualities.forEach { Tag("${it.quality}P") }
                                movie?.extras?.takeIf { it.isNotBlank() }?.let { Tag(it.uppercase()) }
                            }
                        }

                        Button(
                            onClick = {
                                if (series != null) {
                                    val s = last?.season?.takeIf { it > 0 } ?: firstEp?.first
                                    val e = last?.episode?.takeIf { it > 0 } ?: firstEp?.second
                                    if (s != null && e != null) onPlay(id, s, e)
                                } else onPlay(id, 0, 0)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Amber, contentColor = Color.Black),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().padding(top = 16.dp).height(48.dp),
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                when {
                                    series != null && last != null && last.season > 0 -> "Resume S${last.season} · E${last.episode}"
                                    series != null -> "Play S${firstEp?.first ?: 1} · E${firstEp?.second ?: 1}"
                                    last != null -> "Resume"
                                    else -> "Play"
                                },
                                fontWeight = FontWeight.Bold,
                            )
                        }

                        if (movie != null) {
                            DownloadControl(
                                key = id, id = id, season = 0, episode = 0, title = shownTitle,
                                sources = movie.sources, subs = movie.subtitles.orEmpty().filterValues { it.isNotBlank() },
                                compact = false, modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                            )
                            val isWatched = id in watched
                            TextButton(onClick = { scope.launch { if (isWatched) Prefs.unmarkWatched(id) else Prefs.markWatched(id) } }) {
                                Text(if (isWatched) "✓ Watched  (tap to undo)" else "Mark as watched", color = Muted, fontSize = 12.sp)
                            }
                        }

                        meta?.tagline?.takeIf { it.isNotBlank() }?.let {
                            Text("“$it”", color = Muted, fontSize = 13.sp, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic, modifier = Modifier.padding(top = 16.dp))
                        }
                        meta?.overview?.takeIf { it.isNotBlank() }?.let {
                            Text(it, color = TextC.copy(alpha = 0.85f), fontSize = 14.sp, lineHeight = 21.sp, modifier = Modifier.padding(top = 12.dp))
                        }
                    }
                }

                item { CastCrewSections(credits) }

                if (series != null && seasons.isNotEmpty()) {
                    item {
                      Column {
                        Text("Episodes", color = TextC, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 10.dp))
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(seasons, key = { it.season_number }) { s ->
                                val sel = s.season_number == seasonSel
                                Text(
                                    "Season ${s.season_number}",
                                    color = if (sel) Color.Black else TextC, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clip(RoundedCornerShape(20.dp))
                                        .background(if (sel) Amber else Surface2)
                                        .clickable { seasonSel = s.season_number }
                                        .padding(horizontal = 14.dp, vertical = 7.dp),
                                )
                            }
                        }
                      }
                    }
                    val eps = seasons.firstOrNull { it.season_number == seasonSel }?.episodes.orEmpty().sortedBy { it.ep_number }
                    items(eps, key = { "$seasonSel:${it.ep_number}" }) { ep ->
                        val tm = seasonMeta?.episodes?.firstOrNull { it.episode_number == ep.ep_number }
                        val epKey = "$id:s$seasonSel:e${ep.ep_number}"
                        val p = progress.firstOrNull { it.key == epKey }
                        Row(
                            Modifier.fillMaxWidth().clickable { onPlay(id, seasonSel, ep.ep_number) }.padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(Modifier.width(130.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(Surface2)) {
                                tmdbImage(tm?.still_path, "w300")?.let {
                                    AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                }
                                if (p != null && p.durMs > 0) LinearProgressIndicator(
                                    progress = { (p.posMs.toFloat() / p.durMs).coerceIn(0f, 1f) }, color = Amber, trackColor = Color(0x66000000),
                                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp),
                                )
                            }
                            Column(Modifier.weight(1f)) {
                                Text("E${ep.ep_number}  ${tm?.name.orEmpty()}${if (epKey in watched) "  ✓" else ""}", color = TextC, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                tm?.overview?.takeIf { it.isNotBlank() }?.let {
                                    Text(it, color = Muted, fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                                }
                            }
                            DownloadControl(
                                key = epKey, id = id, season = seasonSel, episode = ep.ep_number,
                                title = "$shownTitle · S$seasonSel E${ep.ep_number}", sources = ep.sources, subs = ep.subs, compact = true,
                            )
                            IconButton(onClick = { shareLink(ctx, "$shownTitle · S$seasonSel E${ep.ep_number}", Links.episode(id, seasonSel, ep.ep_number)) }) {
                                Icon(Icons.Default.Share, contentDescription = "Share episode", tint = Muted)
                            }
                        }
                    }
                }
                /* More like this: TMDB recommendations that exist in your catalog */
                item {
                    val recs by produceState<List<Entry>>(emptyList(), tmdbId, cat) {
                        value = if (tmdbId != null) Repo.recommend(cat, listOf(Entry(id, tmdbId, series != null, null)), setOf(id)) else emptyList()
                    }
                    if (recs.isNotEmpty()) {
                        Column {
                            SectionTitle("More like this")
                            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(recs, key = { it.id }) { e -> PosterCard(e, Modifier.width(layout.posterWidth)) { onOpenEntry(e) } }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(32.dp)) }
            }
        }

        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(4.dp)) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White) }
            Spacer(Modifier.weight(1f))
            val c = catalog
            val isMovie = c != null && (c.movie(id) != null || c.collectionMovie(id) != null)
            val isSeries = c != null && !isMovie && c.seriesById(id) != null
            if (isMovie || isSeries) {
                IconButton(onClick = { shareLink(ctx, titleState.value.ifBlank { prettyTitle(id) }, if (isSeries) Links.series(id) else Links.movie(id)) }) {
                    Icon(Icons.Default.Share, contentDescription = "Share", tint = Color.White)
                }
            }
        }
    }
}
