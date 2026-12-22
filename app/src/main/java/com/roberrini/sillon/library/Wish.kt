package com.roberrini.sillon.library

import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import com.roberrini.sillon.data.Song

/** Follows a cleanup rule written in your own words, with the AI model that Android keeps on the phone. No text leaves it. */
class Wish(val text: String) {
    private val model by lazy { Generation.getClient() }

    /** Null when the rule leaves this song alone. Throws when the model can't answer. */
    suspend fun apply(song: Song, file: String): Suggestion? {
        val day = Shows.day(song.track.info, song.title, file)
        val facts = listOf(
            "title" to Shows.undated(Tidy.clean(song.title)), "artist" to song.artist, "album" to song.albumTitle.orEmpty(),
            "date" to day?.let { Shows.title(ShowName(""), it) }.orEmpty(), "length" to "${song.track.durationMs / 60_000} minutes",
        )
        val answer = model.generateContent(
            generateContentRequest(TextPart(prompt(text, facts))) {
                temperature = 0f
                topK = 1
                candidateCount = 1
                maxOutputTokens = 160
            },
        ).candidates.firstOrNull()?.text ?: return null
        val (title, artist, album) = read(answer) ?: return null
        return Suggestion(song, title, artist, album, song.cover, day = day, sure = grounded("$title $artist $album", facts)).takeIf { it.changes }
    }

    /** Words it made up are what a small model gets wrong, so they are pointed out. */
    private fun grounded(result: String, facts: List<Pair<String, String>>): Boolean {
        val known = words(facts.joinToString(" ") { it.second } + " " + text)
        return words(result).all { it in known }
    }

    companion object {
        /** Whether this phone has the model, or can fetch it. */
        suspend fun possible(): Boolean = runCatching { Generation.getClient().checkStatus() != FeatureStatus.UNAVAILABLE }.getOrDefault(false)

        /** Android fetches the model once, for all apps. */
        suspend fun prepare() {
            val model = Generation.getClient()
            if (model.checkStatus() != FeatureStatus.AVAILABLE) model.download().collect { if (it is DownloadStatus.DownloadFailed) throw it.e }
        }

        private fun words(s: String) = s.split(Regex("\\s+")).map(Tidy::plain).filter { it.isNotEmpty() }.toSet()

        fun prompt(wish: String, facts: List<Pair<String, String>>) = """
            |You fill in the title, artist and album of one recording in a music library, following the owner's rule.
            |Use only words from the recording or the rule. If the rule isn't about this recording, copy its title, artist and album.
            |Answer with three lines and nothing else.
            |
            |## Rule
            |$wish
            |
            |## Recording
            |${facts.filter { it.second.isNotEmpty() }.joinToString("\n") { "${it.first}: ${it.second}" }}
            |
            |## Answer
            |title:
            |artist:
            |album:
        """.trimMargin()

        fun read(answer: String): Triple<String, String, String>? {
            fun line(name: String) = Regex("^\\W*$name\\W*:\\s*(.*)$", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)).find(answer)?.groupValues?.get(1)?.trim(' ', '*', '"', '“', '”')
            val title = line("title")?.takeIf { it.isNotEmpty() } ?: return null
            return Triple(title, line("artist").orEmpty(), line("album").orEmpty())
        }
    }
}
