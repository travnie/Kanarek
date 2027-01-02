package com.kanarek.files

import java.time.Instant
import java.time.ZoneId

/** One row of the Files list, and what the file screen is titled with. */
internal data class FileEntry(
    val key: String,
    val source: NativeFile,
    val name: String?,
    val size: Long?,
    val mime: String?,
    /** Null for a file that is gone when the session ends. */
    val openedAt: Long?,
) {
    val sessionOnly get() = openedAt == null
    val type get() = FileTypes.of(name, mime)
}

internal enum class FileFilter(val category: FileCategory?) {
    ALL(null),
    DOCUMENTS(FileCategory.DOCUMENT),
    MEDIA(FileCategory.MEDIA),
    ARCHIVES(FileCategory.ARCHIVE),
}

internal data class FileGroups(val today: List<FileEntry>, val earlier: List<FileEntry>) {
    val isEmpty get() = today.isEmpty() && earlier.isEmpty()
}

internal object FileEntries {
    fun key(source: NativeFile): String = source.uri?.toString() ?: "shared-text:${source.inlineId}"

    fun entry(source: NativeFile, saved: RecentFile?, listing: FileListing?) = FileEntry(
        key(source),
        source,
        // What the provider says now beats what was saved; a silent provider keeps the saved one.
        listing?.name ?: saved?.name,
        listing?.size ?: saved?.size ?: source.inlineText?.encodeToByteArray()?.size?.toLong(),
        saved?.mime ?: source.inlineText?.let { "text/plain" },
        saved?.openedAt,
    )

    /** One row per file: what only this session holds first, then the history, newest first. */
    fun merge(
        session: List<NativeFile>,
        history: List<RecentFile>,
        listings: Map<NativeFile, FileListing>,
    ): List<FileEntry> {
        val remembered = history.map { it.uri }.toSet()
        val temporary = session.filter { it.uri == null || it.uri !in remembered }
        return temporary.map { entry(it, null, listings[it]) } + history.map {
            val source = NativeFile(it.uri)
            entry(source, it, listings[source])
        }
    }

    fun group(entries: List<FileEntry>, filter: FileFilter, now: Long, zone: ZoneId): FileGroups {
        val midnight = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            .atStartOfDay(zone).toInstant().toEpochMilli()
        val (today, earlier) = entries
            .filter { filter.category == null || it.type.category == filter.category }
            .partition { it.openedAt == null || it.openedAt >= midnight }
        return FileGroups(today, earlier)
    }
}
