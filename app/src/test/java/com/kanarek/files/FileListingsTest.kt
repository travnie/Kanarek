package com.kanarek.files

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FileListingsTest {
    private fun file(name: String) = NativeFile(Uri.parse("content://example.test/$name"))

    private suspend fun load(
        sources: List<NativeFile>,
        query: (Uri) -> FileListing,
    ): Map<NativeFile, FileListing> {
        val loaded = mutableMapOf<NativeFile, FileListing>()
        withTimeout(10_000) {
            FileListings.load(sources, { uri, _ -> query(uri) }, timeoutMs = 200) { source, listing ->
                loaded[source] = listing
            }
        }
        return loaded
    }

    @Test fun providersThatIgnoreCancellationDoNotBlockTheRest() = runBlocking {
        val release = CountDownLatch(1)
        val asked = CopyOnWriteArrayList<Uri>()
        val good = file("good")
        val sources = List(4) { file("hung$it") } + good
        val query = { uri: Uri ->
            asked += uri
            // Bounded so a regression fails the test instead of hanging it.
            if (uri != good.uri) release.await(5, TimeUnit.SECONDS)
            FileListing(uri.lastPathSegment, 1)
        }
        try {
            assertEquals(mapOf(good to FileListing("good", 1)), load(sources, query))
            // A second load must not stack another query on a stuck one.
            assertEquals(mapOf(good to FileListing("good", 1)), load(sources, query))
        } finally {
            release.countDown()
        }
        assertEquals(6, asked.size)
        assertEquals(2, asked.count { it == good.uri })
    }

    @Test fun failedQueryIsNotReportedAndIsAskedAgain() = runBlocking {
        val asked = CopyOnWriteArrayList<Uri>()
        val broken = file("broken")
        val sources = listOf(broken, NativeFile(null, "text", 1))
        val query = { uri: Uri ->
            asked += uri
            if (asked.size == 1) throw SecurityException("no grant")
            FileListing("back", 2)
        }
        assertEquals(emptyMap<NativeFile, FileListing>(), load(sources, query))
        assertEquals(mapOf(broken to FileListing("back", 2)), load(sources, query))
        assertEquals(listOf(broken.uri, broken.uri), asked.toList())
    }

    /** Answers like a cloud provider that is still starting up. */
    class LoadingProvider : ContentProvider() {
        override fun onCreate() = true
        private var loadingAnswers = 2

        override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?): Cursor {
            val names = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
            if (loadingAnswers-- > 0) {
                return object : MatrixCursor(names) {
                    override fun getExtras() = Bundle().apply { putBoolean(DocumentsContract.EXTRA_LOADING, true) }
                }
            }
            return MatrixCursor(names).apply { addRow(arrayOf<Any>("report.pdf", 47L)) }
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0
    }

    @Test fun stillLoadingProviderIsAskedAgain() {
        Robolectric.setupContentProvider(LoadingProvider::class.java, "cloud.test")
        val resolver = RuntimeEnvironment.getApplication().contentResolver
        val listing = NativeFiles.openable(resolver, Uri.parse("content://cloud.test/doc"), null)
        assertEquals(FileListing("report.pdf", 47), listing)
    }

    class OfflineProvider : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?): Cursor =
            object : MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)) {
                override fun getExtras() = Bundle().apply { putString(DocumentsContract.EXTRA_ERROR, "offline") }
            }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0
    }

    @Test fun providerErrorIsAFailureNotANamelessFile() {
        Robolectric.setupContentProvider(OfflineProvider::class.java, "offline.test")
        val resolver = RuntimeEnvironment.getApplication().contentResolver
        val uri = Uri.parse("content://offline.test/doc")
        assertTrue(runCatching { NativeFiles.openable(resolver, uri, null) }.isFailure)
    }

    @Test fun silentProviderIsAFailureNotANamelessFile() {
        val resolver = RuntimeEnvironment.getApplication().contentResolver
        assertTrue(runCatching { NativeFiles.openable(resolver, checkNotNull(file("absent").uri), null) }.isFailure)
    }
}
