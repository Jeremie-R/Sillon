package com.roberrini.sillon.library

import com.roberrini.sillon.net.Episode
import com.roberrini.sillon.net.NtsApi
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

/** "The NTS Breakfast Show w/ Flo - 2025 Retrospective", taken apart. */
data class ShowName(val show: String, val host: String? = null, val extra: String? = null) {
    val artist get() = if (host == null) Shows.NTS else "$host & ${Shows.NTS}"
}

/** How NTS shows are filed: one album per show, the host and NTS as the artist, and the date as the title. */
object Shows {
    const val NTS = "NTS"
    private val DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
    private val WRITTEN = Regex("^\\d{1,2} [A-Z][a-z]{2} \\d{4}\\b")
    private val ISO = Regex("[\\s(\\[_-]*\\b(20\\d\\d)[-_.](\\d{1,2})[-_.](\\d{1,2})\\b[)\\]]*")
    /** NTS's own files end in the day, month and year: 081126. */
    private val SHORT = Regex("[\\s_-]+(\\d\\d)(\\d\\d)(\\d\\d)$")
    private val WITH = Regex("\\s+w/\\s*", RegexOption.IGNORE_CASE)
    private val BREAK = Regex("\\s+[-–—]\\s+|:\\s+")

    fun isDay(title: String) = WRITTEN.containsMatchIn(title)

    fun day(vararg from: String?): LocalDate? = from.filterNotNull().firstNotNullOfOrNull { text ->
        fun of(year: String, month: String, day: String) = runCatching { LocalDate.of(year.toInt(), month.toInt(), day.toInt()) }.getOrNull()
        WRITTEN.find(text)?.let { runCatching { LocalDate.parse(it.value, DAY) }.getOrNull() }
            ?: ISO.find(text)?.destructured?.let { (y, m, d) -> of(y, m, d) }
            ?: SHORT.find(text.trim())?.destructured?.let { (d, m, y) -> of("20$y", m, d) }
    }

    fun title(name: ShowName, day: LocalDate): String = DAY.format(day) + name.extra?.let { " – $it" }.orEmpty()

    /** Takes the date out, and puts back the signs that file names can't have: "w-" was "w/" and "to-" was "to:". */
    fun undated(title: String): String {
        var t = title.trim().replace(ISO, " ")
        SHORT.find(t.trim())?.let { if (day(t) != null) t = t.trim().removeSuffix(it.value) }
        return t.replace(Regex("\\bw-\\s", RegexOption.IGNORE_CASE), "w/ ").replace(Regex("(\\p{L})-\\s"), "$1: ").replace(Regex("\\s+"), " ").trim(' ', '-')
    }

    /** [tag] is what the file calls its artist. It helps when the title says only what this one episode was about. */
    fun read(title: String, tag: String = ""): ShowName {
        val name = undated(title)
        WITH.find(name)?.let { with ->
            val rest = name.substring(with.range.last + 1)
            val at = BREAK.find(rest)
            return ShowName(name.take(with.range.first), rest.take(at?.range?.first ?: rest.length).trim(), at?.let { rest.substring(it.range.last + 1) })
        }
        val show = undated(tag)
        if (show.isNotEmpty() && !isNts(show) && WITH.find(show) == null && !Tidy.same(name, show)) {
            // NTS puts one-off visitors in a show called Guests.
            return if (show.equals("Guests", true)) ShowName(show, name) else ShowName(show, show, name)
        }
        val at = BREAK.find(name) ?: return ShowName(name)
        return ShowName(name.take(at.range.first), extra = name.substring(at.range.last + 1))
    }

    fun isNts(tag: String) = tag == NTS || tag.startsWith("$NTS ")

    class Found(val name: ShowName, val day: LocalDate?, val art: String?)

    /** Looks the show up on NTS for its real spelling, date and picture. Null when it doesn't seem to be from NTS. */
    suspend fun find(title: String, tag: String, day: LocalDate?): Found? {
        val query = undated(title)
        val hits = runCatching { NtsApi.search(query) }.getOrDefault(emptyList())
        // NTS dates some shows by the evening before.
        val exact = hits.firstOrNull { hit -> day != null && day(hit.date)?.let { abs(ChronoUnit.DAYS.between(it, day)) <= 1 } == true && related(hit.title, query) }
        val mine = read(exact?.title ?: query, tag)
        val others = hits.filter { Tidy.plain(read(it.title).show) == Tidy.plain(mine.show) }
        if (exact == null && others.isEmpty() && !isNts(tag)) return null
        val name = if (exact != null) mine else mine.copy(
            show = others.firstOrNull()?.let { read(it.title).show } ?: mine.show,
            host = others.map { read(it.title).host }.firstOrNull { it != null && Tidy.plain(it) == Tidy.plain(mine.host.orEmpty()) } ?: mine.host,
        )
        return Found(name, day ?: exact?.let { day(it.date) }, (exact?.art ?: others.firstNotNullOfOrNull(Episode::art)))
    }

    private fun related(a: String, b: String): Boolean {
        val (x, y) = listOf(a, b).map { it.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { w -> w.length > 1 }.toSet() }
        return x.isNotEmpty() && y.isNotEmpty() && x.intersect(y).size * 2 >= minOf(x.size, y.size)
    }
}
