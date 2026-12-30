package com.lnreader.kit.network

import com.lnreader.kit.ChallengeHandler
import okhttp3.FormBody
import okhttp3.Headers.Companion.toHeaders
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.ByteString.Companion.toByteString
import java.nio.charset.Charset

data class HttpResponseData(
    val status: Int,
    val statusText: String,
    val ok: Boolean,
    val url: String,
    val headers: Map<String, String>,
    val bodyBytes: ByteArray,
) {
    fun text(encoding: String? = null): String {
        val charset = try {
            if (encoding.isNullOrBlank()) Charsets.UTF_8 else Charset.forName(encoding)
        } catch (_: Exception) {
            Charsets.UTF_8
        }
        return String(bodyBytes, charset)
    }

    fun base64(): String = bodyBytes.toByteString().base64()
}

/**
 * Executes HTTP requests on behalf of `@libs/fetch` inside the JS runtime.
 */
class HttpBridge(
    private val client: OkHttpClient,
    val defaultUserAgent: String,
    private val challengeHandler: ChallengeHandler? = null,
) {
    suspend fun executeWithChallengeRetry(
        url: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        bodyString: String? = null,
        formEntries: List<Pair<String, String>>? = null,
        isMultipart: Boolean = false,
    ): HttpResponseData {
        val first = execute(url, method, headers, bodyString, formEntries, isMultipart)
        if (challengeHandler != null && isChallengeResponse(first)) {
            val ua = headers.entries.lastOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
                ?: defaultUserAgent
            val passed = challengeHandler.verifyChallenge(first.url.ifEmpty { url }, ua)
            if (passed) {
                return execute(url, method, headers, bodyString, formEntries, isMultipart)
            }
        }
        return first
    }

    private fun isChallengeResponse(resp: HttpResponseData): Boolean {
        if (resp.status !in listOf(403, 429, 503)) return false
        val body = resp.text()
        return body.contains("cf-browser-verification") ||
            body.contains("Just a moment...") ||
            body.contains("cf_chl_opt")
    }
    fun execute(
        url: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        bodyString: String? = null,
        formEntries: List<Pair<String, String>>? = null,
        isMultipart: Boolean = false,
    ): HttpResponseData {
        val mergedHeaders = linkedMapOf(
            "Connection" to "keep-alive",
            "Accept" to "*/*",
            "Accept-Language" to "*",
            "Sec-Fetch-Mode" to "cors",
            "User-Agent" to defaultUserAgent,
        )
        headers.forEach { (k, v) ->
            mergedHeaders[k] = v
        }

        val upperMethod = method.uppercase()
        val requestBody: RequestBody? = when {
            formEntries != null && isMultipart -> {
                MultipartBody.Builder().setType(MultipartBody.FORM).apply {
                    formEntries.forEach { (k, v) -> addFormDataPart(k, v) }
                }.build()
            }
            formEntries != null -> {
                FormBody.Builder().apply {
                    formEntries.forEach { (k, v) -> add(k, v) }
                }.build()
            }
            bodyString != null -> {
                val contentType = mergedHeaders.entries
                    .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
                    ?.value
                    ?.toMediaTypeOrNull()
                    ?: "text/plain; charset=utf-8".toMediaTypeOrNull()
                bodyString.toRequestBody(contentType)
            }
            upperMethod == "POST" || upperMethod == "PUT" || upperMethod == "PATCH" -> {
                ByteArray(0).toRequestBody(null)
            }
            else -> null
        }

        val request = Request.Builder()
            .url(url)
            .headers(mergedHeaders.toHeaders())
            .method(upperMethod, requestBody)
            .build()

        client.newCall(request).execute().use { response ->
            val bytes = response.body?.bytes() ?: ByteArray(0)
            val respHeaders = linkedMapOf<String, String>()
            for (i in 0 until response.headers.size) {
                respHeaders[response.headers.name(i).lowercase()] = response.headers.value(i)
            }
            return HttpResponseData(
                status = response.code,
                statusText = response.message,
                ok = response.isSuccessful,
                url = response.request.url.toString(),
                headers = respHeaders,
                bodyBytes = bytes,
            )
        }
    }
}
