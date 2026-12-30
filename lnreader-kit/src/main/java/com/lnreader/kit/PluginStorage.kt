package com.lnreader.kit

import java.util.concurrent.ConcurrentHashMap

/**
 * Key-value storage abstraction exposed to plugins via `@libs/storage`.
 */
interface PluginStorage {
    fun set(pluginId: String, key: String, value: Any?, expiresAtMillis: Long? = null)
    fun get(pluginId: String, key: String): Any?
    fun getCreatedAtMillis(pluginId: String, key: String): Long? = null
    fun getExpiresAtMillis(pluginId: String, key: String): Long? = null
    fun getAllKeys(pluginId: String): List<String>
    fun delete(pluginId: String, key: String)
    fun clearAll(pluginId: String)

    fun getLocalStorage(pluginId: String): Map<String, String> = emptyMap()
    fun setLocalStorage(pluginId: String, entries: Map<String, String>) {}
    fun getSessionStorage(pluginId: String): Map<String, String> = emptyMap()
    fun setSessionStorage(pluginId: String, entries: Map<String, String>) {}
}

/**
 * Default thread-safe in-memory [PluginStorage] implementation.
 */
class InMemoryPluginStorage : PluginStorage {
    private data class Entry(
        val value: Any?,
        val createdAtMillis: Long,
        val expiresAtMillis: Long?,
    )

    private val stores = ConcurrentHashMap<String, ConcurrentHashMap<String, Entry>>()
    private val localStores = ConcurrentHashMap<String, Map<String, String>>()
    private val sessionStores = ConcurrentHashMap<String, Map<String, String>>()

    private fun storeFor(pluginId: String) =
        stores.getOrPut(pluginId) { ConcurrentHashMap() }

    override fun set(pluginId: String, key: String, value: Any?, expiresAtMillis: Long?) {
        storeFor(pluginId)[key] = Entry(
            value = value,
            createdAtMillis = System.currentTimeMillis(),
            expiresAtMillis = expiresAtMillis,
        )
    }

    override fun get(pluginId: String, key: String): Any? {
        val store = storeFor(pluginId)
        val entry = store[key] ?: return null
        if (entry.expiresAtMillis != null && System.currentTimeMillis() > entry.expiresAtMillis) {
            store.remove(key)
            return null
        }
        return entry.value
    }

    override fun getCreatedAtMillis(pluginId: String, key: String): Long? {
        val entry = storeFor(pluginId)[key] ?: return null
        if (entry.expiresAtMillis != null && System.currentTimeMillis() > entry.expiresAtMillis) {
            storeFor(pluginId).remove(key)
            return null
        }
        return entry.createdAtMillis
    }

    override fun getExpiresAtMillis(pluginId: String, key: String): Long? {
        val entry = storeFor(pluginId)[key] ?: return null
        if (entry.expiresAtMillis != null && System.currentTimeMillis() > entry.expiresAtMillis) {
            storeFor(pluginId).remove(key)
            return null
        }
        return entry.expiresAtMillis
    }

    override fun getAllKeys(pluginId: String): List<String> =
        storeFor(pluginId).keys().toList()

    override fun delete(pluginId: String, key: String) {
        storeFor(pluginId).remove(key)
    }

    override fun clearAll(pluginId: String) {
        storeFor(pluginId).clear()
    }

    override fun getLocalStorage(pluginId: String): Map<String, String> =
        localStores[pluginId] ?: emptyMap()

    override fun setLocalStorage(pluginId: String, entries: Map<String, String>) {
        localStores[pluginId] = entries.toMap()
    }

    override fun getSessionStorage(pluginId: String): Map<String, String> =
        sessionStores[pluginId] ?: emptyMap()

    override fun setSessionStorage(pluginId: String, entries: Map<String, String>) {
        sessionStores[pluginId] = entries.toMap()
    }
}
