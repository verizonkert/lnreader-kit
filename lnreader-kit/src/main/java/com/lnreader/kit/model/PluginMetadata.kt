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

/**
 * Represents an available update for an installed plugin.
 */
@Serializable
data class PluginUpdate(
    val id: String,
    val currentVersion: String,
    val newVersion: String,
    val latestMetadata: PluginMetadata,
)

/**
 * Semantic version comparator matching LNReader's `newer(remote, current)` logic.
 */
object VersionComparator {
    fun isNewer(remoteVersion: String, currentVersion: String): Boolean {
        val remoteParts = parseParts(remoteVersion)
        val currentParts = parseParts(currentVersion)
        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        return false
    }

    private fun parseParts(version: String): List<Int> =
        version.trim()
            .removePrefix("v")
            .substringBefore('-')
            .substringBefore('+')
            .split('.')
            .map { part -> part.filter { it.isDigit() }.toIntOrNull() ?: 0 }
}
