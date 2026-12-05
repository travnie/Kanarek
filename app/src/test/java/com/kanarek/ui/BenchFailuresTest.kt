package com.kanarek.ui

import com.kanarek.files.BenchImportException
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BenchFailuresTest {
    private val failed = "failed"
    private val large = "large"

    @Test fun importKeepsSizeErrorAndRecoversProviderFailures() {
        assertEquals(large, benchImportErrorMessage(
            BenchImportException(BenchImportException.Reason.TOO_LARGE), failed, large,
        ))
        for (error in listOf(IOException(), SecurityException(), NullPointerException(), UnsupportedOperationException())) {
            assertEquals(failed, benchImportErrorMessage(error, failed, large))
        }
    }

    @Test fun exportRecoversProviderFailures() = runBlocking {
        assertTrue(attemptExport {})
        for (error in listOf(IOException(), SecurityException(), NullPointerException(), UnsupportedOperationException())) {
            assertFalse(attemptExport { throw error })
        }
    }

    @Test fun cancellationAndFatalErrorsPropagate() {
        val cancelled = CancellationException("cancelled")
        assertSame(cancelled, assertThrows(CancellationException::class.java) {
            benchImportErrorMessage(cancelled, failed, large)
        })
        assertEquals(cancelled.message, assertThrows(CancellationException::class.java) {
            runBlocking { attemptExport { throw cancelled } }
        }.message)
        val fatal = AssertionError("fatal")
        assertSame(fatal, assertThrows(AssertionError::class.java) { recoverBenchFailure(fatal) })
    }

    @Test fun sameHostedImportPreservesPendingLoadWithoutRestartingIt() {
        assertTrue(hostedLoadAfterImport(true, true, true))
        assertFalse(hostedLoadAfterImport(true, true, false))
        assertTrue(hostedLoadAfterImport(true, false, false))
        assertFalse(hostedLoadAfterImport(false, true, true))
    }
}
