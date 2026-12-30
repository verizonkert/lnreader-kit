package com.lnreader.kit

import com.lnreader.kit.network.LetsEncryptTlsSupport
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.cert.CertificateException
import javax.net.ssl.X509TrustManager

class LetsEncryptTlsSupportTest {

    @Test
    fun `loads all 3 bundled official Let's Encrypt Gen-Y intermediate PEMs`() {
        val certs = LetsEncryptTlsSupport.loadBundledIntermediates()
        assertEquals(3, certs.size)
        val subjects = certs.map { it.subjectX500Principal.name }
        assertTrue(subjects.any { it.contains("Root YE") })
        assertTrue(subjects.any { it.contains("Root YR") })
        assertTrue(subjects.any { it.contains("ISRG Root X2") })
    }

    @Test
    fun `completes missing intermediate chain while still rejecting self-signed untrusted certs`() {
        val rootCa = HeldCertificate.Builder()
            .certificateAuthority(2)
            .commonName("Test Trusted Root")
            .build()
        val intermediateCa = HeldCertificate.Builder()
            .certificateAuthority(1)
            .signedBy(rootCa)
            .commonName("Test Intermediate")
            .build()
        val leaf = HeldCertificate.Builder()
            .signedBy(intermediateCa)
            .commonName("example.test")
            .addSubjectAlternativeName("localhost")
            .build()

        val rootOnlyHandshake = HandshakeCertificates.Builder()
            .addTrustedCertificate(rootCa.certificate)
            .build()

        val (_, trustManager) = LetsEncryptTlsSupport.createSslSocketFactoryAndTrustManager(
            delegate = rootOnlyHandshake.trustManager,
            intermediates = listOf(intermediateCa.certificate),
        )

        // Server sends ONLY the leaf cert (missing intermediateCa) -> completed & verified!
        trustManager.checkServerTrusted(arrayOf(leaf.certificate), "RSA")

        // Self-signed untrusted cert must still fail
        val selfSigned = HeldCertificate.Builder().commonName("evil.test").build()
        var rejected = false
        try {
            trustManager.checkServerTrusted(arrayOf(selfSigned.certificate), "RSA")
        } catch (_: CertificateException) {
            rejected = true
        }
        assertTrue("Self-signed untrusted certificate must be rejected", rejected)
    }

    @Test
    fun `defaultOkHttpClient completes missing intermediate over real TLS MockWebServer`() {
        val server = MockWebServer()
        server.start()
        val hostName = server.hostName

        val rootCa = HeldCertificate.Builder()
            .certificateAuthority(2)
            .commonName("Test Root")
            .build()
        val intermediateCa = HeldCertificate.Builder()
            .certificateAuthority(1)
            .signedBy(rootCa)
            .commonName("Missing Intermediate")
            .build()
        val leaf = HeldCertificate.Builder()
            .signedBy(intermediateCa)
            .addSubjectAlternativeName(hostName)
            .addSubjectAlternativeName("localhost")
            .build()

        val clientCertificates = HandshakeCertificates.Builder()
            .addTrustedCertificate(rootCa.certificate)
            .build()

        val (factory, tm) = LetsEncryptTlsSupport.createSslSocketFactoryAndTrustManager(
            delegate = clientCertificates.trustManager,
            intermediates = listOf(intermediateCa.certificate),
        )

        // Server intentionally sends only leaf (omitting intermediateCa)
        val serverCerts = HandshakeCertificates.Builder()
            .heldCertificate(leaf)
            .build()
        server.useHttps(serverCerts.sslSocketFactory(), false)
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))

        try {
            val client = LNReaderConfig.defaultOkHttpClient().newBuilder()
                .sslSocketFactory(factory, tm)
                .build()
            client.newCall(okhttp3.Request.Builder().url(server.url("/")).build()).execute().use { resp ->
                assertEquals(200, resp.code)
                assertEquals("ok", resp.body?.string())
            }
        } finally {
            server.shutdown()
        }
    }
}
