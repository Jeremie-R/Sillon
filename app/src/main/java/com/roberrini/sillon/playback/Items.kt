package com.roberrini.sillon.playback

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import androidx.core.os.bundleOf
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import com.roberrini.sillon.data.LibraryDao
import com.roberrini.sillon.data.Song
import com.roberrini.sillon.net.NtsApi
import com.roberrini.sillon.net.Station
import com.roberrini.sillon.net.Stations
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A queue entry is "track:12" or "station:nts1". Everything else can be looked up from that. */
object Items {
    const val SCHEME = "sillon"
    private const val TRACK = "track:"
    private const val STATION = "station:"
    private const val KEEP_SOURCE = "keep_source"

    fun trackId(mediaId: String?): Long? = mediaId?.takeIf { it.startsWith(TRACK) }?.removePrefix(TRACK)?.toLongOrNull()
    /** The same entry, or that of the track which has taken its place. */
    fun swap(mediaId: String, joined: Map<Long, Long>) = joined[trackId(mediaId)]?.let { TRACK + it } ?: mediaId
    fun stationId(mediaId: String?): String? = mediaId?.takeIf { it.startsWith(STATION) }?.removePrefix(STATION)

    fun of(song: Song, hls: Boolean = song.isEpisode): MediaItem {
        val local = song.track.localUri
        return MediaItem.Builder()
            .setMediaId(TRACK + song.id)
            // An online track gets its real address when the player opens it. See PlaybackService.
            .setUri(local ?: "$SCHEME://track/${song.id}")
            .setMimeType(if (local == null && hls) MimeTypes.APPLICATION_M3U8 else null)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(song.title)
                    .setArtist(song.by)
                    .setAlbumTitle(song.albumTitle)
                    .setArtworkUri(artUri(song.cover))
                    .setDurationMs(song.track.durationMs.takeIf { it > 0 })
                    .setMediaType(if (song.isEpisode) MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE else MediaMetadata.MEDIA_TYPE_MUSIC)
                    .setIsPlayable(true).setIsBrowsable(false)
                    .build(),
            )
            .build()
    }

    fun of(station: Station): MediaItem = MediaItem.Builder()
        .setMediaId(STATION + station.id)
        .setUri(station.url)
        .setMimeType(if (station.isHls) MimeTypes.APPLICATION_M3U8 else null)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(station.name)
                .setArtist(station.subtitle)
                .setStation(station.name)
                .setArtworkUri(artUri(station.art))
                .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
                .setIsPlayable(true).setIsBrowsable(false)
                .build(),
        )
        .build()

    /** Asks the service to change only the details of the playing item. */
    fun keepSource(item: MediaItem): MediaItem = item.buildUpon()
        .setRequestMetadata(MediaItem.RequestMetadata.Builder().setExtras(bundleOf(KEEP_SOURCE to true)).build()).build()

    fun keepsSource(item: MediaItem) = item.requestMetadata.extras?.getBoolean(KEEP_SOURCE) == true

    fun artUri(source: String?): Uri? = when {
        source == null -> null
        source.startsWith("/") -> Uri.fromFile(File(source))
        else -> Uri.parse(source)
    }
}

/** All the stations there are: built in, from NTS, and your own. */
class StationBook(private val dao: LibraryDao, scope: CoroutineScope) {
    private val mixtapes = MutableStateFlow(Stations.ntsMixtapes)

    val nts = mixtapes.stateIn(scope, SharingStarted.Eagerly, Stations.ntsMixtapes)
    private val saved = dao.stations().stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Your own stations and the ones you hearted. */
    val favourites = combine(saved, mixtapes) { rows, tapes ->
        val builtIn = (Stations.ntsLive + tapes + Stations.world).associateBy { it.id }
        rows.mapNotNull { row -> if (row.id.startsWith(Station.CUSTOM)) Station.from(row) else builtIn[row.id] }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    init {
        scope.launch { refresh() }
    }

    suspend fun refresh() {
        runCatching { NtsApi.mixtapes() }.onSuccess { if (it.isNotEmpty()) mixtapes.value = it }
    }

    suspend fun find(id: String): Station? =
        (Stations.ntsLive + mixtapes.value + Stations.world).firstOrNull { it.id == id }
            ?: dao.stations().first().firstOrNull { it.id == id }?.let(Station::from)
}

/** What you listened to last, newest first, as queue entries. Songs you skip within seconds don't count. */
class Recents(context: Context, queue: QueueStore) {
    private val prefs = context.getSharedPreferences("recents", Context.MODE_PRIVATE)
    val ids = MutableStateFlow(
        prefs.getString("ids", null)?.split('\n') ?: listOfNotNull(queue.load()?.let { it.ids.getOrNull(it.index) }),
    )

    fun add(id: String) {
        if (ids.value.firstOrNull() == id) return
        set((listOf(id) + (ids.value - id)).take(60))
    }

    fun swap(joined: Map<Long, Long>) = set(ids.value.map { Items.swap(it, joined) }.distinct())

    private fun set(new: List<String>) {
        ids.value = new
        prefs.edit { putString("ids", new.joinToString("\n")) }
    }
}

/** The last queue, so the app, the widget and the headset button can pick up where you stopped. */
class QueueStore(context: Context) {
    class Saved(val ids: List<String>, val index: Int, val positionMs: Long)

    private val prefs = context.getSharedPreferences("queue", Context.MODE_PRIVATE)

    fun save(ids: List<String>, index: Int, positionMs: Long) = prefs.edit {
        putString("queue", JSONObject().put("ids", JSONArray(ids)).put("index", index).put("position", positionMs).toString())
    }

    fun swap(joined: Map<Long, Long>) {
        load()?.let { save(it.ids.map { id -> Items.swap(id, joined) }, it.index, it.positionMs) }
    }

    fun load(): Saved? = runCatching {
        val j = JSONObject(prefs.getString("queue", null) ?: return null)
        val ids = j.getJSONArray("ids")
        Saved((0 until ids.length()).map { ids.getString(it) }, j.getInt("index"), j.getLong("position"))
    }.getOrNull()?.takeIf { it.ids.isNotEmpty() }
}
