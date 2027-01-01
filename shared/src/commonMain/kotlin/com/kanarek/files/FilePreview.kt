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

    private fun detect(bytes: ByteArray): String? {
        fun matches(offset: Int, vararg signature: Int): Boolean =
            offset + signature.size <= bytes.size &&
                signature.indices.all { (bytes[offset + it].toInt() and 255) == signature[it] }
        fun ascii(offset: Int, signature: String): Boolean =
            offset + signature.length <= bytes.size &&
                signature.indices.all { bytes[offset + it].toInt() == signature[it].code }
        return when {
            ascii(0, "%PDF-") -> "application/pdf"
            matches(0, 0x50, 0x4b, 3, 4) || matches(0, 0x50, 0x4b, 5, 6) -> "application/zip"
            matches(0, 0x89, 0x50, 0x4e, 0x47, 13, 10, 26, 10) -> "image/png"
            matches(0, 0xff, 0xd8, 0xff) -> "image/jpeg"
            ascii(0, "GIF87a") || ascii(0, "GIF89a") -> "image/gif"
            ascii(0, "RIFF") && ascii(8, "WEBP") -> "image/webp"
            ascii(0, "RIFF") && ascii(8, "WAVE") -> "audio/wav"
            ascii(0, "fLaC") -> "audio/flac"
            ascii(0, "OggS") -> "application/ogg"
            matches(0, 0x1f, 0x8b) -> "application/gzip"
            matches(0, 0x37, 0x7a, 0xbc, 0xaf, 0x27, 0x1c) -> "application/x-7z-compressed"
            ascii(0, "Rar!") && matches(4, 0x1a, 7) -> "application/vnd.rar"
            ascii(0, "SQLite format 3") && matches(15, 0) -> "application/vnd.sqlite3"
            else -> null
        }
    }

    // A clipped UTF-8 character may straddle the prefix boundary.
    private fun utf8Text(bytes: ByteArray, truncated: Boolean): String? {
        if (bytes.isEmpty()) return ""
        val start = if (bytes.size >= 3 && bytes[0] == 0xef.toByte() &&
            bytes[1] == 0xbb.toByte() && bytes[2] == 0xbf.toByte()) 3 else 0
        val maxTrim = if (truncated) minOf(3, bytes.size - start) else 0
        for (trim in 0..maxTrim) {
            val text = runCatching { bytes.decodeToString(start, bytes.size - trim, throwOnInvalidSequence = true) }
                .getOrNull() ?: continue
            if (trim > 0) {
                val lead = bytes[bytes.size - trim].toInt() and 255
                val width = when (lead) {
                    in 0xc2..0xdf -> 2
                    in 0xe0..0xef -> 3
                    in 0xf0..0xf4 -> 4
                    else -> 0
                }
                if (width <= trim || (1 until trim).any {
                        (bytes[bytes.size - trim + it].toInt() and 0xc0) != 0x80
                    }) continue
            }
            return text.takeUnless { value -> value.any { it.isISOControl() && it !in "\r\n\t" } }
        }
        return null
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
