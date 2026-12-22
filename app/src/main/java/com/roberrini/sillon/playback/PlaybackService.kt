package com.roberrini.sillon.playback

import android.app.PendingIntent
import android.content.Intent
import android.media.AudioDeviceInfo
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.roberrini.sillon.App
import com.roberrini.sillon.MainActivity
import com.roberrini.sillon.R
import com.roberrini.sillon.data.LONG_MS
import com.roberrini.sillon.net.Http
import com.roberrini.sillon.net.NotPublishedException
import com.roberrini.sillon.net.NtsApi
import com.roberrini.sillon.net.OnAir
import com.roberrini.sillon.widget.PlayerWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant

/** Owns the player. It keeps going with the app closed, and drives the notification and the widget. */
class PlaybackService : MediaSessionService() {
    private val scope = MainScope()
    private val app get() = application as App
    private lateinit var exo: ExoPlayer
    private lateinit var player: Player
    private lateinit var server: MediaServer
    private var session: MediaSession? = null
    private var likeJob: Job? = null
    private var liked = false
    private var retries = 0

    override fun onCreate() {
        super.onCreate()
        val network = DefaultDataSource.Factory(this, OkHttpDataSource.Factory(Http.client).setUserAgent(Http.USER_AGENT))
        exo = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(ResolvingDataSource.Factory(network, ::realAddress)))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(BACK_MS)
            .setSeekForwardIncrementMs(FORWARD_MS)
            .build()
        exo.setShuffleOrder(QueueOrder())
        server = MediaServer(app)
        player = Casting.wrap(app, exo, server)
        player.addListener(listener)

        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).setAction(MainActivity.OPEN_PLAYER)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE,
        )
        session = MediaSession.Builder(this, player)
            .setSessionActivity(open)
            .setCallback(Callback())
            .setMediaButtonPreferences(buttons())
            .build()
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build().apply { setSmallIcon(R.drawable.ic_notification) },
        )
        output.value?.let(exo::setPreferredAudioDevice)
        scope.launch { output.collect { exo.setPreferredAudioDevice(it) } }
        scope.launch { everyFewSeconds() }
        scope.launch { followNts() }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        remember()
        PlayerWidget.show(this, null)
        scope.cancel()
        server.stop()
        session?.release()
        session = null
        player.release()
        exo.release()
        super.onDestroy()
    }

    /** Runs on the player's loading thread, so it may wait for the network. */
    private fun realAddress(spec: DataSpec): DataSpec {
        if (spec.uri.scheme != Items.SCHEME) return spec
        val id = spec.uri.lastPathSegment?.toLongOrNull() ?: throw IOException("Bad address ${spec.uri}")
        val stream = try {
            app.resolver.resolve(id)
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException(e.message, e)
        }
        return spec.withUri(android.net.Uri.parse(stream.url))
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
            retries = 0
            problem.value = null
            watchLike(item)
            resumeLong(item, reason)
            refreshButtons()
            remember()
        }

        override fun onEvents(p: Player, events: Player.Events) {
            if (events.containsAny(
                    Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_MEDIA_METADATA_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_TIMELINE_CHANGED,
                )
            ) {
                updateWidget()
            }
            if (events.contains(Player.EVENT_TIMELINE_CHANGED)) refreshButtons()
        }

        override fun onShuffleModeEnabledChanged(on: Boolean) {
            if (on && exo.mediaItemCount > 0) exo.setShuffleOrder(QueueOrder.startingAt(exo.currentMediaItemIndex, exo.mediaItemCount))
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                retries = 0
                problem.value = null
            }
            remember()
        }

        override fun onPlayerError(error: PlaybackException) = recover(error)
    }

    /** Signed addresses go stale, and a guess about the format can be wrong. Look it up again before giving up. */
    private fun recover(error: PlaybackException) {
        val item = player.currentMediaItem ?: return
        val index = player.currentMediaItemIndex
        val position = player.currentPosition
        val id = Items.trackId(item.mediaId)
        val cause = generateSequence<Throwable>(error) { it.cause }.last()
        if (retries++ >= 2 || cause is NotPublishedException) {
            problem.value = when {
                cause is NotPublishedException -> cause.message
                id == null -> "This station isn't answering"
                else -> "Couldn't play this. Check your connection"
            }
            return
        }
        scope.launch {
            if (id != null) {
                val song = app.dao.songs(listOf(id)).firstOrNull() ?: return@launch
                if (!song.onPhone) {
                    val stream = withContext(Dispatchers.IO) {
                        app.resolver.forget(id)
                        runCatching { app.resolver.resolve(id) }
                    }.getOrElse {
                        problem.value = it.message ?: "Couldn't play this"
                        return@launch
                    }
                    if (player.currentMediaItem?.mediaId != item.mediaId) return@launch
                    player.replaceMediaItem(index, Items.of(song, stream.hls))
                    player.seekTo(index, position)
                }
            } else {
                delay(1500)
                player.seekToDefaultPosition()
            }
            player.prepare()
            player.play()
        }
    }

    /** Long things continue where you stopped, unless you were nearly done. */
    private fun resumeLong(item: MediaItem?, reason: Int) {
        val id = Items.trackId(item?.mediaId) ?: return
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT || player.currentPosition > 3000) return
        scope.launch {
            val track = app.dao.track(id) ?: return@launch
            val end = track.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE
            if (track.positionMs in 30_000 until end - 60_000 && player.currentMediaItem?.mediaId == item?.mediaId) {
                player.seekTo(track.positionMs)
            }
        }
    }

    private fun watchLike(item: MediaItem?) {
        likeJob?.cancel()
        liked = false
        val track = Items.trackId(item?.mediaId)
        val station = Items.stationId(item?.mediaId)
        likeJob = scope.launch {
            when {
                track != null -> app.dao.watch(track).map { it?.liked == true }
                station == "nts1" || station == "nts2" -> {
                    // On NTS the heart saves the show that is on, to hear again later.
                    onAir.collectLatest { shows ->
                        val url = shows.firstOrNull { it.stationId == station }?.episode?.url ?: return@collectLatest
                        app.dao.likedUrls().map { url in it }.distinctUntilChanged().collect { liked = it; refreshButtons() }
                    }
                    return@launch
                }
                station != null -> app.stations.favourites.map { all -> all.any { it.id == station } }
                else -> return@launch
            }.distinctUntilChanged().collect {
                liked = it
                refreshButtons()
            }
        }
    }

    private suspend fun toggleLike() {
        val item = player.currentMediaItem ?: return
        val station = Items.stationId(item.mediaId)
        Items.trackId(item.mediaId)?.let { id -> app.dao.songs(listOf(id)).firstOrNull()?.let(app.library::toggleLike) }
        if (station != null) {
            val show = onAir.value.firstOrNull { it.stationId == station }?.episode
            if (show != null) app.library.toggleLike(show) else app.stations.find(station)?.let(app.library::toggleLike)
        }
    }

    /** Skipping 30 seconds is more use than the next track when this one lasts an hour. */
    private fun buttons(): List<CommandButton> {
        val live = Items.stationId(player.currentMediaItem?.mediaId) != null
        val heart = CommandButton.Builder(if (liked) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED)
            .setDisplayName(if (liked) "Unlike" else "Like")
            .setSessionCommand(LIKE)
        return when {
            live -> listOf(heart.setSlots(CommandButton.SLOT_FORWARD, CommandButton.SLOT_OVERFLOW).build())
            isLong() -> listOf(
                CommandButton.Builder(CommandButton.ICON_SKIP_BACK_10).setDisplayName("Back 10 seconds")
                    .setPlayerCommand(Player.COMMAND_SEEK_BACK).setSlots(CommandButton.SLOT_BACK).build(),
                CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD_30).setDisplayName("Forward 30 seconds")
                    .setPlayerCommand(Player.COMMAND_SEEK_FORWARD).setSlots(CommandButton.SLOT_FORWARD).build(),
                heart.setSlots(CommandButton.SLOT_BACK_SECONDARY, CommandButton.SLOT_OVERFLOW).build(),
                CommandButton.Builder(CommandButton.ICON_NEXT).setDisplayName("Next")
                    .setPlayerCommand(Player.COMMAND_SEEK_TO_NEXT)
                    .setSlots(CommandButton.SLOT_FORWARD_SECONDARY, CommandButton.SLOT_OVERFLOW).build(),
            )
            else -> listOf(
                CommandButton.Builder(CommandButton.ICON_PREVIOUS).setDisplayName("Previous")
                    .setPlayerCommand(Player.COMMAND_SEEK_TO_PREVIOUS).setSlots(CommandButton.SLOT_BACK).build(),
                CommandButton.Builder(CommandButton.ICON_NEXT).setDisplayName("Next")
                    .setPlayerCommand(Player.COMMAND_SEEK_TO_NEXT).setSlots(CommandButton.SLOT_FORWARD).build(),
                heart.setSlots(CommandButton.SLOT_BACK_SECONDARY, CommandButton.SLOT_OVERFLOW).build(),
            )
        }
    }

    private fun isLong() = isLong(player)

    private fun refreshButtons() {
        session?.setMediaButtonPreferences(buttons())
        updateWidget()
    }

    private fun updateWidget() = PlayerWidget.show(this, player, liked)

    private fun remember() {
        val ids = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }
        if (ids.isEmpty()) return
        app.queueStore.save(ids, player.currentMediaItemIndex, player.currentPosition)
        val id = Items.trackId(player.currentMediaItem?.mediaId) ?: return
        val position = player.currentPosition
        val duration = player.duration.takeIf { it != C.TIME_UNSET } ?: return
        // App-wide scope: this also runs while the service is shutting down.
        app.scope.launch {
            val track = app.dao.track(id) ?: return@launch
            if (track.durationMs == 0L) app.dao.update(track.copy(durationMs = duration))
            if (duration >= LONG_MS) app.dao.setPosition(id, if (position > duration - 60_000) 0 else position)
        }
    }

    private suspend fun everyFewSeconds() {
        while (scope.isActive) {
            delay(10_000)
            if (player.isPlaying) {
                remember()
                player.currentMediaItem?.mediaId?.let { if (player.currentPosition > 5_000 || Items.stationId(it) != null) app.recents.add(it) }
                updateWidget()
            }
        }
    }

    /** Keeps the NTS title and picture on the show that is really on. */
    private suspend fun followNts() {
        while (scope.isActive) {
            val station = Items.stationId(player.currentMediaItem?.mediaId)
            if (station == "nts1" || station == "nts2") {
                val current = onAir.value.firstOrNull { it.stationId == station }
                if (current == null || Instant.now().isAfter(current.end)) refreshOnAir()
                onAir.value.firstOrNull { it.stationId == station }?.let(::showOnAir)
            }
            delay(5_000)
        }
    }

    private fun showOnAir(show: OnAir) {
        val item = player.currentMediaItem ?: return
        if (item.mediaMetadata.title?.toString() == show.title) return
        val meta = item.mediaMetadata.buildUpon()
            .setTitle(show.title).setArtist("NTS ${show.channel}").setArtworkUri(Items.artUri(show.art)).build()
        player.replaceMediaItem(player.currentMediaItemIndex, item.buildUpon().setMediaMetadata(meta).build())
    }

    private suspend fun load(ids: List<String>): List<MediaItem> {
        val songs = app.dao.songs(ids.mapNotNull(Items::trackId)).associateBy { it.id }
        return ids.mapNotNull { id ->
            Items.trackId(id)?.let { songs[it] }?.let { Items.of(it, app.resolver.known(it.id)?.hls ?: it.isEpisode) }
                ?: Items.stationId(id)?.let { app.stations.find(it) }?.let { station ->
                    val item = Items.of(station)
                    val show = onAir.value.firstOrNull { it.stationId == station.id } ?: return@let item
                    item.buildUpon().setMediaMetadata(
                        item.mediaMetadata.buildUpon().setTitle(show.title).setArtist(station.name).setArtworkUri(Items.artUri(show.art)).build(),
                    ).build()
                }
        }
    }

    private inner class Callback : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
            MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(LIKE).build())
                .build()

        /** Controllers only send ids. The addresses are filled in here. */
        override fun onAddMediaItems(
            session: MediaSession, controller: MediaSession.ControllerInfo, items: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> = future {
            val fresh = load(items.map { it.mediaId })
            val now = player.currentMediaItem
            val source = now?.localConfiguration
            if (source == null || items.none { it.mediaId == now.mediaId && Items.keepsSource(it) }) fresh
            else fresh.map { if (it.mediaId == now.mediaId) it.buildUpon().setUri(source.uri).setMimeType(source.mimeType).build() else it }
        }

        override fun onPlaybackResumption(
            session: MediaSession, controller: MediaSession.ControllerInfo, isForPlayback: Boolean,
        ): ListenableFuture<MediaItemsWithStartPosition> = future {
            val saved = app.queueStore.load() ?: throw IllegalStateException("Nothing to resume")
            val items = load(saved.ids)
            // Songs may have been deleted since, so find the current one again by id.
            val index = items.indexOfFirst { it.mediaId == saved.ids.getOrNull(saved.index) }
            MediaItemsWithStartPosition(items, index.coerceAtLeast(0), if (index >= 0) startPosition(items[index], saved.positionMs) else 0)
        }

        override fun onCustomCommand(
            session: MediaSession, controller: MediaSession.ControllerInfo, command: SessionCommand, args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (command.customAction == LIKE.customAction) scope.launch { toggleLike() }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    private fun startPosition(item: MediaItem, saved: Long) = if (Items.stationId(item.mediaId) != null) C.TIME_UNSET else saved

    private fun <T : Any> future(block: suspend () -> T): ListenableFuture<T> {
        val result = SettableFuture.create<T>()
        scope.launch { runCatching { block() }.onSuccess(result::set).onFailure(result::setException) }
        return result
    }

    companion object {
        const val BACK_MS = 10_000L
        const val FORWARD_MS = 30_000L
        val LIKE = SessionCommand("com.roberrini.sillon.LIKE", Bundle.EMPTY)

        /** Same process as the screens, so they can read these directly. */
        val output = MutableStateFlow<AudioDeviceInfo?>(null)
        val problem = MutableStateFlow<String?>(null)
        val onAir = MutableStateFlow<List<OnAir>>(emptyList())

        suspend fun refreshOnAir() {
            runCatching { NtsApi.live() }.onSuccess { onAir.value = it }
        }

        fun isLong(player: Player): Boolean {
            val item = player.currentMediaItem ?: return false
            if (Items.stationId(item.mediaId) != null) return false
            val duration = player.duration.takeIf { it != C.TIME_UNSET } ?: item.mediaMetadata.durationMs ?: 0
            return duration >= LONG_MS || item.mediaMetadata.mediaType == androidx.media3.common.MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE
        }
    }
}
