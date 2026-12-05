package com.kanarek.ui

import android.app.Activity
import androidx.activity.result.ActivityResult
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BenchExportStoreTest {
    @Test fun stagedExportSurvivesIndependentStoreAccessAndCanBeDeleted() {
        val context = RuntimeEnvironment.getApplication()
        val bytes = byteArrayOf(0, 17, -1, 3)
        val token = BenchExportStore.stage(context, BenchExport("scan.png", "image/png", bytes))
        val stored = File(context.cacheDir, "bench-exports/$token")
        try {
            assertTrue(stored.isFile)
            assertArrayEquals(bytes, stored.readBytes())
        } finally {
            BenchExportStore.discard(context, token)
        }
        assertFalse(stored.exists())
    }

    @Test fun missingPickerUriDiscardsStagedBytes() {
        val context = RuntimeEnvironment.getApplication()
        val token = BenchExportStore.stage(context, BenchExport("scan.png", "image/png", byteArrayOf(1)))
        val tokenState = mutableStateOf<String?>(token)
        val state = BenchExportState(tokenState)
        val stored = File(context.cacheDir, "bench-exports/$token")
        try {
            runBlocking {
                state.finishPicker(context, this, ActivityResult(Activity.RESULT_OK, null))
            }
            assertTrue(state.failed)
            assertNull(tokenState.value)
            assertFalse(stored.exists())
        } finally {
            BenchExportStore.discard(context, token)
        }
    }

    @Test fun refusesArbitraryPaths() {
        val context = RuntimeEnvironment.getApplication()
        assertThrows(IllegalArgumentException::class.java) {
            BenchExportStore.discard(context, "../other-file")
        }
    }
}
