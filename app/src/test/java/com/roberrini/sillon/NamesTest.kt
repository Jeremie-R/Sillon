package com.roberrini.sillon

import com.roberrini.sillon.library.Screenshots
import com.roberrini.sillon.library.SongName
import com.roberrini.sillon.library.Tidy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NamesTest {
    @Test fun sharedFromNowPlaying() {
        assertEquals(SongName("Stand by Me", "Ben E. King"), Screenshots.shared("Stand by Me by Ben E. King"))
        assertEquals(SongName("La vie en rose", "Édith Piaf"), Screenshots.shared("La vie en rose par Édith Piaf"))
        assertEquals(SongName("Neuland", "Tale Of Us"), Screenshots.shared("„Neuland“ von Tale Of Us"))
        assertNull(Screenshots.shared("Now Playing is on"))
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
}
