# 08. Plugin Management & Caching

## Script Caching

Pass `cacheDir` in `LNReaderConfig` to persist downloaded `.js` scripts on disk:

```kotlin
val kit = LNReaderKit(
    LNReaderConfig(
        cacheDir = context.cacheDir.resolve("lnreader_plugins")
    )
)
```

- Cached files are named `<sanitizedId>_<sanitizedVersion>.js`.
- Updating a plugin version in `plugins.min.json` automatically fetches the new version.
- Call `kit.clearCache()` to delete all `.js` files in `cacheDir`.

## Lifecycle & Resource Cleanup

Each loaded `LNReaderPlugin` holds a QuickJS runtime, a single-thread `ExecutorService`, and a Jsoup node map in `CheerioBridge`. Always call `plugin.close()` when the plugin is no longer needed (for example, when evicting from an LRU cache or shutting down).
