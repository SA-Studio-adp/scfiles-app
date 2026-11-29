package com.scfiles.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import com.scfiles.app.data.Entry
import com.scfiles.app.data.Person
import com.scfiles.app.data.TmdbCredits
import com.scfiles.app.data.castPeople
import com.scfiles.app.data.crewPeople
import com.scfiles.app.data.Repo
import com.scfiles.app.data.TmdbTitle
import com.scfiles.app.data.prettyTitle
import com.scfiles.app.data.tmdbImage

@Composable
fun Tag(text: String, modifier: Modifier = Modifier) {
    Text(
        text, color = Amber, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold,
        modifier = modifier.background(Color(0xCC000000), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
fun Loading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Amber) }
}

@Composable
fun LoadingHint(hint: String) {
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(4_000); slow = true }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(color = Amber)
        if (slow) Text(hint, color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 16.dp, start = 32.dp, end = 32.dp))
    }
}

@Composable
fun SectionTitle(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = TextC, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (action != null) Text(action, color = Amber, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = onAction))
    }
}

/** Poster + title. TMDB metadata is fetched lazily (cached on disk), so only visible cards cost a request. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PosterCard(
    e: Entry, modifier: Modifier = Modifier, progress: Float? = null, subtitle: String? = null,
    watched: Boolean = false, onLongClick: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val meta by produceState<TmdbTitle?>(null, e.id, e.tmdbId) {
        value = e.tmdbId?.let { if (e.series) Repo.seriesMeta(it) else Repo.movieMeta(it) }
    }
    Column(modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)).background(Surface2)) {
            tmdbImage(meta?.poster_path)?.let {
                AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            if (e.series) Tag("SERIES", Modifier.align(Alignment.TopStart).padding(6.dp))
            if (watched) Tag("✓", Modifier.align(Alignment.TopEnd).padding(6.dp))
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) }, color = Amber, trackColor = Color(0x66000000),
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp),
                )
            }
        }
        Text(
            meta?.displayTitle?.takeIf { it.isNotBlank() } ?: prettyTitle(e.id),
            color = Muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
        val sub = subtitle ?: e.extras?.takeIf { it.isNotBlank() }?.uppercase()
        if (sub != null) Text(sub, color = Amber, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}


/** Portrait photo + name (+ role), like the website's cast row. */
@Composable
fun PersonCard(p: Person, modifier: Modifier = Modifier) {
    Column(modifier.width(96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(12.dp)).background(Surface2)
                .border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            val url = tmdbImage(p.photo, "w185")
            if (url != null) {
                AsyncImage(model = url, contentDescription = p.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Text(p.name.take(1).uppercase(), color = Muted, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            }
        }
        Text(
            p.name, color = TextC.copy(alpha = 0.85f), fontSize = 12.sp, fontWeight = FontWeight.Medium, lineHeight = 15.sp,
            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 7.dp),
        )
        if (!p.subtitle.isNullOrBlank()) {
            Text(p.subtitle, color = Muted, fontSize = 10.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/** "Cast" and "Crew" rows. Nothing is drawn while the credits are missing/empty. */
@Composable
fun CastCrewSections(credits: TmdbCredits?, horizontalPadding: Int = 16) {
    if (credits == null) return
    val cast = remember(credits) { credits.castPeople() }
    val crew = remember(credits) { credits.crewPeople() }
    Column {
    if (cast.isNotEmpty()) {
        PersonSectionTitle("Cast", horizontalPadding)
        LazyRow(contentPadding = PaddingValues(horizontal = horizontalPadding.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(cast) { PersonCard(it) }
        }
    }
    if (crew.isNotEmpty()) {
        PersonSectionTitle("Crew", horizontalPadding)
        LazyRow(contentPadding = PaddingValues(horizontal = horizontalPadding.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(crew) { PersonCard(it) }
        }
    }
    }
}

@Composable
private fun PersonSectionTitle(text: String, horizontalPadding: Int) {
    Text(
        text, color = TextC, fontSize = 17.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = horizontalPadding.dp, end = horizontalPadding.dp, top = 22.dp, bottom = 10.dp),
    )
}
