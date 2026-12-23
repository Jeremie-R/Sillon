package com.roberrini.sillon.net

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** An album on YouTube Music. [line] is its kind, artist and year. */
data class AlbumHit(val id: String, val title: String, val artist: String, val line: String, val art: String?)
class OnlineAlbum(val hit: AlbumHit, val songs: List<OnlineSong>, val artists: List<ArtistHit> = emptyList())

data class ArtistHit(val id: String, val name: String, val art: String?)

/** An artist's page there: the best known songs, and the newest albums and singles. */
class OnlineArtist(val hit: ArtistHit, val songs: List<OnlineSong>, val albums: List<AlbumHit>, val singles: List<AlbumHit>, val similar: List<ArtistHit>)

/** What YouTube Music's own page knows about a song: its album and square cover. All calls block. */
object YouTubeMusic {
    class Hit(val match: Match, val durationMs: Long, val id: String?)

    private const val BASE = "https://music.youtube.com/youtubei/v1"
    private const val SONGS_ONLY = "EgWKAQIIAWoKEAkQBRAKEAMQBA=="
    private const val ALBUMS_ONLY = "EgWKAQIYAWoKEAkQChAFEAMQBA=="
    private const val ARTISTS_ONLY = "EgWKAQIgAWoKEAkQChAFEAMQBA=="
    private val PLAYLIST = Regex("OLAK5uy_[\\w-]+")
    private val ID = Regex("(?:[?&]v=|youtu\\.be/|/shorts/)([\\w-]{11})")

    fun videoId(url: String?): String? = url?.let { ID.find(it)?.groupValues?.get(1) }

    /** Null for an ordinary video, which belongs to no album. */
    fun song(id: String): Match? {
        val row = ask("next", JSONObject().put("videoId", id)).all("playlistPanelVideoRenderer").firstOrNull { it.optString("videoId") == id } ?: return null
        return match(row.runs("title"), row.runs("longBylineText"), row)
    }

    fun search(query: String): List<Hit> =
        ask("search", JSONObject().put("query", query).put("params", SONGS_ONLY)).all("musicResponsiveListItemRenderer").take(8).mapNotNull { row ->
            val columns = row.getJSONArray("flexColumns").all("text").toList()
            val line = columns.getOrNull(1)?.runs() ?: return@mapNotNull null
            match(columns[0].runs(), line, row)?.let { Hit(it, line.firstNotNullOfOrNull { run -> length(run.optString("text")) } ?: 0, row.optJSONObject("playlistItemData")?.optString("videoId")) }
        }.toList()

    fun albums(query: String): List<AlbumHit> =
        ask("search", JSONObject().put("query", query).put("params", ALBUMS_ONLY)).all("musicResponsiveListItemRenderer").take(8).mapNotNull { row ->
            val id = row.all("browseEndpoint").map { it.optString("browseId") }.firstOrNull { it.startsWith("MPRE") } ?: return@mapNotNull null
            val columns = row.getJSONArray("flexColumns").all("text").toList()
            val line = columns.getOrNull(1)?.runs()?.joinToString("") { it.optString("text") }.orEmpty()
            // "Album • ROSALÍA • 2025"
            AlbumHit(id, columns[0].runs().joinToString("") { it.optString("text") }, line.split(" • ").getOrElse(1) { "" }, line, cover(row))
        }.toList()

    fun album(id: String): OnlineAlbum {
        val page = ask("browse", JSONObject().put("browseId", id))
        val head = page.all("musicResponsiveHeaderRenderer").firstOrNull() ?: throw IOException("Couldn't read that album")
        fun text(key: String) = head.runs(key).joinToString("") { it.optString("text") }
        val hit = AlbumHit(id, text("title"), text("straplineTextOne"), listOf(text("subtitle"), text("secondSubtitle")).filter { it.isNotEmpty() }.joinToString(" • "), cover(head))
        val rows = page.all("musicResponsiveListItemRenderer").toList()
        // The page links to the music videos, which can be longer and have talking in them. Its playlist has the recordings.
        val recordings = PLAYLIST.find(page.toString())?.let { list ->
            runCatching { ask("browse", JSONObject().put("browseId", "VL${list.value}")).all("musicResponsiveListItemRenderer").map { title(it) to videoOf(it) }.toList() }.getOrNull()
        }.orEmpty()
        val songs = rows.mapIndexedNotNull { i, row ->
            // Songs that can't be played have no id.
            val video = (recordings.getOrNull(i)?.takeIf { it.first == title(row) } ?: recordings.firstOrNull { it.first == title(row) })?.second ?: videoOf(row) ?: return@mapIndexedNotNull null
            val columns = row.getJSONArray("flexColumns").all("text").toList()
            val seconds = row.optJSONArray("fixedColumns")?.all("text")?.firstNotNullOfOrNull { t -> t.runs().firstNotNullOfOrNull { length(it.optString("text")) } }
            OnlineSong(
                url = page(video), title = columns[0].runs().joinToString("") { it.optString("text") },
                artist = columns.getOrNull(1)?.runs()?.joinToString("") { it.optString("text") }.orEmpty().ifEmpty { hit.artist },
                durationMs = seconds ?: 0, artUrl = hit.art,
            )
        }
        return OnlineAlbum(hit, songs, people(head.runs("straplineTextOne")))
    }

    private fun title(row: JSONObject) = row.getJSONArray("flexColumns").all("text").first().runs().joinToString("") { it.optString("text") }
    private fun videoOf(row: JSONObject) = row.optJSONObject("playlistItemData")?.optString("videoId")?.takeIf { it.isNotEmpty() }

    fun artists(query: String): List<ArtistHit> =
        ask("search", JSONObject().put("query", query).put("params", ARTISTS_ONLY)).all("musicResponsiveListItemRenderer").take(8).mapNotNull { row ->
            ArtistHit(row.leadsTo("UC") ?: return@mapNotNull null, row.getJSONArray("flexColumns").all("text").first().runs().joinToString("") { it.optString("text") }, cover(row))
        }.toList()

    /** Songs found by name, and who made them. */
    fun credits(query: String): List<Pair<String, List<ArtistHit>>> =
        ask("search", JSONObject().put("query", query).put("params", SONGS_ONLY)).all("musicResponsiveListItemRenderer").take(8).map { row ->
            val columns = row.getJSONArray("flexColumns").all("text").toList()
            columns[0].runs().joinToString("") { it.optString("text") } to people(columns.getOrNull(1)?.runs().orEmpty())
        }.toList()

    fun artist(id: String): OnlineArtist {
        val page = ask("browse", JSONObject().put("browseId", id))
        val head = page.optJSONObject("header")?.let { header -> header.keys().asSequence().firstNotNullOfOrNull(header::optJSONObject) } ?: throw IOException("Couldn't read that artist")
        val name = head.runs("title").joinToString("") { it.optString("text") }
        val shelves = page.all("musicCarouselShelfRenderer").associateBy { shelf -> shelf.getJSONObject("header").all("title").firstOrNull()?.runs().orEmpty().joinToString("") { it.optString("text") } }
        fun cards(shelf: String) = shelves[shelf]?.all("musicTwoRowItemRenderer").orEmpty()
        fun albums(shelf: String) = cards(shelf).mapNotNull { card ->
            AlbumHit(card.leadsTo("MPRE") ?: return@mapNotNull null, card.runs("title").joinToString("") { it.optString("text") }, name, card.runs("subtitle").joinToString("") { it.optString("text") }, cover(card))
        }.toList()
        val songs = page.all("musicShelfRenderer").firstOrNull()?.all("musicResponsiveListItemRenderer").orEmpty().mapNotNull { row ->
            val video = videoOf(row) ?: return@mapNotNull null
            val columns = row.getJSONArray("flexColumns").all("text").toList()
            OnlineSong(page(video), columns[0].runs().joinToString("") { it.optString("text") }, columns.getOrNull(1)?.runs().orEmpty().let(::byline).ifEmpty { name }, 0, cover(row))
        }.toList()
        val similar = cards("Fans might also like").mapNotNull { card -> ArtistHit(card.leadsTo("UC") ?: return@mapNotNull null, card.runs("title").joinToString("") { it.optString("text") }, cover(card)) }.toList()
        return OnlineArtist(ArtistHit(id, name, cover(head)), songs, albums("Albums"), albums("Singles & EPs"), similar)
    }

    /** The names in a line that lead to an artist's page. */
    private fun people(line: List<JSONObject>): List<ArtistHit> = line.mapNotNull { run -> run.leadsTo("UC")?.let { ArtistHit(it, run.optString("text"), null) } }

    /** The first page of a kind that something links to: UC for artists, MPRE for albums. */
    private fun JSONObject.leadsTo(kind: String): String? = all("browseEndpoint").map { it.optString("browseId") }.firstOrNull { it.startsWith(kind) }

    /** What is popular now in the country you are in. */
    fun trending(): List<OnlineSong> {
        val list = ask("browse", JSONObject().put("browseId", "FEmusic_explore")).all("musicCarouselShelfRenderer")
            .firstOrNull { shelf -> shelf.getJSONObject("header").all("title").any { t -> t.runs().any { it.optString("text") == "Trending" } } } ?: return emptyList()
        return list.all("musicResponsiveListItemRenderer").mapNotNull { row ->
            val id = row.all("watchEndpoint").firstOrNull()?.optString("videoId")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val columns = row.getJSONArray("flexColumns").all("text").toList()
            OnlineSong(page(id), columns[0].runs().joinToString("") { it.optString("text") }, columns.getOrNull(1)?.runs().orEmpty().let(::byline), 0, cover(row))
        }.toList()
    }

    /** Songs that go with this one, as YouTube Music would play them after it. Without the song itself, and without ordinary videos. */
    fun radio(id: String): List<OnlineSong> =
        ask("next", JSONObject().put("videoId", id).put("playlistId", "RDAMVM$id")).all("playlistPanelVideoRenderer").mapNotNull { row ->
            val video = row.optString("videoId").takeIf { it.isNotEmpty() && it != id } ?: return@mapNotNull null
            val song = match(row.runs("title"), row.runs("longBylineText"), row) ?: return@mapNotNull null
            OnlineSong(page(video), song.title, song.artist, row.runs("lengthText").firstNotNullOfOrNull { length(it.optString("text")) } ?: 0, song.art)
        }.toList()

    private fun page(id: String) = "https://music.youtube.com/watch?v=$id"

    /** "ROSALÍA & Björk • LUX • 2025" starts with who made it. */
    private fun byline(line: List<JSONObject>) = line.takeWhile { it.optString("text") != " • " }.joinToString("") { it.optString("text") }

    /** Shared album links name a playlist, which leads to the album. */
    fun albumOfList(list: String): String =
        ask("browse", JSONObject().put("browseId", "VL$list")).all("browseEndpoint").map { it.optString("browseId") }.firstOrNull { it.startsWith("MPRE") } ?: throw IOException("Couldn't read that album")

    private fun cover(row: JSONObject) = row.all("thumbnails").firstOrNull()?.optString("url")?.let(Extractor::largeCover)

    private fun match(title: List<JSONObject>, line: List<JSONObject>, row: JSONObject): Match? {
        val album = line.firstOrNull { it.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty().startsWith("MPRE") }
        return Match(
            title = title.joinToString("") { it.optString("text") },
            artist = byline(line),
            album = album?.optString("text") ?: return null,
            art = cover(row),
        )
    }

    private fun length(text: String): Long? = text.takeIf { Regex("(\\d+:)?\\d{1,2}:\\d\\d").matches(it) }?.split(':')?.fold(0L) { sum, part -> sum * 60 + part.toLong() }?.times(1000)

    private fun ask(what: String, body: JSONObject): JSONObject {
        val client = JSONObject().put("clientName", "WEB_REMIX").put("clientVersion", "1.20260901.01.00").put("hl", "en").put("gl", "US")
        body.put("context", JSONObject().put("client", client))
        val request = Request.Builder().url("$BASE/$what?prettyPrint=false").header("User-Agent", Http.USER_AGENT).header("Origin", "https://music.youtube.com")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        return Http.client.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            JSONObject(r.body.string())
        }
    }

    private fun JSONObject.runs(key: String): List<JSONObject> = optJSONObject(key)?.runs().orEmpty()
    private fun JSONObject.runs(): List<JSONObject> = optJSONArray("runs")?.let { a -> (0 until a.length()).map(a::getJSONObject) }.orEmpty()

    /** Everything called [key], however deep. The page moves these around, but keeps their names. */
    private fun Any.all(key: String): Sequence<JSONObject> = sequence {
        when (val node = this@all) {
            is JSONObject -> for (name in node.keys()) {
                val value = node.get(name)
                if (name == key) when (value) {
                    is JSONObject -> yield(value)
                    is JSONArray -> yieldAll((value.length() - 1 downTo 0).asSequence().mapNotNull(value::optJSONObject))
                } else yieldAll(value.all(key))
            }
            is JSONArray -> for (i in 0 until node.length()) yieldAll(node.get(i).all(key))
        }
    }
}
