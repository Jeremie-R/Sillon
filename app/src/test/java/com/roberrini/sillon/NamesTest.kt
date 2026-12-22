package com.roberrini.sillon

import com.roberrini.sillon.library.HeardListener
import com.roberrini.sillon.library.Tidy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NamesTest {
    @Test fun nowPlayingNotification() {
        assertEquals("Stand by Me" to "Ben E. King", HeardListener.parse("Stand by Me by Ben E. King"))
        assertEquals("La vie en rose" to "Édith Piaf", HeardListener.parse("La vie en rose par Édith Piaf"))
        assertEquals("Neuland" to "Tale Of Us", HeardListener.parse("„Neuland“ von Tale Of Us"))
        assertNull(HeardListener.parse("Now Playing is on"))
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
