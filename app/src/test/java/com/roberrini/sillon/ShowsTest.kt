package com.roberrini.sillon

import com.roberrini.sillon.library.ShowName
import com.roberrini.sillon.library.Shows
import com.roberrini.sillon.library.Wish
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

    @Test fun modelAnswers() {
        assertEquals(Triple("6 Aug 2025", "Flo & NTS", "The Breakfast Show"), Wish.read("title: 6 Aug 2025\nartist: Flo & NTS\nalbum: The Breakfast Show"))
        assertEquals(Triple("Deeper", "", ""), Wish.read("**title:** Deeper\n**artist:**\n**album:**"))
        assertNull(Wish.read("I can't do that."))
    }
}
