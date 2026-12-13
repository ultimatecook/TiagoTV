package com.tiagotv.androidtv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun `pictures that can be shrunk are told from animations, drawings and data`() {
        assertTrue(ProviderProxy.isPicture("image/jpeg", "image/webp,image/*,*/*;q=0.8"))
        assertTrue(ProviderProxy.isPicture("image/PNG", null))
        assertTrue(ProviderProxy.isPicture("application/octet-stream", "image/webp,image/*,*/*;q=0.8"))
        assertFalse(ProviderProxy.isPicture("application/octet-stream", "*/*"))
        assertFalse(ProviderProxy.isPicture("image/gif", "image/*"))
        assertFalse(ProviderProxy.isPicture("image/svg+xml", "image/*"))
        assertFalse(ProviderProxy.isPicture("application/json", "image/*"))
    }

    @Test
    fun `the log names a request by the panel's file and action, never the account`() {
        val target = "http://panel.example:8080/player_api.php?username=ana&password=secreta&action=get_vod_streams&category_id=12"
        val label = ProviderProxy.requestLabel(target)
        assertEquals("player_api.php get_vod_streams", label)
        assertFalse(label.contains("ana") || label.contains("secreta") || label.contains("panel"))
        assertEquals("get.php", ProviderProxy.requestLabel("http://panel.example/get.php?username=ana&password=secreta&type=m3u_plus"))
        assertEquals("/", ProviderProxy.requestLabel("http://panel.example"))
        assertEquals("?", ProviderProxy.requestLabel("not an address"))
    }

    @Test
    fun `sizes read as the log writes them`() {
        assertEquals("380 KB", ProviderProxy.size(380L * 1024))
        assertEquals("2.4 MB", ProviderProxy.size(2_516_582L))
    }
}
