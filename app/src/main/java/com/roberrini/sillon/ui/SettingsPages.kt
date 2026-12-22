package com.roberrini.sillon.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.roberrini.sillon.BuildConfig
import com.roberrini.sillon.data.Song
import com.roberrini.sillon.library.HeardListener
import com.roberrini.sillon.library.Tidy
import com.roberrini.sillon.net.Match
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import kotlin.coroutines.resume

@Composable
private fun Setting(icon: ImageVector, title: String, text: String, state: String? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = PAGE, vertical = 15.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(24.dp), tint = Ink.Text)
        Column(Modifier.weight(1f).padding(horizontal = 18.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodySmall, color = Ink.Soft)
        }
        if (state != null) Text(state, style = MaterialTheme.typography.bodySmall, color = if (state == "On") Ink.Ice else Ink.Faint)
        else Icon(Ic.Right, null, Modifier.size(18.dp), tint = Ink.Faint)
    }
}

@Composable
fun SettingsPage(model: AppModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) model.library.importFiles(it) }
    // These change in Android's settings, so look again on the way back.
    var visits by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { visits++; onPauseOrDispose {} }
    val heard = remember(visits) { HeardListener.isOn(context) }
    val manage = remember(visits) { MediaStore.canManageMedia(context) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = BOTTOM)) {
        BackBar(onBack)
        Text("Settings", style = MaterialTheme.typography.displaySmall, modifier = Modifier.padding(horizontal = PAGE).padding(bottom = 14.dp))
        Setting(Ic.Plus, "Add files", "Copy audio files into your library") { files.launch(arrayOf("audio/*")) }
        Setting(Ic.Sparkle, "Tidy up", "Fix messy names and missing covers") { model.open(Page.Tidy) }
        Setting(Ic.Radio, "Bring in your NTS list", "Sign in on NTS and copy your saved episodes here") { model.open(Page.NtsImport) }
        Setting(Ic.Ear, "Songs heard around you", "Collect what the Pixel's Now Playing recognises", if (heard) "On" else "Off") { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        Setting(Ic.Edit, "Edit without asking", "Skip Android's confirmation when you change or delete files", if (manage) "On" else "Off") {
            context.startActivity(Intent(Settings.ACTION_REQUEST_MANAGE_MEDIA, Uri.parse("package:${context.packageName}")))
        }
        Text("Sillon ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall, color = Ink.Faint, modifier = Modifier.padding(horizontal = PAGE, vertical = 24.dp))
    }
}

@Composable
fun HeardSetup() {
    val context = LocalContext.current
    Column(Modifier.padding(horizontal = PAGE, vertical = 12.dp).clip(RoundedCornerShape(22.dp)).background(Color.White.copy(alpha = 0.06f)).padding(20.dp)) {
        Text("Songs heard around you", style = MaterialTheme.typography.titleLarge)
        Text(
            "Your Pixel's Now Playing doesn't share its history, but it does post a notification for each song. Let Sillon read those and new songs will collect here.\n\n" +
                "Now Playing also needs its own notifications on. For songs it already saved, share them from Now Playing to Sillon.",
            style = MaterialTheme.typography.bodyMedium, color = Ink.Soft, modifier = Modifier.padding(top = 8.dp, bottom = 18.dp),
        )
        Pill("Turn on", solid = true) { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
    }
}

/** Suggests a proper name, album and cover for songs that lack one. Nothing changes until you say so. */
@Composable
fun TidyPage(model: AppModel, onBack: () -> Unit) {
    val songs by model.songs.collectAsStateNow()
    val found = remember { mutableStateListOf<Pair<Song, Match>>() }
    var checked by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(-1) }
    LaunchedEffect(songs != null) {
        val messy = songs.orEmpty().filter(Tidy::isMessy)
        if (songs == null || total >= 0) return@LaunchedEffect
        total = messy.size
        for (song in messy) {
            Tidy.suggest(song)?.let { found += song to it }
            checked++
            // Apple's catalogue allows about 20 searches a minute.
            if (messy.size > 15) delay(2800)
        }
    }
    val apply: (Pair<Song, Match>) -> Unit = { (song, m) -> model.library.editSong(song.id, m.title, m.artist, song.albumTitle ?: m.album, song.cover ?: m.art) }

    Column {
        BackBar(onBack, "Tidy up") { if (found.size > 1) Pill("Fix all", Modifier.padding(end = 8.dp)) { found.toList().forEach(apply); found.clear() } }
        if (total > 0 && checked < total) Row(Modifier.padding(horizontal = PAGE, vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Ring(checked.toFloat() / total)
            Text("Looking up $checked of $total", style = MaterialTheme.typography.bodyMedium, color = Ink.Soft)
        }
        LazyColumn(contentPadding = PaddingValues(bottom = BOTTOM)) {
            if (total == 0) item { Empty(Ic.Check, "All tidy", "Every song has a clean name and a cover.") }
            else if (total > 0 && checked == total && found.isEmpty()) item { Empty(Ic.Check, "That's all for now", "No other suggestions. You can still edit any song by hand.") }
            items(found, key = { it.first.id }) { pair ->
                val (song, m) = pair
                Row(Modifier.animateItem().fillMaxWidth().padding(start = PAGE, end = 8.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(song.cover ?: m.art, m.title, Modifier.size(64.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(m.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${m.artist} · ${song.albumTitle ?: m.album}", style = MaterialTheme.typography.bodySmall, color = Ink.Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Was: ${song.title}", style = MaterialTheme.typography.bodySmall, color = Ink.Faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconTap(Ic.Close, "Skip", tint = Ink.Soft, size = 20.dp) { found.remove(pair) }
                    IconTap(Ic.Check, "Use this", tint = Ink.Ice) { apply(pair); found.remove(pair) }
                }
            }
        }
    }
}

/**
 * NTS has no public way to read a member's list, so you sign in on NTS's own page and the app
 * copies the episode links it shows. It never sees the password.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun NtsImportPage(model: AppModel, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var web by remember { mutableStateOf<WebView?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    BackHandler(web?.canGoBack() == true && status == null) { web?.goBack() }
    Column(Modifier.fillMaxSize()) {
        BackBar(onBack, "Your NTS list")
        Text(
            "Sign in, open your saved episodes, then tap the button.", style = MaterialTheme.typography.bodyMedium, color = Ink.Soft,
            modifier = Modifier.padding(horizontal = PAGE).padding(bottom = 10.dp),
        )
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    webViewClient = WebViewClient()
                    loadUrl("https://www.nts.live/my-nts/favourites/episodes")
                    web = this
                }
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            onRelease = { it.destroy() },
        )
        Box(Modifier.fillMaxWidth().background(Ink.Surface).navigationBarsPadding().padding(16.dp), Alignment.Center) {
            Pill(status ?: "Add the episodes on this page", Modifier.fillMaxWidth(), solid = status == null) {
                val view = web ?: return@Pill
                if (status == null) scope.launch {
                    status = "Reading the list…"
                    val links = readLinks(view)
                    status = "Adding ${count(links.size, "episode")}…"
                    val added = if (links.isEmpty()) 0 else model.library.importEpisodes(links)
                    status = null
                    model.library.messages.emit(if (links.isEmpty()) "No episodes on this page" else "Added ${count(added, "episode")} to Liked")
                    if (added > 0) onBack()
                }
            }
        }
    }
}

/** The page loads more as you scroll, so scroll until nothing new appears. */
private suspend fun readLinks(view: WebView): List<String> {
    var links = emptyList<String>()
    var still = 0
    repeat(60) {
        val json = suspendCancellableCoroutine { c ->
            view.evaluateJavascript(
                "(function(){var r=document.querySelector('.page-my-nts')||document.querySelector('main')||document;" +
                    "var l=[].map.call(r.querySelectorAll('a[href*=\"/episodes/\"]'),function(a){return a.href});" +
                    "window.scrollTo(0,document.body.scrollHeight);return Array.from(new Set(l))})()",
            ) { c.resume(it) }
        }
        val now = runCatching { JSONArray(json).let { a -> (0 until a.length()).map { i -> a.getString(i) } } }.getOrDefault(emptyList())
        still = if (now.size == links.size) still + 1 else 0
        links = now
        if (still >= 3) return links
        delay(700)
    }
    return links
}
