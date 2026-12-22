package com.roberrini.sillon

import com.roberrini.sillon.data.Song
import com.roberrini.sillon.data.Track
import com.roberrini.sillon.library.Screenshots
import com.roberrini.sillon.library.SongName
import com.roberrini.sillon.library.Tidy
import com.roberrini.sillon.net.Match
import com.roberrini.sillon.net.OnlineSong
import com.roberrini.sillon.net.StreamResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class NamesTest {
    @Test fun sharedFromNowPlaying() {
        assertEquals(SongName("Stand by Me", "Ben E. King"), Screenshots.shared("Stand by Me by Ben E. King"))
        assertEquals(SongName("La vie en rose", "Édith Piaf"), Screenshots.shared("La vie en rose par Édith Piaf"))
        assertEquals(SongName("Neuland", "Tale Of Us"), Screenshots.shared("„Neuland“ von Tale Of Us"))
        assertNull(Screenshots.shared("Now Playing is on"))
    }

    @Test fun aVideoMustBeTheSameSong() {
        fun same(title: String, artist: String, video: String, by: String, seconds: Long) =
            StreamResolver.sameSong(Track(title = title, artist = artist), 244_000, OnlineSong("", video, by, seconds * 1000, null))
        assertTrue(same("Midnight City", "M83", "M83 'Midnight City' Official video", "M83", 244))
        assertTrue(same("Midnight City", "M83", "M83 - Midnight City", "MusicIsLife", 242))
        assertTrue(same("Moth Hour", "Theo Marin feat. Ilse Aoki", "Moth Hour", "Theo Marin", 240))
        assertFalse(same("Midnight City", "M83", "M83 - Midnight City (10 HOURS PERFECT LOOP)", "V_Aces_", 36_001))
        assertFalse(same("Midnight City", "M83", "Midnight City", "Borealis", 244))
        assertFalse(same("Speak Like A Child", "Herbie Hancock", "The Sorcerer", "Herbie Hancock", 244))
    }

    @Test fun downloadedFileNames() {
        assertEquals("Nelson Freitas ft Kaysha" to "Deeper", Tidy.split("Nelson Freitas ft Kaysha - Deeper (Lyrics).mp3", ""))
        assertEquals("Neyna" to "Nha Mos", Tidy.split("Neyna - Nha Mos (Prod ByFelino)", ""))
        assertEquals("Herbie Hancock" to "Speak Like A Child", Tidy.split("Speak Like A Child", "Herbie Hancock"))
        // A dash that belongs to the title stays.
        assertEquals("Miles Davis" to "So What - Live", Tidy.split("So What - Live", "Miles Davis"))
        // Real brackets stay too.
        assertEquals("Time (You and I)", Tidy.clean("Time (You and I)"))
    }

    @Test fun keepsNamesThatAreFine() {
        fun named(title: String, artist: String, found: Match?) =
            Tidy.named(Song(Track(title = title, artist = artist), null, null), found, null).let { "${it.title} | ${it.artist} | ${it.album}" }
        assertEquals("Oi Toli | merope | Oi Toli", named("Oi Toli", "merope", Match("Oi Toli (with Bert Cools)", "merope", "Oi Toli (with Bert Cools & Others)", null)))
        assertEquals("BESO | ROSALÍA | RR", named("BESO", "ROSALÍA", Match("BESO", "ROSALÍA & Rauw Alejandro", "RR", null)))
        assertEquals("Midnight City | M83 | Hurry up", named("M83 'Midnight City' Official video", "M83", Match("Midnight City", "M83", "Hurry up", null)))
        assertEquals("Deeper | Nelson Freitas | ", named("Nelson Freitas - Deeper (Lyrics).mp3", "", null))
    }

    @Test fun searchesYourSongs() {
        val song = Song(Track(title = "Mio Cristo Piange Diamanti", artist = "ROSALÍA"), "LUX", null)
        for (q in listOf("rosalia lux", "Rosalía", "diamanti mio", "lux cristo")) assertTrue(q, Tidy.matches(song, q))
        for (q in listOf("rosalia motomami", " - ", "björk")) assertFalse(q, Tidy.matches(song, q))
    }
}
