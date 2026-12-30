package com.lnreader.kit.network

import android.net.http.X509TrustManagerExtensions
import okhttp3.OkHttpClient
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Adds official Let's Encrypt Generation Y cross-signed intermediates
 * (`ISRG Root YE` by `ISRG Root X2`, `ISRG Root YR` by `ISRG Root X1`, and
 * `ISRG Root X2` by `ISRG Root X1`) as fallback intermediate certificates during
 * TLS validation.
 *
 * All certificates are still strictly validated (signatures, validity dates, EKU,
 * and hostname verification) against the platform's system trust anchors.
 */
object LetsEncryptTlsSupport {
    private val BUNDLED_INTERMEDIATES = listOf(
        "certs/root-ye-by-x2.pem",
        "certs/root-yr-by-x1.pem",
        "certs/root-x2-by-x1.pem",
    )

    fun loadBundledIntermediates(): List<X509Certificate> {
        val cf = CertificateFactory.getInstance("X.509")
        val classLoader = LetsEncryptTlsSupport::class.java.classLoader ?: return emptyList()
        return BUNDLED_INTERMEDIATES.mapNotNull { path ->
            classLoader.getResourceAsStream(path)?.use { stream ->
                cf.generateCertificate(stream) as? X509Certificate
            }
        }
    }

    fun systemTrustManager(): X509TrustManager {
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        tmf.init(null as KeyStore?)
        return tmf.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
            ?: throw IllegalStateException("No default X509TrustManager found")
    }

    fun createSslSocketFactoryAndTrustManager(
        delegate: X509TrustManager = systemTrustManager(),
        intermediates: List<X509Certificate> = loadBundledIntermediates(),
    ): Pair<SSLSocketFactory, X509TrustManager> {
        val trustManager = IntermediateCompletingTrustManager(delegate, intermediates)
        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(null, arrayOf(trustManager), null)
        return sslContext.socketFactory to trustManager
    }

    fun OkHttpClient.Builder.withLetsEncryptGenYSupport(): OkHttpClient.Builder {
        val (factory, trustManager) = createSslSocketFactoryAndTrustManager()
        return sslSocketFactory(factory, trustManager)
    }

    internal class IntermediateCompletingTrustManager(
        private val delegate: X509TrustManager,
        private val intermediates: List<X509Certificate>,
    ) : X509TrustManager {

        private val delegateExtensions: X509TrustManagerExtensions? by lazy {
            try {
                X509TrustManagerExtensions(delegate)
            } catch (_: Throwable) {
                null
            }
        }

        private val combinedAcceptedIssuers: Array<X509Certificate> by lazy {
            val base = delegate.acceptedIssuers.toList()
            val merged = LinkedHashSet<X509Certificate>(base)
            // Only expose bundled intermediates whose issuer verifies against an accepted issuer.
            var added: Boolean
            do {
                added = false
                for (cert in intermediates) {
                    if (!merged.contains(cert) &&
                        merged.any { parent ->
                            parent.subjectX500Principal == cert.issuerX500Principal &&
                                verifiesSignature(cert, parent)
                        }
                    ) {
                        merged.add(cert)
                        added = true
                    }
                }
            } while (added)
            merged.toTypedArray()
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = combinedAcceptedIssuers.clone()

        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
            delegate.checkClientTrusted(chain, authType)
        }

        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            try {
                delegate.checkServerTrusted(chain, authType)
            } catch (original: CertificateException) {
                val augmented = completeChain(chain)
                if (augmented === chain) throw original
                delegate.checkServerTrusted(augmented, authType)
            }
        }

        /**
         * Reflection target used by Android's `android.net.http.X509TrustManagerExtensions`
         * inside OkHttp's `AndroidCertificateChainCleaner`.
         */
        @Suppress("unused")
        @Throws(CertificateException::class)
        fun checkServerTrusted(
            chain: Array<X509Certificate>,
            authType: String,
            host: String,
        ): List<X509Certificate> {
            val ext = delegateExtensions
                ?: run {
                    checkServerTrusted(chain, authType)
                    return completeChain(chain).toList()
                }
            return try {
                ext.checkServerTrusted(chain, authType, host)
            } catch (original: CertificateException) {
                val augmented = completeChain(chain)
                if (augmented === chain) throw original
                ext.checkServerTrusted(augmented, authType, host)
            }
        }

        internal fun completeChain(chain: Array<X509Certificate>): Array<X509Certificate> {
            if (chain.isEmpty() || intermediates.isEmpty()) return chain

            val result = chain.toMutableList()
            val visited = result.mapTo(HashSet()) { it }
            var current = result.last()

            // Follow missing parent intermediates in strict leaf -> root order.
            while (current.subjectX500Principal != current.issuerX500Principal) {
                val parent = intermediates.firstOrNull { candidate ->
                    !visited.contains(candidate) &&
                        candidate.subjectX500Principal == current.issuerX500Principal &&
                        verifiesSignature(current, candidate)
                } ?: break

                result.add(parent)
                visited.add(parent)
                current = parent
            }

            return if (result.size == chain.size) chain else result.toTypedArray()
        }

        private fun verifiesSignature(child: X509Certificate, parent: X509Certificate): Boolean {
            return try {
                child.verify(parent.publicKey)
                true
            } catch (_: Exception) {
                false
            }
        }
    }
}
