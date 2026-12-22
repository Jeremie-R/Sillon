package com.roberrini.sillon.library

import com.roberrini.sillon.data.Song
import com.roberrini.sillon.net.Artwork
import com.roberrini.sillon.net.Match
import java.text.Normalizer

/** Spots file names pretending to be song titles, and looks up what they really are. */
object Tidy {
    private val NOISE = Regex(
        "[(\\[][^)\\]]*\\b(lyrics?|official|video|audio|visuali[sz]er|prod|hd|hq|4k|clip|explicit|m/?v)\\b[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE,
    )
    private val DATE = Regex("\\b(19|20)\\d\\d[-_.]\\d{1,2}[-_.]\\d{1,2}\\b")
    private val EXTENSION = Regex("\\.(mp3|m4a|flac|wav|ogg|opus|aac)$", RegexOption.IGNORE_CASE)
    private val FEATURE = Regex("\\s*[(\\[]?\\b(ft|feat|featuring)\\b\\.?.*$", RegexOption.IGNORE_CASE)

    fun isMessy(song: Song): Boolean = song.cover == null || song.artist.isEmpty() || clean(song.title) != song.title || (song.artist.isEmpty() && " - " in song.title)

    fun clean(title: String): String =
        title.replace(EXTENSION, "").replace(NOISE, "").replace(DATE, "").replace('_', ' ').replace(Regex("\\s+"), " ").trim(' ', '-')

    /** "Artist - Title" when the file has no artist, otherwise what its tags say. */
    fun split(title: String, artist: String): Pair<String, String> {
        val name = clean(title)
        val at = name.indexOf(" - ")
        return when {
            at > 0 && (artist.isEmpty() || same(name.take(at), artist)) -> name.take(at).trim() to name.drop(at + 3).trim()
            else -> artist to name
        }
    }

    suspend fun suggest(song: Song): Match? {
        val (artist, title) = split(song.title, song.artist)
        val lead = artist.replace(FEATURE, "")
        val core = title.replace(FEATURE, "")
        val hits = runCatching { Artwork.songs("$lead $core".trim(), 6) }.getOrDefault(emptyList())
        // A wrong name is worse than a messy one, so both parts have to agree.
        val hit = hits.firstOrNull { same(it.title.replace(FEATURE, ""), core) && (lead.isEmpty() || same(it.artist, lead)) }
        if (hit != null) return hit.copy(title = hit.title)
        val better = Match(title, artist, song.albumTitle.orEmpty(), song.cover)
        return better.takeIf { title != song.title || artist != song.artist }
    }

    private fun same(a: String, b: String): Boolean {
        val x = plain(a)
        val y = plain(b)
        return x.isNotEmpty() && y.isNotEmpty() && (x == y || (minOf(x.length, y.length) >= 4 && (x.startsWith(y) || y.startsWith(x))))
    }

    private fun plain(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).filter { it.isLetterOrDigit() }
}
