# 12. Security & Limitations

## Sandbox Isolation

- Plugins execute inside an isolated **QuickJS** context with no direct filesystem, reflection, or Android `Context` access.
- Network requests are routed exclusively through `HttpBridge` (`OkHttpClient`), and key-value storage is scoped per `pluginId` via `PluginStorage`.
- Each plugin call is bounded by `LNReaderConfig.jsTimeoutMs` (default `30_000L` ms).

## Known Limitations

1. **Cloudflare / Captcha / `fetchViaWebview`**:
   - `fetchViaWebview` in `lnreader_shims.js` returns `{ ok: false, html: '' }` because QuickJS runs headless without a `WebView`.
   - For Cloudflare-protected sites, configure a custom `OkHttpClient` with a shared `CookieJar` populated from an Android `WebView` challenge screen.
2. **`fetchProto`**:
   - `fetchProto` (gRPC-web / protobufjs) is not currently bridged and rejects with an error if called.
3. **`@libs/aes`**:
   - Binary `Uint8Array` AES-GCM encryption/decryption from JS is not yet bridged; `CryptoBridge` provides the JVM-side primitives.
4. **Native Binaries**:
   - `quickjs-kt` bundles native QuickJS `.so` libraries per Android ABI (use Android App Bundles / ABI splits to minimize download size).
