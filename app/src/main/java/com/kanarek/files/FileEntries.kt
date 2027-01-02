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

internal object FileEntries {
    fun key(source: NativeFile): String = source.uri?.toString() ?: "shared-text:${source.inlineId}"

    fun entry(source: NativeFile, saved: RecentFile?, listing: FileListing?) = FileEntry(
        key(source),
        source,
        // What the provider says now beats what was saved; a silent provider keeps the saved one.
        // Cleaned again here: a history written by an older build holds names as they came.
        (listing?.name ?: saved?.name)?.let(NativeFiles::printable)?.ifBlank { null },
        listing?.size ?: saved?.size ?: source.inlineText?.encodeToByteArray()?.size?.toLong(),
        listing?.mime ?: saved?.mime ?: source.inlineText?.let { "text/plain" },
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

    fun group(entries: List<FileEntry>, filter: FileFilter, now: Long, zone: ZoneId): FileGroups<FileEntry> {
        val midnight = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            .atStartOfDay(zone).toInstant().toEpochMilli()
        return groupFiles(entries, filter, midnight, FileEntry::type, FileEntry::openedAt)
    }
}
