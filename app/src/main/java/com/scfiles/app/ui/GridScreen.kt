package com.scfiles.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.scfiles.app.data.*

/**
 * kind: "search" (all titles + collections, results only once you type), "movies", "series",
 * or "collection:<key>" (the movies of one collection).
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

    LaunchedEffect(Unit) { if (isSearch) runCatching { focus.requestFocus() } }

    val cat = catalog
    val title = when {
        isSearch -> "Search"
        kind == "movies" -> "Movies"
        kind == "series" -> "Series"
        else -> cat?.collections?.get(kind.removePrefix("collection:"))?.name ?: "Collection"
    }
    val source: List<Entry> = when {
        cat == null -> emptyList()
        isSearch -> cat.entries()
        kind == "movies" -> cat.movies.map { Entry(it.id, it.tmdbId, false, it.extras) }
        kind == "series" -> cat.series.map { Entry(it.id, it.tmdbId, true, null) }
        else -> cat.collections[kind.removePrefix("collection:")]?.movies.orEmpty().map { Entry(it.id, it.tmdbId, false, null) }
    }
    val q = query.trim().lowercase()
    val shown = when {
        q.isEmpty() -> if (isSearch) emptyList() else source
        else -> source.filter { it.id.replace('-', ' ').lowercase().contains(q) }
    }
    val collectionHits = if (isSearch && q.isNotEmpty() && cat != null)
        cat.collections.filter { (k, c) -> c.name.lowercase().contains(q) || k.replace('-', ' ').lowercase().contains(q) }.entries.toList()
    else emptyList()

    Column(Modifier.fillMaxSize().background(Bg).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextC) }
            if (kind.startsWith("collection:")) {
                Text(title, color = TextC, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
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
                Text("Nothing found for \"$query\"", color = Muted)
            }
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(110.dp),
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
                    PosterCard(e) { onOpen(e) }
                }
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
