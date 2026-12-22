package com.roberrini.sillon.widget

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.roberrini.sillon.playback.PlaybackService
import com.roberrini.sillon.playback.skip

/**
 * The widget's buttons other than play. Media3's own button receiver only listens to play,
 * so these connect to the player for a moment. It works with the app closed too.
 */
class WidgetButtons : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val app = context.applicationContext
        val pending = goAsync()
        val main = Handler(Looper.getMainLooper())
        val future = MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java))).buildAsync()
        var finished = false
        val finish = {
            if (!finished) {
                finished = true
                MediaController.releaseFuture(future)
                pending.finish()
            }
        }
        // Android gives a receiver ten seconds.
        main.postDelayed(finish, 8000)
        future.addListener({
            val player = runCatching { future.get() }.getOrNull() ?: return@addListener finish()
            if (player.mediaItemCount > 0) {
                press(player, action)
            } else {
                // Nothing loaded yet: play brings back the last queue, and the button follows once it is there.
                player.addListener(object : Player.Listener {
                    override fun onEvents(p: Player, events: Player.Events) {
                        if (p.mediaItemCount == 0) return
                        p.removeListener(this)
                        main.post { press(p, action) }
                    }
                })
                player.play()
            }
            main.postDelayed(finish, if (player.mediaItemCount > 0) 500 else 4000)
        }, app.mainExecutor)
    }

    private fun press(player: Player, action: String) {
        when (action) {
            BACK -> player.skip(-player.seekBackIncrement)
            FORWARD -> player.skip(player.seekForwardIncrement)
            PREVIOUS -> { player.seekToPrevious(); player.play() }
            NEXT -> if (player.hasNextMediaItem()) { player.seekToNextMediaItem(); player.play() }
        }
    }

    companion object {
        const val BACK = "com.roberrini.sillon.BACK"
        const val FORWARD = "com.roberrini.sillon.FORWARD"
        const val PREVIOUS = "com.roberrini.sillon.PREVIOUS"
        const val NEXT = "com.roberrini.sillon.NEXT"
    }
}
