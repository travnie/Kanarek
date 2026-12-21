package com.kanarek.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StreamArtworkTest {
    @Test
    fun acceptsOnlyHttpsImageLinks() {
        val cover = "https://radio.example/artwork/0123.jpg"
        assertEquals(cover, icyArtworkUrl(" $cover "))
        assertEquals("https://radio.example/a.PNG?v=2", icyArtworkUrl("https://radio.example/a.PNG?v=2"))
        assertNull(icyArtworkUrl("https://radio.example/"))
        assertNull(icyArtworkUrl("https://radio.jpg"))
        assertNull(icyArtworkUrl("https://radio.example/page?image=a.jpg"))
        assertNull(icyArtworkUrl("http://radio.example/cover.jpg"))
        assertNull(icyArtworkUrl("https://user@radio.example/cover.jpg"))
        assertNull(icyArtworkUrl("not a url.jpg"))
        assertNull(icyArtworkUrl(null))
    }
}
