package com.roberrini.sillon

import com.roberrini.sillon.net.Extractor
import com.roberrini.sillon.net.Http
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Talks to the real sites: run with -Plive when an episode or a song stops playing. */
class ExtractorLiveTest {
    @Test fun ntsEpisode() {
        assumeTrue(System.getProperty("live") == "true")
        val s = Extractor.resolve("https://soundcloud.com/user-202286394-991268468/high-jazz-w-ill-dubio-220426?utm_medium=api&utm_campaign=social_sharing&utm_source=id_314736")
        println("NTS -> hls=${s.hls} ${s.bitrateKbps}k ${s.durationMs}ms ${s.title} ${s.url.take(140)}")
        assertTrue(s.bitrateKbps >= 128)
    }

    /** Without the check in Extractor, about one in four of these stops after 80 seconds with a 403. */
    @Test fun youtubeServesWholeSongs() {
        assumeTrue(System.getProperty("live") == "true")
        for (id in listOf("9rD3zdscDRQ", "FhKBbsTspJA", "LfgNorryffc", "J7p4bzqLvCw", "dBTs2rqiMVc", "HTAXAjkVhxs", "Tb0MC0jFv6M", "7m1L5fdUAXM")) {
            val start = System.currentTimeMillis()
            val s = Extractor.resolve("https://music.youtube.com/watch?v=$id")
            val took = System.currentTimeMillis() - start
            val size = s.url.substringAfter("clen=").substringBefore("&").toLong()
            for (from in listOf(0, size / 2, size - 1000)) {
                val request = okhttp3.Request.Builder().url(s.url).header("User-Agent", Http.USER_AGENT).header("Range", "bytes=$from-${from + 500}").build()
                assertEquals("$id at $from of $size", 206, Http.client.newCall(request).execute().use { it.code })
            }
            println("whole: $id in ${took}ms")
        }
    }

    @Test fun youtubeSong() {
        assumeTrue(System.getProperty("live") == "true")
        val hits = Extractor.search("Herbie Hancock Speak Like A Child")
        hits.take(4).forEach { println("YT hit $it") }
        val s = Extractor.resolve(hits.first().url)
        println("YT -> hls=${s.hls} ${s.bitrateKbps}k ${s.title} / ${s.artist} ${s.url.take(120)}")
        val r = Extractor.resolve("https://www.youtube.com/watch?v=XQOz0vpFKKc")
        println("YT2 -> hls=${r.hls} ${r.bitrateKbps}k ${r.title} / ${r.artist}")
    }
}
