package com.kanarek.files

data class FilePreview(val detectedMime: String?, val text: String?, val hex: String, val truncated: Boolean)

object FilePreviews {
    const val PREFIX_BYTES = 16 * 1024
    private const val HEX_BYTES = 512
    private const val DIGITS = "0123456789ABCDEF"

    fun inspect(prefix: ByteArray, truncated: Boolean): FilePreview {
        require(prefix.size <= PREFIX_BYTES)
        val signature = detect(prefix)
        val text = if (signature == null) utf8Text(prefix, truncated) else null
        return FilePreview(signature ?: text?.let { "text/plain" }, text, hex(prefix), truncated)
    }

    private data class Header(val mime: String, val parts: List<Pair<Int, IntArray>>)

    private fun header(mime: String, vararg bytes: Int) = Header(mime, listOf(0 to bytes))
    private fun ascii(signature: String) = signature.map { it.code }.toIntArray()
    private fun riff(mime: String, format: String) =
        Header(mime, listOf(0 to ascii("RIFF"), 8 to ascii(format)))

    private val headers = listOf(
        header("application/pdf", *ascii("%PDF-")),
        header("application/zip", 0x50, 0x4b, 3, 4),
        header("application/zip", 0x50, 0x4b, 5, 6),
        header("image/png", 0x89, 0x50, 0x4e, 0x47, 13, 10, 26, 10),
        header("image/jpeg", 0xff, 0xd8, 0xff),
        header("image/gif", *ascii("GIF87a")),
        header("image/gif", *ascii("GIF89a")),
        riff("image/webp", "WEBP"),
        riff("audio/wav", "WAVE"),
        header("audio/flac", *ascii("fLaC")),
        header("application/ogg", *ascii("OggS")),
        header("application/gzip", 0x1f, 0x8b),
        header("application/x-7z-compressed", 0x37, 0x7a, 0xbc, 0xaf, 0x27, 0x1c),
        header("application/vnd.rar", *ascii("Rar!"), 0x1a, 7),
        header("application/vnd.sqlite3", *ascii("SQLite format 3"), 0),
    )

    private fun detect(bytes: ByteArray): String? =
        headers.firstOrNull { header ->
            header.parts.all { (offset, signature) ->
                offset + signature.size <= bytes.size &&
                    signature.indices.all { (bytes[offset + it].toInt() and 255) == signature[it] }
            }
        }?.mime

    // A clipped UTF-8 character may straddle the prefix boundary.
    private fun utf8Text(bytes: ByteArray, truncated: Boolean): String? {
        if (bytes.isEmpty()) return ""
        val start = if (bytes.startsWithBom()) 3 else 0
        val maxTrim = if (truncated) minOf(3, bytes.size - start) else 0
        for (trim in 0..maxTrim) {
            if (trim > 0 && !incompleteTail(bytes, trim)) continue
            val text = runCatching { bytes.decodeToString(start, bytes.size - trim, throwOnInvalidSequence = true) }
                .getOrNull() ?: continue
            return text.takeUnless { value -> value.any { it.isISOControl() && it !in "\r\n\t" } }
        }
        return null
    }

    private fun ByteArray.startsWithBom() =
        size >= 3 && this[0] == 0xef.toByte() && this[1] == 0xbb.toByte() && this[2] == 0xbf.toByte()

    private fun incompleteTail(bytes: ByteArray, trim: Int): Boolean {
        val offset = bytes.size - trim
        val lead = bytes[offset].toInt() and 255
        val width = when (lead) {
            in 0xc2..0xdf -> 2
            in 0xe0..0xef -> 3
            in 0xf0..0xf4 -> 4
            else -> 0
        }
        if (width <= trim) return false
        if (trim > 1 && !validSecondByte(lead, bytes[offset + 1].toInt() and 255)) return false
        return (2 until trim).all { (bytes[offset + it].toInt() and 0xc0) == 0x80 }
    }

    private fun validSecondByte(lead: Int, next: Int): Boolean = next in when (lead) {
        0xe0 -> 0xa0..0xbf
        0xed -> 0x80..0x9f
        0xf0 -> 0x90..0xbf
        0xf4 -> 0x80..0x8f
        else -> 0x80..0xbf
    }

    private fun hex(bytes: ByteArray): String = buildString {
        for (index in 0 until minOf(bytes.size, HEX_BYTES)) {
            if (index > 0) append(if (index % 16 == 0) '\n' else ' ')
            val value = bytes[index].toInt() and 255
            append(DIGITS[value shr 4])
            append(DIGITS[value and 15])
        }
    }
}
