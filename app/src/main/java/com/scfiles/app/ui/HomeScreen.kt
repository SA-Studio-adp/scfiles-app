package com.scfiles.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalContext
import android.widget.Toast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.scfiles.app.data.*
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    onOpen: (Entry) -> Unit,
    onCollection: (String) -> Unit,
    onSearch: () -> Unit,
    onLibrary: (String) -> Unit,
    onResume: (Progress) -> Unit,
    onDownloads: () -> Unit,
    onSettings: () -> Unit,
    onReport: () -> Unit,
) {
    val catalog by Repo.catalog.collectAsStateWithLifecycle()
    val error by Repo.error.collectAsStateWithLifecycle()
    val progress by Prefs.progress.collectAsStateWithLifecycle(initialValue = emptyList())
    val watched by Prefs.watched.collectAsStateWithLifecycle(initialValue = emptySet())
    var menuKey by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val layout = rememberLayout()
    val online by Net.online.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().background(Bg).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("SC FILES", color = Amber, fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp, modifier = Modifier.weight(1f))
            IconButton(onClick = onSearch) { Icon(Icons.Default.Search, contentDescription = "Search", tint = TextC) }
            IconButton(onClick = onDownloads) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Downloads", tint = TextC) }
            IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, contentDescription = "Settings", tint = TextC) }
        }

        if (!online) {                                           // offline mode: say so, and point at what still works
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                    .background(Surface1, androidx.compose.foundation.shape.RoundedCornerShape(10.dp)).padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("You're offline · downloaded titles still play", color = Amber, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(onClick = onDownloads) { Text("Downloads", color = Amber) }
            }
        }

        val cat = catalog
        when {
            cat != null -> {
                val resume = progress.mapNotNull { p ->
                    val e = cat.movie(p.id)?.let { Entry(it.id, it.tmdbId, false, null) }
                        ?: cat.collectionMovie(p.id)?.let { Entry(it.id, it.tmdbId, false, null) }
                        ?: cat.seriesById(p.id)?.let { Entry(it.id, it.tmdbId, true, null) }
                    e?.let { it to p }
                }
                /* "Recommended for you": TMDB recommendations for what you watched, kept to titles that exist in your catalog */
                val seedIds = remember(progress, watched) { (progress.map { it.id } + watched.map { it.substringBefore(":s") }).distinct().take(6) }
                val seeds = seedIds.mapNotNull { sid ->
                    cat.movie(sid)?.let { Entry(it.id, it.tmdbId, false, null) }
                        ?: cat.collectionMovie(sid)?.let { Entry(it.id, it.tmdbId, false, null) }
                        ?: cat.seriesById(sid)?.let { Entry(it.id, it.tmdbId, true, null) }
                }.take(4)
                val recs by produceState<List<Entry>>(emptyList(), cat, seedIds) { value = Repo.recommend(cat, seeds, seedIds.toSet()) }

                LazyColumn(contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
                    if (resume.isNotEmpty()) {
                        item { SectionTitle("Continue watching") }
                        item {
                            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(resume, key = { it.second.key }) { (e, p) ->
                                    Box {
                                        PosterCard(
                                            e, Modifier.width(layout.posterWidth),
                                            progress = if (p.durMs > 0) p.posMs.toFloat() / p.durMs else null,
                                            subtitle = if (p.season > 0) "S${p.season} · E${p.episode}" else null,
                                            onLongClick = { menuKey = p.key },
                                        ) { onResume(p) }
                                        DropdownMenu(expanded = menuKey == p.key, onDismissRequest = { menuKey = null }) {
                                            DropdownMenuItem(
                                                text = { Text("Remove from list") },
                                                onClick = { menuKey = null; scope.launch { Prefs.removeProgress(p.key) } },
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Mark as watched") },
                                                onClick = { menuKey = null; scope.launch { Prefs.markWatched(p.key) } },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (recs.isNotEmpty()) {
                        item { SectionTitle("Recommended for you") }
                        item {
                            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(recs, key = { it.id }) { e ->
                                    PosterCard(e, Modifier.width(layout.posterWidth), watched = !e.series && e.id in watched) { onOpen(e) }
                                }
                            }
                        }
                    }
                    item { SectionTitle("Movies", "See all") { onLibrary("movies") } }
                    item {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(cat.movies.take(40), key = { it.id }) { m ->
                                val e = Entry(m.id, m.tmdbId, false, m.extras)
                                PosterCard(e, Modifier.width(layout.posterWidth), watched = m.id in watched) { onOpen(e) }
                            }
                        }
                    }
                    if (cat.series.isNotEmpty()) {
                        item { SectionTitle("Series", "See all") { onLibrary("series") } }
                        item {
                            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(cat.series, key = { it.id }) { s ->
                                    val e = Entry(s.id, s.tmdbId, true, null)
                                    PosterCard(e, Modifier.width(layout.posterWidth)) { onOpen(e) }
                                }
                            }
                        }
                    }
                    if (cat.collections.isNotEmpty()) {
                        item { SectionTitle("Collections") }
                        item {
                            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(cat.collections.entries.toList(), key = { it.key }) { (key, c) ->
                                    CollectionCard(c, Modifier.width(layout.collectionWidth)) { onCollection(key) }
                                }
                            }
                        }
                    }
                    item {
                        val ctx = LocalContext.current
                        Text(
                            "Version ${Updater.versionName(ctx)}  ·  Check for updates",
                            color = Muted, fontSize = 12.sp, textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().clickable {
                                scope.launch {
                                    runCatching { Updater.check(ctx, manual = true) }.fold(
                                        { if (it == null) Toast.makeText(ctx, "You're up to date", Toast.LENGTH_SHORT).show() },
                                        { Toast.makeText(ctx, "Couldn't check for updates: ${it.message}", Toast.LENGTH_LONG).show() },
                                    )
                                }
                            }.padding(vertical = 28.dp),
                        )
                    }
                }
            }
            error != null -> Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Couldn't load the catalog", color = TextC, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("The server may be waking up. Try again in a moment.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                Text(error.orEmpty(), color = Muted.copy(alpha = 0.7f), fontSize = 11.sp, modifier = Modifier.padding(top = 10.dp, bottom = 16.dp))
                Button(onClick = { scope.launch { Repo.load() } }, colors = ButtonDefaults.buttonColors(containerColor = Amber, contentColor = Color.Black)) { Text("Retry") }
                TextButton(onClick = onReport) { Text("Report a problem", color = Muted) }
            }
            else -> LoadingHint("Waking up the server…\nThe free server can take up to a minute on first open.")
        }
    }
}

@Composable
fun CollectionCard(c: MovieCollection, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(Surface2).clickable(onClick = onClick)) {
        c.banner?.takeIf { it.isNotBlank() }?.let {
            AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))))
        Text(c.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.BottomStart).padding(12.dp))
    }
}
