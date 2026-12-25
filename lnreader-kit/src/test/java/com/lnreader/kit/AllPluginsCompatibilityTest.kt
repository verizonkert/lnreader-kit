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

        val client = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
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
        val popJsErrors = mutableListOf<String>()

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
                        } else {
                            popOkEmpty.incrementAndGet()
                        }
                    } catch (e: Throwable) {
                        val msg = e.message ?: e.toString()
                        val isSiteOrNet = msg.contains("HTTP ", ignoreCase = true) ||
                            msg.contains("Cloudflare", ignoreCase = true) ||
                            msg.contains("Captcha", ignoreCase = true) ||
                            msg.contains("webview", ignoreCase = true) ||
                            msg.contains("web view", ignoreCase = true) ||
                            msg.contains("Unexpected token: <", ignoreCase = true) ||
                            msg.contains("Empty JSON string", ignoreCase = true) ||
                            msg.contains("Failed to fetch", ignoreCase = true) ||
                            msg.contains("timeout", ignoreCase = true) ||
                            msg.contains("timed out", ignoreCase = true) ||
                            msg.contains("UnknownHost", ignoreCase = true) ||
                            msg.contains("ConnectException", ignoreCase = true) ||
                            msg.contains("SocketTimeout", ignoreCase = true) ||
                            msg.contains("SSL", ignoreCase = true) ||
                            msg.contains("Unable to resolve host", ignoreCase = true) ||
                            msg.contains("Failed to connect", ignoreCase = true) ||
                            msg.contains("403") || msg.contains("404") ||
                            msg.contains("500") || msg.contains("502") ||
                            msg.contains("503") || msg.contains("521") ||
                            msg.contains("522") || msg.contains("523") ||
                            msg.contains("429")
                        if (isSiteOrNet) {
                            popNetworkOrSiteErr.incrementAndGet()
                        } else {
                            popJsErr.incrementAndGet()
                            synchronized(popJsErrors) {
                                val causeTrace = e.cause?.stackTraceToString()?.lineSequence()?.take(6)?.joinToString(" | ") ?: ""
                                popJsErrors.add("[${meta.id}]: $msg :: $causeTrace")
                            }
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
        println("==========================================")

        if (loadErrors.isNotEmpty()) {
            println("--- LOAD ERRORS (first 30) ---")
            loadErrors.take(30).forEach { println(it) }
        }
        if (popJsErrors.isNotEmpty()) {
            println("--- JS/SHIM ERRORS (first 30) ---")
            popJsErrors.take(30).forEach { println(it) }
        }
    }
}
