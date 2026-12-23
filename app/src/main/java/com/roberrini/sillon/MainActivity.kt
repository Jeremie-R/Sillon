package com.roberrini.sillon

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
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
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import androidx.palette.graphics.Palette
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.roberrini.sillon.library.FileRequest
import com.roberrini.sillon.playback.Playing
import com.roberrini.sillon.ui.AlbumPage
import com.roberrini.sillon.ui.AppModel
import com.roberrini.sillon.ui.ArtistPage
import com.roberrini.sillon.ui.Cover
import com.roberrini.sillon.ui.DiscoverScreen
import com.roberrini.sillon.ui.Ic
import com.roberrini.sillon.ui.Ink
import com.roberrini.sillon.ui.IconTap
import com.roberrini.sillon.ui.LibraryScreen
import com.roberrini.sillon.ui.LikedPage
import com.roberrini.sillon.ui.NightSky
import com.roberrini.sillon.ui.NowPlaying
import com.roberrini.sillon.ui.NtsPage
import com.roberrini.sillon.ui.OnlineAlbumPage
import com.roberrini.sillon.ui.Page
import com.roberrini.sillon.ui.PlaylistPage
import com.roberrini.sillon.ui.RadioScreen
import com.roberrini.sillon.ui.ReorderPage
import com.roberrini.sillon.ui.ScreenshotsPage
import com.roberrini.sillon.ui.SettingsPage
import com.roberrini.sillon.ui.Sheets
import com.roberrini.sillon.ui.ShowPage
import com.roberrini.sillon.ui.SillonTheme
import com.roberrini.sillon.ui.TidyPage
import com.roberrini.sillon.ui.collectAsStateNow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {
    private val model: AppModel by viewModels()
    private var request: FileRequest? = null

    private val confirm = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val asked = request
        request = null
        if (result.resultCode == RESULT_OK && asked != null) model.app.scope.launch { asked.onAllowed() }
    }
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { model.library.rescan() }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        super.onCreate(savedInstanceState)
        setContent { SillonTheme { Root(model) } }
        if (savedInstanceState == null) {
            permissions.launch(arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.POST_NOTIFICATIONS))
            handle(intent)
        }
        lifecycleScope.launch {
            model.library.fileRequests.collect {
                request = it
                confirm.launch(IntentSenderRequest.Builder(it.intent.intentSender).build())
            }
        }
    }

    override fun onStart() {
        super.onStart()
        model.onForeground()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        when (intent.action) {
            OPEN_PLAYER -> model.playerOpen = true
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let { receive(intent, it) }
            Intent.ACTION_SEND -> {
                val file = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                if (file != null) receive(intent, listOf(file))
                else intent.getStringExtra(Intent.EXTRA_TEXT)?.let(model::receive)
            }
        }
    }

    private fun receive(intent: Intent, files: List<Uri>) =
        if (intent.type.orEmpty().startsWith("image/")) model.open(Page.Screenshots(files)) else model.library.importFiles(files)

    companion object {
        const val OPEN_PLAYER = "com.roberrini.sillon.OPEN_PLAYER"
    }
}

@Composable
private fun Root(model: AppModel) = CompositionLocalProvider(LocalContentColor provides Ink.Text) {
    val playing by model.playing.collectAsStateNow()
    val glow = rememberGlow(playing.art)
    val holder = rememberSaveableStateHolder()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = constraints.maxHeight.toFloat()
        // 0 is the open player, [height] is hidden below the screen.
        val offset = remember { Animatable(height) }
        val scope = rememberCoroutineScope()
        LaunchedEffect(model.playerOpen, playing.active) {
            offset.animateTo(if (model.playerOpen && playing.active) 0f else height, spring(dampingRatio = 0.92f, stiffness = 380f))
        }
        val settle: (Float) -> Unit = { velocity ->
            val open = if (kotlin.math.abs(velocity) > 900f) velocity < 0 else offset.value < height * 0.5f
            if (open == model.playerOpen) scope.launch { offset.animateTo(if (open) 0f else height, spring(0.92f, 380f)) } else if (open) model.playerOpen = true else model.closePlayer()
        }

        NightSky(strength = 0.8f)
        AnimatedContent(
            model.pages.lastOrNull(), Modifier.fillMaxSize().statusBarsPadding(), label = "page",
            transitionSpec = {
                val forward = targetState != null && (initialState == null || targetState in model.pages && initialState in model.pages)
                val d = if (forward) 1 else -1
                (slideInHorizontally { d * it / 10 } + fadeIn()) togetherWith (slideOutHorizontally { -d * it / 10 } + fadeOut())
            },
        ) { page ->
            val back = model::back
            holder.SaveableStateProvider(page?.toString() ?: "tab${model.tab}") {
                when (page) {
                    null -> when (model.tab) {
                        AppModel.DISCOVER -> DiscoverScreen(model)
                        AppModel.LIBRARY -> LibraryScreen(model)
                        else -> RadioScreen(model)
                    }
                    is Page.AlbumPage -> AlbumPage(model, page.id, back)
                    is Page.PlaylistPage -> PlaylistPage(model, page.id, back)
                    is Page.ArtistPage -> ArtistPage(model, page, back)
                    is Page.ShowPage -> ShowPage(model, page.alias, page.name, back)
                    is Page.Reorder -> ReorderPage(model, page.albums, back)
                    is Page.OnlineAlbum -> OnlineAlbumPage(model, page.id, back)
                    Page.Liked -> LikedPage(model, back)
                    Page.Settings -> SettingsPage(model, back)
                    Page.Tidy -> TidyPage(model, back)
                    Page.Nts -> NtsPage(model, back)
                    is Page.Screenshots -> ScreenshotsPage(model, page.pictures, back)
                }
            }
        }
        BackHandler(model.pages.isNotEmpty() && !model.playerOpen) { model.back() }

        if (model.pages.lastOrNull().let { it != Page.Nts && it !is Page.Screenshots }) {
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(0f to Color.Transparent, 0.28f to Color(0xF20A0B13), 1f to Color(0xFF12141F)))
                    .navigationBarsPadding().padding(top = 28.dp),
            ) {
                AnimatedVisibility(playing.active, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
                    MiniPlayer(model, playing, onDrag = { scope.launch { offset.snapTo((offset.value + it).coerceIn(0f, height)) } }, onDragEnd = settle)
                }
                TabBar(model)
            }
        }

        if (playing.active) {
            BackHandler(model.playerOpen) { model.closePlayer() }
            val list = rememberLazyListState()
            val pull = remember(height) {
                object : NestedScrollConnection {
                    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                        if (offset.value <= 0f || available.y >= 0) return Offset.Zero
                        val used = maxOf(-offset.value, available.y)
                        scope.launch { offset.snapTo(offset.value + used) }
                        return Offset(0f, used)
                    }

                    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                        if (available.y <= 0 || source != NestedScrollSource.UserInput) return Offset.Zero
                        scope.launch { offset.snapTo((offset.value + available.y).coerceIn(0f, height)) }
                        return available
                    }

                    override suspend fun onPreFling(available: Velocity): Velocity {
                        if (offset.value <= 0f) return Velocity.Zero
                        settle(available.y)
                        return available
                    }
                }
            }
            val shown by remember { androidx.compose.runtime.derivedStateOf { offset.value < height - 1f } }
            LaunchedEffect(shown) { if (!shown && model.fromPlayer !in model.pages) list.scrollToItem(0) }
            if (shown) {
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        translationY = offset.value
                        val r = (28.dp.toPx() * (offset.value / 200f)).coerceIn(0f, 28.dp.toPx())
                        shape = RoundedCornerShape(topStart = r, topEnd = r)
                        clip = r > 0
                    }.nestedScroll(pull),
                ) {
                    NowPlaying(model, playing, list, glow) { model.closePlayer() }
                    // Keeps the clock readable once the list has moved up under it.
                    val scrolled by remember { androidx.compose.runtime.derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 40 } }
                    val shade by animateFloatAsState(if (scrolled) 1f else 0f, label = "shade")
                    Box(
                        Modifier.fillMaxWidth().height(WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 24.dp).graphicsLayer { alpha = shade }
                            .background(Brush.verticalGradient(0.55f to Color(0xF2050609), 1f to Color.Transparent)),
                    )
                }
            }
        }

        Sheets(model)
        Messages(model, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun Messages(model: AppModel, modifier: Modifier) {
    var text by remember { mutableStateOf<String?>(null) }
    var last by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        model.library.messages.collectLatest {
            last = it
            text = it
            delay(3200)
            text = null
        }
    }
    AnimatedVisibility(text != null, modifier.navigationBarsPadding().padding(bottom = 156.dp, start = 24.dp, end = 24.dp), fadeIn() + slideInVertically { it / 2 }, fadeOut()) {
        Text(
            last, style = MaterialTheme.typography.bodyMedium, color = Color.Black,
            modifier = Modifier.clip(RoundedCornerShape(22.dp)).background(Color.White).padding(horizontal = 18.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun TabBar(model: AppModel) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 28.dp).height(64.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        listOf("Discover" to Ic.Compass, "Library" to Ic.Library, "Radio" to Ic.Radio).forEachIndexed { i, (name, icon) ->
            val on = model.tab == i && model.pages.isEmpty()
            val tint = if (on) Ink.Text else Ink.Faint
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).clickable {
                    if (on && i == AppModel.DISCOVER) model.discoverTaps++
                    model.pages.clear()
                    model.tab = i
                }.padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(icon, null, Modifier.size(24.dp), tint = tint)
                Text(name, style = MaterialTheme.typography.labelSmall, color = tint, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

/** A small version of the disc. Swipe it sideways to change song, up to open the player. */
@Composable
private fun MiniPlayer(model: AppModel, playing: Playing, onDrag: (Float) -> Unit, onDragEnd: (Float) -> Unit) {
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playing.mediaId, playing.isPlaying, playing.durationMs) {
        while (true) {
            progress = if (playing.live) 1f else if (playing.durationMs > 0) (model.player.position.toFloat() / playing.durationMs).coerceIn(0f, 1f) else 0f
            delay(500)
        }
    }
    val slide = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val now by rememberUpdatedState(playing)
    LaunchedEffect(playing.mediaId) { slide.snapTo(0f) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(26.dp)).background(Color(0xFF1C1E2B))
            .draggable(rememberDraggableState(onDrag), Orientation.Vertical, onDragStopped = { onDragEnd(it) })
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        scope.launch {
                            val x = slide.value
                            val far = size.width * 0.18f
                            when {
                                x < -far && now.hasNext -> { slide.animateTo(-size.width / 2f); model.player.next() }
                                x > far -> { slide.animateTo(size.width / 2f); model.player.previous() }
                            }
                            delay(if (kotlin.math.abs(x) > far) 250 else 0)
                            if (slide.value != 0f) slide.animateTo(0f)
                        }
                    },
                    onDragCancel = { scope.launch { slide.animateTo(0f) } },
                ) { change, dx ->
                    change.consume()
                    scope.launch { slide.snapTo(slide.value + dx) }
                }
            }
            .clickable(onClickLabel = "Open player") { model.playerOpen = true }.padding(start = 9.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(50.dp).drawBehind {
                val w = 2.dp.toPx()
                val box = Size(size.width - w, size.height - w)
                val at = Offset(w / 2, w / 2)
                drawArc(Color.White.copy(alpha = 0.12f), 0f, 360f, false, at, box, style = Stroke(w))
                drawArc(Ink.Ice, 90f, 360f * progress, false, at, box, style = Stroke(w, cap = StrokeCap.Round))
            },
            Alignment.Center,
        ) { Cover(playing.art?.removePrefix("file://"), playing.title, Modifier.size(40.dp), CircleShape, if (playing.live) Ic.Radio else Ic.Note) }
        Column(
            Modifier.weight(1f).padding(horizontal = 13.dp).graphicsLayer {
                translationX = slide.value
                alpha = 1f - (kotlin.math.abs(slide.value) / (size.width * 0.8f)).coerceIn(0f, 1f)
            },
        ) {
            Text(playing.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(playing.artist, style = MaterialTheme.typography.bodySmall, color = Ink.Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconTap(if (playing.isPlaying || playing.buffering) Ic.Pause else Ic.Play, if (playing.isPlaying) "Pause" else "Play", size = 28.dp) { model.player.toggle() }
    }
}

/** The room's light takes a little of the cover's colour, but stays as deep as in the design. */
@Composable
private fun rememberGlow(art: String?): Color {
    val context = LocalContext.current
    var glow by remember { mutableStateOf(Ink.Indigo) }
    LaunchedEffect(art) {
        val source = art ?: run { glow = Ink.Indigo; return@LaunchedEffect }
        val request = ImageRequest.Builder(context).data(if (source.startsWith("file://")) File(source.removePrefix("file://")) else source).size(96).allowHardware(false).build()
        val bitmap: Bitmap = (context.imageLoader.execute(request) as? SuccessResult)?.image?.toBitmap() ?: return@LaunchedEffect
        val swatch = Palette.from(bitmap).generate().run { vibrantSwatch ?: lightVibrantSwatch ?: mutedSwatch } ?: return@LaunchedEffect
        val hsl = swatch.hsl
        // Pale and grey covers get the house indigo. Mixing the two colours instead would turn orange covers grey.
        glow = if (hsl[1] < 0.22f) Ink.Indigo else Color.hsl(hsl[0], hsl[1].coerceIn(0.34f, 0.56f), 0.29f)
    }
    return glow
}
