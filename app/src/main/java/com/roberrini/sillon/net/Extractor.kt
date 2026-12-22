package com.roberrini.sillon.net

import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.IOException

/** A playable address behind a web page. It is signed, so it goes stale after a while. */
data class ResolvedStream(
    val url: String,
    val hls: Boolean,
    val bitrateKbps: Int,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val artUrl: String?,
)

data class OnlineSong(
    val url: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val artUrl: String?,
)

/**
 * Finds the audio behind a SoundCloud page (where NTS keeps its archive) or a YouTube page.
 * All calls block: run them on an IO thread.
 */
object Extractor {
    private const val TRIES = 6
    private val ready by lazy { NewPipe.init(OkDownloader) }

    /**
     * YouTube cuts off a good part of the addresses it gives out after about 80 seconds of music, and those never
     * recover. Asking for the last byte shows which kind it is, and the next address is usually a whole one.
     */
    fun resolve(pageUrl: String): ResolvedStream {
        repeat(TRIES - 1) { find(pageUrl).let { if (isWhole(it)) return it } }
        return find(pageUrl)
    }

    private fun isWhole(stream: ResolvedStream): Boolean {
        val size = Regex("[?&]clen=(\\d+)").find(stream.url)?.groupValues?.get(1)?.toLongOrNull()
        if (stream.hls || size == null) return true
        val last = okhttp3.Request.Builder().url(stream.url).header("User-Agent", Http.USER_AGENT).header("Range", "bytes=${size - 1}-").build()
        // Without an answer it could be fine. The player or the download will find out.
        return runCatching { Http.client.newCall(last).execute().use { it.code != 403 } }.getOrDefault(true)
    }

    private fun find(pageUrl: String): ResolvedStream {
        ready
        val info = StreamInfo.getInfo(NewPipe.getServiceByUrl(pageUrl), pageUrl.substringBefore("?utm_"))
        val best = pick(info.audioStreams) ?: throw IOException("No playable audio at $pageUrl")
        return ResolvedStream(
            url = best.content,
            hls = best.deliveryMethod == DeliveryMethod.HLS,
            bitrateKbps = best.averageBitrate,
            title = info.name,
            artist = info.uploaderName.orEmpty().removeSuffix(" - Topic"),
            durationMs = info.duration * 1000,
            artUrl = info.thumbnails.maxByOrNull { it.height }?.url,
        )
    }

    fun search(query: String, limit: Int = 12, videos: Boolean = false): List<OnlineSong> {
        ready
        val yt = ServiceList.YouTube
        fun run(filter: String) = SearchInfo.getInfo(yt, yt.searchQHFactory.fromQuery(query, listOf(filter), ""))
            .relatedItems.filterIsInstance<StreamInfoItem>()

        // YouTube Music has clean titles and square covers. Plain videos cover what it lacks.
        val items = (if (videos) emptyList() else runCatching { run("music_songs") }.getOrDefault(emptyList())).ifEmpty { run("videos") }
        return items.take(limit).map {
            OnlineSong(
                url = it.url,
                title = it.name,
                artist = it.uploaderName.orEmpty().removeSuffix(" - Topic"),
                durationMs = it.duration.coerceAtLeast(0) * 1000,
                artUrl = it.thumbnails.maxByOrNull { t -> t.height }?.url?.let(::largeCover),
            )
        }
    }

    /** AAC first: it plays everywhere, casts everywhere and keeps its tags. Then the highest bitrate. */
    private fun pick(streams: List<AudioStream>): AudioStream? = streams
        .filter { it.isUrl && (it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP || it.deliveryMethod == DeliveryMethod.HLS) }
        .maxWithOrNull(
            compareBy<AudioStream> { if (isAac(it)) 1 else 0 }
                .thenBy { it.averageBitrate }
                .thenBy { if (it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP) 1 else 0 },
        )

    private fun isAac(s: AudioStream) = s.format?.suffix == "m4a"

    /** Google serves these covers at whatever size the URL asks for. */
    private fun largeCover(url: String) = url.replace(Regex("=w\\d+-h\\d+"), "=w800-h800")
}

private object OkDownloader : Downloader() {
    override fun execute(request: Request): Response {
        val method = request.httpMethod()
        val body = request.dataToSend()?.toRequestBody()
            ?: if (method == "POST") ByteArray(0).toRequestBody() else null
        val builder = okhttp3.Request.Builder().url(request.url()).method(method, body)
            .header("User-Agent", Http.USER_AGENT)
        request.headers().forEach { (name, values) ->
            builder.removeHeader(name)
            values.forEach { builder.addHeader(name, it) }
        }
        Http.client.newCall(builder.build()).execute().use { r ->
            if (r.code == 429) throw ReCaptchaException("Too many requests", request.url())
            return Response(r.code, r.message, r.headers.toMultimap(), r.body.string(), r.request.url.toString())
        }
    }
}
