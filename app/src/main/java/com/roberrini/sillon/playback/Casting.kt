package com.roberrini.sillon.playback

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.media3.cast.CastPlayer
import androidx.media3.cast.MediaItemConverter
import androidx.media3.cast.RemoteCastPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaQueueItem
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.common.images.WebImage
import com.roberrini.sillon.App
import org.json.JSONObject
import com.google.android.gms.cast.MediaMetadata as CastMetadata

/** Google's default receiver plays plain audio addresses, which is all this app sends. */
class CastOptionsProvider : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions = CastOptions.Builder()
        .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
        .build()

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}

object Casting {
    /** Wraps [local] so playback moves to a cast device and back by itself. Falls back to [local] without Google Play services. */
    fun wrap(app: App, local: ExoPlayer, server: MediaServer): Player = try {
        val context = CastContext.getSharedInstance(app)
        context.sessionManager.addSessionManagerListener(StopServer(server), CastSession::class.java)
        CastPlayer.Builder(app)
            .setLocalPlayer(local)
            .setRemotePlayer(
                RemoteCastPlayer.Builder(app)
                    .setMediaItemConverter(Converter(app, server))
                    .setSeekBackIncrementMs(PlaybackService.BACK_MS)
                    .setSeekForwardIncrementMs(PlaybackService.FORWARD_MS)
                    .build(),
            )
            .build()
    } catch (e: Exception) {
        Log.w("Casting", "Casting is off: ${e.message}")
        local
    }

    private class StopServer(private val server: MediaServer) : SessionManagerListener<CastSession> {
        override fun onSessionEnded(session: CastSession, error: Int) = server.stop()
        override fun onSessionStarted(session: CastSession, id: String) = Unit
        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) = Unit
        override fun onSessionStartFailed(session: CastSession, error: Int) = Unit
        override fun onSessionResumeFailed(session: CastSession, error: Int) = Unit
        override fun onSessionSuspended(session: CastSession, reason: Int) = Unit
        override fun onSessionStarting(session: CastSession) = Unit
        override fun onSessionEnding(session: CastSession) = Unit
        override fun onSessionResuming(session: CastSession, id: String) = Unit
    }

    /** Swaps addresses only this phone understands for ones the speaker can fetch. */
    private class Converter(private val app: App, private val server: MediaServer) : MediaItemConverter {
        override fun toMediaQueueItem(item: MediaItem): MediaQueueItem {
            val meta = item.mediaMetadata
            val trackId = Items.trackId(item.mediaId)
            val live = trackId == null
            val source = item.localConfiguration?.uri
            val url = if (trackId != null) server.trackUrl(trackId) else source?.toString()
            val art = meta.artworkUri?.let { if (it.scheme == "file" && trackId != null) server.artUrl(trackId) else it.toString() }
            val type = item.localConfiguration?.mimeType
                ?: source?.takeIf { it.scheme == "content" }?.let(app.contentResolver::getType)
                ?: if (live) "audio/mpeg" else "audio/mp4"
            val info = MediaInfo.Builder(url.orEmpty())
                .setContentUrl(url.orEmpty())
                .setStreamType(if (live) MediaInfo.STREAM_TYPE_LIVE else MediaInfo.STREAM_TYPE_BUFFERED)
                .setContentType(type)
                .setMetadata(
                    CastMetadata(CastMetadata.MEDIA_TYPE_MUSIC_TRACK).apply {
                        putString(CastMetadata.KEY_TITLE, meta.title?.toString().orEmpty())
                        putString(CastMetadata.KEY_ARTIST, meta.artist?.toString().orEmpty())
                        art?.takeIf { it.startsWith("http") }?.let { addImage(WebImage(Uri.parse(it))) }
                    },
                )
                .setCustomData(
                    // What it takes to rebuild the phone's own version when casting stops.
                    JSONObject().put("id", item.mediaId).put("uri", source?.toString()).put("mime", item.localConfiguration?.mimeType)
                        .put("title", meta.title).put("artist", meta.artist).put("art", meta.artworkUri?.toString()),
                )
                .build()
            return MediaQueueItem.Builder(info).build()
        }

        override fun toMediaItem(item: MediaQueueItem): MediaItem {
            val j = item.media?.customData ?: return MediaItem.EMPTY
            fun text(key: String) = if (j.isNull(key)) null else j.optString(key).takeIf { it.isNotEmpty() }
            val live = Items.stationId(text("id")) != null
            return MediaItem.Builder()
                .setMediaId(text("id").orEmpty()).setUri(text("uri")).setMimeType(text("mime"))
                .setMediaMetadata(
                    MediaMetadata.Builder().setTitle(text("title")).setArtist(text("artist"))
                        .setArtworkUri(text("art")?.let(Uri::parse))
                        .setMediaType(if (live) MediaMetadata.MEDIA_TYPE_RADIO_STATION else MediaMetadata.MEDIA_TYPE_MUSIC)
                        .build(),
                )
                .build()
        }
    }
}
