package com.roberrini.sillon

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.roberrini.sillon.data.Album
import com.roberrini.sillon.data.Song
import com.roberrini.sillon.data.Track
import com.roberrini.sillon.library.Explore
import com.roberrini.sillon.library.Shows
import com.roberrini.sillon.net.AlbumHit
import com.roberrini.sillon.net.OnlineAlbum
import com.roberrini.sillon.net.OnlineSong
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** What NTS knows about artists and shows, and filling up an album. For an empty test phone with a connection. */
@RunWith(AndroidJUnit4::class)
class ExploreNtsTest {
    private val app = ApplicationProvider.getApplicationContext<App>()
    private val dao = app.dao

    private fun show(title: String, artist: String, album: String, url: String? = null) =
        Song(Track(title = title, artist = artist, durationMs = 3_600_000, localUri = "content://1", remoteUrl = url?.let { "https://www.nts.live/shows/$it" }), album, null)

    @Test fun whoPlayedThem() = runBlocking {
        val played = app.explore.played("Space Afrika")
        println("SILLON played ${played.map { it.episode.title + " | " + it.episode.date + " | " + it.songs }}")
        assertTrue("${played.size}", played.size >= 3 && played.all { it.songs.isNotEmpty() && it.episode.audioUrl != null })
        assertEquals(played.map { Shows.day(it.episode.date) }.sortedByDescending { it }, played.map { Shows.day(it.episode.date) })
        assertEquals(listOf("space-afrika"), app.explore.shows("Space Afrika").map { it.alias })
        assertTrue(app.explore.shows("Malibu").any { it.alias == "malibu" })
        assertTrue(app.explore.shows("Lil C").all { "Lil C" in it.title })
        assertTrue(app.explore.played("Nobody At All 98765").isEmpty())
        val mixed = app.explore.playing(listOf("Juls", "Malibu", "Oliver Coates"), setOf(played.first().episode.url))
        println("SILLON mixed ${mixed.map { it.episode.title + " | " + it.songs }}")
        assertTrue(mixed.size >= 4 && mixed.flatMap { it.songs }.toSet().size >= 2)
        // A host's name can be anybody's on YouTube Music.
        assertNull(app.explore.artist("Flo", null, null, host = true))
    }

    @Test fun otherEpisodesOfAShow() = runBlocking {
        val birch = app.explore.episodes(Album(id = 91, title = "Ambient Abracadabra", artist = "NTS"), listOf(show("28 Jul 2025", "Sofie Birch & NTS", "Ambient Abracadabra", "sofie-birch/episodes/sofie-birch-28th-july-2025")))!!
        assertEquals("sofie-birch", birch.shows.single().alias)
        assertTrue(birch.episodes.size >= 5)
        // Only files: found by name, and each host has their own show.
        val breakfast = app.explore.episodes(Album(id = 92, title = "The NTS Breakfast Show", artist = "NTS"), listOf(show("8 Nov 2026", "Flo & NTS", "The NTS Breakfast Show"), show("1 Oct 2026", "Louise Chen & NTS", "The NTS Breakfast Show")))
        println("SILLON breakfast ${breakfast?.shows?.map { it.alias + " " + it.title }} ${breakfast?.episodes?.take(4)?.map { it.title + it.date }}")
        assertTrue(breakfast!!.shows.any { it.alias == "the-breakfast-show-flo" })
        // An album of many shows has no "other episodes".
        assertNull(app.explore.episodes(Album(id = 93, title = "NTS Unique shows", artist = "NTS"), listOf(show("Heaven is in You", "ADAB & NTS", "NTS Unique shows"))))
    }

    @Test fun fillingAnAlbumKeepsYourOrder() = runBlocking {
        val songs = listOf("One", "Two", "Three", "Four").mapIndexed { i, title -> OnlineSong("https://www.youtube.com/watch?v=test000000$i", title, "Them", 100_000, null) }
        val online = OnlineAlbum(AlbumHit("MPREtest", "Numbers", "Them", "", null), songs)
        val album = dao.insert(Album(title = "Numbers", artist = "Them"))
        val other = dao.insert(Album(title = "Elsewhere", artist = "Them"))
        val four = dao.insert(Track(title = "Four", artist = "Them", albumId = album, albumPos = 0, localUri = "content://four"))
        val two = dao.insert(Track(title = "two", artist = "Them", albumId = album, albumPos = 1, localUri = "content://two"))
        val filed = dao.insert(Track(title = "Three", artist = "Them", albumId = other, remoteUrl = songs[2].url))
        val ids = app.library.fill(album, online, listOf(songs[0], songs[2]))
        assertEquals(2, ids.size)
        assertEquals(filed, ids[1])
        assertEquals(other, dao.track(filed)!!.albumId)
        assertEquals(listOf("One", "Four", "two"), dao.inAlbum(album).first().map { it.title })
        assertEquals(listOf(0, 1, 2), dao.inAlbum(album).first().map { it.track.albumPos })
        // Once more changes nothing.
        app.library.fill(album, online, listOf(songs[0]))
        assertEquals(listOf(ids[0], four, two), dao.inAlbum(album).first().map { it.id })
        assertTrue(Explore.missing(online, dao.inAlbum(album).first()).map { it.value.title } == listOf("Three"))
        for (id in listOf(ids[0], four, two, filed)) dao.deleteTracks(listOf(id))
        dao.deleteAlbum(album)
        dao.deleteAlbum(other)
    }
}
