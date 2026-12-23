package com.roberrini.sillon

import com.roberrini.sillon.data.ArtistRow
import com.roberrini.sillon.library.Artists
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test fun songsMadeTogetherCountForEach() {
        val rows = listOf(ArtistRow("ROSALÍA", 3, null, null), ArtistRow("Rosalia & Yahritza Y Su Esencia", 1, null, null), ArtistRow("OMAH LAY", 2, null, null))
        assertEquals(listOf("OMAH LAY" to 2, "Rosalia & Yahritza Y Su Esencia" to 1, "ROSALÍA" to 4), Artists.list(rows, emptyMap()).map { it.name to it.count })
        assertTrue(Artists.isBy("ROSALÍA, Björk & Yves Tumor", "Bjork") && Artists.isBy("Flo & NTS", "NTS") && Artists.isBy("", ""))
        assertFalse(Artists.isBy("Flow", "Flo") || Artists.isBy("", "Flo"))
    }

    @Test fun whosePageToGoTo() {
        assertEquals(listOf("ROSALÍA", "Björk", "Yves Tumor", "ROSALÍA, Björk & Yves Tumor"), Artists.choices("ROSALÍA, Björk & Yves Tumor"))
        assertEquals(listOf("Juls", "Oxlade"), Artists.choices("Juls feat. Oxlade"))
        assertEquals(listOf("Frank Ocean", "Kim Burrell"), Artists.choices("Frank Ocean, Kim Burrell"))
        assertEquals(listOf("Flo", "NTS"), Artists.choices("Flo & NTS"))
        assertEquals(listOf("A", "B"), Artists.split("A (ft. B)"))
        for (one in listOf("Tyler, The Creator", "Featherweight", "Malcolm X", "Salt-N-Pepa", "R&B Collective")) assertEquals(listOf(one), Artists.choices(one))
        for (none in listOf("", "Unknown", "Unknown Artist")) assertEquals(none, emptyList<String>(), Artists.choices(none))
    }

    @Test fun renamingOneKeepsTheOther() {
        assertEquals("Florence & NTS", Artists.rename("Flo & NTS", "Flo", "Florence"))
        assertEquals("Flo & NTS Radio", Artists.rename("Flo & NTS", "NTS", "NTS Radio"))
        assertEquals("Adele", Artists.rename("adele", "adele", "Adele"))
    }
}
