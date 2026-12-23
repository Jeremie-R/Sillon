package com.roberrini.sillon

import com.roberrini.sillon.library.Tidy
import com.roberrini.sillon.net.AlbumLinks
import com.roberrini.sillon.net.YouTubeMusic
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Albums and covers from YouTube Music, and album links from other services. Run with -Plive. */
class AlbumsLiveTest {
    @Test fun songsKnowTheirAlbum() = runBlocking {
        assumeTrue(System.getProperty("live") == "true")
        val song = YouTubeMusic.song("K8v_DaCcORQ")!!
        assertEquals("Midnight City" to "M83", song.title to song.artist)
        assertTrue(song.album.startsWith("Hurry"))
        assertTrue(song.art!!.startsWith("https://"))
        // An ordinary video has no album, so the song is looked up by name.
        assertNull(YouTubeMusic.song("dX3k_QDnzHE"))
        val found = Tidy.find("M83 'Midnight City' Official video", "M83", "https://www.youtube.com/watch?v=dX3k_QDnzHE", 244_000)
        assertEquals("Midnight City", found?.title)
        // A name people gave it: the length and the artist say it is the same song.
        // YouTube Music answers with the song or with its extended version, depending on the moment.
        val named = Tidy.find("HOLY GHOST FIRE", "OMAH LAY", null, 186_000)
        assertTrue("$named", named!!.title.startsWith("HOLY GHOST") && named.album.startsWith("CLARITY OF MIND"))
        assertNotNull(Tidy.find("Midnight City", "M83", null, 244_000))
        assertNull(Tidy.find("A song that nobody made 1234", "Nobody At All 987", null, 200_000))
    }

    @Test fun wholeAlbum() {
        assumeTrue(System.getProperty("live") == "true")
        val hit = YouTubeMusic.albums("Hurry Up, We're Dreaming M83").first()
        val album = YouTubeMusic.album(hit.id)
        println("${album.hit} ${album.songs.size}")
        assertTrue(album.songs.size >= 20 && album.songs.all { it.durationMs > 0 && it.title.isNotEmpty() })
        // The recordings, not the music videos, which the album page links to.
        val rr = YouTubeMusic.album("MPREb_2YvgceuXptN").songs
        assertEquals(listOf("BESO", "VAMPIROS", "PROMESA"), rr.map { it.title })
        for (song in rr) assertEquals(song.title, "RR", YouTubeMusic.song(YouTubeMusic.videoId(song.url)!!)?.album)
    }

    @Test fun links() {
        for (link in listOf("https://www.amazon.com/music/player/albums/B0FXHD7CKY", "https://music.amazon.co.uk/albums/B0FXHD7CKY?ref=x", "https://open.spotify.com/album/4aawyAB9vmqN3uQ7FjRGTy?si=1",
            "https://open.spotify.com/intl-fr/album/4aawyAB9vmqN3uQ7FjRGTy", "https://music.apple.com/us/album/random-access-memories/617154241", "https://music.youtube.com/playlist?list=OLAK5uy_abc")) assertTrue(link, AlbumLinks.isAlbum(link))
        assertTrue(!AlbumLinks.isAlbum("https://music.youtube.com/watch?v=K8v_DaCcORQ"))
    }
}
