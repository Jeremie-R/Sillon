package com.roberrini.sillon

import com.roberrini.sillon.data.ArtistRow
import com.roberrini.sillon.library.Artists
import org.junit.Assert.assertEquals
import org.junit.Test

class ArtistsTest {
    @Test fun hostAndNtsAreTwo() {
        assertEquals(listOf("Flo", "NTS"), Artists.of("Flo & NTS"))
        assertEquals(listOf("Spirit Blue & MJK", "NTS"), Artists.of("Spirit Blue & MJK & NTS"))
        // However you type it.
        for (typed in listOf("Flo / NTS", "Flo, NTS", "Flo/NTS", "Flo; NTS")) assertEquals(typed, listOf("Flo", "NTS"), Artists.of(typed))
        for (whole in listOf("NTS", "Simon & Garfunkel", "ROSALÍA, Björk & Yves Tumor", "Earth, Wind & Fire", "VENTS", "Flo & VENTS", "")) assertEquals(listOf(whole), Artists.of(whole))
    }

    @Test fun oneRowPerArtist() {
        val rows = listOf(ArtistRow("Flo & NTS", 2, null, "flo"), ArtistRow("NTS", 5, null, null), ArtistRow("adele", 1, null, "a"), ArtistRow("Flo", 1, null, null))
        assertEquals(
            listOf(ArtistRow("adele", 1, null, "a"), ArtistRow("Flo", 3, "own", "flo"), ArtistRow("NTS", 7, null, "flo")),
            Artists.list(rows, mapOf("Flo" to "own")),
        )
    }

    @Test fun renamingOneKeepsTheOther() {
        assertEquals("Florence & NTS", Artists.rename("Flo & NTS", "Flo", "Florence"))
        assertEquals("Flo & NTS Radio", Artists.rename("Flo & NTS", "NTS", "NTS Radio"))
        assertEquals("Adele", Artists.rename("adele", "adele", "Adele"))
    }
}
