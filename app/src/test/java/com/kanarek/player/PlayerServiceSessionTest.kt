package com.kanarek.player

import android.os.Looper
import androidx.media3.session.MediaSession
import com.kanarek.data.Station
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
}
