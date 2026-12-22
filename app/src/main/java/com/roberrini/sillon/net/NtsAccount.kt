package com.roberrini.sillon.net

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume

/**
 * Keeps hearts on NTS episodes the same here and on nts.live. NTS has no public way in, so you sign in on its own
 * page, and the app then opens NTS's pages out of sight and presses the same button you would. It never sees the password.
 */
class NtsAccount(private val context: Context, private val scope: CoroutineScope, private val base: String = SITE) {
    private enum class Result { DONE, SIGNED_OUT, FAILED }

    private val prefs = context.getSharedPreferences("nts", Context.MODE_PRIVATE)
    private val lock = Mutex()

    /** When the list on NTS was last read, or 0. */
    val syncedAt = MutableStateFlow(prefs.getLong("syncedAt", 0))
    val listUrl = "$base/my-nts/favourites/episodes"
    val connected = MutableStateFlow(prefs.getBoolean("connected", false))

    /** NTS no longer knows you. The hearts waiting to go out are kept for when you sign in again. */
    var onSignedOut: () -> Unit = {}

    /** Hearts NTS doesn't have yet: the episode, and whether it should be saved. Kept, so being offline loses nothing. */
    private var waiting: Map<String, Boolean>
        get() = JSONObject(prefs.getString("waiting", "{}")!!).let { j -> j.keys().asSequence().associateWith(j::getBoolean) }
        set(value) = prefs.edit { putString("waiting", JSONObject(value).toString()) }

    fun setConnected(on: Boolean) {
        prefs.edit { putBoolean("connected", on) }
        connected.value = on
        if (on) scope.launch { send() }
    }

    private fun lost() {
        setConnected(false)
        onSignedOut()
    }

    fun signOut() {
        setConnected(false)
        syncedAt.value = 0
        waiting = emptyMap()
        prefs.edit { remove("syncedAt") }
        CookieManager.getInstance().removeAllCookies(null)
        WebStorage.getInstance().deleteAllData()
    }

    fun heart(episodeUrl: String, saved: Boolean) {
        if (!connected.value) return
        scope.launch(Dispatchers.Main) {
            waiting = waiting + (episodeUrl to saved)
            send()
        }
    }

    /** Passes on every waiting heart. What fails is tried again next time. */
    suspend fun send() = withContext(Dispatchers.Main) {
        lock.withLock {
            for ((url, saved) in waiting) {
                if (!connected.value) break
                // Changed or sent while the others were going out.
                if (waiting[url] != saved) continue
                when (press(url, saved)) {
                    Result.DONE -> if (waiting[url] == saved) waiting = waiting - url
                    Result.SIGNED_OUT -> lost()
                    Result.FAILED -> Unit
                }
            }
        }
    }

    fun synced() {
        syncedAt.value = System.currentTimeMillis()
        prefs.edit { putLong("syncedAt", syncedAt.value) }
    }

    /**
     * The episodes on your NTS list, without those you just took off here. Null if it couldn't be read.
     * It means loading a page of theirs, so unless you ask for it that happens at most every other minute.
     */
    suspend fun list(now: Boolean = false): List<String>? = withContext(Dispatchers.Main) {
        lock.withLock {
            if (!connected.value || !now && System.currentTimeMillis() - syncedAt.value < 2 * 60_000) return@withLock null
            val links = open(listUrl) { view ->
                when (signedIn(view)) {
                    true -> readLinks(view)
                    false -> null.also { lost() }
                    null -> null
                }
            } ?: return@withLock null
            synced()
            links.filter { waiting[it.replace(base, SITE)] != false }
        }
    }

    private suspend fun press(episodeUrl: String, saved: Boolean): Result = open(episodeUrl.replace(SITE, base)) { view ->
        when (signedIn(view)) {
            null -> return@open Result.FAILED
            false -> return@open Result.SIGNED_OUT
            true -> Unit
        }
        val want = if (saved) "saved" else "unsaved"
        // The button first says "save" and only then learns what is on your list, so give it a moment to settle.
        var steady = 0
        var now = ""
        for (i in 0 until 30) {
            val next = view.ask(BUTTON)
            steady = if (next == now && next != "none") steady + 1 else 0
            now = next
            if (steady >= 8) break
            delay(500)
        }
        if (now == want) return@open Result.DONE
        if (now == "none") return@open Result.FAILED
        view.ask(PRESS)
        repeat(20) {
            delay(500)
            if (view.ask(BUTTON) == want) {
                // Saving goes out in the background of the page. Closing it at once could cut that off.
                delay(1500)
                return@open if (view.ask(BUTTON) == want) Result.DONE else Result.FAILED
            }
        }
        Result.FAILED
    } ?: Result.FAILED

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun <T> open(url: String, block: suspend (WebView) -> T): T? {
        val view = WebView(context)
        return try {
            view.settings.javaScriptEnabled = true
            view.settings.domStorageEnabled = true
            view.settings.blockNetworkImage = true
            view.webViewClient = WebViewClient()
            view.layout(0, 0, 1080, 2400)
            view.loadUrl(url)
            block(view)
        } catch (e: org.json.JSONException) {
            null
        } finally {
            view.destroy()
        }
    }

    companion object {
        const val SITE = "https://www.nts.live"

        // The live channels at the top of every page have the same button for their own shows.
        private const val FIND = "[].filter.call(document.querySelectorAll('button[aria-label=\"Save Episode\"],button[aria-label=\"Remove Saved Episode\"]')," +
            "function(b){return !b.closest('[class*=\"live-channel\"]')})[0]"
        private const val BUTTON = "(function(){var b=$FIND;return !b?'none':b.getAttribute('aria-label')=='Save Episode'?'unsaved':'saved'})()"
        private const val PRESS = "(function(){var b=$FIND;if(b)b.click();return 'ok'})()"

        private suspend fun WebView.ask(script: String): String =
            suspendCancellableCoroutine { c -> evaluateJavascript(script) { if (c.isActive) c.resume(it.orEmpty().trim('"')) } }

        /** Null when the page hasn't said within 20 seconds, which mostly means no connection. */
        suspend fun signedIn(view: WebView): Boolean? {
            repeat(40) {
                when (view.ask("String(window.NTS&&window.NTS.isAuthenticated)")) {
                    "true" -> return true
                    "false" -> return false
                }
                delay(500)
            }
            return null
        }

        /** The page loads more as you scroll, so scroll until nothing new appears. */
        suspend fun readLinks(view: WebView): List<String> {
            var links = emptyList<String>()
            var still = 0
            repeat(60) {
                val json = suspendCancellableCoroutine { c ->
                    view.evaluateJavascript(
                        "(function(){var r=document.querySelector('.page-my-nts')||document.querySelector('main')||document;" +
                            "var l=[].filter.call(r.querySelectorAll('a[href*=\"/episodes/\"]'),function(a){return !a.closest('[class*=\"live-channel\"]')}).map(function(a){return a.href});" +
                            "window.scrollTo(0,document.body.scrollHeight);return Array.from(new Set(l))})()",
                    ) { if (c.isActive) c.resume(it) }
                }
                val now = runCatching { JSONArray(json).let { a -> (0 until a.length()).map { i -> a.getString(i) } } }.getOrDefault(emptyList())
                still = if (now.size == links.size) still + 1 else 0
                links = now
                // An empty list may still be loading.
                if (still >= if (now.isEmpty()) 8 else 3) return links
                delay(700)
            }
            return links
        }
    }
}
