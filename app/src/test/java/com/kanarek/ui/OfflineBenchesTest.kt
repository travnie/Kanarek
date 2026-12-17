package com.kanarek.ui

import android.net.Uri
import android.webkit.WebView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class OfflineBenchesTest {
    @Test fun benchAssetMappingIsExplicit() {
        assertEquals(BenchKind.CODE, Bench.CODE.kind)
        assertEquals(BenchKind.DOC, Bench.DOC.kind)
        assertEquals(BenchKind.STREAM, Bench.STREAM.kind)
        assertEquals(BenchKind.entries.toSet(), Bench.entries.map { it.kind }.toSet())
        assertEquals("codebench", BenchKind.CODE.slug)
        assertEquals("docbench", BenchKind.DOC.slug)
        assertEquals("streambench", BenchKind.STREAM.slug)
        assertEquals(3, BenchKind.entries.size)
    }

    @Test fun localOriginsAreIsolated() {
        for (kind in BenchKind.entries) {
            assertTrue(OfflineBenches.isTrustedPage(Uri.parse(OfflineBenches.url(kind)), kind))
            assertTrue(OfflineBenches.isTrustedPage(Uri.parse(OfflineBenches.url(kind) + "#editor"), kind))
            assertFalse(OfflineBenches.isTrustedPage(
                Uri.parse(OfflineBenches.url(kind)),
                if (kind == BenchKind.DOC) BenchKind.CODE else BenchKind.DOC,
            ))
            assertFalse(OfflineBenches.isTrustedPage(Uri.parse(OfflineBenches.url(kind) + "?q=1"), kind))
            assertFalse(OfflineBenches.isTrustedPage(
                Uri.parse("http://appassets.androidplatform.net/benches/${kind.slug}/portable.html"),
                kind,
            ))
        }
    }

    @Test fun hostedPageTrustPinsHttpsOrigin() {
        for (bench in Bench.entries) {
            val page = BenchPage(bench, false, bench.url, null)
            assertEquals("https://${bench.kind.slug}.travny.workers.dev", bench.url)
            assertTrue(page.trusts(bench.url + "/"))
            assertTrue(page.trusts(bench.url + ":443/#editor"))
            assertFalse(page.trusts(bench.url + ":444/"))
            assertFalse(page.trusts(bench.url + ".evil.test/"))
            assertFalse(page.trusts(bench.url.replace("https:", "http:")))
            assertFalse(page.trusts("https://${bench.kind.slug}.example.com/"))
            assertFalse(page.trusts(null as String?))
        }
    }

    @Test fun untrustedDestinationCannotEnableScripts() {
        val page = BenchPage(Bench.CODE, false, "https://evil.test/", null)
        val context = RuntimeEnvironment.getApplication()
        val untrusted = WebView(context)
        val trusted = WebView(context)
        try {
            untrusted.configureBenchSettings(page)
            trusted.configureBenchSettings(BenchPage(Bench.CODE, false, Bench.CODE.url, null))
            assertFalse(untrusted.settings.javaScriptEnabled)
            assertTrue(trusted.settings.javaScriptEnabled)
            for (view in listOf(untrusted, trusted)) {
                assertFalse(view.settings.allowContentAccess)
                assertFalse(view.settings.allowFileAccess)
            }
        } finally {
            untrusted.destroy()
            trusted.destroy()
        }
    }

    @Test fun pickerOnlyAcceptsContentUris() {
        val selected = arrayOf(Uri.parse("content://documents/item"))
        assertTrue(validBenchPickerUris(selected) === selected)
        assertNull(validBenchPickerUris(null))
        assertNull(validBenchPickerUris(emptyArray()))
        assertNull(validBenchPickerUris(arrayOf(Uri.parse("file:///data/local.txt"))))
        assertNull(validBenchPickerUris(selected + Uri.parse("https://example.test/")))
    }

    @Test fun offlinePageTrustPinsPortableAsset() {
        for (bench in Bench.entries) {
            val page = BenchPage(bench, true, OfflineBenches.url(bench.kind), null)
            assertTrue(page.trusts(OfflineBenches.url(bench.kind) + "#editor"))
            assertFalse(page.trusts(OfflineBenches.url(bench.kind) + "?q=1"))
            assertFalse(page.trusts(bench.url))
            assertFalse(page.trusts(OfflineBenches.origin(bench.kind) + "/other.html"))
        }
    }

    @Test fun eachBenchHasSeparateStorageOrigin() {
        assertFalse(OfflineBenches.origin(BenchKind.CODE) == OfflineBenches.origin(BenchKind.DOC))
        assertFalse(OfflineBenches.origin(BenchKind.DOC) == OfflineBenches.origin(BenchKind.STREAM))
    }

    @Test fun onlyExistingRestrictedBackendIsAllowed() {
        assertTrue(OfflineBenches.isAllowedStreamBackend(Uri.parse("https://streambench.travny.workers.dev/api/catalog")))
        assertFalse(OfflineBenches.isAllowedStreamBackend(Uri.parse("https://streambench.travny.workers.dev/secret")))
        assertFalse(OfflineBenches.isAllowedStreamBackend(Uri.parse("http://streambench.travny.workers.dev/api/catalog")))
        assertFalse(OfflineBenches.isAllowedStreamBackend(Uri.parse("https://streambench.travny.workers.dev.evil.test/api/catalog")))
    }

    @Test fun bundledPageOrHostedFallback() {
        val context = RuntimeEnvironment.getApplication()
        for (kind in BenchKind.entries) {
            val loader = OfflineBenches.loader(context, kind)
            val served = loader.shouldInterceptRequest(Uri.parse(OfflineBenches.url(kind)))
            assertEquals(OfflineBenches.isBundled(context, kind), served != null)
            served?.data?.close()
            assertEquals("https://example.com", OfflineBenches.destination(false, kind, "https://example.com"))
            assertEquals(OfflineBenches.url(kind), OfflineBenches.destination(true, kind, "https://example.com"))
            assertEquals(403, OfflineBenches.intercept(
                loader, Uri.parse("https://blocked.test/tracker"), kind,
            )?.statusCode)
        }
    }
}
