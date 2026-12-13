package com.tiagotv.androidtv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebEngineTest {
    private val m2e =
        "Mozilla/5.0 (Linux; Android 6.0; M2e Build/MRA58K; wv) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Version/4.0 Chrome/48.0.2542.0 Mobile Safari/537.36"
    private val emulator23 =
        "Mozilla/5.0 (Linux; Android 6.0; Android SDK built for x86_64 Build/MASTER; wv) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/44.0.2403.119 Mobile Safari/537.36"
    private val googleTv =
        "Mozilla/5.0 (Linux; Android 12; Chromecast Build/STTL.240206.002; wv) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Version/4.0 Chrome/131.0.6778.135 Mobile Safari/537.36"

    @Test
    fun `reads the WebView's Chrome major version`() {
        assertEquals(48, WebEngine.chromeMajor(m2e))
        assertEquals(44, WebEngine.chromeMajor(emulator23))
        assertEquals(131, WebEngine.chromeMajor(googleTv))
        assertNull(WebEngine.chromeMajor("Mozilla/5.0 (Linux; Android 6.0) AppleWebKit/537.36"))
    }

    @Test
    fun `an Android 6 WebView older than Chrome 53 gets the ES5 page`() {
        assertEquals(WebEngine.LEGACY_PAGE, WebEngine.startPage(m2e))
        assertEquals(WebEngine.LEGACY_PAGE, WebEngine.startPage(emulator23))
        assertEquals(WebEngine.LEGACY_PAGE, WebEngine.startPage(m2e.replace("Chrome/48.", "Chrome/52.")))
    }

    @Test
    fun `Chrome 53 and newer, or an engine that does not say, get the normal page`() {
        assertEquals(WebEngine.PAGE, WebEngine.startPage(googleTv))
        assertEquals(WebEngine.PAGE, WebEngine.startPage(m2e.replace("Chrome/48.", "Chrome/53.")))
        assertEquals(WebEngine.PAGE, WebEngine.startPage("TiagoTV/1.0"))
    }
}
