package com.roberrini.sillon.library

import com.roberrini.sillon.data.Song
import com.roberrini.sillon.net.Artwork
import com.roberrini.sillon.net.Match
import com.roberrini.sillon.net.YouTubeMusic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Normalizer
import java.time.LocalDate
import kotlin.math.abs

/** A better name for a song. Nothing is changed until you accept it. */
data class Suggestion(
    val song: Song, val title: String, val artist: String, val album: String, val art: String?,
    /** Shows by different hosts share an album, so that has its own artist. */
    val albumArtist: String = artist,
    val day: LocalDate? = null,
    /** False when it has words that weren't in the song. Those are never accepted in bulk. */
    val sure: Boolean = true,
) {
    val changes get() = title != song.title || artist != song.artist || album != song.albumTitle.orEmpty() || (song.cover == null && art != null)
}

/** Spots file names pretending to be song titles, and looks up what they really are. */
object Tidy {
    private val NOISE = Regex(
        "[(\\[][^)\\]]*\\b(lyrics?|official|video|audio|visuali[sz]er|prod|hd|hq|4k|clip|explicit|m/?v)\\b[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE,
    )
    private val DATE = Regex("\\b(19|20)\\d\\d[-_.]\\d{1,2}[-_.]\\d{1,2}\\b")
    private val EXTENSION = Regex("\\.(mp3|m4a|flac|wav|ogg|opus|aac)$", RegexOption.IGNORE_CASE)
    private val GUESTS = Regex("\\s*[(\\[](with|w/|ft|feat|featuring)\\b[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE)
    private val FEATURE = Regex("\\s*[(\\[]?\\b(ft|feat|featuring)\\b\\.?.*$", RegexOption.IGNORE_CASE)

    fun isMessy(song: Song): Boolean = song.cover == null || song.artist.isEmpty() || song.albumTitle == null || when {
        Shows.isDay(song.title) -> false
        else -> clean(song.title) != song.title || maybeShow(song)
    }

    private fun maybeShow(song: Song) =
        song.isLong && (song.isEpisode || Shows.isNts(song.artist) || Regex("\\bw[/-]\\s", RegexOption.IGNORE_CASE).containsMatchIn(song.title) || song.artist == song.albumTitle)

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

    /** [file] is the file's own name, which often has a date that the title lacks. */
    suspend fun suggest(song: Song, file: String): Suggestion? {
        if (maybeShow(song) || (song.isLong && Shows.day(song.title, file) != null)) show(song, file)?.let { return it.takeIf(Suggestion::changes) }
        val found = find(song.title, song.artist, song.track.remoteUrl, song.track.durationMs)
        return named(song, found, song.cover ?: found?.art).takeIf(Suggestion::changes)
    }

    /** Takes from the catalogue what the song lacks. A name that already says the same thing stays as it is. */
    fun named(song: Song, found: Match?, art: String?): Suggestion {
        val (artist, title) = split(song.title, song.artist)
        fun better(mine: String, theirs: String?) = if (theirs == null || (mine.isNotEmpty() && plain(mine) in plain(theirs))) mine else theirs
        return Suggestion(song, better(title, found?.title), better(artist, found?.artist), song.albumTitle ?: found?.album?.replace(GUESTS, "").orEmpty(), art)
    }

    /** An NTS show, filed under its name, host and date. An episode needs no looking up: its details came from NTS. */
    suspend fun show(song: Song, file: String = ""): Suggestion? {
        if (Shows.isDay(song.title)) {
            if (song.cover != null || song.albumTitle == null) return null
            val art = Shows.find(song.albumTitle, Shows.NTS, null)?.art
            return Suggestion(song, song.title, song.artist, song.albumTitle, art, Shows.NTS)
        }
        val day = Shows.day(song.track.info, song.title, file)
        val found = if (song.isEpisode) Shows.Found(Shows.read(song.title), day, song.cover) else Shows.find(song.title, song.artist, day) ?: return null
        val name = found.name
        val title = found.day?.let { Shows.title(name, it) } ?: name.extra ?: name.show
        return Suggestion(song, title, name.artist, name.show, song.cover ?: found.art, Shows.NTS, found.day)
    }

    /** The album and cover of a song. A wrong one is worse than none, so both names have to agree. */
    suspend fun find(title: String, artist: String, url: String?, durationMs: Long): Match? = withContext(Dispatchers.IO) {
        YouTubeMusic.videoId(url)?.let { id -> runCatching { YouTubeMusic.song(id) }.getOrNull() }?.let { return@withContext it }
        val (by, name) = split(title, artist)
        val lead = by.replace(FEATURE, "")
        val core = name.replace(FEATURE, "")
        // "Song (2009 Remaster)" is the same song. "Song Two" isn't.
        fun bare(s: String) = plain(s.replace(FEATURE, "").replace(Regex("\\s*[(\\[][^)\\]]*[)\\]]|\\s+-\\s.*$"), "")).ifEmpty { plain(s) }
        fun fits(m: Match) = m.album.isNotEmpty() && bare(m.title) == bare(core) && (lead.isEmpty() || same(m.artist, lead))
        // The title of a video has everything in it: "M83 'Midnight City' Official video".
        fun inside(m: Match) = plain(m.title).let { it.length > 3 && it in plain(title) } && plain(m.artist.substringBefore(" & ").substringBefore(", ")) in plain(title + artist)
        val query = "$lead $core".trim()
        runCatching { YouTubeMusic.search(query) }.getOrDefault(emptyList())
            .firstOrNull { if (durationMs <= 0) fits(it.match) else abs(it.durationMs - durationMs) < 15_000 && (fits(it.match) || inside(it.match)) }?.match
            ?: runCatching { Artwork.songs(query, 6) }.getOrDefault(emptyList()).firstOrNull(::fits)
    }

    fun same(a: String, b: String): Boolean {
        val x = plain(a)
        val y = plain(b)
        return x.isNotEmpty() && y.isNotEmpty() && (x == y || (minOf(x.length, y.length) >= 4 && (x.startsWith(y) || y.startsWith(x))))
    }

    /** Every word of [query] is somewhere in the song's names. Accents and case don't matter. */
    fun matches(song: Song, query: String): Boolean {
        val names = plain("${song.title} ${song.artist} ${song.albumTitle.orEmpty()}")
        return query.split(" ").map(::plain).filter { it.isNotEmpty() }.let { words -> words.isNotEmpty() && words.all { it in names } }
    }

    fun plain(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).filter { it.isLetterOrDigit() }
}
