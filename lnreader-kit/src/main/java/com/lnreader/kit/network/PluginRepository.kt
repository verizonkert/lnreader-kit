package com.lnreader.kit.network

import com.lnreader.kit.LNReaderConfig
import com.lnreader.kit.PluginLoadException
import com.lnreader.kit.RepositoryFetchException
import com.lnreader.kit.model.PluginMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

/**
 * Fetches plugin manifests (`plugins.min.json`) and compiled JS plugin scripts.
 */
class PluginRepository(
    private val client: OkHttpClient,
    private val cacheDir: File? = null,
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    /**
     * Fetches and parses the plugin index from [repoUrl].
     */
    suspend fun fetchPlugins(
        repoUrl: String = LNReaderConfig.DEFAULT_REPO_URL,
    ): List<PluginMetadata> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(repoUrl)
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw RepositoryFetchException(
                        "Failed to fetch plugins manifest ($repoUrl): HTTP ${response.code}"
                    )
                }
                val body = response.body?.string()
                    ?: throw RepositoryFetchException("Empty response body from $repoUrl")
                json.decodeFromString<List<PluginMetadata>>(body)
            }
        } catch (e: RepositoryFetchException) {
            throw e
        } catch (e: Exception) {
            throw RepositoryFetchException("Error fetching plugins from $repoUrl: ${e.message}", e)
        }
    }

    /**
     * Downloads (or reads from disk cache) the compiled JS bundle for [metadata].
     */
    suspend fun fetchPluginScript(metadata: PluginMetadata): String = withContext(Dispatchers.IO) {
        val cachedFile = cacheFileFor(metadata)
        if (cachedFile != null && cachedFile.exists() && cachedFile.length() > 0L) {
            return@withContext cachedFile.readText(Charsets.UTF_8)
        }

        try {
            val request = Request.Builder()
                .url(metadata.url)
                .get()
                .build()
            val script = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw PluginLoadException(
                        "Failed to download plugin '${metadata.id}' from ${metadata.url}: HTTP ${response.code}"
                    )
                }
                response.body?.string()
                    ?: throw PluginLoadException("Empty script body for plugin '${metadata.id}'")
            }
            if (cachedFile != null) {
                cachedFile.parentFile?.mkdirs()
                cachedFile.writeText(script, Charsets.UTF_8)
            }
            script
        } catch (e: PluginLoadException) {
            throw e
        } catch (e: Exception) {
            throw PluginLoadException("Error downloading plugin '${metadata.id}': ${e.message}", e)
        }
    }

    /**
     * Clears any cached JS plugin scripts from [cacheDir].
     */
    fun clearCache() {
        cacheDir?.listFiles()?.forEach { file ->
            if (file.extension == "js") {
                file.delete()
            }
        }
    }

    private fun cacheFileFor(metadata: PluginMetadata): File? {
        val dir = cacheDir ?: return null
        val safeId = metadata.id.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val safeVersion = metadata.version.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File(dir, "${safeId}_${safeVersion}.js")
    }
}
