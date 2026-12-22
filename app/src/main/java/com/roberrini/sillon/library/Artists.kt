package com.roberrini.sillon.library

import com.roberrini.sillon.data.ArtistRow

/**
 * Who a song is by. A show credited to "Flo & NTS" is by two artists, and is listed under both.
 * Every other name stays whole, because nothing tells "Simon & Garfunkel" from two people who made one song.
 */
object Artists {
    private val WITH_NTS = Regex("^(.*\\S)\\s*[&/,;]\\s*${Shows.NTS}$")

    fun of(credit: String): List<String> = WITH_NTS.find(credit)?.let { listOf(it.groupValues[1], Shows.NTS) } ?: listOf(credit)

    /** One row per artist, from one row per credit. [pictures] are the ones you chose. */
    fun list(credits: List<ArtistRow>, pictures: Map<String, String>): List<ArtistRow> = credits.flatMap { row -> of(row.name).map { it to row } }
        .groupBy({ it.first }, { it.second })
        .map { (name, rows) -> ArtistRow(name, rows.sumOf { it.count }, pictures[name], rows.firstNotNullOfOrNull { it.cover }) }
        .sortedBy { it.name.lowercase() }

    /** The same credit with one of its artists renamed. */
    fun rename(credit: String, from: String, to: String) = of(credit).joinToString(" & ") { if (it == from) to else it }
}
