package com.roberrini.sillon.library

import com.roberrini.sillon.data.ArtistRow

/**
 * Who a song is by. A show credited to "Flo & NTS" is by two artists, and is listed under both.
 * Every other name stays whole, because nothing tells "Simon & Garfunkel" from two people who made one song.
 */
object Artists {
    private val WITH_NTS = Regex("^(.*\\S)\\s*[&/,;]\\s*${Shows.NTS}$")

    fun of(credit: String): List<String> = WITH_NTS.find(credit)?.let { listOf(it.groupValues[1], Shows.NTS) } ?: listOf(credit)

    private val BETWEEN = Regex("\\s*[,;](?!\\s*the\\b)\\s*|\\s+(?:&|x|×|\\+|vs\\.?|w/)\\s+|\\s+[(\\[]?(?:feat|ft|featuring)\\b\\.?\\s*", RegexOption.IGNORE_CASE)

    /** The single names in a credit, as well as they can be told apart. */
    fun split(credit: String): List<String> = credit.split(BETWEEN).map { it.trim(' ', ')', ']') }.filter { it.isNotEmpty() }.distinct()

    private val ACT = Regex("\\s(?:&|x|×|\\+)\\s", RegexOption.IGNORE_CASE)

    /** Whose page to go to from a credit. "Simon & Garfunkel" may be two people or one act, so the whole is a choice too. */
    fun choices(credit: String): List<String> = split(credit).filter { !it.startsWith("Unknown", true) }
        .let { names -> if (names.size > 1 && Shows.NTS !in names && ACT.containsMatchIn(credit)) names + credit.trim() else names }

    /** Whether a song with this credit belongs on the page of [name]. Capitals and accents differ between sources. */
    fun isBy(credit: String, name: String): Boolean = name in of(credit) ||
        Tidy.plain(name).let { wanted -> wanted.isNotEmpty() && (of(credit) + split(credit)).any { Tidy.plain(it) == wanted } }

    /** One row per artist, from one row per credit. [pictures] are the ones you chose. */
    fun list(credits: List<ArtistRow>, pictures: Map<String, String>): List<ArtistRow> = credits.flatMap { row -> of(row.name).map { it to row } }
        .groupBy({ it.first }, { it.second })
        .let { artists ->
            // Songs they made with others are on their page too, so they count.
            val counts = HashMap<String, Int>()
            for (row in credits) for (name in (of(row.name) + split(row.name)).map(Tidy::plain).toSet()) counts.merge(name, row.count, Int::plus)
            artists.map { (name, rows) -> ArtistRow(name, counts[Tidy.plain(name)]?.takeIf { Tidy.plain(name).isNotEmpty() } ?: rows.sumOf { it.count }, pictures[name], rows.firstNotNullOfOrNull { it.cover }) }
        }
        .sortedBy { it.name.lowercase() }

    /** The same credit with one of its artists renamed. */
    fun rename(credit: String, from: String, to: String) = of(credit).joinToString(" & ") { if (it == from) to else it }
}
