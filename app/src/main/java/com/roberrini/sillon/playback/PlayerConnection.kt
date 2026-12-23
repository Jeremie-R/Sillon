package com.roberrini.sillon.playback

import android.content.ComponentName
import android.content.Context
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.roberrini.sillon.App
import com.roberrini.sillon.data.Song
import com.roberrini.sillon.net.Station
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** Unlike seekForward, this also works before the file has been opened, such as right after starting the app. */
fun Player.skip(ms: Long) {
    if (isCurrentMediaItemLive) return
    val end = duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
    seekTo(currentMediaItemIndex, (currentPosition + ms).coerceIn(0, end))
}

data class QueueEntry(val index: Int, val mediaId: String, val title: String, val artist: String, val art: String?, val durationMs: Long)

/** What the screens show about playback. The position is read separately, because it never stops changing. */
data class Playing(
    val mediaId: String? = null,
    val title: String = "",
    val artist: String = "",
    val art: String? = null,
    val isPlaying: Boolean = false,
    val buffering: Boolean = false,
    val durationMs: Long = 0,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val index: Int = 0,
    val queue: List<QueueEntry> = emptyList(),
    val hasNext: Boolean = false,
    val isLong: Boolean = false,
) {
    val active get() = mediaId != null
    val trackId get() = Items.trackId(mediaId)
    val stationId get() = Items.stationId(mediaId)
    val live get() = stationId != null
}

/** The screens' remote control for [PlaybackService]. */
class PlayerConnection(private val app: App) {
    private companion object {
        /** The service looks up where you stopped, but only for something that begins before this. */
        const val FROM_HERE = 3_100L
    }

    val state = MutableStateFlow(Playing())
    private var controller: MediaController? = null
    private val waiting = mutableListOf<(MediaController) -> Unit>()

    fun connect(context: Context) {
        val future = MediaController.Builder(context, SessionToken(context, ComponentName(context, PlaybackService::class.java))).buildAsync()
        future.addListener({
            val c = runCatching { future.get() }.getOrNull() ?: return@addListener
            controller = c
            c.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) = publish(player)
            })
            waiting.forEach { it(c) }
            waiting.clear()
            publish(c)
            if (c.mediaItemCount == 0) restore(c)
        }, ContextCompat.getMainExecutor(context))
    }

    fun release() {
        controller?.release()
        controller = null
    }

    /** Puts the last queue back, paused, so the player isn't empty when the app opens. */
    private fun restore(c: MediaController) {
        val saved = app.queueStore.load() ?: return
        app.scope.launch {
            val known = app.dao.songs(saved.ids.mapNotNull(Items::trackId)).mapTo(HashSet()) { it.id }
            val ids = saved.ids.filter { id -> Items.stationId(id) != null || Items.trackId(id) in known }
            if (ids.isEmpty() || c.mediaItemCount > 0) return@launch
            val index = ids.indexOf(saved.ids.getOrNull(saved.index)).coerceAtLeast(0)
            c.setMediaItems(ids.map(::stub), index, if (Items.stationId(ids[index]) != null) C.TIME_UNSET else saved.positionMs)
            // Online tracks wait for Play, so that opening the app doesn't use data.
        }
    }

    private fun stub(id: String) = MediaItem.Builder().setMediaId(id).build()

    private fun withPlayer(block: (MediaController) -> Unit) {
        controller?.let(block) ?: waiting.add(block)
    }

    val position get() = controller?.currentPosition ?: 0
    val buffered get() = controller?.bufferedPosition ?: 0

    /** [at] is where in the first song to begin. Without it, long ones go on where you stopped. */
    fun play(songs: List<Song>, start: Int = 0, shuffle: Boolean = false, at: Long? = null) = withPlayer { c ->
        if (songs.isEmpty()) return@withPlayer
        c.shuffleModeEnabled = false
        c.setMediaItems(songs.map(Items::of), if (shuffle) songs.indices.random() else start, at?.coerceAtLeast(FROM_HERE) ?: C.TIME_UNSET)
        // Turned on after the songs are in, so the service can shuffle the rest behind the first one.
        c.shuffleModeEnabled = shuffle
        c.prepare()
        c.play()
    }

    /** The other stations of the group become the queue, so a swipe changes station. */
    fun play(stations: List<Station>, start: Int) = withPlayer { c ->
        c.shuffleModeEnabled = false
        c.setMediaItems(stations.map(Items::of), start, C.TIME_UNSET)
        c.prepare()
        c.play()
    }

    fun playNext(songs: List<Song>) = add(songs) { if (it.mediaItemCount == 0) 0 else it.currentMediaItemIndex + 1 }
    fun addToQueue(songs: List<Song>) = add(songs) { if (it.shuffleModeEnabled) it.currentTimeline.getLastWindowIndex(true) + 1 else it.mediaItemCount }

    private fun add(songs: List<Song>, where: (Player) -> Int) = withPlayer { c ->
        // A radio station has no end, so songs queued behind it would never play.
        if (Items.stationId(c.currentMediaItem?.mediaId) != null) return@withPlayer play(songs)
        c.addMediaItems(where(c), songs.map(Items::of))
        if (c.playbackState == Player.STATE_IDLE) c.prepare()
    }

    fun toggle() = withPlayer { c ->
        when {
            c.isPlaying || (c.playWhenReady && c.playbackState == Player.STATE_BUFFERING) -> c.pause()
            else -> {
                // Radio picks up at what is on now, not at what was on when it was paused.
                if (Items.stationId(c.currentMediaItem?.mediaId) != null) c.seekToDefaultPosition()
                if (c.playbackState == Player.STATE_IDLE || c.playerError != null) c.prepare()
                if (c.playbackState == Player.STATE_ENDED) c.seekTo(0, 0)
                c.play()
            }
        }
    }

    fun next() = withPlayer { c -> if (c.hasNextMediaItem()) { c.seekToNextMediaItem(); c.play() } }
    fun previous() = withPlayer { c -> if (c.hasPreviousMediaItem()) c.seekToPreviousMediaItem() else c.seekTo(0) }
    /** The button first goes back to the start of the song. The swipe always changes song. */
    fun previousOrRestart() = withPlayer { it.seekToPrevious() }
    fun back() = withPlayer { it.skip(-it.seekBackIncrement) }
    fun forward() = withPlayer { it.skip(it.seekForwardIncrement) }
    fun seekTo(ms: Long) = withPlayer { it.seekTo(it.currentMediaItemIndex, ms) }
    fun jumpTo(index: Int) = withPlayer { it.seekToDefaultPosition(index); it.play() }
    fun toggleShuffle() = withPlayer { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    fun cycleRepeat() = withPlayer {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun move(from: Int, to: Int) = withPlayer { it.moveMediaItem(from, to) }
    fun remove(index: Int) = withPlayer { it.removeMediaItem(index) }

    /** Takes deleted songs out of the queue. */
    fun drop(ids: Set<Long>) = withPlayer { c ->
        for (i in c.mediaItemCount - 1 downTo 0) if (Items.trackId(c.getMediaItemAt(i).mediaId) in ids) c.removeMediaItem(i)
    }

    /** Puts [songs] in the place of the tracks that became part of them. */
    fun swap(joined: Map<Long, Long>, songs: Map<Long, Song>) = withPlayer { c ->
        for (i in 0 until c.mediaItemCount) {
            if (i == c.currentMediaItemIndex) continue
            songs[joined[Items.trackId(c.getMediaItemAt(i).mediaId)]]?.let { c.replaceMediaItem(i, Items.of(it)) }
        }
    }

    /** Shows an edit at once in the player, the notification and the widget. */
    fun refresh(song: Song) = withPlayer { c ->
        for (i in 0 until c.mediaItemCount) {
            val old = c.getMediaItemAt(i)
            if (Items.trackId(old.mediaId) != song.id) continue
            // Swapping in the file that was just downloaded would start the song over, so the playing one keeps its source.
            val fresh = Items.of(song).let { if (i == c.currentMediaItemIndex) Items.keepSource(it) else it }
            if (old.mediaMetadata.title == fresh.mediaMetadata.title && old.mediaMetadata.artist == fresh.mediaMetadata.artist &&
                old.mediaMetadata.artworkUri == fresh.mediaMetadata.artworkUri
            ) continue
            c.replaceMediaItem(i, fresh)
        }
    }

    private fun publish(c: Player) {
        val item = c.currentMediaItem
        val timeline = c.currentTimeline
        // In shuffle, "next" follows the shuffled order, so list it that way.
        val upcoming = buildList {
            if (!timeline.isEmpty) {
                var i = c.currentMediaItemIndex
                while (size < 200) {
                    i = timeline.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, c.shuffleModeEnabled)
                    if (i == C.INDEX_UNSET) break
                    val next = c.getMediaItemAt(i)
                    add(
                        QueueEntry(
                            i, next.mediaId, next.mediaMetadata.title?.toString().orEmpty(), next.mediaMetadata.artist?.toString().orEmpty(),
                            next.mediaMetadata.artworkUri?.toString(), next.mediaMetadata.durationMs ?: 0,
                        ),
                    )
                }
            }
        }
        state.value = Playing(
            mediaId = item?.mediaId,
            title = item?.mediaMetadata?.title?.toString().orEmpty(),
            artist = item?.mediaMetadata?.artist?.toString().orEmpty(),
            art = item?.mediaMetadata?.artworkUri?.toString(),
            isPlaying = c.isPlaying,
            buffering = c.playWhenReady && c.playbackState == Player.STATE_BUFFERING,
            durationMs = c.duration.takeIf { it != C.TIME_UNSET } ?: item?.mediaMetadata?.durationMs ?: 0,
            shuffle = c.shuffleModeEnabled,
            repeat = c.repeatMode,
            index = c.currentMediaItemIndex,
            queue = upcoming,
            hasNext = c.hasNextMediaItem(),
            isLong = PlaybackService.isLong(c),
        )
    }
}
