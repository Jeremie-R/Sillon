package com.roberrini.sillon.library

import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.roberrini.sillon.data.Album
import com.roberrini.sillon.data.ArtistArt
import com.roberrini.sillon.data.LibraryDao
import com.roberrini.sillon.data.Playlist
import com.roberrini.sillon.data.PlaylistTrack
import com.roberrini.sillon.data.SavedStation
import com.roberrini.sillon.data.Song
import com.roberrini.sillon.data.Track
import com.roberrini.sillon.net.Episode
import com.roberrini.sillon.net.Artwork
import com.roberrini.sillon.net.NtsAccount
import com.roberrini.sillon.net.NtsApi
import com.roberrini.sillon.net.OnlineAlbum
import com.roberrini.sillon.net.OnlineSong
import com.roberrini.sillon.net.Station
import com.roberrini.sillon.playback.Items
import com.roberrini.sillon.playback.QueueStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Android has to ask the user before the app may touch files it didn't create. */
class FileRequest(val intent: PendingIntent, val onAllowed: suspend () -> Unit)

/** Every change to the library goes through here. The screens only read the database. */
class Library(
    private val context: Context,
    private val dao: LibraryDao,
    private val art: ArtStore,
    private val scanner: Scanner,
    private val scope: CoroutineScope,
    private val nts: NtsAccount,
    private val queue: QueueStore,
) {
    /** The activity shows these as Android's own confirmation. */
    val fileRequests = MutableSharedFlow<FileRequest>(extraBufferCapacity = 4)
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 8)

    private val resolver get() = context.contentResolver

    init {
        nts.onSignedOut = { messages.tryEmit("NTS signed you out. Sign in again in Settings") }
    }

    /** Changes must finish even if the screen that asked for them closes. */
    private fun change(block: suspend () -> Unit) = scope.launch(Dispatchers.IO) {
        runCatching { block() }.onFailure { messages.tryEmit(it.message ?: "That didn't work") }
    }

    fun rescan() = change {
        scanner.scan()
        joinDoubles()
    }

    private val joining = Mutex()

    /** Tells the player which tracks became part of another one: the old id, and the one that has taken its place. */
    val joined = MutableSharedFlow<Map<Long, Long>>(extraBufferCapacity = 8)

    /** A show you have as a file and also liked on NTS becomes one: your file, with the heart. */
    suspend fun joinDoubles() = joining.withLock {
        val files = dao.onlyFiles()
        if (files.isEmpty()) return@withLock
        // The one in the player waits, or it would stop.
        val playing = queue.load()?.let { Items.trackId(it.ids.getOrNull(it.index)) }
        val done = Doubles.find(files, dao.onlineEpisodes().filter { it.id != playing })
            .filter { (file, episode) -> dao.join(file.id, episode.id) }.associate { (file, episode) -> episode.id to file.id }
        if (done.isEmpty()) return@withLock
        joined.emit(done)
        if (done.size > 1) messages.tryEmit("Merged ${done.size} shows you had twice")
    }

    // Hearts

    fun toggleLike(song: Song) = change {
        val at = if (song.liked) null else System.currentTimeMillis()
        dao.setLiked(song.id, at)
        if (song.isEpisode) song.track.remoteUrl?.let { nts.heart(it, at != null) }
    }

    /** Hearts an episode, saving it to the library if it is new. */
    fun toggleLike(episode: Episode) = change {
        val known = dao.trackByRemote(episode.url)
        if (known == null) {
            dao.insert(episode.toTrack(likedAt = System.currentTimeMillis()))
            joinDoubles()
        } else {
            dao.setLiked(known.id, if (known.likedAt == null) System.currentTimeMillis() else null)
        }
        nts.heart(episode.url, known?.likedAt == null)
    }

    fun toggleLike(station: Station) = change {
        val known = dao.station(station.id)
        when {
            known == null -> dao.insert(SavedStation(station.id, likedAt = System.currentTimeMillis()))
            known.likedAt != null && !station.isCustom -> dao.deleteStation(station.id)
            else -> dao.insert(known.copy(likedAt = if (known.likedAt == null) System.currentTimeMillis() else null))
        }
    }

    /** Finds or creates the track for something online, so it can be queued. Returns its id. */
    suspend fun keep(episode: Episode): Long =
        dao.trackByRemote(episode.url)?.id ?: dao.insert(episode.toTrack()).let { id ->
            // It may be a show you have as a file.
            joinDoubles()
            dao.trackByRemote(episode.url)?.id ?: id
        }

    suspend fun keep(song: OnlineSong): Long = dao.trackByRemote(song.url)?.id ?: dao.insert(
        Track(title = song.title, artist = song.artist, durationMs = song.durationMs, remoteUrl = song.url, art = song.artUrl),
    )

    /** Makes the album right away, so its songs can be seen coming in. Returns its id and those of its songs. */
    suspend fun keep(online: OnlineAlbum): Pair<Long, List<Long>> = withContext(Dispatchers.IO) {
        val album = albumFor(online.hit.title, online.hit.artist)
        runCatching { art.keep(online.hit.art) }.getOrNull()?.let { dao.fillAlbumArt(album.id, it) }
        val ids = online.songs.mapIndexedNotNull { i, song ->
            val track = dao.track(keep(song)) ?: return@mapIndexedNotNull null
            // A song you already filed somewhere else stays there.
            if (track.albumId == null || track.albumId == album.id) dao.update(track.copy(albumId = album.id, albumPos = i, art = null))
            track.id
        }
        album.id to ids
    }

    /** Adds songs of the real album that yours doesn't have, each in its place. Returns their ids. */
    suspend fun fill(albumId: Long, online: OnlineAlbum, songs: List<OnlineSong>): List<Long> = withContext(Dispatchers.IO) {
        val there = dao.inAlbum(albumId).first()
        runCatching { art.keep(online.hit.art) }.getOrNull()?.let { dao.fillAlbumArt(albumId, it) }
        val new = songs.mapNotNull { song -> dao.track(keep(song))?.to(online.songs.indexOf(song)) }
        // A song you already filed somewhere else stays there.
        val placed = new.filter { (track, _) -> track.albumId == null }
        placed.forEach { (track, _) -> dao.update(track.copy(albumId = albumId, art = null)) }
        dao.reorderAlbum(
            Explore.placed(
                there.map { mine -> mine.id to online.songs.indexOfFirst { Explore.isSame(mine, it) }.takeIf { it >= 0 } },
                placed.map { (track, place) -> track.id to place },
            ),
        )
        new.map { it.first.id }
    }

    fun like(song: OnlineSong) = change {
        dao.setLiked(keep(song), System.currentTimeMillis())
        messages.tryEmit("Saved to Liked")
    }

    /** A track from an NTS tracklist, or one shared by name. It is matched online when it is played. */
    fun likeNamed(title: String, artist: String) = change {
        val id = dao.trackNamed(title, artist)?.id ?: dao.insert(Track(title = title, artist = artist))
        dao.setLiked(id, System.currentTimeMillis())
        messages.tryEmit("Saved “$title” to Liked")
    }

    /** Which of these haven't been added yet, so the same list can be brought in again later. */
    suspend fun notHeardYet(songs: List<SongName>) = songs.filter { dao.trackNamed(it.title, it.artist)?.heardAt == null }

    /** Adds favourites from Now Playing, first one on top. Covers follow, slowly, so Apple's catalogue doesn't refuse. */
    fun addHeard(songs: List<SongName>) = change {
        val now = System.currentTimeMillis()
        val added = songs.mapIndexed { i, song ->
            val known = dao.trackNamed(song.title, song.artist)
            val at = now - i
            if (known == null) dao.insert(Track(title = song.title, artist = song.artist, heardAt = at, likedAt = at))
            else known.id.also { dao.update(known.copy(heardAt = at, likedAt = known.likedAt ?: at)) }
        }
        messages.tryEmit(if (songs.size == 1) "Added “${songs[0].title}” to Liked" else "Added ${songs.size} songs to Liked")
        for ((i, id) in added.withIndex()) {
            val track = dao.track(id)?.takeIf { it.art == null && it.localUri == null } ?: continue
            if (i > 0 && added.size > 15) delay(3000)
            val match = runCatching { Artwork.songs("${track.title} ${track.artist}", 3) }.getOrNull()
                ?.firstOrNull { it.artist.contains(track.artist, true) || track.artist.contains(it.artist, true) } ?: continue
            dao.track(id)?.let { if (it.art == null && match.art != null) dao.update(it.copy(art = match.art)) }
        }
    }

    /** Shows saved while on air become playable once NTS archives them. */
    suspend fun refreshPending() = withContext(Dispatchers.IO) {
        for (track in dao.pendingEpisodes()) {
            val (show, alias) = NtsApi.parseUrl(track.remoteUrl.orEmpty()) ?: continue
            val episode = runCatching { NtsApi.episode(show, alias) }.getOrNull() ?: continue
            if (episode.audioUrl != null) {
                dao.update(track.copy(pending = false, title = episode.title, info = episode.info, art = episode.art ?: track.art))
            }
        }
    }

    /** Passes on hearts NTS doesn't have yet, then brings in episodes you saved on NTS. Returns how many, or null if the list wasn't read. */
    suspend fun syncNts(now: Boolean = false): Int? {
        nts.send()
        return nts.list(now)?.let { importEpisodes(it) }
    }

    /** Adds NTS episode links, for bringing over the list saved on nts.live. Returns how many are new. */
    suspend fun importEpisodes(urls: List<String>): Int = withContext(Dispatchers.IO) {
        var added = 0
        // Oldest first, so the list ends up in the same order as on NTS.
        for (url in urls.distinct().reversed()) {
            val (show, alias) = NtsApi.parseUrl(url) ?: continue
            // Most of the list is already here, so don't ask NTS about those again.
            if (dao.trackByRemote("${NtsAccount.SITE}/shows/$show/episodes/$alias")?.likedAt != null) continue
            val episode = runCatching { NtsApi.episode(show, alias) }.getOrNull() ?: continue
            val known = dao.trackByRemote(episode.url)
            if (known?.likedAt != null) continue
            dao.setLiked(known?.id ?: dao.insert(episode.toTrack()), System.currentTimeMillis())
            added++
        }
        if (added > 0) joinDoubles()
        added
    }

    // Editing

    /** Accepts suggestions. All in one go, so Android asks at most once. */
    fun tidy(all: List<Suggestion>) = change {
        val left = mutableSetOf<Long>()
        // Oldest first, so each show's album ends up in order.
        for (s in all.sortedBy { it.day }) {
            val track = dao.track(s.song.id) ?: continue
            dao.update(filed(track, s, runCatching { art.keep(s.art) }.getOrNull()))
            track.albumId?.let(left::add)
        }
        left.forEach { dao.deleteIfEmpty(it) }
        joinDoubles()
        writeTags(all.map { it.song.id })
        messages.tryEmit(if (all.size == 1) "Fixed “${all[0].title}”" else "Fixed ${all.size} songs")
    }

    /** The track as [s] has it, in the right album. [cover] is already on the phone. */
    suspend fun filed(track: Track, s: Suggestion, cover: String?): Track {
        val album = if (s.album.isBlank()) null else albumFor(s.album, s.albumArtist)
        if (album != null && cover != null) dao.fillAlbumArt(album.id, cover)
        return track.copy(
            title = s.title, artist = s.artist, albumId = album?.id, info = track.info ?: s.day?.let(Shows::date),
            albumPos = if (album != null && album.id != track.albumId) dao.nextAlbumPos(album.id) else track.albumPos,
            art = cover.takeIf { it != album?.let { a -> dao.album(a.id)?.art } }, edited = true,
        )
    }

    private val SHOW_MS = 20 * 60_000L

    /** Two artists can both have a “Greatest Hits”. */
    private suspend fun albumFor(title: String, artist: String): Album {
        val known = dao.albumNamed(title)
        if (known != null && (known.artist.isEmpty() || artist.isEmpty() || Tidy.same(known.artist, artist))) return known
        // Files of a show often name the show as the artist too. An album of ordinary songs with that name is something else.
        if (known != null && Shows.isNts(artist) && dao.shortest(known.id).let { it == null || it >= SHOW_MS }) return known.copy(artist = artist).also { dao.update(it) }
        val other = if (known == null) title else "$title ($artist)"
        return dao.albumNamed(other) ?: dao.album(dao.insert(Album(title = other, artist = artist)))!!
    }

    fun editSong(id: Long, title: String, artist: String, album: String, cover: String?) = change {
        val track = dao.track(id) ?: return@change
        val name = album.trim()
        val target = if (name.isEmpty()) null else dao.albumNamed(name) ?: dao.album(dao.insert(Album(title = name, artist = artist.trim())))
        val moved = target?.id != track.albumId
        // A new album without a new title: the show keeps its name.
        val named = title.trim().ifEmpty { track.title }.let { if (moved && it == track.title) renamed(track, track.albumId?.let { a -> dao.album(a) }, target) else track.copy(title = it) }
        val kept = art.keep(cover)
        if (target != null && kept != null) dao.fillAlbumArt(target.id, kept)
        dao.update(
            named.copy(
                artist = artist.trim(), albumId = target?.id,
                albumPos = if (moved && target != null) dao.nextAlbumPos(target.id) else track.albumPos,
                art = kept.takeIf { it != (target?.art ?: "") }, edited = true,
            ),
        )
        writeTags(listOf(id))
    }

    fun editAlbum(id: Long, title: String, artist: String, cover: String?) = change {
        val album = dao.album(id) ?: return@change
        val kept = art.keep(cover)
        dao.update(album.copy(title = title.trim().ifEmpty { album.title }, artist = artist.trim(), art = kept))
        val songs = dao.localTracks().filter { it.albumId == id }
        // A new album cover is meant for every song in it.
        if (kept != album.art) songs.forEach { dao.update(it.copy(art = null, edited = true)) }
        writeTags(songs.map { it.id })
    }

    fun createAlbum(title: String, then: suspend (Long) -> Unit = {}) = change {
        then(dao.albumNamed(title.trim())?.id ?: dao.insert(Album(title = title.trim())))
    }

    /** Works like dropping files in a folder: they go last and take the album's cover. */
    fun moveToAlbum(ids: List<Long>, albumId: Long?) = change { moveNow(ids, albumId) }

    suspend fun moveNow(ids: List<Long>, albumId: Long?) {
        val songs = dao.songs(ids).associateBy { it.id }
        val album = albumId?.let { dao.album(it) }
        for (id in ids) {
            val song = songs[id] ?: continue
            if (song.track.albumId == albumId) continue
            val pos = albumId?.let { dao.nextAlbumPos(it) } ?: 0
            // Leaving an album must not cost the song its picture. Shows always have their own.
            val cover = if (album?.art != null && !(song.isLong && Shows.by(song.artist))) null else song.cover
            dao.update(renamed(song.track, song.track.albumId?.let { dao.album(it) }, album).copy(albumId = albumId, albumPos = pos, art = cover, edited = true))
            if (albumId != null && album?.art == null && song.cover != null) dao.fillAlbumArt(albumId, song.cover)
        }
        writeTags(ids)
        messages.tryEmit(if (album != null) "Moved to ${album.title}" else "Taken out of the album")
    }

    /** A show goes by its date in its own album, and by its name anywhere else. */
    private fun renamed(track: Track, from: Album?, to: Album?): Track = track.copy(
        title = Shows.moved(track.title, track.artist, track.info, from?.title, to?.title),
        info = track.info ?: Shows.day(track.title)?.takeIf { Shows.isDay(track.title) }?.let(Shows::date),
    )

    /** Removes the album but keeps its songs. */
    fun deleteAlbum(id: Long) = change {
        val songs = dao.localTracks().filter { it.albumId == id }
        val album = dao.album(id)
        songs.forEach { dao.update(renamed(it, album, null).copy(art = it.art ?: album?.art)) }
        dao.emptyAlbum(id)
        dao.deleteAlbum(id)
        writeTags(songs.map { it.id })
    }

    fun editArtist(from: String, to: String, picture: String?) = change {
        val name = to.trim().ifEmpty { from }
        val kept = art.keep(picture) ?: dao.artistArtNow(from)
        if (kept != null) dao.insert(ArtistArt(name, kept))
        if (name != from) {
            val ids = dao.localTracks().filter { from in Artists.of(it.artist) }.map { it.id }
            for (credit in dao.allCredits()) if (from in Artists.of(credit)) {
                val renamed = Artists.rename(credit, from, name)
                dao.renameArtist(credit, renamed)
                dao.renameAlbumArtist(credit, renamed)
            }
            writeTags(ids)
        }
    }

    // Order

    fun reorderAlbum(ids: List<Long>) = change { dao.reorderAlbum(ids) }
    fun reorderPlaylist(id: Long, ids: List<Long>) = change { dao.reorderPlaylist(id, ids) }
    fun reorderAlbums(ids: List<Long>) = change { dao.reorderAlbums(ids) }
    fun reorderPlaylists(ids: List<Long>) = change { dao.reorderPlaylists(ids) }

    // Playlists

    fun createPlaylist(name: String, songs: List<Long> = emptyList()) = change {
        val id = dao.insert(Playlist(name = name.trim()))
        songs.forEachIndexed { i, song -> dao.insert(PlaylistTrack(id, song, i)) }
        if (songs.isNotEmpty()) messages.tryEmit("Added to ${name.trim()}")
    }

    fun addToPlaylist(playlist: Playlist, songs: List<Long>) = change {
        var next = dao.nextPlaylistPos(playlist.id)
        songs.forEach { dao.insert(PlaylistTrack(playlist.id, it, next++)) }
        messages.tryEmit("Added to ${playlist.name}")
    }

    fun removeFromPlaylist(id: Long, song: Long) = change { dao.removeFromPlaylist(id, song) }
    fun editPlaylist(playlist: Playlist, name: String, cover: String?) = change {
        dao.update(playlist.copy(name = name.trim().ifEmpty { playlist.name }, art = art.keep(cover)))
    }

    fun deletePlaylist(id: Long) = change {
        dao.clearPlaylist(id)
        dao.deletePlaylist(id)
    }

    // Stations

    fun addStation(name: String, url: String, cover: Uri?) = change {
        val id = Station.CUSTOM + System.currentTimeMillis()
        dao.insert(SavedStation(id, name.trim(), url.trim(), cover?.let(art::save), System.currentTimeMillis()))
    }

    fun deleteStation(id: String) = change { dao.deleteStation(id) }

    // Files

    /** Copies audio files into Music/Sillon. */
    fun importFiles(uris: List<Uri>) = change {
        var count = 0
        for (uri in uris) {
            val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            } ?: "Import ${System.currentTimeMillis()}.mp3"
            resolver.openInputStream(uri)?.use { input ->
                addFile(name, resolver.getType(uri)?.takeIf { it.startsWith("audio/") } ?: "audio/mpeg", FOLDER) { out -> input.copyTo(out) }
                count++
            }
        }
        scanner.scan()
        messages.tryEmit(if (count == 1) "Added 1 song" else "Added $count songs")
    }

    /** Creates a file in the phone's shared music folder. The app owns it, so it can edit it freely. */
    fun addFile(name: String, mime: String, folder: String, write: (java.io.OutputStream) -> Unit): Uri {
        val uri = resolver.insert(
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, name)
                put(MediaStore.Audio.Media.MIME_TYPE, mime)
                put(MediaStore.Audio.Media.RELATIVE_PATH, folder)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            },
        ) ?: error("Android wouldn't create the file")
        try {
            resolver.openOutputStream(uri)!!.use(write)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
        // Rows are listed under the all-volumes address, so use that form everywhere.
        return Uri.withAppendedPath(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, uri.lastPathSegment)
    }

    private suspend fun writeTags(ids: List<Long>) {
        val refused = mutableListOf<Long>()
        for (song in dao.songs(ids)) {
            val uri = song.track.localUri?.let(Uri::parse) ?: continue
            try {
                Tags.write(context, uri, song.title, song.artist, song.albumTitle, song.cover)
            } catch (e: SecurityException) {
                refused += song.id
            } catch (e: Exception) {
                messages.tryEmit("Saved here, but not in the file: ${e.message}")
            }
        }
        if (refused.isEmpty()) return
        val uris = dao.songs(refused).mapNotNull { it.track.localUri?.let(Uri::parse) }
        fileRequests.emit(FileRequest(MediaStore.createWriteRequest(resolver, uris)) { writeTags(refused) })
    }

    /** Puts the files in Android's trash, where they stay for 30 days. What isn't on the phone only loses its heart. */
    fun delete(ids: List<Long>) = change {
        val (songs, online) = dao.songs(ids).partition { it.onPhone }
        for (song in online) {
            dao.setLiked(song.id, null)
            if (song.isEpisode) song.track.remoteUrl?.let { nts.heart(it, false) }
        }
        if (songs.isEmpty()) {
            if (online.isNotEmpty()) messages.tryEmit(if (online.size == 1) "Removed from Liked" else "Removed ${online.size} from Liked")
            return@change
        }
        val uris = songs.mapNotNull { it.track.localUri?.let(Uri::parse) }
        val finish: suspend () -> Unit = {
            for (song in songs) {
                val now = dao.track(song.id) ?: continue
                if (now.remoteUrl != null && now.likedAt != null && now.localUri != null) {
                    dao.update(now.copy(localUri = null))
                } else {
                    dao.removeFromAllPlaylists(listOf(song.id))
                    dao.deleteTracks(listOf(song.id))
                }
            }
            messages.tryEmit(if (songs.size == 1) "Moved to trash" else "Moved ${songs.size} songs to trash")
        }
        // All or nothing, so that saying no to Android's question leaves every file where it was.
        if (uris.all(::isOwn) && uris.all(::trashOwn)) finish()
        else fileRequests.emit(FileRequest(MediaStore.createTrashRequest(resolver, uris, true)) { finish() })
    }

    /** Android asks before anything happens to files that Sillon didn't make, unless you allowed that in Settings. */
    fun systemWillAsk(songs: List<Song>): Boolean =
        !MediaStore.canManageMedia(context) && songs.mapNotNull { it.track.localUri?.let(Uri::parse) }.let { it.isNotEmpty() && !it.all(::isOwn) }

    private fun isOwn(uri: Uri): Boolean =
        resolver.query(uri, arrayOf(MediaStore.MediaColumns.OWNER_PACKAGE_NAME), null, null, null)?.use { it.moveToFirst() && it.getString(0) == context.packageName } == true

    private fun trashOwn(uri: Uri): Boolean = try {
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_TRASHED, 1) }, null, null) > 0
    } catch (_: SecurityException) {
        false
    }

    companion object {
        const val FOLDER = "Music/Sillon"
        const val NTS_FOLDER = "Music/Sillon/NTS"
    }
}
