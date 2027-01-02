package com.kanarek.files

import android.content.Intent
import android.os.Bundle
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ShareReplayGuardTest {
    private fun share() = Intent(Intent.ACTION_SEND)

    private fun ShareReplayGuard.restored(): ShareReplayGuard = ShareReplayGuard(Bundle().also(::save))

    private fun launched(id: Long = 1) = ShareReplayGuard(null).apply {
        assertTrue(accepts(share()))
        launched(id)
    }

    @Test fun handledLaunchShareStaysGoneAcrossRepeatedRestores() {
        val guard = launched()
        guard.handled(1)
        val once = guard.restored()
        assertFalse(once.accepts(share()))
        assertFalse(once.restored().accepts(share()))
    }

    @Test fun unhandledLaunchShareIsRedelivered() {
        val guard = launched()
        guard.handled(2)
        assertTrue(guard.restored().accepts(share()))
    }

    @Test fun laterDeliverySurvivesEvenAfterLaunchShareWasHandled() {
        val guard = launched()
        guard.handled(1)
        val later = share().also(guard::markLateDelivery)
        assertTrue(guard.restored().accepts(later))
    }

    @Test fun senderCannotForgeLateDelivery() {
        val guard = launched()
        guard.handled(1)
        val forged = share().putExtra("com.kanarek.extra.LATE_DELIVERY", true)
        assertFalse(guard.restored().accepts(forged))
    }

    @Test fun relaunchFromRecentsWithoutStateDoesNotReplay() {
        val guard = ShareReplayGuard(null)
        val fromRecents = share().addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
        assertFalse(guard.accepts(fromRecents))
        assertFalse(guard.restored().accepts(share()))
    }

    @Test fun restoredFromRecentsKeepsAnUnhandledShare() {
        val fromRecents = share().addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
        assertTrue(launched().restored().accepts(fromRecents))
    }
}
