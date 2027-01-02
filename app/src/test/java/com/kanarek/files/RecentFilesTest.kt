package com.kanarek.files

import android.net.Uri
import androidx.compose.runtime.mutableStateOf
import com.kanarek.ui.FilesWorkspace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RecentFilesTest {
    @get:Rule val folder = TemporaryFolder()

    private class FakeGrants : UriGrants {
        val held = mutableSetOf<Uri>()
        var refused = emptySet<Uri>()
        override fun take(uri: Uri) = (uri !in refused).also { if (it) held += uri }
        // Like the platform: releasing needs the user id, but held() reports URIs without it.
        override fun release(uri: Uri) { held -= uri }
        override fun held() = held.map {
            it.buildUpon().encodedAuthority(it.encodedAuthority?.substringAfterLast('@')).build()
        }.toSet()
    }

    private val grants = FakeGrants()
    private val storage by lazy { folder.newFile("recent.json").also { it.delete() } }
    private fun recents() = RecentFiles(storage, grants) { 7 }
    private fun uri(name: Any) = Uri.parse("content://example.test/$name")
    private fun RecentFiles.uris() = files.value.map { it.uri }

    @Test fun newestFirstAndEvictedEntriesLoseTheirGrant() {
        val recents = recents()
        repeat(RecentFiles.MAX_ENTRIES + 1) { recents.add(listOf(uri(it))) }
        assertEquals(RecentFiles.MAX_ENTRIES, recents.files.value.size)
        assertEquals(uri(RecentFiles.MAX_ENTRIES), recents.uris().first())
        assertEquals(recents.uris().toSet(), grants.held)
    }

    @Test fun fullListForgetsClosedFilesBeforeOpenOnes() {
        val recents = recents()
        val open = setOf(uri(0))
        repeat(RecentFiles.MAX_ENTRIES + 1) { recents.add(listOf(uri(it)), open) }
        assertEquals(RecentFiles.MAX_ENTRIES, recents.files.value.size)
        assertEquals(uri(0), recents.uris().last())
        assertEquals(false, uri(1) in recents.uris())
        assertEquals(recents.uris().toSet(), grants.held)
    }

    @Test fun sizeAndTypeSurviveAReopenAndARestart() {
        val recents = recents()
        recents.add(listOf(uri(1)))
        recents.describe(uri(1), "a.pdf", 47, "application/pdf")
        recents.describe(uri(1), null)
        recents.add(listOf(uri(1)))
        val restarted = recents().apply { reconcile() }
        assertEquals(listOf(RecentFile(uri(1), "a.pdf", 7, 47, "application/pdf")), restarted.files.value)
    }

    @Test fun refusedGrantLeavesNoEntry() {
        grants.refused = setOf(uri("no"))
        val recents = recents()
        recents.add(listOf(uri("no"), uri("yes")))
        assertEquals(listOf(uri("yes")), recents.uris())
    }

    @Test fun survivesRestartAndKeepsTheNameOnReopen() {
        recents().apply {
            add(listOf(uri(1), uri(2)))
            describe(uri(1), "one.txt")
            add(listOf(uri(1)))
        }
        val restarted = recents().apply { reconcile() }
        assertEquals(listOf(uri(1), uri(2)), restarted.uris())
        assertEquals("one.txt", restarted.files.value.first().name)
    }

    @Test fun reconcileDropsEntriesWithoutGrantsAndGrantsWithoutEntries() {
        recents().add(listOf(uri(1), uri(2)))
        grants.held.remove(uri(1))
        grants.held.add(uri("stray"))
        val recents = recents().apply { reconcile() }
        assertEquals(listOf(uri(2)), recents.uris())
        assertEquals(setOf(uri(2)), grants.held)
    }

    @Test fun otherProfileEntrySurvivesReconcile() {
        val work = Uri.parse("content://10@example.test/work")
        recents().add(listOf(work))
        val recents = recents().apply { reconcile() }
        assertEquals(listOf(work), recents.uris())
        assertEquals(setOf(work), grants.held)
        recents.clear()
        assertTrue(grants.held.isEmpty())
    }

    @Test fun revokedEntryLeavesOnTheNextOpen() {
        val recents = recents()
        recents.add(listOf(uri(1), uri(2)))
        grants.held.remove(uri(1))
        grants.refused = setOf(uri(1))
        recents.add(listOf(uri(1)))
        assertEquals(listOf(uri(2)), recents.uris())
    }

    @Test fun damagedStorageIsAnEmptyList() {
        recents().add(listOf(uri(1)))
        storage.writeText("{not json")
        val recents = recents().apply { reconcile() }
        assertTrue(recents.uris().isEmpty())
        assertTrue(grants.held.isEmpty())
    }

    @Test fun removeAndClearReleaseGrants() {
        val recents = recents()
        recents.add(listOf(uri(1), uri(2), uri(3)))
        recents.remove(uri(2))
        assertEquals(setOf(uri(1), uri(3)), grants.held)
        recents.clear()
        assertTrue(recents.uris().isEmpty())
        assertTrue(grants.held.isEmpty())
    }

    @Test fun clearKeepsTheFilesThatAreOpen() {
        val recents = recents()
        recents.add(listOf(uri(1), uri(2)))
        recents.clear(setOf(uri(1), uri("never-remembered")))
        assertEquals(listOf(uri(1)), recents.uris())
        assertEquals(setOf(uri(1)), grants.held)
    }

    @Test fun namesStayOutOfBackedUpStorage() {
        val context = RuntimeEnvironment.getApplication()
        assertEquals(context.noBackupFilesDir, RecentFiles.storage(context).parentFile)
    }

    @Test fun workspaceReportsOnlyAcceptedOpens() {
        val opened = mutableListOf<List<Uri>>()
        val workspace = FilesWorkspace(mutableStateOf(arrayListOf()), mutableStateOf(null), mutableStateOf(false)) {
            opened += it
        }
        workspace.add(listOf(uri(1)))
        workspace.add(listOf(Uri.parse("file:///private")))
        assertEquals(listOf(listOf(uri(1))), opened)
    }
}
