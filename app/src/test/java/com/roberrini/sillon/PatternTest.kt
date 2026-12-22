package com.roberrini.sillon

import com.roberrini.sillon.data.Song
import com.roberrini.sillon.data.Track
import com.roberrini.sillon.library.Pattern
import com.roberrini.sillon.library.Pattern.Scope
import com.roberrini.sillon.library.Suggestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The answers are what the phone's model really said. */
class PatternTest {
    private val artists = listOf("ROSALÍA", "Fela Kuti", "NTS", "Flo & NTS", "merope")
    private fun read(rule: String, vararg answer: String) =
        Pattern.of(listOf("for", "title", "artist", "album", "remove").zip(answer).joinToString("\n") { "${it.first}: ${it.second}" }, Pattern.withoutExample(rule), artists)

    @Test fun rules() {
        val mine = "in NTS the song name kind of has everything, like \"the breakfast show w/ Flo\" what i will want is create an album \"the breakfast show\" the artist is \"Flo\" & \"NTS\" the song name is the date of the show"
        assertEquals("in NTS the song name kind of has everything, like \"[show] w/ [host]\" what i will want is create an album \"[show]\" the artist is \"[host]\" & \"NTS\" the song name is the date of the show", Pattern.withoutExample(mine))
        assertEquals(Pattern(Scope.Shows, "[date]", "[host] & NTS", "[show]"), read(mine, "NTS shows", "[date]", "[host] & NTS", "[show]", "everything"))
        assertEquals(Pattern(Scope.All, remove = listOf("year", "Remastered")), read("Take the year and the word Remastered out of titles", "everything", "remove year and Remastered", "same", "same", "year, Remastered"))
        assertEquals(Pattern(Scope.By("Fela Kuti"), album = "Afrobeat"), read("Put everything by Fela Kuti in an album called Afrobeat", "Fela Kuti", "Afrobeat", "same", "Afrobeat", "nothing"))
        assertEquals(Pattern(Scope.Shows, "[show] & [date]", "NTS"), read("For NTS shows I want the artist to be just NTS and the title to be the show name and then the date", "NTS shows", "show name & date", "NTS", "same", "nothing").let { it?.copy(title = it.title) })
        assertEquals(Pattern(Scope.All, remove = listOf("year")), read("If the title has a year in brackets, take it out", "title", "remove [year]", "same", "same", "[year]"))
        assertEquals(Pattern(Scope.By("ROSALÍA"), album = "Rosalía favourites"), read("all the ROSALÍA songs should go in one album called Rosalía favourites", "ROSALÍA songs", "Rosalía favourites", "same", "Rosalía favourites", "nothing"))
        assertEquals(Pattern(Scope.Shows, artist = "[host]"), read("NTS: artist should only be the host, without NTS", "NTS", "same", "[host]", "same", "NTS"))
        assertEquals(Pattern(Scope.NoAlbum, album = "Singles"), read("songs without an album should go in an album called Singles", "songs without an album", "[title]", "[artist]", "Singles", "nothing"))
        assertNull(read("make it nice", "make it nice", "same", "same", "same", "nothing"))
        // Words from the examples it was given.
        assertNull(read("make it nice", "everything", "same", "[host] & Radio 5", "Trumpet", "Live"))
    }

    @Test fun songs() {
        fun song(title: String, artist: String, album: String?) = Song(Track(title = title, artist = artist), album, "cover")
        fun Pattern.on(song: Song, plain: Suggestion? = null) = apply(song, plain)?.let { "${it.title} | ${it.artist} | ${it.album}" }
        val show = song("The NTS Breakfast Show w- Flo - 2025-8-6", "NTS", "NTS")
        val filed = Suggestion(show, "6 Aug 2025 – Alté", "Flo & NTS", "The NTS Breakfast Show", null, "NTS")
        val beso = song("BESO (2023 Remastered)", "ROSALÍA", null)

        val mine = Pattern(Scope.Shows, "[date]", "[host] & NTS", "[show]")
        assertEquals("6 Aug 2025 | Flo & NTS | The NTS Breakfast Show", mine.on(show, filed))
        assertEquals("8 Jul 2025 | NTS | Space Afrika", mine.on(show, Suggestion(show, "8 Jul 2025", "NTS", "Space Afrika", null, "NTS")))
        assertNull(mine.on(beso))
        // Already filed: nothing left to do.
        assertNull(mine.on(song("6 Aug 2025", "Flo & NTS", "The NTS Breakfast Show")))
        assertEquals("Flo 6 Aug 2025 | Flo & NTS | The NTS Breakfast Show", Pattern(Scope.Shows, "[host] [date]").on(song("6 Aug 2025", "Flo & NTS", "The NTS Breakfast Show")))

        val years = Pattern(Scope.All, remove = listOf("year", "Remastered"))
        assertEquals("BESO | ROSALÍA | ", years.on(beso))
        assertNull(years.on(song("6 Aug 2025", "Flo & NTS", "The NTS Breakfast Show")))
        assertEquals("BESO (2023 Remastered) | ROSALÍA | Favourites", Pattern(Scope.By("Rosalia"), album = "Favourites").on(beso))
        assertNull(Pattern(Scope.By("Fela Kuti"), album = "Afrobeat").on(beso))
        assertEquals("BESO (2023 Remastered) | ROSALÍA | Singles", Pattern(Scope.NoAlbum, album = "Singles").on(beso))
        assertEquals("All songs  ·  without a year or “Remastered” in the title", years.says())
        assertEquals("NTS shows  ·  title: date  ·  artist: host & NTS  ·  album: show", mine.says())
    }
}
