package com.tiagotv.androidtv

import androidx.media3.common.C
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

class PlayerHostTest {
    @Test
    fun `a refused stream that has not started is not retried`() {
        assertEquals(C.TIME_UNSET, PlayerHost.retryDelayMs(started = false, status = 458, default = 1000L))
        assertEquals(C.TIME_UNSET, PlayerHost.retryDelayMs(started = false, status = 404, default = 1000L))
    }

    @Test
    fun `network errors and errors after the start keep the player's own retries`() {
        assertEquals(1000L, PlayerHost.retryDelayMs(started = false, status = null, default = 1000L))
        assertEquals(2000L, PlayerHost.retryDelayMs(started = true, status = 458, default = 2000L))
    }

    @Test
    fun `an error chain without an HTTP status has none`() {
        assertNull(PlayerHost.httpStatusOf(null))
        assertNull(PlayerHost.httpStatusOf(IOException("read", RuntimeException("socket"))))
        var deep: Throwable = IOException("leaf")
        repeat(12) { deep = IOException("wrap $it", deep) }
        assertNull(PlayerHost.httpStatusOf(deep))
    }

    @Test
    fun `a small heap caps the buffer at a third of it, a large one keeps the player's own`() {
        val mib = 1024L * 1024
        assertEquals((128 * mib / 3).toInt(), PlayerHost.targetBufferBytes(128 * mib))
        assertEquals((256 * mib / 3).toInt(), PlayerHost.targetBufferBytes(256 * mib))
        assertEquals((16 * mib).toInt(), PlayerHost.targetBufferBytes(32 * mib))
        assertNull(PlayerHost.targetBufferBytes(512 * mib))
    }

    @Test
    fun `a device with little RAM caps the buffer at a 24th of it, whatever its heap`() {
        val mib = 1024L * 1024
        val m2e = 916_552L * 1024
        // The M2e: a large heap, 916 MB in all; ExoPlayer's 144 MiB ran it out of memory.
        assertEquals((m2e / 24).toInt(), PlayerHost.targetBufferBytes(512 * mib, m2e))
        assertEquals((2048 * mib / 24).toInt(), PlayerHost.targetBufferBytes(512 * mib, 2048 * mib))
        assertEquals((128 * mib / 3).toInt(), PlayerHost.targetBufferBytes(128 * mib, 2048 * mib))
        assertEquals((16 * mib).toInt(), PlayerHost.targetBufferBytes(512 * mib, 256 * mib))
        assertNull(PlayerHost.targetBufferBytes(512 * mib, 4096 * mib))
    }
}
