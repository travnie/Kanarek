package com.kanarek.player

import android.os.Looper
import androidx.media3.session.MediaSession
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlayerServiceSessionTest {
    @Test
    fun sessionIsRegisteredWhenPlaybackIsRequested() {
        val controller = Robolectric.buildService(PlayerService::class.java).create()
        val service = controller.get()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("browsing must not register the session", service.sessions.isEmpty())
        assertFalse("nothing has played yet", service.uiState.value.hasPlayed)

        val session = ReflectionHelpers.getField<MediaSession>(service, "session")
        // Twice: pause and resume must register it once.
        listOf(true, false, true).forEach { play ->
            session.player.playWhenReady = play
            shadowOf(Looper.getMainLooper()).idle()
        }

        assertEquals(listOf(session), service.sessions)
        assertTrue("paused still counts as played", service.uiState.value.hasPlayed)
        controller.destroy()
    }
}
