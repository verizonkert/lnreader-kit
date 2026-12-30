package com.lnreader.kit.runtime

import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.asyncFunction
import com.dokar.quickjs.binding.define
import com.dokar.quickjs.binding.function
import com.lnreader.kit.LNReaderPlugin
import com.lnreader.kit.PluginExecutionException
import com.lnreader.kit.PluginLoadException
import com.lnreader.kit.PluginStorage
import com.lnreader.kit.WebviewFetchHandler
import com.lnreader.kit.WebviewFetchOptions
import com.lnreader.kit.model.ChapterItem
import com.lnreader.kit.model.FilterOption
import com.lnreader.kit.model.FilterType
import com.lnreader.kit.model.FilterValue
import com.lnreader.kit.model.ImageRequestInit
import com.lnreader.kit.model.NovelInfoItem
import com.lnreader.kit.model.NovelItem
import com.lnreader.kit.model.PluginFilter
import com.lnreader.kit.model.PluginSetting
import com.lnreader.kit.model.PluginSettingType
import com.lnreader.kit.model.PopularNovelsOptions
import com.lnreader.kit.model.SettingOption
import com.lnreader.kit.model.SourceNovel
import com.lnreader.kit.model.SourcePage
import com.lnreader.kit.network.HttpBridge
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * [LNReaderPlugin] implementation powered by QuickJS (`quickjs-kt`).
 *
 * Supports full ES2023 JavaScript (including `/u` regexes, `async`/`await`,
 * optional chaining, nullish coalescing, and native `Promise`).
 */
class QuickJsLNReaderPlugin private constructor(
    private val script: String,
    private val pluginIdHint: String?,
    private val httpBridge: HttpBridge,
    private val storage: PluginStorage,
    private val timeoutMs: Long,
    private val webviewFetchHandler: WebviewFetchHandler?,
) : LNReaderPlugin {

    private val json = Json { ignoreUnknownKeys = true }
    private val cheerioBridge = CheerioBridge(json)
    private val cryptoBridge = CryptoBridge()

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "lnreader-qjs-${pluginIdHint ?: "plugin"}").apply {
            isDaemon = true
        }
    }
    private val dispatcher = executor.asCoroutineDispatcher()
    private val closed = AtomicBoolean(false)
    private val nextCallId = AtomicInteger(1)
    private val pendingCalls = ConcurrentHashMap<Int, CompletableDeferred<String>>()

    private lateinit var quickJs: QuickJs

    override var id: String = pluginIdHint ?: ""
        private set
    override var name: String = pluginIdHint ?: ""
        private set
    override var icon: String = ""
        private set
    override var site: String = ""
        private set
    override var version: String = "1.0.0"
        private set
    override var customJS: String? = null
        private set
    override var customCSS: String? = null
        private set
    override var imageRequestInit: ImageRequestInit? = null
        private set
    override var filters: Map<String, PluginFilter> = emptyMap()
        private set
    override var pluginSettings: Map<String, PluginSetting> = emptyMap()
        private set
    override var webStorageUtilized: Boolean = false
        private set

    private suspend fun initialize() {
        quickJs = QuickJs.create(dispatcher)
        bindBridges()

        val shimsSource = loadShimsScript()
        quickJs.evaluate<Any?>(shimsSource)

        quickJs.evaluate<Any?>(
            """
            globalThis.exports = {};
            globalThis.module = { exports: globalThis.exports };
            """.trimIndent()
        )
        quickJs.evaluate<Any?>(script)

        val metaJson = quickJs.evaluate<String>(
            """
            (function() {
              var exp = globalThis.module && globalThis.module.exports;
              if (!exp || typeof exp !== 'object') {
                throw new Error('Plugin did not export an object');
              }
              var plugin = (exp.default !== undefined && exp.default !== null) ? exp.default : exp;
              if (!plugin || typeof plugin !== 'object') {
                throw new Error('Plugin default export is not an object');
              }
              globalThis.__lnreaderPlugin = plugin;
              return JSON.stringify({
                id: plugin.id || null,
                name: plugin.name || null,
                icon: plugin.icon || null,
                site: plugin.site || null,
                version: plugin.version || null,
                customJS: plugin.customJS || null,
                customCSS: plugin.customCSS || null,
                webStorageUtilized: Boolean(plugin.webStorageUtilized),
                imageRequestInit: plugin.imageRequestInit || null,
                filters: plugin.filters || null,
                pluginSettings: plugin.pluginSettings || null
              });
            })();
            """.trimIndent()
        )

        val metaObj = json.parseToJsonElement(metaJson).jsonObject
        id = metaObj["id"]?.jsonPrimitive?.contentOrNull ?: pluginIdHint ?: ""
        name = metaObj["name"]?.jsonPrimitive?.contentOrNull ?: id
        icon = metaObj["icon"]?.jsonPrimitive?.contentOrNull ?: ""
        site = metaObj["site"]?.jsonPrimitive?.contentOrNull ?: ""
        version = metaObj["version"]?.jsonPrimitive?.contentOrNull ?: "1.0.0"
        customJS = metaObj["customJS"]?.jsonPrimitive?.contentOrNull
        customCSS = metaObj["customCSS"]?.jsonPrimitive?.contentOrNull
        webStorageUtilized = metaObj["webStorageUtilized"]?.jsonPrimitive?.booleanOrNull ?: false
        imageRequestInit = ensureImageUserAgent(parseImageRequestInit(metaObj["imageRequestInit"]))
        filters = parseFilters(metaObj["filters"])
        pluginSettings = parsePluginSettings(metaObj["pluginSettings"])
    }

    private fun bindBridges() {
        quickJs.define("__cheerioBridge") {
            function("parseDocument") { args ->
                cheerioBridge.parseDocument(args[0] as String)
            }
            function("parseFragment") { args ->
                cheerioBridge.parseFragment(args[0] as String)
            }
            function("select") { args ->
                cheerioBridge.select((args[0] as Number).toInt(), args[1] as String)
            }
            function("find") { args ->
                cheerioBridge.find(args[0] as String, args[1] as String)
            }
            function("text") { args ->
                cheerioBridge.text(args[0] as String)
            }
            function("docText") { args ->
                cheerioBridge.docText((args[0] as Number).toInt())
            }
            function("html") { args ->
                cheerioBridge.html(args[0] as String)
            }
            function("outerHtml") { args ->
                cheerioBridge.outerHtml(args[0] as String)
            }
            function("docOuterHtml") { args ->
                cheerioBridge.docOuterHtml((args[0] as Number).toInt())
            }
            function("attr") { args ->
                cheerioBridge.attr(args[0] as String, args[1] as String)
            }
            function("setAttr") { args ->
                cheerioBridge.setAttr(args[0] as String, args[1] as String, args[2] as String)
            }
            function("removeAttr") { args ->
                cheerioBridge.removeAttr(args[0] as String, args[1] as String)
            }
            function("hasClass") { args ->
                cheerioBridge.hasClass(args[0] as String, args[1] as String)
            }
            function("addClass") { args ->
                cheerioBridge.addClass(args[0] as String, args[1] as String)
            }
            function("removeClass") { args ->
                cheerioBridge.removeClass(args[0] as String, args[1] as String)
            }
            function("parent") { args ->
                cheerioBridge.parent(args[0] as String, args.getOrNull(1) as? String)
            }
            function("parents") { args ->
                cheerioBridge.parents(args[0] as String, args.getOrNull(1) as? String)
            }
            function("closest") { args ->
                cheerioBridge.closest(args[0] as String, args[1] as String)
            }
            function("children") { args ->
                cheerioBridge.children(args[0] as String, args.getOrNull(1) as? String)
            }
            function("next") { args ->
                cheerioBridge.next(args[0] as String, args.getOrNull(1) as? String)
            }
            function("prev") { args ->
                cheerioBridge.prev(args[0] as String, args.getOrNull(1) as? String)
            }
            function("siblings") { args ->
                cheerioBridge.siblings(args[0] as String, args.getOrNull(1) as? String)
            }
            function("filter") { args ->
                cheerioBridge.filter(args[0] as String, args[1] as String)
            }
            function("not") { args ->
                cheerioBridge.not(args[0] as String, args[1] as String)
            }
            function("isMatch") { args ->
                cheerioBridge.isMatch(args[0] as String, args[1] as String)
            }
            function("remove") { args ->
                cheerioBridge.remove(args[0] as String, args.getOrNull(1) as? String)
            }
            function("empty") { args ->
                cheerioBridge.empty(args[0] as String)
            }
            function("append") { args ->
                cheerioBridge.append(args[0] as String, args[1] as String)
            }
            function("prepend") { args ->
                cheerioBridge.prepend(args[0] as String, args[1] as String)
            }
            function("after") { args ->
                cheerioBridge.after(args[0] as String, args[1] as String)
            }
            function("before") { args ->
                cheerioBridge.before(args[0] as String, args[1] as String)
            }
            function("replaceWith") { args ->
                cheerioBridge.replaceWith(args[0] as String, args[1] as String)
            }
            function("clone") { args ->
                cheerioBridge.clone(args[0] as String)
            }
            function("attrsJson") { args ->
                cheerioBridge.attrsJson((args[0] as Number).toInt())
            }
            function("tagName") { args ->
                cheerioBridge.tagName((args[0] as Number).toInt())
            }
            function("walkHtml") { args ->
                cheerioBridge.walkHtml(args[0] as String)
            }
        }

        quickJs.define("__cryptoBridge") {
            function("encodeBase64") { args ->
                cryptoBridge.encodeBase64(args[0] as String)
            }
            function("decodeBase64") { args ->
                cryptoBridge.decodeBase64(args[0] as String)
            }
            function("decodeBase64WithEncoding") { args ->
                cryptoBridge.decodeBase64WithEncoding(args[0] as String, args.getOrNull(1) as? String)
            }
            function("urlEncode") { args ->
                cryptoBridge.urlEncode(args[0] as String)
            }
            function("urlDecode") { args ->
                cryptoBridge.urlDecode(args[0] as String)
            }
            function("encodeLatin1Base64") { args ->
                cryptoBridge.encodeLatin1Base64(args[0] as String)
            }
            function("decodeBase64ToByteList") { args ->
                cryptoBridge.decodeBase64ToByteList(args[0] as String)
            }
            function("aesGcmDecryptBase64") { args ->
                cryptoBridge.aesGcmDecryptBase64(args[0] as String, args[1] as String, args[2] as String)
            }
            function("aesGcmEncryptBase64") { args ->
                cryptoBridge.aesGcmEncryptBase64(args[0] as String, args[1] as String, args[2] as String)
            }
        }

        quickJs.define("__fetchBridge") {
            asyncFunction("execute") { args ->
                val url = args[0] as String
                val method = args[1] as String
                val headersJson = args[2] as String
                val bodyStr = args[3] as String
                val hasBody = args[4] as Boolean
                val formEntriesJson = args[5] as String
                val isMultipart = args[6] as Boolean

                val headersMap = linkedMapOf<String, String>()
                if (headersJson.isNotBlank()) {
                    val obj = json.parseToJsonElement(headersJson).jsonObject
                    for ((k, v) in obj) {
                        headersMap[k] = v.jsonPrimitive.content
                    }
                }

                val formEntries: List<Pair<String, String>>? = if (formEntriesJson.isNotBlank()) {
                    json.parseToJsonElement(formEntriesJson).jsonArray.mapNotNull { entry ->
                        val arr = entry.jsonArray
                        if (arr.size >= 2) {
                            arr[0].jsonPrimitive.content to arr[1].jsonPrimitive.content
                        } else null
                    }
                } else null

                val resp = withContext(Dispatchers.IO) {
                    httpBridge.executeWithChallengeRetry(
                        url = url,
                        method = method,
                        headers = headersMap,
                        bodyString = if (hasBody) bodyStr else null,
                        formEntries = formEntries,
                        isMultipart = isMultipart,
                    )
                }

                val respJson = buildJsonObject {
                    put("status", JsonPrimitive(resp.status))
                    put("statusText", JsonPrimitive(resp.statusText))
                    put("ok", JsonPrimitive(resp.ok))
                    put("url", JsonPrimitive(resp.url))
                    put(
                        "headers",
                        buildJsonObject {
                            for ((k, v) in resp.headers) {
                                put(k, JsonPrimitive(v))
                            }
                        }
                    )
                    put("bodyBase64", JsonPrimitive(resp.base64()))
                }
                json.encodeToString(JsonObject.serializer(), respJson)
            }

            asyncFunction("fetchViaWebview") { args ->
                val url = args[0] as String
                val optionsJson = args.getOrNull(1) as? String ?: "{}"
                val handler = webviewFetchHandler
                if (handler == null) {
                    return@asyncFunction """{"ok":false,"url":"","html":"","title":""}"""
                }
                val optsObj = json.parseToJsonElement(optionsJson).jsonObject
                val options = WebviewFetchOptions(
                    waitForSelector = optsObj["waitForSelector"]?.jsonPrimitive?.contentOrNull,
                    timeoutMs = optsObj["timeoutMs"]?.jsonPrimitive?.doubleOrNull?.toLong(),
                    settleMs = optsObj["settleMs"]?.jsonPrimitive?.doubleOrNull?.toLong(),
                    userAgent = optsObj["userAgent"]?.jsonPrimitive?.contentOrNull,
                )
                val res = withContext(Dispatchers.IO) {
                    handler.fetchViaWebview(url = url, site = site, options = options)
                }
                val resObj = buildJsonObject {
                    put("ok", JsonPrimitive(res.ok))
                    put("url", JsonPrimitive(res.url))
                    put("html", JsonPrimitive(res.html))
                    put("title", JsonPrimitive(res.title))
                }
                json.encodeToString(JsonObject.serializer(), resObj)
            }
        }

        quickJs.define("__callBridge") {
            function("resolve") { args ->
                val callId = (args[0] as Number).toInt()
                val value = args[1] as? String ?: ""
                pendingCalls.remove(callId)?.complete(value)
            }
            function("reject") { args ->
                val callId = (args[0] as Number).toInt()
                val msg = args[1] as? String ?: "Promise rejected"
                pendingCalls.remove(callId)?.completeExceptionally(
                    PluginExecutionException("JS Promise rejected in plugin '$id': $msg")
                )
            }
        }

        quickJs.define("__storageBridge") {
            function("set") { args ->
                val key = args[0] as String
                val valueJson = args[1] as String
                val expMillis = (args[2] as Number).toLong()
                val pluginId = id.ifEmpty { pluginIdHint ?: "unknown" }
                val parsed: Any? = when (val elem = json.parseToJsonElement(valueJson)) {
                    is JsonNull -> null
                    is JsonPrimitive -> when {
                        elem.isString -> elem.content
                        elem.booleanOrNull != null -> elem.booleanOrNull
                        elem.doubleOrNull != null -> elem.doubleOrNull
                        else -> elem.content
                    }
                    else -> valueJson
                }
                storage.set(pluginId, key, parsed, if (expMillis > 0L) expMillis else null)
            }
            function("get") { args ->
                val key = args[0] as String
                val raw = args.getOrNull(1) as? Boolean ?: false
                val pluginId = id.ifEmpty { pluginIdHint ?: "unknown" }
                val value = storage.get(pluginId, key) ?: return@function null
                val valueElement: JsonElement = when (value) {
                    is String -> JsonPrimitive(value)
                    is Boolean -> JsonPrimitive(value)
                    is Number -> JsonPrimitive(value)
                    else -> try {
                        json.parseToJsonElement(value.toString())
                    } catch (_: Exception) {
                        JsonPrimitive(value.toString())
                    }
                }
                if (raw) {
                    val created = storage.getCreatedAtMillis(pluginId, key) ?: System.currentTimeMillis()
                    val expires = storage.getExpiresAtMillis(pluginId, key)
                    val obj = buildJsonObject {
                        put("created", JsonPrimitive(created))
                        put("value", valueElement)
                        if (expires != null) put("expires", JsonPrimitive(expires))
                    }
                    json.encodeToString(JsonObject.serializer(), obj)
                } else {
                    json.encodeToString(JsonElement.serializer(), valueElement)
                }
            }
            function("getLocalStorage") {
                val pluginId = id.ifEmpty { pluginIdHint ?: "unknown" }
                val map = storage.getLocalStorage(pluginId)
                val obj = buildJsonObject {
                    for ((k, v) in map) put(k, JsonPrimitive(v))
                }
                json.encodeToString(JsonObject.serializer(), obj)
            }
            function("getSessionStorage") {
                val pluginId = id.ifEmpty { pluginIdHint ?: "unknown" }
                val map = storage.getSessionStorage(pluginId)
                val obj = buildJsonObject {
                    for ((k, v) in map) put(k, JsonPrimitive(v))
                }
                json.encodeToString(JsonObject.serializer(), obj)
            }
            function("getAllKeys") {
                val pluginId = id.ifEmpty { pluginIdHint ?: "unknown" }
                json.encodeToString(storage.getAllKeys(pluginId))
            }
            function("delete") { args ->
                val pluginId = id.ifEmpty { pluginIdHint ?: "unknown" }
                storage.delete(pluginId, args[0] as String)
            }
            function("clearAll") {
                val pluginId = id.ifEmpty { pluginIdHint ?: "unknown" }
                storage.clearAll(pluginId)
            }
        }
    }

    private suspend fun awaitJsAsync(asyncBody: String): String {
        val callId = nextCallId.getAndIncrement()
        val deferred = CompletableDeferred<String>()
        pendingCalls[callId] = deferred
        try {
            quickJs.evaluate<Any?>(
                """
                (async function() {
                  try {
                    var __res = await (async function() {
                      $asyncBody
                    })();
                    __callBridge.resolve($callId, __res === undefined || __res === null ? "" : String(__res));
                  } catch (e) {
                    var msg = (e && e.message) ? e.message : String(e);
                    __callBridge.reject($callId, msg);
                  }
                })();
                """.trimIndent()
            )
            return deferred.await()
        } finally {
            pendingCalls.remove(callId)
        }
    }

    override suspend fun popularNovels(
        pageNo: Int,
        options: PopularNovelsOptions,
    ): List<NovelItem> = evalPluginCall {
        val optionsJson = buildPopularNovelsOptionsJson(options)
        val resultJson = awaitJsAsync(
            """
            var fn = globalThis.__lnreaderPlugin.popularNovels;
            if (typeof fn !== 'function') throw new Error("Method 'popularNovels' not found");
            var res = await fn.call(globalThis.__lnreaderPlugin, $pageNo, $optionsJson);
            return JSON.stringify(res || []);
            """.trimIndent()
        )
        parseNovelList(json.parseToJsonElement(resultJson))
    }

    override suspend fun searchNovels(
        searchTerm: String,
        pageNo: Int,
    ): List<NovelItem> = evalPluginCall {
        val termJson = json.encodeToString(searchTerm)
        val resultJson = awaitJsAsync(
            """
            var fn = globalThis.__lnreaderPlugin.searchNovels;
            if (typeof fn !== 'function') throw new Error("Method 'searchNovels' not found");
            var res = await fn.call(globalThis.__lnreaderPlugin, $termJson, $pageNo);
            return JSON.stringify(res || []);
            """.trimIndent()
        )
        parseNovelList(json.parseToJsonElement(resultJson))
    }

    override suspend fun parseNovel(novelPath: String): SourceNovel = evalPluginCall {
        val pathJson = json.encodeToString(novelPath)
        val resultJson = awaitJsAsync(
            """
            var fn = globalThis.__lnreaderPlugin.parseNovel;
            if (typeof fn !== 'function') throw new Error("Method 'parseNovel' not found");
            var res = await fn.call(globalThis.__lnreaderPlugin, $pathJson);
            return JSON.stringify(res || {});
            """.trimIndent()
        )
        parseSourceNovel(json.parseToJsonElement(resultJson).jsonObject, novelPath)
    }

    override suspend fun parsePage(novelPath: String, page: String): SourcePage = evalPluginCall {
        val pathJson = json.encodeToString(novelPath)
        val pageJson = json.encodeToString(page)
        val resultJson = awaitJsAsync(
            """
            var fn = globalThis.__lnreaderPlugin.parsePage;
            if (typeof fn !== 'function') throw new Error("Method 'parsePage' not found");
            var res = await fn.call(globalThis.__lnreaderPlugin, $pathJson, $pageJson);
            return JSON.stringify(res || {});
            """.trimIndent()
        )
        val obj = json.parseToJsonElement(resultJson).jsonObject
        SourcePage(chapters = parseChapterList(obj["chapters"]))
    }

    override suspend fun parseChapter(chapterPath: String): String = evalPluginCall {
        val pathJson = json.encodeToString(chapterPath)
        awaitJsAsync(
            """
            var fn = globalThis.__lnreaderPlugin.parseChapter;
            if (typeof fn !== 'function') throw new Error("Method 'parseChapter' not found");
            var res = await fn.call(globalThis.__lnreaderPlugin, $pathJson);
            return res === undefined || res === null ? "" : String(res);
            """.trimIndent()
        )
    }

    override suspend fun getFilterSuggestions(
        filterKey: String,
        query: String,
    ): List<FilterOption> = evalPluginCall {
        val keyJson = json.encodeToString(filterKey)
        val queryJson = json.encodeToString(query)
        val resultJson = awaitJsAsync(
            """
            var fn = globalThis.__lnreaderPlugin.getFilterSuggestions;
            if (typeof fn !== 'function') return "[]";
            var res = await fn.call(globalThis.__lnreaderPlugin, $keyJson, $queryJson);
            return JSON.stringify(res || []);
            """.trimIndent()
        )
        parseFilterOptions(json.parseToJsonElement(resultJson))
    }

    override fun resolveUrl(path: String, isNovel: Boolean): String {
        val hasResolve = try {
            kotlinx.coroutines.runBlocking {
                val pathJson = json.encodeToString(path)
                quickJs.evaluate<String>(
                    """
                    (function() {
                      var fn = globalThis.__lnreaderPlugin.resolveUrl;
                      if (typeof fn === 'function') {
                        return String(fn.call(globalThis.__lnreaderPlugin, $pathJson, $isNovel));
                      }
                      return "";
                    })();
                    """.trimIndent()
                )
            }
        } catch (_: Exception) {
            ""
        }
        if (hasResolve.isNotEmpty()) return hasResolve
        if (path.startsWith("http://") || path.startsWith("https://")) return path
        val base = site.trimEnd('/')
        val cleanPath = path.trimStart('/')
        return if (base.isEmpty()) path else "$base/$cleanPath"
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            try {
                if (::quickJs.isInitialized) {
                    quickJs.close()
                }
            } catch (_: Exception) {
            }
            cheerioBridge.clear()
            executor.shutdown()
        }
    }

    private suspend fun <T> evalPluginCall(block: suspend () -> T): T {
        if (closed.get()) throw PluginExecutionException("Plugin '$id' is already closed")
        return try {
            withContext(dispatcher) {
                withTimeout(timeoutMs) {
                    block()
                }
            }
        } catch (e: PluginExecutionException) {
            throw e
        } catch (e: Throwable) {
            val detail = e.message ?: e.cause?.message ?: e::class.java.simpleName
            throw PluginExecutionException("Plugin '$id' execution failed (${e::class.java.simpleName}): $detail", e)
        }
    }

    private fun buildPopularNovelsOptionsJson(options: PopularNovelsOptions): String {
        val obj = buildJsonObject {
            put("showLatestNovels", JsonPrimitive(options.showLatestNovels))
            put(
                "filters",
                buildJsonObject {
                    for ((key, filterDef) in filters) {
                        val selected = options.filters[key]
                        put(
                            key,
                            buildJsonObject {
                                put("type", JsonPrimitive(filterDef.type.jsValue))
                                put(
                                    "value",
                                    if (selected != null) filterValueToJson(selected)
                                    else defaultFilterValueToJson(filterDef)
                                )
                            }
                        )
                    }
                    for ((key, selected) in options.filters) {
                        if (!filters.containsKey(key)) {
                            put(
                                key,
                                buildJsonObject {
                                    put("type", JsonPrimitive(selected.type.jsValue))
                                    put("value", filterValueToJson(selected))
                                }
                            )
                        }
                    }
                }
            )
        }
        return json.encodeToString(JsonObject.serializer(), obj)
    }

    private fun filterValueToJson(value: FilterValue): JsonElement = when (value) {
        is FilterValue.Text -> JsonPrimitive(value.value)
        is FilterValue.Picker -> JsonPrimitive(value.value)
        is FilterValue.Switch -> JsonPrimitive(value.value)
        is FilterValue.Checkbox -> buildJsonArray { value.value.forEach { add(JsonPrimitive(it)) } }
        is FilterValue.MultiText -> buildJsonArray { value.value.forEach { add(JsonPrimitive(it)) } }
        is FilterValue.ExcludableCheckbox -> buildJsonObject {
            put("include", buildJsonArray { value.include.forEach { add(JsonPrimitive(it)) } })
            put("exclude", buildJsonArray { value.exclude.forEach { add(JsonPrimitive(it)) } })
        }
    }

    private fun defaultFilterValueToJson(filter: PluginFilter): JsonElement = when (filter) {
        is PluginFilter.TextInput -> JsonPrimitive(filter.defaultValue)
        is PluginFilter.Picker -> JsonPrimitive(filter.defaultValue)
        is PluginFilter.Switch -> JsonPrimitive(filter.defaultValue)
        is PluginFilter.CheckboxGroup -> buildJsonArray { filter.defaultValue.forEach { add(JsonPrimitive(it)) } }
        is PluginFilter.MultiText -> buildJsonArray { filter.defaultValue.forEach { add(JsonPrimitive(it)) } }
        is PluginFilter.ExcludableCheckboxGroup -> buildJsonObject {
            put("include", buildJsonArray { filter.defaultInclude.forEach { add(JsonPrimitive(it)) } })
            put("exclude", buildJsonArray { filter.defaultExclude.forEach { add(JsonPrimitive(it)) } })
        }
    }

    private fun parseFilters(raw: JsonElement?): Map<String, PluginFilter> {
        val obj = raw as? JsonObject ?: return emptyMap()
        val result = linkedMapOf<String, PluginFilter>()
        for ((key, value) in obj) {
            val entry = value as? JsonObject ?: continue
            val type = FilterType.fromJsValue(entry["type"]?.jsonPrimitive?.contentOrNull) ?: continue
            val label = entry["label"]?.jsonPrimitive?.contentOrNull ?: key
            val valElem = entry["value"]

            val filter: PluginFilter = when (type) {
                FilterType.TEXT_INPUT -> PluginFilter.TextInput(
                    key = key,
                    label = label,
                    defaultValue = valElem?.jsonPrimitive?.contentOrNull ?: "",
                    autocomplete = entry["autocomplete"]?.jsonPrimitive?.booleanOrNull ?: false,
                )
                FilterType.PICKER -> PluginFilter.Picker(
                    key = key,
                    label = label,
                    defaultValue = valElem?.jsonPrimitive?.contentOrNull ?: "",
                    options = parseFilterOptions(entry["options"]),
                )
                FilterType.CHECKBOX_GROUP -> PluginFilter.CheckboxGroup(
                    key = key,
                    label = label,
                    defaultValue = parseStringList(valElem),
                    options = parseFilterOptions(entry["options"]),
                )
                FilterType.SWITCH -> PluginFilter.Switch(
                    key = key,
                    label = label,
                    defaultValue = valElem?.jsonPrimitive?.booleanOrNull ?: false,
                )
                FilterType.EXCLUDABLE_CHECKBOX_GROUP -> {
                    val valObj = valElem as? JsonObject
                    PluginFilter.ExcludableCheckboxGroup(
                        key = key,
                        label = label,
                        defaultInclude = parseStringList(valObj?.get("include")),
                        defaultExclude = parseStringList(valObj?.get("exclude")),
                        options = parseFilterOptions(entry["options"]),
                    )
                }
                FilterType.MULTI_TEXT -> PluginFilter.MultiText(
                    key = key,
                    label = label,
                    defaultValue = parseStringList(valElem),
                    autocomplete = entry["autocomplete"]?.jsonPrimitive?.booleanOrNull ?: false,
                )
            }
            result[key] = filter
        }
        return result
    }

    private fun parseFilterOptions(raw: JsonElement?): List<FilterOption> {
        val arr = raw as? JsonArray ?: return emptyList()
        return arr.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val label = obj["label"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val value = obj["value"]?.jsonPrimitive?.contentOrNull ?: ""
            FilterOption(label = label, value = value)
        }
    }

    private fun ensureImageUserAgent(init: ImageRequestInit?): ImageRequestInit {
        if (init == null) {
            return ImageRequestInit(headers = mapOf("User-Agent" to httpBridge.defaultUserAgent))
        }
        val hasUa = init.headers.keys.any { it.equals("User-Agent", ignoreCase = true) }
        if (hasUa) return init
        val updatedHeaders = init.headers.toMutableMap()
        updatedHeaders["User-Agent"] = httpBridge.defaultUserAgent
        return init.copy(headers = updatedHeaders)
    }

    private fun parsePluginSettings(raw: JsonElement?): Map<String, PluginSetting> {
        val obj = raw as? JsonObject ?: return emptyMap()
        val result = linkedMapOf<String, PluginSetting>()
        for ((key, value) in obj) {
            val entry = value as? JsonObject ?: continue
            val type = PluginSettingType.fromJsValue(entry["type"]?.jsonPrimitive?.contentOrNull)
            val label = entry["label"]?.jsonPrimitive?.contentOrNull ?: key
            val valElem = entry["value"]
            val setting: PluginSetting = when (type) {
                PluginSettingType.TEXT -> PluginSetting.Text(
                    key = key,
                    label = label,
                    defaultValue = valElem?.jsonPrimitive?.contentOrNull ?: "",
                )
                PluginSettingType.SWITCH -> PluginSetting.Switch(
                    key = key,
                    label = label,
                    defaultValue = valElem?.jsonPrimitive?.booleanOrNull ?: false,
                )
                PluginSettingType.SELECT -> PluginSetting.Select(
                    key = key,
                    label = label,
                    defaultValue = valElem?.jsonPrimitive?.contentOrNull ?: "",
                    options = parseSettingOptions(entry["options"]),
                )
                PluginSettingType.CHECKBOX_GROUP -> PluginSetting.CheckboxGroup(
                    key = key,
                    label = label,
                    defaultValue = parseStringList(valElem),
                    options = parseSettingOptions(entry["options"]),
                )
            }
            result[key] = setting
        }
        return result
    }

    private fun parseSettingOptions(raw: JsonElement?): List<SettingOption> {
        val arr = raw as? JsonArray ?: return emptyList()
        return arr.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val label = obj["label"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val value = obj["value"]?.jsonPrimitive?.contentOrNull ?: ""
            SettingOption(label = label, value = value)
        }
    }

    private fun parseImageRequestInit(raw: JsonElement?): ImageRequestInit? {
        val obj = raw as? JsonObject ?: return null
        val headersObj = obj["headers"] as? JsonObject
        val headers = linkedMapOf<String, String>()
        if (headersObj != null) {
            for ((k, v) in headersObj) {
                v.jsonPrimitive.contentOrNull?.let { headers[k] = it }
            }
        }
        return ImageRequestInit(
            method = obj["method"]?.jsonPrimitive?.contentOrNull,
            headers = headers,
            body = obj["body"]?.jsonPrimitive?.contentOrNull,
        )
    }

    private fun parseNovelList(raw: JsonElement?): List<NovelItem> {
        val arr = raw as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            NovelItem(
                name = obj["name"]?.jsonPrimitive?.contentOrNull ?: "",
                path = obj["path"]?.jsonPrimitive?.contentOrNull ?: "",
                cover = obj["cover"]?.jsonPrimitive?.contentOrNull,
            )
        }
    }

    private fun parseSourceNovel(obj: JsonObject, fallbackPath: String): SourceNovel {
        val infoArr = obj["info"] as? JsonArray
        val infoList = infoArr?.mapNotNull { elem ->
            val item = elem as? JsonObject ?: return@mapNotNull null
            val label = item["label"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            NovelInfoItem(
                label = label,
                value = item["value"]?.jsonPrimitive?.contentOrNull ?: "",
            )
        } ?: emptyList()

        return SourceNovel(
            name = obj["name"]?.jsonPrimitive?.contentOrNull ?: "",
            path = obj["path"]?.jsonPrimitive?.contentOrNull ?: fallbackPath,
            cover = obj["cover"]?.jsonPrimitive?.contentOrNull,
            genres = obj["genres"]?.jsonPrimitive?.contentOrNull,
            summary = obj["summary"]?.jsonPrimitive?.contentOrNull,
            author = obj["author"]?.jsonPrimitive?.contentOrNull,
            artist = obj["artist"]?.jsonPrimitive?.contentOrNull,
            status = obj["status"]?.jsonPrimitive?.contentOrNull,
            rating = obj["rating"]?.jsonPrimitive?.doubleOrNull,
            ratingCount = obj["ratingCount"]?.jsonPrimitive?.intOrNull,
            info = infoList,
            chapters = parseChapterList(obj["chapters"]),
            totalPages = obj["totalPages"]?.jsonPrimitive?.intOrNull,
        )
    }

    private fun parseChapterList(raw: JsonElement?): List<ChapterItem> {
        val arr = raw as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val scanlators = when (val s = obj["scanlator"]) {
                is JsonArray -> parseStringList(s)
                is JsonPrimitive -> s.contentOrNull?.let { listOf(it) } ?: emptyList()
                else -> emptyList()
            }
            ChapterItem(
                name = obj["name"]?.jsonPrimitive?.contentOrNull ?: "",
                path = obj["path"]?.jsonPrimitive?.contentOrNull ?: "",
                releaseTime = obj["releaseTime"]?.jsonPrimitive?.contentOrNull,
                chapterNumber = obj["chapterNumber"]?.jsonPrimitive?.doubleOrNull,
                page = obj["page"]?.jsonPrimitive?.contentOrNull,
                scanlator = scanlators,
            )
        }
    }

    private fun parseStringList(raw: JsonElement?): List<String> {
        val arr = raw as? JsonArray ?: return emptyList()
        return arr.mapNotNull { it.jsonPrimitive.contentOrNull }
    }

    private fun loadShimsScript(): String {
        val stream = javaClass.classLoader?.getResourceAsStream("lnreader_shims.js")
            ?: throw PluginLoadException("Missing lnreader_shims.js resource")
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    companion object {
        suspend fun create(
            script: String,
            pluginIdHint: String?,
            httpBridge: HttpBridge,
            storage: PluginStorage,
            timeoutMs: Long,
            webviewFetchHandler: WebviewFetchHandler? = null,
        ): QuickJsLNReaderPlugin {
            val instance = QuickJsLNReaderPlugin(
                script = script,
                pluginIdHint = pluginIdHint,
                httpBridge = httpBridge,
                storage = storage,
                timeoutMs = timeoutMs,
                webviewFetchHandler = webviewFetchHandler,
            )
            try {
                instance.initialize()
            } catch (e: Exception) {
                instance.close()
                if (e is PluginLoadException) throw e
                throw PluginLoadException("Failed to initialize plugin '${pluginIdHint ?: "unknown"}': ${e.message}", e)
            }
            return instance
        }
    }
}
