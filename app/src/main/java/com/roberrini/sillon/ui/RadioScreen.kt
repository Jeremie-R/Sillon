package com.roberrini.sillon.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.roberrini.sillon.data.Song
import com.roberrini.sillon.net.Episode
import com.roberrini.sillon.net.NtsApi
import com.roberrini.sillon.net.OnAir
import com.roberrini.sillon.net.Station
import com.roberrini.sillon.net.Stations
import com.roberrini.sillon.playback.PlaybackService
import com.roberrini.sillon.playback.Playing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun RadioScreen(model: AppModel) {
    val onAir by model.onAir.collectAsStateNow()
    val favourites by model.favourites.collectAsStateNow()
    val mixtapes by model.mixtapes.collectAsStateNow()
    val playing by model.playing.collectAsStateNow()
    val liked by model.liked.collectAsStateNow()
    val progress by model.downloads.collectAsStateNow()
    val likedUrls by model.likedUrls.collectAsStateNow()
    var source by rememberSaveable { mutableIntStateOf(0) }
    var episodes by remember { mutableStateOf<List<Episode>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        while (true) {
            PlaybackService.refreshOnAir()
            delay(60_000)
        }
    }
    LaunchedEffect(source, attempt) {
        episodes = null
        failed = false
        if (source != LIKED) runCatching { if (source == ADDED) NtsApi.recent() else NtsApi.picks() }.onSuccess { episodes = it }.onFailure { failed = true }
    }

    val saved = liked.orEmpty().filter { it.isEpisode }
    Refreshable(model, onRefresh = { attempt++ }) { LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = BOTTOM)) {
        item(key = "title") {
            PageTitle("Radio") {
                IconTap(Ic.Plus, "Add a station") { model.sheet = Sheet.NewStation }
            }
        }
        item(key = "nts") {
            Row(Modifier.padding(horizontal = PAGE).padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Stations.ntsLive.forEachIndexed { i, station ->
                    val show = onAir.firstOrNull { it.stationId == station.id }
                    LiveCard(
                        station, show, playing, liked = show?.episode?.url in likedUrls, Modifier.weight(1f),
                        onLike = { show?.episode?.let(model.library::toggleLike) },
                    ) { if (playing.stationId == station.id) model.playerOpen = true else model.player.play(Stations.ntsLive, i) }
                }
            }
        }
        if (favourites.isNotEmpty()) {
            item(key = "fav") { SectionTitle("Your stations") }
            item(key = "favrow") { StationRow(model, favourites, playing) }
        }
        item(key = "tapes") { SectionTitle("NTS mixtapes") }
        item(key = "taperow") { StationRow(model, mixtapes, playing) }
        item(key = "world") { SectionTitle("Around the world") }
        item(key = "worldrow") { StationRow(model, Stations.world, playing) }
        item(key = "episodes") {
            Column {
                SectionTitle("NTS episodes")
                Tabs(listOf("Liked", "Just added", "NTS picks"), source) { source = it }
            }
        }
        if (failed) item(key = "failed") {
            Empty(Ic.Radio, "NTS isn't answering", "Check your connection and try again.") { Pill("Try again") { attempt++ } }
        }
        items(episodes.orEmpty(), key = { it.url }) { EpisodeRow(model, it, it.url in likedUrls, playing) }
        if (source == LIKED && liked != null) {
            if (saved.isEmpty()) item(key = "none") {
                Empty(Ic.Heart, "No liked shows yet", "Tap the heart on a show, even while it's on air, to hear it again later.")
            }
            items(saved, key = { "saved${it.id}" }) { song ->
                val queue = saved.filter { !it.track.pending }
                MediaRow(
                    song.title, song.line(), song.cover, Modifier.animateItem(), playing = playing.trackId == song.id, dim = song.track.pending,
                    onLongClick = { model.sheet = Sheet.SongMenu(song) }, onClick = { if (!song.track.pending) model.player.play(queue, queue.indexOf(song)) },
                ) {
                    DownloadState(song, progress[song.id], { model.download(listOf(song)) }) { model.app.downloads.cancel(song.id) }
                    IconTap(Ic.More, "More", tint = Ink.Soft, size = 20.dp) { model.sheet = Sheet.SongMenu(song) }
                }
            }
        }
        if (source == ADDED && !episodes.isNullOrEmpty()) item(key = "more") {
            Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) {
                Pill("Show more") {
                    scope.launch {
                        val now = episodes.orEmpty()
                        runCatching { NtsApi.recent(now.size) }.onSuccess { episodes = (now + it).distinctBy(Episode::url) }
                    }
                }
            }
        }
    } }
}

private const val LIKED = 0
private const val ADDED = 1
private val HOUR = DateTimeFormatter.ofPattern("HH:mm")

@Composable
fun LiveCard(station: Station, show: OnAir?, playing: Playing, liked: Boolean, modifier: Modifier, onLike: () -> Unit, onClick: () -> Unit) {
    val on = playing.stationId == station.id
    Box(
        modifier.height(228.dp).clip(RoundedCornerShape(22.dp)).background(Ink.Raised)
            .then(if (on) Modifier.border(1.5.dp, Ink.Ice, RoundedCornerShape(22.dp)) else Modifier).clickable(onClick = onClick),
    ) {
        Cover(show?.art, station.name, Modifier.fillMaxSize(), RoundedCornerShape(0.dp), Ic.Radio)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.45f), 0.35f to Color.Transparent, 0.5f to Color.Black.copy(alpha = 0.15f), 1f to Color.Black.copy(alpha = 0.92f))))
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 2.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(station.name, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            if (show?.episode != null) HeartButton(liked, size = 21.dp, onClick = onLike)
        }
        Column(Modifier.align(Alignment.BottomStart).padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(Ink.Rose))
                Spacer(Modifier.width(6.dp))
                Text(
                    if (show != null) "LIVE UNTIL ${HOUR.withZone(ZoneId.systemDefault()).format(show.end)}" else "LIVE",
                    style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.8f),
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(show?.title ?: station.name, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium), maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StationRow(model: AppModel, stations: List<Station>, playing: Playing) {
    LazyRow(contentPadding = PaddingValues(horizontal = PAGE), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        itemsIndexed(stations, key = { _, s -> s.id }) { i, station ->
            val on = playing.stationId == station.id
            Column(
                Modifier.animateItem().width(92.dp).clip(RoundedCornerShape(16.dp)).combinedClickable(
                    onLongClickLabel = "Options", onLongClick = { model.sheet = Sheet.StationMenu(station) },
                ) { if (on) model.playerOpen = true else model.player.play(stations, i) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Cover(
                    station.art, station.name,
                    Modifier.size(92.dp).then(if (on) Modifier.border(2.dp, Ink.Ice, CircleShape) else Modifier).padding(if (on) 5.dp else 0.dp), CircleShape, Ic.Radio,
                )
                Text(
                    station.name, style = MaterialTheme.typography.bodySmall, color = if (on) Ink.Ice else Ink.Text, textAlign = TextAlign.Center,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 9.dp, bottom = 4.dp),
                )
            }
        }
    }
}

@Composable
fun EpisodeRow(model: AppModel, episode: Episode, liked: Boolean, playing: Playing, title: String = episode.title, line: String = episode.info, onClick: () -> Unit = { model.play(episode) }) {
    val song by remember(episode.url) { model.dao.watchRemote(episode.url) }.collectAsStateOrNull<Song?>()
    MediaRow(
        title, line, episode.art, playing = song != null && playing.trackId == song?.id,
        onLongClick = { model.menu(episode) }, onClick = onClick,
    ) {
        HeartButton(liked, size = 21.dp) { model.library.toggleLike(episode) }
        IconTap(Ic.More, "More", tint = Ink.Soft, size = 20.dp) { model.menu(episode) }
    }
}
