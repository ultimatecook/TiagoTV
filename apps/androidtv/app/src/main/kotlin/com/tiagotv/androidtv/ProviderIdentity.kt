package com.tiagotv.androidtv

import java.util.concurrent.ConcurrentHashMap

/**
 * Which User-Agent each provider is asked with.
 *
 * The app has three names, tried in this order: the IPTV player's that
 * TiagoTV's desktop app sends ([PLAYER], the same string as
 * `XTREAM_CLIENT_USER_AGENT` in libs/shared/interfaces), the page's (the
 * WebView's, as the LG app sends its browser's) and the device's own (what
 * Android's HTTP stack sends by default, `http.agent`). Some panels sit
 * behind a firewall that refuses some of them with a status of its own (a
 * 512, a 403): a refused request is asked again with the others
 * (ProviderProxy), and the one a host accepted is kept for its next
 * requests and for its streams (PlayerHost), which panels check against
 * the same list.
 */
class ProviderIdentity(names: List<String?>) {
    private val names: List<String> = names.mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }.distinct()
    private val accepted = ConcurrentHashMap<String, String>()
    private val refusedUntil = ConcurrentHashMap<String, Long>()

    init {
        require(this.names.isNotEmpty()) { "ProviderIdentity needs a name" }
    }

    /** The name to ask this host with: the one it accepted, else the first. */
    fun userAgent(host: String?): String = accepted[key(host)] ?: names.first()

    /**
     * The other names to try, in order, after [userAgent] was refused:
     * none while the host refuses them all (a panel that is down is not
     * asked three times for everything).
     */
    fun alternatives(host: String?, userAgent: String, nowMs: Long): List<String> =
        if ((refusedUntil[key(host)] ?: 0L) > nowMs) emptyList() else names.filter { it != userAgent }

    fun accept(host: String?, userAgent: String) {
        accepted[key(host)] = userAgent
        refusedUntil.remove(key(host))
    }

    fun refuseAll(host: String?, nowMs: Long) {
        refusedUntil[key(host)] = nowMs + RETRY_PAUSE_MS
    }

    private fun key(host: String?): String = host.orEmpty().lowercase()

    companion object {
        const val RETRY_PAUSE_MS = 60_000L

        /** What IPTV panels let in: TiagoTV's desktop app asks with it too. */
        const val PLAYER = "VLC/3.0.18 LibVLC/3.0.18"

        /**
         * A refusal that may be about who asks: not the account (401), not
         * a missing file (404), not the one connection being in use
         * (458, the panels' own).
         */
        fun refused(status: Int): Boolean = status >= 400 && status != 401 && status != 404 && status != 458
    }
}
