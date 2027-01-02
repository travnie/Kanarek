package com.kanarek.ui

import android.net.Uri
import androidx.compose.runtime.mutableStateOf
import com.kanarek.files.FileEntries
import com.kanarek.files.FileEntry
import com.kanarek.files.NativeFile
import com.kanarek.files.RecentFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FilesWorkspaceTest {
    private val opened = mutableListOf<List<Uri>>()
    private val workspace =
        FilesWorkspace(mutableStateOf(arrayListOf()), mutableStateOf(null), mutableStateOf(false)) { opened += it }

    private fun uri(name: String) = Uri.parse("content://example.test/$name")

    @Test fun oneFileOpensItsScreenAndSeveralStayOnTheList() {
        workspace.add(listOf(uri("a")))
        assertEquals(NativeFile(uri("a")), workspace.selected)
        workspace.add(listOf(uri("b"), uri("c")))
        assertNull(workspace.selected)
    }

    @Test fun rememberedFileOpensWithoutTakingASessionSlot() {
        workspace.open(uri("a"))
        assertEquals(emptyList<NativeFile>(), workspace.sources)
        assertEquals(NativeFile(uri("a")), workspace.selected)
        assertEquals(setOf(uri("a")), workspace.openUris())
        assertEquals(listOf(listOf(uri("a"))), opened)
        workspace.beginExport(NativeFile(uri("a")))
        workspace.close()
        assertEquals(setOf(uri("a")), workspace.openUris())
        assertEquals(NativeFile(uri("a")), workspace.takeExportSource())
    }

    @Test fun anOpenedRowKeepsItsNameWhenTheHistoryDropsIt() {
        val source = NativeFile(uri("a"))
        workspace.openRow(FileEntry(uri("a").toString(), source, "a.pdf", 51, null, 1))
        assertEquals(source, workspace.selected)
        assertEquals("a.pdf", FileEntries.entry(source, null, workspace.listings[source]).name)
    }

    @Test fun historyTakesOverTheSessionCopy() {
        workspace.add(listOf(uri("a"), uri("b")))
        workspace.settle(listOf(RecentFile(uri("a"), null, 1)))
        assertEquals(listOf(NativeFile(uri("b"))), workspace.sources)
    }

    @Test fun removalCanBeUndoneUntilItIsCommitted() {
        workspace.add(listOf(uri("a"), uri("b")))
        val first = uri("a").toString()
        val second = uri("b").toString()
        workspace.hide(listOf(first))
        workspace.hide(listOf(second))
        assertEquals(setOf(first, second), workspace.hidden)
        workspace.restore()
        assertEquals(emptySet<String>(), workspace.hidden)
        workspace.hide(listOf(first))
        assertEquals(listOf(uri("a")), workspace.commitRemovals())
        assertEquals(listOf(NativeFile(uri("b"))), workspace.sources)
        assertEquals(setOf(first), workspace.forgotten)
        // Picking it again brings it back.
        workspace.add(listOf(uri("a")))
        assertEquals(emptySet<String>(), workspace.forgotten)
    }

    @Test fun reopeningCancelsAPendingRemoval() {
        workspace.hide(listOf(uri("a").toString()))
        workspace.open(uri("a"))
        assertEquals(emptySet<String>(), workspace.hidden)
    }

    @Test fun aWaitingCopyKeepsItsSource() {
        workspace.add(listOf(uri("a")))
        workspace.beginExport(NativeFile(uri("a")))
        workspace.hide(listOf(uri("a").toString()))
        assertEquals(emptyList<Uri>(), workspace.commitRemovals())
        assertEquals(listOf(NativeFile(uri("a"))), workspace.sources)
    }
}
