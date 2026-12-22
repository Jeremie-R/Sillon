package com.roberrini.sillon.library

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.roberrini.sillon.App
import com.roberrini.sillon.BuildConfig
import kotlinx.coroutines.launch

/**
 * Collects the songs the Pixel's Now Playing recognises. It offers no way in for other apps, except
 * the notification it posts for each song. Everything else is ignored.
 */
class HeardListener : NotificationListenerService() {
    override fun onListenerConnected() {
        activeNotifications?.forEach(::read)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = read(sbn)

    private fun read(sbn: StatusBarNotification) {
        val testing = BuildConfig.DEBUG && sbn.packageName == "com.android.shell"
        if (sbn.packageName !in SOURCES && !testing) return
        // The older packages post other things too, so only their music channel counts.
        val channel = sbn.notification.channelId.orEmpty()
        if (sbn.packageName != NOW_PLAYING && !testing && "MusicNotification" !in channel) return
        val text = sbn.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return
        val (title, artist) = parse(text) ?: return
        val app = application as App
        app.scope.launch { app.library.heard(title, artist) }
    }

    companion object {
        private const val NOW_PLAYING = "com.google.android.apps.pixel.nowplaying"
        private val SOURCES = setOf(NOW_PLAYING, "com.google.android.as", "com.google.intelligence.sense")

        /** "Song by Artist", in the languages Now Playing writes it. */
        private val JOINERS = listOf(" by ", " par ", " von ", " di ", " van ", " av ", " de ")

        fun parse(text: String): Pair<String, String>? {
            // The last one wins: "Stand by Me by Ben E. King".
            val joiner = JOINERS.firstOrNull { it in text } ?: return null
            val title = text.substringBeforeLast(joiner).trim().trim('„', '“', '"')
            val artist = text.substringAfterLast(joiner).trim()
            return if (title.isEmpty() || artist.isEmpty()) null else title to artist
        }

        fun isOn(context: Context): Boolean =
            Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
                .split(':').any { ComponentName.unflattenFromString(it)?.packageName == context.packageName }
    }
}
