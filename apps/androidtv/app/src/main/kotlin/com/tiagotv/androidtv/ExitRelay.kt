package com.tiagotv.androidtv

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

/** NordVPN's service credentials (Nord Account → manual setup), not the account's e-mail. */
data class NordAccount(val user: String, val pass: String) {
    /** The Proxy-Authorization a Nord proxy expects. */
    fun authorization(): String = "Basic " + base64("$user:$pass".toByteArray(Charsets.UTF_8))

    override fun toString(): String = "NordAccount(…)"
}

/**
 * A plain HTTP proxy on 127.0.0.1 for the app's own connections
 * (NordExit's ProxySelector) that carries each one to a NordVPN proxy
 * (`connect`: a TLS socket to one of its servers) and adds the service
 * credentials to every request head on the way, so they never sit in a
 * request the app builds: a connection that skipped the relay would
 * carry nothing of them.
 *
 * GET http://… (absolute) and CONNECT host:port are both forwarded; the
 * answers come back untouched. A request whose Nord server cannot be
 * reached gets a 502 whose text says so (the page shows it).
 */
class ExitRelay(
    private val account: NordAccount,
    private val connect: () -> Socket,
    private val reason: (Throwable) -> String = { "" },
) {
    private val server = ServerSocket(0, BACKLOG, InetAddress.getByName("127.0.0.1"))
    @Volatile private var open = true

    val address: InetSocketAddress get() = InetSocketAddress(server.inetAddress, server.localPort)

    init {
        thread("exit-relay") {
            while (open) {
                val client = try {
                    server.accept()
                } catch (error: IOException) {
                    break
                }
                thread("exit-relay-client") { serve(client) }
            }
        }
    }

    fun close() {
        open = false
        quietly { server.close() }
    }

    private fun serve(client: Socket) {
        var upstream: Socket? = null
        try {
            val input = client.getInputStream()
            val output = client.getOutputStream()
            while (true) {
                val head = readHead(input) ?: break
                val request = rewrite(head, account.authorization())
                val nord = upstream ?: try {
                    connect().also { connected ->
                        upstream = connected
                        thread("exit-relay-answer") { copy(connected.getInputStream(), output) { quietly { client.close() } } }
                    }
                } catch (error: IOException) {
                    output.write(unreachable(reason(error)))
                    output.flush()
                    break
                }
                val toNord = nord.getOutputStream()
                toNord.write(request.bytes)
                when {
                    request.tunnel || request.chunked -> {
                        // From here on the bytes are opaque: TLS inside a CONNECT, or a body of unknown length.
                        copy(input, toNord) {}
                        break
                    }
                    request.length > 0 -> copyExactly(input, toNord, request.length)
                }
                toNord.flush()
            }
        } catch (error: IOException) {
            // The page's request fails as a network error; nothing to add.
        } finally {
            quietly { client.close() }
            upstream?.let { quietly { it.close() } }
        }
    }

    /** A request head ready for Nord, and what follows it. */
    class Rewritten(val bytes: ByteArray, val tunnel: Boolean, val length: Long, val chunked: Boolean)

    companion object {
        private const val BACKLOG = 16
        private const val MAX_HEAD = 64 * 1024
        private const val BUFFER = 64 * 1024
        const val UNREACHABLE_TEXT = "No se pudo conectar con NordVPN"
        private val DROPPED = setOf("proxy-authorization", "proxy-connection")

        /**
         * The head as Nord should get it: the caller's own proxy headers
         * dropped, the service credentials added. Throws on a head that is
         * not a request.
         */
        fun rewrite(head: ByteArray, authorization: String): Rewritten {
            val lines = String(head, Charsets.ISO_8859_1).split("\r\n").filter { it.isNotEmpty() }
            val requestLine = lines.firstOrNull() ?: throw IOException("Empty request")
            val method = requestLine.substringBefore(' ')
            if (method.isEmpty() || method.any { !it.isLetter() }) {
                throw IOException("Not a request")
            }
            val headers = lines.drop(1).filter { line ->
                line.substringBefore(':').trim().lowercase() !in DROPPED
            }
            fun header(name: String): String? = headers
                .firstOrNull { it.substringBefore(':').trim().equals(name, ignoreCase = true) }
                ?.substringAfter(':')?.trim()
            val text = buildString {
                append(requestLine).append("\r\n")
                headers.forEach { append(it).append("\r\n") }
                append("Proxy-Authorization: ").append(authorization).append("\r\n\r\n")
            }
            return Rewritten(
                bytes = text.toByteArray(Charsets.ISO_8859_1),
                tunnel = method.equals("CONNECT", ignoreCase = true),
                length = header("Content-Length")?.toLongOrNull() ?: 0L,
                chunked = header("Transfer-Encoding")?.contains("chunked", ignoreCase = true) == true,
            )
        }

        /** The bytes up to and with the blank line, or null at the end of the stream. */
        fun readHead(input: InputStream): ByteArray? {
            val head = ByteArrayOutputStream()
            var matched = 0
            while (true) {
                val next = input.read()
                if (next < 0) {
                    return if (head.size() == 0) null else throw IOException("Cut request")
                }
                head.write(next)
                matched = when {
                    next == '\r'.code && (matched == 0 || matched == 2) -> matched + 1
                    next == '\n'.code && (matched == 1 || matched == 3) -> matched + 1
                    next == '\r'.code -> 1
                    else -> 0
                }
                if (matched == 4) {
                    return head.toByteArray()
                }
                if (head.size() > MAX_HEAD) {
                    throw IOException("Request head too long")
                }
            }
        }

        fun unreachable(why: String = ""): ByteArray {
            val body = (if (why.isEmpty()) UNREACHABLE_TEXT else "$UNREACHABLE_TEXT: $why").toByteArray(Charsets.UTF_8)
            val head = "HTTP/1.1 502 Bad Gateway\r\n" +
                "Content-Type: text/plain; charset=utf-8\r\n" +
                "Content-Length: ${body.size}\r\n" +
                "Connection: close\r\n\r\n"
            return head.toByteArray(Charsets.ISO_8859_1) + body
        }

        private fun copy(from: InputStream, to: OutputStream, done: () -> Unit) {
            val buffer = ByteArray(BUFFER)
            try {
                while (true) {
                    val read = from.read(buffer)
                    if (read < 0) {
                        break
                    }
                    to.write(buffer, 0, read)
                    to.flush()
                }
            } catch (error: IOException) {
                // Either side went away.
            } finally {
                done()
            }
        }

        private fun copyExactly(from: InputStream, to: OutputStream, length: Long) {
            val buffer = ByteArray(BUFFER)
            var left = length
            while (left > 0) {
                val read = from.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                if (read < 0) {
                    throw IOException("Cut request body")
                }
                to.write(buffer, 0, read)
                left -= read
            }
        }

        private fun thread(name: String, body: () -> Unit) {
            Thread(body, name).apply { isDaemon = true }.start()
        }

        private fun quietly(body: () -> Unit) {
            try {
                body()
            } catch (error: IOException) {
                // Already closed.
            }
        }
    }
}

private const val BASE64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

/** RFC 4648 with padding: java.util.Base64 needs Android 8, android.util.Base64 is not in unit tests. */
internal fun base64(bytes: ByteArray): String = buildString {
    for (start in bytes.indices step 3) {
        val chunk = (0 until 3).map { offset -> bytes.getOrNull(start + offset)?.toInt()?.and(0xff) }
        val bits = ((chunk[0] ?: 0) shl 16) or ((chunk[1] ?: 0) shl 8) or (chunk[2] ?: 0)
        append(BASE64[bits shr 18 and 63])
        append(BASE64[bits shr 12 and 63])
        append(if (chunk[1] == null) '=' else BASE64[bits shr 6 and 63])
        append(if (chunk[2] == null) '=' else BASE64[bits and 63])
    }
}
