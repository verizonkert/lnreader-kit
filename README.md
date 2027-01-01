# lnreader-kit

An Android Kotlin library kit for loading and executing [LNReader/lnreader-plugins](https://github.com/LNReader/lnreader-plugins) repositories and compiled JavaScript plugins, designed for Android reader apps (similar in spirit to Mihon's source/extension kit).

## Features

- **Repository Catalog (`plugins.min.json`)**: Fetch and parse `PluginMetadata` from single or multiple repositories (`fetchPlugins(repoUrls, forceRefresh)`) with `ETag` / `Last-Modified` / `304 Not Modified` caching.
- **Updates, Rollback & Caching**: Semantic version update detection (`checkForUpdates`, `isBreakingChange`), pre-download HTTP `HEAD` metadata (`fetchUpdateMetadata`), bounded parallel batch updates (`updatePlugins`, `updateAll`), transient `IOException` retries, optional `sha256` verification, atomic `.tmp` → `.js` disk caching, and post-update rollback (`canRollback`, `rollbackPlugin`).
- **Embedded JS Runtime (QuickJS)**: Runs compiled CommonJS LNReader plugins via `quickjs-kt` (full ES2023 support including `/u` regexes, `async`/`await`, and native `Promise`) on a dedicated single-thread coroutine dispatcher per plugin.
- **LNReader Runtime Shims**:
  - `@libs/fetch` (`fetchApi`, `fetchText`, `fetchFile`, `fetch`, `Headers`, `FormData`) backed by **OkHttp**
  - `cheerio` (`load`, CSS selectors, DOM traversal & manipulation) backed by **Jsoup**
  - `@libs/novelStatus` (`NovelStatus`)
  - `@libs/filterInputs` (`FilterTypes`)
  - `@libs/storage` (`storage`, `localStorage`, `sessionStorage`) backed by pluggable `PluginStorage`
  - `@libs/isAbsoluteUrl`, `@libs/pluginError`, `@libs/defaultCover`, `@libs/aes`
  - `dayjs`, `urlencode`, `htmlparser2`, `URL`, `URLSearchParams`, `TextEncoder`, `TextDecoder`, `atob`, `btoa`, `Promise`

## Quick Start

```kotlin
val kit = LNReaderKit(
    LNReaderConfig(
        cacheDir = context.cacheDir.resolve("lnreader_plugins"),
    )
)

// 1. Fetch available plugins from LNReader/lnreader-plugins
val catalog = kit.fetchPlugins()

// 2. Load a plugin
val metadata = catalog.first { it.id == "allnovel" }
val plugin = kit.loadPlugin(metadata)

// 3. Browse, search, and read
val popular = plugin.popularNovels(pageNo = 1)
val searchResults = plugin.searchNovels("shadow", pageNo = 1)
val novel = plugin.parseNovel(popular.first().path)
val chapterHtml = plugin.parseChapter(novel.chapters.first().path)

// 4. Check for updates and apply/rollback if needed
val updates = kit.checkForUpdates(installed = listOf(metadata))
val results = kit.updatePlugins(updates)
if (kit.canRollback(metadata.id)) {
    val previous = kit.rollbackPlugin(metadata.id)
    previous?.close()
}

// 5. Release resources when done
plugin.close()
```

## Module Structure

- `:lnreader-kit` — Android Library (`minSdk = 24`, `compileSdk = 35`, Java 17)
  - `com.lnreader.kit.LNReaderKit` — Main entry point
  - `com.lnreader.kit.LNReaderPlugin` — Plugin contract (`popularNovels`, `searchNovels`, `parseNovel`, `parsePage`, `parseChapter`, `getFilterSuggestions`, `resolveUrl`)
  - `com.lnreader.kit.model.*` — `PluginMetadata`, `NovelItem`, `SourceNovel`, `ChapterItem`, `SourcePage`, `PluginFilter`, `FilterValue`, `PopularNovelsOptions`
  - `com.lnreader.kit.network.*` — `PluginRepository`, `HttpBridge`
  - `com.lnreader.kit.runtime.*` — `QuickJsLNReaderPlugin`, `CheerioBridge`, `CryptoBridge`, `lnreader_shims.js`
