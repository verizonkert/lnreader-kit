package com.lnreader.kit

import com.lnreader.kit.network.PluginRepository
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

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
}
