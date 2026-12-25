# API Reference

## `LNReaderKit`

Main entry point (`com.lnreader.kit.LNReaderKit`).

- `val config: LNReaderConfig`
- `suspend fun fetchPlugins(repoUrl: String = LNReaderConfig.DEFAULT_REPO_URL): List<PluginMetadata>`
- `suspend fun loadPlugin(metadata: PluginMetadata): LNReaderPlugin`
- `suspend fun loadPluginFromScript(script: String, pluginIdHint: String? = null): LNReaderPlugin`
- `fun clearCache()`

## `LNReaderConfig`

- `okHttpClient: OkHttpClient` (defaults to 30s connect/read/write timeouts with redirect following)
- `userAgent: String` (defaults to Android Mobile Chrome User-Agent)
- `cacheDir: File?` (optional disk cache directory for `.js` bundles)
- `storage: PluginStorage` (defaults to `InMemoryPluginStorage`)
- `jsTimeoutMs: Long` (defaults to `30_000L`)

## `QuickJsLNReaderPlugin`

Implements `LNReaderPlugin` using `QuickJs.create(dispatcher)`. See [09. LNReaderPlugin API](09-LNReaderPlugin-API) for all properties and `suspend` methods.

## `PluginRepository`

`com.lnreader.kit.network.PluginRepository`:
- `suspend fun fetchPlugins(repoUrl: String): List<PluginMetadata>`
- `suspend fun fetchPluginScript(metadata: PluginMetadata): String`
- `fun clearCache()`

## Exceptions

- `LNReaderException` (base sealed class)
  - `RepositoryFetchException` — manifest download or JSON parse failure
  - `PluginLoadException` — `.js` download or QuickJS initialization failure
  - `PluginExecutionException` — runtime JS error, rejected Promise, or timeout
