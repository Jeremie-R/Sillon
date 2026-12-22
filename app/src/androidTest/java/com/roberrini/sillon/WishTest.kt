package com.roberrini.sillon

import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.roberrini.sillon.data.Song
import com.roberrini.sillon.data.Track
import com.roberrini.sillon.library.Wish
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Asks the phone's own AI model, so it only runs on a phone that has one. */
@RunWith(AndroidJUnit4::class)
class WishTest {
    private fun song(title: String, artist: String, album: String?, minutes: Int) =
        Song(Track(title = title, artist = artist, durationMs = minutes * 60_000L, localUri = "x"), album, null)

    @Test fun followsYourWords() {
        // The model only answers an app that is on screen.
        ActivityScenario.launch(MainActivity::class.java).use { app ->
            app.moveToState(Lifecycle.State.RESUMED)
            runBlocking {
                assumeTrue(Wish.possible())
                Wish.prepare()
                val nts = Wish("In NTS shows the title has everything, like \"the breakfast show w/ Flo\". I want the album to be \"the breakfast show\", the artist \"Flo & NTS\", and the song name the date of the show.")
                val cases = listOf(
                    song("The NTS Breakfast Show w- Flo - 2025-8-6", "NTS", "NTS", 116) to "6 Aug 2025|Flo & NTS|The NTS Breakfast Show",
                    song("Pum Pum Power Hour w- Amazon - 2025-12-12", "NTS", "NTS", 60) to "12 Dec 2025|Amazon & NTS|Pum Pum Power Hour",
                    song("United In Flames w/ Malibu & bambinodj 020726", "NTS Latest", "Download", 60) to "2 Jul 2026|Malibu & bambinodj & NTS|United In Flames",
                    song("BESO", "ROSALÍA", null, 3) to null,
                    song("Oi Toli", "merope", "Vejula", 4) to null,
                )
                var right = 0
                for ((song, expected) in cases) {
                    val start = System.currentTimeMillis()
                    val got = nts.apply(song, "")?.let { "${it.title}|${it.artist}|${it.album}${if (it.sure) "" else " (unsure)"}" }
                    Log.i("WishTest", "${if (got == expected) "ok " else "NO "} ${System.currentTimeMillis() - start}ms ${song.title} -> $got")
                    if (got == expected) right++
                }
                val years = Wish("Take the year and the word Remastered out of titles")
                val plain = years.apply(song("So What (2009 Remastered)", "Miles Davis", "Kind of Blue", 9), "")
                Log.i("WishTest", "years -> ${plain?.title}|${plain?.artist}|${plain?.album}")
                val genre = Wish("Put everything by Fela Kuti in an album called Afrobeat")
                Log.i("WishTest", "fela -> ${genre.apply(song("Water No Get Enemy", "Fela Kuti", "Expensive Shit", 11), "")?.album}; other -> ${genre.apply(song("BESO", "ROSALÍA", "RR", 3), "")}")
                assertEquals(cases.size, right)
                assertEquals("So What", plain?.title)
            }
        }
    }
}
