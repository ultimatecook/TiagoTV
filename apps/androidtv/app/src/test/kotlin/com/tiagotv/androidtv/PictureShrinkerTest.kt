package com.tiagotv.androidtv

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class PictureShrinkerTest {
    @Test
    fun `only a device with little memory shrinks pictures`() {
        assertTrue(PictureShrinker.wanted(895L * 1024 * 1024))
        assertFalse(PictureShrinker.wanted(2L * 1024 * 1024 * 1024))
        assertFalse(PictureShrinker.wanted(Long.MAX_VALUE))
    }

    @Test
    fun `pictures already at the cards' size are left alone`() {
        // TMDB's w780 backdrop shrunk, w342 and w185 posters, a 384-pixel logo.
        assertNull(PictureShrinker.targetSize(960, 540))
        assertNull(PictureShrinker.targetSize(320, 480))
        assertNull(PictureShrinker.targetSize(185, 278))
        assertNull(PictureShrinker.targetSize(384, 384))
    }

    @Test
    fun `the page's own w1280 backdrop and w500 poster come down too`() {
        assertEquals(960 to 540, PictureShrinker.targetSize(1280, 720))
        assertEquals(320 to 480, PictureShrinker.targetSize(500, 750))
    }

    @Test
    fun `a 4K backdrop comes down to 960x540`() {
        assertEquals(960 to 540, PictureShrinker.targetSize(3840, 2160))
        assertEquals(960 to 540, PictureShrinker.targetSize(1920, 1080))
    }

    @Test
    fun `an original poster and a huge logo come down to a card's pixels`() {
        assertEquals(320 to 480, PictureShrinker.targetSize(2000, 3000))
        val logo = PictureShrinker.targetSize(3000, 3000)!!
        assertEquals(logo.first, logo.second)
        assertTrue(logo.first * logo.second <= PictureShrinker.TALL_BUDGET)
        // A 300-wide card still gets a sharp square logo.
        assertTrue(logo.first >= 300)
    }

    @Test
    fun `the provider's 715-pixel square covers take under half the memory they did`() {
        val (w, h) = PictureShrinker.targetSize(715, 715)!!
        assertTrue(w * h * 2 <= 612 * 612)
    }

    @Test
    fun `decoding skips whole halvings but never goes under the target`() {
        assertEquals(2, PictureShrinker.sampleSize(3840, 2160, 1280, 720))
        assertEquals(4, PictureShrinker.sampleSize(2000, 3000, 500, 750))
        assertEquals(1, PictureShrinker.sampleSize(1920, 1080, 1280, 720))
        assertEquals(4, PictureShrinker.sampleSize(3840, 2160, 960, 540))
    }

    @Test
    fun `a body is read whole up to its limit and refused past it`() {
        val small = ByteArray(40_000) { it.toByte() }
        assertArrayEquals(small, PictureShrinker.readAtMost(ByteArrayInputStream(small), 40_000))
        assertNull(PictureShrinker.readAtMost(ByteArrayInputStream(small), 39_999))
    }
}
