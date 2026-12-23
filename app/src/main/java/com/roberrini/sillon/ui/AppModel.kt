package com.roberrini.sillon.ui

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.roberrini.sillon.App
import com.roberrini.sillon.data.Album
import com.roberrini.sillon.data.Playlist
import com.roberrini.sillon.data.Song
import com.roberrini.sillon.library.Artists
import com.roberrini.sillon.library.Explore
import com.roberrini.sillon.library.PlayedIn
import com.roberrini.sillon.net.AlbumLinks
import com.roberrini.sillon.net.Episode
import com.roberrini.sillon.net.NtsApi
import com.roberrini.sillon.net.OnlineAlbum
import com.roberrini.sillon.net.OnlineSong
import com.roberrini.sillon.net.TracklistEntry
import com.roberrini.sillon.playback.Items
import com.roberrini.sillon.playback.Outputs
import com.roberrini.sillon.playback.PlaybackService
import com.roberrini.sillon.playback.PlayerConnection
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** A page on top of the tabs. */
sealed interface Page {
    data class AlbumPage(val id: Long) : Page
    data class PlaylistPage(val id: Long) : Page
    /** Many artists share a name. [song] is one of theirs, and [id] their page on YouTube Music, to tell which one is meant. */
    data class ArtistPage(val name: String, val song: String? = null, val id: String? = null) : Page
    data class ShowPage(val alias: String, val name: String) : Page
    /** The playlist that keeps itself: everything with a heart. */
    data object Liked : Page
    /** An album on YouTube Music, by its id there. */
    data class OnlineAlbum(val id: String) : Page
    data object Settings : Page
    data object Tidy : Page
    data object Nts : Page
    /** Songs read off screenshots of Now Playing. */
    data class Screenshots(val pictures: List<android.net.Uri>) : Page
    data class Reorder(val albums: Boolean) : Page
}

/** Something that slides up from the bottom. */
sealed interface Sheet {
    data class SongMenu(val song: Song, val playlistId: Long? = null) : Sheet
    data class EditSong(val song: Song) : Sheet
    data class EditAlbum(val album: Album) : Sheet
    data class EditPlaylist(val playlist: Playlist) : Sheet
    data class EditArtist(val name: String, val art: String?) : Sheet
    /** A song by several artists: whose page? */
    data class PickArtist(val pages: List<Page.ArtistPage>) : Sheet
    data class PickAlbum(val songs: List<Song>) : Sheet
    data class PickPlaylist(val songs: List<Song>) : Sheet
    data class Delete(val songs: List<Song>) : Sheet
    data object NewAlbum : Sheet
    data object NewPlaylist : Sheet
    data object NewStation : Sheet
    data class StationMenu(val station: com.roberrini.sillon.net.Station) : Sheet
    data object Outputs : Sheet
}

@Composable
fun <T> StateFlow<T>.collectAsStateNow(): State<T> = collectAsStateWithLifecycle()

@OptIn(ExperimentalCoroutinesApi::class)
class AppModel(application: Application) : AndroidViewModel(application) {
    val app = application as App
    val dao = app.dao
    val library = app.library
    val player = PlayerConnection(app).also { it.connect(app) }
    val outputs = Outputs(app)
    val playing = player.state
    val problem = PlaybackService.problem
    val onAir = PlaybackService.onAir
    val downloads = app.downloads.progress

    var tab by mutableStateOf(DISCOVER)
    /** Goes up when you tap Discover while you are there, which takes you back to its start. */
    var discoverTaps by mutableStateOf(0)
    val discover = Discover(app, viewModelScope)
    val pages = mutableStateListOf<Page>()
    var sheet by mutableStateOf<Sheet?>(null)
    var playerOpen by mutableStateOf(false)

    val songs = dao.library().keep(null)
    val albums = dao.albums().keep(emptyList())
    val playlists = dao.playlists().keep(emptyList())
    val artists = combine(dao.credits(), dao.artistPictures()) { rows, own -> Artists.list(rows, own.associate { it.name to it.art }) }.keep(emptyList())

    fun byArtist(name: String): Flow<List<Song>> = dao.library().map { all ->
        all.filter { Artists.isBy(it.artist, name) }.sortedWith(compareBy({ it.albumTitle }, { it.track.albumPos }, { it.title }))
    }

    val liked = dao.liked().keep(null)
    val likedUrls = dao.likedUrls().map { it.toSet() }.keep(emptySet())
    val favourites = app.stations.favourites
    val mixtapes = app.stations.nts

    val recents: StateFlow<List<Recent>> = app.recents.ids.flatMapLatest { ids ->
        // NTS 1 has its own card on that page.
        val shown = ids - "station:nts1"
        val stations = shown.mapNotNull(Items::stationId).mapNotNull { app.stations.find(it) }.associateBy { it.id }
        dao.watchAll(shown.mapNotNull(Items::trackId)).map { Recent.of(shown, it, stations) }
    }.keep(emptyList())

    /** The database row behind the playing track, so hearts and edits show at once. */
    val currentSong: StateFlow<Song?> = playing.map { it.trackId }.distinctUntilChanged()
        .flatMapLatest { id -> if (id == null) flowOf(null) else dao.watch(id) }.keep(null)

    val currentLiked: StateFlow<Boolean> = combine(
        playing.map { it.stationId }.distinctUntilChanged(), currentSong, onAir, likedUrls,
        combine(favourites, dao.stations()) { _, rows -> rows.filter { it.likedAt != null }.map { it.id } },
    ) { station, song, shows, urls, stations ->
        val show = shows.firstOrNull { it.stationId == station }?.episode
        when {
            show != null -> show.url in urls
            station != null -> station in stations
            else -> song?.liked == true
        }
    }.keep(false)

    private var lastTracklist: Pair<String, List<TracklistEntry>>? = null
    val tracklist: StateFlow<List<TracklistEntry>> = currentSong.map { s -> s?.track?.remoteUrl?.takeIf { s.isEpisode } }.distinctUntilChanged()
        .flatMapLatest { url ->
            flow {
                // Coming back to the player, the list is there at once, at the place where you left it.
                val known = lastTracklist?.takeIf { it.first == url }?.second.orEmpty()
                emit(known)
                if (url != null && known.isEmpty()) runCatching { NtsApi.tracklist(url) }.onSuccess {
                    lastTracklist = url to it
                    emit(it)
                }
            }
        }.keep(emptyList())

    init {
        viewModelScope.launch { currentSong.collect { it?.let(player::refresh) } }
        viewModelScope.launch {
            library.joined.collect { joined ->
                app.queueStore.swap(joined)
                app.recents.swap(joined)
                player.swap(joined, dao.songs(joined.values.toList()).associateBy { it.id })
            }
        }
    }

    private fun <T> Flow<T>.keep(first: T): StateFlow<T> = stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), first)

    var refreshing by mutableStateOf(false)
        private set

    /** For pulling down on a list and for the button on the NTS page. */
    fun refresh() {
        if (refreshing) return
        refreshing = true
        library.rescan()
        viewModelScope.launch {
            try {
                launch { PlaybackService.refreshOnAir() }
                runCatching { library.refreshPending() }
                if (!app.nts.connected.value) return@launch
                val added = runCatching { library.syncNts(now = true) }.getOrNull()
                when {
                    added == null -> if (app.nts.connected.value) library.messages.emit("Couldn't reach NTS. Check your connection")
                    added == 0 -> library.messages.emit("Up to date with NTS")
                    else -> library.messages.emit("Added ${count(added, "episode")} from NTS")
                }
            } finally {
                refreshing = false
            }
        }
    }

    fun onForeground() {
        library.rescan()
        viewModelScope.launch { PlaybackService.refreshOnAir() }
        viewModelScope.launch { runCatching { library.refreshPending() } }
        viewModelScope.launch { runCatching { library.syncNts() } }
        outputs.refresh()
    }

    override fun onCleared() = player.release()

    /** The page you went to from the open player. Going back from it leads there again. */
    var fromPlayer by mutableStateOf<Page?>(null)
        private set

    /** You are done with the player, so nothing leads back to it. */
    fun closePlayer() {
        playerOpen = false
        fromPlayer = null
    }

    fun back() {
        val page = pages.removeLastOrNull() ?: return
        if (page == fromPlayer) {
            fromPlayer = null
            playerOpen = true
        }
    }

    fun open(page: Page) {
        if (playerOpen) fromPlayer = page else if (page == fromPlayer) fromPlayer = null
        playerOpen = false
        if (pages.lastOrNull() != page) pages.add(page)
    }

    fun toArtist(credit: String, song: String?) = toArtist(Artists.choices(credit).map { Page.ArtistPage(it, song) })

    fun toArtist(pages: List<Page.ArtistPage>) {
        if (pages.size > 1) sheet = Sheet.PickArtist(pages) else pages.firstOrNull()?.let(::open)
    }

    fun toggleCurrentLike() {
        val state = playing.value
        val show = onAir.value.firstOrNull { it.stationId == state.stationId }?.episode
        when {
            show != null -> library.toggleLike(show)
            state.stationId != null -> viewModelScope.launch { app.stations.find(state.stationId!!)?.let(library::toggleLike) }
            else -> currentSong.value?.let(library::toggleLike)
        }
    }

    fun openCurrentMenu() {
        currentSong.value?.let { sheet = Sheet.SongMenu(it) }
    }

    fun play(episode: Episode) = viewModelScope.launch {
        val id = library.keep(episode)
        dao.songs(listOf(id)).firstOrNull()?.let { player.play(listOf(it)) }
    }

    /** Starts where the episode plays one of these songs, if NTS says when. */
    fun play(found: PlayedIn) = viewModelScope.launch {
        val id = library.keep(found.episode)
        val list = kotlinx.coroutines.withTimeoutOrNull(4000) { runCatching { NtsApi.tracklist(found.episode.url) }.getOrNull() }.orEmpty()
        val at = list.firstOrNull { entry -> entry.offsetMs != null && found.songs.any { Explore.sameSong(it, entry.title) } }?.offsetMs
        dao.songs(listOf(id)).firstOrNull()?.let { player.play(listOf(it), at = at) }
    }

    fun play(song: OnlineSong) = viewModelScope.launch { songOf(song)?.let { player.play(listOf(it)) } }

    /** The rest of the list plays after it. */
    fun play(songs: List<OnlineSong>, from: Int) = viewModelScope.launch {
        val ids = songs.map { library.keep(it) }
        val known = dao.songs(ids).associateBy { it.id }
        player.play(ids.mapNotNull(known::get), from)
    }

    fun menu(song: OnlineSong) = viewModelScope.launch { songOf(song)?.let { sheet = Sheet.SongMenu(it) } }

    fun menu(episode: Episode) = viewModelScope.launch {
        dao.songs(listOf(library.keep(episode))).firstOrNull()?.let { sheet = Sheet.SongMenu(it) }
    }

    private suspend fun songOf(song: OnlineSong) = dao.songs(listOf(library.keep(song))).firstOrNull()

    /** Downloading something also hearts it, or it would be saved with no way to find it again. */
    fun download(songs: List<Song>) = viewModelScope.launch {
        val wanted = songs.filter { !it.onPhone && !it.track.pending }
        wanted.filter { it.isEpisode && !it.liked }.forEach(library::toggleLike)
        app.downloads.start(wanted.map { it.id })
    }

    /** One question is enough: Android's when it will ask, or ours. Without a file there is nothing to lose, so none. */
    fun askDelete(songs: List<Song>) = viewModelScope.launch {
        val asks = songs.none { it.onPhone } || kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { library.systemWillAsk(songs) }
        if (asks) delete(songs) else sheet = Sheet.Delete(songs)
    }

    fun delete(songs: List<Song>) {
        val ids = songs.map { it.id }
        library.delete(ids)
    }

    /** Text shared from another app: a YouTube or NTS link, or a song from Now Playing. */
    fun receive(text: String) = viewModelScope.launch {
        if (AlbumLinks.isAlbum(text)) {
            library.messages.emit("Looking up the album…")
            val hits = runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { AlbumLinks.find(text) } }
            hits.getOrNull()?.firstOrNull()?.let { return@launch open(Page.OnlineAlbum(it.id)) }
            library.messages.emit(if (hits.isFailure) "Couldn't read that link" else "YouTube Music doesn't have that album")
            return@launch
        }
        val nts = NtsApi.parseUrl(text)
        val youtube = Regex("https?://\\S*(?:youtube\\.com|youtu\\.be)/\\S+").find(text)?.value
        when {
            nts != null -> {
                val added = library.importEpisodes(listOf(text))
                if (added > 0) app.nts.heart("${com.roberrini.sillon.net.NtsAccount.SITE}/shows/${nts.first}/episodes/${nts.second}", true)
                library.messages.emit(if (added > 0) "Episode saved to Liked" else "Already in Liked")
            }
            youtube != null -> {
                library.messages.emit("Looking up the song…")
                runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.roberrini.sillon.net.Extractor.resolve(youtube) } }
                    .onSuccess { library.like(OnlineSong(youtube, it.title, it.artist, it.durationMs, it.artUrl)) }
                    .onFailure { library.messages.emit("Couldn't read that link") }
            }
            else -> {
                val name = com.roberrini.sillon.library.Screenshots.shared(text.lines().first { it.isNotBlank() }.substringBefore("http").trim())
                if (name != null) library.likeNamed(name.title, name.artist) else library.messages.emit("Nothing to save in that")
            }
        }
        showLiked()
    }

    fun showLiked() {
        tab = LIBRARY
        pages.clear()
        pages.add(Page.Liked)
    }

    private val prefs = app.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE)

    /** Your own cleanup rule, for Tidy up. */
    var wish by mutableStateOf(prefs.getString("wish", null).orEmpty())
        private set

    fun saveWish(text: String) {
        wish = text.trim()
        prefs.edit().putString("wish", wish).apply()
    }

    /** Downloads a whole album and opens it, so you see its songs arrive. */
    fun download(album: OnlineAlbum) = viewModelScope.launch {
        val (id, songs) = library.keep(album)
        app.downloads.start(dao.songs(songs).associateBy { it.id }.let { known -> songs.filter { known[it]?.onPhone == false } })
        pages.remove(Page.OnlineAlbum(album.hit.id))
        open(Page.AlbumPage(id))
    }

    /** Downloads songs of the real album into yours. */
    fun fill(album: Long, online: OnlineAlbum, songs: List<OnlineSong>) = viewModelScope.launch {
        val ids = library.fill(album, online, songs)
        val known = dao.songs(ids).associateBy { it.id }
        app.downloads.start(ids.filter { known[it]?.onPhone == false })
    }

    suspend fun play(album: OnlineAlbum, from: Int, shuffle: Boolean = false) {
        val ids = album.songs.map { library.keep(it) }
        val known = dao.songs(ids).associateBy { it.id }
        player.play(ids.mapNotNull(known::get), from, shuffle)
    }

    companion object {
        const val DISCOVER = 0
        const val LIBRARY = 1
        const val RADIO = 2
    }
}
