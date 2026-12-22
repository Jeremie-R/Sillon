package com.roberrini.sillon

import android.util.Log
import android.view.WindowManager
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.roberrini.sillon.library.Pattern
import com.roberrini.sillon.library.Pattern.Scope
import com.roberrini.sillon.library.Wish
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Asks the phone's own AI model, so it only runs on a phone that has one, unlocked. */
@RunWith(AndroidJUnit4::class)
class WishTest {
    private val rules = listOf(
        "in NTS the song name kind of has everything, like \"the breakfast show w/ Flo\" what i will want is create an album \"the breakfast show\" the artist is \"Flo\" & \"NTS\" the song name is the date of the show" to
            Pattern(Scope.Shows, "[date]", "[host] & NTS", "[show]"),
        "NTS shows: album is the show name, artist is the host & NTS, title is the date" to Pattern(Scope.Shows, "[date]", "[host] & NTS", "[show]"),
        "Take the year and the word Remastered out of titles" to Pattern(Scope.All, remove = listOf("year", "Remastered")),
        "If the title has a year in brackets, take it out" to Pattern(Scope.All, remove = listOf("year")),
        "Put everything by Fela Kuti in an album called Afrobeat" to Pattern(Scope.By("Fela Kuti"), album = "Afrobeat"),
        "all the ROSALÍA songs should go in one album called Rosalía favourites" to Pattern(Scope.By("ROSALÍA"), album = "Rosalía favourites"),
        "I want all NTS episodes in a single album called NTS" to Pattern(Scope.Shows, album = "NTS"),
        "NTS: artist should only be the host, without NTS" to Pattern(Scope.Shows, artist = "[host]"),
        "songs without an album should go in an album called Singles" to Pattern(Scope.NoAlbum, album = "Singles"),
        "make it nice" to null,
        // Not used while the prompt was written.
        "For Miles Davis, I want the album to be called Jazz" to Pattern(Scope.By("Miles Davis"), album = "Jazz"),
        "NTS radio: put the host first in the title, then the date" to Pattern(Scope.Shows, "[host] [date]"),
        "All my NTS shows should have NTS Radio as artist" to Pattern(Scope.Shows, artist = "NTS Radio"),
        "Get rid of the word Remix in song names" to Pattern(Scope.All, remove = listOf("Remix")),
        "put Omah Lay songs into an album Afrobeats" to Pattern(Scope.By("OMAH LAY"), album = "Afrobeats"),
        "Songs with no album go to an album called Loose tracks" to Pattern(Scope.NoAlbum, album = "Loose tracks"),
        "les chansons de ROSALÍA dans un album Favoris" to Pattern(Scope.By("ROSALÍA"), album = "Favoris"),
        "remove Official Video from the titles" to Pattern(Scope.All, remove = listOf("Official Video")),
        "For NTS, artist and album should both be the show's name, title the date" to Pattern(Scope.Shows, "[date]", "[show]", "[show]"),
        "what's the weather like" to null,
    )

    @Test fun understandsRules() {
        // The model only answers an app that is on screen.
        ActivityScenario.launch(MainActivity::class.java).use { app ->
            app.moveToState(Lifecycle.State.RESUMED)
            app.onActivity { it.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            runBlocking {
                assumeTrue(Wish.possible())
                val right = rules.count { (rule, expected) ->
                    val got = Wish.read(rule, listOf("ROSALÍA", "Fela Kuti", "Miles Davis", "OMAH LAY", "NTS", "Flo & NTS"))
                    Log.i("WishTest", "${if (got == expected) "ok" else "NO"} | $rule | ${got?.let { if (it == expected) it.says() else it.toString() }}")
                    got == expected
                }
                Log.i("WishTest", "$right of ${rules.size}")
                assertTrue("$right of ${rules.size}", right >= rules.size - 3)
            }
        }
    }
}
