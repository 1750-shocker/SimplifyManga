# AGENTS.md

## Scope
- This repo is a single-module Android app. The only included Gradle module is `:app` (`settings.gradle.kts`).
- Current executable app entrypoint is `app/src/main/java/com/freddy1750/simplifymanga/MainActivity.kt` and the launcher activity is declared in `app/src/main/AndroidManifest.xml`.
- The codebase is still close to the default Compose template. Do not assume OCR, overlay, service, or screenshot code exists just because root `.md` planning docs describe it.

## Verified Commands
- Build debug APK: `./gradlew app:assembleDebug`
- Run all local unit tests: `./gradlew app:testDebugUnitTest`
- Run all unit tests across variants: `./gradlew test`
- Run Android lint for the app: `./gradlew app:lintDebug`
- Run instrumentation tests on a connected device/emulator: `./gradlew app:connectedDebugAndroidTest`
- CI currently runs only `./gradlew test` and `./gradlew assembleDebug` in that order (`.github/workflows/android-ci.yml`).

## Toolchain
- Use JDK 11. Both the README and CI pin Java 11.
- `compileSdk` is Android API `36` with `minorApiLevel = 1`; `minSdk = 24`; `targetSdk = 36` (`app/build.gradle.kts`).
- Gradle wrapper is pinned to `9.4.1` (`gradle/wrapper/gradle-wrapper.properties`).

## Dependency And Build Conventions
- Dependency versions and plugin versions are managed through `gradle/libs.versions.toml`. Prefer adding versions there instead of hardcoding versions in module build files.
- Root `build.gradle.kts` applies plugins via version-catalog aliases. Follow that pattern for new plugins.
- `settings.gradle.kts` sets `repositoriesMode = FAIL_ON_PROJECT_REPOS`; do not add ad-hoc repositories inside module build files.
- Current repositories are only `google()` and `mavenCentral()`.

## Tests And Verification
- There is one host-side sample unit test under `app/src/test/...` and one sample instrumentation test under `app/src/androidTest/...`; no richer automated coverage is present yet.
- If you change app behavior, prefer at least `app:testDebugUnitTest`; run `app:connectedDebugAndroidTest` only when a device/emulator is available.

## Source Layout
- App code lives under `app/src/main/java/com/freddy1750/simplifymanga`.
- The only notable package split today is `ui/theme/` for Compose theme files.
- Standard Android resources live under `app/src/main/res`.

## Planning Docs
- `新项目OpenCode上下文Prompt.md` and `新项目技术方案-PaddleOCR-OpenCC.md` describe intended future architecture for a manga OCR/translation app.
- Treat those files as product/architecture intent, not as evidence that the implementation already exists. Verify against Gradle config and actual source before extending or refactoring.
