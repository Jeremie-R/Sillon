package com.roberrini.sillon.playback

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.mediarouter.media.MediaControlIntent
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.framework.CastContext
import com.roberrini.sillon.ui.Ic
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Somewhere to play. [away] means it isn't the phone's own speaker. */
data class Output(
    val id: String, val name: String, val detail: String, val icon: ImageVector, val away: Boolean, val selected: Boolean, val connecting: Boolean = false,
)

/**
 * One list of everything that can play: the phone, what is plugged in or paired, and cast devices.
 * Android keeps these in two separate systems, which this hides.
 */
class Outputs(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val router = MediaRouter.getInstance(context)
    private val selector = MediaRouteSelector.Builder()
        .addControlCategory(CastMediaControlIntent.categoryForCast(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID))
        .build()

    private val all = MutableStateFlow<List<Output>>(emptyList())
    private val now = MutableStateFlow<Output?>(null)
    val list: StateFlow<List<Output>> = all
    val current: StateFlow<Output?> = now
    val volume = MutableStateFlow(0f)

    private val routes = object : MediaRouter.Callback() {
        override fun onRouteAdded(r: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        override fun onRouteRemoved(r: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        override fun onRouteChanged(r: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        override fun onRouteVolumeChanged(r: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        override fun onRouteSelected(r: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) = refresh()
        override fun onRouteUnselected(r: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) = refresh()
    }

    init {
        audio.registerAudioDeviceCallback(object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<AudioDeviceInfo>) = refresh()
            override fun onAudioDevicesRemoved(removed: Array<AudioDeviceInfo>) {
                // The chosen device left, so go back to following Android's own choice.
                if (removed.any { it.id == PlaybackService.output.value?.id }) PlaybackService.output.value = null
                refresh()
            }
        }, Handler(Looper.getMainLooper()))
        router.addCallback(selector, routes)
        refresh()
    }

    /** Actively looking for cast devices costs battery, so it only happens while the list is open. */
    fun scan(on: Boolean) {
        router.addCallback(selector, routes, if (on) MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN else 0)
        refresh()
    }

    private fun castRoutes() = router.routes.filter { !it.isDefault && !it.isBluetooth && it.isEnabled && it.matchesSelector(selector) }

    fun refresh() {
        val casting = castRoutes().firstOrNull { it.isSelected }
        val devices = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { rank(it.type) != null }
            .distinctBy { if (isBluetooth(it.type)) it.productName.toString() else rank(it.type).toString() }
        // Until something is picked here, Android sends sound to the most personal device.
        val chosen = PlaybackService.output.value?.let { c -> devices.firstOrNull { it.id == c.id } } ?: devices.minByOrNull { rank(it.type)!! }
        all.value = devices.sortedByDescending { rank(it.type)!! }.map { d ->
            Output(
                id = "device:${d.id}", name = name(d), detail = detail(d.type), icon = icon(d.type),
                away = d.type != AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, selected = casting == null && d.id == chosen?.id,
            )
        } + castRoutes().sortedBy { it.name }.map { r ->
            Output(
                id = "cast:${r.id}", name = r.name,
                detail = if (r.deviceType == MediaRouter.RouteInfo.DEVICE_TYPE_GROUP) "Speaker group" else r.description ?: "Cast",
                icon = Ic.Cast, away = true, selected = r.isSelected,
                connecting = r.connectionState == MediaRouter.RouteInfo.CONNECTION_STATE_CONNECTING,
            )
        }
        now.value = all.value.firstOrNull { it.selected }
        router.selectedRoute.let { volume.value = if (it.volumeMax > 0) it.volume.toFloat() / it.volumeMax else 0f }
    }

    fun select(output: Output) {
        if (output.id.startsWith("cast:")) {
            router.routes.firstOrNull { "cast:${it.id}" == output.id }?.let(router::selectRoute)
        } else {
            runCatching { CastContext.getSharedInstance() }.getOrNull()?.sessionManager?.endCurrentSession(true)
            PlaybackService.output.value = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { "device:${it.id}" == output.id }
        }
        refresh()
    }

    fun setVolume(fraction: Float) {
        volume.value = fraction
        router.selectedRoute.let { it.requestSetVolume((fraction * it.volumeMax).toInt()) }
    }

    private fun name(d: AudioDeviceInfo) = when {
        d.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "This phone"
        isBluetooth(d.type) -> d.productName.toString()
        d.type == AudioDeviceInfo.TYPE_USB_DEVICE || d.type == AudioDeviceInfo.TYPE_USB_HEADSET -> "USB audio"
        else -> "Wired headphones"
    }

    private fun detail(type: Int) = when {
        type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Speaker"
        isBluetooth(type) -> "Bluetooth"
        else -> "Plugged in"
    }

    private fun icon(type: Int) = when {
        type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> Ic.Phone
        isBluetooth(type) -> Ic.Bluetooth
        else -> Ic.Headphones
    }

    private fun isBluetooth(type: Int) = type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
        type == AudioDeviceInfo.TYPE_BLE_SPEAKER || type == AudioDeviceInfo.TYPE_HEARING_AID

    /** Lower plays first. Null is something music never goes to, like the earpiece. */
    private fun rank(type: Int): Int? = when {
        type == AudioDeviceInfo.TYPE_USB_DEVICE || type == AudioDeviceInfo.TYPE_USB_HEADSET -> 0
        type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || type == AudioDeviceInfo.TYPE_WIRED_HEADSET -> 1
        isBluetooth(type) -> 2
        type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> 3
        else -> null
    }
}
