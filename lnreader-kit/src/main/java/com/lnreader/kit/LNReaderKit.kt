package com.lnreader.kit

import com.lnreader.kit.model.PluginMetadata
import com.lnreader.kit.model.PluginUpdate
import com.lnreader.kit.model.PluginUpdateMetadata
import com.lnreader.kit.network.HttpBridge
import com.lnreader.kit.network.PluginRepository
import com.lnreader.kit.runtime.QuickJsLNReaderPlugin
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Result of updating a single plugin in a batch operation.
 */
sealed interface PluginUpdateResult {
    val metadata: PluginMetadata

    data class Success(
        override val metadata: PluginMetadata,
        val plugin: LNReaderPlugin,
    ) : PluginUpdateResult

    data class Failure(
        override val metadata: PluginMetadata,
        val error: Throwable,
    ) : PluginUpdateResult
}

/**
 * Main entry point for `lnreader-kit`.
 *
 * Fetches plugin catalogs from an LNReader repository (`plugins.min.json`) and
 * instantiates compiled JS plugins into [LNReaderPlugin] instances.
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
        forceRefresh: Boolean = false,
    ): List<PluginMetadata> = repository.fetchPlugins(repoUrl, forceRefresh)

    /**
     * Fetches and merges available plugins from multiple [repoUrls], keeping the highest version per `id`.
     */
    suspend fun fetchPlugins(
        repoUrls: List<String>,
        forceRefresh: Boolean = false,
    ): List<PluginMetadata> = repository.fetchPlugins(repoUrls, forceRefresh)

    /**
     * Downloads (or loads from cache) and initializes the plugin described by [metadata].
     */
    suspend fun loadPlugin(
        metadata: PluginMetadata,
        onProgress: ((bytesRead: Long, totalBytes: Long?) -> Unit)? = null,
    ): LNReaderPlugin {
        val script = repository.fetchPluginScript(metadata, onProgress)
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
        forceRefresh: Boolean = false,
    ): List<PluginUpdate> = repository.checkForUpdates(installed, repoUrl, forceRefresh)

    /**
     * Checks [repoUrl] for available updates to [installedVersions] (`pluginId -> version`).
     */
    suspend fun checkForUpdates(
        installedVersions: Map<String, String>,
        repoUrl: String = LNReaderConfig.DEFAULT_REPO_URL,
        forceRefresh: Boolean = false,
    ): List<PluginUpdate> = repository.checkForUpdates(installedVersions, repoUrl, forceRefresh)

    /**
     * Checks multiple [repoUrls] for available updates, picking the highest version per `id`.
     */
    suspend fun checkForUpdates(
        repoUrls: List<String>,
        installed: List<PluginMetadata>,
        forceRefresh: Boolean = false,
    ): List<PluginUpdate> = repository.checkForUpdates(
        installedVersions = installed.associate { it.id to it.version },
        repoUrls = repoUrls,
        forceRefresh = forceRefresh,
    )

    /**
     * Checks multiple [repoUrls] for available updates to [installedVersions] (`pluginId -> version`).
     */
    suspend fun checkForUpdates(
        repoUrls: List<String>,
        installedVersions: Map<String, String>,
        forceRefresh: Boolean = false,
    ): List<PluginUpdate> = repository.checkForUpdates(installedVersions, repoUrls, forceRefresh)

    /**
     * Fetches pre-download `Content-Length`, `Last-Modified`, and `ETag` via HTTP `HEAD`.
     */
    suspend fun fetchUpdateMetadata(update: PluginUpdate): PluginUpdateMetadata =
        repository.fetchUpdateMetadata(update.latestMetadata)

    /**
     * Updates a plugin by downloading [metadata], retaining up to [keepPreviousVersions]
     * older cached `.js` versions for rollback (only pruning after the new script succeeds),
     * and returning a newly initialized [LNReaderPlugin].
     *
     * If the new script fails to load or initialize, the corrupt new `.js` file is removed
     * and any previous cached version remains untouched.
     *
     * Note: [LNReaderKit] does not retain [LNReaderPlugin] instances; callers holding an
     * older instance for this plugin should call `oldPlugin.close()` after swapping.
     */
    suspend fun updatePlugin(
        metadata: PluginMetadata,
        keepPreviousVersions: Int = 1,
        onProgress: ((bytesRead: Long, totalBytes: Long?) -> Unit)? = null,
    ): LNReaderPlugin {
        val plugin = try {
            loadPlugin(metadata, onProgress)
        } catch (t: Throwable) {
            repository.removeCachedVersion(metadata.id, metadata.version)
            throw t
        }
        repository.removeCachedPlugin(
            pluginId = metadata.id,
            keepVersion = metadata.version,
            keepPreviousCount = keepPreviousVersions,
        )
        return plugin
    }

    /**
     * Applies a batch of [updates] with up to [concurrency] parallel updates, returning
     * per-plugin [PluginUpdateResult.Success] or [PluginUpdateResult.Failure].
     */
    suspend fun updatePlugins(
        updates: List<PluginUpdate>,
        keepPreviousVersions: Int = 1,
        concurrency: Int = 4,
        onProgress: ((metadata: PluginMetadata, bytesRead: Long, totalBytes: Long?) -> Unit)? = null,
    ): List<PluginUpdateResult> = coroutineScope {
        val semaphore = Semaphore(concurrency.coerceAtLeast(1))
        updates.map { update ->
            async {
                semaphore.withPermit {
                    try {
                        val plugin = updatePlugin(update.latestMetadata, keepPreviousVersions) { read, total ->
                            onProgress?.invoke(update.latestMetadata, read, total)
                        }
                        PluginUpdateResult.Success(update.latestMetadata, plugin)
                    } catch (t: Throwable) {
                        PluginUpdateResult.Failure(update.latestMetadata, t)
                    }
                }
            }
        }.awaitAll()
    }

    /**
     * Checks [repoUrl] for updates to [installed] plugins and applies available updates.
     * Set [includeBreaking] to `false` to skip major version upgrades (`isBreakingChange == true`).
     */
    suspend fun updateAll(
        installed: List<PluginMetadata>,
        repoUrl: String = LNReaderConfig.DEFAULT_REPO_URL,
        includeBreaking: Boolean = true,
        keepPreviousVersions: Int = 1,
        forceRefresh: Boolean = false,
        concurrency: Int = 4,
        onProgress: ((metadata: PluginMetadata, bytesRead: Long, totalBytes: Long?) -> Unit)? = null,
    ): List<PluginUpdateResult> = updateAll(
        installed = installed,
        repoUrls = listOf(repoUrl),
        includeBreaking = includeBreaking,
        keepPreviousVersions = keepPreviousVersions,
        forceRefresh = forceRefresh,
        concurrency = concurrency,
        onProgress = onProgress,
    )

    /**
     * Checks multiple [repoUrls] for updates to [installed] plugins, picking the highest
     * version per `id`, and applies available updates.
     * Set [includeBreaking] to `false` to skip major version upgrades (`isBreakingChange == true`).
     */
    suspend fun updateAll(
        installed: List<PluginMetadata>,
        repoUrls: List<String>,
        includeBreaking: Boolean = true,
        keepPreviousVersions: Int = 1,
        forceRefresh: Boolean = false,
        concurrency: Int = 4,
        onProgress: ((metadata: PluginMetadata, bytesRead: Long, totalBytes: Long?) -> Unit)? = null,
    ): List<PluginUpdateResult> {
        val updates = checkForUpdates(repoUrls, installed, forceRefresh).let { list ->
            if (includeBreaking) list else list.filterNot { it.isBreakingChange }
        }
        return updatePlugins(updates, keepPreviousVersions, concurrency, onProgress)
    }

    /**
     * Lists all cached plugins on disk as `pluginId -> versions` (each sorted newest-first).
     */
    fun listCachedPlugins(): Map<String, List<String>> =
        repository.listCachedPlugins()

    /**
     * Returns `true` if [pluginId] has at least one previous cached version available for rollback.
     */
    fun canRollback(pluginId: String): Boolean =
        repository.getCachedVersions(pluginId).size >= 2

    /**
     * Returns cached versions for [pluginId], sorted newest-first.
     */
    fun getCachedVersions(pluginId: String): List<String> =
        repository.getCachedVersions(pluginId)

    /**
     * Rolls back [pluginId] under its per-plugin lock to [targetVersion], or to the previous
     * cached version when [targetVersion] is `null`. When [removeCurrent] is `true` and
     * [targetVersion] is `null`, the newest cached version is removed from disk.
     * Returns `null` if no suitable cached version exists.
     */
    suspend fun rollbackPlugin(
        pluginId: String,
        targetVersion: String? = null,
        removeCurrent: Boolean = true,
    ): LNReaderPlugin? = repository.withPluginLock(pluginId) {
        val versions = repository.getCachedVersions(pluginId)
        val versionToLoad = if (targetVersion != null) {
            if (targetVersion !in versions) return@withPluginLock null
            targetVersion
        } else {
            if (versions.size < 2) return@withPluginLock null
            versions[1]
        }
        val script = repository.readCachedScript(pluginId, versionToLoad)
            ?: return@withPluginLock null
        val plugin = loadPluginFromScript(script = script, pluginIdHint = pluginId)
        if (targetVersion == null && removeCurrent) {
            repository.removeCachedVersion(pluginId, versions[0])
        }
        plugin
    }

    /**
     * Removes any cached `.js` files for [pluginId].
     */
    fun removeCachedPlugin(pluginId: String) {
        repository.removeCachedPlugin(pluginId)
    }

    /**
     * Clears cached repository manifests (`ETag` / `Last-Modified`).
     */
    fun clearRepositoryCache() {
        repository.clearRepositoryCache()
    }

    /**
     * Clears cached plugin scripts if `cacheDir` was configured.
     */
    fun clearCache() {
        repository.clearCache()
    }
}
