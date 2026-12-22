package com.roberrini.sillon

import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.roberrini.sillon.data.Album
import com.roberrini.sillon.data.Playlist
import com.roberrini.sillon.data.PlaylistTrack
import com.roberrini.sillon.data.Track
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** A show you have as a file and liked on NTS becomes one track. For an empty test phone, because it uses the app's own library. */
@RunWith(AndroidJUnit4::class)
class JoinTest {
    private val app = ApplicationProvider.getApplicationContext<App>()
    private val dao = app.dao

    private suspend fun file(title: String, artist: String, album: Long?, position: Long = 0) = dao.insert(
        Track(title = title, artist = artist, albumId = album, localUri = "content://test/$title/$artist", durationMs = 7_200_000, addedAt = 5, positionMs = position),
    )

    private suspend fun episode(title: String, info: String, likedAt: Long?, position: Long = 0) = dao.insert(
        Track(kind = Track.EPISODE, title = title, artist = "NTS", remoteUrl = "https://test/$title", art = "https://art/$title", info = info, likedAt = likedAt, positionMs = position),
    )

    @Test fun oneTrackWithTheFileAndTheHeart() = runBlocking {
        val withArt = dao.insert(Album(title = "Ambient Abracadabra", artist = "NTS", art = "/cover.jpg"))
        val noArt = dao.insert(Album(title = "Motive", artist = "NTS"))
        val a = file("28 Jul 2025", "Sofie Birch & NTS", withArt, position = 60_000)
        val b = file("30 Sep 2026", "NTS", noArt)
        val alone = file("12 Jul 2025", "ADAB & NTS", withArt)
        val ea = episode("Ambient Abracadabra w/ Sofie Birch", "28 Jul 2025 · Ambient", likedAt = 111, position = 5_000)
        val eb = episode("Motive", "30 Sep 2026 · Hip Hop", likedAt = null, position = 9_000)
        val other = episode("Awe w/ Laurel Halo", "13 Jan 2026 · Ambient", likedAt = 222)
        val onlyEpisode = dao.insert(Playlist(name = "one"))
        val both = dao.insert(Playlist(name = "two"))
        for ((list, ids) in listOf(onlyEpisode to listOf(other, ea), both to listOf(ea, a, eb))) ids.forEachIndexed { i, id -> dao.insert(PlaylistTrack(list, id, i)) }
        app.queueStore.save(listOf("track:$other", "track:$ea", "track:$alone"), 0, 1000)
        app.recents.add("track:$ea")
        app.recents.add("track:$other")

        ActivityScenario.launch(MainActivity::class.java)
        delay(6000)
        app.library.joinDoubles()
        delay(4000)

        assertNull(dao.track(ea))
        assertNull(dao.track(eb))
        val one = dao.track(a)!!
        assertEquals(listOf("28 Jul 2025", "Sofie Birch & NTS", "content://test/28 Jul 2025/Sofie Birch & NTS", "https://test/Ambient Abracadabra w/ Sofie Birch"), listOf(one.title, one.artist, one.localUri, one.remoteUrl))
        assertEquals(listOf<Any?>(111L, 60_000L, withArt, null, 5L, Track.EPISODE), listOf(one.likedAt, one.positionMs, one.albumId, one.art, one.addedAt, one.kind))
        val two = dao.track(b)!!
        assertEquals(listOf<Any?>(null, 9_000L, "https://art/Motive"), listOf(two.likedAt, two.positionMs, two.art))
        assertNull(dao.track(alone)!!.remoteUrl)
        assertEquals(222L, dao.track(other)!!.likedAt)
        assertEquals(listOf(other, a), dao.inPlaylist(onlyEpisode).first().map { it.id })
        assertEquals(setOf(a, b), dao.inPlaylist(both).first().map { it.id }.toSet())
        assertEquals(listOf("track:$other", "track:$a", "track:$alone"), app.queueStore.load()!!.ids)
        assertEquals(listOf("track:$other", "track:$a"), app.recents.ids.value.take(2))

        // The one in the player waits its turn.
        val c = file("5 Nov 2025", "NTS", dao.insert(Album(title = "Martelo", artist = "NTS")))
        val ec = episode("Martelo", "5 Nov 2025 · Rap", likedAt = 333)
        app.queueStore.save(listOf("track:$ec"), 0, 0)
        app.library.joinDoubles()
        assertEquals(333L, dao.track(ec)!!.likedAt)
        assertNull(dao.track(c)!!.remoteUrl)
        app.queueStore.save(listOf("track:$other"), 0, 0)
        app.library.joinDoubles()
        assertNull(dao.track(ec))
        assertEquals(333L, dao.track(c)!!.likedAt)
    }
}
