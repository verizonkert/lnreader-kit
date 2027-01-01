package com.lnreader.kit

import com.lnreader.kit.model.PluginMetadata
import com.lnreader.kit.model.PluginUpdate
import com.lnreader.kit.network.HttpBridge
import com.lnreader.kit.network.PluginRepository
import com.lnreader.kit.runtime.QuickJsLNReaderPlugin

/**
 * Main entry point for `lnreader-kit`.
 *
 * Fetches plugin catalogs from an LNReader repository (`plugins.min.json`) and
 * instantiates compiled JS plugins into [LNReaderPlugin] instances.
 *
 * Example:
 * ```kotlin
 * val kit = LNReaderKit()
 * val catalog = kit.fetchPlugins()
 * val plugin = kit.loadPlugin(catalog.first { it.id == "allnovel" })
 * val novels = plugin.popularNovels(pageNo = 1)
 * ```
 */
class LNReaderKit(
    val config: LNReaderConfig = LNReaderConfig(),
) {
    private val repository = PluginRepository(
        client = config.okHttpClient,
        cacheDir = config.cacheDir,
    )

    private val httpBridge = HttpBridge(
        client = config.okHttpClient,
        defaultUserAgent = config.userAgent,
        challengeHandler = config.challengeHandler,
    )

    /**
     * Fetches the list of available plugins from [repoUrl].
     */
    suspend fun fetchPlugins(
        repoUrl: String = LNReaderConfig.DEFAULT_REPO_URL,
    ): List<PluginMetadata> = repository.fetchPlugins(repoUrl)

    /**
     * Downloads (or loads from cache) and initializes the plugin described by [metadata].
     */
    suspend fun loadPlugin(metadata: PluginMetadata): LNReaderPlugin {
        val script = repository.fetchPluginScript(metadata)
        return loadPluginFromScript(script = script, pluginIdHint = metadata.id)
    }

    /**
     * Instantiates an [LNReaderPlugin] directly from a compiled CommonJS plugin script string.
     */
    suspend fun loadPluginFromScript(
        script: String,
        pluginIdHint: String? = null,
    ): LNReaderPlugin = QuickJsLNReaderPlugin.create(
        script = script,
        pluginIdHint = pluginIdHint,
        httpBridge = httpBridge,
        storage = config.storage,
        timeoutMs = config.jsTimeoutMs,
        webviewFetchHandler = config.webviewFetchHandler,
    )

    /**
     * Checks [repoUrl] for available updates to [installed] plugins.
     */
    suspend fun checkForUpdates(
        installed: List<PluginMetadata>,
        repoUrl: String = LNReaderConfig.DEFAULT_REPO_URL,
    ): List<PluginUpdate> = repository.checkForUpdates(installed, repoUrl)

    /**
     * Checks [repoUrl] for available updates to [installedVersions] (`pluginId -> version`).
     */
    suspend fun checkForUpdates(
        installedVersions: Map<String, String>,
        repoUrl: String = LNReaderConfig.DEFAULT_REPO_URL,
    ): List<PluginUpdate> = repository.checkForUpdates(installedVersions, repoUrl)

    /**
     * Updates a plugin by removing older cached `.js` versions, downloading [metadata],
     * and returning a newly initialized [LNReaderPlugin].
     */
    suspend fun updatePlugin(metadata: PluginMetadata): LNReaderPlugin {
        repository.removeCachedPlugin(metadata.id, keepVersion = metadata.version)
        return loadPlugin(metadata)
    }

    /**
     * Removes any cached `.js` files for [pluginId].
     */
    fun removeCachedPlugin(pluginId: String) {
        repository.removeCachedPlugin(pluginId)
    }

    /**
     * Clears cached plugin scripts if `cacheDir` was configured.
     */
    fun clearCache() {
        repository.clearCache()
    }
}
