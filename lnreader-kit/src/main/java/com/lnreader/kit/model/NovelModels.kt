package com.lnreader.kit.model

import kotlinx.serialization.Serializable

/**
 * Summary representation of a novel returned by `popularNovels` and `searchNovels`.
 */
@Serializable
data class NovelItem(
    val name: String,
    val path: String,
    val cover: String? = null,
)

/**
 * A single chapter entry returned by `parseNovel` or `parsePage`.
 */
@Serializable
data class ChapterItem(
    val name: String,
    val path: String,
    val releaseTime: String? = null,
    val chapterNumber: Double? = null,
    val page: String? = null,
    val scanlator: List<String> = emptyList(),
)

/**
 * Extra display-ready key-value metadata shown on a novel's details page.
 */
@Serializable
data class NovelInfoItem(
    val label: String,
    val value: String,
)

/**
 * Full novel metadata and initial chapter list returned by `parseNovel`.
 */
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
) {
    fun toNovelItem(): NovelItem = NovelItem(name = name, path = path, cover = cover)
}

/**
 * A paginated chapter list returned by `parsePage`.
 */
@Serializable
data class SourcePage(
    val chapters: List<ChapterItem> = emptyList(),
)

/**
 * Optional HTTP request configuration for loading cover/chapter images from a plugin.
 */
@Serializable
data class ImageRequestInit(
    val method: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
)

/**
 * Canonical novel status strings matching `@libs/novelStatus`.
 */
object NovelStatus {
    const val UNKNOWN = "Unknown"
    const val ONGOING = "Ongoing"
    const val COMPLETED = "Completed"
    const val LICENSED = "Licensed"
    const val PUBLISHING_FINISHED = "Publishing Finished"
    const val CANCELLED = "Cancelled"
    const val ON_HIATUS = "On Hiatus"
    const val STUB = "STUB"
    const val INACTIVE = "Inactive"
}
