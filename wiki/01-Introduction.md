# 01. Introduction

**LNReaderKit** (`com.lnreader.kit`) enables Android Kotlin applications to browse, search, fetch metadata, and read light novels using the community-maintained **LNReader/lnreader-plugins** ecosystem without needing a full React Native / WebView runtime.

## Key Capabilities

- **Repository Discovery**: Fetches and parses `plugins.min.json` manifests from `LNReader/lnreader-plugins` or any compatible custom repository URL.
- **Disk Caching**: Caches downloaded `.js` plugin bundles by `id` and `version` so plugins load offline or without repeated GitHub downloads.
- **QuickJS Execution**: Executes compiled CommonJS plugins using `io.github.dokar3:quickjs-kt` with full ES2023 support (`/u` regexes, `async`/`await`, native `Promise`, optional chaining, nullish coalescing).
- **Native Android Bridges**:
  - **OkHttp** for `@libs/fetch` (`fetchApi`, `fetchText`, `fetchFile`, `fetch`, `Headers`, `FormData`)
  - **Jsoup** for `cheerio` and `htmlparser2`
  - **Java Crypto** for Base64, URL encoding, and AES-GCM helpers
- **Typed Kotlin API**: Exposes `suspend` methods returning strongly-typed Kotlin data classes (`NovelItem`, `SourceNovel`, `ChapterItem`, `SourcePage`, `PluginFilter`).
