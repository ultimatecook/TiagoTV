package com.tiagotv.androidtv

/**
 * Which of the two pages the WebView loads. The page is built for Chrome
 * 53 (LG webOS 4); Android sets whose system WebView is older and cannot
 * be updated (Android 6 without Google Play, such as the ViewSonic M2e
 * projector: Chromium 48) get the ES5 build instead, index-legacy.html
 * (apps/webos-lite/tools/legacy.mjs). The choice is read from the
 * WebView's own user agent, so an updated WebView gets the normal page.
 */
object WebEngine {
    /** The oldest Chrome the normal page runs on. */
    const val MODERN_CHROME = 53

    const val PAGE = "index.html"
    const val LEGACY_PAGE = "index-legacy.html"

    private val CHROME_VERSION = Regex("""\bChrome/(\d+)\.""")

    /** The WebView's Chrome major version, or null when its user agent does not say. */
    fun chromeMajor(userAgent: String): Int? =
        CHROME_VERSION.find(userAgent)?.groupValues?.get(1)?.toIntOrNull()

    /** An unknown engine gets the normal page: every WebView Google ships says its version. */
    fun startPage(userAgent: String): String {
        val major = chromeMajor(userAgent) ?: return PAGE
        return if (major < MODERN_CHROME) LEGACY_PAGE else PAGE
    }
}
