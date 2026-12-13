package com.tiagotv.androidtv

import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.X509TrustManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The fixtures (src/test/resources/trust) are test-only roots, valid for a
 * century, each with a leaf it signed: `system` stands in for the device's
 * store, `extra` for the roots the app adds, `unknown` for neither.
 */
class LegacyTrustTest {
    private fun fixture(name: String): X509Certificate =
        javaClass.getResourceAsStream("/trust/$name.pem")!!.use(LegacyTrust::certificate)

    private fun bundled(name: String): X509Certificate =
        File("src/main/res/raw/$name.pem").inputStream().use(LegacyTrust::certificate)

    private fun sha256(certificate: X509Certificate): String =
        MessageDigest.getInstance("SHA-256").digest(certificate.encoded).joinToString("") { "%02X".format(it) }

    private fun systemOnly(): X509TrustManager {
        val store = KeyStore.getInstance(KeyStore.getDefaultType())
        store.load(null, null)
        store.setCertificateEntry("system", fixture("system-root"))
        return LegacyTrust.managerFor(store)
    }

    private fun trusts(manager: X509TrustManager, leaf: String): Boolean =
        try {
            manager.checkServerTrusted(arrayOf(fixture(leaf)), "ECDHE_ECDSA")
            true
        } catch (refused: CertificateException) {
            false
        }

    @Test
    fun `only systems older than Android 7_1_1 need the extra roots`() {
        assertTrue(LegacyTrust.needed(23))
        assertTrue(LegacyTrust.needed(24))
        assertFalse(LegacyTrust.needed(25))
        assertFalse(LegacyTrust.needed(34))
    }

    @Test
    fun `the system's store alone refuses a chain to an added root`() {
        assertTrue(trusts(systemOnly(), "system-leaf"))
        assertFalse(trusts(systemOnly(), "extra-leaf"))
    }

    @Test
    fun `with the added roots both chains are trusted`() {
        val combined = LegacyTrust.combined(systemOnly(), listOf(fixture("extra-root")))
        assertTrue(trusts(combined, "system-leaf"))
        assertTrue(trusts(combined, "extra-leaf"))
        assertEquals(2, combined.acceptedIssuers.size)
    }

    @Test
    fun `a chain to neither is still refused, with the system's own error`() {
        val combined = LegacyTrust.combined(systemOnly(), listOf(fixture("extra-root")))
        assertThrows(CertificateException::class.java) {
            combined.checkServerTrusted(arrayOf(fixture("unknown-leaf")), "ECDHE_ECDSA")
        }
    }

    @Test
    fun `the bundled roots are Let's Encrypt's, by fingerprint`() {
        assertEquals(
            "96BCEC06264976F37460779ACF28C5A7CFE8A3C0AAE11A8FFCEE05C0BDDF08C6",
            sha256(bundled("isrg_root_x1")),
        )
        assertEquals(
            "69729B8E15A86EFC177A57AFB7171DFC64ADD28C2FCA8CF1507E34453CCB1470",
            sha256(bundled("isrg_root_x2")),
        )
        assertEquals("CN=ISRG Root X1,O=Internet Security Research Group,C=US", bundled("isrg_root_x1").subjectX500Principal.name)
    }
}
