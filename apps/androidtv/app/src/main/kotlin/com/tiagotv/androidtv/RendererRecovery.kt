package com.tiagotv.androidtv

import android.content.ComponentCallbacks2

/**
 * When the system kills the WebView's renderer for memory, the page is
 * gone but the app need not be: MainActivity rebuilds itself and the page
 * starts again. A renderer that dies again within `WINDOW_MS` of the last
 * restart is not restarted (the app would loop); the app closes instead.
 */
object RendererRecovery {
    const val WINDOW_MS = 15_000L

    /** Whether to restart the page, given when it was last restarted (0 = never). */
    fun shouldRestart(lastRestartMs: Long, nowMs: Long): Boolean =
        lastRestartMs == 0L || nowMs - lastRestartMs > WINDOW_MS

    /** The trim levels at which the WebView drops its in-memory cache. */
    @Suppress("DEPRECATION")
    fun shouldTrim(level: Int): Boolean =
        level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE
}
