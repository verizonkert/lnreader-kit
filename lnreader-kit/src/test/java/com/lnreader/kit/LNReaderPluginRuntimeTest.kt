package com.lnreader.kit

import com.lnreader.kit.model.FilterType
import com.lnreader.kit.model.FilterValue
import com.lnreader.kit.model.NovelStatus
import com.lnreader.kit.model.PluginFilter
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

        plugin.close()
    }
}
