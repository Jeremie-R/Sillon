package com.roberrini.sillon

import com.roberrini.sillon.library.Screenshots
import com.roberrini.sillon.library.SongName
import com.roberrini.sillon.library.TextLine
import org.junit.Assert.assertEquals
import org.junit.Test

/** Positions as on a 1080 wide screenshot of Now Playing. */
class ScreenshotsTest {
    private fun row(y: Int, title: String, below: String) =
        listOf(TextLine(title, 252, y, 252 + title.length * 20, y + 38), TextLine(below, 253, y + 48, 253 + below.length * 17, y + 80))

    private val heading = listOf(TextLine("9:35", 92, 60, 150, 90), TextLine("Favorites", 72, 215, 280, 260))

    @Test fun `titles and artists, without times or headings`() {
        val lines = heading + TextLine("Today", 64, 590, 140, 620) + row(720, "YOLO", "The Lonely Island • 9:34 PM") +
            row(935, "Sunshine", "OneRepublic • Mar 2, 9:31 PM") + row(1150, "La nuit je mens", "Alain Bashung · 2 mars, 21:31") + row(1365, "99 Luftballons", "Nena")
        assertEquals(
            listOf(SongName("YOLO", "The Lonely Island"), SongName("Sunshine", "OneRepublic"), SongName("La nuit je mens", "Alain Bashung"), SongName("99 Luftballons", "Nena")),
            Screenshots.songs(lines.shuffled(), 1080),
        )
    }

    @Test fun `a time on its own line, in pieces, or without the dot`() {
        val third = row(720, "Good Time", "Cage The Elephant") + TextLine("Mon, Mar 2, 9:20 PM", 252, 808, 560, 838)
        val pieces = listOf(TextLine("Mirrors", 252, 1000, 380, 1038), TextLine("Dayvi", 252, 1048, 340, 1080), TextLine("• 9:29 PM", 352, 1048, 500, 1080))
        val noDot = row(1200, "24K Magic", "Bruno Mars 9:12 PM")
        assertEquals(
            listOf(SongName("Good Time", "Cage The Elephant"), SongName("Mirrors", "Dayvi"), SongName("24K Magic", "Bruno Mars")),
            Screenshots.songs(third + pieces + noDot, 1080),
        )
    }

    @Test fun `text on covers, cut off rows and repeats are left out`() {
        val lines = row(700, "Routines In The Night", "twenty one pilots") + TextLine("TWENTY ONE PILOTS", 70, 760, 200, 790) +
            row(900, "Routines In The Night", "twenty one pilots") + TextLine("Finest Girl", 252, 2380, 470, 2418) + TextLine(":", 960, 720, 970, 760)
        assertEquals(listOf(SongName("Routines In The Night", "twenty one pilots")), Screenshots.songs(lines, 1080))
    }

    @Test fun `without the dot, names that look like dates stay`() {
        val lines = row(700, "Night Garden", "Theo Marin Dec 21, 9:34 PM") + row(900, "Fat Lip", "Sum 41 9:34 PM") +
            row(1100, "In Too Deep", "Sum 41 Sat, Dec 12, 9:34 PM") + row(1300, "First Light", "Noor Halden. 9 Dec 21:34")
        assertEquals(listOf("Theo Marin", "Sum 41", "Sum 41", "Noor Halden"), Screenshots.songs(lines, 1080).map { it.artist })
    }

    @Test fun `a capital I read as a small l`() {
        val lines = row(700, "lt's What l Like, Part ll", "llse Aoki") + row(900, "l'll Be There ln Time", "l'été") + row(1100, "love you lots", "ll Divo")
        assertEquals(
            listOf(SongName("It's What I Like, Part II", "Ilse Aoki"), SongName("I'll Be There In Time", "l'été"), SongName("love you lots", "Il Divo")),
            Screenshots.songs(lines, 1080),
        )
    }

    @Test fun `artists with numbers and dashes stay whole`() {
        val lines = row(700, "Song 2", "Blur") + row(900, "All the Small Things", "blink-182") + row(1100, "Red Red Wine", "UB40") + row(1300, "Clocks", "10:15 Saturday")
        assertEquals(listOf("Blur", "blink-182", "UB40", "10:15 Saturday"), Screenshots.songs(lines, 1080).map { it.artist })
    }
}
