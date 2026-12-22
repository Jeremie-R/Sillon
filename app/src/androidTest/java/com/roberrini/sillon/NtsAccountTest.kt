package com.roberrini.sillon

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.roberrini.sillon.net.NtsAccount
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** Runs the NTS link against a small stand-in that behaves like nts.live: slow to know who you are, and with a decoy button. */
@RunWith(AndroidJUnit4::class)
class NtsAccountTest {
    private val saved = CopyOnWriteArrayList<String>()
    private val hits = CopyOnWriteArrayList<String>()
    @Volatile private var signedIn = true
    private val server = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
    private lateinit var nts: NtsAccount
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun episode(name: String) = "${NtsAccount.SITE}/shows/show/episodes/$name"

    @Before fun start() {
        thread(isDaemon = true) { while (true) { val s = runCatching { server.accept() }.getOrNull() ?: break; thread(isDaemon = true) { s.use(::answer) } } }
        context.getSharedPreferences("nts", 0).edit().clear().commit()
        nts = NtsAccount(context, CoroutineScope(Dispatchers.Main), "http://127.0.0.1:${server.localPort}")
    }

    @After fun stop() {
        server.close()
        context.getSharedPreferences("nts", 0).edit().clear().commit()
    }

    private fun answer(socket: java.net.Socket) {
        val path = socket.getInputStream().bufferedReader().readLine()?.split(" ")?.getOrNull(1) ?: return
        hits += path
        val name = path.substringAfterLast("/")
        val body = when {
            path.startsWith("/save/") -> { saved += name; "ok" }
            path.startsWith("/drop/") -> { saved -= name; "ok" }
            path.startsWith("/my-nts") -> page("<main>" + saved.joinToString("") { "<a href='/shows/show/episodes/$it'>x</a>" } + "</main>")
            else -> page(
                "<div class='live-channel__favourite'><button aria-label='Save Episode' onclick=\"fetch('/save/decoy')\"></button></div><button id='b' aria-label='Save Episode'></button>",
                "var on=false,b=document.getElementById('b');function show(v){on=v;b.setAttribute('aria-label',v?'Remove Saved Episode':'Save Episode')}" +
                    "setTimeout(function(){show(${name in saved})},2000);b.onclick=function(){fetch((on?'/drop/':'/save/')+'$name').then(function(){show(!on)})};",
            )
        }
        socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nContent-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body".toByteArray())
    }

    private fun page(html: String, script: String = "") =
        "<html><body>$html<script>window.NTS={};setTimeout(function(){NTS.isAuthenticated=$signedIn},700);$script</script></body></html>"

    private fun waitUntil(what: () -> Boolean) {
        val end = System.currentTimeMillis() + 30_000
        while (!what() && System.currentTimeMillis() < end) Thread.sleep(200)
        assertTrue(what())
    }

    @Test fun heartsGoBothWays() = runBlocking {
        nts.setConnected(true)
        saved += "old"
        nts.heart(episode("new"), true)
        waitUntil { "new" in saved }
        nts.heart(episode("old"), false)
        waitUntil { "old" !in saved }
        nts.send()
        assertEquals(listOf("new"), saved.toList())
        assertEquals(listOf("new"), nts.list()?.map { it.substringAfterLast("/") })
        // Saved on NTS a moment later: left alone when the app just opens again, found when you ask.
        saved += "later"
        assertNull(nts.list())
        assertEquals(listOf("new", "later"), nts.list(now = true)?.map { it.substringAfterLast("/") })
    }

    @Test fun alreadySavedIsLeftAlone() = runBlocking {
        nts.setConnected(true)
        saved += "same"
        nts.heart(episode("same"), true)
        waitUntil { hits.any { it.endsWith("/same") } }
        nts.send()
        assertEquals(listOf("same"), saved.toList())
        assertFalse(hits.any { it.startsWith("/drop") || it.startsWith("/save") })
    }

    @Test fun signedOutStopsAndKeepsTheHeart() = runBlocking {
        signedIn = false
        nts.setConnected(true)
        nts.heart(episode("later"), true)
        waitUntil { !nts.connected.value }
        assertTrue(saved.isEmpty())
        assertNull(nts.list())
        signedIn = true
        nts.setConnected(true)
        nts.send()
        assertEquals(listOf("later"), saved.toList())
    }

    /** NTS keeps the sign-in in the browser's database, so signing out has to empty that too. */
    @Test fun signingOutForgetsYou() = runBlocking {
        val count = "indexedDB.databases().then(function(d){document.title='n'+d.length})"
        assertEquals("n1", title("new Promise(function(r){var o=indexedDB.open('who');o.onsuccess=r}).then(function(){return $count})"))
        kotlinx.coroutines.withContext(Dispatchers.Main) { nts.signOut() }
        Thread.sleep(1500)
        assertEquals("n0", title(count))
    }

    private suspend fun title(script: String): String = kotlinx.coroutines.withContext(Dispatchers.Main) {
        val view = android.webkit.WebView(context).apply { settings.javaScriptEnabled = true; settings.domStorageEnabled = true; webViewClient = android.webkit.WebViewClient() }
        view.loadUrl("http://127.0.0.1:${server.localPort}/any")
        while (view.progress < 100 || view.url == null) kotlinx.coroutines.delay(100)
        kotlinx.coroutines.delay(500)
        view.evaluateJavascript(script, null)
        repeat(50) { if (view.title?.matches(Regex("n\\d+")) != true) kotlinx.coroutines.delay(100) }
        view.title.orEmpty().also { view.destroy() }
    }

    @Test fun notConnectedDoesNothing() = runBlocking {
        nts.heart(episode("a"), true)
        nts.send()
        assertTrue(hits.isEmpty())
    }
}
