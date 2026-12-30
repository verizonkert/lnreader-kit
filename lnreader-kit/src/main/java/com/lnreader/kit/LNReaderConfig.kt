package com.lnreader.kit

import com.lnreader.kit.network.LetsEncryptTlsSupport.withLetsEncryptGenYSupport
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Optional handler for `fetchViaWebview(url, options)` calls from LNReader plugins.
 */
data class WebviewFetchOptions(
    val waitForSelector: String? = null,
    val timeoutMs: Long? = null,
    val settleMs: Long? = null,
    val userAgent: String? = null,
)

data class WebviewFetchResult(
    val ok: Boolean,
    val url: String = "",
    val html: String = "",
    val title: String = "",
)

fun interface WebviewFetchHandler {
    suspend fun fetchViaWebview(
        url: String,
        site: String,
        options: WebviewFetchOptions,
    ): WebviewFetchResult
}

/**
 * Optional handler invoked when `fetchApi` / `fetchText` encounters a site check (Cloudflare/Captcha).
 * Return `true` if the user passed the check (and cookies were synced into `okHttpClient`).
 */
fun interface ChallengeHandler {
    suspend fun verifyChallenge(
        url: String,
        userAgent: String?,
    ): Boolean
}

/**
 * Configuration for [LNReaderKit].
 */
data class LNReaderConfig(
    val okHttpClient: OkHttpClient = defaultOkHttpClient(),
    val userAgent: String = DEFAULT_USER_AGENT,
    val cacheDir: File? = null,
    val storage: PluginStorage = InMemoryPluginStorage(),
    val jsTimeoutMs: Long = 30_000L,
    val webviewFetchHandler: WebviewFetchHandler? = null,
    val challengeHandler: ChallengeHandler? = null,
) {
    companion object {
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

        const val DEFAULT_REPO_URL =
            "https://raw.githubusercontent.com/LNReader/lnreader-plugins/plugins/v3.0.0/.dist/plugins.min.json"

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .withLetsEncryptGenYSupport()
            .build()
    }
}

sealed class LNReaderException(message: String, cause: Throwable? = null) : Exception(message, cause)

class RepositoryFetchException(message: String, cause: Throwable? = null) :
    LNReaderException(message, cause)

class PluginLoadException(message: String, cause: Throwable? = null) :
    LNReaderException(message, cause)

class PluginExecutionException(message: String, cause: Throwable? = null) :
    LNReaderException(message, cause)
