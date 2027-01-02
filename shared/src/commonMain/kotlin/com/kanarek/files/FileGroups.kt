package com.kanarek.files

/** What the Files list can be narrowed to; [category] is null for everything. */
enum class FileFilter(val category: FileCategory?) {
    ALL(null),
    DOCUMENTS(FileCategory.DOCUMENT),
    MEDIA(FileCategory.MEDIA),
    ARCHIVES(FileCategory.ARCHIVE),
}

data class FileGroups<T>(val today: List<T>, val earlier: List<T>) {
    val isEmpty get() = today.isEmpty() && earlier.isEmpty()
}

/**
 * Filters and splits files, keeping their order. A file without [openedAt] is held by this session
 * only and counts as today's.
 */
fun <T> groupFiles(
    files: List<T>,
    filter: FileFilter,
    todayStart: Long,
    type: (T) -> FileType,
    openedAt: (T) -> Long?,
): FileGroups<T> {
    val (today, earlier) = files
        .filter { filter.category == null || type(it).category == filter.category }
        .partition { file -> openedAt(file).let { it == null || it >= todayStart } }
    return FileGroups(today, earlier)
}
