package com.roberrini.sillon.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.roberrini.sillon.data.Song
import com.roberrini.sillon.library.Shows
import java.io.File
import java.util.Locale

val PAGE = 24.dp

fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
    else String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
}

/** A cover, or a quiet gradient picked from the name so missing covers still look different from each other. */
@Composable
fun Cover(source: String?, name: String, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(12.dp), icon: ImageVector = Ic.Note) {
    Box(modifier.clip(shape).background(blank(name)), contentAlignment = Alignment.Center) {
        if (source == null) {
            Icon(icon, null, Modifier.fillMaxSize(0.38f), tint = Color.White.copy(alpha = 0.4f))
        } else {
            AsyncImage(
                model = if (source.startsWith("/")) File(source) else source,
                contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
            )
        }
    }
}

private val blanks = listOf(
    0xFF2B3160 to 0xFF14151E, 0xFF264059 to 0xFF12151C, 0xFF4B3350 to 0xFF17131C, 0xFF503A40 to 0xFF181417, 0xFF2A4A50 to 0xFF11171A,
)

private fun blank(name: String): Brush {
    val (a, b) = blanks[Math.floorMod(name.hashCode(), blanks.size)]
    return Brush.linearGradient(listOf(Color(a), Color(b)))
}

/** The Liked playlist's own cover. */
@Composable
fun LikedCover(modifier: Modifier, shape: Shape) {
    Box(modifier.clip(shape).background(Brush.linearGradient(listOf(Color(0xFF6B3550), Color(0xFF241A33)))), Alignment.Center) {
        Icon(Ic.HeartFull, null, Modifier.fillMaxSize(0.42f), tint = Ink.Rose)
    }
}

@Composable
fun IconTap(icon: ImageVector, label: String, modifier: Modifier = Modifier, tint: Color = Ink.Text, size: Dp = 24.dp, onClick: () -> Unit) {
    IconButton(onClick, modifier) { Icon(icon, label, Modifier.size(size), tint = tint) }
}

@Composable
fun HeartButton(liked: Boolean, modifier: Modifier = Modifier, size: Dp = 24.dp, onClick: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val scale by animateFloatAsState(if (liked) 1f else 0.94f, spring(dampingRatio = 0.35f, stiffness = 500f), label = "heart")
    val tint by animateColorAsState(if (liked) Ink.Rose else Ink.Text, label = "heart")
    IconButton({ haptics.performHapticFeedback(HapticFeedbackType.Confirm); onClick() }, modifier) {
        Icon(if (liked) Ic.HeartFull else Ic.Heart, if (liked) "Remove from Liked" else "Like", Modifier.size(size).scale(scale), tint = tint)
    }
}

/** Page title in the thin type of the design. */
@Composable
fun PageTitle(text: String, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(start = PAGE, end = 12.dp, top = 20.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.displaySmall, modifier = Modifier.weight(1f))
        actions()
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(start = PAGE, end = 14.dp, top = 28.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        if (action != null) {
            Text(
                action, style = MaterialTheme.typography.bodyMedium, color = Ink.Soft,
                modifier = Modifier.clip(CircleShape).clickable(onClick = onAction).padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
fun Tabs(names: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = PAGE - 10.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        names.forEachIndexed { i, name ->
            val color by animateColorAsState(if (i == selected) Ink.Text else Ink.Faint, label = "tab")
            Text(
                name, color = color, style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.clip(CircleShape).clickable { onSelect(i) }.padding(horizontal = 10.dp, vertical = 12.dp),
            )
        }
    }
}

/** The white disc from the design, for the one thing you came to do. */
@Composable
fun PlayDisc(icon: ImageVector, label: String, size: Dp, modifier: Modifier = Modifier, iconSize: Dp = size * 0.42f, onClick: () -> Unit) {
    Box(
        modifier.size(size).clip(CircleShape).background(Color.White).clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, Modifier.size(iconSize), tint = Color.Black) }
}

@Composable
fun Pill(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, solid: Boolean = false, onClick: () -> Unit) {
    Row(
        modifier.height(44.dp).clip(CircleShape)
            .then(if (solid) Modifier.background(Color.White) else Modifier.border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape))
            .clickable(onClick = onClick).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        val tint = if (solid) Color.Black else Color.White
        if (icon != null) {
            Icon(icon, null, Modifier.size(18.dp), tint = tint)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, color = tint, maxLines = 1)
    }
}

/** A small round gauge. It shows a running download. */
@Composable
fun Ring(fraction: Float, modifier: Modifier = Modifier) {
    val shown by animateFloatAsState(fraction, label = "ring")
    Box(
        modifier.size(20.dp).drawBehind {
            val stroke = 2.dp.toPx()
            val box = Size(size.width - stroke, size.height - stroke)
            val at = Offset(stroke / 2, stroke / 2)
            drawArc(Ink.Line, 0f, 360f, false, at, box, style = Stroke(stroke))
            drawArc(Ink.Ice, 90f, 360f * shown.coerceAtLeast(0.04f), false, at, box, style = Stroke(stroke, cap = StrokeCap.Round))
        },
    )
}

@Composable
fun Empty(icon: ImageVector, title: String, text: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) {
    Column(modifier.fillMaxWidth().padding(horizontal = 44.dp, vertical = 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(34.dp), tint = Ink.Faint)
        Spacer(Modifier.height(18.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Ink.Soft, textAlign = TextAlign.Center)
        Spacer(Modifier.height(22.dp))
        action()
    }
}

/** One line for anything playable, so songs, episodes and online results all behave alike. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaRow(
    title: String,
    subtitle: String,
    cover: String?,
    modifier: Modifier = Modifier,
    playing: Boolean = false,
    selected: Boolean = false,
    dim: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val haptics = LocalHapticFeedback.current
    val background by animateColorAsState(if (selected) Color.White.copy(alpha = 0.1f) else Color.Transparent, label = "row")
    Row(
        modifier.fillMaxWidth().background(background)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick?.let { { haptics.performHapticFeedback(HapticFeedbackType.LongPress); it() } },
            )
            .padding(start = PAGE, end = 10.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Cover(cover, title, Modifier.size(52.dp))
            if (selected) {
                Box(Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.6f)), Alignment.Center) {
                    Icon(Ic.Check, "Selected", Modifier.size(24.dp))
                }
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(
                title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (playing) Ink.Ice else if (dim) Ink.Soft else Ink.Text,
            )
            if (subtitle.isNotEmpty()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Ink.Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing()
    }
}

fun Song.line(): String = when {
    track.pending -> "Waiting for NTS to publish it"
    // The host, and the date that the title doesn't have.
    isNamedShow && artist != Shows.NTS && track.info != null -> "$artist · ${track.info.substringBefore(" · ")}"
    track.info != null && !Shows.isDay(title) -> track.info
    else -> by.ifEmpty { "Unknown artist" }
}

/** Shows only what is missing: nothing when the song is on the phone, a download button when it isn't. */
@Composable
fun DownloadState(song: Song, progress: Float?, onDownload: () -> Unit, onCancel: () -> Unit) {
    when {
        progress != null -> IconButton(onCancel) { Ring(progress) }
        !song.onPhone && !song.track.pending -> IconTap(Ic.Download, "Download", tint = Ink.Soft, size = 21.dp, onClick = onDownload)
    }
}
