package com.roberrini.sillon.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.roberrini.sillon.data.Song
import com.roberrini.sillon.library.Artists
import com.roberrini.sillon.library.Shows
import com.roberrini.sillon.net.Artwork
import com.roberrini.sillon.net.NtsApi
import kotlinx.coroutines.launch

@Composable
fun Sheets(model: AppModel) {
    val sheet = model.sheet ?: return
    // Keyed, so that a sheet opened from another one starts fresh instead of inheriting its hidden state.
    key(sheet) { OneSheet(model, sheet) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OneSheet(model: AppModel, sheet: Sheet) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    // Runs the action after the sheet has gone, so a second sheet can follow it cleanly.
    val close: (() -> Unit) -> Unit = { then ->
        scope.launch { state.hide() }.invokeOnCompletion {
            if (model.sheet == sheet) model.sheet = null
            then()
        }
    }
    ModalBottomSheet(
        onDismissRequest = { model.sheet = null }, sheetState = state, containerColor = Ink.Surface, contentColor = Ink.Text,
        scrimColor = Color.Black.copy(alpha = 0.6f),
        dragHandle = { Box(Modifier.padding(top = 12.dp, bottom = 10.dp).size(36.dp, 4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.25f))) },
    ) {
        Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(bottom = 12.dp)) {
            when (sheet) {
                is Sheet.SongMenu -> SongMenu(model, sheet.song, sheet.playlistId, close)
                is Sheet.EditSong -> EditSong(model, sheet.song, close)
                is Sheet.EditAlbum -> EditAlbum(model, sheet, close)
                is Sheet.EditPlaylist -> EditPlaylist(model, sheet, close)
                is Sheet.EditArtist -> EditArtist(model, sheet, close)
                is Sheet.PickArtist -> PickArtist(model, sheet.pages, close)
                is Sheet.PickAlbum -> PickAlbum(model, sheet.songs, close)
                is Sheet.PickPlaylist -> PickPlaylist(model, sheet.songs, close)
                is Sheet.Delete -> Delete(model, sheet.songs, close)
                Sheet.NewAlbum -> NameSheet("New album", "Album name", "Create") { name -> close { model.library.createAlbum(name) } }
                Sheet.NewPlaylist -> NameSheet("New playlist", "Playlist name", "Create") { name -> close { model.library.createPlaylist(name) } }
                Sheet.NewStation -> NewStation(model, close)
                is Sheet.StationMenu -> StationMenu(model, sheet, close)
                Sheet.Outputs -> OutputSheet(model, close)
            }
        }
    }
}

@Composable
private fun Head(text: String) = Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = PAGE, vertical = 8.dp))

@Composable
private fun Action(icon: ImageVector, text: String, detail: String? = null, tint: Color = Ink.Text, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = PAGE, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(22.dp), tint = tint)
        Column(Modifier.padding(start = 18.dp)) {
            Text(text, style = MaterialTheme.typography.titleMedium, color = tint)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = Ink.Soft)
        }
    }
}

@Composable
private fun SongMenu(model: AppModel, song: Song, playlistId: Long?, close: (() -> Unit) -> Unit) {
    val context = LocalContext.current
    val progress by model.downloads.collectAsStateNow()
    // The menu can stay open while a heart or a download changes the song.
    val now by remember(song.id) { model.dao.watch(song.id) }.collectAsStateOrNull<Song?>()
    val s = now ?: song
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Row(Modifier.padding(start = PAGE, end = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(s.cover, s.title, Modifier.size(56.dp))
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(s.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(s.line(), style = MaterialTheme.typography.bodySmall, color = Ink.Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            HeartButton(s.liked) { model.library.toggleLike(s) }
        }
        if (!s.track.pending) {
            Action(Ic.PlayNext, "Play next") { close { model.player.playNext(listOf(s)) } }
            Action(Ic.Library, "Add to queue") { close { model.player.addToQueue(listOf(s)) } }
        }
        if (!s.onPhone && !s.track.pending) {
            if (s.id in progress) Action(Ic.Close, "Stop downloading") { close { model.app.downloads.cancel(s.id) } }
            else Action(Ic.Download, "Download", if (s.isEpisode) "160 kbps, plays without a connection" else "Plays without a connection") { close { model.download(listOf(s)) } }
        }
        Action(Ic.ListAdd, "Add to playlist") { close { model.sheet = Sheet.PickPlaylist(listOf(s)) } }
        if (playlistId != null) Action(Ic.Close, "Remove from this playlist") { close { model.library.removeFromPlaylist(playlistId, s.id) } }
        if (s.onPhone) Action(Ic.Folder, "Move to album", s.albumTitle) { close { model.sheet = Sheet.PickAlbum(listOf(s)) } }
        if (s.onPhone || !s.isEpisode) Action(Ic.Edit, "Edit details") { close { model.sheet = Sheet.EditSong(s) } }
        if (s.onPhone || !s.isEpisode) {
            val pages = Artists.choices(s.artist).map { Page.ArtistPage(it, s.title.takeIf { !s.isLong }) }
            if (pages.size > 2) Action(Ic.Headphones, "Go to artist", s.artist) { close { model.toArtist(pages) } }
            else for (page in pages) Action(Ic.Headphones, "Go to artist", page.name) { close { model.open(page) } }
        }

        val url = s.track.remoteUrl
        if (s.isEpisode && url != null) {
            NtsApi.parseUrl(url)?.let { (show, _) -> Action(Ic.Radio, "More from this show") { close { model.open(Page.ShowPage(show, if (Shows.isDay(s.title)) s.albumTitle ?: s.title else Shows.read(s.title).show)) } } }
            Action(Ic.Open, "Open on NTS") { close { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
        } else {
            val link = url ?: ("https://www.youtube.com/results?search_query=" + Uri.encode("${s.artist} ${s.title}".trim()))
            Action(Ic.Open, if (url != null) "Open in YouTube" else "Find on YouTube") { close { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) } }
        }
        if (s.onPhone) {
            val keeps = s.track.remoteUrl != null && s.liked
            Action(Ic.Trash, if (keeps) "Remove download" else "Delete file", if (keeps) "It stays in Liked, to play online" else null, Ink.Rose) { close { model.askDelete(listOf(s)) } }
        }
    }
}

@Composable
private fun PickArtist(model: AppModel, pages: List<Page.ArtistPage>, close: (() -> Unit) -> Unit) {
    Head("Go to artist")
    Column(Modifier.verticalScroll(rememberScrollState())) { for (page in pages) Action(Ic.Headphones, page.name) { close { model.open(page) } } }
}

@Composable
private fun Delete(model: AppModel, songs: List<Song>, close: (() -> Unit) -> Unit) {
    Head(if (songs.size == 1) "Delete “${songs[0].title}”?" else "Delete ${songs.size} songs?")
    Text(
        "The ${if (songs.size == 1) "file goes" else "files go"} to your phone's trash, where Android keeps ${if (songs.size == 1) "it" else "them"} for 30 days. You can restore from the Files app until then.",
        style = MaterialTheme.typography.bodyMedium, color = Ink.Soft, modifier = Modifier.padding(horizontal = PAGE).padding(bottom = 20.dp),
    )
    Row(Modifier.padding(horizontal = PAGE), Arrangement.spacedBy(12.dp)) {
        Pill("Keep", Modifier.weight(1f)) { close {} }
        Pill("Delete", Modifier.weight(1f), Ic.Trash, solid = true) { close { model.delete(songs) } }
    }
}

@Composable
fun Field(label: String, value: String, modifier: Modifier = Modifier, keyboard: KeyboardType = KeyboardType.Text, focus: FocusRequester? = null, onChange: (String) -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.06f)).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Ink.Soft)
        BasicTextField(
            value, onChange, Modifier.fillMaxWidth().padding(top = 3.dp).then(if (focus != null) Modifier.focusRequester(focus) else Modifier), singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = Ink.Text), cursorBrush = SolidColor(Ink.Ice),
            keyboardOptions = KeyboardOptions(keyboardType = keyboard, capitalization = if (keyboard == KeyboardType.Text) KeyboardCapitalization.Sentences else KeyboardCapitalization.None),
        )
    }
}

@Composable
private fun NameSheet(title: String, label: String, button: String, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Head(title)
    Column(Modifier.padding(horizontal = PAGE), Arrangement.spacedBy(16.dp)) {
        Field(label, name, focus = focus) { name = it }
        Pill(button, Modifier.fillMaxWidth(), solid = true) { if (name.isNotBlank()) onDone(name) }
    }
}

/** A picture you can replace from your photos or from an online catalogue. */
@Composable
private fun CoverEditor(cover: String?, name: String, round: Boolean = false, find: (suspend () -> List<String>)?, onChange: (String?) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var found by remember { mutableStateOf<List<String>?>(null) }
    var busy by remember { mutableStateOf(false) }
    val app = context.applicationContext as com.roberrini.sillon.App
    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { onChange(kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.art.save(uri) }) }
    }
    val shape = if (round) CircleShape else RoundedCornerShape(18.dp)
    Row(Modifier.padding(horizontal = PAGE), Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
        Cover(cover, name, Modifier.size(116.dp), shape)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Pill("Choose photo", icon = Ic.Image) { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
            if (find != null) Pill(if (busy) "Looking…" else "Find online", icon = Ic.Search) {
                if (!busy) scope.launch {
                    busy = true
                    found = runCatching { find() }.getOrDefault(emptyList())
                    busy = false
                }
            }
        }
    }
    found?.let { options ->
        if (options.isEmpty()) Text("No pictures found. Try fixing the name first.", style = MaterialTheme.typography.bodySmall, color = Ink.Soft, modifier = Modifier.padding(horizontal = PAGE, vertical = 12.dp))
        else LazyRow(Modifier.padding(top = 16.dp), contentPadding = PaddingValues(horizontal = PAGE), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(options) { url ->
                Cover(url, name, Modifier.size(84.dp).then(if (url == cover) Modifier.border(2.dp, Ink.Ice, shape) else Modifier).clip(shape).clickable(onClickLabel = "Use this picture") { onChange(url) }, shape)
            }
        }
    }
}

@Composable
private fun Editor(title: String, onSave: () -> Unit, extra: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Head(title)
        Spacer(Modifier.height(4.dp))
        content()
        Pill("Save", Modifier.fillMaxWidth().padding(horizontal = PAGE).padding(top = 18.dp), solid = true, onClick = onSave)
        extra()
    }
}

@Composable
private fun EditSong(model: AppModel, song: Song, close: (() -> Unit) -> Unit) {
    var title by remember { mutableStateOf(song.title) }
    var artist by remember { mutableStateOf(song.artist) }
    var album by remember { mutableStateOf(song.albumTitle.orEmpty()) }
    var cover by remember { mutableStateOf(song.cover) }
    Editor("Edit song", onSave = { close { model.library.editSong(song.id, title, artist, album, cover) } }) {
        CoverEditor(cover, title, find = {
            if (Shows.by(artist) && song.isLong) NtsApi.pictures(if (Shows.isDay(title)) "$album ${Artists.of(artist).first()}" else title, song.track.remoteUrl)
            else Artwork.songs("$artist $title").mapNotNull { it.art }.distinct()
        }) { cover = it }
        Column(Modifier.padding(horizontal = PAGE).padding(top = 18.dp), Arrangement.spacedBy(10.dp)) {
            Field("Title", title) { title = it }
            Field("Artist", artist) { artist = it }
            Field("Album", album) { album = it }
        }
    }
}

@Composable
private fun EditAlbum(model: AppModel, sheet: Sheet.EditAlbum, close: (() -> Unit) -> Unit) {
    val album = sheet.album
    var title by remember { mutableStateOf(album.title) }
    var artist by remember { mutableStateOf(album.artist) }
    var cover by remember { mutableStateOf(album.art) }
    Editor(
        "Edit album", onSave = { close { model.library.editAlbum(album.id, title, artist, cover) } },
        extra = { Action(Ic.Trash, "Remove album", "Its songs stay in your library", Ink.Rose) { close { model.pages.removeAll { it == Page.AlbumPage(album.id) }; model.library.deleteAlbum(album.id) } } },
    ) {
        CoverEditor(cover, title, find = {
            if (Shows.by(artist)) NtsApi.pictures(title) else Artwork.albums("$artist $title").mapNotNull { it.art }.distinct()
        }) { cover = it }
        Column(Modifier.padding(horizontal = PAGE).padding(top = 18.dp), Arrangement.spacedBy(10.dp)) {
            Field("Title", title) { title = it }
            Field("Artist", artist) { artist = it }
        }
    }
}

@Composable
private fun EditPlaylist(model: AppModel, sheet: Sheet.EditPlaylist, close: (() -> Unit) -> Unit) {
    val list = sheet.playlist
    var name by remember { mutableStateOf(list.name) }
    var cover by remember { mutableStateOf(list.art) }
    Editor(
        "Edit playlist", onSave = { close { model.library.editPlaylist(list, name, cover) } },
        extra = { Action(Ic.Trash, "Delete playlist", "Its songs stay in your library", Ink.Rose) { close { model.pages.removeAll { it == Page.PlaylistPage(list.id) }; model.library.deletePlaylist(list.id) } } },
    ) {
        CoverEditor(cover, name, find = null) { cover = it }
        Column(Modifier.padding(horizontal = PAGE).padding(top = 18.dp)) { Field("Name", name) { name = it } }
    }
}

@Composable
private fun EditArtist(model: AppModel, sheet: Sheet.EditArtist, close: (() -> Unit) -> Unit) {
    var name by remember { mutableStateOf(sheet.name) }
    var art by remember { mutableStateOf(sheet.art) }
    Editor("Edit artist", onSave = {
        close {
            model.library.editArtist(sheet.name, name, art)
            // The page is found by name, so follow the new one.
            val i = model.pages.indexOfLast { it is Page.ArtistPage && it.name == sheet.name }
            if (i >= 0 && name.isNotBlank()) model.pages[i] = Page.ArtistPage(name.trim())
        }
    }) {
        CoverEditor(art, name, round = true, find = { Artwork.artists(name).map { it.second } }) { art = it }
        Column(Modifier.padding(horizontal = PAGE).padding(top = 18.dp)) { Field("Name", name) { name = it } }
    }
}

@Composable
private fun PickAlbum(model: AppModel, songs: List<Song>, close: (() -> Unit) -> Unit) {
    val albums by model.albums.collectAsStateNow()
    var naming by remember { mutableStateOf(false) }
    val ids = songs.map { it.id }
    if (naming) return NameSheet("New album", "Album name", "Create and move") { name -> close { model.library.createAlbum(name) { id -> model.library.moveNow(ids, id) } } }
    Head(if (songs.size == 1) "Move to album" else "Move ${songs.size} songs to")
    LazyColumn(Modifier.heightIn(max = 480.dp)) {
        item { Action(Ic.Plus, "New album") { naming = true } }
        if (songs.any { it.track.albumId != null }) item { Action(Ic.Close, "Take out of the album") { close { model.library.moveToAlbum(ids, null) } } }
        items(albums, key = { it.album.id }) { row ->
            MediaRow(row.album.title, listOf(row.album.artist, count(row.count, "song")).filter { it.isNotEmpty() }.joinToString(" · "), row.album.art, onClick = { close { model.library.moveToAlbum(ids, row.album.id) } })
        }
    }
}

@Composable
private fun PickPlaylist(model: AppModel, songs: List<Song>, close: (() -> Unit) -> Unit) {
    val lists by model.playlists.collectAsStateNow()
    var naming by remember { mutableStateOf(false) }
    val ids = songs.map { it.id }
    if (naming) return NameSheet("New playlist", "Playlist name", "Create and add") { name -> close { model.library.createPlaylist(name, ids) } }
    Head("Add to playlist")
    LazyColumn(Modifier.heightIn(max = 480.dp)) {
        item { Action(Ic.Plus, "New playlist") { naming = true } }
        items(lists, key = { it.playlist.id }) { row -> MediaRow(row.playlist.name, count(row.count, "song"), row.cover, onClick = { close { model.library.addToPlaylist(row.playlist, ids) } }) }
    }
}

@Composable
private fun NewStation(model: AppModel, close: (() -> Unit) -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var picture by remember { mutableStateOf<Uri?>(null) }
    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { picture = it ?: picture }
    val valid = name.isNotBlank() && url.trim().startsWith("http")
    Head("Add a station")
    Column(Modifier.padding(horizontal = PAGE), Arrangement.spacedBy(10.dp)) {
        Field("Name", name) { name = it }
        Field("Stream address", url, keyboard = KeyboardType.Uri) { url = it }
        Pill(if (picture == null) "Choose a picture" else "Picture chosen", Modifier.fillMaxWidth(), if (picture == null) Ic.Image else Ic.Check) { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
        Pill("Add station", Modifier.fillMaxWidth(), solid = true) { if (valid) close { model.library.addStation(name, url, picture) } }
        if (url.isNotBlank() && !url.trim().startsWith("http")) Text("The address should start with http", style = MaterialTheme.typography.bodySmall, color = Ink.Rose)
    }
}

@Composable
private fun StationMenu(model: AppModel, sheet: Sheet.StationMenu, close: (() -> Unit) -> Unit) {
    val station = sheet.station
    val yours by model.favourites.collectAsStateNow()
    Head(station.name)
    when {
        station.isCustom -> Action(Ic.Trash, "Delete station", tint = Ink.Rose) { close { model.library.deleteStation(station.id) } }
        yours.any { it.id == station.id } -> Action(Ic.Heart, "Remove from your stations") { close { model.library.toggleLike(station) } }
        else -> Action(Ic.HeartFull, "Add to your stations") { close { model.library.toggleLike(station) } }
    }
}

@Composable
private fun OutputSheet(model: AppModel, close: (() -> Unit) -> Unit) {
    val context = LocalContext.current
    val list by model.outputs.list.collectAsStateNow()
    val volume by model.outputs.volume.collectAsStateNow()
    DisposableEffect(Unit) {
        model.outputs.scan(true)
        onDispose { model.outputs.scan(false) }
    }
    Head("Play on")
    LazyColumn(Modifier.heightIn(max = 460.dp)) {
        items(list, key = { it.id }) { out ->
            Row(
                Modifier.fillMaxWidth().clickable { if (!out.selected) model.outputs.select(out) }.padding(horizontal = PAGE, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val tint = if (out.selected) Ink.Ice else Ink.Text
                Icon(out.icon, null, Modifier.size(24.dp), tint = tint)
                Column(Modifier.weight(1f).padding(horizontal = 18.dp)) {
                    Text(out.name, style = MaterialTheme.typography.titleMedium, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (out.connecting) "Connecting…" else out.detail, style = MaterialTheme.typography.bodySmall, color = Ink.Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (out.connecting) CircularProgressIndicator(Modifier.size(20.dp), color = Ink.Ice, strokeWidth = 2.dp)
                else if (out.selected) Icon(Ic.Check, "Playing here", Modifier.size(22.dp), tint = Ink.Ice)
            }
        }
        item { Action(Ic.Plus, "Connect a Bluetooth device", tint = Ink.Soft) { close { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) } } }
    }
    Row(Modifier.padding(horizontal = PAGE).padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Ic.Volume, "Volume", Modifier.size(22.dp), tint = Ink.Soft)
        Spacer(Modifier.width(14.dp))
        Slider(
            volume, model.outputs::setVolume, Modifier.weight(1f),
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Ink.Ice, inactiveTrackColor = Ink.Line),
        )
    }
}
