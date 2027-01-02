package com.kanarek.files

import android.content.Intent
import android.os.Bundle
import java.util.UUID

/**
 * Keeps a handled share from coming back. The system hands the original launch intent to a
 * recreated activity after process death, after destroying only the activity, and from Recents;
 * setIntent() survives none of those.
 */
internal class ShareReplayGuard(savedState: Bundle?) {
    private val restoring = savedState != null
    private var launchConsumed = savedState?.getBoolean(STATE_LAUNCH_CONSUMED) == true
    private var launchId: Long? = null

    /** Whether the intent onCreate() sees still has a share to deliver. */
    fun accepts(intent: Intent): Boolean {
        // A later delivery kept by setIntent() across a configuration change, not the launch one.
        if (isLateDelivery(intent)) return true
        if (!restoring && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) {
            launchConsumed = true
        }
        return !launchConsumed
    }

    // Per-process value: a sender cannot forge it, and it never outlives the process.
    fun isLateDelivery(intent: Intent): Boolean = intent.getStringExtra(EXTRA_LATE_DELIVERY) == processMarker

    fun markLateDelivery(intent: Intent) {
        intent.putExtra(EXTRA_LATE_DELIVERY, processMarker)
    }

    fun launched(id: Long) {
        launchId = id
    }

    /** The share was delivered, dismissed, or turned out to hold nothing. */
    fun handled(id: Long) {
        if (id == launchId) launchConsumed = true
    }

    fun save(outState: Bundle) {
        outState.putBoolean(STATE_LAUNCH_CONSUMED, launchConsumed)
    }

    private companion object {
        const val STATE_LAUNCH_CONSUMED = "kanarek.launchShareConsumed"
        const val EXTRA_LATE_DELIVERY = "com.kanarek.extra.LATE_DELIVERY"
        val processMarker = UUID.randomUUID().toString()
    }
}
