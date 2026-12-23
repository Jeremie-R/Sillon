package com.roberrini.sillon.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import com.roberrini.sillon.library.Shows
import kotlinx.coroutines.flow.Flow

/** From here up, a track gets 30 second skips and remembers where you stopped. */
const val LONG_MS = 20 * 60_000L

/**
 * Anything with a beginning and an end: a song on the phone, an online song, an NTS episode,
 * or a song the Pixel heard. What it can do follows from its two addresses:
 * [localUri] means it is on the phone, [remoteUrl] means it can be streamed and downloaded.
 */
@Entity(
    tableName = "tracks",
    indices = [Index("localUri", unique = true), Index("remoteUrl", unique = true), Index("albumId")],
)
data class Track(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String = SONG,
    val title: String,
    val artist: String = "",
    val albumId: Long? = null,
    val albumPos: Int = 0,
    val durationMs: Long = 0,
    val localUri: String? = null,
    val remoteUrl: String? = null,
    /** File path or URL. Null means "use the album's". */
    val art: String? = null,
    /** Episodes: the date and genres. */
    val info: String? = null,
    val likedAt: Long? = null,
    val heardAt: Long? = null,
    val addedAt: Long = System.currentTimeMillis(),
    val positionMs: Long = 0,
    /** An episode saved while it was on air, which NTS hasn't put in its archive yet. */
    val pending: Boolean = false,
    /** Edited here, so a rescan must not put the file's own tags back. */
    val edited: Boolean = false,
) {
    companion object {
        const val SONG = "song"
        const val EPISODE = "episode"
    }
}

@Entity(tableName = "albums")
data class Album(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val artist: String = "",
    val art: String? = null,
    val position: Int = 0,
    val addedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "playlists")
data class Playlist(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val art: String? = null,
    val position: Int = 0,
    val addedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "playlist_tracks", primaryKeys = ["playlistId", "trackId"], indices = [Index("trackId")])
data class PlaylistTrack(val playlistId: Long, val trackId: Long, val position: Int)

@Entity(tableName = "artist_art")
data class ArtistArt(@PrimaryKey val name: String, val art: String)

/** A station you added, or a built-in one you hearted (then only the id and the date matter). */
@Entity(tableName = "stations")
data class SavedStation(
    @PrimaryKey val id: String,
    val name: String = "",
    val url: String = "",
    val art: String? = null,
    val likedAt: Long? = null,
)

/** A track with what the screens need from its album. */
data class Song(
    @Embedded val track: Track,
    @ColumnInfo(name = "albumTitle") val albumTitle: String?,
    @ColumnInfo(name = "cover") val cover: String?,
) {
    val id get() = track.id
    val title get() = track.title
    val artist get() = track.artist
    val liked get() = track.likedAt != null
    val onPhone get() = track.localUri != null
    val isEpisode get() = track.kind == Track.EPISODE
    val isLong get() = isEpisode || track.durationMs >= LONG_MS

    /** Filed as an episode of a show: named by its date, which says little without the show. */
    val isShow get() = albumTitle != null && Shows.isDay(title)
    val by get() = if (isShow) "$albumTitle · $artist" else artist

    /** An NTS show that goes by its name, because it is in an album with other shows. */
    val isNamedShow get() = albumTitle != null && isLong && !Shows.isDay(title) && Shows.by(artist) && (onPhone || artist != Shows.NTS)
}

data class AlbumWithCount(@Embedded val album: Album, val count: Int)
data class PlaylistWithCount(@Embedded val playlist: Playlist, val count: Int, val cover: String?)
data class ArtistRow(val name: String, val count: Int, val art: String?, val cover: String?)

private const val SONGS = "SELECT t.*, a.title AS albumTitle, COALESCE(t.art, a.art) AS cover " +
    "FROM tracks t LEFT JOIN albums a ON a.id = t.albumId "

@Dao
interface LibraryDao {
    // Songs
    /** What is on the phone, and what you liked but haven't downloaded. */
    @Query(
        "$SONGS WHERE t.localUri IS NOT NULL OR t.likedAt IS NOT NULL " +
            "ORDER BY CASE WHEN t.localUri IS NULL THEN t.likedAt ELSE t.addedAt END DESC, t.title COLLATE NOCASE",
    )
    fun library(): Flow<List<Song>>

    @Query("$SONGS WHERE t.likedAt IS NOT NULL ORDER BY t.likedAt DESC")
    fun liked(): Flow<List<Song>>

    @Query("$SONGS WHERE t.albumId = :albumId ORDER BY t.albumPos, t.title COLLATE NOCASE")
    fun inAlbum(albumId: Long): Flow<List<Song>>

    @Query("$SONGS JOIN playlist_tracks p ON p.trackId = t.id WHERE p.playlistId = :playlistId ORDER BY p.position")
    fun inPlaylist(playlistId: Long): Flow<List<Song>>

    @Query("$SONGS WHERE t.id = :id")
    fun watch(id: Long): Flow<Song?>

    @Query("$SONGS WHERE t.id IN (:ids)")
    suspend fun songs(ids: List<Long>): List<Song>

    @Query("$SONGS WHERE t.id IN (:ids)")
    fun watchAll(ids: List<Long>): Flow<List<Song>>

    @Query("$SONGS WHERE t.remoteUrl = :url")
    fun watchRemote(url: String): Flow<Song?>

    @Query("SELECT MIN(durationMs) FROM tracks WHERE albumId = :id AND durationMs > 0")
    suspend fun shortest(id: Long): Long?

    @Query("SELECT * FROM tracks WHERE id = :id")
    suspend fun track(id: Long): Track?

    @Query("SELECT * FROM tracks WHERE id = :id")
    fun trackBlocking(id: Long): Track?

    @Query("SELECT * FROM tracks WHERE remoteUrl = :url")
    suspend fun trackByRemote(url: String): Track?

    @Query("SELECT * FROM tracks WHERE title = :title COLLATE NOCASE AND artist = :artist COLLATE NOCASE LIMIT 1")
    suspend fun trackNamed(title: String, artist: String): Track?

    @Query("SELECT * FROM tracks WHERE localUri IS NOT NULL")
    suspend fun localTracks(): List<Track>

    @Query("SELECT remoteUrl FROM tracks WHERE likedAt IS NOT NULL AND remoteUrl IS NOT NULL")
    fun likedUrls(): Flow<List<String>>

    @Query("SELECT * FROM tracks WHERE pending = 1")
    suspend fun pendingEpisodes(): List<Track>

    /** Files that Sillon doesn't know an online version of. */
    @Query("$SONGS WHERE t.localUri IS NOT NULL AND t.remoteUrl IS NULL ORDER BY t.addedAt")
    suspend fun onlyFiles(): List<Song>

    @Query("$SONGS WHERE t.kind = 'episode' AND t.localUri IS NULL AND t.remoteUrl IS NOT NULL AND t.pending = 0")
    suspend fun onlineEpisodes(): List<Song>

    @Insert suspend fun insert(track: Track): Long
    @Update suspend fun update(track: Track)
    @Query("DELETE FROM tracks WHERE id IN (:ids)") suspend fun deleteTracks(ids: List<Long>)
    @Query("UPDATE tracks SET likedAt = :at WHERE id = :id") suspend fun setLiked(id: Long, at: Long?)
    @Query("UPDATE tracks SET positionMs = :ms WHERE id = :id") suspend fun setPosition(id: Long, ms: Long)
    @Query("UPDATE tracks SET albumId = :albumId, albumPos = :pos, edited = 1 WHERE id = :id")
    suspend fun setAlbum(id: Long, albumId: Long?, pos: Int)
    @Query("UPDATE tracks SET albumPos = :pos WHERE id = :id") suspend fun setAlbumPos(id: Long, pos: Int)
    @Query("UPDATE tracks SET artist = :to, edited = 1 WHERE artist = :from") suspend fun renameArtist(from: String, to: String)
    @Query("UPDATE albums SET artist = :to WHERE artist = :from") suspend fun renameAlbumArtist(from: String, to: String)

    // Albums. An empty album stays: it is a folder waiting for songs.
    @Query(
        "SELECT a.*, (SELECT COUNT(*) FROM tracks t WHERE t.albumId = a.id) AS count " +
            "FROM albums a ORDER BY a.position, a.addedAt DESC",
    )
    fun albums(): Flow<List<AlbumWithCount>>

    @Query("SELECT * FROM albums WHERE id = :id") fun watchAlbum(id: Long): Flow<Album?>
    @Query("SELECT * FROM albums WHERE id = :id") suspend fun album(id: Long): Album?
    @Query("SELECT * FROM albums WHERE title = :title COLLATE NOCASE LIMIT 1") suspend fun albumNamed(title: String): Album?
    @Query("SELECT COALESCE(MAX(albumPos), -1) + 1 FROM tracks WHERE albumId = :albumId") suspend fun nextAlbumPos(albumId: Long): Int
    @Insert suspend fun insert(album: Album): Long
    @Update suspend fun update(album: Album)
    @Query("DELETE FROM albums WHERE id = :id") suspend fun deleteAlbum(id: Long)
    @Query("DELETE FROM albums WHERE id = :id AND NOT EXISTS (SELECT 1 FROM tracks WHERE albumId = :id)") suspend fun deleteIfEmpty(id: Long)
    @Query("UPDATE tracks SET albumId = NULL, edited = 1 WHERE albumId = :id") suspend fun emptyAlbum(id: Long)
    @Query("UPDATE albums SET position = :pos WHERE id = :id") suspend fun setAlbumOrder(id: Long, pos: Int)
    @Query("UPDATE albums SET art = :art WHERE id = :id AND art IS NULL") suspend fun fillAlbumArt(id: Long, art: String)

    // Playlists
    @Query(
        "SELECT p.*, (SELECT COUNT(*) FROM playlist_tracks x WHERE x.playlistId = p.id) AS count, " +
            "COALESCE(p.art, (SELECT COALESCE(t.art, a.art) FROM playlist_tracks x JOIN tracks t ON t.id = x.trackId " +
            "LEFT JOIN albums a ON a.id = t.albumId WHERE x.playlistId = p.id AND COALESCE(t.art, a.art) IS NOT NULL " +
            "ORDER BY x.position LIMIT 1)) AS cover FROM playlists p ORDER BY p.position, p.addedAt DESC",
    )
    fun playlists(): Flow<List<PlaylistWithCount>>

    @Query("SELECT * FROM playlists WHERE id = :id") fun watchPlaylist(id: Long): Flow<Playlist?>
    @Insert suspend fun insert(playlist: Playlist): Long
    @Update suspend fun update(playlist: Playlist)
    @Query("DELETE FROM playlists WHERE id = :id") suspend fun deletePlaylist(id: Long)
    @Query("DELETE FROM playlist_tracks WHERE playlistId = :id") suspend fun clearPlaylist(id: Long)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(entry: PlaylistTrack)
    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun removeFromPlaylist(playlistId: Long, trackId: Long)
    @Query("DELETE FROM playlist_tracks WHERE trackId IN (:ids)") suspend fun removeFromAllPlaylists(ids: List<Long>)
    @Query("UPDATE OR IGNORE playlist_tracks SET trackId = :to WHERE trackId = :from") suspend fun swapInPlaylists(from: Long, to: Long)
    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM playlist_tracks WHERE playlistId = :id") suspend fun nextPlaylistPos(id: Long): Int
    @Query("UPDATE playlist_tracks SET position = :pos WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun setPlaylistPos(playlistId: Long, trackId: Long, pos: Int)
    @Query("UPDATE playlists SET position = :pos WHERE id = :id") suspend fun setPlaylistOrder(id: Long, pos: Int)

    // Artists. A credit is what a song says it is by, which can be two artists. See Artists.
    @Query(
        "SELECT t.artist AS name, COUNT(*) AS count, NULL AS art, " +
            "MAX(COALESCE(t.art, a.art)) AS cover " +
            "FROM tracks t LEFT JOIN albums a ON a.id = t.albumId " +
            "WHERE t.artist != '' AND (t.localUri IS NOT NULL OR t.likedAt IS NOT NULL) " +
            "GROUP BY t.artist",
    )
    fun credits(): Flow<List<ArtistRow>>

    @Query("SELECT artist FROM tracks UNION SELECT artist FROM albums") suspend fun allCredits(): List<String>
    @Query("SELECT * FROM artist_art") fun artistPictures(): Flow<List<ArtistArt>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(art: ArtistArt)
    @Query("SELECT art FROM artist_art WHERE name = :name") fun artistArt(name: String): Flow<String?>
    @Query("SELECT art FROM artist_art WHERE name = :name") suspend fun artistArtNow(name: String): String?

    // Stations
    @Query("SELECT * FROM stations ORDER BY likedAt") fun stations(): Flow<List<SavedStation>>
    @Query("SELECT * FROM stations WHERE id = :id") suspend fun station(id: String): SavedStation?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(station: SavedStation)
    @Query("DELETE FROM stations WHERE id = :id") suspend fun deleteStation(id: String)

    /** Makes a file and the episode it is a recording of one track. The file's names stay, the episode adds its address and heart. */
    @Transaction
    suspend fun join(fileId: Long, episodeId: Long): Boolean {
        val file = track(fileId)?.takeIf { it.localUri != null && it.remoteUrl == null } ?: return false
        val episode = track(episodeId)?.takeIf { it.localUri == null && it.remoteUrl != null } ?: return false
        swapInPlaylists(episodeId, fileId)
        // What is left are playlists that had both.
        removeFromAllPlaylists(listOf(episodeId))
        // An address can only be in the library once, so the episode goes first.
        deleteTracks(listOf(episodeId))
        update(
            file.copy(
                kind = Track.EPISODE, remoteUrl = episode.remoteUrl, info = episode.info, likedAt = episode.likedAt ?: file.likedAt,
                art = file.art ?: episode.art.takeIf { file.albumId?.let { album(it)?.art } == null },
                positionMs = if (file.positionMs > 0) file.positionMs else episode.positionMs,
            ),
        )
        episode.albumId?.let { deleteIfEmpty(it) }
        return true
    }

    @Transaction
    suspend fun reorderAlbum(ids: List<Long>) = ids.forEachIndexed { i, id -> setAlbumPos(id, i) }

    @Transaction
    suspend fun reorderPlaylist(playlistId: Long, ids: List<Long>) =
        ids.forEachIndexed { i, id -> setPlaylistPos(playlistId, id, i) }

    @Transaction
    suspend fun reorderAlbums(ids: List<Long>) = ids.forEachIndexed { i, id -> setAlbumOrder(id, i) }

    @Transaction
    suspend fun reorderPlaylists(ids: List<Long>) = ids.forEachIndexed { i, id -> setPlaylistOrder(id, i) }
}

@Database(
    entities = [Track::class, Album::class, Playlist::class, PlaylistTrack::class, ArtistArt::class, SavedStation::class],
    version = 1,
    exportSchema = false,
)
abstract class Db : RoomDatabase() {
    abstract fun library(): LibraryDao

    companion object {
        fun open(context: Context): Db = Room.databaseBuilder(context, Db::class.java, "sillon.db").build()
    }
}
