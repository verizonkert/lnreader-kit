# 10. Data Models & Types

All models are `@Serializable` Kotlin data classes in `com.lnreader.kit.model`.

## `PluginMetadata`

```kotlin
@Serializable
data class PluginMetadata(
    val id: String,
    val name: String,
    val site: String,
    val lang: String,
    val version: String,
    val url: String,
    val iconUrl: String = "",
)
```

## `NovelItem`

```kotlin
@Serializable
data class NovelItem(
    val name: String,
    val path: String,
    val cover: String? = null,
)
```

## `SourceNovel`

```kotlin
@Serializable
data class SourceNovel(
    val name: String,
    val path: String,
    val cover: String? = null,
    val genres: String? = null,
    val summary: String? = null,
    val author: String? = null,
    val artist: String? = null,
    val status: String? = null,
    val rating: Double? = null,
    val ratingCount: Int? = null,
    val info: List<NovelInfoItem> = emptyList(),
    val chapters: List<ChapterItem> = emptyList(),
    val totalPages: Int? = null,
)
```

## `ChapterItem` & `SourcePage`

```kotlin
@Serializable
data class ChapterItem(
    val name: String,
    val path: String,
    val releaseTime: String? = null,
    val chapterNumber: Double? = null,
    val page: String? = null,
    val scanlator: List<String> = emptyList(),
)

@Serializable
data class SourcePage(
    val chapters: List<ChapterItem> = emptyList(),
)
```

## `NovelStatus`

Canonical constants matching `@libs/novelStatus`: `UNKNOWN`, `ONGOING`, `COMPLETED`, `LICENSED`, `PUBLISHING_FINISHED`, `CANCELLED`, `ON_HIATUS`, `STUB`, `INACTIVE`.
