package com.roberrini.sillon.library

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import com.roberrini.sillon.data.Album
import com.roberrini.sillon.data.LibraryDao
import com.roberrini.sillon.data.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Brings the library in line with the audio files on the phone. */
class Scanner(private val context: Context, private val dao: LibraryDao, private val art: ArtStore) {
    private val lock = Mutex()

    val allowed get() = context.checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED

    private class Found(
        val uri: String, val title: String, val artist: String, val album: String?, val number: Int, val durationMs: Long, val addedAt: Long,
    )

    /** Returns how many songs are new. */
    suspend fun scan(): Int = withContext(Dispatchers.IO) {
        if (!allowed) return@withContext 0
        lock.withLock {
            val found = query()
            val known = dao.localTracks().associateBy { it.localUri }
            val present = found.mapTo(HashSet()) { it.uri }

            for (track in known.values.filter { it.localUri !in present }) lost(track)
            val fresh = found.filter { it.uri !in known }
            fresh.forEach { add(it) }
            fresh.size
        }
    }

    /** File names by address. They often have a date that the title lacks. */
    suspend fun fileNames(): Map<String, String> = withContext(Dispatchers.IO) {
        val base = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        buildMap {
            context.contentResolver.query(base, arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME), null, null, null)?.use { c ->
                while (c.moveToNext()) put(ContentUris.withAppendedId(base, c.getLong(0)).toString(), c.getString(1).orEmpty().substringBeforeLast('.'))
            }
        }
    }

    /** The file is gone. An online copy keeps its place in the library. */
    private suspend fun lost(track: Track) {
        if (track.remoteUrl != null && track.likedAt != null) {
            dao.update(track.copy(localUri = null))
        } else {
            dao.removeFromAllPlaylists(listOf(track.id))
            dao.deleteTracks(listOf(track.id))
        }
    }

    private suspend fun add(f: Found) {
        val cover = embeddedCover(Uri.parse(f.uri))
        val (artist, owner) = Tags.names(context, Uri.parse(f.uri))
        val albumId = f.album?.let { name ->
            dao.albumNamed(name)?.id ?: dao.insert(Album(title = name, artist = owner ?: artist ?: f.artist, art = cover, addedAt = f.addedAt))
        }
        if (albumId != null && cover != null) dao.fillAlbumArt(albumId, cover)
        val albumArt = albumId?.let { dao.album(it)?.art }
        dao.insert(
            Track(
                title = f.title, artist = artist ?: f.artist, albumId = albumId, albumPos = f.number, durationMs = f.durationMs,
                localUri = f.uri, art = cover.takeIf { it != albumArt }, addedAt = f.addedAt,
            ),
        )
    }

    private fun embeddedCover(uri: Uri): String? = runCatching {
        MediaMetadataRetriever().use { r ->
            r.setDataSource(context, uri)
            r.embeddedPicture?.let(art::save)
        }
    }.getOrNull()

    private fun query(): List<Found> {
        val base = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val columns = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.TRACK, MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATE_ADDED, MediaStore.Audio.Media.RELATIVE_PATH,
        )
        val where = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= 20000"
        val found = mutableListOf<Found>()
        context.contentResolver.query(base, columns, where, null, "${MediaStore.Audio.Media.DATE_ADDED} DESC")?.use { c ->
            while (c.moveToNext()) {
                // Without an album tag, Android reports the folder's name instead.
                val folder = c.getString(7).orEmpty().trimEnd('/').substringAfterLast('/')
                val album = c.getString(3)?.takeUnless { it == MediaStore.UNKNOWN_STRING || it.equals(folder, true) || it.isBlank() }
                found += Found(
                    uri = ContentUris.withAppendedId(base, c.getLong(0)).toString(),
                    title = c.getString(1).orEmpty(),
                    artist = c.getString(2)?.takeUnless { it == MediaStore.UNKNOWN_STRING }.orEmpty(),
                    album = album,
                    // Android packs the disc number in the thousands: 2003 is disc 2, track 3.
                    number = c.getInt(4),
                    durationMs = c.getLong(5),
                    addedAt = c.getLong(6) * 1000,
                )
            }
        }
        return found
    }
}
