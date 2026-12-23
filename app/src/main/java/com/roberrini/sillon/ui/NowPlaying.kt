package com.roberrini.sillon.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.roberrini.sillon.net.OnAir
import com.roberrini.sillon.net.TracklistEntry
import com.roberrini.sillon.playback.Playing
import com.roberrini.sillon.playback.QueueEntry
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

@Composable
fun NowPlaying(model: AppModel, playing: Playing, list: LazyListState, glow: Color, onClose: () -> Unit) {
    val player = model.player
    val liked by model.currentLiked.collectAsStateNow()
    val tracklist by model.tracklist.collectAsStateNow()
    val problem by model.problem.collectAsStateNow()
    val output by model.outputs.current.collectAsStateNow()
    val onAir by model.onAir.collectAsStateNow()
    val song by model.currentSong.collectAsStateNow()
    val downloading by model.downloads.collectAsStateNow()
    val sky by animateColorAsState(glow, tween(900), label = "sky")

    var position by remember { mutableLongStateOf(0L) }
    LaunchedEffect(playing.mediaId, playing.isPlaying) {
        while (true) {
            position = player.position
            delay(if (playing.isPlaying) 200 else 600)
        }
    }

    // Dragging reorders a local copy. The player only hears about the final place.
    var queue by remember(playing.queue) { mutableStateOf(playing.queue) }
    val headers = remember { "header" }
    val reorder = rememberReorderableLazyListState(list) { from, to ->
        val a = queue.indexOfFirst { it.key == from.key }
        val b = queue.indexOfFirst { it.key == to.key }
        if (a >= 0 && b >= 0) queue = queue.toMutableList().apply { add(b, removeAt(a)) }
    }

    val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyColumn(
        Modifier.fillMaxSize().nightSky(sky).background(Color.Transparent), state = list,
        contentPadding = PaddingValues(top = status, bottom = nav + 24.dp),
    ) {
        item(key = headers) {
            Column {
                Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(52.dp)) {
                    IconTap(Ic.Down, "Close player", Modifier.align(Alignment.CenterStart), onClick = onClose)
                    Box(Modifier.align(Alignment.TopCenter).padding(top = 10.dp).size(36.dp, 4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.3f)))
                    if (!playing.live) IconTap(Ic.More, "More", Modifier.align(Alignment.CenterEnd)) { model.openCurrentMenu() }
                }
                Row(Modifier.fillMaxWidth().padding(start = PAGE, end = 12.dp, top = 22.dp), verticalAlignment = Alignment.Bottom) {
                    AnimatedContent(
                        playing.title to playing.artist, Modifier.weight(1f), label = "title",
                        transitionSpec = { (fadeIn(tween(300, 80)) + slideInVertically(tween(300, 80)) { it / 6 }) togetherWith fadeOut(tween(120)) },
                    ) { (title, artist) ->
                        Column {
                            // Long titles, which radio shows have, get smaller type instead of being cut.
                            Text(
                                title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                style = if (title.length > 22) MaterialTheme.typography.headlineMedium.copy(fontSize = 26.sp, lineHeight = 31.sp) else MaterialTheme.typography.displaySmall,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(artist, style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.82f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    HeartButton(liked, size = 27.dp) { model.toggleCurrentLike() }
                }
            }
        }

        item(key = "disc") {
            Disc(
                playing = playing, position = position, tracklist = tracklist,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 30.dp),
                nextArt = playing.queue.firstOrNull(), onSeek = { player.seekTo(it); position = it },
                onNext = player::next, onPrevious = player::previous,
            )
        }

        item(key = "controls") {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Controls(model, playing)
                AnimatedVisibility(problem != null) {
                    Text(
                        problem.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = Ink.Rose, textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 40.dp).padding(top = 14.dp),
                    )
                }
                Row(Modifier.padding(top = 14.dp)) {
                    val away = output?.away == true
                    Chip(output?.name ?: "This phone", output?.icon ?: Ic.Phone, if (away) Ink.Ice else Ink.Soft, "Choose where to play") { model.sheet = Sheet.Outputs }
                    val s = song
                    if (s != null && s.id == playing.trackId && !s.onPhone && !s.track.pending) {
                        val done = downloading[s.id]
                        Chip(if (done == null) "Download" else if (done >= 1f) "Saving" else "${(done * 100).toInt()}%", Ic.Download, if (done == null) Ink.Soft else Ink.Ice, if (done == null) "Download" else "Stop the download") {
                            if (done == null) model.download(listOf(s)) else model.app.downloads.cancel(s.id)
                        }
                    }
                }
            }
        }

        val show = onAir.firstOrNull { it.stationId == playing.stationId }
        if (show != null) onAirDetails(show)

        if (tracklist.isNotEmpty()) {
            item(key = "tracklist") { SectionTitle("Tracklist") }
            itemsIndexed(tracklist, key = { i, _ -> "tl$i" }) { i, entry ->
                val now = i == currentEntry(tracklist, position)
                TracklistRow(entry, now, onSeek = { entry.offsetMs?.let(player::seekTo) }, onArtist = { model.toArtist(entry.artist, entry.title) }, onSave = { model.library.likeNamed(entry.title, entry.artist) })
            }
        }

        if (queue.isNotEmpty()) {
            item(key = "next") { SectionTitle(if (playing.live) "Other stations" else "Next Songs") }
            itemsIndexed(queue, key = { _, e -> e.key }) { _, entry ->
                ReorderableItem(reorder, key = entry.key) {
                    QueueRow(
                        entry, onPlay = { player.jumpTo(entry.index) }, onRemove = { player.remove(entry.index) }.takeIf { !playing.live },
                        handle = if (playing.shuffle || playing.live) null else Modifier.draggableHandle(onDragStopped = {
                            val target = queue.indexOfFirst { it.key == entry.key }
                            // The list starts right after the playing song, so its first place is index + 1.
                            if (target >= 0) player.move(entry.index, playing.index + 1 + target)
                        }),
                    )
                }
            }
        }
    }
}

/** The same song can be queued twice, so its place is part of its key. */
private val QueueEntry.key get() = "$mediaId@$index"

private fun currentEntry(list: List<TracklistEntry>, position: Long) = list.indexOfLast { it.offsetMs != null && it.offsetMs <= position }

private fun androidx.compose.foundation.lazy.LazyListScope.onAirDetails(show: OnAir) {
    val time = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
    item(key = "about") {
        Column(Modifier.padding(horizontal = PAGE).padding(top = 14.dp)) {
            if (show.description.isNotEmpty()) {
                Text(show.description, style = MaterialTheme.typography.bodyMedium, color = Ink.Soft, maxLines = 5, overflow = TextOverflow.Ellipsis)
            }
        }
        SectionTitle("Later on NTS ${show.channel}")
    }
    itemsIndexed(show.next, key = { i, _ -> "later$i" }) { _, next ->
        Row(Modifier.fillMaxWidth().padding(horizontal = PAGE, vertical = 9.dp)) {
            Text(time.format(next.start), style = MaterialTheme.typography.bodyMedium, color = Ink.Faint, modifier = Modifier.width(56.dp))
            Text(next.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Controls(model: AppModel, playing: Playing) {
    val player = model.player
    Row(Modifier.fillMaxWidth().padding(horizontal = 26.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        if (playing.live) {
            Spacer(Modifier.weight(1f))
        } else {
            IconTap(Ic.Shuffle, "Shuffle", tint = if (playing.shuffle) Ink.Ice else Ink.Text) { player.toggleShuffle() }
            if (playing.isLong) IconTap(Ic.Back10, "Back 10 seconds", Modifier.size(56.dp), size = 32.dp) { player.back() }
            else IconTap(Ic.Previous, "Previous", Modifier.size(56.dp), size = 28.dp) { player.previousOrRestart() }
        }
        PlayDisc(if (playing.isPlaying || playing.buffering) Ic.Pause else Ic.Play, if (playing.isPlaying) "Pause" else "Play", 76.dp) { player.toggle() }
        if (playing.live) {
            Spacer(Modifier.weight(1f))
        } else {
            if (playing.isLong) IconTap(Ic.Forward30, "Forward 30 seconds", Modifier.size(56.dp), size = 32.dp) { player.forward() }
            else IconTap(Ic.Next, "Next", Modifier.size(56.dp), size = 28.dp) { player.next() }
            IconTap(
                if (playing.repeat == Player.REPEAT_MODE_ONE) Ic.RepeatOne else Ic.Repeat, "Repeat",
                tint = if (playing.repeat == Player.REPEAT_MODE_OFF) Ink.Text else Ink.Ice,
            ) { player.cycleRepeat() }
        }
    }
}

@Composable
private fun QueueRow(entry: QueueEntry, onPlay: () -> Unit, onRemove: (() -> Unit)?, handle: Modifier?) {
    MediaRow(entry.title, entry.artist, entry.art?.removePrefix("file://"), onClick = onPlay) {
        if (entry.durationMs > 0) Text(clock(entry.durationMs), style = MaterialTheme.typography.bodySmall, color = Ink.Soft)
        if (onRemove != null) IconTap(Ic.Close, "Remove from queue", Modifier.size(40.dp), tint = Ink.Faint, size = 18.dp, onClick = onRemove)
        if (handle != null) Icon(Ic.Drag, "Move", handle.size(40.dp).padding(10.dp), tint = Ink.Faint)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TracklistRow(entry: TracklistEntry, now: Boolean, onSeek: () -> Unit, onArtist: () -> Unit, onSave: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().combinedClickable(
            onClickLabel = "Jump here".takeIf { entry.offsetMs != null }, onLongClickLabel = "Go to artist", onLongClick = onArtist, onClick = onSeek,
        ).padding(start = PAGE, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            entry.offsetMs?.let(::clock) ?: "–", style = MaterialTheme.typography.bodySmall, color = if (now) Ink.Ice else Ink.Faint,
            modifier = Modifier.width(58.dp),
        )
        Column(Modifier.weight(1f).padding(vertical = 9.dp)) {
            Text(entry.title, style = MaterialTheme.typography.titleMedium, color = if (now) Ink.Ice else Ink.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(entry.artist, style = MaterialTheme.typography.bodySmall, color = Ink.Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (!entry.title.startsWith("Unknown", ignoreCase = true)) IconTap(Ic.Heart, "Save this song", tint = Ink.Soft, size = 20.dp, onClick = onSave)
    }
}

private const val RING = 0.875f
private const val ART = 0.75f
private const val GAP = 13f

/**
 * The disc. Drag around its rim to move through the song, swipe across the picture to change song.
 * Time runs clockwise from the bottom, where the clock sits.
 */
@Composable
private fun Chip(text: String, icon: ImageVector, tint: Color, label: String, onClick: () -> Unit) {
    Row(
        Modifier.clip(CircleShape).clickable(onClickLabel = label, onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = tint)
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = tint)
    }
}

@Composable
private fun Disc(
    playing: Playing, position: Long, tracklist: List<TracklistEntry>, nextArt: QueueEntry?,
    modifier: Modifier, onSeek: (Long) -> Unit, onNext: () -> Unit, onPrevious: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val duration = playing.durationMs
    val canSeek = !playing.live && duration > 0
    var scrub by remember(playing.mediaId) { mutableStateOf<Float?>(null) }
    var remaining by remember { mutableStateOf(false) }
    val slide = remember { Animatable(0f) }
    val current by rememberUpdatedState(playing)

    // The swipe leaves the picture off to the side. Bring it back once the new song's picture is in its place.
    LaunchedEffect(playing.mediaId, playing.art) { slide.snapTo(0f) }

    val fraction = scrub ?: if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val smooth by animateFloatAsState(fraction, if (scrub != null) spring(stiffness = 4000f) else tween(220, easing = LinearEasing), label = "progress")
    val scrubbing by animateFloatAsState(if (scrub != null) 1f else 0f, label = "scrub")
    val pulse = rememberInfiniteTransition(label = "live")
    val breath by pulse.animateFloat(0.35f, 1f, infiniteRepeatable(tween(1800), RepeatMode.Reverse), label = "breath")
    val spin by pulse.animateFloat(0f, 360f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "spin")

    BoxWithConstraints(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        val side = constraints.maxWidth.toFloat()
        val radius = side / 2
        Box(
            Modifier.fillMaxSize()
                .semantics {
                    contentDescription = "Position"
                    if (canSeek) {
                        progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                        setProgress { onSeek((it * duration).toLong()); true }
                    }
                }
                .pointerInput(playing.mediaId, canSeek, duration) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val from = down.position - Offset(radius, radius)
                        val distance = hypot(from.x, from.y) / radius
                        val onRim = distance in 0.76f..1.04f
                        var over = Offset.Zero
                        val start = awaitTouchSlopOrCancellation(down.id) { change, slop ->
                            // Along the rim is a scrub and sideways is a swipe. Up and down is left to the page.
                            val tangent = abs(from.x * slop.y - from.y * slop.x)
                            val radial = abs(from.x * slop.x + from.y * slop.y)
                            val mine = if (onRim && canSeek) tangent > radial else abs(slop.x) > abs(slop.y) * 1.2f
                            if (mine) { over = slop; change.consume() }
                        } ?: return@awaitEachGesture

                        if (onRim && canSeek) {
                            haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                            var last = fractionAt(start.position, radius)
                            scrub = last
                            drag(start.id) { change ->
                                val f = fractionAt(change.position, radius)
                                // Crossing the gap at the bottom must not jump from the end to the start.
                                if (abs(f - last) < 0.5f) {
                                    if ((f * 60).toInt() != (last * 60).toInt()) haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                                    last = f
                                    scrub = f
                                }
                                change.consume()
                            }
                            onSeek((last * duration).toLong())
                            scrub = null
                        } else {
                            var x = over.x
                            drag(start.id) { change ->
                                x += change.positionChange().x
                                val end = x < 0 && !current.hasNext
                                scope.launch { slide.snapTo(if (end) x * 0.25f else x) }
                                change.consume()
                            }
                            val width = side * ART
                            when {
                                x < -width * 0.22f && current.hasNext -> scope.launch {
                                    haptics.performHapticFeedback(HapticFeedbackType.GestureEnd)
                                    try { slide.animateTo(-width, tween(190)) } finally { onNext() }
                                }
                                x > width * 0.22f -> scope.launch {
                                    haptics.performHapticFeedback(HapticFeedbackType.GestureEnd)
                                    try { slide.animateTo(width, tween(190)) } finally { onPrevious() }
                                    // On the first song this only restarts it, so nothing else would bring the picture back.
                                    delay(350)
                                    if (slide.value != 0f) slide.animateTo(0f)
                                }
                                else -> scope.launch { slide.animateTo(0f, spring(dampingRatio = 0.7f)) }
                            }
                        }
                    }
                }
                .drawBehind {
                    drawCircle(Brush.verticalGradient(listOf(Color(0xFF262836), Color(0xFF17181F), Color(0xFF20222D))))
                    drawCircle(Color.White.copy(alpha = 0.05f), style = Stroke(1.dp.toPx()))
                    val r = radius * RING
                    val box = Size(r * 2, r * 2)
                    val at = Offset(center.x - r, center.y - r)
                    val sweep = 360f - 2 * GAP
                    drawArc(Color(0xFF8E94D8).copy(alpha = 0.38f), 90f + GAP, sweep, false, at, box, style = Stroke(1.2.dp.toPx(), cap = StrokeCap.Round))
                    val ice = Brush.sweepGradient(listOf(Ink.Ice, Color(0xFF6FA8FF), Ink.IcePale, Ink.Ice), center)
                    val bold = Stroke((2.6f + 2.4f * scrubbing).dp.toPx(), cap = StrokeCap.Round)
                    when {
                        playing.buffering -> drawArc(ice, spin, 40f, false, at, box, style = bold)
                        playing.live -> if (playing.isPlaying) drawArc(ice, 90f + GAP, sweep, false, at, box, alpha = breath, style = bold)
                        else -> {
                            if (smooth > 0.001f) drawArc(ice, 90f + GAP, sweep * smooth, false, at, box, style = bold)
                            if (scrubbing > 0) {
                                val a = (90f + GAP + sweep * smooth) * PI.toFloat() / 180f
                                drawCircle(Color.White, 7.dp.toPx() * scrubbing, center + Offset(cos(a), sin(a)) * r)
                            }
                        }
                    }
                },
        )

        // The picture, with its neighbour following behind while you swipe.
        Box(Modifier.fillMaxSize(ART).clip(CircleShape).background(Color.Black)) {
            val width = side * ART
            Cover(playing.art?.removePrefix("file://"), playing.title, Modifier.fillMaxSize().graphicsLayer { translationX = slide.value }, CircleShape, if (playing.live) Ic.Radio else Ic.Note)
            if (nextArt != null) {
                Cover(nextArt.art?.removePrefix("file://"), nextArt.title, Modifier.fillMaxSize().graphicsLayer { translationX = slide.value + width; alpha = if (slide.value < 0) 1f else 0f }, CircleShape)
            }
            if (scrubbing > 0) {
                Column(
                    Modifier.fillMaxSize().graphicsLayer { alpha = scrubbing }.background(Color.Black.copy(alpha = 0.62f)).padding(24.dp),
                    Arrangement.Center, Alignment.CenterHorizontally,
                ) {
                    val target = ((scrub ?: fraction) * duration).toLong()
                    Text(clock(target), style = TextStyle(fontWeight = FontWeight.Light, fontSize = 44.sp, fontFeatureSettings = "tnum"))
                    tracklist.getOrNull(currentEntry(tracklist, target))?.let {
                        Text(it.title, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(it.artist, style = MaterialTheme.typography.bodySmall, color = Ink.Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        Text(
            when {
                playing.live -> "LIVE"
                remaining && duration > 0 -> "-" + clock(duration - (fraction * duration).toLong())
                else -> clock(if (duration > 0) (fraction * duration).toLong() else position)
            },
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum", fontSize = if (playing.live) 11.sp else 13.sp),
            modifier = Modifier.align(Alignment.BottomCenter).graphicsLayer { translationY = -radius * (1 - RING) + size.height / 2 }
                .clip(RoundedCornerShape(8.dp)).clickable(enabled = !playing.live, onClickLabel = "Show time left") { remaining = !remaining }
                .padding(horizontal = 6.dp, vertical = 4.dp),
        )
    }
}

/** Where a touch falls on the rim, from 0 at the bottom, clockwise, to 1. */
private fun fractionAt(p: Offset, radius: Float): Float {
    val degrees = Math.toDegrees(atan2((p.y - radius).toDouble(), (p.x - radius).toDouble())).toFloat()
    val fromBottom = (degrees - 90f + 360f) % 360f
    return ((fromBottom - GAP) / (360f - 2 * GAP)).coerceIn(0f, 1f)
}
