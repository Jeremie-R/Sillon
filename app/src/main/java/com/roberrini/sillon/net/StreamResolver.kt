package com.roberrini.sillon.net

import com.roberrini.sillon.data.LibraryDao
import com.roberrini.sillon.data.Track
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

class NotPublishedException : IOException("NTS hasn't put this episode in its archive yet")
class NoMatchException(what: String) : IOException("Couldn't find “$what” online")

/** Turns a saved track into a signed audio address, and remembers it until it is about to expire. */
class StreamResolver(private val dao: LibraryDao) {
    private class Entry(val stream: ResolvedStream, val at: Long)

    private val cache = ConcurrentHashMap<Long, Entry>()

    /** Blocks on the network, so never call it on the main thread. */
    fun resolve(trackId: Long): ResolvedStream {
        cache[trackId]?.let { if (System.currentTimeMillis() - it.at < KEEP_MS) return it.stream }
        val track = dao.trackBlocking(trackId) ?: throw IOException("Track $trackId is gone")
        val stream = Extractor.resolve(audioPage(track))
        cache[trackId] = Entry(stream, System.currentTimeMillis())
        return stream
    }

    fun known(trackId: Long): ResolvedStream? = cache[trackId]?.stream

    fun forget(trackId: Long) {
        cache.remove(trackId)
    }

    private fun audioPage(track: Track): String {
        val url = track.remoteUrl ?: findOnline(track)
        if (NtsApi.parseUrl(url) == null) return url
        return NtsApi.audioUrlBlocking(url) ?: throw NotPublishedException()
    }

    /** A song the Pixel heard has only a name, so look it up once and keep the answer. */
    private fun findOnline(track: Track): String {
        val name = "${track.artist} ${track.title}".trim()
        val hit = Extractor.search(name, limit = 1).firstOrNull() ?: throw NoMatchException(name)
        runBlocking {
            if (dao.trackByRemote(hit.url) == null) {
                dao.track(track.id)?.let {
                    dao.update(it.copy(remoteUrl = hit.url, art = it.art ?: hit.artUrl, durationMs = hit.durationMs))
                }
            }
        }
        return hit.url
    }

    private companion object {
        /** SoundCloud signs for about three hours and YouTube for six. */
        const val KEEP_MS = 90 * 60_000L
    }
}
