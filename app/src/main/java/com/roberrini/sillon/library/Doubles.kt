package com.roberrini.sillon.library

import com.roberrini.sillon.data.Song

/** Finds the NTS episodes you also have as a file, so that each show is in the library once. */
object Doubles {
    /** Pairs of a file and the episode it is a recording of. A file that could be two episodes is left alone. */
    fun find(files: List<Song>, episodes: List<Song>): List<Pair<Song, Song>> {
        val byDay = episodes.groupBy(::dayOf)
        val taken = HashSet<Long>()
        return files.mapNotNull { file ->
            val day = dayOf(file) ?: return@mapNotNull null
            val name = nameOf(file)
            val episode = byDay[day].orEmpty().filter { it.id !in taken && same(name, nameOf(it)) }.singleOrNull() ?: return@mapNotNull null
            taken += episode.id
            file to episode
        }
    }

    private fun dayOf(song: Song) = Shows.day(song.title, song.track.info?.substringBefore(" · "))

    private fun nameOf(song: Song): ShowName {
        if (!song.isShow && !song.isNamedShow) return Shows.read(song.title, if (song.isEpisode) "" else song.artist)
        val host = Artists.of(song.artist).first().takeIf { it != Shows.NTS }
        return ShowName(if (song.isShow) song.albumTitle.orEmpty() else song.title.substringBefore(" – "), host, song.title.substringAfter(" – ", "").ifEmpty { null })
    }

    /** Both are from the same day. */
    fun same(a: ShowName, b: ShowName): Boolean =
        if (alike(a.show, b.show)) agree(a.host, b.host) && agree(a.extra, b.extra) else only(a, b) || only(b, a)

    /** NTS names some episodes after the guest or the topic alone, without the show. */
    private fun only(short: ShowName, full: ShowName) = short.host == null && short.extra == null &&
        (alike(short.show, full.extra) || (full.show.equals("Guests", true) && alike(short.show, full.host)))

    private fun agree(a: String?, b: String?) = a == null || b == null || alike(a, b)
    private fun alike(a: String?, b: String?) = a != null && b != null && Tidy.plain(a).let { it.isNotEmpty() && it == Tidy.plain(b) }
}
