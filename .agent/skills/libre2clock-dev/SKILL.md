---
name: libre2clock-dev
description: >-
  General development workflow, build/test commands, and bilingual string rules
  for Libre2Clock (Android Kotlin + Jetpack Compose). Activate when editing any
  Kotlin file, adding user-facing strings, or running Gradle builds/tests.
---

# Libre2Clock Development Workflow

## 1. Locate & Read Economically
- Use `grep -rn` to locate target composables, ViewModels, processors, or string keys before reading files.
- Read only the relevant line range rather than entire large files (`InsulinScreen.kt`, `DashboardScreen.kt`, `SettingsViewModel.kt`).

## 2. Localization (EN + ES)
- Every new user-facing string MUST be added to **both**:
  - `app/src/main/res/values/strings.xml`
  - `app/src/main/res/values-es/strings.xml`
- Use `formatted="false"` on `<string>` entries containing literal `%` signs (e.g., `+20%`) when combined with format specifiers like `%1$s`.

## 3. Pre-Push Verification (Errors & Warnings)
Always compile, test, and check for warnings before pushing:

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew compileDebugKotlin
./gradlew testDebugUnitTest --tests "com.tonio.libre2clock.GlucoseAndInsulinProcessorTest"
./gradlew lintDebug
```

- If modifying `libs.versions.toml`, `build.gradle.kts`, or Compose/R8 settings, also verify the release mapping task:
  ```bash
  ./gradlew :app:produceReleaseComposeMapping
  ```
- **CI Gradle Cache Tip**: If GitHub Actions (`build-release.yml`) fails to resolve a recently published Maven Central artifact (like `org.jetbrains.kotlin:compose-group-mapping`), ensure `--refresh-dependencies` is passed to `./gradlew` or clear the GitHub Actions Gradle cache.

Note: Gradle may require `BypassSandbox: true` if `~/.gradle/wrapper/dists` lock files are restricted.
