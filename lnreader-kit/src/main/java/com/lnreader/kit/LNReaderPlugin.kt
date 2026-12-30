package com.lnreader.kit

import com.lnreader.kit.model.FilterOption
import com.lnreader.kit.model.ImageRequestInit
import com.lnreader.kit.model.NovelItem
import com.lnreader.kit.model.PluginFilter
import com.lnreader.kit.model.PluginSetting
import com.lnreader.kit.model.PopularNovelsOptions
import com.lnreader.kit.model.SourceNovel
import com.lnreader.kit.model.SourcePage
import java.io.Closeable

/**
 * Kotlin interface representing an instantiated LNReader JS plugin.
 *
 * Mirrors `Plugin.PluginBase` and `Plugin.PagePlugin` from `LNReader/lnreader-plugins`.
 */
interface LNReaderPlugin : Closeable {
    val id: String
    val name: String
    val icon: String
    val site: String
    val version: String
    val customJS: String?
    val customCSS: String?
    val imageRequestInit: ImageRequestInit?
    val filters: Map<String, PluginFilter>
    val pluginSettings: Map<String, PluginSetting>
    val webStorageUtilized: Boolean

    /**
     * Fetches popular or latest novels for the given 1-indexed [pageNo].
     */
    suspend fun popularNovels(
        pageNo: Int = 1,
        options: PopularNovelsOptions = PopularNovelsOptions(),
    ): List<NovelItem>

    /**
     * Searches novels matching [searchTerm] on the given 1-indexed [pageNo].
     */
    suspend fun searchNovels(
        searchTerm: String,
        pageNo: Int = 1,
    ): List<NovelItem>

    /**
     * Parses novel metadata and initial chapter list for [novelPath].
     */
    suspend fun parseNovel(novelPath: String): SourceNovel

    /**
     * Parses a specific chapter page for plugins that paginate chapters (PagePlugin).
     */
    suspend fun parsePage(novelPath: String, page: String): SourcePage

    /**
     * Fetches and parses the HTML content of a chapter at [chapterPath].
     */
    suspend fun parseChapter(chapterPath: String): String

    /**
     * Returns autocomplete suggestions for filters with `autocomplete = true`.
     */
    suspend fun getFilterSuggestions(
        filterKey: String,
        query: String,
    ): List<FilterOption>

    /**
     * Resolves a relative novel or chapter path to a full URL.
     */
    fun resolveUrl(path: String, isNovel: Boolean = true): String
}
