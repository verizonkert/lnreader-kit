# 03. Installation & Setup

## Requirements

- **Android**: `minSdk = 24`, `compileSdk = 35`
- **Java / JVM**: Java 17
- **Kotlin**: `2.4.21` (matching `quickjs-kt:1.1.3`)

## Gradle Setup

Include `:lnreader-kit` in `settings.gradle.kts` (or publish to Maven Local via `:lnreader-kit:publishToMavenLocal`):

```kotlin
// settings.gradle.kts
include(":lnreader-kit")
```

```kotlin
// app/build.gradle.kts
dependencies {
    implementation(project(":lnreader-kit"))
}
```

If you run JVM unit tests in a module that exercises QuickJS, also include the JVM native artifact:

```kotlin
testImplementation("io.github.dokar3:quickjs-kt-jvm:1.1.3")
```

## Permissions & ProGuard

The library manifest declares `android.permission.INTERNET`. Consumer ProGuard rules (`consumer-rules.pro`) are bundled automatically and preserve `com.dokar.quickjs.**` and `com.lnreader.kit.runtime.**`.
