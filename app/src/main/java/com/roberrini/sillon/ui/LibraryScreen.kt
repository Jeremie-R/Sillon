package com.roberrini.sillon.ui

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.roberrini.sillon.data.Song
import kotlinx.coroutines.launch

/** Room for the mini player and the tab bar. */
val BOTTOM = 190.dp

@Composable
fun LibraryScreen(model: AppModel) {
    val pager = rememberPagerState { 4 }
    val scope = rememberCoroutineScope()
    val picked = remember { mutableStateOf(setOf<Long>()) }
    val songs by model.songs.collectAsStateNow()
    BackHandler(picked.value.isNotEmpty()) { picked.value = emptySet() }

    Column(Modifier.fillMaxSize()) {
        PageTitle("Library") {
            IconTap(Ic.Search, "Search") { model.open(Page.Search) }
            IconTap(Ic.Settings, "Settings") { model.open(Page.Settings) }
        }
        if (picked.value.isNotEmpty()) {
            SelectionBar(model, songs.orEmpty().filter { it.id in picked.value }) { picked.value = emptySet() }
        } else {
            Tabs(listOf("Songs", "Albums", "Playlists", "Artists"), pager.currentPage) { scope.launch { pager.animateScrollToPage(it) } }
        }
        HorizontalPager(pager, Modifier.weight(1f), verticalAlignment = Alignment.Top, userScrollEnabled = picked.value.isEmpty()) { page ->
            when (page) {
                0 -> SongsTab(model, songs, picked.value) { picked.value = it }
                1 -> AlbumsTab(model)
                2 -> PlaylistsTab(model)
                else -> ArtistsTab(model)
            }
        }
    }
}

/** Replaces the tabs while songs are picked, like a file manager. */
@Composable
private fun SelectionBar(model: AppModel, songs: List<Song>, onDone: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTap(Ic.Close, "Cancel", onClick = onDone)
        Text("${songs.size} selected", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(start = 4.dp))
        IconTap(Ic.Folder, "Move to album") { model.sheet = Sheet.PickAlbum(songs); onDone() }
        IconTap(Ic.ListAdd, "Add to playlist") { model.sheet = Sheet.PickPlaylist(songs); onDone() }
        IconTap(Ic.PlayNext, "Play next") { model.player.playNext(songs); onDone() }
        IconTap(Ic.Trash, "Delete") { model.askDelete(songs); onDone() }
    }
}

@Composable
fun ListHeader(count: String, onShuffle: (() -> Unit)?, onPlay: (() -> Unit)?, extra: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = PAGE, end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(count, style = MaterialTheme.typography.bodyMedium, color = Ink.Soft, modifier = Modifier.weight(1f))
        extra()
        if (onShuffle != null) IconTap(Ic.Shuffle, "Shuffle all", size = 22.dp, onClick = onShuffle)
        if (onPlay != null) {
            Spacer(Modifier.width(6.dp))
            PlayDisc(Ic.Play, "Play all", 44.dp, onClick = onPlay)
        }
    }
}

private enum class SongSort(val label: String) { Recent("Recent"), Title("A–Z"), Artist("Artist") }

@Composable
private fun SongsTab(model: AppModel, songs: List<Song>?, picked: Set<Long>, onPick: (Set<Long>) -> Unit) {
    var sort by rememberSaveable { mutableStateOf(SongSort.Recent) }
    val playing by model.playing.collectAsStateNow()
    if (songs == null) return
    if (songs.isEmpty()) return NoMusic(model)
    val sorted = remember(songs, sort) {
        when (sort) {
            SongSort.Recent -> songs
            SongSort.Title -> songs.sortedBy { it.title.lowercase() }
            SongSort.Artist -> songs.sortedBy { it.artist.lowercase() + "\u0000" + it.title.lowercase() }
        }
    }
    LazyColumn(contentPadding = PaddingValues(bottom = BOTTOM)) {
        item {
            ListHeader(count(songs.size, "song"), { model.player.play(sorted, shuffle = true) }, { model.player.play(sorted) }) {
                Text(
                    sort.label, style = MaterialTheme.typography.bodyMedium, color = Ink.Soft,
                    modifier = Modifier.clip(CircleShape).clickable(onClickLabel = "Change order") { sort = SongSort.entries[(sort.ordinal + 1) % 3] }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
        }
        itemsIndexed(sorted, key = { _, s -> s.id }) { i, song ->
            val toggle = { onPick(if (song.id in picked) picked - song.id else picked + song.id) }
            MediaRow(
                song.title, song.line(), song.cover, Modifier.animateItem(), playing = playing.trackId == song.id, selected = song.id in picked,
                onLongClick = toggle, onClick = { if (picked.isEmpty()) model.player.play(sorted, i) else toggle() },
            ) {
                if (picked.isEmpty()) IconTap(Ic.More, "More", tint = Ink.Soft, size = 20.dp) { model.sheet = Sheet.SongMenu(song) }
            }
        }
    }
}

fun count(n: Int, what: String) = if (n == 1) "1 $what" else "$n ${what}s"

@Composable
private fun NoMusic(model: AppModel) {
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { model.library.rescan() }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) model.library.importFiles(it) }
    if (!model.app.scanner.allowed) {
        Empty(Ic.Note, "Your music lives here", "Let Sillon see the audio files on this phone to fill your library.") {
            Pill("Allow access", solid = true) { ask.launch(Manifest.permission.READ_MEDIA_AUDIO) }
        }
    } else {
        Empty(Ic.Note, "No songs yet", "Add audio files, or save something from Radio or Search.") {
            Pill("Add files", icon = Ic.Plus, solid = true) { pick.launch(arrayOf("audio/*")) }
        }
    }
}

@Composable
private fun AlbumsTab(model: AppModel) {
    val albums by model.albums.collectAsStateNow()
    LazyVerticalGrid(
        GridCells.Fixed(2), contentPadding = PaddingValues(start = PAGE, end = PAGE, bottom = BOTTOM),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item(span = { GridItemSpan(2) }) {
            GridHeader(count(albums.size, "album"), albums.size > 1, { model.open(Page.Reorder(albums = true)) }) { model.sheet = Sheet.NewAlbum }
        }
        items(albums, key = { it.album.id }) { row ->
            Column(Modifier.animateItem().clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)).clickable { model.open(Page.AlbumPage(row.album.id)) }) {
                Cover(row.album.art, row.album.title, Modifier.fillMaxWidth().aspectRatio(1f), RoundedCornerShape(16.dp))
                Text(row.album.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp))
                Text(
                    row.album.artist.ifEmpty { count(row.count, "song") }, style = MaterialTheme.typography.bodySmall, color = Ink.Soft,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun GridHeader(count: String, canSort: Boolean, onSort: () -> Unit, onNew: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(count, style = MaterialTheme.typography.bodyMedium, color = Ink.Soft, modifier = Modifier.weight(1f))
        if (canSort) IconTap(Ic.Sort, "Change order", size = 22.dp, onClick = onSort)
        IconTap(Ic.Plus, "New", onClick = onNew)
    }
}

@Composable
private fun PlaylistsTab(model: AppModel) {
    val lists by model.playlists.collectAsStateNow()
    LazyColumn(contentPadding = PaddingValues(bottom = BOTTOM)) {
        item {
            Box(Modifier.padding(start = PAGE, end = 16.dp)) {
                GridHeader(count(lists.size, "playlist"), lists.size > 1, { model.open(Page.Reorder(albums = false)) }) { model.sheet = Sheet.NewPlaylist }
            }
        }
        items(lists, key = { it.playlist.id }) { row ->
            MediaRow(row.playlist.name, count(row.count, "song"), row.cover, Modifier.animateItem(), onClick = { model.open(Page.PlaylistPage(row.playlist.id)) })
        }
        if (lists.isEmpty()) item {
            Empty(Ic.ListAdd, "No playlists yet", "Make one here, or hold a song to pick several and add them.") {
                Pill("New playlist", icon = Ic.Plus) { model.sheet = Sheet.NewPlaylist }
            }
        }
    }
}

@Composable
private fun ArtistsTab(model: AppModel) {
    val artists by model.artists.collectAsStateNow()
    LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = BOTTOM)) {
        items(artists, key = { it.name }) { row ->
            Row(
                Modifier.fillMaxWidth().clickable { model.open(Page.ArtistPage(row.name)) }.padding(horizontal = PAGE, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Cover(row.art ?: row.cover, row.name, Modifier.size(56.dp), CircleShape)
                Column(Modifier.padding(start = 16.dp)) {
                    Text(row.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(count(row.count, "song"), style = MaterialTheme.typography.bodySmall, color = Ink.Soft)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LikedScreen(model: AppModel) {
    val liked by model.liked.collectAsStateNow()
    val heard by model.heard.collectAsStateNow()
    val progress by model.downloads.collectAsStateNow()
    val playing by model.playing.collectAsStateNow()
    var filter by rememberSaveable { mutableStateOf(0) }
    val pick = pickScreenshots(model)
    val all = liked ?: return
    val shown = when (filter) {
        0 -> all
        1 -> all.filter { !it.isEpisode }
        2 -> all.filter { it.isEpisode }
        else -> heard
    }

    Column(Modifier.fillMaxSize()) {
        PageTitle("Liked") { IconTap(Ic.Search, "Search") { model.open(Page.Search) } }
        Tabs(listOf("All", "Songs", "Episodes", "Heard"), filter) { filter = it }
        val pull = rememberPullToRefreshState()
        PullToRefreshBox(
            model.refreshing, model::refreshLiked, Modifier.weight(1f), pull,
            indicator = { PullToRefreshDefaults.Indicator(pull, model.refreshing, Modifier.align(Alignment.TopCenter), containerColor = Ink.Surface, color = Ink.Ice) },
        ) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = BOTTOM)) {
                if (shown.isNotEmpty()) item(key = "header") {
                    val playable = shown.filter { !it.track.pending }
                    val online = playable.filter { !it.onPhone && it.id !in progress }
                    ListHeader(
                        if (online.isEmpty() || filter == 3) count(shown.size, "item") else "${count(shown.size, "item")} · ${online.size} online",
                        { model.player.play(playable, shuffle = true) }.takeIf { filter != 2 }, { model.player.play(playable) },
                    ) {
                        if (filter == 3) IconTap(Ic.Plus, "Add from Now Playing", size = 22.dp, onClick = pick)
                        if (online.isNotEmpty() && filter != 3) IconTap(Ic.Download, "Download all", size = 22.dp) { model.download(online) }
                    }
                }
                if (shown.isEmpty()) item(key = "empty") {
                    when (filter) {
                        2 -> Empty(Ic.Radio, "No saved episodes", "Tap the heart on an NTS show, even while it's on air, to hear it again later.")
                        3 -> HeardSetup(pick)
                        else -> Empty(Ic.Heart, "Nothing liked yet", "Tap a heart anywhere: songs, NTS episodes, tracks from a show.")
                    }
                }
                items(shown, key = { it.id }) { song ->
                    MediaRow(
                        song.title, song.line(), song.cover, Modifier.animateItem(), playing = playing.trackId == song.id, dim = song.track.pending,
                        onLongClick = { model.sheet = Sheet.SongMenu(song) },
                        onClick = {
                            val queue = shown.filter { !it.track.pending }
                            if (!song.track.pending) model.player.play(queue, queue.indexOf(song))
                        },
                    ) {
                        if (filter == 3) HeartButton(song.liked, size = 21.dp) { model.library.toggleLike(song) }
                        else DownloadState(song, progress[song.id], { model.download(listOf(song)) }) { model.app.downloads.cancel(song.id) }
                        IconTap(Ic.More, "More", tint = Ink.Soft, size = 20.dp) { model.sheet = Sheet.SongMenu(song) }
                    }
                }
            }
        }
    }
}
