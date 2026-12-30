package com.lnreader.kit

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import org.junit.Assume
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Live compatibility test against all plugins in `LNReader/lnreader-plugins`.
 *
 * Run with:
 * `./gradlew :lnreader-kit:testDebugUnitTest -DtestLivePlugins=true --tests com.lnreader.kit.AllPluginsCompatibilityTest`
 */
class AllPluginsCompatibilityTest {

    @Test
    fun `test loading and running popularNovels on all lnreader-plugins`() = runBlocking {
        Assume.assumeTrue(
            "Set -DtestLivePlugins=true to run live compatibility test against all 389 plugins",
            System.getProperty("testLivePlugins") == "true"
        )

        val client = LNReaderConfig.defaultOkHttpClient().newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .build()

        val cacheDir = File("build/live-plugin-cache")
        val kit = LNReaderKit(
            LNReaderConfig(
                okHttpClient = client,
                cacheDir = cacheDir,
                jsTimeoutMs = 15_000L,
            )
        )

        val catalog = kit.fetchPlugins()
        println("=== Fetched ${catalog.size} plugins from plugins.min.json ===")

        val loadOk = AtomicInteger(0)
        val loadFail = AtomicInteger(0)
        val loadErrors = mutableListOf<String>()

        val popOkWithResults = AtomicInteger(0)
        val popOkEmpty = AtomicInteger(0)
        val popNetworkOrSiteErr = AtomicInteger(0)
        val popJsErr = AtomicInteger(0)
        val reasonCounts = java.util.concurrent.ConcurrentHashMap<String, AtomicInteger>()
        val pluginsByCategory = java.util.concurrent.ConcurrentHashMap<String, MutableList<String>>()
        val realJsErrors = mutableListOf<String>()

        fun addToCategory(cat: String, label: String) {
            val list = pluginsByCategory.getOrPut(cat) { java.util.Collections.synchronizedList(mutableListOf()) }
            list.add(label)
        }

        val semaphore = Semaphore(16)

        val jobs = catalog.map { meta ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    val plugin = try {
                        val p = kit.loadPlugin(meta)
                        loadOk.incrementAndGet()
                        p
                    } catch (e: Throwable) {
                        loadFail.incrementAndGet()
                        synchronized(loadErrors) {
                            loadErrors.add("[${meta.id}] (${meta.url}): ${e.message}")
                        }
                        return@withPermit
                    }

                    try {
                        val novels = plugin.popularNovels(pageNo = 1)
                        if (novels.isNotEmpty()) {
                            popOkWithResults.incrementAndGet()
                            addToCategory("Working (With Data)", "${meta.id} (${meta.name})")
                        } else {
                            popOkEmpty.incrementAndGet()
                            addToCategory("Returned Empty []", "${meta.id} (${meta.name})")
                        }
                    } catch (e: Throwable) {
                        val msg = e.message ?: e.toString()
                        val reason = when {
                            msg.contains("PKIX", ignoreCase = true) ||
                                msg.contains("CertPath", ignoreCase = true) ||
                                msg.contains("SSL", ignoreCase = true) ||
                                msg.contains("handshake", ignoreCase = true) ||
                                msg.contains("internal_error", ignoreCase = true) ||
                                msg.contains("not verified", ignoreCase = true) -> "SSL/TLS / Certificate Error"
                            msg.contains("No such host", ignoreCase = true) ||
                                msg.contains("UnknownHost", ignoreCase = true) ||
                                msg.contains("hostname resolution", ignoreCase = true) ||
                                msg.contains("Unable to resolve host", ignoreCase = true) -> "Dead Domain / DNS Failure"
                            msg.contains("Cloudflare", ignoreCase = true) ||
                                msg.contains("Captcha", ignoreCase = true) ||
                                msg.contains("Bot challenge", ignoreCase = true) ||
                                msg.contains("webview", ignoreCase = true) ||
                                msg.contains("web view", ignoreCase = true) ||
                                msg.contains("403") -> "Cloudflare / Captcha / 403 / Bot Check"
                            msg.contains("Too many follow-up requests", ignoreCase = true) -> "HTTP Redirect Loop"
                            msg.contains("timeout", ignoreCase = true) ||
                                msg.contains("timed out", ignoreCase = true) ||
                                msg.contains("ConnectException", ignoreCase = true) ||
                                msg.contains("Failed to connect", ignoreCase = true) ||
                                msg.contains("Network is unreachable", ignoreCase = true) ||
                                msg.contains("No route to host", ignoreCase = true) -> "Connection Timeout / Refused"
                            msg.contains("404") || msg.contains("500") || msg.contains("502") ||
                                msg.contains("503") || msg.contains("520") || msg.contains("521") ||
                                msg.contains("522") || msg.contains("523") || msg.contains("525") ||
                                msg.contains("429") || msg.contains("HTTP ", ignoreCase = true) -> "HTTP 4xx/5xx Site Error"
                            msg.contains("unexpected token: '<'", ignoreCase = true) ||
                                msg.contains("unexpected token: '?'", ignoreCase = true) ||
                                msg.contains("Unexpected end of JSON", ignoreCase = true) ||
                                msg.contains("Failed to fetch", ignoreCase = true) ||
                                msg.contains("无法获取") ||
                                msg.contains("Expected URL scheme", ignoreCase = true) -> "HTML/XML on API or Unconfigured"
                            else -> "Actual JS / Shim Error"
                        }
                        reasonCounts.getOrPut(reason) { AtomicInteger(0) }.incrementAndGet()
                        addToCategory(reason, "${meta.id} (${meta.name})")
                        if (reason == "Actual JS / Shim Error") {
                            popJsErr.incrementAndGet()
                            synchronized(realJsErrors) {
                                realJsErrors.add("[${meta.id}]: $msg")
                            }
                        } else {
                            popNetworkOrSiteErr.incrementAndGet()
                        }
                    } finally {
                        plugin.close()
                    }
                }
            }
        }

        jobs.awaitAll()

        println("==========================================")
        println("TOTAL PLUGINS IN CATALOG : ${catalog.size}")
        println("LOAD / INIT SUCCEEDED    : ${loadOk.get()}")
        println("LOAD / INIT FAILED       : ${loadFail.get()}")
        println("popularNovels() WITH DATA: ${popOkWithResults.get()}")
        println("popularNovels() EMPTY    : ${popOkEmpty.get()}")
        println("popularNovels() NET/SITE : ${popNetworkOrSiteErr.get()}")
        println("popularNovels() JS/SHIM  : ${popJsErr.get()}")
        println("--- FAILURE BREAKDOWN ---")
        reasonCounts.entries.sortedByDescending { it.value.get() }.forEach { (k, v) ->
            println("  $k: ${v.get()}")
        }
        println("==========================================")

        if (loadErrors.isNotEmpty()) {
            println("--- LOAD ERRORS ---")
            loadErrors.take(30).forEach { println(it) }
        }
        if (realJsErrors.isNotEmpty()) {
            println("--- ACTUAL JS/SHIM ERRORS ---")
            realJsErrors.take(30).forEach { println(it) }
        }
        println("--- PLUGINS BY CATEGORY ---")
        pluginsByCategory.entries
            .filter { it.key != "Working (With Data)" }
            .sortedByDescending { it.value.size }
            .forEach { (cat, list) ->
                val sorted = list.sorted()
                println("$cat (${sorted.size}): ${sorted.joinToString(", ")}")
            }
    }

    @Test
    fun `verify previously SSL-failing plugins with LNReaderKit`() = runBlocking {
        Assume.assumeTrue(
            "Set -DtestLivePlugins=true to run live SSL verification test",
            System.getProperty("testLivePlugins") == "true"
        )

        val targetIds = setOf(
            "olaoe", "1stkissnovel", "asuralightnovel", "cpunovel", "cotereader",
            "rainofsnow", "systemtranslation", "LeafStudio", "galaxytranslations",
            "pandamtl", "wuxiav", "coralboutique", "hotnovelpub", "lightnovelpubvip",
            "ltnovel", "lilyonthevalley", "moonlightnovel", "nitromanga", "mysticalmerries",
            "neosekaiTLS", "novelsknight", "readfanfic", "violetlily", "webnovelworld",
            "lightnovelfr", "novhell", "novelbookid"
        )

        val client = LNReaderConfig.defaultOkHttpClient().newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .build()

        val kit = LNReaderKit(
            LNReaderConfig(
                okHttpClient = client,
                cacheDir = File("build/live-plugin-cache"),
                jsTimeoutMs = 15_000L,
            )
        )

        val targets = kit.fetchPlugins().filter { it.id in targetIds }.sortedBy { it.id }
        val results = java.util.Collections.synchronizedList(mutableListOf<String>())
        val semaphore = Semaphore(8)

        targets.map { meta ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    val plugin = kit.loadPlugin(meta)
                    try {
                        val novels = plugin.popularNovels(pageNo = 1)
                        results.add("${meta.id} (${meta.site}) -> OK: ${novels.size} novels")
                    } catch (e: Throwable) {
                        results.add("${meta.id} (${meta.site}) -> ERR: ${e.message}")
                    } finally {
                        plugin.close()
                    }
                }
            }
        }.awaitAll()

        println("=== PREVIOUSLY SSL-FAILING PLUGINS (${results.size}) ===")
        results.sorted().forEach { println(it) }
    }

    @Test
    fun `show sample novel names from working English plugins`() = runBlocking {
        Assume.assumeTrue(
            "Set -DtestLivePlugins=true to run live sample test",
            System.getProperty("testLivePlugins") == "true"
        )

        val client = LNReaderConfig.defaultOkHttpClient().newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .build()

        val kit = LNReaderKit(
            LNReaderConfig(
                okHttpClient = client,
                cacheDir = File("build/live-plugin-cache"),
                jsTimeoutMs = 15_000L,
            )
        )

        val english = kit.fetchPlugins().filter { it.lang.equals("English", ignoreCase = true) }.take(35)
        val samples = java.util.Collections.synchronizedList(mutableListOf<String>())
        val semaphore = Semaphore(8)

        english.map { meta ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    val plugin = try { kit.loadPlugin(meta) } catch (_: Throwable) { return@withPermit }
                    try {
                        val novels = plugin.popularNovels(pageNo = 1)
                        if (novels.isNotEmpty()) {
                            val titles = novels.take(3).joinToString(" | ") { it.name }
                            samples.add("${meta.id} (${meta.name}) -> ${novels.size} novels: $titles")
                        }
                    } catch (_: Throwable) {
                    } finally {
                        plugin.close()
                    }
                }
            }
        }.awaitAll()

        println("=== SAMPLE WORKING ENGLISH PLUGINS (${samples.size}) ===")
        samples.sorted().take(15).forEach { println(it) }
    }
}
