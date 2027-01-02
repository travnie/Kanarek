package com.kanarek.files

import com.kanarek.data.Station
import com.kanarek.data.appendToFeedDraft
import com.kanarek.data.mergeFeeds
import com.kanarek.data.mergeStations
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FileHandoffTest {
    private fun station(url: String) = Station(id = url, name = url, streamUrl = url)

    private fun stations(text: String) =
        (FileHandoffs.of(FileType.PLAYLIST, text) as FileHandoff.Stations).stations.map { it.streamUrl }

    @Test fun playlistOffersOnlyWhatCanBePlayed() {
        val text = "#EXTM3U\n#EXTINF:-1,A\nhttps://a.example/s\ntrack01.mp3\nfile:///x.mp3\nrtsp://b.example/s\n"
        assertEquals(listOf("https://a.example/s", "rtsp://b.example/s"), stations(text))
    }

    @Test fun byteOrderMarkIsNotAStation() {
        assertEquals(listOf("https://a.example/s"), stations("\uFEFF#EXTM3U\nhttps://a.example/s\n"))
    }

    @Test fun streamSegmentsAndLocalListsOfferNothing() {
        assertNull(FileHandoffs.of(FileType.PLAYLIST, "#EXTM3U\n#EXT-X-VERSION:3\nhttps://a.example/1.ts\n"))
        assertNull(FileHandoffs.of(FileType.PLAYLIST, "#EXTM3U\ntrack01.mp3\n"))
    }

    @Test fun opmlOffersWebFeedsEvenWhenNamedXml() {
        val text = "<?xml version=\"1.0\"?><opml><body><outline xmlUrl=\"https://a.example/rss\"/>" +
            "<outline xmlUrl=\"feed:local\"/></body></opml>"
        assertEquals(FileHandoff.Feeds(listOf("https://a.example/rss")), FileHandoffs.of(FileType.TEXT, text))
    }

    @Test fun anOrdinaryTextFileIsNotRead() {
        assertNull(FileHandoffs.kindOf(FileType.TEXT, "notes about <opml> files"))
        assertNull(FileHandoffs.kindOf(FileType.OTHER, null))
    }

    @Test fun mergingKeepsWhatIsThereAndCountsTheNew() {
        val merged = mergeStations(listOf(station("a://1")), listOf(station("a://1"), station("a://2")))
        assertEquals(listOf("a://1", "a://2"), merged.all.map { it.streamUrl })
        assertEquals(1, merged.added)
        assertEquals(0, mergeStations(merged.all, merged.all).added)
    }

    @Test fun aCommaInAFeedAddressSurvivesStorage() {
        val merged = mergeFeeds(listOf("https://a.example"), listOf("https://b.example/?t=1,2", "https://a.example"))
        assertEquals(listOf("https://a.example", "https://b.example/?t=1%2C2"), merged.all)
        assertEquals(1, merged.added)
    }

    @Test fun unsavedFeedEditsKeepTheImportedOnes() {
        assertEquals(
            "https://a.example,\nhttps://b.example",
            appendToFeedDraft("https://a.example,\n", listOf("https://a.example", "https://b.example")),
        )
        assertEquals("https://b.example", appendToFeedDraft("", listOf("https://b.example")))
        assertEquals("https://a.example", appendToFeedDraft("https://a.example", listOf("https://a.example")))
    }
}
