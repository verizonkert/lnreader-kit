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
    val sha256: String? = null,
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
    val repoUrl: String = "",
    val isBreakingChange: Boolean = VersionComparator.isMajorUpgrade(newVersion, currentVersion),
)

/**
 * HTTP `HEAD` metadata for an available plugin update before downloading.
 */
@Serializable
data class PluginUpdateMetadata(
    val contentLengthBytes: Long? = null,
    val lastModified: String? = null,
    val eTag: String? = null,
)

/**
 * Semantic version comparator matching LNReader's `newer(remote, current)` logic.
 */
object VersionComparator {
    fun compare(a: String, b: String): Int {
        val aParts = parseParts(a)
        val bParts = parseParts(b)
        val maxLen = maxOf(aParts.size, bParts.size)
        for (i in 0 until maxLen) {
            val av = aParts.getOrElse(i) { 0 }
            val bv = bParts.getOrElse(i) { 0 }
            if (av != bv) return av.compareTo(bv)
        }
        return 0
    }

    fun isNewer(remoteVersion: String, currentVersion: String): Boolean =
        compare(remoteVersion, currentVersion) > 0

    fun isMajorUpgrade(remoteVersion: String, currentVersion: String): Boolean {
        val remoteMajor = parseParts(remoteVersion).firstOrNull() ?: 0
        val currentMajor = parseParts(currentVersion).firstOrNull() ?: 0
        return remoteMajor > currentMajor
    }

    private fun parseParts(version: String): List<Int> =
        version.trim()
            .removePrefix("v")
            .substringBefore('-')
            .substringBefore('+')
            .split('.')
            .map { part -> part.filter { it.isDigit() }.toIntOrNull() ?: 0 }
}
