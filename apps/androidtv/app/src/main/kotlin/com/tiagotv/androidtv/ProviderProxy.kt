package com.tiagotv.androidtv

import android.util.Log
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.MalformedURLException
import java.net.URL
import java.net.URLDecoder

/**
 * The page lives at https://appassets.androidplatform.net (WebViewAssetLoader),
 * so its XMLHttpRequests to the provider are cross-origin and the WebView
 * would enforce CORS, which Xtream panels do not speak. Every other
 * http(s) GET the page makes is fetched here instead (shouldInterceptRequest),
 * on the WebView's own worker thread, and handed back with
 * `Access-Control-Allow-Origin: *`, so the page reaches the panel as the
 * LG app does from file://. Nothing is cached or logged: the URLs carry
 * the account's credentials.
 *
 * The page's own http requests come as `/provider?u=<address>` on its
 * origin (TUNNEL_PATH; apps/webos-lite, core/http.ts): asked for
 * directly they would be mixed content, which old WebViews write to the
 * system log with the whole URL. The address behind is fetched the same way.
 *
 * Only GET and HEAD are proxied (the page sends nothing else); a request
 * that cannot be made returns null and the WebView tries it itself.
 *
 * With a `shrinker` (a device with little memory), pictures come back no
 * larger than the page draws them (PictureShrinker). The system log gets
 * the size of each large answer and each shrunk picture, never an
 * address: what the app asked for before Android closed it.
 */
class ProviderProxy(private val identity: ProviderIdentity, private val shrinker: PictureShrinker? = null) {
    fun intercept(request: WebResourceRequest): WebResourceResponse? {
        val url = request.url
        val scheme = url.scheme ?: return null
        if (scheme != "http" && scheme != "https") {
            return null
        }
        if (request.method != "GET" && request.method != "HEAD") {
            return null
        }
        val tunnelled = url.host.equals(ASSET_HOST, ignoreCase = true)
        val target = if (tunnelled) {
            tunnelTarget(url.path, url.encodedQuery) ?: return null
        } else {
            url.toString()
        }
        return try {
            val connection = ask(target, request.method, request.requestHeaders)
            when {
                tunnelled -> respond(connection, Counted(bodyOf(connection), requestLabel(target)))
                shrinker != null && request.method == "GET" -> respondPicture(connection, request.requestHeaders, shrinker)
                else -> respond(connection)
            }
        } catch (error: IOException) {
            if (tunnelled) unreachable() else null
        } catch (error: RuntimeException) {
            if (tunnelled) unreachable() else null
        }
    }

    /**
     * The host's answer to the name it is asked with (ProviderIdentity);
     * when that is refused, its answer to the first other name it does not
     * refuse, and the host keeps that name.
     */
    internal fun ask(target: String, method: String, headers: Map<String, String>): HttpURLConnection {
        val host = URL(target).host
        val userAgent = identity.userAgent(host)
        val first = open(target, method, headers, userAgent, 0)
        if (!ProviderIdentity.refused(first.responseCode)) {
            return first
        }
        val now = System.currentTimeMillis()
        val others = identity.alternatives(host, userAgent, now)
        for (other in others) {
            val next = try {
                open(target, method, headers, other, 0)
            } catch (error: IOException) {
                continue
            }
            if (ProviderIdentity.refused(next.responseCode)) {
                next.disconnect()
                continue
            }
            first.disconnect()
            identity.accept(host, other)
            return next
        }
        if (others.isNotEmpty()) {
            identity.refuseAll(host, now)
        }
        return first
    }

    /** The connection that answered, redirects followed, its status read. */
    private fun open(url: String, method: String, headers: Map<String, String>, userAgent: String, redirects: Int): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.instanceFollowRedirects = false
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        connection.useCaches = false
        for ((name, value) in headers) {
            when {
                DROPPED_REQUEST_HEADERS.any { it.equals(name, ignoreCase = true) } -> Unit
                name.startsWith("sec-", ignoreCase = true) -> Unit
                else -> connection.setRequestProperty(name, value)
            }
        }
        connection.setRequestProperty("User-Agent", userAgent)
        val status = connection.responseCode
        if (status in 300..399 && redirects < MAX_REDIRECTS) {
            val location = connection.getHeaderField("Location")
            if (location != null) {
                connection.disconnect()
                return open(URL(URL(url), location).toString(), method, headers, userAgent, redirects + 1)
            }
        }
        return connection
    }

    private fun bodyOf(connection: HttpURLConnection): InputStream =
        if (connection.responseCode >= 400) connection.errorStream ?: ByteArrayInputStream(ByteArray(0)) else connection.inputStream

    private fun respond(connection: HttpURLConnection, body: InputStream = bodyOf(connection), mimeType: String? = null): WebResourceResponse {
        val status = connection.responseCode
        val (contentMime, charset) = splitContentType(connection.contentType)
        val mime = mimeType ?: contentMime
        val responseHeaders = LinkedHashMap<String, String>()
        responseHeaders["Access-Control-Allow-Origin"] = "*"
        for (name in FORWARDED_RESPONSE_HEADERS) {
            connection.getHeaderField(name)?.let { responseHeaders[name] = it }
        }
        val reason = connection.responseMessage?.takeIf { it.isNotBlank() } ?: if (status >= 400) "Error" else "OK"
        return WebResourceResponse(mime, charset, status, reason, responseHeaders, body)
    }

    /** A picture as PictureShrinker leaves it; anything else as it came. */
    private fun respondPicture(connection: HttpURLConnection, headers: Map<String, String>, shrinker: PictureShrinker): WebResourceResponse {
        val mime = splitContentType(connection.contentType).first
        val accept = headers.entries.firstOrNull { it.key.equals("Accept", ignoreCase = true) }?.value
        if (connection.responseCode != 200 || !isPicture(mime, accept)) {
            return respond(connection)
        }
        val outcome = shrinker.shrink(connection.inputStream, mime)
        val bytes = outcome.bytes
        if (bytes == null) {
            connection.disconnect()
            val shape = if (outcome.fromWidth > 0) " (${outcome.fromWidth}x${outcome.fromHeight})" else ""
            Log.i(LOG_TAG, "imagen descartada: demasiado grande$shape")
            return WebResourceResponse(mime, null, 404, "Too large", mapOf("Access-Control-Allow-Origin" to "*"), ByteArrayInputStream(ByteArray(0)))
        }
        if (outcome.shrunk) {
            Log.i(LOG_TAG, "imagen ${outcome.fromWidth}x${outcome.fromHeight} achicada a ${outcome.width}x${outcome.height} (${size(bytes.size.toLong())})")
        }
        return respond(connection, ByteArrayInputStream(bytes), outcome.mime)
    }

    /** An answer's body that writes its size to the log once read (large ones only). */
    private class Counted(body: InputStream, private val label: String) : FilterInputStream(body) {
        private var count = 0L
        private var logged = false

        override fun read(): Int = super.read().also { if (it >= 0) count++ else done() }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            super.read(buffer, offset, length).also { if (it > 0) count += it else if (it < 0) done() }

        override fun close() {
            done()
            super.close()
        }

        private fun done() {
            if (!logged) {
                logged = true
                if (count >= LOGGED_BYTES) {
                    Log.i(LOG_TAG, "pedido $label: ${size(count)}")
                }
            }
        }
    }

    /**
     * For a tunnelled request that could not be made: a request that
     * fails for the page. Left to the WebView (null) it would go out as
     * it is, the provider's address and account in its URL.
     */
    private fun unreachable(): WebResourceResponse = WebResourceResponse("text/plain", "utf-8", FailedStream)

    private object FailedStream : InputStream() {
        override fun read(): Int = throw IOException("The provider could not be reached")
    }

    companion object {
        /** The app's lines in the system log (apps/androidtv/README.md; memoria.sh reads them). */
        const val LOG_TAG = "TiagoTV"
        const val ASSET_HOST = "appassets.androidplatform.net"
        /** On the page's origin: the address to fetch is its `u` parameter. */
        const val TUNNEL_PATH = "/provider"

        /** The http(s) address a tunnelled request asks for, or null when it is not one. */
        fun tunnelTarget(path: String?, encodedQuery: String?): String? {
            if (path != TUNNEL_PATH || encodedQuery == null) {
                return null
            }
            val value = encodedQuery.split('&').firstOrNull { it.startsWith("u=") }?.substring(2) ?: return null
            val target = try {
                URLDecoder.decode(value, "UTF-8")
            } catch (error: IllegalArgumentException) {
                return null
            }
            return target.takeIf { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
        }
        private const val CONNECT_TIMEOUT_MS = 20_000
        /** Past the page's longest request timeout (a platform's list: 90 s). */
        private const val READ_TIMEOUT_MS = 100_000
        private const val MAX_REDIRECTS = 5
        private val DROPPED_REQUEST_HEADERS = listOf(
            "Host", "Connection", "Accept-Encoding", "X-Requested-With", "Origin", "Referer", "Content-Length", "User-Agent",
        )
        private val FORWARDED_RESPONSE_HEADERS = listOf(
            "Cache-Control", "ETag", "Last-Modified", "Expires", "Content-Disposition", "Accept-Ranges", "Content-Range",
        )

        /** An answer smaller than this is not worth a line in the log. */
        private const val LOGGED_BYTES = 32L * 1024
        private val PICTURE_TYPES = listOf("image/jpeg", "image/jpg", "image/pjpeg", "image/png", "image/webp", "image/bmp", "image/x-ms-bmp")

        /**
         * A picture this can shrink: JPEG, PNG, WebP or BMP (not an
         * animation or a drawing), or bytes of no stated type the page
         * asked for as a picture.
         */
        fun isPicture(mime: String, accept: String?): Boolean {
            val type = mime.lowercase()
            return type in PICTURE_TYPES ||
                (type.endsWith("/octet-stream") && accept?.trim()?.startsWith("image/", ignoreCase = true) == true)
        }

        /**
         * A tunnelled request as the log names it: the panel's file and
         * its action ("player_api.php get_vod_streams"), never the host,
         * the account or the other parameters.
         */
        fun requestLabel(target: String): String {
            val url = try {
                URL(target)
            } catch (error: MalformedURLException) {
                return "?"
            }
            val file = url.path.orEmpty().substringAfterLast('/').filter { it.isLetterOrDigit() || it in "._-" }.take(40)
            val action = url.query?.split('&')?.firstOrNull { it.startsWith("action=") }
                ?.substringAfter('=')?.filter { it.isLetterOrDigit() || it == '_' }?.take(40)
            return listOf(file.ifEmpty { "/" }, action.orEmpty()).filter { it.isNotEmpty() }.joinToString(" ")
        }

        /** 2.4 MB, 380 KB. */
        fun size(bytes: Long): String =
            if (bytes >= 1024 * 1024) String.format(java.util.Locale.ROOT, "%.1f MB", bytes / 1048576.0) else "${bytes / 1024} KB"

        /** "application/json; charset=utf-8" → ("application/json", "utf-8"); text gets UTF-8 by default. */
        fun splitContentType(contentType: String?): Pair<String, String?> {
            val raw = contentType?.trim().orEmpty()
            val parts = raw.split(';')
            val mime = parts.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: "application/octet-stream"
            val charset = parts.drop(1)
                .map { it.trim() }
                .firstOrNull { it.startsWith("charset=", ignoreCase = true) }
                ?.substringAfter('=')
                ?.trim('"', ' ')
            val textual = mime.startsWith("text/") || mime.endsWith("json") || mime.endsWith("xml") || mime.endsWith("javascript")
            return mime to (charset ?: if (textual) "utf-8" else null)
        }
    }
}
