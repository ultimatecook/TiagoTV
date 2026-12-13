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
    fun `pictures the page already asks at its size are left alone`() {
        // TMDB's w1280 backdrop, w500 and w342 posters, a 512-pixel logo.
        assertNull(PictureShrinker.targetSize(1280, 720))
        assertNull(PictureShrinker.targetSize(500, 750))
        assertNull(PictureShrinker.targetSize(342, 513))
        assertNull(PictureShrinker.targetSize(512, 512))
    }

    @Test
    fun `a 4K backdrop comes down to the page's largest`() {
        assertEquals(1280 to 720, PictureShrinker.targetSize(3840, 2160))
        assertEquals(1280 to 720, PictureShrinker.targetSize(1920, 1080))
    }

    @Test
    fun `an original poster and a huge logo come down to a w500 poster's pixels`() {
        assertEquals(500 to 750, PictureShrinker.targetSize(2000, 3000))
        val logo = PictureShrinker.targetSize(3000, 3000)!!
        assertEquals(logo.first, logo.second)
        assertTrue(logo.first * logo.second <= PictureShrinker.TALL_BUDGET)
        assertTrue(logo.first >= 600)
    }

    @Test
    fun `decoding skips whole halvings but never goes under the target`() {
        assertEquals(2, PictureShrinker.sampleSize(3840, 2160, 1280, 720))
        assertEquals(4, PictureShrinker.sampleSize(2000, 3000, 500, 750))
        assertEquals(1, PictureShrinker.sampleSize(1920, 1080, 1280, 720))
    }

    @Test
    fun `a body is read whole up to its limit and refused past it`() {
        val small = ByteArray(40_000) { it.toByte() }
        assertArrayEquals(small, PictureShrinker.readAtMost(ByteArrayInputStream(small), 40_000))
        assertNull(PictureShrinker.readAtMost(ByteArrayInputStream(small), 39_999))
    }
}
