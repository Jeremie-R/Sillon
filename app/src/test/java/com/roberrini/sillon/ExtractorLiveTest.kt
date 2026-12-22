package com.roberrini.sillon

import com.roberrini.sillon.net.Extractor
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
