package com.kanarek.files

import com.kanarek.data.M3uCodec
import com.kanarek.data.Opml
import com.kanarek.data.Station

/** What an opened file can add to the rest of the app. */
sealed interface FileHandoff {
    data class Stations(val stations: List<Station>) : FileHandoff

    data class Feeds(val urls: List<String>) : FileHandoff
}

object FileHandoffs {
    // A local music playlist or a file URL cannot be played as a station from here.
    private val LOCAL_SCHEMES = setOf("", "file", "content")

    /**
     * [FileType.PLAYLIST] or [FileType.OPML] when the file is worth reading whole, judging by its
     * type or, for one named something else, by how its [start] looks.
     */
    fun kindOf(type: FileType, start: String?): FileType? {
        if (type == FileType.PLAYLIST || type == FileType.OPML) return type
        val head = start?.removePrefix("\uFEFF")?.trimStart() ?: return null
        return when {
            head.startsWith("#EXTM3U") -> FileType.PLAYLIST
            head.startsWith("<") && "<opml" in head -> FileType.OPML
            else -> null
        }
    }

    /** Null when there is nothing to add, as for the segment list of an HLS stream. */
    fun of(type: FileType, text: String): FileHandoff? =
        when (kindOf(type, text)) {
            FileType.PLAYLIST -> stations(text)
            FileType.OPML -> feeds(text)
            else -> null
        }

    private fun stations(text: String): FileHandoff? {
        if (M3uCodec.isHls(text)) return null
        val stations = M3uCodec.parse(text)
            .filter { it.streamUrl.substringBefore("://", "").lowercase() !in LOCAL_SCHEMES }
        return stations.takeIf { it.isNotEmpty() }?.let(FileHandoff::Stations)
    }

    private fun feeds(text: String): FileHandoff? {
        val urls = Opml.parse(text)
            .filter { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
        return urls.takeIf { it.isNotEmpty() }?.let(FileHandoff::Feeds)
    }
}
