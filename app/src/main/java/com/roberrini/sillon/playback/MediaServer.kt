package com.roberrini.sillon.playback

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.util.Log
import com.roberrini.sillon.App
import kotlinx.coroutines.runBlocking
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.net.Inet4Address
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Lets a cast speaker fetch songs from this phone. It runs only while casting, and the random key
 * in each address keeps other devices on the Wi-Fi from guessing one.
 */
class MediaServer(private val app: App) {
    private val key = UUID.randomUUID().toString()
    private val pool = Executors.newCachedThreadPool()
    private var socket: ServerSocket? = null

    fun trackUrl(id: Long): String? = base()?.let { "$it/$key/track/$id" }
    fun artUrl(id: Long): String? = base()?.let { "$it/$key/art/$id" }

    @Synchronized
    private fun base(): String? {
        val ip = address() ?: return null
        val server = socket ?: ServerSocket(0).also { s ->
            socket = s
            pool.execute {
                while (!s.isClosed) runCatching { s.accept() }.onSuccess { c -> pool.execute { serve(c) } }
            }
        }
        return "http://$ip:${server.localPort}"
    }

    @Synchronized
    fun stop() {
        socket?.close()
        socket = null
    }

    private fun address(): String? {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        return cm.getLinkProperties(cm.activeNetwork)?.linkAddresses
            ?.firstOrNull { it.address is Inet4Address && !it.address.isLoopbackAddress }?.address?.hostAddress
    }

    private fun serve(client: Socket) {
        runCatching { client.use(::answer) }.onFailure { Log.i("MediaServer", "Request ended: ${it.message}") }
    }

    private fun answer(c: Socket) {
        c.soTimeout = 15_000
        val reader = c.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val (method, path) = reader.readLine()?.split(' ')?.takeIf { it.size >= 2 } ?: return
        val headers = generateSequence { reader.readLine()?.takeIf { it.isNotEmpty() } }
            .associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
        val out = BufferedOutputStream(c.getOutputStream(), 64 * 1024)
        val parts = path.trim('/').split('/')
        val id = parts.getOrNull(2)?.toLongOrNull()
        val body = method != "HEAD"
        when {
            method == "OPTIONS" -> out.head("204 No Content")
            parts.firstOrNull() != key || id == null -> out.head("404 Not Found")
            parts[1] == "track" -> track(id, headers["range"], out, body)
            parts[1] == "art" -> art(id, out, body)
            else -> out.head("404 Not Found")
        }
        out.flush()
    }

    private fun track(id: Long, range: String?, out: BufferedOutputStream, body: Boolean) {
        val local = app.dao.trackBlocking(id)?.localUri
        if (local == null) {
            // Online: point the speaker at the real address instead of passing the audio through.
            return out.head("302 Found", "Location: ${app.resolver.resolve(id).url}")
        }
        val uri = Uri.parse(local)
        app.contentResolver.openAssetFileDescriptor(uri, "r")!!.use { file ->
            val size = file.length
            val asked = range?.let { Regex("bytes=(\\d+)-(\\d*)").find(it) }
            val from = asked?.groupValues?.get(1)?.toLong() ?: 0
            val to = asked?.groupValues?.get(2)?.toLongOrNull()?.coerceAtMost(size - 1) ?: (size - 1)
            if (from > to) return out.head("416 Range Not Satisfiable", "Content-Range: bytes */$size")
            val type = "Content-Type: ${app.contentResolver.getType(uri) ?: "audio/mpeg"}"
            val length = "Content-Length: ${to - from + 1}"
            if (asked == null) out.head("200 OK", type, length)
            else out.head("206 Partial Content", type, length, "Content-Range: bytes $from-$to/$size")
            if (!body) return
            FileInputStream(file.fileDescriptor).use { input ->
                input.channel.position(file.startOffset + from)
                val buffer = ByteArray(64 * 1024)
                var left = to - from + 1
                while (left > 0) {
                    val n = input.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    left -= n
                }
            }
        }
    }

    private fun art(id: Long, out: BufferedOutputStream, body: Boolean) {
        val file = runBlocking { app.dao.songs(listOf(id)) }.firstOrNull()?.cover?.let(::File)?.takeIf { it.exists() }
            ?: return out.head("404 Not Found")
        out.head("200 OK", "Content-Type: image/jpeg", "Content-Length: ${file.length()}")
        if (body) file.inputStream().use { it.copyTo(out) }
    }

    private fun BufferedOutputStream.head(status: String, vararg headers: String) {
        val all = listOf(
            "HTTP/1.1 $status", *headers, "Accept-Ranges: bytes", "Connection: close",
            // The cast receiver is a web page, so it needs the browser's permission to read this.
            "Access-Control-Allow-Origin: *", "Access-Control-Allow-Headers: *", "Access-Control-Expose-Headers: *",
        )
        write((all.joinToString("\r\n") + "\r\n\r\n").toByteArray(Charsets.ISO_8859_1))
    }
}
