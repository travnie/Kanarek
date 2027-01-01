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
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "not a fallback")
            data = Uri.parse("https://example.test/attachment")
        }
        assertNull(IncomingBenchFiles.fromIntent(intent, resolver))
        intent.data = null
        intent.clipData = ClipData.newRawUri("file", Uri.parse("content://example.test/one")).apply {
            addItem(ClipData.Item(Uri.parse("file:///private.txt")))
        }
        assertNull(IncomingBenchFiles.fromIntent(intent, resolver))
    }

    @Test fun preservesPlainTextWithoutAttachment() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "hello")
        }
        val result = checkNotNull(IncomingBenchFiles.fromIntent(intent, resolver))
        assertEquals("hello", result.inlineText)
        assertTrue(result.attachmentUris.isEmpty())
    }

    @Test fun multipleAttachmentsDeduplicatedAndNativeOnly() {
        val one = Uri.parse("content://example.test/one")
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
        val uri = Uri.parse("content://example.test/one")
        assertTrue(first.add(listOf(uri)))
        assertTrue(first.add(IncomingBenchFile(1, null, "shared-text.txt", "text/plain", 5, BenchFileTarget.DOC, "hello")))
        first.unfinishedExport = true
        val restored = FilesWorkspace(uris, selection, pendingExport)
        assertEquals(listOf(NativeFile(uri)), restored.sources)
        assertNull(restored.selected)
        assertTrue(restored.unfinishedExport)
    }

    @Test fun blocksSameDocumentAndTreeAlias() {
        val uri = Uri.parse("content://provider/document/abc")
        val alias = Uri.parse("content://provider/tree/root/document/abc")
        assertTrue(NativeFiles.sameDocument(uri, uri))
        assertTrue(NativeFiles.sameDocument(uri, alias))
        assertFalse(NativeFiles.sameDocument(uri, Uri.parse("content://other/document/abc")))
    }
}
