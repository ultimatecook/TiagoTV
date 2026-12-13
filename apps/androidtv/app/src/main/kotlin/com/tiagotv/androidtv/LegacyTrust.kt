package com.tiagotv.androidtv

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.util.Log
import java.io.InputStream
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Android older than 7.1.1 does not know Let's Encrypt's roots (ISRG Root
 * X1 and X2), and since 2024 its certificates no longer chain to the old
 * root those systems do have: every https request to a host with one
 * fails there (the posters from image.tmdb.org, a provider behind such a
 * certificate). On those systems the app's own connections (ProviderProxy
 * and the player's data source, both HttpsURLConnection) trust the
 * system's store plus those two roots (res/raw). Newer systems are left
 * as they are. Host names are verified as always.
 */
object LegacyTrust {
    private const val TAG = "TiagoTV"

    /** Android 7.1.1 (API 25) ships ISRG Root X1. */
    fun needed(sdk: Int): Boolean = sdk < 25

    /** Never fatal: without it the app runs as before, minus those hosts. */
    fun install(context: Context) {
        if (!needed(Build.VERSION.SDK_INT)) {
            return
        }
        try {
            val roots = listOf(R.raw.isrg_root_x1, R.raw.isrg_root_x2).map { id ->
                context.resources.openRawResource(id).use(::certificate)
            }
            val ssl = SSLContext.getInstance("TLS")
            ssl.init(null, arrayOf(combined(managerFor(null), roots)), null)
            HttpsURLConnection.setDefaultSSLSocketFactory(ssl.socketFactory)
        } catch (error: Exception) {
            Log.w(TAG, "The extra roots were not installed: ${error.javaClass.simpleName}")
        }
    }

    fun certificate(pem: InputStream): X509Certificate =
        CertificateFactory.getInstance("X.509").generateCertificate(pem) as X509Certificate

    /** Trusts what `system` trusts, and the chains that end in one of `roots`. */
    fun combined(system: X509TrustManager, roots: List<X509Certificate>): X509TrustManager {
        val store = KeyStore.getInstance(KeyStore.getDefaultType())
        store.load(null, null)
        roots.forEachIndexed { index, root -> store.setCertificateEntry("root$index", root) }
        return Combined(system, managerFor(store))
    }

    /** The platform's trust manager over `store` (null: the system's store). */
    fun managerFor(store: KeyStore?): X509TrustManager {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(store)
        return factory.trustManagers.first { it is X509TrustManager } as X509TrustManager
    }

    /** Both checks are the platform's own managers; this only asks the second when the first refuses. */
    @SuppressLint("CustomX509TrustManager")
    private class Combined(
        private val system: X509TrustManager,
        private val extra: X509TrustManager,
    ) : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) =
            system.checkClientTrusted(chain, authType)

        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            try {
                system.checkServerTrusted(chain, authType)
            } catch (refused: CertificateException) {
                try {
                    extra.checkServerTrusted(chain, authType)
                } catch (alsoRefused: CertificateException) {
                    throw refused
                }
            }
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers + extra.acceptedIssuers
    }
}
