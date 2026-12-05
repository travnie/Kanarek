package com.kanarek.ui

import com.kanarek.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BenchModeTest {
    @Test fun cannotSwitchToHostedWithoutValidatedInternet() {
        assertFalse(shouldUseHostedInternet(false, false))
        assertFalse(shouldUseHostedInternet(false, true))
        assertFalse(shouldUseHostedInternet(true, false))
    }

    @Test fun hostedRequiresInternetAndValidation() {
        assertTrue(shouldUseHostedInternet(true, true))
    }

    @Test fun scanKeepsAnAlreadyOpenHostedOnlyBench() {
        assertFalse(shouldSelectScanBench(true, true, false))
        assertFalse(shouldSelectScanBench(true, false, true))
        assertTrue(shouldSelectScanBench(true, true, true))
        assertTrue(shouldSelectScanBench(false, true, false))
    }

    @Test fun hostedFailureNoticeReflectsAvailableFallback() {
        assertEquals(R.string.tools_online_load_failed, hostedFailureNotice(true, false))
        assertEquals(R.string.tools_hosted_only_load_failed, hostedFailureNotice(false, false))
        assertNull(hostedFailureNotice(true, true))
        assertNull(hostedFailureNotice(false, true))
    }
}
