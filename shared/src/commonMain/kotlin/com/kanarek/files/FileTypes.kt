package com.kanarek.files

/** Coarse grouping of a [FileType], for icons and filters. */
enum class FileCategory { DOCUMENT, MEDIA, ARCHIVE, OTHER }

enum class FileType(val category: FileCategory) {
    PDF(FileCategory.DOCUMENT),
    TEXT(FileCategory.DOCUMENT),
    PLAYLIST(FileCategory.DOCUMENT),
    OPML(FileCategory.DOCUMENT),
    IMAGE(FileCategory.MEDIA),
    AUDIO(FileCategory.MEDIA),
    VIDEO(FileCategory.MEDIA),
    ARCHIVE(FileCategory.ARCHIVE),
    OTHER(FileCategory.OTHER),
}

/**
 * Best-effort classification of a file picked through an untrusted Android document provider.
 * Either input may be null, wrong, upper-case, carry MIME parameters or be very long.
 *
 * Precedence: a recognized specific MIME decides; a missing, generic (blank, octet-stream,
 * wildcard, plain text, XML) or unrecognized MIME lets the file name extension decide. Plain
 * text or XML with an unknown extension is [FileType.TEXT], anything else unknown is
 * [FileType.OTHER].
 */
object FileTypes {
    fun of(name: String?, mime: String?): FileType {
        val normalized = normalizeMime(mime)
        // Header detection sees office documents as the ZIP containers they are.
        if (normalized == "application/zip" && extensionOf(name) in ZIP_DOCUMENTS) return FileType.TEXT
        if (normalized != null && normalized !in GENERIC_MIMES) {
            mimeType(normalized)?.let { return it }
        }
        extensionOf(name)?.let { ext -> EXTENSION_TYPES[ext]?.let { return it } }
        return if (normalized in TEXT_MIMES) FileType.TEXT else FileType.OTHER
    }

    /** MIMEs that carry no type information, so the extension decides. */
    private val TEXT_MIMES = setOf("text/plain", "text/xml", "application/xml")
    private val GENERIC_MIMES = TEXT_MIMES + setOf("application/octet-stream", "*/*")
    private val ZIP_DOCUMENTS = setOf("docx", "xlsx", "pptx", "odt", "ods", "odp")

    /**
     * Exact MIME matches, checked before the prefix rules below: M3U playlists are reported as
     * audio or application types but are playlists, not audio.
     */
    private val MIME_TYPES = mapOf(
        "application/pdf" to FileType.PDF,
        "audio/mpegurl" to FileType.PLAYLIST,
        "audio/x-mpegurl" to FileType.PLAYLIST,
        "application/mpegurl" to FileType.PLAYLIST,
        "application/x-mpegurl" to FileType.PLAYLIST,
        "application/vnd.apple.mpegurl" to FileType.PLAYLIST,
        "text/opml" to FileType.OPML,
        "text/x-opml" to FileType.OPML,
        "text/x-opml+xml" to FileType.OPML,
        "application/json" to FileType.TEXT,
        "application/zip" to FileType.ARCHIVE,
        "application/gzip" to FileType.ARCHIVE,
        "application/x-gzip" to FileType.ARCHIVE,
        "application/x-7z-compressed" to FileType.ARCHIVE,
        "application/vnd.rar" to FileType.ARCHIVE,
        "application/x-rar-compressed" to FileType.ARCHIVE,
        "application/x-tar" to FileType.ARCHIVE,
    )

    private fun mimeType(mime: String): FileType? =
        MIME_TYPES[mime] ?: when {
            mime.startsWith("image/") -> FileType.IMAGE
            mime.startsWith("audio/") -> FileType.AUDIO
            mime.startsWith("video/") -> FileType.VIDEO
            mime.startsWith("text/") -> FileType.TEXT
            else -> null
        }

    private val EXTENSION_TYPES: Map<String, FileType> =
        listOf(
            FileType.PDF to listOf("pdf"),
            FileType.TEXT to listOf(
                // text and code
                "txt", "md", "markdown", "log", "csv", "json", "xml", "html", "htm", "css",
                "js", "kt", "java", "py", "c", "h", "cpp", "sh", "yml", "yaml", "toml", "ini",
                // documents, including office formats
                "doc", "docx", "odt", "rtf", "xls", "xlsx", "ods", "ppt", "pptx", "odp",
            ),
            FileType.PLAYLIST to listOf("m3u", "m3u8"),
            FileType.OPML to listOf("opml"),
            FileType.IMAGE to listOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "svg", "heic"),
            FileType.AUDIO to listOf("mp3", "flac", "wav", "ogg", "oga", "opus", "aac", "m4a", "wma"),
            FileType.VIDEO to listOf("mp4", "mkv", "webm", "mov", "avi", "ts", "ogv"),
            FileType.ARCHIVE to listOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz"),
        ).flatMap { (type, extensions) -> extensions.map { it to type } }.toMap()

    /** Lower-cased MIME without parameters; null when missing or blank. */
    private fun normalizeMime(mime: String?): String? {
        if (mime.isNullOrBlank()) return null
        return mime.substringBefore(';').trim().lowercase().ifEmpty { null }
    }

    /** Lower-cased extension after the last dot; null for blank names, hidden files or trailing dots. */
    private fun extensionOf(name: String?): String? {
        val trimmed = name?.trim() ?: return null
        val dot = trimmed.lastIndexOf('.')
        if (dot <= 0 || dot == trimmed.lastIndex) return null
        return trimmed.substring(dot + 1).lowercase()
    }
}
