# Examples

## Quick Start

```kotlin
val kit = LNReaderKit(
    LNReaderConfig(
        cacheDir = context.cacheDir.resolve("lnreader_plugins"),
    )
)

val catalog = kit.fetchPlugins()
val meta = catalog.first { it.id == "allnovel" }
val plugin = kit.loadPlugin(meta)
```

## Browse & Search

```kotlin
// Popular novels (page 1)
val popular = plugin.popularNovels(pageNo = 1)

// Latest novels with a Picker filter
val latest = plugin.popularNovels(
    pageNo = 1,
    options = PopularNovelsOptions(
        showLatestNovels = true,
        filters = mapOf("sort" to FilterValue.Picker("latest")),
    )
)

// Search
val results = plugin.searchNovels(searchTerm = "shadow", pageNo = 1)
```

## Details & Reader

```kotlin
val novel = plugin.parseNovel(popular.first().path)
println("${novel.name} by ${novel.author} (${novel.status})")

// For paginated chapter lists (PagePlugin), fetch additional pages:
val page2 = if ((novel.totalPages ?: 1) > 1) {
    plugin.parsePage(novel.path, "2")
} else null

// Read chapter HTML
val chapterHtml = plugin.parseChapter(novel.chapters.first().path)

// Always close when done
plugin.close()
```

## Custom OkHttp & Cloudflare

Pass a custom `OkHttpClient` with a shared `CookieJar` (populated from a `WebView` when solving Cloudflare/Captchas) into `LNReaderConfig`:

```kotlin
val client = OkHttpClient.Builder()
    .cookieJar(myWebViewSyncedCookieJar)
    .build()

val kit = LNReaderKit(LNReaderConfig(okHttpClient = client))
```

## Plugin Storage

Implement `PluginStorage` (e.g., backed by `SharedPreferences` or DataStore) to persist `@libs/storage` values across app restarts:

```kotlin
val kit = LNReaderKit(
    LNReaderConfig(storage = myPersistentPluginStorage)
)
```
