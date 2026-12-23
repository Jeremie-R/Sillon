package com.roberrini.sillon.net

import android.text.Html
import com.roberrini.sillon.data.Track
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class Episode(
    val showAlias: String,
    val alias: String,
    val title: String,
    val date: String,
    val art: String?,
    val genres: List<String>,
    /** The SoundCloud page. Null while NTS hasn't archived the show. */
    val audioUrl: String?,
    val description: String = "",
) {
    val url get() = "https://www.nts.live/shows/$showAlias/episodes/$alias"
    val info get() = (listOf(date) + genres.take(2)).filter { it.isNotBlank() }.joinToString(" · ")

    fun toTrack(likedAt: Long? = null) = Track(
        kind = Track.EPISODE, title = title, artist = "NTS", remoteUrl = url, art = art, info = info,
        likedAt = likedAt, pending = audioUrl == null,
    )
}

/** What is on one NTS channel. [episode] is there to be saved while it plays. */
data class OnAir(
    val channel: String,
    val title: String,
    val art: String?,
    val start: Instant,
    val end: Instant,
    val description: String,
    val episode: Episode?,
    val next: List<Upcoming>,
) {
    val stationId get() = "nts$channel"
}

data class Upcoming(val title: String, val start: Instant)

data class TracklistEntry(val title: String, val artist: String, val offsetMs: Long?)

/** A song in the tracklist of an episode. */
class Play(val title: String, val artists: List<String>, val url: String)

class NtsShow(val alias: String, val title: String, val art: String?)

/** NTS's public website API. Nothing here needs an account. */
object NtsApi {
    private const val BASE = "https://www.nts.live/api/v2"
    private val EPISODE_URL = Regex("nts\\.live/shows/([^/?#]+)/episodes/([^/?#]+)")
    private val DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

    /** Splits an episode link into show and episode, or returns null for any other link. */
    fun parseUrl(text: String): Pair<String, String>? =
        EPISODE_URL.find(text)?.let { it.groupValues[1] to it.groupValues[2] }

    suspend fun live(): List<OnAir> = JSONObject(Http.get("$BASE/live")).getJSONArray("results").objects().map { c ->
        val now = c.getJSONObject("now")
        val details = now.optJSONObject("embeds")?.optJSONObject("details")
        OnAir(
            channel = c.getString("channel_name"),
            title = clean(now.getString("broadcast_title")),
            art = details?.picture(),
            start = Instant.parse(now.getString("start_timestamp")),
            end = Instant.parse(now.getString("end_timestamp")),
            description = details?.text("description").orEmpty(),
            episode = details?.let(::episode),
            next = listOf("next", "next2", "next3", "next4", "next5").mapNotNull { key ->
                c.optJSONObject(key)?.let {
                    Upcoming(clean(it.getString("broadcast_title")), Instant.parse(it.getString("start_timestamp")))
                }
            },
        )
    }

    suspend fun mixtapes(): List<Station> =
        JSONObject(Http.get("$BASE/mixtapes")).getJSONArray("results").objects().map { m ->
            Station(
                id = "nts-${m.getString("mixtape_alias")}",
                name = clean(m.getString("title")),
                url = m.getString("audio_stream_endpoint"),
                subtitle = m.text("subtitle") ?: "NTS mixtape",
                art = m.picture(),
            )
        }

    suspend fun recent(offset: Int = 0): List<Episode> = episodes("$BASE/collections/recently-added?limit=12&offset=$offset")
    suspend fun picks(): List<Episode> = episodes("$BASE/collections/nts-picks?limit=12")
    suspend fun ofShow(show: String, offset: Int = 0): List<Episode> = episodes("$BASE/shows/$show/episodes?limit=12&offset=$offset")

    private suspend fun episodes(url: String) =
        JSONObject(Http.get(url)).getJSONArray("results").objects().mapNotNull(::episode)

    private suspend fun find(type: String, query: String, limit: Int) =
        JSONObject(Http.get("$BASE/search?q=${URLEncoder.encode(query, "UTF-8")}&version=2&types%5B%5D=$type&limit=$limit")).getJSONArray("results").objects()

    /** Songs by [artist] in the tracklists of episodes, mostly latest first. Others with a similar name can be among them. */
    suspend fun plays(artist: String, limit: Int = 24): List<Play> = find("track", artist, limit).mapNotNull { r ->
        val (show, alias) = parseUrl("nts.live" + r.optJSONObject("article")?.optString("path").orEmpty()) ?: return@mapNotNull null
        Play(clean(r.getString("title")), r.optJSONArray("artists")?.objects()?.map { clean(it.getString("name")) }.orEmpty(), "https://www.nts.live/shows/$show/episodes/$alias")
    }

    suspend fun shows(query: String): List<NtsShow> = find("show", query, 12).mapNotNull { r ->
        val alias = r.optJSONObject("article")?.optString("path")?.substringAfter("/shows/", "")?.takeIf { it.isNotEmpty() && '/' !in it } ?: return@mapNotNull null
        NtsShow(alias, clean(r.getString("title")), r.optJSONObject("image")?.text("medium_large"))
    }

    suspend fun search(query: String, limit: Int = 12): List<Episode> = find("episode", query, limit).mapNotNull { r ->
        val (show, alias) = parseUrl("nts.live" + (r.optJSONObject("article")?.optString("path") ?: "")) ?: return@mapNotNull null
        Episode(
            showAlias = show, alias = alias,
            title = clean(r.getString("title")),
            date = r.text("local_date").orEmpty(),
            art = r.optJSONObject("image")?.text("medium_large"),
            genres = r.optJSONArray("genres")?.objects()?.map { it.getString("name").trim() }.orEmpty(),
            audioUrl = r.audio(),
        )
    }

    /** Pictures for a show: that of the episode itself first, then those of others with the same name. */
    suspend fun pictures(name: String, episodeUrl: String? = null): List<String> {
        val own = parseUrl(episodeUrl.orEmpty())?.let { (show, alias) -> runCatching { episode(show, alias)?.art }.getOrNull() }
        val found = runCatching { search(name) }.getOrDefault(emptyList())
        val latest = found.firstOrNull()?.let { runCatching { ofShow(it.showAlias) }.getOrNull() }.orEmpty()
        return (listOfNotNull(own) + (latest + found).mapNotNull { it.art }).distinct()
    }

    suspend fun episode(show: String, alias: String): Episode? =
        episode(JSONObject(Http.get("$BASE/shows/$show/episodes/$alias")))

    /** Blocks. The audio page behind a saved episode, or null if NTS hasn't archived it. */
    fun audioUrlBlocking(episodeUrl: String): String? {
        val (show, alias) = parseUrl(episodeUrl) ?: return null
        return JSONObject(Http.getBlocking("$BASE/shows/$show/episodes/$alias")).audio()
    }

    suspend fun tracklist(episodeUrl: String): List<TracklistEntry> {
        val (show, alias) = parseUrl(episodeUrl) ?: return emptyList()
        return JSONObject(Http.get("$BASE/shows/$show/episodes/$alias/tracklist")).getJSONArray("results").objects().map {
            // NTS times some tracks exactly and only estimates others.
            val seconds = it.optDouble("offset").takeIf { s -> !s.isNaN() }
                ?: it.optDouble("offset_estimate").takeIf { s -> !s.isNaN() }
            TracklistEntry(clean(it.getString("title")), clean(it.optString("artist")), seconds?.let { s -> (s * 1000).toLong() })
        }
    }

    private fun episode(j: JSONObject): Episode? {
        val show = j.text("show_alias") ?: return null
        val alias = j.text("episode_alias") ?: return null
        return Episode(
            showAlias = show, alias = alias,
            title = clean(j.getString("name")),
            date = j.text("broadcast")?.let { runCatching { OffsetDateTime.parse(it).format(DAY) }.getOrNull() }.orEmpty(),
            art = j.picture(),
            genres = j.optJSONArray("genres")?.objects()?.map { it.getString("value").trim() }.orEmpty(),
            audioUrl = j.audio(),
            description = j.text("description").orEmpty(),
        )
    }

    private fun JSONObject.audio(): String? = optJSONArray("audio_sources")?.objects()
        ?.sortedBy { if (it.optString("source") == "soundcloud") 0 else 1 }
        ?.firstNotNullOfOrNull { it.text("url") }

    private fun JSONObject.picture(): String? = optJSONObject("media")?.let { it.text("picture_medium_large") ?: it.text("picture_medium") }
    private fun JSONObject.text(key: String): String? = if (isNull(key)) null else optString(key).trim().takeIf { it.isNotEmpty() }
    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
    private fun clean(s: String) = Html.fromHtml(s, Html.FROM_HTML_MODE_LEGACY).toString().trim()
}
