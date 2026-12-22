package com.roberrini.sillon

import android.graphics.Bitmap
import android.media.MediaExtractor
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.roberrini.sillon.library.Tags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import kotlin.random.Random

/** Writing names and a cover must never touch the sound. An index in front of it has to move along with every change. */
@RunWith(AndroidJUnit4::class)
class TagsTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext

    private fun sound(file: File): Pair<Int, Int> {
        val extractor = MediaExtractor().apply { setDataSource(file.path); selectTrack(0) }
        val buffer = ByteBuffer.allocate(1 shl 16)
        var (count, hash) = 0 to 0
        while (true) {
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) break
            val bytes = ByteArray(size).also { buffer.position(0); buffer.get(it) }
            hash = hash * 31 + bytes.contentHashCode()
            count++
            extractor.advance()
        }
        extractor.release()
        return count to hash
    }

    private fun cover(size: Int) = File(app.cacheDir, "cover$size.jpg").apply {
        val pixels = IntArray(size * size) { Random(it).nextInt() or (0xFF shl 24) }
        outputStream().use { Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }
    }

    @Test fun soundSurvivesNewNamesAndCovers() {
        for (name in listOf("index-first.m4a", "index-last.m4a")) {
            val file = File(app.cacheDir, name)
            InstrumentationRegistry.getInstrumentation().context.assets.open(name).use { from -> file.outputStream().use { from.copyTo(it) } }
            val before = sound(file)
            assertTrue(before.first > 400)
            // A large cover, a smaller one, a larger one again, and none.
            for ((title, size) in listOf("One" to 500, "A much longer title than before" to 100, "Two" to 700, "Three" to null)) {
                assertTrue(Tags.write(app, Uri.fromFile(file), title, "Flo & NTS", "The NTS Breakfast Show", size?.let { cover(it).path }, 3))
                assertEquals("$name after a cover of $size", before, sound(file))
            }
        }
    }
}
