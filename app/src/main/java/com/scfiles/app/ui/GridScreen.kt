package com.scfiles.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.scfiles.app.data.*

/**
 * kind: "search" (all titles + collections, results only once you type), "movies", "series",
 * or "collection:<key>" (the movies of one collection, with its theme music like on the website).
 */
@Composable
fun GridScreen(
    kind: String,
    onBack: () -> Unit,
    onOpen: (Entry) -> Unit,
    onCollection: (String) -> Unit,
) {
    val catalog by Repo.catalog.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val ctx = LocalContext.current
    val isSearch = kind == "search"
    val isCollection = kind.startsWith("collection:")
    val layout = rememberLayout()

    LaunchedEffect(Unit) { if (isSearch) runCatching { focus.requestFocus() } }

    val cat = catalog
    val collection = if (isCollection) cat?.collections?.get(kind.removePrefix("collection:")) else null
    val title = when {
        isSearch -> "Search"
        kind == "movies" -> "Movies"
        kind == "series" -> "Series"
        else -> collection?.name ?: "Collection"
    }
    val source: List<Entry> = when {
        cat == null -> emptyList()
        isSearch -> cat.entries()
        kind == "movies" -> cat.movies.map { Entry(it.id, it.tmdbId, false, it.extras) }
        kind == "series" -> cat.series.map { Entry(it.id, it.tmdbId, true, null) }
        else -> collection?.movies.orEmpty().map { Entry(it.id, it.tmdbId, false, null) }
    }
    val q = query.trim().lowercase()
    val shown = when {
        q.isEmpty() -> if (isSearch) emptyList() else source
        else -> source.filter { it.id.replace('-', ' ').lowercase().contains(q) }
    }
    val collectionHits = if (isSearch && q.isNotEmpty() && cat != null)
        cat.collections.filter { (k, c) -> c.name.lowercase().contains(q) || k.replace('-', ' ').lowercase().contains(q) }.entries.toList()
    else emptyList()

    /* ───── theme music (collection "bg-music"): starts when you enter, loops, Theme/Pause button ───── */
    val appSettings by Prefs.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val watchedSet by Prefs.watched.collectAsStateWithLifecycle(initialValue = emptySet())
    val musicUrl = collection?.bgMusic?.takeIf { it.isNotBlank() && appSettings.themeMusic }
    var entered by rememberSaveable(kind) { mutableStateOf(false) }     // the "Enter Collection" splash
    var musicOn by rememberSaveable(kind) { mutableStateOf(true) }
    val music = remember(musicUrl) {
        musicUrl?.let { url ->
            ExoPlayer.Builder(ctx).build().apply {
                setMediaItem(MediaItem.fromUri(url))
                repeatMode = Player.REPEAT_MODE_ONE
                prepare()
            }
        }
    }
    DisposableEffect(music) { onDispose { music?.release() } }
    LaunchedEffect(music, entered, musicOn) { music?.playWhenReady = entered && musicOn }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { music?.playWhenReady = false }       // silent in the background
    LifecycleEventEffect(Lifecycle.Event.ON_START) { music?.playWhenReady = entered && musicOn }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().background(Bg).statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextC) }
                if (isCollection) {
                    Text(title, color = TextC, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    if (musicUrl != null) {
                        val shape = RoundedCornerShape(18.dp)
                        Text(
                            if (musicOn) "♫  Pause" else "♫  Theme",
                            color = if (musicOn) Amber else Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(end = 4.dp).clip(shape)
                                .background(if (musicOn) Amber.copy(alpha = 0.08f) else Surface1)
                                .border(1.dp, if (musicOn) Amber.copy(alpha = 0.4f) else Surface2, shape)
                                .clickable { musicOn = !musicOn }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                    IconButton(onClick = { shareLink(ctx, title, Links.collection(kind.removePrefix("collection:"))) }) {
                        Icon(Icons.Default.Share, contentDescription = "Share collection", tint = TextC)
                    }
                } else {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, singleLine = true,
                        placeholder = { Text(if (isSearch) "Search movies, series, collections" else "Filter $title", color = Muted) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Amber, unfocusedBorderColor = Surface2, cursorColor = Amber,
                            focusedTextColor = TextC, unfocusedTextColor = TextC,
                        ),
                        modifier = Modifier.weight(1f).focusRequester(focus),
                    )
                }
            }

            when {
                cat == null -> Loading()
                isSearch && q.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Type a title to search", color = Muted)
                }
                shown.isEmpty() && collectionHits.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(if (q.isEmpty()) "Nothing here yet" else "Nothing found for \"$query\"", color = Muted)
                }
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(layout.gridMin),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp) +
                        WindowInsets.navigationBars.asPaddingValues(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (collectionHits.isNotEmpty()) {
                        items(collectionHits, key = { "c:" + it.key }, span = { GridItemSpan(maxLineSpan) }) { (key, c) ->
                            CollectionCard(c, Modifier.fillMaxWidth()) { onCollection(key) }
                        }
                    }
                    items(shown, key = { "${it.series}:${it.id}" }) { e ->
                        PosterCard(e, watched = !e.series && e.id in watchedSet) { onOpen(e) }
                    }
                }
            }
        }

        /* the website's "Enter Collection" screen: it is what starts the theme (collections without music skip it) */
        AnimatedVisibility(visible = musicUrl != null && !entered, exit = fadeOut()) {
            Column(
                Modifier.fillMaxSize().background(Bg)
                    .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) {},   // swallow touches
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("SC FILES", color = Amber, fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                Text(
                    title, color = TextC, fontSize = 28.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 18.dp, bottom = 28.dp, start = 32.dp, end = 32.dp),
                )
                Button(
                    onClick = { entered = true },
                    colors = ButtonDefaults.buttonColors(containerColor = Amber, contentColor = Color.Black),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.height(50.dp),
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Enter Collection", fontWeight = FontWeight.Bold)
                }
                TextButton(onClick = onBack) { Text("Back", color = Muted) }
            }
        }
    }
}

@Composable
private operator fun PaddingValues.plus(other: PaddingValues): PaddingValues {
    val dir = androidx.compose.ui.platform.LocalLayoutDirection.current
    return PaddingValues(
        start = calculateStartPadding(dir) + other.calculateStartPadding(dir),
        top = calculateTopPadding() + other.calculateTopPadding(),
        end = calculateEndPadding(dir) + other.calculateEndPadding(dir),
        bottom = calculateBottomPadding() + other.calculateBottomPadding(),
    )
}
