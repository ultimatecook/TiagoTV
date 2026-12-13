package com.tiagotv.androidtv

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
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
 */
class ProviderProxy(private val identity: ProviderIdentity) {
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
            respond(ask(target, request.method, request.requestHeaders))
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

    private fun respond(connection: HttpURLConnection): WebResourceResponse {
        val status = connection.responseCode
        val body = if (status >= 400) connection.errorStream ?: ByteArrayInputStream(ByteArray(0)) else connection.inputStream
        val (mime, charset) = splitContentType(connection.contentType)
        val responseHeaders = LinkedHashMap<String, String>()
        responseHeaders["Access-Control-Allow-Origin"] = "*"
        for (name in FORWARDED_RESPONSE_HEADERS) {
            connection.getHeaderField(name)?.let { responseHeaders[name] = it }
        }
        val reason = connection.responseMessage?.takeIf { it.isNotBlank() } ?: if (status >= 400) "Error" else "OK"
        return WebResourceResponse(mime, charset, status, reason, responseHeaders, body)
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
