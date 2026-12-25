# 02. Architecture

LNReaderKit separates **repository management**, **network/DOM host bridges**, and **JavaScript execution** behind a clean Kotlin `suspend` API.

```text
+-------------------------------------------------------------------+
|                        Host Android App                           |
|   LNReaderKit.fetchPlugins() / LNReaderKit.loadPlugin(meta)       |
+---------------------------------+---------------------------------+
                                  |
          +-----------------------+-----------------------+
          v                                               v
+------------------------+                     +--------------------+
|   PluginRepository     |                     | QuickJsLNReader    |
|  - OkHttp manifest     |                     | Plugin             |
|  - Disk .js cache      |                     | - Single-thread    |
+------------------------+                     |   executor         |
                                               | - lnreader_shims.js|
                                               +---------+----------+
                                                         |
              +----------------------+-------------------+------------------+
              v                      v                   v                  v
     +----------------+    +------------------+  +---------------+  +---------------+
     |  HttpBridge    |    |  CheerioBridge   |  | CryptoBridge  |  | PluginStorage |
     |   (OkHttp)     |    | (Jsoup Handles)  |  | (Base64/URL)  |  |  (Key-Value)  |
     +----------------+    +------------------+  +---------------+  +---------------+
```

## Design Highlights

1. **Single-Thread QuickJS Isolation**: Each `QuickJsLNReaderPlugin` owns a dedicated single-thread `ExecutorService` (`lnreader-qjs-<id>`) and `CoroutineDispatcher`.
2. **Non-Blocking I/O**: `@libs/fetch` bridges to an `asyncFunction` in `QuickJsLNReaderPlugin`, executing OkHttp requests on `Dispatchers.IO` while QuickJS suspends cleanly.
3. **Handle-Based DOM**: `CheerioBridge` stores parsed Jsoup `Document` and `Element` instances in a per-plugin map keyed by integer IDs, avoiding JNI object-marshaling overhead.
4. **CompletableDeferred Call Bridge**: Async JS plugin methods resolve via `__callBridge.resolve(callId, json)` / `reject(callId, msg)` into `CompletableDeferred<String>`.
