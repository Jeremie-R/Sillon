package com.roberrini.sillon.library

import com.roberrini.sillon.data.Album
import com.roberrini.sillon.data.Song
import com.roberrini.sillon.net.Episode
import com.roberrini.sillon.net.NtsApi
import com.roberrini.sillon.net.NtsShow
import com.roberrini.sillon.net.OnlineAlbum
import com.roberrini.sillon.net.OnlineArtist
import com.roberrini.sillon.net.OnlineSong
import com.roberrini.sillon.net.YouTubeMusic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** An NTS episode, and which songs of an artist it played. */
class PlayedIn(val episode: Episode, val songs: List<String>)

/** The show an album of episodes comes from, or the shows when there are several hosts, with their latest episodes. */
class MoreEpisodes(val shows: List<NtsShow>, val episodes: List<Episode>)

/**
 * What there is online around the music you have: the rest of an album, an artist's other albums, the NTS episodes that
 * played them. A wrong answer is worse than none, so names have to agree. Answers are kept for a while, so going back is instant.
 */
class Explore {
    private class Kept(val value: Any, val at: Long = System.currentTimeMillis())

    private val kept = ConcurrentHashMap<String, Kept>()

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : Any> once(key: String, find: suspend () -> T?): T? {
        kept[key]?.takeIf { System.currentTimeMillis() - it.at < 60 * 60_000 }?.let { return it.value as T }
        return withContext(Dispatchers.IO) { find() }?.also { kept[key] = Kept(it) }
    }

    /**
     * The artist on YouTube Music. Many share a name, so [title], one of their songs, tells which one it is.
     * A [host] is someone you only know from NTS shows. Short names are taken by others then, so NTS has to play them too.
     */
    suspend fun artist(name: String, title: String?, id: String?, host: Boolean = false): OnlineArtist? = once("artist|$name|$title|$id") {
        val wanted = Tidy.plain(name)
        val found = id
            ?: title?.let { t -> YouTubeMusic.credits("$t $name").filter { sameSong(it.first, t) }.firstNotNullOfOrNull { (_, by) -> by.firstOrNull { Tidy.plain(it.name) == wanted } }?.id }
            ?: if (host && (wanted.length < 5 || played(name).size < 2)) null else YouTubeMusic.artists(name).firstOrNull { Tidy.plain(it.name) == wanted }?.id
        found?.let(YouTubeMusic::artist)
    }

    /** The real album behind one of yours, or null for one you made yourself. */
    suspend fun album(album: Album, songs: List<Song>): OnlineAlbum? {
        val mine = songs.filter { !it.isLong }
        if (mine.isEmpty() || Shows.by(album.artist)) return null
        return once("album|${album.id}|${album.title}|${album.artist}") {
            val by = album.artist.ifEmpty { mine.first().artist }
            // Two albums with one name have their artist behind it here.
            val title = album.title.removeSuffix(" (${album.artist})")
            YouTubeMusic.albums("${bare(title)} $by").filter { sameSong(title, it.title) && sameArtist(by, it.artist) }.take(2)
                .map { YouTubeMusic.album(it.id) }.firstOrNull { online -> online.songs.any { song -> mine.any { isSame(it, song) } } }
        }
    }

    /** Other episodes of the show that an album is made of. Null when it isn't made of one show. */
    suspend fun episodes(album: Album, songs: List<Song>): MoreEpisodes? {
        val mine = songs.filter { it.isShow && it.isLong && Shows.by(it.artist) }
        if (mine.isEmpty()) return null
        return once("episodes|${album.id}|${album.title}") {
            val (linked, files) = mine.partition { NtsApi.parseUrl(it.track.remoteUrl.orEmpty()) != null }
            val known = linked.mapNotNull { NtsApi.parseUrl(it.track.remoteUrl.orEmpty())?.first }
            // Files that aren't on your NTS list: the show has to be found by its name.
            val found = files.map { Artists.of(it.artist).first() }.distinct().take(3).mapNotNull { host ->
                val hits = NtsApi.search(if (host == Shows.NTS) album.title else "${album.title} $host").map { it to Shows.read(it.title) }.filter { Tidy.plain(it.second.show) == Tidy.plain(album.title) }
                (hits.firstOrNull { Tidy.plain(it.second.host.orEmpty()) == Tidy.plain(host) } ?: hits.firstOrNull())?.first?.showAlias
            }
            val shows = coroutineScope { (known + found).distinct().take(4).map { alias -> async { alias to NtsApi.ofShow(alias) } }.awaitAll() }.filter { it.second.isNotEmpty() }
            if (shows.isEmpty()) return@once null
            MoreEpisodes(
                shows.map { (alias, all) -> NtsShow(alias, Shows.read(all.first().title).let { if (it.host == null) it.show else "${it.show} w/ ${it.host}" }, all.first().art) },
                shows.flatMap { it.second }.filter { it.audioUrl != null }.sortedByDescending { Shows.day(it.date) },
            )
        }
    }

    /** NTS episodes that played this artist, latest first. */
    suspend fun played(name: String): List<PlayedIn> = once("played|${Tidy.plain(name)}") {
        val plays = NtsApi.plays(name).filter { play -> play.artists.any { Tidy.plain(it) == Tidy.plain(name) } }.groupBy { it.url }
        episodes(plays.keys.take(10)).map { PlayedIn(it, plays.getValue(it.url).map { p -> p.title }.distinctBy(Tidy::plain)) }.sortedByDescending { Shows.day(it.episode.date) }
    }.orEmpty()

    /** Shows they have on NTS. */
    suspend fun shows(name: String): List<NtsShow> = once("shows|${Tidy.plain(name)}") {
        NtsApi.shows(name).filter { show -> Shows.read(show.title).let { listOf(it.show) + Artists.split(it.host.orEmpty()) }.any { Tidy.plain(it) == Tidy.plain(name) } }
    }.orEmpty()

    /** NTS episodes that play these artists, those with the most of them first. [known] are the ones you have. */
    suspend fun playing(artists: List<String>, known: Set<String>): List<PlayedIn> = withContext(Dispatchers.IO) {
        val asked = coroutineScope { artists.map { name -> async { name to runCatching { NtsApi.plays(name) } } }.awaitAll() }
        if (asked.isNotEmpty() && asked.all { it.second.isFailure }) asked.first().second.getOrThrow()
        val names = rank(asked.map { (name, plays) -> name to plays.getOrDefault(emptyList()).filter { play -> play.artists.any { Tidy.plain(it) == Tidy.plain(name) } }.map { it.url } }, known)
        episodes(names.keys.take(12)).map { PlayedIn(it, names.getValue(it.url)) }
    }

    /** Looks these up. Leaves out what can't be played yet, and keeps the order. */
    private suspend fun episodes(urls: List<String>): List<Episode> = coroutineScope {
        urls.map { url -> async { NtsApi.parseUrl(url)?.let { (show, alias) -> runCatching { NtsApi.episode(show, alias) }.getOrNull() } } }.awaitAll()
    }.filter { it?.audioUrl != null }.filterNotNull()

    companion object {
        private val GUESTS = Regex("\\s*[(\\[](with|w/|ft|feat|featuring)\\b[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE)
        private val REMASTER = Regex("\\s*[(\\[][^)\\]]*\\bremaster(ed)?\\b[^)\\]]*[)\\]]|\\s+-\\s[^-]*\\bremaster(ed)?\\b.*$", RegexOption.IGNORE_CASE)

        /** Without the guests, who can take up more room than the title. */
        fun bare(title: String) = title.replace(GUESTS, "").trim().ifEmpty { title }

        fun sameSong(a: String, b: String) = Tidy.plain(bare(a).replace(REMASTER, "")).let { it.isNotEmpty() && it == Tidy.plain(bare(b).replace(REMASTER, "")) }

        fun isSame(mine: Song, online: OnlineSong) =
            YouTubeMusic.videoId(mine.track.remoteUrl).let { it != null && it == YouTubeMusic.videoId(online.url) } || sameSong(mine.title, online.title)

        /** Whether two credits have someone in common, or one of them says nothing. "ROSALÍA" and "ROSALÍA & Rauw Alejandro" do. */
        fun sameArtist(a: String, b: String): Boolean {
            val (x, y) = listOf(a, b).map { credit -> (Artists.split(credit) + credit).map(Tidy::plain).filter { it.isNotEmpty() }.toSet() }
            return x.isEmpty() || y.isEmpty() || x.any { it in y }
        }

        /** The one you have, wherever you put it. */
        fun own(song: OnlineSong, library: List<Song>): Song? = library.firstOrNull { it.onPhone && isSame(it, song) && sameArtist(it.artist, song.artist) }

        /** The songs of an album that you don't have, each with its place on it. */
        fun missing(online: OnlineAlbum, mine: List<Song>): List<IndexedValue<OnlineSong>> = online.songs.withIndex().filter { (_, song) -> mine.none { isSame(it, song) } }

        /** Puts new songs where the album has them, without changing the order of those that are there. Each comes with its place on the album. */
        fun <T> placed(there: List<Pair<T, Int?>>, new: List<Pair<T, Int>>): List<T> {
            val all = there.toMutableList()
            for (song in new.sortedBy { it.second }) {
                val before = all.indexOfFirst { (_, place) -> place != null && place > song.second }
                all.add(if (before < 0) all.size else before, song)
            }
            return all.map { it.first }
        }

        /** Per episode the artists it plays, those with the most artists first. Otherwise the artists take turns. */
        fun rank(found: List<Pair<String, List<String>>>, known: Set<String>): Map<String, List<String>> {
            val names = LinkedHashMap<String, MutableList<String>>()
            for (i in 0 until (found.maxOfOrNull { it.second.size } ?: 0)) for ((name, urls) in found) {
                val url = urls.getOrNull(i)?.takeIf { it !in known } ?: continue
                names.getOrPut(url) { mutableListOf() }.let { if (name !in it) it += name }
            }
            return names.entries.sortedByDescending { it.value.size }.associate { it.key to it.value }
        }
    }
}
