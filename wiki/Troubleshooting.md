# Troubleshooting

## `UnsatisfiedLinkError` in JVM Unit Tests

If you run unit tests on desktop JVM (Windows/macOS/Linux), make sure `testImplementation("io.github.dokar3:quickjs-kt-jvm:1.1.3")` is included in your module's `build.gradle.kts`.

## Kotlin Metadata Version Mismatch

`quickjs-kt:1.1.3` is compiled with Kotlin `2.4.x`. Ensure your project uses Kotlin `2.4.21` (as configured in `gradle/libs.versions.toml`) and uses `kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }` instead of the removed `kotlinOptions` block.

## Cloudflare / 403 / Empty Content

Headless `OkHttp` cannot solve interactive Cloudflare Turnstile or Captcha challenges. If a plugin rejects with `"Cloudflare"`, `"Captcha"`, or `"open in webview"`, open the `plugin.site` URL in an Android `WebView`, let the user complete the challenge, and sync `CookieManager` cookies into your `OkHttpClient`'s `CookieJar`.
