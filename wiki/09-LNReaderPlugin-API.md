# 09. LNReaderPlugin API

`LNReaderPlugin` is the core Kotlin interface implemented by `QuickJsLNReaderPlugin` (analogous to Mihon's `HttpSource` / `CatalogueSource`).

## Properties

- `id: String` — Unique plugin identifier
- `name: String` — Display name
- `icon: String` — Relative icon path from plugin metadata
- `site: String` — Base URL of the source website
- `version: String` — Semantic version string
- `customJS: String?`, `customCSS: String?` — Optional reader overrides
- `imageRequestInit: ImageRequestInit?` — Optional HTTP method/headers/body for cover/chapter images
- `filters: Map<String, PluginFilter>` — Declared browse filters
- `webStorageUtilized: Boolean` — Whether the plugin relies on web storage

## Methods

```kotlin
suspend fun popularNovels(
    pageNo: Int = 1,
    options: PopularNovelsOptions = PopularNovelsOptions(),
): List<NovelItem>

suspend fun searchNovels(searchTerm: String, pageNo: Int = 1): List<NovelItem>

suspend fun parseNovel(novelPath: String): SourceNovel

suspend fun parsePage(novelPath: String, page: String): SourcePage

suspend fun parseChapter(chapterPath: String): String

suspend fun getFilterSuggestions(filterKey: String, query: String): List<FilterOption>

fun resolveUrl(path: String, isNovel: Boolean = true): String
```
