package com.roberrini.sillon.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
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
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.roberrini.sillon.data.Album
import com.roberrini.sillon.data.Song
import com.roberrini.sillon.library.Tidy
import com.roberrini.sillon.net.AlbumHit
import com.roberrini.sillon.net.AlbumLinks
import com.roberrini.sillon.net.Episode
import com.roberrini.sillon.net.Extractor
import com.roberrini.sillon.net.NtsApi
import com.roberrini.sillon.net.OnlineAlbum
import com.roberrini.sillon.net.OnlineSong
import com.roberrini.sillon.net.YouTubeMusic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
fun <T> Flow<T>.collectAsStateOrNull(): State<T?> = collectAsState(null)

@Composable
fun BackBar(onBack: () -> Unit, title: String = "", actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTap(Ic.Back, "Back", onClick = onBack)
        Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 6.dp))
        actions()
    }
}

/** The top of an album, a playlist, an artist or a show: thin title on the left, picture on the right. */
@Composable
private fun Hero(title: String, line: String, cover: String?, shape: Shape, onCover: (() -> Unit)?, icon: ImageVector = Ic.Note, liked: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(horizontal = PAGE).padding(top = 8.dp, bottom = 14.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f).padding(end = 18.dp)) {
            Text(title, style = MaterialTheme.typography.headlineMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
            if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodyMedium, color = Ink.Soft, modifier = Modifier.padding(top = 6.dp), maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        if (liked) LikedCover(Modifier.size(132.dp), shape)
        else Cover(cover, title, Modifier.size(132.dp).clip(shape).then(if (onCover != null) Modifier.clickable(onClickLabel = "Change picture", onClick = onCover) else Modifier), shape, icon)
    }
}

/** A list you can always reorder: hold the handle and drag. */
@Composable
private fun SongList(
    model: AppModel, songs: List<Song>, onReorder: ((List<Long>) -> Unit)?, numbered: Boolean = false, playlistId: Long? = null,
    header: @Composable () -> Unit, empty: @Composable () -> Unit = {}, extra: @Composable () -> Unit = {},
) {
    val playing by model.playing.collectAsStateNow()
    val progress by model.downloads.collectAsStateNow()
    var local by remember(songs) { mutableStateOf(songs) }
    val list = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(list) { from, to ->
        val a = local.indexOfFirst { it.id == from.key }
        val b = local.indexOfFirst { it.id == to.key }
        if (a >= 0 && b >= 0) local = local.toMutableList().apply { add(b, removeAt(a)) }
    }
    val playable = local.filter { !it.track.pending }
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = BOTTOM)) {
        item(key = "header") { header() }
        if (songs.isNotEmpty()) item(key = "play") {
            ListHeader(listOf(count(songs.size, "song"), length(songs)).filter { it.isNotEmpty() }.joinToString(" · "), { model.player.play(playable, shuffle = true) }, { model.player.play(playable) }, extra)
        } else item(key = "empty") { empty() }
        itemsIndexed(local, key = { _, s -> s.id }) { i, song ->
            ReorderableItem(reorder, key = song.id) { dragging ->
                MediaRow(
                    if (numbered) "${i + 1}.  ${song.title}" else song.title, song.line(), song.cover,
                    Modifier.background(if (dragging) Ink.Raised else Color.Transparent), playing = playing.trackId == song.id, dim = song.track.pending,
                    onLongClick = { model.sheet = Sheet.SongMenu(song, playlistId) }, onClick = { if (!song.track.pending) model.player.play(playable, playable.indexOf(song)) },
                ) {
                    DownloadState(song, progress[song.id], { model.download(listOf(song)) }) { model.app.downloads.cancel(song.id) }
                    IconTap(Ic.More, "More", Modifier.size(40.dp), tint = Ink.Soft, size = 20.dp) { model.sheet = Sheet.SongMenu(song, playlistId) }
                    if (onReorder != null && songs.size > 1) {
                        Icon(Ic.Drag, "Move", Modifier.draggableHandle(onDragStopped = { onReorder(local.map { it.id }) }).size(40.dp).padding(10.dp), tint = Ink.Faint)
                    }
                }
            }
        }
    }
}

private fun length(songs: List<Song>): String {
    val minutes = songs.sumOf { it.track.durationMs } / 60_000
    // Online shows have no length until they are played.
    if (minutes == 0L || songs.any { it.track.durationMs <= 0 }) return ""
    return if (minutes >= 60) "${minutes / 60} h ${minutes % 60} min" else "$minutes min"
}

@Composable
fun AlbumPage(model: AppModel, id: Long, onBack: () -> Unit) {
    val album by remember(id) { model.dao.watchAlbum(id) }.collectAsStateOrNull<Album?>()
    val songs by remember(id) { model.dao.inAlbum(id) }.collectAsState(emptyList())
    val a = album
    Column {
        BackBar(onBack) {
            if (a != null) {
                IconTap(Ic.Edit, "Edit album", size = 22.dp) { model.sheet = Sheet.EditAlbum(a) }
            }
        }
        if (a != null) SongList(
            model, songs, model.library::reorderAlbum, numbered = true,
            header = { Hero(a.title, a.artist, a.art, RoundedCornerShape(18.dp), { model.sheet = Sheet.EditAlbum(a) }) },
            empty = { Empty(Ic.Folder, "Nothing in here yet", "In Songs, hold a song to pick several, then tap the folder to move them here.") },
        )
    }
}

@Composable
fun PlaylistPage(model: AppModel, id: Long, onBack: () -> Unit) {
    val lists by model.playlists.collectAsStateNow()
    val songs by remember(id) { model.dao.inPlaylist(id) }.collectAsState(emptyList())
    val row = lists.firstOrNull { it.playlist.id == id }
    Column {
        BackBar(onBack) { if (row != null) IconTap(Ic.Edit, "Edit playlist", size = 22.dp) { model.sheet = Sheet.EditPlaylist(row.playlist) } }
        if (row != null) SongList(
            model, songs, { model.library.reorderPlaylist(id, it) }, playlistId = id,
            header = { Hero(row.playlist.name, "Playlist", row.cover, RoundedCornerShape(18.dp), { model.sheet = Sheet.EditPlaylist(row.playlist) }) },
            empty = { Empty(Ic.ListAdd, "This playlist is empty", "Open the menu on any song and choose Add to playlist.") },
        )
    }
}

/** Everything with a heart, newest first. Taking the heart off takes it out. */
@Composable
fun LikedPage(model: AppModel, onBack: () -> Unit) {
    val liked by model.liked.collectAsStateNow()
    val progress by model.downloads.collectAsStateNow()
    val songs = liked ?: return
    val online = songs.filter { !it.onPhone && !it.track.pending && it.id !in progress }
    Column {
        BackBar(onBack)
        Refreshable(model) {
            SongList(
                model, songs, null,
                header = { Hero("Liked", "Everything with a heart", null, RoundedCornerShape(18.dp), null, liked = true) },
                empty = { Empty(Ic.Heart, "Nothing liked yet", "Tap a heart anywhere: songs, NTS shows, even while they're on air. They all land here.") },
                extra = { if (online.isNotEmpty()) IconTap(Ic.Download, "Download all", size = 22.dp) { model.download(online) } },
            )
        }
    }
}

@Composable
fun ArtistPage(model: AppModel, name: String, onBack: () -> Unit) {
    val songs by remember(name) { model.dao.byArtist(name) }.collectAsState(emptyList())
    val art by remember(name) { model.dao.artistArt(name) }.collectAsStateOrNull<String?>()
    val edit = { model.sheet = Sheet.EditArtist(name, art) }
    Column {
        BackBar(onBack) { IconTap(Ic.Edit, "Edit artist", size = 22.dp, onClick = edit) }
        SongList(model, songs, null, header = { Hero(name, "Artist", art ?: songs.firstNotNullOfOrNull { it.cover }, CircleShape, edit) })
    }
}

/** An album you don't have yet: listen first, or download it whole. */
@Composable
fun OnlineAlbumPage(model: AppModel, id: String, onBack: () -> Unit) {
    var album by remember { mutableStateOf<OnlineAlbum?>(null) }
    var failed by remember { mutableStateOf(false) }
    var starting by remember { mutableStateOf(false) }
    val liked by model.likedUrls.collectAsStateNow()
    val scope = rememberCoroutineScope()
    LaunchedEffect(id) { runCatching { withContext(Dispatchers.IO) { YouTubeMusic.album(id) } }.onSuccess { album = it }.onFailure { failed = true } }
    Column {
        BackBar(onBack)
        val a = album
        if (failed) Empty(Ic.Note, "Couldn't open that album", "Check your connection and try again.")
        else if (a != null) LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = BOTTOM)) {
            item { Hero(a.hit.title, listOf(a.hit.artist, a.hit.line.substringAfter(" • ")).filter { it.isNotEmpty() }.joinToString("\n"), a.hit.art, RoundedCornerShape(18.dp), null) }
            item {
                Row(Modifier.fillMaxWidth().padding(start = PAGE, end = 16.dp, top = 4.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Pill(if (starting) "Starting…" else "Download album", icon = Ic.Download, solid = true) { if (!starting) { starting = true; model.download(a) } }
                    Spacer(Modifier.weight(1f))
                    IconTap(Ic.Shuffle, "Shuffle all", size = 22.dp) { scope.launch { model.play(a, 0, shuffle = true) } }
                    IconTap(Ic.Play, "Play all", size = 26.dp) { scope.launch { model.play(a, 0) } }
                }
            }
            itemsIndexed(a.songs, key = { _, s -> s.url }) { i, song ->
                MediaRow("${i + 1}.  ${song.title}", "${song.artist} · ${clock(song.durationMs)}", song.artUrl, onLongClick = { model.menu(song) }, onClick = { scope.launch { model.play(a, i) } }) {
                    HeartButton(song.url in liked, size = 21.dp) { if (song.url !in liked) model.library.like(song) else model.menu(song) }
                    IconTap(Ic.More, "More", tint = Ink.Soft, size = 20.dp) { model.menu(song) }
                }
            }
        }
    }
}

@Composable
fun ShowPage(model: AppModel, alias: String, name: String, onBack: () -> Unit) {
    var episodes by remember { mutableStateOf<List<Episode>?>(null) }
    var failed by remember { mutableStateOf(false) }
    val liked by model.likedUrls.collectAsStateNow()
    val playing by model.playing.collectAsStateNow()
    val scope = rememberCoroutineScope()
    val more: suspend () -> Unit = {
        val now = episodes.orEmpty()
        runCatching { NtsApi.ofShow(alias, now.size) }.onSuccess { episodes = (now + it).distinctBy(Episode::url) }.onFailure { failed = now.isEmpty() }
    }
    LaunchedEffect(alias) { more() }
    Column {
        BackBar(onBack)
        LazyColumn(contentPadding = PaddingValues(bottom = BOTTOM)) {
            item { Hero(name, "NTS show", episodes?.firstOrNull()?.art, RoundedCornerShape(18.dp), null, Ic.Radio) }
            if (failed) item { Empty(Ic.Radio, "NTS isn't answering", "Check your connection and try again.") }
            items(episodes.orEmpty(), key = { it.url }) { EpisodeRow(model, it, it.url in liked, playing) }
            if (!episodes.isNullOrEmpty()) item {
                Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) { Pill("Older episodes") { scope.launch { more() } } }
            }
        }
    }
}

/** One box for everything: your music, the NTS archive and YouTube. */
@Composable
fun SearchScreen(model: AppModel) {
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
    val focus = remember { FocusRequester() }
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

    // Coming back to earlier results shouldn't cover them with the keyboard. Tapping Search once more brings it up.
    val arrived = remember { model.searchTaps }
    LaunchedEffect(model.searchTaps) {
        if (query.isEmpty() || model.searchTaps != arrived) {
            focus.requestFocus()
            keyboard?.show()
        }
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
        PageTitle("Search")
        Row(Modifier.fillMaxWidth().padding(horizontal = PAGE, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).height(50.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.09f)).padding(start = 18.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("Songs, NTS shows, YouTube", style = MaterialTheme.typography.bodyLarge, color = Ink.Faint)
                    BasicTextField(
                        query, { query = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = Ink.Text), cursorBrush = SolidColor(Ink.Ice),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions { keyboard?.hide() },
                    )
                }
                if (busy) CircularProgressIndicator(Modifier.padding(end = 14.dp).size(18.dp), color = Ink.Ice, strokeWidth = 2.dp)
                else if (query.isNotEmpty()) IconTap(Ic.Close, "Clear", size = 20.dp, tint = Ink.Soft) { query = "" }
            }
        }
        LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = BOTTOM)) {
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
            if (q.isEmpty()) item(key = "start") {
                Empty(Ic.Search, "Find something to play", "Your library, the NTS archive and YouTube, all at once. You can also paste an album link from Amazon Music, Spotify, Apple Music or YouTube Music.")
            }
            if (q.length >= 3 && !busy && local.isEmpty() && episodes.isEmpty() && online.isEmpty() && albums.isEmpty()) item(key = "none") {
                Empty(Ic.Search, "Nothing found", "Try the artist's name, or fewer words. Online results need a connection.")
            }
        }
    }
}

private data class Row3(val id: Long, val title: String, val line: String, val cover: String?)

/** The order of the albums or the playlists themselves. */
@Composable
fun ReorderPage(model: AppModel, albums: Boolean, onBack: () -> Unit) {
    val a by model.albums.collectAsStateNow()
    val p by model.playlists.collectAsStateNow()
    val rows = if (albums) a.map { Row3(it.album.id, it.album.title, it.album.artist, it.album.art) } else p.map { Row3(it.playlist.id, it.playlist.name, count(it.count, "song"), it.cover) }
    var local by remember(rows) { mutableStateOf(rows) }
    val list = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(list) { from, to -> local = local.toMutableList().apply { add(to.index, removeAt(from.index)) } }
    Column {
        BackBar(onBack, if (albums) "Album order" else "Playlist order")
        LazyColumn(state = list, contentPadding = PaddingValues(bottom = BOTTOM)) {
            items(local, key = { it.id }) { row ->
                ReorderableItem(reorder, key = row.id) { dragging ->
                    MediaRow(row.title, row.line, row.cover, Modifier.background(if (dragging) Ink.Raised else Color.Transparent), onClick = {}) {
                        Icon(
                            Ic.Drag, "Move", Modifier.draggableHandle(onDragStopped = {
                                val ids = local.map { it.id }
                                if (albums) model.library.reorderAlbums(ids) else model.library.reorderPlaylists(ids)
                            }).size(48.dp).padding(12.dp), tint = Ink.Soft,
                        )
                    }
                }
            }
        }
    }
}
