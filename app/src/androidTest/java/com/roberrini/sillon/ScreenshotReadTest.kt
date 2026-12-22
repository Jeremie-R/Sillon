package com.roberrini.sillon

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.roberrini.sillon.library.Screenshots
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Reads a made-up, scrolling screenshot in the layout Now Playing uses, 5400 pixels tall. */
@RunWith(AndroidJUnit4::class)
class ScreenshotReadTest {
    @Test fun longList() = runBlocking {
        val tests = InstrumentationRegistry.getInstrumentation().context
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val expected = tests.assets.open("favourites.txt").bufferedReader().readLines().filter { it.isNotBlank() }
        val file = File(app.cacheDir, "favourites.png").apply { outputStream().use { tests.assets.open("favourites.png").copyTo(it) } }
        assertEquals(expected, Screenshots.read(app, Uri.fromFile(file)).map { "${it.title} | ${it.artist}" })
    }
}
