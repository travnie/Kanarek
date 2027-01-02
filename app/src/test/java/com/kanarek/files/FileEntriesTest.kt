package com.kanarek.files

import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FileEntriesTest {
    private fun uri(name: String) = Uri.parse("content://example.test/$name")
    private fun at(day: Int, hour: Int) = LocalDateTime.of(2027, 1, day, hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    private fun saved(name: String, day: Int, hour: Int) = RecentFile(uri(name), name, at(day, hour), 10)

    @Test fun oneRowPerFileWithTheSessionOnesFirst() {
        val history = listOf(saved("b.pdf", 2, 9), saved("a.zip", 1, 9))
        val session = listOf(NativeFile(uri("b.pdf")), NativeFile(uri("temporary")), NativeFile(null, "text", 7))
        val entries = FileEntries.merge(session, history, emptyMap())
        assertEquals(
            listOf(uri("temporary").toString(), "shared-text:7", uri("b.pdf").toString(), uri("a.zip").toString()),
            entries.map { it.key },
        )
        assertEquals(listOf(true, true, false, false), entries.map { it.sessionOnly })
        assertEquals(4L, entries[1].size)
    }

    @Test fun aSavedNameLosesDirectionOverrides() {
        val history = listOf(saved("report\u202Efdp.exe", 2, 9))
        val names = FileEntries.merge(emptyList(), history, emptyMap()).map { it.name }
        assertEquals(listOf("reportfdp.exe"), names)
    }

    @Test fun providerAnswerBeatsTheSavedOneAndSilenceKeepsIt() {
        val history = listOf(saved("old.txt", 2, 9), saved("kept.txt", 2, 8))
        val listings = mapOf(
            NativeFile(uri("old.txt")) to FileListing("renamed.txt", 20),
            NativeFile(uri("kept.txt")) to FileListing(null, null),
        )
        val entries = FileEntries.merge(emptyList(), history, listings)
        assertEquals(listOf("renamed.txt", "kept.txt"), entries.map { it.name })
        assertEquals(listOf(20L, 10L), entries.map { it.size })
    }

    @Test fun groupsByLocalDayAndFilters() {
        val history = listOf(saved("today.pdf", 2, 0), saved("yesterday.zip", 1, 23), saved("noidea", 1, 1))
        val entries = FileEntries.merge(emptyList(), history, emptyMap())
        val all = FileEntries.group(entries, FileFilter.ALL, at(2, 12), ZoneOffset.UTC)
        assertEquals(listOf("today.pdf"), all.today.map { it.name })
        assertEquals(listOf("yesterday.zip", "noidea"), all.earlier.map { it.name })
        val archives = FileEntries.group(entries, FileFilter.ARCHIVES, at(2, 12), ZoneOffset.UTC)
        assertEquals(listOf("yesterday.zip"), (archives.today + archives.earlier).map { it.name })
        assertTrue(FileEntries.group(entries, FileFilter.MEDIA, at(2, 12), ZoneOffset.UTC).isEmpty)
    }
}
