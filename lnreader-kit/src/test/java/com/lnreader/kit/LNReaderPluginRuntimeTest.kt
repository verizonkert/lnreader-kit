package com.lnreader.kit

import com.lnreader.kit.model.FilterType
import com.lnreader.kit.model.FilterValue
import com.lnreader.kit.model.NovelStatus
import com.lnreader.kit.model.PluginFilter
import com.lnreader.kit.model.PluginSetting
import com.lnreader.kit.model.PopularNovelsOptions
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LNReaderPluginRuntimeTest {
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
    fun `executes compiled CommonJS LNReader plugin end-to-end`() = runTest {
        val baseUrl = server.url("/").toString().trimEnd('/')

        val popularHtml = """
            <html><body>
              <div class="novel-list">
                <div class="novel-card">
                  <a href="/novel/solo-leveling" title="Solo Leveling">
                    <img src="/covers/sl.jpg" />
                    <span class="title">Solo Leveling</span>
                  </a>
                </div>
                <div class="novel-card">
                  <a href="/novel/omniscient-reader" title="Omniscient Reader">
                    <img src="/covers/orv.jpg" />
                    <span class="title">Omniscient Reader</span>
                  </a>
                </div>
              </div>
            </body></html>
        """.trimIndent()

        val searchHtml = """
            <html><body>
              <div class="search-results">
                <div class="novel-card">
                  <a href="/novel/solo-leveling"><span class="title">Solo Leveling</span></a>
                  <img src="/covers/sl.jpg" />
                </div>
              </div>
            </body></html>
        """.trimIndent()

        val novelHtml = """
            <html><body>
              <h1 class="novel-title">Solo Leveling</h1>
              <img class="novel-cover" src="/covers/sl.jpg" />
              <div class="author">Chugong</div>
              <div class="status">Completed</div>
              <div class="genres"><a>Action</a><a>Fantasy</a></div>
              <div class="summary"><p>E-rank hunter becomes the Shadow Monarch.</p></div>
              <ul class="chapters">
                <li><a href="/novel/solo-leveling/ch-1">Chapter 1</a><span class="date">2 days ago</span></li>
                <li><a href="/novel/solo-leveling/ch-2">Chapter 2</a><span class="date">2024-01-15</span></li>
              </ul>
            </body></html>
        """.trimIndent()

        val chapterHtml = """
            <html><body>
              <div id="chapter-content">
                <div class="ads">Remove this ad</div>
                <p>Arise.</p>
                <p>Shadow extraction succeeded.</p>
              </div>
            </body></html>
        """.trimIndent()

        // Queue responses for: popularNovels, searchNovels, parseNovel, parseChapter
        server.enqueue(MockResponse().setResponseCode(200).setBody(popularHtml))
        server.enqueue(MockResponse().setResponseCode(200).setBody(searchHtml))
        server.enqueue(MockResponse().setResponseCode(200).setBody(novelHtml))
        server.enqueue(MockResponse().setResponseCode(200).setBody(chapterHtml))

        val pluginScript = """
            Object.defineProperty(exports, "__esModule", { value: true });
            var fetchLib = require("@libs/fetch");
            var cheerio = require("cheerio");
            var novelStatus = require("@libs/novelStatus");
            var filterInputs = require("@libs/filterInputs");
            var storageLib = require("@libs/storage");
            var dayjs = require("dayjs");
            var urlencode = require("urlencode");
            var htmlparser2 = require("htmlparser2");

            function TestPlugin() {
                this.id = "testSite";
                this.name = "Test Site";
                this.icon = "src/en/testsite/icon.png";
                this.site = "$baseUrl";
                this.version = "1.0.0";
                this.filters = {
                    sort: {
                        label: "Sort By",
                        type: filterInputs.FilterTypes.Picker,
                        value: "popular",
                        options: [
                            { label: "Popular", value: "popular" },
                            { label: "Latest", value: "latest" }
                        ]
                    },
                    includeCompleted: {
                        label: "Completed Only",
                        type: filterInputs.FilterTypes.Switch,
                        value: false
                    }
                };
            }

            TestPlugin.prototype.popularNovels = function(pageNo, options) {
                var sort = (options && options.filters && options.filters.sort) ? options.filters.sort.value : "popular";
                var url = this.site + "/list?page=" + pageNo + "&sort=" + sort;
                storageLib.storage.set("lastSort", sort);
                return fetchLib.fetchApi(url).then(function(res) {
                    return res.text();
                }).then(function(body) {
                    var $ = cheerio.load(body);
                    var novels = [];
                    $(".novel-card").each(function(_, el) {
                        var a = $(el).find("a");
                        novels.push({
                            name: a.find(".title").text().trim(),
                            path: a.attr("href"),
                            cover: $(el).find("img").attr("src")
                        });
                    });
                    return novels;
                });
            };

            TestPlugin.prototype.searchNovels = function(searchTerm, pageNo) {
                var q = urlencode.encode(searchTerm);
                var url = this.site + "/search?q=" + q + "&page=" + pageNo;
                return fetchLib.fetchText(url).then(function(body) {
                    var $ = cheerio.load(body);
                    return $(".novel-card").map(function(_, el) {
                        return {
                            name: $(el).find(".title").text().trim(),
                            path: $(el).find("a").attr("href"),
                            cover: $(el).find("img").attr("src")
                        };
                    }).get();
                });
            };

            TestPlugin.prototype.parseNovel = function(novelPath) {
                var url = this.site + novelPath;
                return fetchLib.fetchText(url).then(function(body) {
                    var $ = cheerio.load(body);
                    var genres = $(".genres a").map(function(_, el) { return $(el).text().trim(); }).get().join(",");
                    var chapters = [];
                    $("ul.chapters li").each(function(idx, el) {
                        var rawDate = $(el).find(".date").text().trim();
                        var parsedDate = rawDate.indexOf("ago") !== -1
                            ? dayjs().subtract(2, "days").format("LL")
                            : dayjs(rawDate).format("YYYY-MM-DD");
                        chapters.push({
                            name: $(el).find("a").text().trim(),
                            path: $(el).find("a").attr("href"),
                            releaseTime: parsedDate,
                            chapterNumber: idx + 1
                        });
                    });
                    return {
                        name: $(".novel-title").text().trim(),
                        path: novelPath,
                        cover: $(".novel-cover").attr("src"),
                        author: $(".author").text().trim(),
                        status: novelStatus.NovelStatus.Completed,
                        genres: genres,
                        summary: $(".summary").text().trim(),
                        chapters: chapters
                    };
                });
            };

            TestPlugin.prototype.parseChapter = function(chapterPath) {
                var url = this.site + chapterPath;
                return fetchLib.fetchText(url).then(function(body) {
                    var $ = cheerio.load(body);
                    $("#chapter-content .ads").remove();
                    var content = $("#chapter-content").html() || "";
                    // Also verify htmlparser2 works
                    var tags = [];
                    var parser = new htmlparser2.Parser({
                        onopentag: function(name) { tags.push(name); }
                    });
                    parser.write(content);
                    parser.end();
                    return content.trim();
                });
            };

            exports.default = new TestPlugin();
        """.trimIndent()

        val kit = LNReaderKit()
        val plugin = kit.loadPluginFromScript(pluginScript)

        assertEquals("testSite", plugin.id)
        assertEquals("Test Site", plugin.name)
        assertEquals("1.0.0", plugin.version)
        assertEquals(2, plugin.filters.size)
        assertTrue(plugin.filters["sort"] is PluginFilter.Picker)
        assertEquals(FilterType.SWITCH, plugin.filters["includeCompleted"]?.type)

        // 1. popularNovels
        val popular = plugin.popularNovels(
            pageNo = 1,
            options = PopularNovelsOptions(
                filters = mapOf("sort" to FilterValue.Picker("latest"))
            )
        )
        assertEquals(2, popular.size)
        assertEquals("Solo Leveling", popular[0].name)
        assertEquals("/novel/solo-leveling", popular[0].path)
        assertEquals("/covers/sl.jpg", popular[0].cover)
        assertEquals("latest", kit.config.storage.get("testSite", "lastSort"))

        val popReq = server.takeRequest()
        assertEquals("/list?page=1&sort=latest", popReq.path)

        // 2. searchNovels
        val searchResults = plugin.searchNovels("solo leveling", 1)
        assertEquals(1, searchResults.size)
        assertEquals("Solo Leveling", searchResults[0].name)
        val searchReq = server.takeRequest()
        assertEquals("/search?q=solo%20leveling&page=1", searchReq.path)

        // 3. parseNovel
        val novel = plugin.parseNovel("/novel/solo-leveling")
        assertEquals("Solo Leveling", novel.name)
        assertEquals("Chugong", novel.author)
        assertEquals(NovelStatus.COMPLETED, novel.status)
        assertEquals("Action,Fantasy", novel.genres)
        assertEquals("E-rank hunter becomes the Shadow Monarch.", novel.summary)
        assertEquals(2, novel.chapters.size)
        assertEquals("Chapter 1", novel.chapters[0].name)
        assertEquals(1.0, novel.chapters[0].chapterNumber)
        assertEquals("2024-01-15", novel.chapters[1].releaseTime)
        server.takeRequest()

        // 4. parseChapter
        val chapterHtmlOut = plugin.parseChapter("/novel/solo-leveling/ch-1")
        assertTrue(chapterHtmlOut.contains("<p>Arise.</p>"))
        assertTrue(!chapterHtmlOut.contains("Remove this ad"))

        // 5. resolveUrl
        assertEquals("$baseUrl/novel/solo-leveling", plugin.resolveUrl("/novel/solo-leveling"))

        // 6. default imageRequestInit User-Agent
        assertEquals(
            LNReaderConfig.DEFAULT_USER_AGENT,
            plugin.imageRequestInit?.headers?.get("User-Agent")
        )

        plugin.close()
    }

    @Test
    fun `supports pluginSettings, aes, utils, defaultCover, raw storage, webStorage, and webview hooks`() = runTest {
        val baseUrl = server.url("/").toString().trimEnd('/')
        server.enqueue(MockResponse().setResponseCode(403).setBody("Just a moment... cf-browser-verification"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("passed-challenge"))

        var challengeVerifiedUrl: String? = null
        val storage = InMemoryPluginStorage()
        storage.setLocalStorage("parityPlugin", mapOf("authToken" to "tok_123"))
        storage.setSessionStorage("parityPlugin", mapOf("sessId" to "sess_456"))

        val kit = LNReaderKit(
            LNReaderConfig(
                storage = storage,
                webviewFetchHandler = WebviewFetchHandler { url, _, _ ->
                    WebviewFetchResult(ok = true, url = url, html = "<p>from-webview</p>", title = "WV")
                },
                challengeHandler = ChallengeHandler { url, _ ->
                    challengeVerifiedUrl = url
                    true
                },
            )
        )

        val script = """
            var fetchLib = require("@libs/fetch");
            var aes = require("@libs/aes");
            var utils = require("@libs/utils");
            var storageLib = require("@libs/storage");
            var defaultCover = require("@libs/defaultCover").defaultCover;

            function ParityPlugin() {
                this.id = "parityPlugin";
                this.name = "Parity Plugin";
                this.icon = "icon.png";
                this.site = "$baseUrl";
                this.version = "1.0.0";
                this.webStorageUtilized = true;
                this.pluginSettings = {
                    hideLocked: { label: "Hide Locked", type: "Switch", value: true },
                    serverUrl: { label: "Server URL", type: "Text", value: "https://komga.local" }
                };
            }

            ParityPlugin.prototype.parseChapter = async function(path) {
                var key = utils.utf8ToBytes("0123456789abcdef");
                var iv = utils.utf8ToBytes("abcdef012345");
                var cipher = aes.gcm(key, iv);
                var encrypted = cipher.encrypt(utils.utf8ToBytes("hello-aes"));
                var decrypted = utils.bytesToUtf8(cipher.decrypt(encrypted));

                storageLib.storage.set("itemKey", "itemVal");
                var rawItem = storageLib.storage.get("itemKey", true);
                var ls = storageLib.localStorage.get();
                var ss = storageLib.sessionStorage.get();

                var wv = await fetchLib.fetchViaWebview(this.site + "/wv");
                var challengeText = await fetchLib.fetchText(this.site + "/protected");

                return JSON.stringify({
                    decrypted: decrypted,
                    defaultCover: defaultCover,
                    rawValue: rawItem && rawItem.value,
                    hasCreated: Boolean(rawItem && rawItem.created),
                    lsToken: ls && ls.authToken,
                    ssId: ss && ss.sessId,
                    wvHtml: wv && wv.html,
                    challengeText: challengeText
                });
            };

            exports.default = new ParityPlugin();
        """.trimIndent()

        val plugin = kit.loadPluginFromScript(script)
        assertEquals(2, plugin.pluginSettings.size)
        val hideLocked = plugin.pluginSettings["hideLocked"] as PluginSetting.Switch
        assertTrue(hideLocked.defaultValue)
        val serverUrl = plugin.pluginSettings["serverUrl"] as PluginSetting.Text
        assertEquals("https://komga.local", serverUrl.defaultValue)
        assertTrue(plugin.webStorageUtilized)

        val out = plugin.parseChapter("/any")
        assertTrue(out.contains("\"decrypted\":\"hello-aes\""))
        assertTrue(out.contains("coverNotAvailable.webp?raw=true"))
        assertTrue(out.contains("\"rawValue\":\"itemVal\""))
        assertTrue(out.contains("\"hasCreated\":true"))
        assertTrue(out.contains("\"lsToken\":\"tok_123\""))
        assertTrue(out.contains("\"ssId\":\"sess_456\""))
        assertTrue(out.contains("\"wvHtml\":\"<p>from-webview</p>\""))
        assertTrue(out.contains("\"challengeText\":\"passed-challenge\""))
        assertEquals("$baseUrl/protected", challengeVerifiedUrl)

        plugin.close()
    }
}
