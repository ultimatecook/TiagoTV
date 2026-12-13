package com.tiagotv.androidtv

import java.util.concurrent.ConcurrentHashMap

/**
 * Which User-Agent each provider is asked with.
 *
 * The app has two honest names: the page's (the WebView's, as the LG app
 * sends its browser's) and the device's own (what Android's HTTP stack
 * sends by default, `http.agent`). Some panels sit behind a firewall
 * that refuses one of them with a status of its own (a 512, a 403), so a
 * refused request is asked again with the other (ProviderProxy), and the
 * one a host accepted is kept for its next requests and for its streams
 * (PlayerHost), which panels check against the same list.
 */
class ProviderIdentity(private val page: String, device: String?) {
    private val device: String? = device?.trim()?.takeIf { it.isNotEmpty() && it != page }
    private val accepted = ConcurrentHashMap<String, String>()
    private val refusedUntil = ConcurrentHashMap<String, Long>()

    /** The name to ask this host with: the one it accepted, else the page's. */
    fun userAgent(host: String?): String = accepted[key(host)] ?: page

    /**
     * The other name to try after [userAgent] was refused: none when there
     * is only one, or while the host refuses both (a panel that is down
     * is not asked twice for everything).
     */
    fun alternative(host: String?, userAgent: String, nowMs: Long): String? = when {
        device == null -> null
        (refusedUntil[key(host)] ?: 0L) > nowMs -> null
        userAgent == device -> page
        else -> device
    }

    fun accept(host: String?, userAgent: String) {
        accepted[key(host)] = userAgent
        refusedUntil.remove(key(host))
    }

    fun refuseBoth(host: String?, nowMs: Long) {
        refusedUntil[key(host)] = nowMs + RETRY_PAUSE_MS
    }

    private fun key(host: String?): String = host.orEmpty().lowercase()

    companion object {
        const val RETRY_PAUSE_MS = 60_000L

        /**
         * A refusal that may be about who asks: not the account (401), not
         * a missing file (404), not the one connection being in use
         * (458, the panels' own).
         */
        fun refused(status: Int): Boolean = status >= 400 && status != 401 && status != 404 && status != 458
    }
}
