package com.roberrini.sillon.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.roberrini.sillon.data.Album
import com.roberrini.sillon.data.AlbumWithCount
import com.roberrini.sillon.data.Song
import com.roberrini.sillon.library.Artists
import com.roberrini.sillon.library.Explore
import com.roberrini.sillon.library.Shows
import com.roberrini.sillon.net.AlbumHit
import com.roberrini.sillon.net.NtsShow
import com.roberrini.sillon.net.OnlineSong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation

/** Something that is being looked up. */
private class Look<T>(val value: T? = null, val busy: Boolean = true, val failed: Boolean = false)

/** Looks something up once it is [ready]. What is on the screen stays there while the [keys] change. */
@Composable
private fun <T> look(ready: Boolean, vararg keys: Any?, find: suspend () -> T?): Look<T> = produceState(Look<T>(), ready, *keys) {
    if (!ready) awaitCancellation()
    value = try {
        Look(find(), busy = false)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Look(busy = false, failed = true)
    }
}.value

private fun named(artist: String) = artist.isNotBlank() && artist != Shows.NTS && !artist.startsWith("Unknown", true) && !artist.startsWith("Various", true)

/** What you have by an artist, and under it what there is to discover. Also for artists you have nothing of yet. */
@Composable
fun ArtistPage(model: AppModel, page: Page.ArtistPage, onBack: () -> Unit) {
    val name = page.name
    val explore = model.app.explore
    val mine by remember(name) { model.byArtist(name) }.collectAsStateOrNull<List<Song>>()
    val art by remember(name) { model.dao.artistArt(name) }.collectAsStateOrNull<String?>()
    val albums by model.albums.collectAsStateNow()
    val liked by model.likedUrls.collectAsStateNow()
    val playing by model.playing.collectAsStateNow()
    val songs = mine.orEmpty()
    val ready = mine != null && named(name)

    val artist = look(ready, page) {
        val host = songs.isNotEmpty() && songs.all { it.isLong }
        explore.artist(name, page.song ?: songs.firstOrNull { !it.isLong }?.title, page.id, host)
    }
    val played = look(ready, name) { explore.played(name) }
    val shows = look(ready, name) { explore.shows(name) }
    var allPlayed by rememberSaveable { mutableStateOf(false) }

    val edit = { model.sheet = Sheet.EditArtist(name, art) }
    Column {
        BackBar(onBack) { if (songs.isNotEmpty()) IconTap(Ic.Edit, "Edit artist", size = 22.dp, onClick = edit) }
        SongList(
            model, songs, null, fold = if (named(name)) 5 else Int.MAX_VALUE,
            header = { Hero(name, "Artist", art ?: songs.firstNotNullOfOrNull { it.cover } ?: artist.value?.hit?.art, CircleShape, edit.takeIf { songs.isNotEmpty() }, Ic.Headphones) },
        ) {
            if (!named(name)) return@SongList
            val online = artist.value
            val popular = online?.songs.orEmpty().filter { song -> songs.none { Explore.isSame(it, song) } }
            if (popular.isNotEmpty()) {
                item(key = "h-popular") { SectionTitle("Popular") }
                itemsIndexed(popular, key = { i, _ -> "popular$i" }) { i, song -> OnlineRow(model, song, song.artist, song.url in liked) { model.play(popular, i) } }
            }
            albumRow(model, "Albums", online?.albums.orEmpty(), albums)
            albumRow(model, "Singles and EPs", online?.singles.orEmpty(), albums)
            showRow(model, "On NTS", shows.value.orEmpty())
            val episodes = played.value.orEmpty()
            if (episodes.isNotEmpty()) {
                val few = 4
                item(key = "h-played") { SectionTitle("Played on NTS", action = if (episodes.size > few && !allPlayed) "More" else null) { allPlayed = true } }
                items(if (allPlayed) episodes else episodes.take(few), key = { "played" + it.episode.url }) { found ->
                    EpisodeRow(model, found.episode, found.episode.url in liked, playing, line = listOf(found.songs.joinToString(", "), found.episode.date).filter { it.isNotEmpty() }.joinToString(" · ")) { model.play(found) }
                }
            }
            // A credit such as "ROSALÍA & Rauw Alejandro" has no page of its own, but each of them does.
            val names = Artists.split(name)
            if (online == null && !artist.busy && names.size > 1) {
                item(key = "h-names") { SectionTitle("Artists") }
                items(names, key = { "name$it" }) { one -> MediaRow(one, "Artist", null, onClick = { model.open(Page.ArtistPage(one, page.song ?: songs.firstOrNull { !it.isLong }?.title)) }) {} }
            }
            if (!online?.similar.isNullOrEmpty()) {
                item(key = "h-similar") { SectionTitle("Similar artists") }
                item(key = "similar") {
                    CardRow(online?.similar, { it.id }) { other -> Card(other.name, "Artist", other.art, shape = CircleShape, icon = Ic.Headphones) { model.open(Page.ArtistPage(other.name, id = other.id)) } }
                }
            }
            val busy = artist.busy || played.busy || shows.busy
            if (busy) item(key = "busy") { Box(Modifier.fillMaxWidth().padding(36.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), color = Ink.Ice, strokeWidth = 2.dp) } }
            else if (songs.isEmpty() && online == null && episodes.isEmpty() && shows.value.isNullOrEmpty() && names.size < 2) item(key = "nothing") {
                if (artist.failed || played.failed) Empty(Ic.Headphones, "Couldn't look them up", "Check your connection and try again.")
                else Empty(Ic.Headphones, "Nothing found", "Neither YouTube Music nor NTS knows this name.")
            }
        }
    }
}

/**
 * What comes under the songs of one of your albums: the songs of the real album that you don't have, or other episodes
 * of the show. They aren't mixed in, because the album itself is yours: your songs, in your order, there without a connection.
 */
@Composable
fun aroundAlbum(model: AppModel, album: Album?, songs: List<Song>): LazyListScope.() -> Unit {
    val explore = model.app.explore
    val library by model.songs.collectAsStateNow()
    val albums by model.albums.collectAsStateNow()
    val liked by model.likedUrls.collectAsStateNow()
    val playing by model.playing.collectAsStateNow()
    val ready = album != null && songs.isNotEmpty()

    val real = look(ready, album?.title, album?.artist) { explore.album(album!!, songs) }
    val more = look(ready, album?.title) { explore.episodes(album!!, songs) }.value
    val artist = look(ready && !real.busy, album?.artist, real.value?.hit?.id) {
        val known = real.value?.artists?.firstOrNull()
        val by = album!!.artist
        val song = songs.firstOrNull { !it.isLong && Artists.isBy(it.artist, by) }
        if (known != null) explore.artist(known.name, null, known.id) else if (named(by) && !Shows.by(by) && song != null) explore.artist(by, song.title, null) else null
    }.value

    val online = real.value
    val missing = remember(online, songs) { online?.let { Explore.missing(it, songs) }.orEmpty() }
    // Some may be in another album of yours.
    val own = remember(missing, library) { missing.associate { it.index to Explore.own(it.value, library.orEmpty()) } }
    val new = missing.filter { own[it.index] == null }.map { it.value }
    val episodes = remember(more, songs) {
        val urls = songs.mapNotNullTo(HashSet()) { it.track.remoteUrl }
        val days = songs.mapNotNullTo(HashSet()) { Shows.day(it.title) }
        more?.episodes.orEmpty().filter { it.url !in urls && Shows.day(it.date) !in days }.take(8)
    }

    return {
        if (album != null && online != null && missing.isNotEmpty()) {
            item(key = "h-missing") { SectionTitle("Also on this album", action = if (new.size > 1) "Download all" else null) { model.fill(album.id, online, new) } }
            itemsIndexed(missing, key = { _, s -> "missing${s.index}" }) { i, (place, song) ->
                val mine = own[place]
                val line = if (mine != null) "In ${mine.albumTitle ?: "Songs"}" else listOf(song.artist, clock(song.durationMs)).joinToString(" · ")
                OnlineRow(model, song, line, song.url in liked, mine, onDownload = { model.fill(album.id, online, listOf(song)) }) { model.play(missing.map { it.value }, i) }
            }
        }
        if (episodes.isNotEmpty()) {
            val show = more?.shows?.singleOrNull()
            item(key = "h-episodes") { SectionTitle("More episodes", action = if (show != null) "All" else null) { if (show != null) model.open(Page.ShowPage(show.alias, show.title)) } }
            items(episodes, key = { "episode" + it.url }) { episode ->
                // As in the album itself: the date is the name, and the show doesn't need saying.
                val name = Shows.read(episode.title)
                val title = Shows.day(episode.date)?.let { Shows.title(name, it) } ?: episode.title
                EpisodeRow(model, episode, episode.url in liked, playing, title, (listOfNotNull(name.host.takeIf { show == null }) + episode.genres.take(2)).joinToString(" · "))
            }
            if (show == null) showRow(model, "The shows", more?.shows.orEmpty())
        }
        val others = artist?.albums.orEmpty().filter { it.id != online?.hit?.id && album?.title?.let { title -> Explore.sameSong(title, it.title) } != true }
        albumRow(model, "More by ${artist?.hit?.name}", others, albums, all = artist?.hit?.let { Page.ArtistPage(it.name, id = it.id) })
    }
}

/** A song you don't have. [mine] is the same one in another place. */
@Composable
private fun OnlineRow(
    model: AppModel, song: OnlineSong, line: String, liked: Boolean, mine: Song? = null, onDownload: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val menu = { if (mine != null) model.sheet = Sheet.SongMenu(mine) else { model.menu(song); Unit } }
    MediaRow(Explore.bare(song.title), line, song.artUrl, onLongClick = menu, onClick = onClick) {
        if (mine == null && onDownload != null) IconTap(Ic.Download, "Download", Modifier.size(40.dp), tint = Ink.Soft, size = 20.dp, onClick = onDownload)
        if (onDownload == null) HeartButton(liked, size = 21.dp) { if (liked) menu() else model.library.like(song) }
        IconTap(Ic.More, "More", Modifier.size(40.dp), tint = Ink.Soft, size = 20.dp, onClick = menu)
    }
}

/** An album you have opens yours. */
private fun LazyListScope.albumRow(model: AppModel, title: String, hits: List<AlbumHit>, mine: List<AlbumWithCount>, all: Page? = null) {
    if (hits.isEmpty()) return
    item(key = "h-$title") { SectionTitle(title, action = if (all != null) "All" else null) { if (all != null) model.open(all) } }
    item(key = title) {
        CardRow(hits, { it.id }) { hit ->
            val own = remember(hit, mine) { mine.firstOrNull { it.count > 0 && Explore.sameSong(it.album.title, hit.title) && Explore.sameArtist(it.album.artist, hit.artist) } }
            Card(hit.title, if (own != null) "Yours" else hit.line, hit.art) { model.open(if (own != null) Page.AlbumPage(own.album.id) else Page.OnlineAlbum(hit.id)) }
        }
    }
}

private fun LazyListScope.showRow(model: AppModel, title: String, shows: List<NtsShow>) {
    if (shows.isEmpty()) return
    item(key = "h-$title") { SectionTitle(title) }
    item(key = title) { CardRow(shows, { it.alias }) { show -> Card(show.title, "NTS show", show.art, icon = Ic.Radio) { model.open(Page.ShowPage(show.alias, show.title)) } } }
}
