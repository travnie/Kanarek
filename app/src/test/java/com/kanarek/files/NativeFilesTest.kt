package com.kanarek.files

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.mutableStateOf
import com.kanarek.ui.FilesWorkspace
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class NativeFilesTest {
    private val oneUri = Uri.parse("content://example.test/one")
    private val textMime = "text/plain"
    private val hello = "hello"
    private val resolver get() = RuntimeEnvironment.getApplication().contentResolver

    @Test fun streamBeyondBenchLimit() = runBlocking {
        val bytes = ByteArray(IncomingBenchFiles.MAX_PREVIEW_BYTES + 123) { it.toByte() }
        val expected = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        assertEquals(expected, NativeFiles.hash(ByteArrayInputStream(bytes)))
        val output = ByteArrayOutputStream()
        NativeFiles.copyStream(ByteArrayInputStream(bytes), output)
        assertArrayEquals(bytes, output.toByteArray())
        val prefix = NativeFiles.readPrefix(ByteArrayInputStream(bytes), FilePreviews.PREFIX_BYTES + 1)
        assertEquals(FilePreviews.PREFIX_BYTES + 1, prefix.size)
    }

    @Test fun rejectsNonContentAttachmentEvenWithTextFallback() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = textMime
            putExtra(Intent.EXTRA_TEXT, "not a fallback")
            data = Uri.parse("https://example.test/attachment")
        }
        assertNull(IncomingBenchFiles.fromIntent(intent, resolver))
        intent.data = null
        intent.clipData = ClipData.newRawUri("file", oneUri).apply {
            addItem(ClipData.Item(Uri.parse("file:///private.txt")))
        }
        assertNull(IncomingBenchFiles.fromIntent(intent, resolver))
    }

    @Test fun nullStreamUsesValidClipData() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = textMime
            putExtra(Intent.EXTRA_STREAM, null as Uri?)
            clipData = ClipData.newRawUri("file", oneUri)
        }
        assertEquals(listOf(oneUri), IncomingBenchFiles.fromIntent(intent, resolver)?.attachmentUris)
    }

    @Test fun wrongTypedStreamDoesNotHideMalformedAttachment() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = textMime
            putExtra(Intent.EXTRA_STREAM, "file:///private.txt")
            clipData = ClipData.newRawUri("file", oneUri)
        }
        assertNull(IncomingBenchFiles.fromIntent(intent, resolver))
    }

    @Test fun reselectingExistingUriRefreshesInspectionRatherThanAddingDuplicate() {
        val workspace = FilesWorkspace(mutableStateOf(arrayListOf()), mutableStateOf(null), mutableStateOf(false))
        assertTrue(workspace.add(listOf(oneUri)))
        val revision = workspace.revision
        assertTrue(workspace.add(listOf(oneUri)))
        assertEquals(listOf(NativeFile(oneUri)), workspace.sources)
        assertEquals(NativeFile(oneUri), workspace.selected)
        assertTrue(workspace.revision > revision)
        assertFalse(workspace.add(emptyList()))
    }

    @Test fun preservesPlainTextWithoutAttachment() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = textMime
            putExtra(Intent.EXTRA_TEXT, hello)
        }
        val result = checkNotNull(IncomingBenchFiles.fromIntent(intent, resolver))
        assertEquals(hello, result.inlineText)
        assertTrue(result.attachmentUris.isEmpty())
    }

    @Test fun multipleAttachmentsDeduplicatedAndNativeOnly() {
        val one = oneUri
        val two = Uri.parse("content://example.test/two")
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "application/octet-stream"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(one, two))
            clipData = ClipData.newRawUri("file", one)
        }
        val result = checkNotNull(IncomingBenchFiles.fromIntent(intent, resolver))
        assertEquals(listOf(one, two), result.attachmentUris)
        assertTrue(IncomingBenchFiles.destinations(result).isEmpty())
    }

    @Test fun restoresOnlyUriHandlesNotSharedText() {
        val uris = mutableStateOf(arrayListOf<String>())
        val selection = mutableStateOf<String?>(null)
        val pendingExport = mutableStateOf(false)
        val first = FilesWorkspace(uris, selection, pendingExport)
        val uri = oneUri
        assertTrue(first.add(listOf(uri)))
        assertTrue(first.add(IncomingBenchFile(1, null, "shared-text.txt", textMime, 5, BenchFileTarget.DOC, hello)))
        assertTrue(first.add(IncomingBenchFile(2, null, "shared-text.txt", textMime, 5, BenchFileTarget.DOC, "world")))
        assertEquals(3, first.sources.size)
        first.unfinishedExport = true
        val restored = FilesWorkspace(uris, selection, pendingExport)
        assertEquals(listOf(NativeFile(uri)), restored.sources)
        assertNull(restored.selected)
        assertTrue(restored.unfinishedExport)
    }

    @Test fun pendingSaveRestoresOriginalUriNotCurrentSelection() {
        val uris = mutableStateOf(arrayListOf<String>())
        val selection = mutableStateOf<String?>(null)
        val pendingExport = mutableStateOf(false)
        val pendingKey = mutableStateOf<String?>(null)
        val first = FilesWorkspace(uris, selection, pendingExport, pendingKey)
        val secondUri = Uri.parse("content://example.test/second")
        assertTrue(first.add(listOf(oneUri, secondUri)))
        first.beginExport(NativeFile(oneUri))
        first.select(NativeFile(secondUri))
        val restored = FilesWorkspace(uris, selection, pendingExport, pendingKey)
        assertTrue(restored.hasPendingExport)
        assertEquals(NativeFile(oneUri), restored.takeExportSource())
        assertFalse(restored.hasPendingExport)
        assertEquals(NativeFile(secondUri), restored.selected)
    }

    @Test fun newDestinationMustBeEmptyRegularAndNotTheSourceInode() {
        val source = FileIdentity(1, 100)
        val distinct = FileIdentity(1, 101)
        assertFalse(NativeFiles.isNewDestination(true, 0, source, source))
        assertFalse(NativeFiles.isNewDestination(true, 1, source, distinct))
        assertFalse(NativeFiles.isNewDestination(false, 0, source, distinct))
        assertTrue(NativeFiles.isNewDestination(true, 0, source, distinct))
    }

    @Test fun blocksSameDocumentAndTreeAlias() {
        val uri = Uri.parse("content://provider/document/abc")
        val alias = Uri.parse("content://provider/tree/root/document/abc")
        assertTrue(NativeFiles.sameDocument(uri, uri))
        assertTrue(NativeFiles.sameDocument(uri, alias))
        assertFalse(NativeFiles.sameDocument(uri, Uri.parse("content://other/document/abc")))
    }
}
