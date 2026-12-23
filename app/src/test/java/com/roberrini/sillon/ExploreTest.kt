package com.roberrini.sillon

import com.roberrini.sillon.data.Album
import com.roberrini.sillon.data.Song
import com.roberrini.sillon.data.Track
import com.roberrini.sillon.library.Explore
import com.roberrini.sillon.net.AlbumHit
import com.roberrini.sillon.net.OnlineAlbum
import com.roberrini.sillon.net.OnlineSong
import com.roberrini.sillon.net.YouTubeMusic
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class ExploreTest {
    private fun song(title: String, artist: String, url: String? = null, file: String? = "content://1", ms: Long = 200_000) =
        Song(Track(title = title, artist = artist, remoteUrl = url, localUri = file, durationMs = ms), "Album", null)

    private fun online(title: String, artist: String = "ROSALÍA", id: String = "aaaaaaaaaaa") = OnlineSong("https://www.youtube.com/watch?v=$id", title, artist, 200_000, null)

    @Test fun namesOfOneSong() {
        for ((a, b) in listOf("Oi Toli" to "Oi Toli (with Shahzad Ismaily) (feat. Laraaji)", "BESO" to "Beso", "La Perla" to "La Perla (feat. Yahritza Y Su Esencia)", "Deep Blue Day" to "Deep Blue Day (2019 Remaster)", "By This River" to "By This River - 2004 Digital Remaster"))
            assertTrue("$a / $b", Explore.sameSong(a, b))
        for ((a, b) in listOf("Reliquia" to "Reliquia (Live)", "Berghain" to "Berghain (Remix)", "" to "")) assertFalse("$a / $b", Explore.sameSong(a, b))
        assertEquals("(feat. Nobody)", Explore.bare("(feat. Nobody)"))
        assertTrue(Explore.sameArtist("ROSALÍA", "Rosalia & Rauw Alejandro") && Explore.sameArtist("", "Juls"))
        assertFalse(Explore.sameArtist("Malibu", "Malibu Babie"))
    }

    @Test fun whatAnAlbumStillHas() {
        val album = OnlineAlbum(AlbumHit("MPRE1", "RR", "ROSALÍA & Rauw Alejandro", "", null), listOf(online("BESO", id = "bbbbbbbbbbb"), online("VAMPIROS", id = "ccccccccccc"), online("PROMESA", id = "ddddddddddd")))
        // One by its name, one by its link, whatever it is called.
        val mine = listOf(song("Beso", "ROSALÍA"), song("Third one", "ROSALÍA", "https://music.youtube.com/watch?v=ddddddddddd"))
        assertEquals(listOf(1 to "VAMPIROS"), Explore.missing(album, mine).map { it.index to it.value.title })
        assertEquals(emptyList<Any>(), Explore.missing(album, mine + song("Vampiros", "ROSALÍA")))
        val library = listOf(song("Vampiros", "Someone Else"), song("VAMPIROS", "ROSALÍA", file = null), song("Vampiros", "Rauw Alejandro & ROSALÍA"))
        assertEquals("Rauw Alejandro & ROSALÍA", Explore.own(album.songs[1], library)?.artist)
        assertNull(Explore.own(album.songs[0], library))
    }

    @Test fun newSongsGoWhereTheAlbumHasThem() {
        assertEquals(listOf("1", "2", "3", "4", "5"), Explore.placed(listOf("2" to 1, "4" to 3), listOf("5" to 4, "1" to 0, "3" to 2)))
        // Your own order stays, and so does a song that the album doesn't have.
        assertEquals(listOf("2", "4", "mine", "3", "5"), Explore.placed(listOf("4" to 3, "mine" to null, "3" to 2), listOf("2" to 1, "5" to 4)))
        assertEquals(listOf("mine", "1"), Explore.placed(listOf("mine" to null), listOf("1" to 0)))
        assertEquals(listOf("1"), Explore.placed(emptyList(), listOf("1" to 0)))
    }

    @Test fun showsWithMostOfYourArtistsComeFirst() {
        val found = listOf("Juls" to listOf("a", "b", "b"), "Malibu" to listOf("c", "b"), "MIKE" to listOf("d", "e", "a"))
        assertEquals(listOf("a" to listOf("Juls", "MIKE"), "b" to listOf("Juls", "Malibu"), "c" to listOf("Malibu"), "d" to listOf("MIKE")), Explore.rank(found, setOf("e")).toList())
        assertTrue(Explore.rank(emptyList(), emptySet()).isEmpty())
    }

    @Test fun artistsOnYouTubeMusic() = runBlocking {
        assumeTrue(System.getProperty("live") == "true")
        val rosalia = Explore().artist("Rosalia", "Berghain", null)!!
        println("${rosalia.hit} ${rosalia.songs.take(2)} ${rosalia.albums.take(3)} ${rosalia.singles.take(2)} ${rosalia.similar.take(2)}")
        assertEquals("ROSALÍA", rosalia.hit.name)
        assertTrue(rosalia.songs.size >= 3 && rosalia.songs.all { YouTubeMusic.videoId(it.url) != null && it.title.isNotEmpty() && it.artist.isNotEmpty() && "plays" !in it.artist })
        assertTrue(rosalia.albums.any { it.title.startsWith("LUX") } && rosalia.albums.all { it.id.startsWith("MPRE") && it.art != null && it.line.isNotEmpty() })
        assertTrue(rosalia.singles.isNotEmpty() && rosalia.similar.isNotEmpty() && rosalia.hit.art!!.startsWith("https://"))
        // The second name in a credit, and a song by several.
        assertEquals("Björk", Explore().artist("Bjork", "Berghain", null)?.hit?.name)
        assertNull(Explore().artist("Nobody At All 98765", "A song that nobody made 1234", null))
    }

    @Test fun theRealAlbumBehindYours() = runBlocking {
        assumeTrue(System.getProperty("live") == "true")
        val rr = Explore().album(Album(id = 1, title = "RR", artist = "ROSALÍA"), listOf(song("BESO", "ROSALÍA & Rauw Alejandro")))!!
        println("${rr.hit} ${rr.artists} ${rr.songs.map { it.title }}")
        assertEquals(listOf("VAMPIROS", "PROMESA"), Explore.missing(rr, listOf(song("BESO", "ROSALÍA"))).map { it.value.title })
        assertTrue(rr.artists.any { it.name == "ROSALÍA" && it.id.startsWith("UC") })
        // A folder of your own that has the name of a real album, and one that hasn't.
        assertNull(Explore().album(Album(id = 2, title = "LUX", artist = "ROSALÍA"), listOf(song("My own recording 1234", "Me"))))
        assertNull(Explore().album(Album(id = 3, title = "Running program 98765", artist = ""), listOf(song("Good Time", "Cage The Elephant"))))
        assertNull(Explore().album(Album(id = 4, title = "Motive", artist = "NTS"), listOf(song("30 Sep 2026", "NTS"))))
    }
}
