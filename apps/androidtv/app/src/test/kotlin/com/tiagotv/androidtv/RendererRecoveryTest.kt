package com.tiagotv.androidtv

import android.content.ComponentCallbacks2
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@Suppress("DEPRECATION")
class RendererRecoveryTest {
    @Test
    fun `a renderer killed for the first time restarts the page`() {
        assertTrue(RendererRecovery.shouldRestart(lastRestartMs = 0L, nowMs = 1_000L))
    }

    @Test
    fun `a renderer killed again right after a restart closes the app`() {
        assertFalse(RendererRecovery.shouldRestart(lastRestartMs = 100_000L, nowMs = 110_000L))
    }

    @Test
    fun `a renderer killed long after the last restart restarts again`() {
        assertTrue(RendererRecovery.shouldRestart(lastRestartMs = 100_000L, nowMs = 200_000L))
    }

    @Test
    fun `only low-memory levels trim the cache`() {
        assertTrue(RendererRecovery.shouldTrim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW))
        assertTrue(RendererRecovery.shouldTrim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL))
        assertTrue(RendererRecovery.shouldTrim(ComponentCallbacks2.TRIM_MEMORY_COMPLETE))
        assertFalse(RendererRecovery.shouldTrim(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN))
        assertFalse(RendererRecovery.shouldTrim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE))
    }
}
