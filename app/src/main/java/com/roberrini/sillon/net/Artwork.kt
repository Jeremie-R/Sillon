package com.roberrini.sillon.net

import org.json.JSONObject
import java.net.URLEncoder

/** A match from a public catalogue: enough to fix a song's name, album and cover. */
data class Match(val title: String, val artist: String, val album: String, val art: String?)

/** Covers from Apple's catalogue and artist photos from Deezer's. Both are public and need no key. */
object Artwork {
    suspend fun songs(query: String, limit: Int = 8): List<Match> = itunes(query, "song", limit)
    suspend fun albums(query: String, limit: Int = 12): List<Match> = itunes(query, "album", limit)

    private suspend fun itunes(query: String, entity: String, limit: Int): List<Match> {
        val q = URLEncoder.encode(query, "UTF-8")
        val results = JSONObject(Http.get("https://itunes.apple.com/search?term=$q&entity=$entity&limit=$limit")).getJSONArray("results")
        return (0 until results.length()).map { results.getJSONObject(it) }.map {
            Match(
                title = it.optString("trackName"),
                artist = it.optString("artistName"),
                album = it.optString("collectionName").removeSuffix(" - Single").removeSuffix(" - EP"),
                art = it.optString("artworkUrl100").takeIf { u -> u.isNotEmpty() }?.replace("100x100bb", "1000x1000bb"),
            )
        }
    }

    suspend fun artists(name: String): List<Pair<String, String>> {
        val q = URLEncoder.encode(name, "UTF-8")
        val data = JSONObject(Http.get("https://api.deezer.com/search/artist?q=$q&limit=9")).optJSONArray("data") ?: return emptyList()
        return (0 until data.length()).map { data.getJSONObject(it) }.mapNotNull {
            val picture = it.optString("picture_xl")
            // Deezer's grey placeholder has an empty image id.
            if (picture.isEmpty() || "/artist//" in picture) null else it.getString("name") to picture
        }
    }
}
