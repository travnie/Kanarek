package com.kanarek.files

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FileGroupsTest {
    private val files = listOf(
        Triple("now.pdf", FileType.PDF, null),
        Triple("today.zip", FileType.ARCHIVE, 100L),
        Triple("old.jpg", FileType.IMAGE, 99L),
    )

    private fun group(filter: FileFilter) = groupFiles(files, filter, 100L, { it.second }, { it.third })

    @Test
    fun splitsAtTheStartOfTodayAndKeepsOrder() {
        val all = group(FileFilter.ALL)
        assertEquals(listOf("now.pdf", "today.zip"), all.today.map { it.first })
        assertEquals(listOf("old.jpg"), all.earlier.map { it.first })
    }

    @Test
    fun filtersByCategory() {
        assertEquals(listOf("old.jpg"), group(FileFilter.MEDIA).earlier.map { it.first })
        assertTrue(group(FileFilter.MEDIA).today.isEmpty())
        assertEquals(listOf("today.zip"), group(FileFilter.ARCHIVES).today.map { it.first })
    }
}
