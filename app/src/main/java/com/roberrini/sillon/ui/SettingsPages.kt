package com.roberrini.sillon.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import android.text.format.DateUtils
import android.util.Log
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import com.roberrini.sillon.library.Screenshots
import com.roberrini.sillon.library.SongName
import com.roberrini.sillon.library.Tidy
import com.roberrini.sillon.net.Match
import com.roberrini.sillon.net.NtsAccount
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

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
    val nts by model.app.nts.connected.collectAsStateNow()
    val pick = pickScreenshots(model)
    val manage = remember(visits) { MediaStore.canManageMedia(context) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = BOTTOM)) {
        BackBar(onBack)
        Text("Settings", style = MaterialTheme.typography.displaySmall, modifier = Modifier.padding(horizontal = PAGE).padding(bottom = 14.dp))
        Setting(Ic.Plus, "Add files", "Copy audio files into your library") { files.launch(arrayOf("audio/*")) }
        Setting(Ic.Sparkle, "Tidy up", "Fix messy names and missing covers") { model.open(Page.Tidy) }
        Setting(Ic.Radio, "NTS account", "Keep your saved episodes the same here and on NTS", if (nts) "On" else "Off") { model.open(Page.Nts) }
        Setting(Ic.Ear, "Now Playing favourites", "Add the songs from a screenshot of the list", onClick = pick)
        Setting(Ic.Edit, "Edit without asking", "Skip Android's confirmation when you change or delete files", if (manage) "On" else "Off") {
            context.startActivity(Intent(Settings.ACTION_REQUEST_MANAGE_MEDIA, Uri.parse("package:${context.packageName}")))
        }
        Text("Sillon ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall, color = Ink.Faint, modifier = Modifier.padding(horizontal = PAGE, vertical = 24.dp))
    }
}

/** Opens Android's own picture picker, which needs no permission, then the list of songs found. */
@Composable
fun pickScreenshots(model: AppModel): () -> Unit {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { if (it.isNotEmpty()) model.open(Page.Screenshots(it)) }
    return { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

@Composable
fun HeardSetup(pick: () -> Unit) {
    Column(Modifier.padding(horizontal = PAGE, vertical = 12.dp).clip(RoundedCornerShape(22.dp)).background(Color.White.copy(alpha = 0.06f)).padding(20.dp)) {
        Text("Your Now Playing favourites", style = MaterialTheme.typography.titleLarge)
        Text(
            "Now Playing doesn't let other apps read its list, but Sillon can read a screenshot of it.\n\n" +
                "Open Favourites in Now Playing and take a screenshot. For a long list, tap “Capture more”. Then choose it here, or share it to Sillon.",
            style = MaterialTheme.typography.bodyMedium, color = Ink.Soft, modifier = Modifier.padding(top = 8.dp, bottom = 18.dp),
        )
        Pill("Choose screenshots", solid = true, onClick = pick)
    }
}

@Composable
fun ScreenshotsPage(model: AppModel, pictures: List<Uri>, onBack: () -> Unit) {
    val context = LocalContext.current
    var found by remember { mutableStateOf<List<SongName>?>(null) }
    var fresh by remember { mutableStateOf(emptyList<SongName>()) }
    var failed by remember { mutableStateOf(false) }
    val off = remember { mutableStateListOf<SongName>() }
    LaunchedEffect(pictures) {
        val all = pictures.flatMap { runCatching { Screenshots.read(context, it) }.onFailure { e -> failed = true; Log.w("Sillon", "Couldn't read a screenshot", e) }.getOrDefault(emptyList()) }
            .distinctBy { it.title.lowercase() to it.artist.lowercase() }
        fresh = model.library.notHeardYet(all)
        found = all
    }
    Column(Modifier.fillMaxSize()) {
        BackBar(onBack, "From Now Playing")
        val all = found
        when {
            all == null -> Row(Modifier.padding(horizontal = PAGE, vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Ring(0.3f)
                Text("Reading your screenshots", style = MaterialTheme.typography.bodyMedium, color = Ink.Soft)
            }
            all.isEmpty() && failed -> Empty(Ic.Image, "Couldn't read that picture", "Try taking the screenshot again.")
            all.isEmpty() -> Empty(Ic.Image, "No songs found", "Use a screenshot of the Favourites or History list in Now Playing.")
            fresh.isEmpty() -> Empty(Ic.Check, "Nothing new", "Sillon already has every song in that list.")
            else -> {
                Text(
                    if (fresh.size == all.size) "Tap a song to leave it out." else "${all.size - fresh.size} are already in Sillon. Tap a song to leave it out.",
                    style = MaterialTheme.typography.bodyMedium, color = Ink.Soft, modifier = Modifier.padding(horizontal = PAGE).padding(bottom = 10.dp),
                )
                LazyColumn(Modifier.weight(1f)) {
                    items(fresh) { song ->
                        val on = song !in off
                        Row(
                            Modifier.fillMaxWidth().clickable { if (on) off.add(song) else off.remove(song) }.padding(horizontal = PAGE, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(song.title, style = MaterialTheme.typography.titleMedium, color = if (on) Ink.Text else Ink.Faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(song.artist, style = MaterialTheme.typography.bodySmall, color = if (on) Ink.Soft else Ink.Faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (on) Icon(Ic.Check, "Will be added", Modifier.size(20.dp), tint = Ink.Ice)
                        }
                    }
                }
                val chosen = fresh.filter { it !in off }
                Box(Modifier.fillMaxWidth().background(Ink.Surface).navigationBarsPadding().padding(16.dp), Alignment.Center) {
                    Pill(if (chosen.isEmpty()) "Nothing chosen" else "Add ${count(chosen.size, "song")}", Modifier.fillMaxWidth(), solid = chosen.isNotEmpty()) {
                        if (chosen.isNotEmpty()) {
                            model.library.addHeard(chosen)
                            model.tab = 1
                            model.pages.clear()
                        }
                    }
                }
            }
        }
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

/** You sign in on NTS's own page. Once in, the list is copied here and hearts go both ways. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun NtsPage(model: AppModel, onBack: () -> Unit) {
    val nts = model.app.nts
    val connected by nts.connected.collectAsStateNow()
    var web by remember { mutableStateOf<WebView?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }

    if (connected && busy == null) {
        Column(Modifier.fillMaxSize()) {
            BackBar(onBack, "NTS account")
            Empty(
                Ic.Check, "Connected to NTS",
                "Heart an episode here and it's saved on NTS too. Take the heart off and it goes there as well. Episodes you save on NTS show up when you open Sillon, or when you pull down on Liked.",
            ) {
                val at by nts.syncedAt.collectAsStateNow()
                Pill(if (model.refreshing) "Syncing…" else "Sync now", solid = true, onClick = model::refreshLiked)
                if (at > 0) Text(
                    "Last synced ${DateUtils.formatDateTime(LocalContext.current, at, DateUtils.FORMAT_SHOW_TIME or if (DateUtils.isToday(at)) 0 else DateUtils.FORMAT_SHOW_DATE)}",
                    style = MaterialTheme.typography.bodySmall, color = Ink.Faint, modifier = Modifier.padding(top = 12.dp, bottom = 20.dp),
                ) else Spacer(Modifier.height(16.dp))
                Pill("Sign out") { nts.signOut(); onBack() }
            }
        }
        return
    }
    BackHandler(web?.canGoBack() == true && busy == null) { web?.goBack() }
    // Signing in is noticed by itself, so there is no button to press afterwards.
    LaunchedEffect(web) {
        val view = web ?: return@LaunchedEffect
        while (NtsAccount.signedIn(view) != true) delay(700)
        busy = "Reading your list…"
        if ("/favourites/episodes" !in view.url.orEmpty()) view.loadUrl(nts.listUrl)
        // The list opens on its own after signing in, but not before the page has moved on.
        withTimeoutOrNull(20_000) { while ("/favourites/episodes" !in view.url.orEmpty() || view.progress < 100) delay(300) }
        NtsAccount.signedIn(view)
        val links = NtsAccount.readLinks(view)
        busy = "Adding ${count(links.size, "episode")}…"
        val added = if (links.isEmpty()) 0 else model.library.importEpisodes(links)
        nts.setConnected(true)
        nts.synced()
        busy = null
        model.library.messages.emit(if (added > 0) "Connected. Added ${count(added, "episode")} to Liked" else "Connected to NTS")
    }
    Column(Modifier.fillMaxSize()) {
        BackBar(onBack, "NTS account")
        Text(
            busy ?: "Sign in on NTS's own page. Sillon never sees your password.", style = MaterialTheme.typography.bodyMedium, color = Ink.Soft,
            modifier = Modifier.padding(horizontal = PAGE).padding(bottom = 10.dp),
        )
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    webViewClient = WebViewClient()
                    loadUrl(nts.listUrl)
                    web = this
                }
            },
            modifier = Modifier.weight(1f).fillMaxWidth().navigationBarsPadding(),
            onRelease = { it.destroy() },
        )
    }
}
