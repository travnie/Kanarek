package com.kanarek.data

/** A list after an addition, and how many entries were new to it. */
data class Merged<T>(val all: List<T>, val added: Int)

/** What is already there stays first and wins over an entry with the same stream. */
fun mergeStations(stored: List<Station>, imported: List<Station>): Merged<Station> =
    merged(stored.distinctBy { it.streamUrl }, (stored + imported).distinctBy { it.streamUrl })

/** Feed lists are stored comma-separated, so a comma inside an address is escaped. */
fun mergeFeeds(stored: List<String>, imported: List<String>): Merged<String> {
    val known = stored.distinct()
    val added = imported.map { it.trim().replace(",", "%2C") }.filter { it.isNotEmpty() }
    return merged(known, (known + added).distinct())
}

/** Keeps an unsaved edit of the feed field and adds what it does not have yet. */
fun appendToFeedDraft(draft: String, added: List<String>): String {
    val present = draft.split(',', '\n').map { it.trim() }.toSet()
    val missing = mergeFeeds(emptyList(), added).all.filterNot { it in present }
    if (missing.isEmpty()) return draft
    val head = draft.trimEnd(',', ' ', '\n')
    return (listOf(head).filter { it.isNotEmpty() } + missing).joinToString(",\n")
}

private fun <T> merged(before: List<T>, after: List<T>) = Merged(after, after.size - before.size)
