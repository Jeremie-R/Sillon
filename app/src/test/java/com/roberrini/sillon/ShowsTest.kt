package com.roberrini.sillon

import com.roberrini.sillon.library.ShowName
import com.roberrini.sillon.library.Shows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ShowsTest {
    private fun filed(title: String, file: String = "", tag: String = "NTS"): List<String> {
        val name = Shows.read(title, tag)
        return listOf(name.show, name.artist, Shows.day(title, file)?.let { Shows.title(name, it) }.orEmpty())
    }

    @Test fun showHostAndDate() {
        assertEquals(listOf("The NTS Breakfast Show", "Flo & NTS", "6 Aug 2025"), filed("The NTS Breakfast Show w- Flo - 2025-8-6"))
        assertEquals(listOf("The NTS Breakfast Show", "Lil C & NTS", "20 Nov 2026"), filed("The NTS Breakfast Show w/ Lil C 201126", "NTS-Breakfast-Lil-C-2026-11-20-96k", "NTS Latest"))
        assertEquals(listOf("The Early Bird Show", "Spirit Blue & MJK & NTS", "17 Dec 2025"), filed("The Early Bird Show w- Spirit Blue & MJK - 2025-12-17"))
        assertEquals(listOf("Pum Pum Power Hour", "Lil C & NTS", "21 Aug 2026"), filed("Pum Pum Power Hour w/ Lil C", "Pum Pum Power Hour w- Lil C (2026-08-21)", "Pum Pum Power Hour w/ Lil C"))
    }

    @Test fun whatTheEpisodeWasAbout() {
        assertEquals(listOf("The NTS Breakfast Show", "Flo & NTS", "17 Dec 2025 – 2025 Retrospective"), filed("The NTS Breakfast Show w- Flo - 2025 Retrospective - 2025-12-17"))
        assertEquals(listOf("FROM THE DEPTHS", "DRAKEFORD & NTS", "1 Dec 2025 – Ode 2 Rosalía"), filed("FROM THE DEPTHS W- DRAKEFORD- Ode 2 Rosalía - 2025-12-1"))
        assertEquals(listOf("NTS Guide to", "NTS", "6 May 2025 – Alté"), filed("NTS Guide to- Alté - 2025-5-6"))
        assertEquals(listOf("Tash LC", "Tash LC & NTS", "30 Sep 2026 – Suma Phayiri"), filed("Suma Phayiri", "Tash LC - Suma Phayiri (2026-09-30)", "Tash LC"))
    }

    @Test fun noHost() {
        assertEquals(listOf("SelassieTBC", "NTS", "31 May 2024"), filed("SelassieTBC-2024-5-31"))
        assertEquals(listOf("Lamin Fofana", "NTS", "28 Oct 2026"), filed("Lamin Fofana  281026", "Lamin-Fofana-2026-10-28", "NTS Latest"))
        assertEquals(listOf("Guests", "Malibu & NTS", "1 Jun 2020"), filed("Malibu", "Guests - Malibu (2020-06-01)", "Guests"))
    }

    @Test fun dates() {
        assertEquals(LocalDate.of(2025, 5, 5), Shows.day("05 May 2025"))
        assertEquals(LocalDate.of(2025, 8, 6), Shows.day("6 Aug 2025 · House · Techno"))
        assertNull(Shows.day("Track 991399"))
        assertTrue(Shows.isDay(Shows.title(ShowName("x"), LocalDate.of(2025, 8, 6))))
        assertFalse(Shows.isDay("6 Underground"))
        assertEquals("Catalogue 991399", Shows.undated("Catalogue 991399"))
    }

    @Test fun aMovedShowKeepsItsName() {
        fun move(title: String, artist: String, from: String?, to: String?, info: String? = null) = Shows.moved(title, artist, info, from, to)
        assertEquals("Platos Combinados", move("15 Dec 2023", "Joe Cotch & NTS", "Platos Combinados", "NTS Unique shows"))
        assertEquals("From The Depths – Ode 2 Rosalía", move("1 Dec 2025 – Ode 2 Rosalía", "Drakeford & NTS", "From The Depths", "NTS Unique shows"))
        assertEquals("Malibu", move("1 Jun 2020", "Malibu & NTS", "Guests", "NTS Guests"))
        assertEquals("Motive", move("30 Sep 2026", "NTS", "Motive", null))
        // Within its own album nothing changes, and back in it the date returns.
        assertEquals("30 Sep 2026", move("30 Sep 2026", "NTS", "Motive", "motive"))
        assertEquals("15 Dec 2023", move("Platos Combinados", "Joe Cotch & NTS", "NTS Unique shows", "Platos Combinados", "15 Dec 2023 · Techno · Club"))
        assertEquals("1 Dec 2025 – Ode 2 Rosalía", move("From The Depths – Ode 2 Rosalía", "Drakeford & NTS", "NTS Unique shows", "From The Depths", "1 Dec 2025 · Leftfield Pop"))
        // Names you gave stay, and so do ordinary songs.
        assertEquals("Machines of Loving Grace", move("Machines of Loving Grace", "Midwife & NTS", "NTS Unique shows", "NTS Guests", "12 Dec 2025 · Ambient"))
        assertEquals("Oi Toli", move("Oi Toli", "merope", "Oi Toli", "Mix"))
        assertEquals("Oi Toli", move("Oi Toli", "merope", "Mix", "Oi Toli"))
    }
}
