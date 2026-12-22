package com.roberrini.sillon.net

import com.roberrini.sillon.data.LibraryDao
import com.roberrini.sillon.data.Track
import kotlinx.coroutines.runBlocking
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

class NotPublishedException : IOException("NTS hasn't put this episode in its archive yet")
class NotOfferedException : IOException("YouTube asks for a sign-in for this one, and has no other upload of it")
class NoMatchException(what: String) : IOException("Couldn't find “$what” online")

/** Turns a saved track into a signed audio address, and remembers it until it is about to expire. */
class StreamResolver(private val dao: LibraryDao) {
    private class Entry(val stream: ResolvedStream, val at: Long)

    private val cache = ConcurrentHashMap<Long, Entry>()

    /** Blocks on the network, so never call it on the main thread. */
    fun resolve(trackId: Long): ResolvedStream {
        cache[trackId]?.let { if (System.currentTimeMillis() - it.at < KEEP_MS) return it.stream }
        val track = dao.trackBlocking(trackId) ?: throw IOException("Track $trackId is gone")
        val stream = track.remoteUrl?.let { url ->
            runCatching { Extractor.resolve(audioPage(url)) }.getOrElse { e ->
                // Some uploads need a sign-in, or are gone. Often the same song is there once more.
                if (e !is ContentNotAvailableException || NtsApi.parseUrl(url) != null) throw e
                runCatching { findOnline(track, except = url) }.getOrElse { throw NotOfferedException() }
            }
        } ?: findOnline(track)
        cache[trackId] = Entry(stream, System.currentTimeMillis())
        return stream
    }

    fun known(trackId: Long): ResolvedStream? = cache[trackId]?.stream

    fun forget(trackId: Long) {
        cache.remove(trackId)
    }

    private fun audioPage(url: String): String {
        if (NtsApi.parseUrl(url) == null) return url
        return NtsApi.audioUrlBlocking(url) ?: throw NotPublishedException()
    }

    /** A song the Pixel heard has only a name, so look it up once and keep the first match that plays. */
    private fun findOnline(track: Track, except: String? = null): ResolvedStream {
        val name = "${track.artist} ${track.title}".trim()
        val first = Extractor.search(name, limit = 1).firstOrNull() ?: throw NoMatchException(name)
        var problem: Exception? = null
        // The first match is trusted. Some of those need a sign-in, and then a video of the same song will do.
        val length = track.durationMs.takeIf { except != null && it > 0 } ?: first.durationMs
        val others = sequence { yieldAll(Extractor.search(name, limit = 8, videos = true).filter { sameSong(track, length, it) }.take(3)) }
        for (hit in sequenceOf(first) + others) {
            if (hit.url == except || except != null && !sameSong(track, length, hit)) continue
            val stream = try {
                Extractor.resolve(hit.url)
            } catch (e: ContentNotAvailableException) {
                problem = problem ?: e
                continue
            }
            runBlocking {
                if (dao.trackByRemote(hit.url) == null) {
                    dao.track(track.id)?.let { dao.update(it.copy(remoteUrl = hit.url, art = it.art ?: hit.artUrl.takeIf { _ -> it.albumId == null }, durationMs = hit.durationMs)) }
                }
            }
            return stream
        }
        throw problem ?: NoMatchException(name)
    }

    companion object {
        /** SoundCloud signs for about three hours and YouTube for six. */
        private const val KEEP_MS = 90 * 60_000L

        /** Both names have to be there, and about the same length, or it's a cover, a remix or a ten hour loop. */
        fun sameSong(track: Track, durationMs: Long, hit: OnlineSong): Boolean {
            fun plain(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
            val (title, artist, by) = Triple(plain(track.title), plain(track.artist), plain(hit.artist))
            return title.isNotEmpty() && artist.isNotEmpty() && title in plain(hit.title) &&
                (artist in plain(hit.title) + by || by.isNotEmpty() && by in artist) && abs(hit.durationMs - durationMs) < 10_000
        }
    }
}
