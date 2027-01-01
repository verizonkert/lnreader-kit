package com.lnreader.kit

import com.lnreader.kit.model.PluginMetadata
import com.lnreader.kit.model.VersionComparator
import com.lnreader.kit.network.PluginRepository
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class PluginRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `fetchPlugins parses plugins_min_json and caches downloaded script`() = runTest {
        val pluginUrl = server.url("/plugins/test.js").toString()
        val manifestJson = """
            [
              {
                "id": "testnovel",
                "name": "Test Novel",
                "site": "https://example.com/",
                "lang": "English",
                "version": "1.2.3",
                "url": "$pluginUrl",
                "iconUrl": "https://example.com/icon.png",
                "extraFieldIgnored": true
              }
            ]
        """.trimIndent()

        server.enqueue(MockResponse().setResponseCode(200).setBody(manifestJson))
        server.enqueue(MockResponse().setResponseCode(200).setBody("exports.default = { id: 'testnovel' };"))

        val cacheDir = tempFolder.newFolder("plugin_cache")
        val repo = PluginRepository(
            client = LNReaderConfig.defaultOkHttpClient(),
            cacheDir = cacheDir,
        )

        val plugins = repo.fetchPlugins(server.url("/plugins.min.json").toString())
        assertEquals(1, plugins.size)
        val meta = plugins.first()
        assertEquals("testnovel", meta.id)
        assertEquals("Test Novel", meta.name)
        assertEquals("English", meta.lang)
        assertEquals("1.2.3", meta.version)

        // First call hits network
        val script1 = repo.fetchPluginScript(meta)
        assertTrue(script1.contains("testnovel"))
        assertEquals(2, server.requestCount)

        // Second call reads from cache (no additional HTTP request)
        val script2 = repo.fetchPluginScript(meta)
        assertEquals(script1, script2)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `VersionComparator compares semantic versions accurately`() {
        assertTrue(VersionComparator.isNewer("3.0.0", "2.5.0"))
        assertTrue(VersionComparator.isNewer("1.0.10", "1.0.9"))
        assertTrue(VersionComparator.isNewer("v1.1.8", "1.1.7"))
        assertFalse(VersionComparator.isNewer("1.0.0", "1.0.0"))
        assertFalse(VersionComparator.isNewer("1.0.0", "1.0.1"))
    }

    @Test
    fun `checkForUpdates and updatePlugin detect newer version and clean old cache`() = runTest {
        val v1Url = server.url("/plugins/test_1.0.0.js").toString()
        val v2Url = server.url("/plugins/test_2.0.0.js").toString()
        val manifestV2 = """
            [
              {
                "id": "testnovel",
                "name": "Test Novel",
                "site": "https://example.com/",
                "lang": "English",
                "version": "2.0.0",
                "url": "$v2Url"
              },
              {
                "id": "uptodate",
                "name": "Up To Date",
                "site": "https://example.org/",
                "lang": "English",
                "version": "1.2.0",
                "url": "$v1Url"
              }
            ]
        """.trimIndent()

        server.enqueue(MockResponse().setResponseCode(200).setBody("exports.default = { id: 'testnovel', name: 'Test', site: 'https://example.com', version: '1.0.0' };"))
        server.enqueue(MockResponse().setResponseCode(200).setBody(manifestV2))
        server.enqueue(MockResponse().setResponseCode(200).setBody("exports.default = { id: 'testnovel', name: 'Test', site: 'https://example.com', version: '2.0.0' };"))

        val cacheDir = tempFolder.newFolder("update_cache")
        val kit = LNReaderKit(LNReaderConfig(cacheDir = cacheDir))

        val oldMeta = PluginMetadata(
            id = "testnovel",
            name = "Test Novel",
            site = "https://example.com/",
            lang = "English",
            version = "1.0.0",
            url = v1Url,
        )
        val upToDateMeta = PluginMetadata(
            id = "uptodate",
            name = "Up To Date",
            site = "https://example.org/",
            lang = "English",
            version = "1.2.0",
            url = v1Url,
        )

        val p1 = kit.loadPlugin(oldMeta)
        assertEquals("1.0.0", p1.version)
        p1.close()
        assertTrue(File(cacheDir, "testnovel_1.0.0.js").exists())

        val updates = kit.checkForUpdates(
            installed = listOf(oldMeta, upToDateMeta),
            repoUrl = server.url("/plugins.min.json").toString(),
        )
        assertEquals(1, updates.size)
        assertEquals("testnovel", updates[0].id)
        assertEquals("1.0.0", updates[0].currentVersion)
        assertEquals("2.0.0", updates[0].newVersion)

        val p2 = kit.updatePlugin(updates[0].latestMetadata, keepPreviousVersions = 0)
        assertEquals("2.0.0", p2.version)
        p2.close()

        assertFalse("Old cached version should be deleted", File(cacheDir, "testnovel_1.0.0.js").exists())
        assertTrue("New cached version should exist", File(cacheDir, "testnovel_2.0.0.js").exists())
    }

    @Test
    fun `updatePlugin retains previous version and rollbackPlugin restores it`() = runTest {
        val v1Url = server.url("/plugins/rb_1.0.0.js").toString()
        val v2Url = server.url("/plugins/rb_2.0.0.js").toString()
        val v3Url = server.url("/plugins/rb_3.0.0.js").toString()

        server.enqueue(MockResponse().setResponseCode(200).setBody("exports.default = { id: 'rb', name: 'RB', site: 'https://example.com', version: '1.0.0' };"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("exports.default = { id: 'rb', name: 'RB', site: 'https://example.com', version: '2.0.0' };"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("exports.default = { id: 'rb', name: 'RB', site: 'https://example.com', version: '3.0.0' };"))

        val cacheDir = tempFolder.newFolder("rollback_cache")
        val kit = LNReaderKit(LNReaderConfig(cacheDir = cacheDir))

        val v1 = PluginMetadata("rb", "RB", "https://example.com", "English", "1.0.0", v1Url)
        val v2 = PluginMetadata("rb", "RB", "https://example.com", "English", "2.0.0", v2Url)
        val v3 = PluginMetadata("rb", "RB", "https://example.com", "English", "3.0.0", v3Url)

        kit.loadPlugin(v1).close()
        assertFalse(kit.canRollback("rb"))

        kit.updatePlugin(v2).close()
        assertTrue(kit.canRollback("rb"))
        assertEquals(listOf("2.0.0", "1.0.0"), kit.getCachedVersions("rb"))
        assertEquals(mapOf("rb" to listOf("2.0.0", "1.0.0")), kit.listCachedPlugins())

        // Update to 3.0.0 prunes 1.0.0 while keeping 2.0.0 for rollback
        kit.updatePlugin(v3).close()
        assertEquals(listOf("3.0.0", "2.0.0"), kit.getCachedVersions("rb"))
        assertFalse(File(cacheDir, "rb_1.0.0.js").exists())

        // Roll back from 3.0.0 to 2.0.0
        val rolledBack = kit.rollbackPlugin("rb")
        assertNotNull(rolledBack)
        assertEquals("2.0.0", rolledBack!!.version)
        rolledBack.close()
        assertFalse(kit.canRollback("rb"))
        assertEquals(listOf("2.0.0"), kit.getCachedVersions("rb"))
        assertNull(kit.rollbackPlugin("rb"))
    }

    @Test
    fun `updatePlugin deletes corrupt new script and forceRefresh bypasses ETag cache`() = runTest {
        val manifest = """
            [
              { "id": "p1", "name": "P1", "site": "https://a.com", "lang": "English", "version": "1.0.0", "url": "https://a.com/p1.js" }
            ]
        """.trimIndent()
        val v1Url = server.url("/plugins/corrupt_1.0.0.js").toString()
        val v2Url = server.url("/plugins/corrupt_2.0.0.js").toString()

        server.enqueue(MockResponse().setResponseCode(200).addHeader("ETag", "\"e1\"").setBody(manifest))
        server.enqueue(MockResponse().setResponseCode(200).addHeader("ETag", "\"e2\"").setBody(manifest))
        server.enqueue(MockResponse().setResponseCode(200).setBody("exports.default = { id: 'c1', name: 'C1', site: 'https://a.com', version: '1.0.0' };"))
        // Corrupt JS (syntax error) for 2.0.0
        server.enqueue(MockResponse().setResponseCode(200).setBody("exports.default = {{{"))

        val cacheDir = tempFolder.newFolder("corrupt_cache")
        val kit = LNReaderKit(LNReaderConfig(cacheDir = cacheDir))
        val repoUrl = server.url("/plugins.min.json").toString()

        kit.fetchPlugins(repoUrl)
        kit.fetchPlugins(repoUrl, forceRefresh = true)
        val req1 = server.takeRequest()
        val req2 = server.takeRequest()
        assertNull(req1.getHeader("If-None-Match"))
        assertNull(req2.getHeader("If-None-Match"))

        val v1 = PluginMetadata("c1", "C1", "https://a.com", "English", "1.0.0", v1Url)
        val v2 = PluginMetadata("c1", "C1", "https://a.com", "English", "2.0.0", v2Url)
        kit.loadPlugin(v1).close()

        var threw = false
        try {
            kit.updatePlugin(v2)
        } catch (_: PluginLoadException) {
            threw = true
        }
        assertTrue(threw)
        assertFalse("Corrupt 2.0.0 script should be deleted", File(cacheDir, "c1_2.0.0.js").exists())
        assertTrue("Previous 1.0.0 script should stay intact", File(cacheDir, "c1_1.0.0.js").exists())
    }

    @Test
    fun `loadPlugin verifies optional sha256 and rejects mismatched checksum`() = runTest {
        val goodBody = "exports.default = { id: 's1', name: 'S1', site: 'https://a.com', version: '1.0.0' };"
        val goodHash = MessageDigest.getInstance("SHA-256")
            .digest(goodBody.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

        val badUrl = server.url("/plugins/s1_bad.js").toString()
        val goodUrl = server.url("/plugins/s1_good.js").toString()

        server.enqueue(MockResponse().setResponseCode(200).setBody(goodBody))
        server.enqueue(MockResponse().setResponseCode(200).setBody(goodBody))

        val cacheDir = tempFolder.newFolder("sha_cache")
        val kit = LNReaderKit(LNReaderConfig(cacheDir = cacheDir))

        var threw = false
        try {
            kit.loadPlugin(
                PluginMetadata("s1", "S1", "https://a.com", "English", "1.0.0", badUrl, sha256 = "0000deadbeef")
            )
        } catch (_: PluginLoadException) {
            threw = true
        }
        assertTrue(threw)
        assertFalse(File(cacheDir, "s1_1.0.0.js").exists())

        val okPlugin = kit.loadPlugin(
            PluginMetadata("s1", "S1", "https://a.com", "English", "1.0.0", goodUrl, sha256 = goodHash)
        )
        assertEquals("1.0.0", okPlugin.version)
        okPlugin.close()
        assertTrue(File(cacheDir, "s1_1.0.0.js").exists())
    }

    @Test
    fun `fetchPlugins uses ETag 304 cache and clearRepositoryCache resets it`() = runTest {
        val manifest = """
            [
              { "id": "p1", "name": "P1", "site": "https://a.com", "lang": "English", "version": "1.0.0", "url": "https://a.com/p1.js" }
            ]
        """.trimIndent()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("ETag", "\"etag-1\"")
                .setBody(manifest)
        )
        server.enqueue(MockResponse().setResponseCode(304))
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("ETag", "\"etag-2\"")
                .setBody(manifest)
        )

        val kit = LNReaderKit()
        val repoUrl = server.url("/plugins.min.json").toString()

        assertEquals(1, kit.fetchPlugins(repoUrl).size)
        assertEquals(1, kit.fetchPlugins(repoUrl).size) // 304 hit

        val req1 = server.takeRequest()
        val req2 = server.takeRequest()
        assertEquals(null, req1.getHeader("If-None-Match"))
        assertEquals("\"etag-1\"", req2.getHeader("If-None-Match"))

        kit.clearRepositoryCache()
        assertEquals(1, kit.fetchPlugins(repoUrl).size)
        val req3 = server.takeRequest()
        assertEquals(null, req3.getHeader("If-None-Match"))
    }

    @Test
    fun `multi-repo checkForUpdates, HEAD metadata, and batch updatePlugins handle partial failures`() = runTest {
        val jsOkUrl = server.url("/repoB/p1_3.0.0.js").toString()
        val jsFailUrl = server.url("/repoA/p2_1.1.0.js").toString()

        val repoAManifest = """
            [
              { "id": "p1", "name": "P1", "site": "https://a.com", "lang": "English", "version": "2.6.0", "url": "https://a.com/p1.js" },
              { "id": "p2", "name": "P2", "site": "https://a.com", "lang": "English", "version": "1.1.0", "url": "$jsFailUrl" }
            ]
        """.trimIndent()
        val repoBManifest = """
            [
              { "id": "p1", "name": "P1", "site": "https://b.com", "lang": "English", "version": "3.0.0", "url": "$jsOkUrl" }
            ]
        """.trimIndent()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/repoA/plugins.min.json" -> MockResponse().setResponseCode(200).setBody(repoAManifest)
                "/repoB/plugins.min.json" -> MockResponse().setResponseCode(200).setBody(repoBManifest)
                "/repoB/p1_3.0.0.js" -> {
                    if (request.method == "HEAD") {
                        MockResponse()
                            .setResponseCode(200)
                            .addHeader("Content-Length", "128")
                            .addHeader("ETag", "\"js-v3\"")
                    } else {
                        MockResponse()
                            .setResponseCode(200)
                            .setBody("exports.default = { id: 'p1', name: 'P1', site: 'https://b.com', version: '3.0.0' };")
                    }
                }
                "/repoA/p2_1.1.0.js" -> MockResponse().setResponseCode(404)
                else -> MockResponse().setResponseCode(404)
            }
        }

        val cacheDir = tempFolder.newFolder("batch_cache")
        val kit = LNReaderKit(LNReaderConfig(cacheDir = cacheDir))

        val installed = listOf(
            PluginMetadata("p1", "P1", "https://a.com", "English", "2.5.0", "https://a.com/p1.js"),
            PluginMetadata("p2", "P2", "https://a.com", "English", "1.0.0", "https://a.com/p2.js"),
        )

        val updates = kit.checkForUpdates(
            repoUrls = listOf(
                server.url("/repoA/plugins.min.json").toString(),
                server.url("/repoB/plugins.min.json").toString(),
            ),
            installed = installed,
        )

        assertEquals(2, updates.size)
        val p1Update = updates.first { it.id == "p1" }
        assertEquals("3.0.0", p1Update.newVersion)
        assertTrue(p1Update.isBreakingChange)
        val p2Update = updates.first { it.id == "p2" }
        assertFalse(p2Update.isBreakingChange)

        val headMeta = kit.fetchUpdateMetadata(p1Update)
        assertEquals(128L, headMeta.contentLengthBytes)
        assertEquals("\"js-v3\"", headMeta.eTag)

        var progressCalls = 0
        val results = kit.updatePlugins(updates) { _, _, _ -> progressCalls++ }
        assertEquals(2, results.size)
        assertTrue(results[0] is PluginUpdateResult.Success)
        assertTrue(results[1] is PluginUpdateResult.Failure)
        assertTrue(progressCalls > 0)
        (results[0] as PluginUpdateResult.Success).plugin.close()
    }

    @Test
    fun `updateAll multi-repo skips breaking changes when includeBreaking is false and retries transient IOException`() = runTest {
        val jsP2Url = server.url("/repoB/p2_1.2.0.js").toString()
        val repoAManifest = """
            [
              { "id": "p1", "name": "P1", "site": "https://a.com", "lang": "English", "version": "2.0.0", "url": "https://a.com/p1.js" }
            ]
        """.trimIndent()
        val repoBManifest = """
            [
              { "id": "p2", "name": "P2", "site": "https://b.com", "lang": "English", "version": "1.2.0", "url": "$jsP2Url" }
            ]
        """.trimIndent()

        server.enqueue(MockResponse().setResponseCode(200).setBody(repoAManifest))
        server.enqueue(MockResponse().setResponseCode(200).setBody(repoBManifest))
        // First download attempt drops connection after request (IOException), retry succeeds
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("exports.default = { id: 'p2', name: 'P2', site: 'https://b.com', version: '1.2.0' };")
        )

        val kit = LNReaderKit(LNReaderConfig(cacheDir = tempFolder.newFolder("retry_cache")))
        val installed = listOf(
            PluginMetadata("p1", "P1", "https://a.com", "English", "1.0.0", "https://a.com/p1.js"),
            PluginMetadata("p2", "P2", "https://b.com", "English", "1.1.0", "https://b.com/p2.js"),
        )

        val results = kit.updateAll(
            installed = installed,
            repoUrls = listOf(
                server.url("/repoA/plugins.min.json").toString(),
                server.url("/repoB/plugins.min.json").toString(),
            ),
            includeBreaking = false,
        )

        assertEquals(1, results.size)
        val success = results[0] as PluginUpdateResult.Success
        assertEquals("p2", success.metadata.id)
        assertEquals("1.2.0", success.plugin.version)
        success.plugin.close()
    }
}
