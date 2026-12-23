package com.roberrini.sillon.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.roberrini.sillon.App
import com.roberrini.sillon.data.Song
import com.roberrini.sillon.library.Artists
import com.roberrini.sillon.library.PlayedIn
import com.roberrini.sillon.library.Shows
import com.roberrini.sillon.library.Tidy
import com.roberrini.sillon.net.AlbumHit
import com.roberrini.sillon.net.AlbumLinks
import com.roberrini.sillon.net.Episode
import com.roberrini.sillon.net.Extractor
import com.roberrini.sillon.net.NtsApi
import com.roberrini.sillon.net.OnlineAlbum
import com.roberrini.sillon.net.OnlineSong
import com.roberrini.sillon.net.Station
import com.roberrini.sillon.net.Stations
import com.roberrini.sillon.net.YouTubeMusic
import com.roberrini.sillon.playback.Items
import com.roberrini.sillon.playback.PlaybackService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Something you listened to. Several songs of one album make one card. */
sealed interface Recent {
    data class One(val song: Song) : Recent
    data class OfAlbum(val id: Long, val title: String, val artist: String, val cover: String?) : Recent
    data class Live(val station: Station) : Recent

    companion object {
        fun of(ids: List<String>, songs: List<Song>, stations: Map<String, Station>): List<Recent> {
            val byId = songs.associateBy { it.id }
            val perAlbum = ids.mapNotNull { byId[Items.trackId(it)]?.track?.albumId }.groupingBy { it }.eachCount()
            return ids.mapNotNull { id ->
                stations[Items.stationId(id)]?.let(::Live) ?: byId[Items.trackId(id)]?.let { song ->
                    val album = song.track.albumId
                    // The newest song stands for its album, so only what they share is compared.
                    if (album != null && (perAlbum[album] ?: 0) > 1) OfAlbum(album, song.albumTitle.orEmpty(), song.artist, song.cover) else One(song)
                }
            }.distinctBy { if (it is OfAlbum) it.id else it }.take(15)
        }
    }
}

/** What the Discover page shows from the internet. It is kept for a while, so changing tabs doesn't load it again. */
class Discover(private val app: App, private val scope: CoroutineScope) {
    /** Null while it is still on its way. */
    var forYou by mutableStateOf<List<OnlineSong>?>(null)
        private set
    var picks by mutableStateOf<List<Episode>?>(null)
        private set
    /** Episodes that play artists you like. */
    var shows by mutableStateOf<List<PlayedIn>?>(null)
        private set
    var trending by mutableStateOf<List<OnlineSong>?>(null)
        private set
    private var loadedAt = 0L
    private var job: Job? = null

    fun load(now: Boolean = false) {
        if (job?.isActive == true || !now && System.currentTimeMillis() - loadedAt < 60 * 60_000) return
        job = scope.launch {
            val done = listOf(
                async { runCatching { suggestions() }.also { forYou = it.getOrNull() ?: forYou.orEmpty() } },
                async { runCatching { NtsApi.picks() }.also { picks = it.getOrNull() ?: picks.orEmpty() } },
                async { runCatching { withYourArtists() }.also { shows = it.getOrNull() ?: shows.orEmpty() } },
                async { runCatching { withContext(Dispatchers.IO) { YouTubeMusic.trending() } }.also { trending = it.getOrNull() ?: trending.orEmpty() } },
            ).awaitAll()
            if (done.any { it.isSuccess }) loadedAt = System.currentTimeMillis()
        }
    }

    /** Songs that go with what you played and liked. YouTube Music only learns the names of a few songs, not who asks. */
    private suspend fun suggestions(): List<OnlineSong> = withContext(Dispatchers.IO) {
        val library = app.dao.library().first()
        val played = app.dao.songs(app.recents.ids.value.mapNotNull(Items::trackId)).associateBy { it.id }
        val latest = app.recents.ids.value.mapNotNull { played[Items.trackId(it)] }.filter(::isSeed).distinctBy { lead(it.artist) }.take(2)
        val seeds = (latest + library.filter(::isSeed).shuffled()).distinctBy { lead(it.artist) }.take(6)
        val radios = seeds.map { async { runCatching { radio(it) } } }.awaitAll()
        if (seeds.isNotEmpty() && radios.all { it.isFailure }) throw radios.first().exceptionOrNull()!!
        mix(radios.mapNotNull { it.getOrNull() }, library)
    }

    /** NTS only learns the names of a few artists. */
    private suspend fun withYourArtists(): List<PlayedIn> {
        val library = app.dao.library().first()
        val played = app.dao.songs(app.recents.ids.value.mapNotNull(Items::trackId)).associateBy { it.id }
        val latest = app.recents.ids.value.mapNotNull { played[Items.trackId(it)] }.filter(::isSeed).map { Artists.split(it.artist).first() }.distinct().take(3)
        val names = (latest + library.filter(::isSeed).shuffled().map { Artists.split(it.artist).first() }).distinctBy(Tidy::plain).take(6)
        return app.explore.playing(names, library.mapNotNullTo(HashSet()) { it.track.remoteUrl })
    }

    /** The link may be to an ordinary video. Only other videos go with that, so then the song itself is looked up. */
    private fun radio(song: Song): List<OnlineSong>? =
        YouTubeMusic.videoId(song.track.remoteUrl)?.let(YouTubeMusic::radio)?.takeIf { it.isNotEmpty() } ?: idOf(song)?.let(YouTubeMusic::radio)

    private fun idOf(song: Song): String? =
        YouTubeMusic.search("${song.title} ${song.artist}").firstOrNull { Tidy.plain(lead(song.artist)) in Tidy.plain(it.match.artist) }?.id

    companion object {
        private fun isSeed(song: Song) = !song.isLong && song.artist.isNotBlank() && !Shows.isDay(song.title)
        private fun lead(artist: String) = artist.split(", ", " & ", " feat").first().trim().lowercase()

        /** Takes turns between the lists, and leaves out what you already have. */
        fun mix(lists: List<List<OnlineSong>>, library: List<Song>, size: Int = 24): List<OnlineSong> {
            fun name(title: String, artist: String) = Tidy.plain(title) + "|" + Tidy.plain(lead(artist))
            val have = library.mapTo(HashSet()) { name(it.title, it.artist) }
            return (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { i -> lists.mapNotNull { it.getOrNull(i) } }
                .filter { have.add(name(it.title, it.artist)) }.take(size)
        }
    }
}

/** Something to play, and one box that searches everything: your music, the NTS archive and YouTube. */
@Composable
fun DiscoverScreen(model: AppModel) {
    var query by rememberSaveable { mutableStateOf("") }
    val q = query.trim()
    val songs by model.songs.collectAsStateNow()
    val local = remember(q, songs) { if (q.length < 2) emptyList() else songs.orEmpty().filter { Tidy.matches(it, q) } }
    var episodes by remember { mutableStateOf(emptyList<Episode>()) }
    var online by remember { mutableStateOf(emptyList<OnlineSong>()) }
    var albums by remember { mutableStateOf(emptyList<AlbumHit>()) }
    var busy by remember { mutableStateOf(false) }
    val liked by model.likedUrls.collectAsStateNow()
    val playing by model.playing.collectAsStateNow()
    val progress by model.downloads.collectAsStateNow()
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val list = rememberLazyListState()
    val held by list.interactionSource.collectIsDraggedAsState()
    var browsing by remember(q) { mutableStateOf(false) }
    LaunchedEffect(held) {
        if (held) {
            browsing = true
            keyboard?.hide()
            focusManager.clearFocus()
        }
    }
    // Results arrive one source at a time. The best ones, at the top, may well be the last.
    LaunchedEffect(q, local.size, albums, episodes, online) { if (!browsing) list.requestScrollToItem(0) }

    val start = rememberLazyListState()
    // The text field is only there once you tap the box. Otherwise it can take the focus by itself, and bring up the keyboard.
    var typing by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(typing) {
        if (typing) {
            focus.requestFocus()
            keyboard?.show()
        }
    }
    val leave = {
        query = ""
        typing = false
        keyboard?.hide()
        focusManager.clearFocus()
    }
    BackHandler(query.isNotEmpty() && model.pages.isEmpty() && !model.playerOpen) { leave() }
    val arrived = remember { model.discoverTaps }
    LaunchedEffect(model.discoverTaps) {
        if (model.discoverTaps == arrived) return@LaunchedEffect
        if (query.isEmpty()) start.animateScrollToItem(0) else leave()
    }
    LaunchedEffect(q) {
        episodes = emptyList()
        online = emptyList()
        albums = emptyList()
        busy = q.length >= 3
        if (!busy) return@LaunchedEffect
        if (AlbumLinks.isAlbum(q)) {
            runCatching { withContext(Dispatchers.IO) { AlbumLinks.find(q) } }.onSuccess { albums = it }
            busy = false
            return@LaunchedEffect
        }
        delay(450)
        launch { runCatching { withContext(Dispatchers.IO) { YouTubeMusic.albums(q) } }.onSuccess { albums = it.take(3) } }
        val a = launch { runCatching { NtsApi.search(q, 6) }.onSuccess { episodes = it } }
        val b = launch { runCatching { withContext(Dispatchers.IO) { Extractor.search(q, 10) } }.onSuccess { online = it } }
        a.join(); b.join()
        busy = false
    }

    Column {
        PageTitle("Discover")
        Row(Modifier.fillMaxWidth().padding(horizontal = PAGE, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).height(50.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.09f)).clickable(onClickLabel = "Search") { typing = true }.padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Ic.Search, null, Modifier.padding(end = 10.dp).size(20.dp), tint = Ink.Soft)
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("Songs, shows or an album link", style = MaterialTheme.typography.bodyLarge, color = Ink.Faint)
                    if (typing || query.isNotEmpty()) BasicTextField(
                        query, { query = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = Ink.Text), cursorBrush = SolidColor(Ink.Ice),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions { keyboard?.hide() },
                    )
                }
                if (busy) CircularProgressIndicator(Modifier.padding(end = 14.dp).size(18.dp), color = Ink.Ice, strokeWidth = 2.dp)
                else if (query.isNotEmpty()) IconTap(Ic.Close, "Clear", size = 20.dp, tint = Ink.Soft) { typing = true; query = "" }
            }
        }
        if (q.isEmpty()) DiscoverList(model, start) else LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = BOTTOM)) {
            if (local.isNotEmpty()) {
                item(key = "h1") { SectionTitle("Yours") }
                itemsIndexed(local.take(12), key = { _, s -> "l${s.id}" }) { i, song ->
                    MediaRow(song.title, song.line(), song.cover, playing = playing.trackId == song.id, onLongClick = { model.sheet = Sheet.SongMenu(song) }, onClick = { model.player.play(local, i) }) {
                        DownloadState(song, progress[song.id], { model.download(listOf(song)) }) { model.app.downloads.cancel(song.id) }
                        IconTap(Ic.More, "More", tint = Ink.Soft, size = 20.dp) { model.sheet = Sheet.SongMenu(song) }
                    }
                }
            }
            if (albums.isNotEmpty()) {
                item(key = "h4") { SectionTitle("Albums") }
                items(albums, key = { it.id }) { hit -> MediaRow(hit.title, hit.line, hit.art, onClick = { keyboard?.hide(); model.open(Page.OnlineAlbum(hit.id)) }) }
            }
            if (episodes.isNotEmpty()) {
                item(key = "h2") { SectionTitle("NTS episodes") }
                items(episodes, key = { it.url }) { EpisodeRow(model, it, it.url in liked, playing) }
            }
            if (online.isNotEmpty()) {
                item(key = "h3") { SectionTitle("YouTube") }
                items(online, key = { it.url }) { song ->
                    MediaRow(song.title, "${song.artist} · ${clock(song.durationMs)}", song.artUrl, onLongClick = { model.menu(song) }, onClick = { model.play(song) }) {
                        HeartButton(song.url in liked, size = 21.dp) { if (song.url !in liked) model.library.like(song) else model.menu(song) }
                        IconTap(Ic.More, "More", tint = Ink.Soft, size = 20.dp) { model.menu(song) }
                    }
                }
            }
            if (q.length >= 3 && !busy && local.isEmpty() && episodes.isEmpty() && online.isEmpty() && albums.isEmpty()) item(key = "none") {
                Empty(Ic.Search, "Nothing found", "Try the artist's name, or fewer words. Online results need a connection.")
            }
        }
    }
}

@Composable
private fun DiscoverList(model: AppModel, list: LazyListState) {
    val discover = model.discover
    val onAir by model.onAir.collectAsStateNow()
    val likedUrls by model.likedUrls.collectAsStateNow()
    val playing by model.playing.collectAsStateNow()
    val recents by model.recents.collectAsStateNow()
    val library by model.songs.collectAsStateNow()
    LaunchedEffect(Unit) {
        while (true) {
            // Only does something when the last time is long ago, or when there was no connection.
            discover.load()
            PlaybackService.refreshOnAir()
            delay(60_000)
        }
    }
    Refreshable(model, onRefresh = { discover.load(now = true) }) {
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = BOTTOM)) {
            item(key = "nts") {
                val station = Stations.ntsLive.first()
                val show = onAir.firstOrNull { it.stationId == station.id }
                LiveCard(
                    station, show, playing, liked = show?.episode?.url in likedUrls, Modifier.padding(horizontal = PAGE).padding(top = 14.dp).height(188.dp).fillMaxWidth(),
                    onLike = { show?.episode?.let(model.library::toggleLike) },
                ) { if (playing.stationId == station.id) model.playerOpen = true else model.player.play(Stations.ntsLive, 0) }
            }
            if (recents.isNotEmpty()) {
                item(key = "h-recent") { SectionTitle("Recently played") }
                item(key = "recent") {
                    CardRow(recents, { it.toString() }) { recent ->
                        when (recent) {
                            is Recent.One -> Card(
                                // A show is better known by its name than by its date.
                                if (recent.song.isShow) recent.song.albumTitle.orEmpty() else recent.song.title, if (recent.song.isShow) recent.song.title else recent.song.by, recent.song.cover, playing.trackId == recent.song.id, onLongClick = { model.sheet = Sheet.SongMenu(recent.song) },
                            ) { if (playing.trackId == recent.song.id) model.playerOpen = true else model.player.play(listOf(recent.song)) }
                            is Recent.OfAlbum -> Card(recent.title, recent.artist, recent.cover) { model.open(Page.AlbumPage(recent.id)) }
                            is Recent.Live -> Card(
                                recent.station.name, "Radio", onAir.firstOrNull { it.stationId == recent.station.id }?.art ?: recent.station.art, playing.stationId == recent.station.id, CircleShape, onLongClick = { model.sheet = Sheet.StationMenu(recent.station) },
                            ) { if (playing.stationId == recent.station.id) model.playerOpen = true else model.player.play(listOf(recent.station), 0) }
                        }
                    }
                }
            }
            // Without a song there is nothing to go by.
            if (discover.forYou?.isEmpty() != true && library?.isEmpty() != true) {
                item(key = "h-you") { SectionTitle("For you") }
                item(key = "you") {
                    CardRow(discover.forYou, { it.url }) { song ->
                        Card(song.title, song.artist, song.artUrl, onLongClick = { model.menu(song) }) { discover.forYou?.let { model.play(it, it.indexOf(song)) } }
                    }
                }
            }
            if (discover.shows?.isEmpty() != true && library?.isEmpty() != true) {
                item(key = "h-shows") { SectionTitle("NTS shows with your artists") }
                item(key = "shows") {
                    CardRow(discover.shows, { it.episode.url }) { found ->
                        Card(found.episode.title, "Plays " + found.songs.joinToString(", "), found.episode.art, onLongClick = { model.menu(found.episode) }) { model.play(found.episode) }
                    }
                }
            }
            if (discover.picks?.isEmpty() != true) {
                item(key = "h-picks") { SectionTitle("NTS picks") }
                item(key = "picks") {
                    CardRow(discover.picks, { it.url }) { episode -> Card(episode.title, episode.info, episode.art, onLongClick = { model.menu(episode) }) { model.play(episode) } }
                }
            }
            if (discover.trending?.isEmpty() != true) {
                item(key = "h-trend") { SectionTitle("Trending on YouTube Music") }
                item(key = "trend") {
                    LazyHorizontalGrid(GridCells.Fixed(4), Modifier.fillMaxWidth().height(268.dp), contentPadding = PaddingValues(end = PAGE)) {
                        gridItems(discover.trending.orEmpty(), key = { it.url }) { song ->
                            Box(Modifier.width(336.dp)) {
                                MediaRow(song.title, song.artist, song.artUrl, onLongClick = { model.menu(song) }, onClick = { discover.trending?.let { model.play(it, it.indexOf(song)) } }) {
                                    IconTap(Ic.More, "More", tint = Ink.Soft, size = 20.dp) { model.menu(song) }
                                }
                            }
                        }
                    }
                }
            }
            if (listOf(discover.forYou, discover.shows, discover.picks, discover.trending).all { it?.isEmpty() == true }) item(key = "offline") {
                Empty(Ic.Compass, "Nothing new right now", "Suggestions need a connection. Your library works without one.") { Pill("Try again") { discover.load(now = true) } }
            }
        }
    }
}

/** Shows blank cards until [all] is there, so the page doesn't jump when it arrives. */
@Composable
fun <T : Any> CardRow(all: List<T>?, key: (T) -> Any, card: @Composable (T) -> Unit) {
    val row = rememberLazyListState()
    // What you just played comes in on the left. A row keeps its place, so it would stay out of sight.
    LaunchedEffect(all?.firstOrNull()) { if (row.firstVisibleItemIndex <= 2) row.requestScrollToItem(0) }
    LazyRow(Modifier.fillMaxWidth().height(CARD + 50.dp), row, contentPadding = PaddingValues(horizontal = PAGE), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (all == null) items(4) { Box(Modifier.size(CARD).clip(RoundedCornerShape(16.dp)).background(Ink.Raised)) }
        else items(all, key = key) { Box(Modifier.animateItem()) { card(it) } }
    }
}

private val CARD = 136.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Card(title: String, line: String, cover: String?, on: Boolean = false, shape: Shape = RoundedCornerShape(16.dp), icon: ImageVector = if (shape == CircleShape) Ic.Radio else Ic.Note, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    Column(Modifier.width(CARD).clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)).combinedClickable(onLongClickLabel = "Options", onLongClick = onLongClick, onClick = onClick)) {
        Cover(cover, title, Modifier.size(CARD), shape, icon)
        Text(
            title, style = MaterialTheme.typography.bodyMedium, color = if (on) Ink.Ice else Ink.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 9.dp),
        )
        Text(line, style = MaterialTheme.typography.bodySmall, color = Ink.Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
