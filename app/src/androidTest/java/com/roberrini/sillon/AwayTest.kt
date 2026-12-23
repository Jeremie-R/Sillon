package com.roberrini.sillon

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.roberrini.sillon.data.Album
import com.roberrini.sillon.data.Song
import com.roberrini.sillon.data.Track
import com.roberrini.sillon.library.Tidy
import com.roberrini.sillon.ui.line
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** Shows that go from their own album to one with many shows. For an empty test phone with a connection. */
@RunWith(AndroidJUnit4::class)
class AwayTest {
    private val app = ApplicationProvider.getApplicationContext<App>()
    private val dao = app.dao
    private val mixed = "NTS Unique shows"

    private fun show(title: String, artist: String, album: String, art: String? = null, url: String? = null) = Song(
        Track(kind = if (url != null) Track.EPISODE else Track.SONG, title = title, artist = artist, durationMs = 3_600_000, localUri = "content://1", art = art, remoteUrl = url?.let { "https://www.nts.live/shows/$it" }),
        album, "/album.jpg",
    )

    /** For what was moved before Sillon kept the names. */
    @Test fun tidyUpFindsLostNamesAndPictures() = runBlocking {
        val birch = "sofie-birch/episodes/sofie-birch-28th-july-2025"
        listOf(
            Triple(show("12 Jul 2025", "ADAB & NTS", mixed), "Heaven is in You w- ADAB - 2025-7-12", "Heaven is in You"),
            Triple(show("1 Jun 2020", "Malibu & NTS", "NTS Guests"), "Guests - Malibu (2020-06-01)", "Malibu"),
            Triple(show("28 Jul 2025", "Sofie Birch & NTS", mixed, url = birch), "Ambient-Sofie-Birch-2025-07-28", "Ambient Abracadabra"),
            // Named by hand: only the picture is missing.
            Triple(show("My birthday show", "Sofie Birch & NTS", mixed, url = birch), "Ambient Abracadabra w- Sofie Birch - 2025-7-28", "My birthday show"),
        ).map { (song, file, name) ->
            async {
                assertEquals(name, true, Tidy.isMessy(song))
                val s = Tidy.suggest(song, file)
                assertEquals(listOf(name, song.artist, song.albumTitle), listOf(s?.title, s?.artist, s?.album))
                assertNotEquals("/album.jpg", s?.art)
            }
        }.awaitAll()
        // The search doesn't list this one, but the show does. Its picture has the day it was made in its name.
        val adab = Tidy.suggest(show("12 Jul 2025", "ADAB & NTS", mixed), "Heaven is in You w- ADAB - 2025-7-12")
        assertEquals(adab?.art, true, "_1752105600" in adab?.art.orEmpty())
        // In their own album they stay as they are.
        val home = listOf(
            show("28 Jul 2025", "Sofie Birch & NTS", "Ambient Abracadabra", url = birch) to "Ambient Abracadabra w- Sofie Birch - 2025-7-28",
            show("28 Jul 2025", "Sofie Birch & NTS", "Ambient Abracadabra", url = birch) to "Ambient-Sofie-Birch-2025-07-28",
            show("24 Sep 2026", "Malibu & NTS", "United In Flames") to "United In Flames w- Malibu (2026-09-24)",
        )
        assertEquals(listOf(null, null, null), home.map { (song, file) -> async { Tidy.suggest(song, file)?.title } }.awaitAll())
        assertEquals(false, Tidy.isMessy(show("Platos Combinados", "Joe Cotch & NTS", mixed, art = "/own.jpg")))
    }

    @Test fun movingKeepsNameAndPicture() = runBlocking {
        val home = dao.insert(Album(title = "Platos Combinados", artist = "NTS", art = "/platos.jpg"))
        val many = dao.insert(Album(title = mixed, art = "/many.jpg"))
        val id = dao.insert(Track(title = "15 Dec 2023", artist = "Joe Cotch & NTS", albumId = home, durationMs = 3_600_000, localUri = "content://test/platos"))
        val music = dao.insert(Track(title = "Oi Toli", artist = "merope", art = "/oi.jpg", durationMs = 240_000, localUri = "content://test/oi"))
        suspend fun now(id: Long) = dao.songs(listOf(id)).single()

        app.library.moveNow(listOf(id, music), many)
        assertEquals(listOf("Platos Combinados", "/platos.jpg", "Joe Cotch & NTS · 15 Dec 2023"), now(id).let { listOf(it.title, it.cover, it.line()) })
        // An ordinary song takes the album's cover, like before.
        assertEquals(listOf("Oi Toli", "/many.jpg"), now(music).let { listOf(it.title, it.cover) })

        app.library.moveNow(listOf(id), home)
        assertEquals(listOf("15 Dec 2023", "/platos.jpg", "Platos Combinados · Joe Cotch & NTS"), now(id).let { listOf(it.title, it.cover, it.line()) })

        // The same by typing another album, and by removing the album.
        app.library.editSong(id, "15 Dec 2023", "Joe Cotch & NTS", mixed, "/platos.jpg").join()
        assertEquals(listOf("Platos Combinados", mixed), now(id).let { listOf(it.title, it.albumTitle) })
        app.library.moveNow(listOf(id), home)
        app.library.deleteAlbum(home).join()
        delay(300)
        assertEquals("Platos Combinados", now(id).title)
        assertNull(now(id).albumTitle)
        assertEquals("/platos.jpg", now(id).cover)
    }
}
