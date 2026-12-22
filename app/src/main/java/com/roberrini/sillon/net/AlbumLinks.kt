package com.roberrini.sillon.net

import android.text.Html
import org.json.JSONObject
import java.io.IOException
import kotlin.math.abs

/**
 * Reads which album a link from another music service is about. Only its name is taken from there, from the page
 * each service offers for embedding. The music itself comes from YouTube Music. All calls block.
 */
object AlbumLinks {
    private val AMAZON = Regex("(?:music\\.amazon\\.[a-z.]+|amazon\\.[a-z.]+/music/player)/albums/([A-Z0-9]{10})")
    private val SPOTIFY = Regex("open\\.spotify\\.com/(?:intl-\\w+/)?album/(\\w+)")
    private val APPLE = Regex("music\\.apple\\.com/(\\w\\w)/album/(?:[^/?\\s]+/)?(\\d+)")
    private val YOUTUBE = Regex("music\\.youtube\\.com/browse/(MPREb_[\\w-]+)")
    private val YOUTUBE_LIST = Regex("youtube\\.com/playlist\\?list=(OLAK5uy_[\\w-]+)")

    fun isAlbum(text: String) = listOf(AMAZON, SPOTIFY, APPLE, YOUTUBE, YOUTUBE_LIST).any { it.containsMatchIn(text) }

    /** The albums that match, best first. */
    fun find(text: String): List<AlbumHit> {
        YOUTUBE.find(text)?.let { return listOf(YouTubeMusic.album(it.groupValues[1]).hit) }
        YOUTUBE_LIST.find(text)?.let { return listOf(YouTubeMusic.album(YouTubeMusic.albumOfList(it.groupValues[1])).hit) }
        val wanted = read(text) ?: return emptyList()
        val hits = YouTubeMusic.albums("${wanted.title} ${wanted.artist}").filter { it.fits(wanted) }.sortedByDescending { plain(it.title) == plain(wanted.title) }.take(4)
        if (hits.size < 2 || wanted.songs == 0) return hits
        // A plain, a deluxe and an anniversary edition differ in their number of songs.
        val sizes = hits.associate { it.id to (runCatching { YouTubeMusic.album(it.id).songs.size }.getOrNull() ?: 0) }
        return hits.sortedBy { abs(sizes.getValue(it.id) - wanted.songs) }
    }

    private class Wanted(val title: String, val artist: String, val songs: Int)

    private fun read(text: String): Wanted? {
        AMAZON.find(text)?.let {
            val page = Http.getBlocking("https://music.amazon.com/embed/${it.groupValues[1]}")
            val title = Regex("id=\"contentTitle\"[^>]*>([^<]+)<").find(page)?.groupValues?.get(1) ?: throw IOException("Amazon doesn't show that album")
            val artist = Regex("<a href=\"[^\"]*/artists/[^>]*>([^<]+)<").find(page)?.groupValues?.get(1).orEmpty()
            return Wanted(tidy(title), tidy(artist), Regex("aria-setsize=\"(\\d+)\"").find(page)?.groupValues?.get(1)?.toInt() ?: 0)
        }
        SPOTIFY.find(text)?.let {
            val page = Http.getBlocking("https://open.spotify.com/embed/album/${it.groupValues[1]}")
            val data = JSONObject(page.substringAfter("__NEXT_DATA__\" type=\"application/json\">").substringBefore("</script>"))
            val album = data.getJSONObject("props").getJSONObject("pageProps").getJSONObject("state").getJSONObject("data").getJSONObject("entity")
            return Wanted(tidy(album.getString("title")), tidy(album.optString("subtitle")), album.optJSONArray("trackList")?.length() ?: 0)
        }
        APPLE.find(text)?.let {
            val album = JSONObject(Http.getBlocking("https://itunes.apple.com/lookup?id=${it.groupValues[2]}&country=${it.groupValues[1]}")).getJSONArray("results").optJSONObject(0) ?: return null
            return Wanted(tidy(album.optString("collectionName")), tidy(album.optString("artistName")), album.optInt("trackCount"))
        }
        return null
    }

    private fun tidy(s: String) = Html.fromHtml(s, Html.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\\s*\\[(Explicit|Clean)]"), "").removeSuffix(" - Single").removeSuffix(" - EP").trim()
    private fun plain(s: String) = com.roberrini.sillon.library.Tidy.plain(s)

    /** The same album, or another edition of it by the same artist. */
    private fun AlbumHit.fits(wanted: Wanted): Boolean {
        val (mine, theirs) = plain(title) to plain(wanted.title)
        val names = plain(artist) to plain(wanted.artist)
        return (mine.startsWith(theirs) || theirs.startsWith(mine)) && (wanted.artist.isEmpty() || names.first in names.second || names.second in names.first)
    }
}
