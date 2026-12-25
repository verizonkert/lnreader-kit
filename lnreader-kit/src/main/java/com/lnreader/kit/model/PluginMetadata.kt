package com.lnreader.kit.model

import kotlinx.serialization.Serializable

/**
 * Metadata for a single LNReader plugin entry from `plugins.min.json`.
 */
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
