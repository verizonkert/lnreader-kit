# 06. Host API Bindings

`QuickJsLNReaderPlugin` exposes Kotlin host services to JavaScript through five namespace bindings.

## `HttpBridge` (`__fetchBridge`)

Executes HTTP requests on `Dispatchers.IO` via `OkHttpClient`:
- Merges default mobile headers (`User-Agent`, `Accept`, `Accept-Language`, `Sec-Fetch-Mode`, `Connection`).
- Supports `GET`, `POST`, `PUT`, `PATCH`, `DELETE`, `HEAD`.
- Supports raw string bodies, `URLSearchParams`, and `FormData` (`MultipartBody`).
- Returns `{ status, statusText, ok, url, headers, bodyBase64 }` so `Response.text()`, `Response.json()`, and `fetchText(..., encoding)` decode any charset cleanly.

## `CheerioBridge` (`__cheerioBridge`)

Handle-based Jsoup DOM engine:
- Assigns integer IDs to parsed `Document` and `Element` nodes.
- Supports CSS selection (`select`, `find`), content extraction (`text`, `html`, `outerHtml`, `attr`, `prop`, `val`, `data`), traversal (`parent`, `parents`, `closest`, `children`, `next`, `prev`, `siblings`, `first`, `last`, `eq`, `slice`, `end`), filtering (`filter`, `not`, `isMatch`), mutation (`remove`, `empty`, `append`, `prepend`, `replaceWith`, `clone`), DOM node properties (`el.attribs`, `el.name`), and `walkHtml` for `htmlparser2`.

## `CryptoBridge` (`__cryptoBridge`)

Provides Base64 encode/decode (`okio.ByteString`), charset decoding (`decodeBase64WithEncoding`), `URLEncoder`/`URLDecoder`, and AES-GCM helpers (`javax.crypto.Cipher`).

## `__storageBridge` & `__callBridge`

- `__storageBridge` delegates `@libs/storage` calls to `PluginStorage` scoped by `pluginId`.
- `__callBridge` resolves/rejects `CompletableDeferred<String>` promises for async plugin methods.
