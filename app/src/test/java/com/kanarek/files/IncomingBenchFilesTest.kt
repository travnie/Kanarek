package com.kanarek.files

import android.net.Uri
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class IncomingBenchFilesTest {
    @Test fun imagesKeepCodebenchAndPlaylistsKeepStreambench() {
        val photo = IncomingBenchFile(1L, null, "photo.png", "image/png", 4L, BenchFileTarget.CODE)
        val playlist = IncomingBenchFile(2L, null, "list.m3u", "text/plain", 4L, BenchFileTarget.STREAM)
        assertEquals(listOf(BenchFileTarget.CODE), IncomingBenchFiles.destinations(photo))
        assertEquals(listOf(BenchFileTarget.STREAM), IncomingBenchFiles.destinations(playlist))
    }

    @Test fun imageNamesRouteToCodebench() {
        assertEquals(BenchFileTarget.CODE, IncomingBenchFiles.classify("code.webp", "application/octet-stream"))
        assertEquals(BenchFileTarget.CODE, IncomingBenchFiles.classify("photo.bin", "image/png"))
    }

    @Test fun playlistsRouteToStreambenchEvenWhenReportedAsPlainText() {
        assertEquals(BenchFileTarget.STREAM, IncomingBenchFiles.classify("radio.m3u", "text/plain"))
        assertEquals(BenchFileTarget.STREAM, IncomingBenchFiles.classify("iptv.M3U8", "application/octet-stream"))
        assertEquals(BenchFileTarget.STREAM, IncomingBenchFiles.classify("list.bin", "audio/x-mpegurl"))
    }

    @Test fun generalFilesHaveNoWebBenchDestination() {
        for (name in listOf("script.sh", ".env", "notes.md", "data.json", "book.pdf", "draft.docx",
            "archive.zip", "recording.flac", "sample.ogg", "slides.pptx", "radio.pls", "channels.xspf")) {
            val target = IncomingBenchFiles.classify(name, "application/octet-stream")
            assertNull(target)
            assertTrue(IncomingBenchFiles.destinations(
                IncomingBenchFile(3L, null, name, "application/octet-stream", 4L, target),
            ).isEmpty())
        }
    }

    @Test fun unsupportedPlaylistMimeStaysNative() {
        val mime = "audio/x-scpls"
        val target = IncomingBenchFiles.classify("radio.pls", mime)
        assertNull(target)
        assertTrue(IncomingBenchFiles.destinations(
            IncomingBenchFile(6L, null, "radio.pls", mime, 4L, target),
        ).isEmpty())
    }

    @Test fun xmlKeepsStreambenchOptionAndMultipleAttachmentsStayNative() {
        val xml = IncomingBenchFile(4L, null, "guide.xml", "application/xml", 4L, null)
        assertEquals(listOf(BenchFileTarget.STREAM), IncomingBenchFiles.destinations(xml))
        assertEquals(listOf(BenchFileTarget.STREAM), IncomingBenchFiles.destinations(
            xml.copy(filename = "provider-item", mime = "application/xml; charset=utf-8"),
        ))
        val uris = listOf(Uri.parse("content://files/1"), Uri.parse("content://files/2"))
        val multiple = IncomingBenchFile(5L, uris.first(), "code.png", "image/png", 4L,
            BenchFileTarget.CODE, attachmentUris = uris)
        assertTrue(IncomingBenchFiles.destinations(multiple).isEmpty())
    }

    @Test fun nativeRoutePreservesCodebenchAndPlaylistInputs() {
        val image = IncomingBenchFiles.importJavascript(
            PreparedBenchFile(2L, "code.png", "image/png", byteArrayOf(3), BenchFileTarget.CODE),
        )
        val playlist = IncomingBenchFiles.importJavascript(
            PreparedBenchFile(3L, "radio.m3u", "text/plain", byteArrayOf(4), BenchFileTarget.STREAM),
        )
        val epg = IncomingBenchFiles.importJavascript(
            PreparedBenchFile(4L, "provider-item", "application/xml; charset=utf-8", byteArrayOf(5), BenchFileTarget.STREAM),
        )
        assertTrue(image.contains("const input = document.getElementById(\"fileInput\")"))
        assertTrue(playlist.contains("const input = document.getElementById(\"playlistFile\")"))
        assertTrue(epg.contains("const input = document.getElementById(\"epgFile\")"))
        assertTrue(epg.contains("type: ${JSONObject.quote("application/xml")}"))
        for (script in listOf(image, playlist, epg)) {
            assertFalse(script.contains("DocBenchFiles"))
            assertTrue(script.contains("input.files = transfer.files;"))
            assertTrue(script.contains("input.dispatchEvent(new Event(\"change\""))
        }
    }
}
