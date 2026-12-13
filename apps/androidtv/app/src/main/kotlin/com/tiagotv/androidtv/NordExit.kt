package com.tiagotv.androidtv

import android.content.Context
import android.util.Log
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.net.UnknownHostException
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket

/**
 * Optional: the app's own connections leave through NordVPN, for a
 * provider that refuses the home's network (a 512 to every name while
 * through NordVPN it answers). It is set from a computer over adb
 * (ExitReceiver: the service credentials and the server the computer
 * found to work); nothing on the page changes.
 *
 * While it is on, the process's ProxySelector hands every http(s)
 * request of the app's own (HttpURLConnection: ProviderProxy, the
 * player's data source) to ExitRelay on 127.0.0.1, which takes it to a
 * Nord https proxy (port 89, TLS, the host name verified) with the
 * credentials. The WebView's own requests (the page's assets, posters)
 * are not the app's and go out as before. The server the computer chose
 * comes first; when it does not answer, Nord's list for Spain, then a
 * few known ones.
 */
object NordExit {
    private const val TAG = "TiagoTV"
    private const val PREFS = "nord-exit"
    const val PORT = 89
    const val API_HOST = "api.nordvpn.com"
    private const val SERVERS_URL =
        "https://$API_HOST/v1/servers/recommendations?filters%5Bservers_technologies%5D%5Bidentifier%5D=proxy_ssl" +
            "&filters%5Bcountry_id%5D=202&limit=8"
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val LIST_TTL_MS = 6 * 60 * 60 * 1000L
    private const val LIST_RETRY_MS = 60 * 1000L
    /** Nord's https proxies in Spain when its list cannot be read (it rotates; the list comes first). */
    private val KNOWN = listOf("es175.nordvpn.com", "es173.nordvpn.com", "es145.nordvpn.com", "es213.nordvpn.com", "es329.nordvpn.com")
    private val HOST = Regex("^[a-z0-9-]{1,40}\\.nordvpn\\.com$")

    private var relay: ExitRelay? = null
    private var previous: ProxySelector? = null
    @Volatile private var working: String? = null
    @Volatile private var listed: List<String> = emptyList()
    @Volatile private var listedAt = 0L
    /** Why the last server tried did not answer, for the computer (probe) and the page (ExitRelay's 502). */
    @Volatile var lastFailure: String = ""
        private set

    /** A Nord server's name, and nothing else: the credentials go only there. */
    fun validHost(host: String?): Boolean = host != null && HOST.matches(host)

    fun save(context: Context, account: NordAccount, host: String?) {
        prefs(context).edit()
            .putString("user", account.user)
            .putString("pass", account.pass)
            .putString("host", host?.takeIf(::validHost))
            .apply()
    }

    fun clear(context: Context) {
        prefs(context).edit().clear().apply()
    }

    /** What is on now, for the computer that set it: never the credentials. */
    fun describe(context: Context): String {
        val prefs = prefs(context)
        return if (prefs.getString("user", null).isNullOrEmpty()) "nord: off" else "nord: on ${prefs.getString("host", null) ?: "(any)"}"
    }

    /** On with the saved credentials, or off; safe to call again after they change. */
    @Synchronized
    fun apply(context: Context) {
        val prefs = prefs(context)
        val user = prefs.getString("user", null).orEmpty()
        val pass = prefs.getString("pass", null).orEmpty()
        val chosen = prefs.getString("host", null)?.takeIf(::validHost)
        relay?.close()
        relay = null
        working = chosen
        if (user.isEmpty() || pass.isEmpty()) {
            previous?.let { ProxySelector.setDefault(it) }
            previous = null
            return
        }
        try {
            val started = ExitRelay(NordAccount(user, pass), { connect(chosen) }, ::reason)
            if (previous == null) {
                previous = ProxySelector.getDefault()
            }
            ProxySelector.setDefault(ExitSelector(started.address, previous))
            relay = started
        } catch (error: IOException) {
            Log.w(TAG, "NordVPN exit not started: ${error.javaClass.simpleName}")
        }
    }

    /** A TLS socket to the first Nord server that answers. */
    private fun connect(chosen: String?): Socket {
        var last: IOException? = null
        for (host in candidates(chosen)) {
            try {
                return open(host).also { working = host }
            } catch (error: IOException) {
                last = error
                lastFailure = "$host: ${technical(error)}"
            }
        }
        throw last ?: IOException("No NordVPN server")
    }

    /** The server that worked, the one the computer chose, then (only if those fail) Nord's list and the known ones. */
    private fun candidates(chosen: String?): Sequence<String> = sequence {
        val tried = HashSet<String>()
        for (host in listOfNotNull(working, chosen)) {
            if (tried.add(host)) yield(host)
        }
        val now = System.currentTimeMillis()
        if (now - listedAt > (if (listed.isEmpty()) LIST_RETRY_MS else LIST_TTL_MS)) {
            listedAt = now
            listed = fetchList()
        }
        for (host in listed + KNOWN) {
            if (tried.add(host)) yield(host)
        }
    }

    private fun fetchList(): List<String> = try {
        val connection = URL(SERVERS_URL).openConnection() as HttpURLConnection
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = CONNECT_TIMEOUT_MS
        hostsIn(connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) })
    } catch (error: IOException) {
        emptyList()
    }

    /**
     * Opens one connection to the server it would use now and says how it
     * went, in words for the computer that set it (ExitReceiver): never the
     * credentials. Off the main thread.
     */
    fun probe(context: Context): String {
        val prefs = prefs(context)
        if (prefs.getString("user", null).isNullOrEmpty()) {
            return "off"
        }
        val host = working ?: prefs.getString("host", null)?.takeIf(::validHost) ?: KNOWN.first()
        return try {
            open(host).close()
            "ok $host"
        } catch (error: IOException) {
            "falla $host: ${reason(error)} [${technical(error)}]"
        }
    }

    /** What went wrong, in the page's words. */
    fun reason(error: Throwable): String {
        val text = technical(error)
        return when {
            "NotYetValid" in text || "xpired" in text -> "su certificado no vale con la fecha del proyector"
            "Trust anchor" in text || "CertPath" in text -> "Android 6 no reconoce su certificado"
            "not for" in text -> "el certificado no es de NordVPN"
            error is UnknownHostException -> "no se encuentra el servidor"
            error is SocketTimeoutException -> "el servidor no contesta"
            error is ConnectException -> "el servidor rechaza la conexión"
            "SSL" in text || "TLS" in text || "handshake" in text -> "no se pudo cifrar la conexión"
            else -> "error de red"
        }
    }

    /** The exception chain, short: class names and messages (no credentials ever reach them). */
    fun technical(error: Throwable): String =
        generateSequence(error) { it.cause }.take(4)
            .joinToString(" / ") { "${it.javaClass.simpleName}: ${it.message.orEmpty()}" }
            .take(240)

    /** The server names in Nord's list (its JSON), in its order. */
    fun hostsIn(body: String): List<String> =
        Regex("\"hostname\"\\s*:\\s*\"([^\"]+)\"").findAll(body).map { it.groupValues[1] }.filter(::validHost).toList()

    private fun open(host: String): Socket {
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(host, PORT), CONNECT_TIMEOUT_MS)
            val tls = HttpsURLConnection.getDefaultSSLSocketFactory().createSocket(socket, host, PORT, true) as SSLSocket
            enableSni(tls, host)
            tls.startHandshake()
            // Nord's proxies answer with a certificate for another of its names: a trusted
            // one (the handshake checked the chain) for a Nord name is Nord's.
            if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, tls.session)) {
                val names = certificateNames(tls)
                if (names.none(::nordName)) {
                    tls.close()
                    throw IOException("NordVPN's certificate is for ${names.joinToString(", ").ifEmpty { "?" }}, not for $host")
                }
            }
            return tls
        } catch (error: IOException) {
            socket.close()
            throw error
        }
    }

    /** A name of NordVPN's own: nordvpn.com or under it, wildcards too. */
    fun nordName(name: String): Boolean {
        val bare = name.lowercase().removePrefix("*.")
        return bare == "nordvpn.com" || bare.endsWith(".nordvpn.com")
    }

    /** The names on the server's certificate: its DNS alternative names and its CN. */
    private fun certificateNames(socket: SSLSocket): List<String> {
        val leaf = socket.session.peerCertificates.firstOrNull() as? X509Certificate ?: return emptyList()
        val alternative = try {
            leaf.subjectAlternativeNames?.filter { it.size > 1 && it[0] == 2 }?.mapNotNull { it[1] as? String }.orEmpty()
        } catch (error: java.security.cert.CertificateParsingException) {
            emptyList()
        }
        val common = Regex("CN=([^,]+)").findAll(leaf.subjectX500Principal.name).map { it.groupValues[1] }.toList()
        return (alternative + common).distinct().take(6)
    }

    /** Android 6's TLS sockets send the server name only when asked to (as OkHttp does). */
    private fun enableSni(socket: SSLSocket, host: String) {
        try {
            socket.javaClass.getMethod("setHostname", String::class.java).invoke(socket, host)
        } catch (error: ReflectiveOperationException) {
            // Newer systems send it on their own.
        }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** The app's http(s) requests go to the relay; loopback and Nord's own list do not. */
class ExitSelector(private val relay: InetSocketAddress, private val fallback: ProxySelector?) : ProxySelector() {
    override fun select(uri: URI): List<Proxy> =
        if (routed(uri)) listOf(Proxy(Proxy.Type.HTTP, relay)) else fallback?.select(uri) ?: listOf(Proxy.NO_PROXY)

    override fun connectFailed(uri: URI, address: SocketAddress, error: IOException) {
        fallback?.connectFailed(uri, address, error)
    }

    companion object {
        fun routed(uri: URI): Boolean {
            val scheme = uri.scheme?.lowercase()
            val host = uri.host?.lowercase()?.trim('[', ']') ?: return false
            return (scheme == "http" || scheme == "https") &&
                host != "localhost" && host != "127.0.0.1" && host != "::1" && host != NordExit.API_HOST
        }
    }
}
