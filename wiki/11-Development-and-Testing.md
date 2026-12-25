# 11. Development & Testing

## Running Unit Tests

```powershell
.\gradlew.bat :lnreader-kit:testDebugUnitTest --no-daemon
```

This runs offline unit tests using `MockWebServer`:
- `PluginRepositoryTest`: Manifest parsing (`plugins.min.json`) and `.js` disk caching.
- `LNReaderPluginRuntimeTest`: End-to-end CommonJS plugin execution (`popularNovels`, `searchNovels`, `parseNovel`, `parseChapter`, `filters`, `storage`, `dayjs`, `urlencode`, `htmlparser2`, `resolveUrl`).

## Building the Release AAR

```powershell
.\gradlew.bat :lnreader-kit:assembleRelease --no-daemon
```

## All Plugins Compatibility Test

`AllPluginsCompatibilityTest` fetches all **389** plugins from `LNReader/lnreader-plugins`, loads each in QuickJS, and runs `popularNovels(1)`:

```powershell
.\gradlew.bat :lnreader-kit:testDebugUnitTest -DtestLivePlugins=true --tests com.lnreader.kit.AllPluginsCompatibilityTest --no-daemon
```

### Observed QuickJS Compatibility Results (389 Plugins)

- **Loaded & Initialized**: **389 / 389 (100%)** (`0` load failures)
- **`popularNovels(1)` Returned Novels**: **183**
- **`popularNovels(1)` Empty List**: **55**
- **External Network / SSL / Site / Anti-bot Errors**: **151** (Cloudflare/Captcha, expired/mismatched SSL certs, dead DNS hosts, HTTP 4xx/5xx)
