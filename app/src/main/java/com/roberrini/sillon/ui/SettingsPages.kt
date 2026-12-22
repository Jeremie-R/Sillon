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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.roberrini.sillon.BuildConfig
import com.roberrini.sillon.data.Song
import com.roberrini.sillon.library.Screenshots
import com.roberrini.sillon.library.SongName
import com.roberrini.sillon.library.Artists
import com.roberrini.sillon.library.Pattern
import com.roberrini.sillon.library.Suggestion
import com.roberrini.sillon.library.Tidy
import com.roberrini.sillon.library.Wish
import com.roberrini.sillon.net.NtsAccount
import kotlinx.coroutines.CancellationException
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
        Setting(Ic.Sparkle, "Tidy up", "Fix names, albums and covers, by its rules or yours") { model.open(Page.Tidy) }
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
                            model.showLiked()
                        }
                    }
                }
            }
        }
    }
}

/** Suggests proper names, albums and covers, by its own rules or by yours. Nothing changes until you say so. */
@Composable
fun TidyPage(model: AppModel, onBack: () -> Unit) {
    val library by model.songs.collectAsStateNow()
    val found = remember { mutableStateListOf<Suggestion>() }
    var wish by rememberSaveable { mutableStateOf(model.wish) }
    var possible by remember { mutableStateOf<Boolean?>(null) }
    var run by remember { mutableIntStateOf(0) }
    var checked by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(-1) }
    var problem by remember { mutableStateOf<String?>(null) }
    var pattern by remember { mutableStateOf<Pattern?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { possible = Wish.possible() }
    LaunchedEffect(library != null, possible, run) {
        val songs = library?.filter { it.onPhone } ?: return@LaunchedEffect
        val rule = model.wish.takeIf { it.isNotEmpty() && (possible ?: return@LaunchedEffect) }
        found.clear()
        checked = 0
        problem = null
        pattern = null
        if (rule != null) runCatching { Wish.read(rule, songs.flatMap { Artists.of(it.artist) }.distinct()) }
            .onSuccess {
                pattern = it
                if (it == null) problem = "I couldn't make a rule out of that. Say what the title, the artist or the album should be, and for which songs."
            }
            .onFailure {
                if (it is CancellationException) throw it
                Log.w("Sillon", "No answer from the model", it)
                problem = "The AI on this phone isn't ready yet. Try again later."
            }
        val names = model.app.scanner.fileNames()
        // Your own rule can be about any song. Without one, only songs that lack something are looked up.
        val all = if (pattern != null) songs else songs.filter(Tidy::isMessy)
        total = all.size
        for (song in all) {
            val file = names[song.track.localUri].orEmpty()
            val own = if (Tidy.isMessy(song)) Tidy.suggest(song, file) else null
            (pattern?.apply(song, own) ?: own)?.let(found::add)
            checked++
        }
    }

    Column {
        BackBar(onBack, "Tidy up") {
            if (found.size > 1) Pill("Fix ${found.size}", Modifier.padding(end = 8.dp)) { model.library.tidy(found.toList()); found.clear() }
        }
        LazyColumn(Modifier.imePadding(), contentPadding = PaddingValues(bottom = BOTTOM)) {
            item(key = "wish") {
                Column(Modifier.padding(horizontal = PAGE).padding(top = 6.dp, bottom = 14.dp)) {
                    if (possible == true) {
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.06f)).padding(16.dp)) {
                            Text("What do you want?", style = MaterialTheme.typography.labelSmall, color = Ink.Soft)
                            Box(Modifier.padding(top = 6.dp)) {
                                if (wish.isEmpty()) Text(
                                    "Like: “If the title has a year in brackets, take it out” or “Put everything by Fela Kuti in one album”",
                                    style = MaterialTheme.typography.bodyLarge, color = Ink.Faint,
                                )
                                BasicTextField(
                                    wish, { wish = it }, Modifier.fillMaxWidth().heightIn(min = 72.dp), textStyle = MaterialTheme.typography.bodyLarge.copy(color = Ink.Text),
                                    cursorBrush = SolidColor(Ink.Ice), keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                                )
                            }
                            Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.spacedBy(10.dp, Alignment.End)) {
                                if (model.wish.isNotEmpty()) Pill("Clear") { wish = ""; model.saveWish(""); keyboard?.hide(); run++ }
                                Pill("Suggest", solid = true) { model.saveWish(wish); keyboard?.hide(); run++ }
                            }
                        }
                        Text(
                            "Read by the AI on your phone, so nothing you write leaves it. You see every change first.",
                            style = MaterialTheme.typography.bodySmall, color = Ink.Faint, modifier = Modifier.padding(top = 10.dp),
                        )
                    }
                    Text(
                        "Without a rule of yours, NTS shows get an album per show, the host & NTS as the artist and the date as the title. Songs get a clean name, and the album and cover they were released with.",
                        style = MaterialTheme.typography.bodySmall, color = Ink.Soft, modifier = Modifier.padding(top = 10.dp),
                    )
                }
            }
            pattern?.let { p ->
                item(key = "pattern") {
                    Column(Modifier.padding(horizontal = PAGE, vertical = 8.dp)) {
                        Text("Understood as", style = MaterialTheme.typography.labelSmall, color = Ink.Soft)
                        Text(p.says(), style = MaterialTheme.typography.bodyMedium, color = Ink.Ice, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            problem?.let { item(key = "problem") { Text(it, style = MaterialTheme.typography.bodyMedium, color = Ink.Rose, modifier = Modifier.padding(horizontal = PAGE, vertical = 8.dp)) } }
            if (total > 0 && checked < total) item(key = "busy") {
                Row(Modifier.padding(horizontal = PAGE, vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Ring(checked.toFloat() / total)
                    Text("Looking at $checked of $total", style = MaterialTheme.typography.bodyMedium, color = Ink.Soft)
                }
            }
            if (total >= 0 && checked == total && found.isEmpty()) item(key = "done") {
                Empty(Ic.Check, if (total == 0) "All tidy" else "That's all for now", if (total == 0) "Every song has a clean name, an album and a cover." else "No other suggestions. You can still edit any song by hand.")
            }
            items(found, key = { it.song.id }) { s ->
                Row(Modifier.animateItem().fillMaxWidth().padding(start = PAGE, end = 8.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(s.art, s.title, Modifier.size(64.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(s.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOf(s.artist, s.album).filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Ink.Soft, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            "Was: ${s.song.title}", style = MaterialTheme.typography.bodySmall, color = Ink.Faint, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconTap(Ic.Close, "Skip", tint = Ink.Soft, size = 20.dp) { found.remove(s) }
                    IconTap(Ic.Check, "Use this", tint = Ink.Ice) { model.library.tidy(listOf(s)); found.remove(s) }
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
                "Heart an episode here and it's saved on NTS too. Take the heart off and it goes there as well. Episodes you save on NTS show up when you open Sillon, or when you pull down on a list.",
            ) {
                val at by nts.syncedAt.collectAsStateNow()
                Pill(if (model.refreshing) "Syncing…" else "Sync now", solid = true, onClick = model::refresh)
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
