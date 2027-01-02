package com.kanarek.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SettingsAdditionsTest {
    private fun station(url: String) = Station(id = M3uCodec.idFor(url), name = "n", streamUrl = url)

    // One test: the DataStore behind the settings lives as long as the test process.
    @Test fun additionsKeepWhatIsStored() = runBlocking {
        val settings = SettingsStore(RuntimeEnvironment.getApplication())

        settings.setFeeds("")
        val first = settings.addFeeds(listOf("https://new.example/rss"))
        // Nothing stored means the default feeds are on screen; they must not vanish.
        assertEquals(NewsRepository.DEFAULT_FEEDS + "https://new.example/rss", first.all)
        assertEquals(1, first.added)
        assertEquals(0, settings.addFeeds(listOf("https://new.example/rss")).added)
        assertEquals(first.all, settings.feeds.first())

        val edited = settings.addFeeds(listOf("https://other.example"), base = listOf("https://kept.example"))
        assertEquals(listOf("https://kept.example", "https://other.example"), edited.all)

        settings.setStations(listOf(station("https://old.example/s")))
        val merged = settings.addStations(listOf(station("https://new.example/s"), station("https://old.example/s")))
        assertEquals(1, merged.added)
        assertEquals(
            listOf("https://old.example/s", "https://new.example/s"),
            settings.stationsNow().map { it.streamUrl },
        )
    }
}
