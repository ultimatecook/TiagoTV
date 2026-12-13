package com.tiagotv.androidtv

import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ProviderIdentityTest {
    private val page = "Mozilla/5.0 (Linux; Android 6.0; wv) Chrome/48.0 TiagoTV/1"
    private val device = "Dalvik/2.1.0 (Linux; U; Android 6.0)"

    /** A panel behind a firewall: 512 to the names in `blocked`, 401 to a wrong account, else 200. */
    private lateinit var server: ServerSocket
    private val asked = Collections.synchronizedList(mutableListOf<String>())
    private val blocked = Collections.synchronizedSet(mutableSetOf<String>())
    private val base get() = "http://127.0.0.1:${server.localPort}"

    @Before
    fun start() {
        server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (true) {
                val socket = try {
                    server.accept()
                } catch (error: IOException) {
                    break
                }
                socket.use(::answer)
            }
        }
    }

    private fun answer(socket: Socket) {
        val lines = socket.getInputStream().bufferedReader().lineSequence().takeWhile { it.isNotEmpty() }.toList()
        val name = lines.firstOrNull { it.startsWith("User-Agent:", ignoreCase = true) }?.substringAfter(':')?.trim().orEmpty()
        asked.add(name)
        val status = when {
            blocked.any { name.startsWith(it) } -> 512
            lines.first().contains("password=wrong") -> 401
            else -> 200
        }
        val body = if (status == 200) "{\"ok\":true}" else "Access denied"
        socket.getOutputStream().write(
            "HTTP/1.1 $status Answer\r\nContent-Type: text/plain\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray(),
        )
    }

    @After
    fun stop() {
        server.close()
    }

    @Test
    fun `a host is asked with the page's name until it accepts the other`() {
        val identity = ProviderIdentity(page, device)
        assertEquals(page, identity.userAgent("panel.example"))
        assertEquals(device, identity.alternative("panel.example", page, 0))
        assertEquals(page, identity.alternative("panel.example", device, 0))
        identity.accept("Panel.Example", device)
        assertEquals(device, identity.userAgent("panel.example"))
        assertEquals(page, identity.userAgent("other.example"))
        assertEquals(page, identity.userAgent(null))
    }

    @Test
    fun `one name only means nothing else to try`() {
        assertNull(ProviderIdentity(page, null).alternative("panel.example", page, 0))
        assertNull(ProviderIdentity(page, " ").alternative("panel.example", page, 0))
        assertNull(ProviderIdentity(page, page).alternative("panel.example", page, 0))
    }

    @Test
    fun `a host that refused both names is not asked twice for a while`() {
        val identity = ProviderIdentity(page, device)
        identity.refuseBoth("panel.example", 1_000)
        assertNull(identity.alternative("panel.example", page, 1_000 + ProviderIdentity.RETRY_PAUSE_MS - 1))
        assertEquals(device, identity.alternative("panel.example", page, 1_000 + ProviderIdentity.RETRY_PAUSE_MS))
        assertEquals(device, identity.alternative("other.example", page, 1_000))
    }

    @Test
    fun `the account, a missing file and a busy line are not about the name`() {
        for (status in listOf(200, 206, 302, 401, 404, 458)) {
            assertFalse("$status", ProviderIdentity.refused(status))
        }
        for (status in listOf(400, 403, 429, 500, 503, 512, 520)) {
            assertTrue("$status", ProviderIdentity.refused(status))
        }
    }

    @Test
    fun `a refused request is asked again with the device's name, which the host keeps`() {
        blocked.add("Mozilla")
        val identity = ProviderIdentity(page, device)
        val proxy = ProviderProxy(identity)
        val first = proxy.ask("$base/player_api.php?username=ana&password=right", "GET", mapOf("Accept" to "*/*", "User-Agent" to "ignored"))
        assertEquals(200, first.responseCode)
        assertEquals("{\"ok\":true}", first.inputStream.bufferedReader().readText())
        assertEquals(listOf(page, device), asked.toList())
        assertEquals(device, identity.userAgent("127.0.0.1"))

        asked.clear()
        assertEquals(200, proxy.ask("$base/player_api.php?action=get_live_categories", "GET", emptyMap()).responseCode)
        assertEquals(listOf(device), asked.toList())
    }

    @Test
    fun `refused under both names, the first answer stands and the retries pause`() {
        blocked.addAll(listOf("Mozilla", "Dalvik"))
        val identity = ProviderIdentity(page, device)
        val proxy = ProviderProxy(identity)
        val answer = proxy.ask("$base/player_api.php", "GET", emptyMap())
        assertEquals(512, answer.responseCode)
        assertEquals("Access denied", answer.errorStream.bufferedReader().readText())
        assertEquals(listOf(page, device), asked.toList())
        assertEquals(page, identity.userAgent("127.0.0.1"))

        asked.clear()
        assertEquals(512, proxy.ask("$base/player_api.php", "GET", emptyMap()).responseCode)
        assertEquals(listOf(page), asked.toList())
    }

    @Test
    fun `a rejected account is the answer, not a reason to ask again`() {
        val proxy = ProviderProxy(ProviderIdentity(page, device))
        assertEquals(401, proxy.ask("$base/player_api.php?username=ana&password=wrong", "GET", emptyMap()).responseCode)
        assertEquals(listOf(page), asked.toList())
    }

    @Test
    fun `a firewall that lets the other name through shows the panel's own answer`() {
        blocked.add("Mozilla")
        val proxy = ProviderProxy(ProviderIdentity(page, device))
        assertEquals(401, proxy.ask("$base/player_api.php?username=ana&password=wrong", "GET", emptyMap()).responseCode)
        assertEquals(listOf(page, device), asked.toList())
    }
}
