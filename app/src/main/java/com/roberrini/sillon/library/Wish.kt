package com.roberrini.sillon.library

import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import com.roberrini.sillon.data.Song

/**
 * A cleanup rule written in your own words. The AI model that Android keeps on the phone reads it once and turns it
 * into a [Pattern]. From there on it is ordinary code, so every song is treated the same and nothing is made up.
 */
object Wish {
    /** Whether this phone has the model, or can fetch it. */
    suspend fun possible(): Boolean = runCatching { Generation.getClient().checkStatus() != FeatureStatus.UNAVAILABLE }.getOrDefault(false)

    /** Null when nothing usable came out of it. Throws when the model can't answer. [artists] are the names in your library. */
    suspend fun read(rule: String, artists: List<String>): Pattern? {
        val model = Generation.getClient()
        // Android fetches the model once, for all apps.
        if (model.checkStatus() != FeatureStatus.AVAILABLE) model.download().collect { if (it is DownloadStatus.DownloadFailed) throw it.e }
        val plain = Pattern.withoutExample(rule)
        val answer = model.generateContent(
            generateContentRequest(TextPart(prompt(plain))) {
                temperature = 0f
                topK = 1
                candidateCount = 1
                maxOutputTokens = 120
            },
        ).candidates.firstOrNull()?.text ?: return null
        return Pattern.of(answer, plain, artists)
    }

    private fun prompt(rule: String) = """
        |Convert one rule for a music library into five lines: for, title, artist, album, remove.
        |
        |Placeholders for what differs per recording: [title] [artist] [album] [show] [host] [topic] [date]. NTS shows are radio shows with a [show], a [host] and a [date].
        |- for: "NTS shows", "everything", or "artist" and a name
        |- title, artist, album: the new value. Write "same" for each one that the rule doesn't mention.
        |- remove: words to take out of titles, or "nothing"
        |
        |<example>
        |rule: the guest & Radio 5 should be the artist of my radio shows, the show is the album, and the title is the day
        |for: NTS shows
        |title: [date]
        |artist: [host] & Radio 5
        |album: [show]
        |remove: nothing
        |</example>
        |<example>
        |rule: no (Live) in titles
        |for: everything
        |title: same
        |artist: same
        |album: same
        |remove: Live
        |</example>
        |<example>
        |rule: put all Miles Davis in an album named Trumpet
        |for: artist Miles Davis
        |title: same
        |artist: same
        |album: Trumpet
        |remove: nothing
        |</example>
        |
        |Convert only this rule. Write the five lines and nothing else.
        |rule: $rule
    """.trimMargin()
}

/** What a rule comes down to. A field without a value stays as it is. */
data class Pattern(
    val scope: Scope, val title: String? = null, val artist: String? = null, val album: String? = null, val remove: List<String> = emptyList(),
) {
    sealed interface Scope {
        data object All : Scope
        data object Shows : Scope
        data object NoAlbum : Scope
        data class By(val artist: String) : Scope
    }

    /** What you get to read, to check that it was understood. */
    fun says(): String {
        val about = when (scope) {
            Scope.All -> "All songs"
            Scope.Shows -> "NTS shows"
            Scope.NoAlbum -> "Songs without an album"
            is Scope.By -> "Songs by ${scope.artist}"
        }
        fun line(name: String, value: String?) = value?.let { "$name: ${it.replace(HOLE) { hole -> hole.groupValues[1] }}" }
        return listOfNotNull(
            about, line("title", title), line("artist", artist), line("album", album),
            remove.takeIf { it.isNotEmpty() }?.let { "without ${it.joinToString(" or ") { w -> if (w == YEAR) "a year" else "“$w”" }} in the title" },
        ).joinToString("  ·  ")
    }

    /** [plain] is what Tidy up makes of the song without a rule: it knows the show, the host and the date. Null when the rule isn't about this song. */
    fun apply(song: Song, plain: Suggestion?): Suggestion? {
        val now = plain ?: Suggestion(song, song.title, song.artist, song.albumTitle.orEmpty(), song.cover)
        val isShow = Shows.isDay(now.title)
        val about = when (scope) {
            Scope.All -> true
            Scope.Shows -> isShow
            Scope.NoAlbum -> song.albumTitle == null && !isShow
            is Scope.By -> Tidy.plain(scope.artist) in Tidy.plain(now.artist)
        }
        if (!about) return null
        val parts = mapOf(
            "title" to if (isShow && !Shows.isDay(song.title)) Shows.undated(Tidy.clean(song.title)) else now.title,
            "artist" to now.artist, "album" to now.album,
            "show" to if (isShow) now.album else "", "host" to if (isShow) now.artist.removeSuffix(Shows.NTS).removeSuffix(" & ") else "",
            "topic" to if (isShow) now.title.substringAfter(" – ", "") else "", "date" to if (isShow) now.title.substringBefore(" – ") else "",
        )
        fun fill(pattern: String?, old: String) = pattern?.replace(HOLE) { parts[it.groupValues[1]].orEmpty() }?.let(::mend)?.ifEmpty { null } ?: old
        val home = fill(album, now.album)
        // In another album than its own, a show needs more than its date.
        val named = if (isShow && title == null) Shows.moved(now.title, now.artist, null, now.album, home) else fill(title, now.title)
        val cut = if (isShow && title == null) named else remove.fold(named) { t, w -> t.replace(if (w == YEAR) A_YEAR else Regex("(?<!\\w)${Regex.escape(w)}(?!\\w)", RegexOption.IGNORE_CASE), "") }
        val by = fill(artist, now.artist)
        return Suggestion(
            song, if (cut == named) named else mend(cut).ifEmpty { named }, by, home, now.art,
            // Hosts share a show's album, whatever the rule calls them.
            albumArtist = if (isShow) Shows.NTS else by, day = now.day,
        ).takeIf { it.changes }
    }

    companion object {
        const val YEAR = "year"
        private val A_YEAR = Regex("\\b(19|20)\\d\\d\\b")
        private val HOLE = Regex("\\[(title|artist|album|show|host|topic|date)]")
        private val QUOTED = Regex("[\"“«]([^\"”»]*\\bw/[^\"”»]+)[\"”»]", RegexOption.IGNORE_CASE)
        private val ABOUT_SHOWS = Regex("\\b(nts|radio|shows?|episodes?|mix(es)?|[ée]missions?|podcasts?)\\b", RegexOption.IGNORE_CASE)
        private val NO_ALBUM = Regex("\\b(no|without|sans)\\b.*\\balbum", RegexOption.IGNORE_CASE)
        private val ABOUT_TITLES = Regex("titles?\\b|titres?\\b|names?\\b|noms?\\b", RegexOption.IGNORE_CASE)

        /** An example in a rule, like “the breakfast show w/ Flo”, would end up on every show. */
        fun withoutExample(rule: String): String {
            val name = QUOTED.find(rule)?.let { Shows.read(it.groupValues[1].trim()) } ?: return rule
            return listOf(name.show to "[show]", name.host.orEmpty() to "[host]").filter { it.first.length > 1 }
                .fold(rule) { r, (example, hole) -> r.replace(Regex("(?<!\\w)${Regex.escape(example)}(?!\\w)", RegexOption.IGNORE_CASE), hole) }
        }

        fun of(answer: String, rule: String, artists: List<String>): Pattern? {
            fun line(name: String) = Regex("^\\W*$name\\W*:[ \\t]*(.*)$", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)).find(answer)?.groupValues?.get(1)?.trim(' ', '*', '"', '“', '”', '.').orEmpty()
            val ruleWords = words(rule)

            fun value(name: String): String? {
                val raw = line(name)
                if (Tidy.plain(raw) in setOf("", "same", "nothing", "none", "unchanged", name)) return null
                val filled = raw.replace(Regex("(?<!\\[)\\b(show name|name of the show|the show)\\b(?!])", RegexOption.IGNORE_CASE), "[show]")
                    .replace(Regex("(?<!\\[)\\b(the )?(date|host|topic)( of the show)?\\b(?!])", RegexOption.IGNORE_CASE)) { "[${it.groupValues[2].lowercase()}]" }
                // Only words from the rule, and a title that is the same for every song is never what was meant.
                if (!words(filled.replace(HOLE, " ")).all { it in ruleWords } || (name == "title" && !HOLE.containsMatchIn(filled))) return null
                return filled
            }

            val (title, artist, album) = Triple(value("title"), value("artist"), value("album"))
            val remove = line("remove").split(Regex(",|\\band\\b|\\bor\\b|&")).map { it.trim(' ', '"', '“', '”', '[', ']', '(', ')') }
                .map { if (it.equals("years", true)) YEAR else it }
                .filter { w -> w.isNotEmpty() && w.lowercase() !in setOf("everything", "nothing", "none", "same") && words(w).all { it in ruleWords || it == YEAR } }
                // “Without NTS” can be about the artist.
                .takeIf { ABOUT_TITLES.containsMatchIn(rule) || (title == null && artist == null && album == null) }.orEmpty()
            if (title == null && artist == null && album == null && remove.isEmpty()) return null

            val about = line("for")
            val someone = artists.filter { it.length > 1 && it != Shows.NTS && !it.endsWith(" & ${Shows.NTS}") && Regex("(?<!\\w)${Regex.escape(it)}(?!\\w)", RegexOption.IGNORE_CASE).containsMatchIn(about) }.maxByOrNull { it.length }
            val scope = when {
                someone != null -> Scope.By(someone)
                about.startsWith("artist ", true) && words(about.drop(7)).all { it in ruleWords } -> Scope.By(about.drop(7).trim(' ', ':', '"'))
                NO_ALBUM.containsMatchIn(about) -> Scope.NoAlbum
                ABOUT_SHOWS.containsMatchIn(about) -> Scope.Shows
                // Only shows have these.
                listOf(title, artist, album).any { it != null && Regex("\\[(show|host|topic|date)]").containsMatchIn(it) } -> Scope.Shows
                else -> Scope.All
            }
            return Pattern(scope, title.takeIf { it != "[title]" }, artist.takeIf { it != "[artist]" }, album.takeIf { it != "[album]" }, remove)
                .takeIf { it.title != null || it.artist != null || it.album != null || it.remove.isNotEmpty() }
        }

        private fun words(s: String) = s.split(Regex("[\\s,/]+")).map(Tidy::plain).filter { it.isNotEmpty() }.toSet()

        /** Repairs what an empty part leaves behind: "() ", " - " at the end, "& NTS" without a host. */
        private fun mend(s: String) = s.replace(Regex("[(\\[]\\s*[)\\]]"), "").replace(Regex("\\s+"), " ").replace(Regex("(\\s[-–&·,]){2,}"), "$1").trim(' ', '-', '–', '&', '·', ',')
    }
}
