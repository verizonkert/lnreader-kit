package com.lnreader.kit

import com.lnreader.kit.model.PluginMetadata
import com.lnreader.kit.model.VersionComparator
import com.lnreader.kit.network.PluginRepository
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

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

        val p2 = kit.updatePlugin(updates[0].latestMetadata)
        assertEquals("2.0.0", p2.version)
        p2.close()

        assertFalse("Old cached version should be deleted", File(cacheDir, "testnovel_1.0.0.js").exists())
        assertTrue("New cached version should exist", File(cacheDir, "testnovel_2.0.0.js").exists())
    }
}
