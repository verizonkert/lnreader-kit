# 05. QuickJS Runtime & Shims

LNReader plugins are authored in TypeScript on `LNReader/lnreader-plugins` and pre-compiled into CommonJS `.js` bundles on the `plugins/v3.0.0` branch. `QuickJsLNReaderPlugin` executes those `.js` bundles inside **QuickJS** (`io.github.dokar3:quickjs-kt:1.1.3`).

## Bootstrap Sequence

1. Create a `QuickJs` instance bound to a dedicated single-thread `ExecutorService`.
2. Bind host bridges (`__cheerioBridge`, `__cryptoBridge`, `__fetchBridge`, `__storageBridge`, `__callBridge`).
3. Evaluate `lnreader_shims.js` to register `require(...)` modules and browser/Node globals.
4. Initialize `globalThis.exports = {}` and `globalThis.module = { exports: globalThis.exports }`.
5. Evaluate the plugin `.js` script and extract `module.exports.default || module.exports` into `globalThis.__lnreaderPlugin`.

## Provided CommonJS Modules (`require(...)`)

| Module | Purpose | Backing Implementation |
| --- | --- | --- |
| `@libs/fetch` | `fetchApi`, `fetchText`, `fetchFile`, `fetchViaWebview` | `HttpBridge` (OkHttp) |
| `cheerio` | `load(html)`, `$()` selectors, traversal, DOM mutation | `CheerioBridge` (Jsoup) |
| `@libs/novelStatus` | `NovelStatus` constants | `lnreader_shims.js` |
| `@libs/filterInputs` | `FilterTypes` constants | `lnreader_shims.js` |
| `@libs/storage` | `storage`, `localStorage`, `sessionStorage` | `PluginStorage` |
| `@libs/isAbsoluteUrl` | `isUrlAbsolute(url)` | `lnreader_shims.js` |
| `@libs/defaultCover` | `defaultCover` | `lnreader_shims.js` |
| `@libs/pluginError` | `PluginError`, `checkResponse`, `isChallengeHtml` | `lnreader_shims.js` |
| `@libs/aes` | `gcm` stub | `lnreader_shims.js` |
| `dayjs` | Date parsing, `.subtract()`, `.add()`, `.format()` (`LL`, `YYYY-MM-DD`, etc.) | `lnreader_shims.js` |
| `urlencode` | `encode`, `decode`, `stringify`, `parse` | `CryptoBridge` |
| `htmlparser2` | `Parser` (`onopentag`, `ontext`, `onclosetag`, `onend`) | `CheerioBridge.walkHtml` |

## Global Polyfills

- `fetch`, `Headers`, `FormData`
- `URL`, `URLSearchParams`
- `TextEncoder`, `TextDecoder`, `atob`, `btoa`, `Buffer`
- `Intl.DateTimeFormat`, `Intl.NumberFormat`, `Intl.Collator`
- `setTimeout`, `clearTimeout`, `console`
