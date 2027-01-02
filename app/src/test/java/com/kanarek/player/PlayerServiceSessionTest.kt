package com.kanarek.player

import android.content.Intent
import android.os.Looper
import androidx.media3.session.MediaSession
import com.kanarek.data.Station
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlayerServiceSessionTest {
    @Test
    fun sessionIsRegisteredWhenPlaybackIsRequested() {
        val controller = Robolectric.buildService(PlayerService::class.java).create()
        val service = controller.get()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("browsing must not register the session", service.sessions.isEmpty())

        val session = ReflectionHelpers.getField<MediaSession>(service, "session")
        // Twice: pause and resume must register it once.
        listOf(true, false, true).forEach { play ->
            session.player.playWhenReady = play
            shadowOf(Looper.getMainLooper()).idle()
        }

        assertEquals(listOf(session), service.sessions)
        assertFalse("asking to play is not playing", service.uiState.value.hasPlayed)
        controller.destroy()
    }

    @Test
    fun rebuildingThePlaylistKeepsHasPlayed() {
        val controller = Robolectric.buildService(PlayerService::class.java).create()
        val service = controller.get()
        shadowOf(Looper.getMainLooper()).idle()
        val state = ReflectionHelpers.getField<MutableStateFlow<PlayerUiState>>(service, "_uiState")
        state.value = state.value.copy(hasPlayed = true)

        val stations = listOf(Station("1", "One", "https://example.com/one"))
        listOf(stations, emptyList()).forEach { playlist ->
            ReflectionHelpers.callInstanceMethod<Unit>(
                service,
                "setPlaylistInternal",
                ClassParameter.from(List::class.java, playlist),
                ClassParameter.from(String::class.java, null),
                ClassParameter.from(Boolean::class.javaPrimitiveType, false),
            )
            assertTrue(service.uiState.value.hasPlayed)
        }
        controller.destroy()
    }

    @Test
    fun widgetNextOnPausedPlaylistPlaysNeighbour() {
        val controller = Robolectric.buildService(PlayerService::class.java).create()
        val service = controller.get()
        awaitRestore(service)
        val session = ReflectionHelpers.getField<MediaSession>(service, "session")
        setPausedPlaylist(service, listOf(station("1"), station("2"), station("3")), startId = "1")
        assertFalse(session.player.playWhenReady)
        assertEquals(0, session.player.currentMediaItemIndex)

        service.onStartCommand(widgetAction(service, PlayerService.ACTION_NEXT), 0, 1)
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue("widget skip must start playback", session.player.playWhenReady)
        assertEquals(1, session.player.currentMediaItemIndex)
        assertEquals("2", session.player.currentMediaItem?.mediaId)
        assertEquals(listOf(session), service.sessions)
        controller.destroy()
    }

    @Test
    fun widgetPreviousOnPausedPlaylistPlaysNeighbour() {
        val controller = Robolectric.buildService(PlayerService::class.java).create()
        val service = controller.get()
        awaitRestore(service)
        val session = ReflectionHelpers.getField<MediaSession>(service, "session")
        setPausedPlaylist(service, listOf(station("1"), station("2"), station("3")), startId = "2")

        service.onStartCommand(widgetAction(service, PlayerService.ACTION_PREV), 0, 1)
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(session.player.playWhenReady)
        assertEquals(0, session.player.currentMediaItemIndex)
        assertEquals("1", session.player.currentMediaItem?.mediaId)
        controller.destroy()
    }

    @Test
    fun widgetSkipsAtListEndsStayAndPlay() {
        val controller = Robolectric.buildService(PlayerService::class.java).create()
        val service = controller.get()
        awaitRestore(service)
        val session = ReflectionHelpers.getField<MediaSession>(service, "session")
        val stations = listOf(station("1"), station("2"), station("3"))

        setPausedPlaylist(service, stations, startId = "3")
        service.onStartCommand(widgetAction(service, PlayerService.ACTION_NEXT), 0, 1)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(session.player.playWhenReady)
        assertEquals("3", session.player.currentMediaItem?.mediaId)

        setPausedPlaylist(service, stations, startId = "1")
        service.onStartCommand(widgetAction(service, PlayerService.ACTION_PREV), 0, 2)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(session.player.playWhenReady)
        assertEquals("1", session.player.currentMediaItem?.mediaId)
        controller.destroy()
    }

    @Test
    fun uiNextOnPausedPlaylistStaysPaused() {
        val controller = Robolectric.buildService(PlayerService::class.java).create()
        val service = controller.get()
        awaitRestore(service)
        val session = ReflectionHelpers.getField<MediaSession>(service, "session")
        setPausedPlaylist(service, listOf(station("1"), station("2")), startId = "1")

        service.next()
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse("UI skip must keep the paused state", session.player.playWhenReady)
        assertEquals(1, session.player.currentMediaItemIndex)
        controller.destroy()
    }

    private fun awaitRestore(service: PlayerService) {
        val job = ReflectionHelpers.getField<Job>(service, "restoreJob")
        repeat(500) {
            shadowOf(Looper.getMainLooper()).idle()
            if (job.isCompleted) return
            Thread.sleep(10)
        }
        fail("startup restore did not finish")
    }

    private fun station(id: String) = Station(id, "Station $id", "https://example.com/$id")

    private fun setPausedPlaylist(
        service: PlayerService,
        stations: List<Station>,
        startId: String,
    ) {
        ReflectionHelpers.callInstanceMethod<Unit>(
            service,
            "setPlaylistInternal",
            ClassParameter.from(List::class.java, stations),
            ClassParameter.from(String::class.java, startId),
            ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
    }

    private fun widgetAction(
        service: PlayerService,
        action: String,
    ): Intent = PlayerActionAuth.attach(service, Intent(service, PlayerService::class.java).setAction(action))
}
