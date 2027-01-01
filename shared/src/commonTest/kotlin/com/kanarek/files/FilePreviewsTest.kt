package com.kanarek.files

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FilePreviewsTest {
    @Test fun recognizesHeaderWithoutFilename() {
        val preview = FilePreviews.inspect("%PDF-1.7".encodeToByteArray(), false)
        assertEquals("application/pdf", preview.detectedMime)
        assertNull(preview.text)
        assertEquals("25 50 44 46 2D 31 2E 37", preview.hex)
    }

    @Test fun distinguishesBinaryAndValidText() {
        assertNull(FilePreviews.inspect(byteArrayOf(0, 1, 2), false).detectedMime)
        assertNull(FilePreviews.inspect(byteArrayOf(0xff.toByte()), false).text)
        assertEquals("hello\n", FilePreviews.inspect("hello\n".encodeToByteArray(), false).text)
    }

    @Test fun clipsOnlyIncompleteUtf8Tail() {
        val prefix = "hello €".encodeToByteArray().dropLast(1).toByteArray()
        assertEquals("hello ", FilePreviews.inspect(prefix, true).text)
        assertNull(FilePreviews.inspect(prefix, false).text)
        assertNull(FilePreviews.inspect(byteArrayOf(65, 0xff.toByte()), true).text)
    }

    @Test fun boundsHexOutput() {
        val preview = FilePreviews.inspect(ByteArray(FilePreviews.PREFIX_BYTES), true)
        assertEquals(512, preview.hex.split(' ', '\n').size)
        assertTrue(preview.truncated)
    }
}
