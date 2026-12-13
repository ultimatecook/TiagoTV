package com.tiagotv.androidtv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProviderProxyTest {
    @Test
    fun `content types split into mime and charset`() {
        assertEquals("application/json" to "utf-8", ProviderProxy.splitContentType("application/json; charset=UTF-8").let { it.first to it.second?.lowercase() })
        assertEquals("text/plain" to "windows-1252", ProviderProxy.splitContentType("text/plain;charset=\"windows-1252\""))
        assertEquals("application/json" to "utf-8", ProviderProxy.splitContentType("application/json"))
        assertEquals("image/png" to null, ProviderProxy.splitContentType("image/png"))
        assertEquals("application/octet-stream" to null, ProviderProxy.splitContentType(null))
    }

    @Test
    fun `a tunnelled request names the provider's address in its parameter`() {
        // What the page's encodeURIComponent makes of the address.
        val query = "u=http%3A%2F%2Fpanel.example%3A8080%2Fplayer_api.php%3Fusername%3Dana%26password%3Da%2Bb%2520c"
        assertEquals(
            "http://panel.example:8080/player_api.php?username=ana&password=a+b%20c",
            ProviderProxy.tunnelTarget("/provider", query),
        )
        assertEquals("https://panel.example/x", ProviderProxy.tunnelTarget("/provider", "t=1&u=https%3A%2F%2Fpanel.example%2Fx"))
    }

    @Test
    fun `anything else on the page's origin is not a tunnelled request`() {
        assertNull(ProviderProxy.tunnelTarget("/assets/www/app.js", null))
        assertNull(ProviderProxy.tunnelTarget("/assets/www/app.js", "u=http%3A%2F%2Fpanel.example"))
        assertNull(ProviderProxy.tunnelTarget("/provider", null))
        assertNull(ProviderProxy.tunnelTarget("/provider", "v=1"))
        assertNull(ProviderProxy.tunnelTarget("/provider", "u=file%3A%2F%2F%2Fdata%2Fsecret"))
        assertNull(ProviderProxy.tunnelTarget("/provider", "u=%zz"))
    }
}
