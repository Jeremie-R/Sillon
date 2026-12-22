package com.roberrini.sillon

import com.roberrini.sillon.data.Song
import com.roberrini.sillon.data.Track
import com.roberrini.sillon.library.Doubles
import org.junit.Assert.assertEquals
import org.junit.Test

class DoublesTest {
    private var id = 0L
    private fun file(title: String, show: String?, artist: String) = Song(Track(id = ++id, title = title, artist = artist, localUri = "content://$id"), show, null)
    private fun episode(title: String, day: String) = Song(Track(id = ++id, kind = Track.EPISODE, title = title, artist = "NTS", remoteUrl = "https://$id", info = "$day · Ambient"), null, null)
    private fun pairs(files: List<Song>, episodes: List<Song>) = Doubles.find(files, episodes).map { (f, e) -> files.indexOf(f) to episodes.indexOf(e) }
    private fun isSame(file: Song, episode: Song) = pairs(listOf(file), listOf(episode)).size == 1

    @Test fun theSameShow() {
        assertEquals(true, isSame(file("6 Aug 2025", "The NTS Breakfast Show", "Flo & NTS"), episode("The NTS Breakfast Show w/ Flo", "6 Aug 2025")))
        assertEquals(true, isSame(file("1 Dec 2025 – Ode 2 Rosalía", "From The Depths", "Drakeford & NTS"), episode("FROM THE DEPTHS W/ DRAKEFORD: Ode 2 Rosalía", "1 Dec 2025")))
        assertEquals(true, isSame(file("6 May 2025 – Alté", "NTS Guide to", "NTS"), episode("NTS Guide to: Alté", "6 May 2025")))
        assertEquals(true, isSame(file("31 May 2024", "SelassieTBC", "NTS"), episode("Selassie TBC", "31 May 2024")))
        // Named after the guest or the topic alone.
        assertEquals(true, isSame(file("1 Apr 2026", "Guests", "Vivendii Sound & NTS"), episode("Vivendii Sound", "1 Apr 2026")))
        assertEquals(true, isSame(file("30 Sep 2026 – Suma Phayiri", "Tash LC", "Tash LC & NTS"), episode("Suma Phayiri", "30 Sep 2026")))
        // The file doesn't say who the host was, or hasn't been tidied up yet.
        assertEquals(true, isSame(file("24 Aug 2026", "Melodies International", "NTS"), episode("Melodies International w/ Seiji Ono", "24 Aug 2026")))
        assertEquals(true, isSame(file("Pum Pum Power Hour w- Lil C (2026-08-21)", null, "NTS"), episode("Pum Pum Power Hour w/ Lil C", "21 Aug 2026")))
    }

    @Test fun anotherShow() {
        val flo = file("6 Aug 2025", "The NTS Breakfast Show", "Flo & NTS")
        for ((title, day) in listOf(
            "The NTS Breakfast Show w/ Flo" to "7 Aug 2025", "The NTS Breakfast Show w/ Lil C" to "6 Aug 2025",
            "Flo" to "6 Aug 2025", "The Early Bird Show w/ Flo" to "6 Aug 2025",
        )) assertEquals(title, false, isSame(flo, episode(title, day)))
        assertEquals(false, isSame(file("6 May 2025 – Alté", "NTS Guide to", "NTS"), episode("NTS Guide to: Ambient", "6 May 2025")))
        assertEquals(false, isSame(file("Good Time", "Thank You, Happy Birthday", "Cage The Elephant"), episode("Good Time", "6 May 2025")))
    }

    @Test fun eachOnlyOnce() {
        val files = listOf(file("12 Dec 2025", "Freewater", "WEAREALLCHEMICALS & NTS"), file("12 Dec 2025", "Pum Pum Power Hour", "Amazon & NTS"), file("12 Dec 2025", "Freewater", "WEAREALLCHEMICALS & NTS"))
        val episodes = listOf(episode("Pum Pum Power Hour w/ Amazon", "12 Dec 2025"), episode("Freewater w/ WEAREALLCHEMICALS", "12 Dec 2025"))
        assertEquals(listOf(0 to 1, 1 to 0), pairs(files, episodes))
        // It could be either, so it is neither.
        assertEquals(emptyList<Any>(), pairs(listOf(file("6 May 2025", "NTS Guide to", "NTS")), listOf(episode("NTS Guide to: Alté", "6 May 2025"), episode("NTS Guide to: Dub", "6 May 2025"))))
    }
}
