package com.roberrini.sillon

import com.roberrini.sillon.data.Song
import com.roberrini.sillon.data.Track
import com.roberrini.sillon.net.OnlineSong
import com.roberrini.sillon.net.Stations
import com.roberrini.sillon.net.YouTubeMusic
import com.roberrini.sillon.ui.Discover
import com.roberrini.sillon.ui.Recent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class DiscoverTest {
    private fun song(id: Long, title: String, artist: String, album: Long? = null) = Song(Track(id = id, title = title, artist = artist, albumId = album), album?.let { "Album $it" }, null)
    private fun online(title: String, artist: String) = OnlineSong("u/$title", title, artist, 0, null)

    @Test fun recentSongsOfOneAlbumShareACard() {
        val songs = listOf(song(1, "Berghain", "ROSALÍA", 7), song(2, "Reliquia", "ROSALÍA", 7), song(3, "BESO", "ROSALÍA", 8), song(4, "Good Time", "Cage The Elephant"))
        val nts2 = Stations.ntsLive[1]
        // Track 9 has been deleted since.
        val all = Recent.of(listOf("track:4", "track:2", "track:9", "station:nts2", "track:3", "track:1"), songs, mapOf("nts2" to nts2))
        assertEquals(listOf(Recent.One(songs[3]), Recent.OfAlbum(7, "Album 7", "ROSALÍA", null), Recent.Live(nts2), Recent.One(songs[2])), all)
        assertEquals(emptyList<Recent>(), Recent.of(emptyList(), emptyList(), emptyMap()))
    }

    @Test fun suggestionsTakeTurnsAndSkipWhatYouHave() {
        val a = listOf(online("Reliquia", "ROSALÍA"), online("Bachelorette", "Björk"), online("Skyfall", "Adele"))
        val b = listOf(online("reason", "OMAH LAY"), online("Skyfall", "Adele & Someone"))
        val mixed = Discover.mix(listOf(a, b), listOf(song(1, "Reliquia", "ROSALIA, Björk & Yves Tumor")))
        assertEquals(listOf("reason", "Bachelorette", "Skyfall"), mixed.map { it.title })
        assertEquals(2, Discover.mix(listOf(a, b), emptyList(), 2).size)
        assertTrue(Discover.mix(emptyList(), emptyList()).isEmpty())
    }

    @Test fun youTubeMusicLists() {
        assumeTrue(System.getProperty("live") == "true")
        val trending = YouTubeMusic.trending()
        println(trending.take(5))
        assertTrue("${trending.size}", trending.size >= 10 && trending.all { it.title.isNotEmpty() && it.artist.isNotEmpty() && "views" !in it.artist && it.artUrl != null })
        val hit = YouTubeMusic.search("Berghain ROSALÍA").first()
        val radio = YouTubeMusic.radio(hit.id!!)
        println(radio.take(5))
        assertTrue("${radio.size}", radio.size >= 15 && radio.none { hit.id!! in it.url } && radio.all { it.durationMs > 0 && it.artist.isNotEmpty() })
    }
}
