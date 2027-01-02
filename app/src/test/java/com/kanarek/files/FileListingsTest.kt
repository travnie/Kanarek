package com.kanarek.files

import android.net.Uri
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FileListingsTest {
    private fun file(name: String) = NativeFile(Uri.parse("content://example.test/$name"))

    @Test fun providersThatIgnoreCancellationDoNotBlockTheRest() = runBlocking {
        val release = CountDownLatch(1)
        val good = file("good")
        val sources = List(4) { file("hung$it") } + good
        val loaded = mutableMapOf<NativeFile, FileListing>()
        try {
            withTimeout(10_000) {
                FileListings.load(
                    sources,
                    { uri, _ ->
                        if (uri != good.uri) release.await()
                        FileListing(uri.lastPathSegment, 1)
                    },
                    timeoutMs = 200,
                ) { source, listing -> loaded[source] = listing }
            }
        } finally {
            release.countDown()
        }
        assertEquals(mapOf(good to FileListing("good", 1)), loaded)
    }

    @Test fun failedQueryAndInlineTextProduceNoListing() = runBlocking {
        val loaded = mutableListOf<NativeFile>()
        FileListings.load(
            listOf(file("broken"), NativeFile(null, "text", 1)),
            { _, _ -> throw SecurityException("no grant") },
        ) { source, _ -> loaded += source }
        assertEquals(emptyList<NativeFile>(), loaded)
    }
}
