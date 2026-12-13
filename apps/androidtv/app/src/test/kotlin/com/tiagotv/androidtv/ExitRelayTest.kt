package com.tiagotv.androidtv

import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.URL
import java.util.Collections
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ExitRelayTest {
    private val account = NordAccount("svc-user", "svc-pass")
    private val expected = "Proxy-Authorization: Basic c3ZjLXVzZXI6c3ZjLXBhc3M="

    /** Stands in for a Nord proxy (no TLS here): keeps every request head, answers each one. */
    private lateinit var nord: ServerSocket
    private val heads = Collections.synchronizedList(mutableListOf<String>())
    private val relays = mutableListOf<ExitRelay>()

    @Before
    fun start() {
        nord = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (true) {
                val socket = try {
                    nord.accept()
                } catch (error: IOException) {
                    break
                }
                thread(isDaemon = true) { answer(socket) }
            }
        }
    }

    private fun answer(socket: Socket) {
        socket.use {
            val input = socket.getInputStream()
            val output = socket.getOutputStream()
            while (true) {
                val head = ExitRelay.readHead(input)?.toString(Charsets.ISO_8859_1) ?: break
                heads.add(head)
                val length = Regex("(?i)content-length: *(\\d+)").find(head)?.groupValues?.get(1)?.toInt() ?: 0
                repeat(length) { input.read() }
                if (head.startsWith("CONNECT")) {
                    output.write("HTTP/1.1 200 Connection established\r\n\r\n".toByteArray())
                    output.flush()
                    // An echo stands for the far end of the tunnel.
                    val buffer = ByteArray(64)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        output.flush()
                    }
                    break
                }
                val authorized = head.contains(expected)
                val body = if (authorized) "ok ${head.substringBefore(' ')}" else "who are you"
                val status = if (authorized) "200 OK" else "407 Proxy Authentication Required"
                output.write("HTTP/1.1 $status\r\nContent-Length: ${body.length}\r\n\r\n$body".toByteArray())
                output.flush()
            }
        }
    }

    @After
    fun stop() {
        relays.forEach { it.close() }
        nord.close()
    }

    private fun relay(connect: () -> Socket = { Socket("127.0.0.1", nord.localPort) }): ExitRelay =
        ExitRelay(account, connect).also { relays.add(it) }

    private fun get(relay: ExitRelay, url: String, extra: Map<String, String> = emptyMap()): Pair<Int, String> {
        val connection = URL(url).openConnection(Proxy(Proxy.Type.HTTP, relay.address)) as HttpURLConnection
        extra.forEach { (name, value) -> connection.setRequestProperty(name, value) }
        val status = connection.responseCode
        val body = (if (status >= 400) connection.errorStream else connection.inputStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
        return status to body
    }

    @Test
    fun everyRequestReachesNordWithTheServiceCredentials() {
        val relay = relay()
        assertEquals(200 to "ok GET", get(relay, "http://panel.example:8080/player_api.php?username=u&password=p"))
        assertEquals(200 to "ok GET", get(relay, "http://panel.example:8080/live/u/p/1.ts"))
        assertEquals(2, heads.size)
        heads.forEach { head ->
            assertTrue(head, head.startsWith("GET http://panel.example:8080/"))
            assertEquals(1, Regex("Proxy-Authorization").findAll(head).count())
            assertTrue(head, head.contains(expected))
        }
    }

    @Test
    fun theCallersOwnProxyHeadersAreReplaced() {
        val relay = relay()
        get(relay, "http://panel.example/", mapOf("Proxy-Authorization" to "Basic bWluZTptaW5l", "Proxy-Connection" to "keep-alive"))
        val head = heads.single()
        assertFalse(head, head.contains("bWluZTptaW5l"))
        assertFalse(head, head.contains("Proxy-Connection"))
        assertTrue(head, head.contains(expected))
    }

    @Test
    fun aRequestBodyFollowsItsHead() {
        val relay = relay()
        Socket("127.0.0.1", relay.address.port).use { socket ->
            val body = "a=1&b=2"
            socket.getOutputStream().write(
                ("POST http://panel.example/x HTTP/1.1\r\nHost: panel.example\r\nContent-Length: ${body.length}\r\n\r\n$body" +
                    "GET http://panel.example/y HTTP/1.1\r\nHost: panel.example\r\n\r\n").toByteArray(),
            )
            socket.soTimeout = 5_000
            val input = socket.getInputStream()
            val answers = StringBuilder()
            while (!answers.endsWith("ok GET")) {
                val next = input.read()
                if (next < 0) break
                answers.append(next.toChar())
            }
            assertTrue(answers.toString(), answers.contains("ok POST") && answers.endsWith("ok GET"))
        }
        assertEquals(listOf("POST", "GET"), heads.map { it.substringBefore(' ') })
    }

    @Test
    fun aTunnelCarriesItsBytesBothWays() {
        val relay = relay()
        Socket("127.0.0.1", relay.address.port).use { socket ->
            socket.soTimeout = 5_000
            val output = socket.getOutputStream()
            output.write("CONNECT panel.example:443 HTTP/1.1\r\nHost: panel.example:443\r\n\r\n".toByteArray())
            val input = socket.getInputStream()
            assertEquals("HTTP/1.1 200 Connection established", String(ExitRelay.readHead(input)!!).trim())
            output.write("ping".toByteArray())
            val echoed = ByteArray(4)
            var read = 0
            while (read < 4) read += input.read(echoed, read, 4 - read)
            assertEquals("ping", String(echoed))
        }
        assertTrue(heads.single(), heads.single().contains(expected))
    }

    @Test
    fun anUnreachableNordIsSaidInTheAnswer() {
        val relay = relay { throw IOException("down") }
        assertEquals(502 to ExitRelay.UNREACHABLE_TEXT, get(relay, "http://panel.example/player_api.php"))
    }

    @Test
    fun theReasonNordWasUnreachableIsSaid() {
        val relay = ExitRelay(account, { throw java.net.ConnectException("refused") }, NordExit::reason).also { relays.add(it) }
        assertEquals(
            502 to "${ExitRelay.UNREACHABLE_TEXT}: el servidor rechaza la conexión",
            get(relay, "http://panel.example/player_api.php"),
        )
    }

    @Test
    fun certificateFailuresAreNamed() {
        val untrusted = javax.net.ssl.SSLHandshakeException("java.security.cert.CertPathValidatorException: Trust anchor for certification path not found.")
        assertEquals("Android 6 no reconoce su certificado", NordExit.reason(untrusted))
        val early = javax.net.ssl.SSLHandshakeException("x").apply { initCause(java.security.cert.CertificateNotYetValidException("not yet")) }
        assertEquals("su certificado no vale con la fecha del proyector", NordExit.reason(early))
        assertEquals("el servidor no contesta", NordExit.reason(java.net.SocketTimeoutException("connect timed out")))
    }

    @Test
    fun theHeadIsReadUpToTheBlankLine() {
        val input = ByteArrayInputStream("GET / HTTP/1.1\r\nHost: a\r\n\r\nrest".toByteArray())
        assertEquals("GET / HTTP/1.1\r\nHost: a\r\n\r\n", String(ExitRelay.readHead(input)!!))
        assertNull(ExitRelay.readHead(ByteArrayInputStream(ByteArray(0))))
    }

    @Test
    fun aRewrittenHeadSaysWhatFollows() {
        val post = ExitRelay.rewrite("POST http://a/ HTTP/1.1\r\ncontent-length: 12\r\n\r\n".toByteArray(), "Basic x")
        assertEquals(12L, post.length)
        assertFalse(post.tunnel)
        val chunked = ExitRelay.rewrite("POST http://a/ HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n".toByteArray(), "Basic x")
        assertTrue(chunked.chunked)
        assertTrue(ExitRelay.rewrite("CONNECT a:443 HTTP/1.1\r\n\r\n".toByteArray(), "Basic x").tunnel)
        assertTrue(String(post.bytes).endsWith("Proxy-Authorization: Basic x\r\n\r\n"))
    }

    @Test(expected = IOException::class)
    fun aHeadThatIsNotARequestIsRefused() {
        ExitRelay.rewrite("\u0016\u0003\u0001 hello\r\n\r\n".toByteArray(), "Basic x")
    }

    @Test
    fun base64IsTheStandardOne() {
        assertEquals("QWxhZGRpbjpvcGVuIHNlc2FtZQ==", base64("Aladdin:open sesame".toByteArray()))
        assertEquals("YQ==", base64("a".toByteArray()))
        assertEquals("YWI=", base64("ab".toByteArray()))
        assertEquals("YWJj", base64("abc".toByteArray()))
        assertEquals("", base64(ByteArray(0)))
    }

    @Test
    fun theCredentialsNeverPrint() {
        assertFalse(account.toString().contains("svc"))
    }

    @Test
    fun onlyTheAppsOwnRequestsToTheInternetAreRouted() {
        assertTrue(ExitSelector.routed(URI("http://line.example.online/player_api.php")))
        assertTrue(ExitSelector.routed(URI("https://cdn.example.com:8443/a.m3u8")))
        assertFalse(ExitSelector.routed(URI("http://127.0.0.1:8080/")))
        assertFalse(ExitSelector.routed(URI("http://localhost/")))
        assertFalse(ExitSelector.routed(URI("https://api.nordvpn.com/v1/servers")))
        assertFalse(ExitSelector.routed(URI("ftp://files.example.com/")))
    }

    @Test
    fun theCredentialsGoOnlyToNordServers() {
        assertTrue(NordExit.validHost("es175.nordvpn.com"))
        assertFalse(NordExit.validHost("es175.nordvpn.com.evil.example"))
        assertFalse(NordExit.validHost("evil.example"))
        assertFalse(NordExit.validHost("a.b.nordvpn.com"))
        assertFalse(NordExit.validHost(null))
        assertTrue(NordExit.nordName("*.nordvpn.com"))
        assertTrue(NordExit.nordName("ES300.NordVPN.com"))
        assertTrue(NordExit.nordName("nordvpn.com"))
        assertFalse(NordExit.nordName("nordvpn.com.evil.example"))
        assertFalse(NordExit.nordName("evilnordvpn.com"))
        val list = """[{"id":1,"hostname":"es175.nordvpn.com"},{"hostname" : "es173.nordvpn.com"},{"hostname":"x.example"}]"""
        assertEquals(listOf("es175.nordvpn.com", "es173.nordvpn.com"), NordExit.hostsIn(list))
    }
}
