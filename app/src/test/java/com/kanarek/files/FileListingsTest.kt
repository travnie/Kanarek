package com.kanarek.files

import android.net.Uri
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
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

    @Test fun silentProviderIsAFailureNotANamelessFile() {
        val resolver = RuntimeEnvironment.getApplication().contentResolver
        assertTrue(runCatching { NativeFiles.openable(resolver, checkNotNull(file("absent").uri), null) }.isFailure)
    }
}
