package com.roberrini.sillon.library

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.roberrini.sillon.App
import com.roberrini.sillon.R
import com.roberrini.sillon.data.Song
import com.roberrini.sillon.net.Http
import com.roberrini.sillon.net.NoMatchException
import com.roberrini.sillon.net.NotOfferedException
import com.roberrini.sillon.net.NotPublishedException
import com.roberrini.sillon.net.ResolvedStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.net.URI
import java.nio.ByteBuffer

/** Brings online tracks onto the phone. One at a time, and it carries on with the app closed. */
class Downloads(private val context: Context) {
    /** Track id to 0..1 for everything waiting or running. */
    val progress = MutableStateFlow<Map<Long, Float>>(emptyMap())

    fun start(ids: List<Long>) {
        val work = WorkManager.getInstance(context)
        for (id in ids) {
            if (id in progress.value) continue
            progress.update { it + (id to 0f) }
            work.beginUniqueWork(
                QUEUE, ExistingWorkPolicy.APPEND_OR_REPLACE,
                OneTimeWorkRequestBuilder<DownloadWorker>().setInputData(workDataOf(DownloadWorker.ID to id)).addTag(tag(id)).build(),
            ).enqueue()
        }
    }

    fun cancel(id: Long) {
        WorkManager.getInstance(context).cancelAllWorkByTag(tag(id))
        progress.update { it - id }
    }

    private fun tag(id: Long) = "download-$id"

    private companion object {
        const val QUEUE = "downloads"
    }
}

class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val app = context.applicationContext as App
    private val id = inputData.getLong(ID, -1)
    private var title = ""

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val work = File(app.cacheDir, "download").apply { mkdirs() }
        val raw = File(work, "$id.part")
        val clean = File(work, "$id.m4a")
        try {
            val track = app.dao.track(id) ?: return@withContext Result.success()
            if (track.localUri != null) return@withContext Result.success()
            title = track.title
            // After a restart of the app nobody else has put it in the list.
            app.downloads.progress.update { it + (id to 0f) }
            runCatching { setForeground(info(0f)) }

            val stream = fetch(raw)
            val mp4 = isMp4(raw)
            // The pieces arrive as a stream without an index. Repacking adds one, so seeking works.
            if (mp4) repack(raw, clean)
            val file = if (mp4) clean else raw

            val song = app.dao.songs(listOf(id)).first()
            val named = if (song.albumTitle == null) name(song, stream) else null
            val cover = runCatching { app.art.keep(named?.art) }.getOrNull() ?: runCatching { app.art.keep(song.cover) }.getOrNull()
            val folder = if (song.isEpisode) Library.NTS_FOLDER else Library.FOLDER
            val base = if (song.isEpisode) "${song.title} - ${song.track.info?.substringBefore(" · ").orEmpty()}" else "${song.artist} - ${song.title}"
            val uri = app.library.addFile(
                name = safeName(base) + if (mp4) ".m4a" else ".mp3", mime = if (mp4) "audio/mp4" else "audio/mpeg", folder = folder,
            ) { out -> file.inputStream().use { it.copyTo(out) } }

            app.dao.track(id)?.let { now ->
                val filed = if (named != null) app.library.filed(now, named, cover) else now.copy(art = cover.takeIf { song.track.art != null } ?: now.art)
                app.dao.update(
                    filed.copy(
                        localUri = uri.toString(), edited = true, durationMs = now.durationMs.takeIf { ms -> ms > 0 } ?: stream.durationMs,
                        // Keeps its place in the list, so nothing jumps while you download one after another.
                        addedAt = now.likedAt ?: System.currentTimeMillis(),
                    ),
                )
            }
            val saved = app.dao.songs(listOf(id)).firstOrNull() ?: song
            runCatching { Tags.write(app, uri, saved.title, saved.artist, saved.albumTitle, saved.cover, if (saved.albumTitle != null) saved.track.albumPos + 1 else null) }
            Result.success()
        } catch (e: Exception) {
            coroutineContext.ensureActive()
            app.library.messages.tryEmit("Couldn't download “$title”: ${e.message}")
            // Success, because a failure would also cancel everything queued after it.
            Result.success()
        } finally {
            raw.delete()
            clean.delete()
            app.downloads.progress.update { it - id }
        }
    }

    /** Files a show under its name and date, and a song under the album it is on, if that can be found. */
    private suspend fun name(song: Song, stream: ResolvedStream): Suggestion? {
        if (song.isEpisode) return Tidy.show(song)
        val url = app.dao.track(id)?.remoteUrl
        val match = runCatching { Tidy.find(song.title, song.artist, url, song.track.durationMs.takeIf { it > 0 } ?: stream.durationMs) }.getOrNull() ?: return null
        // Names you typed yourself stay, and so do Now Playing's, or its next screenshot would add the song again.
        val yours = song.track.edited || song.track.heardAt != null
        return Tidy.named(song, match, if (yours) song.cover ?: match.art else match.art ?: song.cover).let { if (yours) it.copy(title = song.title, artist = song.artist) else it }
    }

    /** An address can be refused or go stale, so a failed try gets a new one before giving up. */
    private suspend fun fetch(to: File): ResolvedStream {
        for (wait in listOf(1500L, 4000L, null)) {
            try {
                val stream = app.resolver.resolve(id)
                if (stream.hls) hls(stream, to) else progressive(stream, to)
                return stream
            } catch (e: IOException) {
                if (wait == null || e is NotPublishedException || e is NotOfferedException || e is NoMatchException) throw e
                app.resolver.forget(id)
                delay(wait)
            }
        }
        error("unreachable")
    }

    private suspend fun hls(stream: ResolvedStream, to: File) {
        val lines = Http.getBlocking(stream.url).lines()
        val parts = buildList {
            lines.firstOrNull { it.startsWith("#EXT-X-MAP") }?.substringAfter("URI=\"")?.substringBefore('"')?.let(::add)
            addAll(lines.filter { it.isNotBlank() && !it.startsWith("#") })
        }.map { URI(stream.url).resolve(it).toString() }
        if (parts.isEmpty()) throw IOException("Empty playlist")
        to.outputStream().buffered().use { out ->
            var done = 0
            for (batch in parts.chunked(PARALLEL)) {
                coroutineContext.ensureActive()
                coroutineScope { batch.map { async(Dispatchers.IO) { retry { Http.bytesBlocking(it) } } }.awaitAll() }.forEach(out::write)
                done += batch.size
                report(done.toFloat() / parts.size)
            }
        }
    }

    /** In slices, because YouTube slows down anyone who asks for the whole file at once. */
    private suspend fun progressive(stream: ResolvedStream, to: File) {
        to.outputStream().buffered().use { out ->
            var at = 0L
            var total = Long.MAX_VALUE
            while (at < total) {
                coroutineContext.ensureActive()
                val from = at
                val bytes = retry {
                    val request = Request.Builder().url(stream.url).header("User-Agent", Http.USER_AGENT)
                        .header("Range", "bytes=$from-${from + SLICE - 1}").build()
                    Http.client.newCall(request).execute().use { r ->
                        if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                        total = if (r.code == 206) r.header("Content-Range")!!.substringAfter('/').toLong() else r.body.contentLength()
                        r.body.bytes()
                    }
                }
                if (bytes.isEmpty()) break
                out.write(bytes)
                at += bytes.size
                report((at.toFloat() / total).coerceIn(0f, 1f))
            }
        }
    }

    private inline fun <T> retry(block: () -> T): T {
        repeat(2) { runCatching { return block() } }
        return block()
    }

    private var reported = 0L

    private suspend fun report(fraction: Float) {
        app.downloads.progress.update { if (id in it) it + (id to fraction) else it }
        val now = System.currentTimeMillis()
        if (now - reported > 1000) {
            reported = now
            runCatching { setForeground(info(fraction)) }
        }
    }

    private fun isMp4(file: File) = file.inputStream().use { input ->
        val head = ByteArray(8)
        input.read(head) == 8 && String(head, 4, 4, Charsets.ISO_8859_1) in setOf("ftyp", "styp")
    }

    private fun repack(from: File, to: File) {
        val extractor = MediaExtractor()
        val muxer = MediaMuxer(to.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            extractor.setDataSource(from.path)
            val index = (0 until extractor.trackCount).first {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")
            }
            extractor.selectTrack(index)
            val out = muxer.addTrack(extractor.getTrackFormat(index))
            muxer.start()
            val buffer = ByteBuffer.allocate(256 * 1024)
            val info = MediaCodec.BufferInfo()
            while (true) {
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                info.set(0, size, extractor.sampleTime, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                muxer.writeSampleData(out, buffer, info)
                extractor.advance()
            }
            muxer.stop()
        } finally {
            muxer.release()
            extractor.release()
        }
    }

    private fun safeName(s: String) = s.replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1f]"), " ").replace(Regex("\\s+"), " ").trim(' ', '.', '-').take(120).ifEmpty { "Track $id" }

    private fun info(fraction: Float): ForegroundInfo {
        val manager = app.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW))
        val notification = Notification.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title.ifEmpty { "Downloading" })
            .setProgress(100, (fraction * 100).toInt(), fraction == 0f)
            .setOngoing(true)
            .build()
        return ForegroundInfo(NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    companion object {
        const val ID = "id"
        private const val CHANNEL = "downloads"
        private const val NOTIFICATION = 42
        private const val PARALLEL = 8
        private const val SLICE = 4L * 1024 * 1024
    }
}
