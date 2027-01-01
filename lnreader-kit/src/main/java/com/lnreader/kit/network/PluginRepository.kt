package com.lnreader.kit.network

import com.lnreader.kit.LNReaderConfig
import com.lnreader.kit.PluginLoadException
import com.lnreader.kit.RepositoryFetchException
import com.lnreader.kit.model.PluginMetadata
import com.lnreader.kit.model.PluginUpdate
import com.lnreader.kit.model.PluginUpdateMetadata
import com.lnreader.kit.model.VersionComparator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Fetches plugin manifests (`plugins.min.json`) with HTTP `ETag` / `Last-Modified`
 * caching and downloads compiled `.js` plugin scripts atomically with per-plugin locking.
 */
class PluginRepository(
    private val client: OkHttpClient,
    private val cacheDir: File? = null,
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val maxScriptSizeBytes: Long = DEFAULT_MAX_SCRIPT_SIZE_BYTES,
    private val maxDownloadRetries: Int = DEFAULT_MAX_DOWNLOAD_RETRIES,
    private val retryDelayMs: Long = DEFAULT_RETRY_DELAY_MS,
) {
    private data class CachedRepo(
        val eTag: String?,
        val lastModified: String?,
        val plugins: List<PluginMetadata>,
    )

    private val repoCache = ConcurrentHashMap<String, CachedRepo>()
    private val pluginLocks = ConcurrentHashMap<String, Mutex>()

    private fun lockFor(pluginId: String): Mutex =
        pluginLocks.getOrPut(pluginId) { Mutex() }

    /**
     * Executes [block] under the per-plugin [Mutex] lock for [pluginId].
     */
    suspend fun <T> withPluginLock(pluginId: String, block: suspend () -> T): T =
        lockFor(pluginId).withLock { block() }

    /**
     * Fetches and parses the plugin index from [repoUrl], using `If-None-Match` /
     * `If-Modified-Since` when cached unless [forceRefresh] is `true`.
     */
    suspend fun fetchPlugins(
        repoUrl: String = LNReaderConfig.DEFAULT_REPO_URL,
        forceRefresh: Boolean = false,
    ): List<PluginMetadata> = withContext(Dispatchers.IO) {
        try {
            val cached = if (forceRefresh) null else repoCache[repoUrl]
            val requestBuilder = Request.Builder().url(repoUrl).get()
            if (forceRefresh) {
                requestBuilder.cacheControl(CacheControl.FORCE_NETWORK)
            } else if (cached != null) {
                cached.eTag?.let { requestBuilder.header("If-None-Match", it) }
                cached.lastModified?.let { requestBuilder.header("If-Modified-Since", it) }
            }

            client.newCall(requestBuilder.build()).execute().use { response ->
                if (response.code == 304 && cached != null) {
                    return@withContext cached.plugins
                }
                if (!response.isSuccessful) {
                    throw RepositoryFetchException(
                        "Failed to fetch plugins manifest ($repoUrl): HTTP ${response.code}"
                    )
                }
                val body = response.body?.string()
                    ?: throw RepositoryFetchException("Empty response body from $repoUrl")
                val plugins = json.decodeFromString<List<PluginMetadata>>(body)
                repoCache[repoUrl] = CachedRepo(
                    eTag = response.header("ETag"),
                    lastModified = response.header("Last-Modified"),
                    plugins = plugins,
                )
                plugins
            }
        } catch (e: RepositoryFetchException) {
            throw e
        } catch (e: Exception) {
            throw RepositoryFetchException("Error fetching plugins from $repoUrl: ${e.message}", e)
        }
    }

    /**
     * Fetches plugins across multiple [repoUrls], keeping the highest version per plugin `id`.
     */
    suspend fun fetchPlugins(
        repoUrls: List<String>,
        forceRefresh: Boolean = false,
    ): List<PluginMetadata> {
        val merged = linkedMapOf<String, PluginMetadata>()
        for (url in repoUrls) {
            val list = fetchPlugins(url, forceRefresh)
            for (item in list) {
                val existing = merged[item.id]
                if (existing == null || VersionComparator.isNewer(item.version, existing.version)) {
                    merged[item.id] = item
                }
            }
        }
        return merged.values.toList()
    }

    /**
     * Downloads (or reads from disk cache) the compiled JS bundle for [metadata]
     * using a per-plugin lock, transient [IOException] retries, and atomic temp-file swap.
     */
    suspend fun fetchPluginScript(
        metadata: PluginMetadata,
        onProgress: ((bytesRead: Long, totalBytes: Long?) -> Unit)? = null,
    ): String = lockFor(metadata.id).withLock {
        val cachedFile = cacheFileFor(metadata)
        val expectedSha256 = metadata.sha256?.trim()?.takeIf { it.isNotEmpty() }
        if (cachedFile != null && cachedFile.exists() && cachedFile.length() > 0L) {
            val cachedScript = withContext(Dispatchers.IO) {
                cachedFile.readText(Charsets.UTF_8)
            }
            if (expectedSha256 == null || sha256Hex(cachedScript).equals(expectedSha256, ignoreCase = true)) {
                val size = cachedFile.length()
                onProgress?.invoke(size, size)
                return@withLock cachedScript
            }
            withContext(Dispatchers.IO) {
                cachedFile.delete()
            }
        }

        var lastError: IOException? = null
        val totalAttempts = maxDownloadRetries.coerceAtLeast(0) + 1
        for (attempt in 1..totalAttempts) {
            try {
                val script = downloadScriptOnce(metadata, onProgress)
                if (expectedSha256 != null) {
                    val actualSha256 = sha256Hex(script)
                    if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
                        throw PluginLoadException(
                            "Checksum mismatch for plugin '${metadata.id}': expected $expectedSha256, got $actualSha256"
                        )
                    }
                }
                if (cachedFile != null) {
                    withContext(Dispatchers.IO) {
                        writeAtomic(cachedFile, script)
                    }
                }
                return@withLock script
            } catch (e: PluginLoadException) {
                throw e
            } catch (e: IOException) {
                lastError = e
                if (attempt < totalAttempts && retryDelayMs > 0L) {
                    delay(retryDelayMs * attempt)
                }
            } catch (e: Exception) {
                throw PluginLoadException("Error downloading plugin '${metadata.id}': ${e.message}", e)
            }
        }
        throw PluginLoadException(
            "Error downloading plugin '${metadata.id}' after $totalAttempts attempts: ${lastError?.message}",
            lastError,
        )
    }

    private suspend fun downloadScriptOnce(
        metadata: PluginMetadata,
        onProgress: ((bytesRead: Long, totalBytes: Long?) -> Unit)?,
    ): String = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(metadata.url).get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw PluginLoadException(
                    "Failed to download plugin '${metadata.id}' from ${metadata.url}: HTTP ${response.code}"
                )
            }
            val body = response.body
                ?: throw PluginLoadException("Empty script body for plugin '${metadata.id}'")
            val totalBytes = body.contentLength().takeIf { it > 0L }
            if (totalBytes != null && totalBytes > maxScriptSizeBytes) {
                throw PluginLoadException(
                    "Plugin '${metadata.id}' exceeds max size limit ($totalBytes > $maxScriptSizeBytes bytes)"
                )
            }
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var bytesRead = 0L
            body.byteStream().use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    bytesRead += read
                    if (bytesRead > maxScriptSizeBytes) {
                        throw PluginLoadException(
                            "Plugin '${metadata.id}' exceeds max size limit ($maxScriptSizeBytes bytes)"
                        )
                    }
                    out.write(buffer, 0, read)
                    onProgress?.invoke(bytesRead, totalBytes)
                }
            }
            out.toString(Charsets.UTF_8.name())
        }
    }

    private fun writeAtomic(cachedFile: File, script: String) {
        cachedFile.parentFile?.mkdirs()
        val tmpFile = File(cachedFile.parentFile, "${cachedFile.name}.tmp")
        tmpFile.writeText(script, Charsets.UTF_8)
        if (cachedFile.exists()) {
            cachedFile.delete()
        }
        if (!tmpFile.renameTo(cachedFile)) {
            cachedFile.writeText(script, Charsets.UTF_8)
            tmpFile.delete()
        }
    }

    /**
     * Fetches `Content-Length`, `Last-Modified`, and `ETag` via HTTP `HEAD` before downloading.
     */
    suspend fun fetchUpdateMetadata(metadata: PluginMetadata): PluginUpdateMetadata =
        withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder().url(metadata.url).head().build()
                client.newCall(request).execute().use { response ->
                    val len = response.header("Content-Length")?.toLongOrNull()
                    PluginUpdateMetadata(
                        contentLengthBytes = len,
                        lastModified = response.header("Last-Modified"),
                        eTag = response.header("ETag"),
                    )
                }
            } catch (_: Exception) {
                PluginUpdateMetadata()
            }
        }

    /**
     * Checks [repoUrl] for plugins whose remote version is newer than [installed].
     */
    suspend fun checkForUpdates(
        installed: List<PluginMetadata>,
        repoUrl: String = LNReaderConfig.DEFAULT_REPO_URL,
        forceRefresh: Boolean = false,
    ): List<PluginUpdate> = checkForUpdates(
        installedVersions = installed.associate { it.id to it.version },
        repoUrls = listOf(repoUrl),
        forceRefresh = forceRefresh,
    )

    /**
     * Checks [repoUrl] for plugins whose remote version is newer than [installedVersions] (`id -> version`).
     */
    suspend fun checkForUpdates(
        installedVersions: Map<String, String>,
        repoUrl: String = LNReaderConfig.DEFAULT_REPO_URL,
        forceRefresh: Boolean = false,
    ): List<PluginUpdate> = checkForUpdates(
        installedVersions = installedVersions,
        repoUrls = listOf(repoUrl),
        forceRefresh = forceRefresh,
    )

    /**
     * Checks multiple [repoUrls] and returns the highest available update per installed plugin `id`.
     */
    suspend fun checkForUpdates(
        installedVersions: Map<String, String>,
        repoUrls: List<String>,
        forceRefresh: Boolean = false,
    ): List<PluginUpdate> {
        if (installedVersions.isEmpty() || repoUrls.isEmpty()) return emptyList()
        val bestUpdates = linkedMapOf<String, PluginUpdate>()
        for (repoUrl in repoUrls) {
            val remotePlugins = fetchPlugins(repoUrl, forceRefresh)
            for (remote in remotePlugins) {
                val currentVersion = installedVersions[remote.id] ?: continue
                if (!VersionComparator.isNewer(remote.version, currentVersion)) continue
                val existing = bestUpdates[remote.id]
                if (existing == null || VersionComparator.isNewer(remote.version, existing.newVersion)) {
                    bestUpdates[remote.id] = PluginUpdate(
                        id = remote.id,
                        currentVersion = currentVersion,
                        newVersion = remote.version,
                        latestMetadata = remote,
                        repoUrl = repoUrl,
                        isBreakingChange = VersionComparator.isMajorUpgrade(remote.version, currentVersion),
                    )
                }
            }
        }
        return bestUpdates.values.toList()
    }

    /**
     * Lists all cached plugins on disk as `pluginId -> versions` (each sorted newest-first).
     */
    fun listCachedPlugins(): Map<String, List<String>> {
        val dir = cacheDir ?: return emptyMap()
        val grouped = linkedMapOf<String, MutableList<String>>()
        dir.listFiles()?.forEach { file ->
            if (file.extension == "js" && file.length() > 0L) {
                val base = file.nameWithoutExtension
                val sep = base.lastIndexOf('_')
                if (sep > 0 && sep < base.length - 1) {
                    val pluginId = base.substring(0, sep)
                    val version = base.substring(sep + 1)
                    grouped.getOrPut(pluginId) { mutableListOf() }.add(version)
                }
            }
        }
        return grouped.mapValues { (_, versions) ->
            versions.sortedWith { a, b -> VersionComparator.compare(b, a) }
        }
    }

    /**
     * Returns cached versions for [pluginId], sorted newest-first.
     */
    fun getCachedVersions(pluginId: String): List<String> {
        val dir = cacheDir ?: return emptyList()
        val safeId = sanitize(pluginId)
        val prefix = "${safeId}_"
        return dir.listFiles()
            ?.asSequence()
            ?.filter { it.extension == "js" && it.name.startsWith(prefix) && it.length() > 0L }
            ?.map { it.name.removePrefix(prefix).removeSuffix(".js") }
            ?.sortedWith { a, b -> VersionComparator.compare(b, a) }
            ?.toList()
            ?: emptyList()
    }

    /**
     * Reads the cached JS script for [pluginId] at [version], or returns `null` if not cached.
     */
    fun readCachedScript(pluginId: String, version: String): String? {
        val dir = cacheDir ?: return null
        val file = File(dir, "${sanitize(pluginId)}_${sanitize(version)}.js")
        if (!file.exists() || file.length() == 0L) return null
        return file.readText(Charsets.UTF_8)
    }

    /**
     * Removes cached `.js` files for [pluginId], optionally keeping [keepVersion]
     * plus up to [keepPreviousCount] most recent previous versions for rollback.
     */
    fun removeCachedPlugin(
        pluginId: String,
        keepVersion: String? = null,
        keepPreviousCount: Int = 0,
    ) {
        val dir = cacheDir ?: return
        val safeId = sanitize(pluginId)
        val prefix = "${safeId}_"

        if (keepVersion == null) {
            dir.listFiles()?.forEach { file ->
                if ((file.extension == "js" || file.extension == "tmp") &&
                    file.name.startsWith(prefix)
                ) {
                    file.delete()
                }
            }
            return
        }

        val previousToKeep = if (keepPreviousCount > 0) {
            getCachedVersions(pluginId)
                .filter { it != sanitize(keepVersion) && it != keepVersion }
                .take(keepPreviousCount)
                .map { "${prefix}${it}.js" }
                .toSet()
        } else {
            emptySet()
        }
        val keepName = "${prefix}${sanitize(keepVersion)}.js"

        dir.listFiles()?.forEach { file ->
            if (!file.name.startsWith(prefix)) return@forEach
            if (file.extension == "tmp") {
                file.delete()
            } else if (file.extension == "js" &&
                file.name != keepName &&
                file.name !in previousToKeep
            ) {
                file.delete()
            }
        }
    }

    /**
     * Removes a single cached version for [pluginId].
     */
    fun removeCachedVersion(pluginId: String, version: String) {
        val dir = cacheDir ?: return
        val file = File(dir, "${sanitize(pluginId)}_${sanitize(version)}.js")
        if (file.exists()) {
            file.delete()
        }
    }

    /**
     * Clears cached repository manifests (`ETag` / `Last-Modified` / plugin listings).
     */
    fun clearRepositoryCache() {
        repoCache.clear()
    }

    /**
     * Clears any cached JS plugin scripts from [cacheDir].
     */
    fun clearCache() {
        cacheDir?.listFiles()?.forEach { file ->
            if (file.extension == "js" || file.extension == "tmp") {
                file.delete()
            }
        }
    }

    private fun sha256Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun sanitize(value: String): String =
        value.replace(Regex("[^a-zA-Z0-9._-]"), "_")

    private fun cacheFileFor(metadata: PluginMetadata): File? {
        val dir = cacheDir ?: return null
        return File(dir, "${sanitize(metadata.id)}_${sanitize(metadata.version)}.js")
    }

    companion object {
        const val DEFAULT_MAX_SCRIPT_SIZE_BYTES = 10L * 1024L * 1024L
        const val DEFAULT_MAX_DOWNLOAD_RETRIES = 2
        const val DEFAULT_RETRY_DELAY_MS = 250L
    }
}
