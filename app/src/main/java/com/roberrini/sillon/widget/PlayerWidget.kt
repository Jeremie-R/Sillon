package com.roberrini.sillon.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Bundle
import android.util.SizeF
import android.util.TypedValue
import android.view.KeyEvent
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.edit
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.session.MediaButtonReceiver
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.roberrini.sillon.App
import com.roberrini.sillon.MainActivity
import com.roberrini.sillon.R
import com.roberrini.sillon.playback.Items
import com.roberrini.sillon.playback.PlaybackService
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The disc from the player on the home screen: small it is only the disc, wide it has the title and buttons. */
class PlayerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = draw(context, last ?: restore(context))
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = draw(context, last ?: restore(context))

    private data class State(
        val title: String, val artist: String, val art: String?, val playing: Boolean, val progress: Float, val long: Boolean, val live: Boolean,
    )

    companion object {
        private var last: State? = null
        private var job: Job? = null
        private var artKey: String? = null
        private var artBitmap: Bitmap? = null

        /** [player] is null when playback has shut down: the widget keeps the song and shows it paused. */
        fun show(context: Context, player: Player?, @Suppress("UNUSED_PARAMETER") liked: Boolean = false) {
            val item = player?.currentMediaItem
            val state = if (item == null) {
                (last ?: restore(context)).copy(playing = false)
            } else {
                val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 }
                State(
                    title = item.mediaMetadata.title?.toString().orEmpty(),
                    artist = item.mediaMetadata.artist?.toString().orEmpty(),
                    art = item.mediaMetadata.artworkUri?.toString(),
                    playing = player.isPlaying || (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING),
                    progress = duration?.let { (player.currentPosition.toFloat() / it).coerceIn(0f, 1f) } ?: 0f,
                    long = PlaybackService.isLong(player),
                    live = Items.stationId(item.mediaId) != null,
                )
            }
            if (state == last) return
            last = state
            save(context, state)
            draw(context, state)
        }

        private fun draw(context: Context, state: State) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, PlayerWidget::class.java))
            if (ids.isEmpty()) return
            job?.cancel()
            job = (context.applicationContext as App).scope.launch {
                if (state.art != artKey) {
                    artBitmap = state.art?.let { load(context, it) }
                    artKey = state.art
                }
                val disc = disc(artBitmap, state)
                for (id in ids) {
                    val sizes = manager.getAppWidgetOptions(id).getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
                        .orEmpty().ifEmpty { listOf(SizeF(100f, 100f), SizeF(WIDE, 80f)) }
                    manager.updateAppWidget(id, RemoteViews(sizes.distinct().associateWith { if (it.width >= WIDE) wide(context, state, disc) else small(context, state, disc, it) }))
                }
            }
        }

        /** The artwork, with the button floating off its top right edge. */
        private fun small(context: Context, state: State, disc: Bitmap, size: SizeF) = RemoteViews(context.packageName, R.layout.widget_small).apply {
            val side = minOf(size.width, size.height)
            // The disc is round and centred, so its corner isn't the widget's corner unless the widget is square.
            setViewLayoutMargin(R.id.play, RemoteViews.MARGIN_TOP, (size.height - side) / 2, TypedValue.COMPLEX_UNIT_DIP)
            setViewLayoutMargin(R.id.play, RemoteViews.MARGIN_END, (size.width - side) / 2, TypedValue.COMPLEX_UNIT_DIP)
            val button = (side * 0.32f).coerceIn(32f, 52f)
            setViewLayoutWidth(R.id.play, button, TypedValue.COMPLEX_UNIT_DIP)
            setViewLayoutHeight(R.id.play, button, TypedValue.COMPLEX_UNIT_DIP)
            setImageViewBitmap(R.id.disc, disc)
            setImageViewResource(R.id.play, if (state.playing) R.drawable.ic_w_pause else R.drawable.ic_w_play)
            setContentDescription(R.id.play, if (state.playing) "Pause" else "Play")
            setOnClickPendingIntent(R.id.disc, open(context))
            setOnClickPendingIntent(R.id.play, key(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        }

        private fun wide(context: Context, state: State, disc: Bitmap) = RemoteViews(context.packageName, R.layout.widget_wide).apply {
            setImageViewBitmap(R.id.disc, disc)
            setTextViewText(R.id.title, state.title.ifEmpty { "Nothing playing" })
            setTextViewText(R.id.artist, state.artist)
            setViewVisibility(R.id.artist, if (state.artist.isEmpty()) View.GONE else View.VISIBLE)
            setImageViewResource(R.id.play, if (state.playing) R.drawable.ic_w_pause else R.drawable.ic_w_play)
            setContentDescription(R.id.play, if (state.playing) "Pause" else "Play")
            setViewVisibility(R.id.previous, if (state.live) View.GONE else View.VISIBLE)
            setImageViewResource(R.id.previous, if (state.long) R.drawable.ic_w_back10 else R.drawable.ic_w_previous)
            setImageViewResource(R.id.next, if (state.long) R.drawable.ic_w_forward30 else R.drawable.ic_w_next)
            setContentDescription(R.id.previous, if (state.long) "Back 10 seconds" else "Previous")
            setContentDescription(R.id.next, if (state.long) "Forward 30 seconds" else "Next")
            setOnClickPendingIntent(R.id.root, open(context))
            setOnClickPendingIntent(R.id.play, key(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
            setOnClickPendingIntent(R.id.previous, button(context, if (state.long) WidgetButtons.BACK else WidgetButtons.PREVIOUS))
            setOnClickPendingIntent(R.id.next, button(context, if (state.long) WidgetButtons.FORWARD else WidgetButtons.NEXT))
        }

        private fun open(context: Context) = PendingIntent.getActivity(
            context, 1, Intent(context, MainActivity::class.java).setAction(MainActivity.OPEN_PLAYER)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE,
        )

        private fun button(context: Context, action: String) = PendingIntent.getBroadcast(
            context, 0, Intent(context, WidgetButtons::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE,
        )

        /** Same path as a headset button, which also wakes the player when the app isn't running. */
        private fun key(context: Context, code: Int) = PendingIntent.getBroadcast(
            context, code,
            Intent(Intent.ACTION_MEDIA_BUTTON).setComponent(ComponentName(context, MediaButtonReceiver::class.java))
                .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, code)),
            PendingIntent.FLAG_IMMUTABLE,
        )

        private suspend fun load(context: Context, source: String): Bitmap? {
            val request = ImageRequest.Builder(context).data(source).size(DISC).allowHardware(false).build()
            return (context.imageLoader.execute(request) as? SuccessResult)?.image?.toBitmap()
        }

        private const val DISC = 360
        private const val WIDE = 230f

        private fun disc(art: Bitmap?, state: State): Bitmap {
            val size = DISC.toFloat()
            val bitmap = Bitmap.createBitmap(DISC, DISC, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val c = size / 2
            paint.color = 0xFF1B1C24.toInt()
            canvas.drawCircle(c, c, c, paint)

            val inner = size * 0.375f
            if (art != null) {
                val scale = inner * 2 / minOf(art.width, art.height)
                paint.shader = BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    setLocalMatrix(Matrix().apply { setScale(scale, scale); postTranslate(c - art.width * scale / 2, c - art.height * scale / 2) })
                }
            } else {
                paint.shader = LinearGradient(0f, 0f, size, size, 0xFF39406B.toInt(), 0xFF14151D.toInt(), Shader.TileMode.CLAMP)
            }
            canvas.drawCircle(c, c, inner, paint)
            paint.shader = null

            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            val r = size * 0.4375f
            val ring = RectF(c - r, c - r, c + r, c + r)
            paint.strokeWidth = 2f
            paint.color = 0x40AEB8FF
            canvas.drawCircle(c, c, r, paint)
            paint.strokeWidth = 6f
            paint.color = 0xFF8FC1FF.toInt()
            if (state.live) { if (state.playing) canvas.drawCircle(c, c, r, paint) }
            else if (state.progress > 0) canvas.drawArc(ring, 90f, 360f * state.progress, false, paint)
            return bitmap
        }

        private fun save(context: Context, s: State) = context.getSharedPreferences("widget", Context.MODE_PRIVATE).edit {
            putString("title", s.title); putString("artist", s.artist); putString("art", s.art)
            putFloat("progress", s.progress); putBoolean("long", s.long); putBoolean("live", s.live)
        }

        private fun restore(context: Context): State = context.getSharedPreferences("widget", Context.MODE_PRIVATE).run {
            State(
                getString("title", null).orEmpty(), getString("artist", null).orEmpty(), getString("art", null), false,
                getFloat("progress", 0f), getBoolean("long", false), getBoolean("live", false),
            )
        }
    }
}
