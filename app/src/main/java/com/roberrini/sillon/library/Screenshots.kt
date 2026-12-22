package com.roberrini.sillon.library

import android.content.Context
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.IOException
import java.text.DateFormatSymbols
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class SongName(val title: String, val artist: String)

/** A line of text on a picture, in pixels. */
data class TextLine(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val height get() = bottom - top
    val middle get() = (top + bottom) / 2
}

/**
 * Reads the songs off a screenshot of the Pixel's Now Playing list. That app has no way in for others,
 * and this asks for no permission. The text is read on the phone.
 */
object Screenshots {
    private const val SLICE = 2400
    private const val OVERLAP = 200

    suspend fun read(context: Context, uri: Uri): List<SongName> = withContext(Dispatchers.IO) {
        val decoder = context.contentResolver.openInputStream(uri)?.use { BitmapRegionDecoder.newInstance(it) } ?: throw IOException("Couldn't open that picture")
        val reader = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            // A scrolling screenshot can be very tall, so read it in slices. Each line counts in one slice only.
            val lines = (0 until decoder.height step SLICE).flatMap { from ->
                val area = Rect(0, (from - OVERLAP).coerceAtLeast(0), decoder.width, (from + SLICE + OVERLAP).coerceAtMost(decoder.height))
                val picture = InputImage.fromBitmap(decoder.decodeRegion(area, null), 0)
                val text = suspendCancellableCoroutine { c ->
                    reader.process(picture).addOnSuccessListener { c.resume(it) }.addOnFailureListener { c.resumeWithException(it) }
                }
                text.textBlocks.flatMap { it.lines }.mapNotNull { line ->
                    line.boundingBox?.let { TextLine(line.text, it.left, it.top + area.top, it.right, it.bottom + area.top) }
                }.filter { it.middle in from until from + SLICE }
            }
            songs(lines, decoder.width)
        } finally {
            reader.close()
            decoder.recycle()
        }
    }

    /** Every song is a title with the artist right under it, all lined up to the right of the covers. */
    fun songs(lines: List<TextLine>, width: Int): List<SongName> {
        val rows = joinRows(lines.filter { it.text.isNotBlank() && it.left > width * 0.15 && it.left < width * 0.8 })
        val column = rows.filter { it.left < width * 0.4 }.let { all ->
            val slack = width * 0.02
            val edge = all.maxByOrNull { a -> all.count { kotlin.math.abs(it.left - a.left) <= slack } }?.left ?: return emptyList()
            all.filter { kotlin.math.abs(it.left - edge) <= slack }.sortedBy { it.top }
        }
        val groups = mutableListOf<MutableList<TextLine>>()
        for (line in column) {
            val above = groups.lastOrNull()?.last()
            if (above != null && line.top - above.bottom < above.height) groups.last() += line else groups += mutableListOf(line)
        }
        return groups.mapNotNull { group ->
            val texts = group.map { withoutTime(it.text) }.filter { it.isNotEmpty() }
            // One line alone is a heading, or a song cut off by the edge of the picture.
            if (texts.size < 2) null else SongName(tidy(texts.dropLast(1).joinToString(" ")), tidy(texts.last()))
        }.filter { it.title.isNotEmpty() && it.artist.isNotEmpty() }.distinctBy { it.title.lowercase() to it.artist.lowercase() }
    }

    /** The reader sometimes splits "Artist • 9:34 PM" in pieces. */
    private fun joinRows(lines: List<TextLine>): List<TextLine> {
        val rows = mutableListOf<TextLine>()
        for (line in lines.sortedBy { it.left }) {
            val at = rows.indexOfFirst { line.middle in it.top..it.bottom && it.middle in line.top..line.bottom && line.left - it.right in -it.height..it.height * 2 }
            if (at < 0) rows += line
            else rows[at] = rows[at].let { TextLine("${it.text} ${line.text}", it.left, minOf(it.top, line.top), maxOf(it.right, line.right), maxOf(it.bottom, line.bottom)) }
        }
        return rows
    }

    private val TIME = Regex("\\d{1,2}[:.h]\\d{2}(\\s?[AaPp]\\.?\\s?[Mm]\\.?)?$")
    private val DATE = listOf(Locale.getDefault(), Locale.ENGLISH).distinct().map(DateFormatSymbols::getInstance).let { names ->
        fun any(words: List<String>) = words.map { it.trimEnd('.') }.filter { it.isNotBlank() }.distinct().sortedByDescending { it.length }.joinToString("|", "(?:", ")") { Regex.escape(it) }
        val day = any(names.flatMap { it.weekdays.toList() + it.shortWeekdays })
        val month = any(names.flatMap { it.months.toList() + it.shortMonths })
        Regex("(?:^|(?<=[^\\p{L}\\d]))(?:$day[.,]{0,2}\\s*)?(?:$month\\.?\\s*\\d{1,2}|\\d{1,2}\\.?\\s*$month\\.?)(?:,?\\s*\\d{4})?,?$", RegexOption.IGNORE_CASE)
    }
    private val DOT = Regex("\\s*[•·∙●]\\s*")

    /** "The Lonely Island • 9:34 PM" is just the artist. A line that is only a date and time becomes empty. */
    private fun withoutTime(text: String): String {
        val dot = DOT.findAll(text).firstOrNull { d -> text.substring(d.range.last + 1).any(Char::isDigit) }
        if (dot != null) return text.substring(0, dot.range.first).trim()
        val time = TIME.find(text.trim()) ?: return text.trim()
        // The dot is often missed. Only real day and month names count as a date, or "Sum 41" would lose its name.
        val before = text.trim().substring(0, time.range.first).trim()
        return before.replace(DATE, "").trim().trimEnd('.', '*', '-', ',').trim()
    }

    /** In Google's typeface a capital I and a small l look the same, so "It's" is often read as "lt's". */
    private val LOOKALIKE = Regex("(?<![\\p{L}'’])(?:l(?=\\s|$|[,.!?):])|l{2,3}(?=$|[,.!?):])|l(?=['’](?:m|ll|ve|d)\\b|[nstf]\\b)|^l(?=[bcdfghjklmnpqrstvwxz]))")

    private fun tidy(text: String) = text.trim().removeSuffix("...").removeSuffix("…").trim().replace(LOOKALIKE) { it.value.replace('l', 'I') }

    /** "Song by Artist", in the languages Now Playing writes it when it shares one song. */
    private val JOINERS = listOf(" by ", " par ", " von ", " di ", " van ", " av ", " de ")

    fun shared(text: String): SongName? {
        // The last one wins: "Stand by Me by Ben E. King".
        val joiner = JOINERS.firstOrNull { it in text } ?: return null
        val title = text.substringBeforeLast(joiner).trim().trim('„', '“', '”', '"')
        val artist = text.substringAfterLast(joiner).trim()
        return if (title.isEmpty() || artist.isEmpty()) null else SongName(title, artist)
    }
}
