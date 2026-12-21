# Agent Guidelines

This repository contains the standalone Markdown editor library:
- `:core` — Kotlin Multiplatform Markdown parser, offset mapping, and pure edits.
- `:editor-android` — Android Jetpack Compose editor styling, input transformations, and gestures.

## Local verification (CI parity)

Before pushing changes or opening a pull request, run the exact verification suite executed by `.github/workflows/ci.yml`:

```sh
LANG=C.UTF-8 LC_ALL=C.UTF-8 ./gradlew \
  :core:jvmTest :core:linuxX64Test \
  :editor-android:testDebugUnitTest :editor-android:assembleDebug \
  :editor-android:lintDebug \
  :core:detekt :editor-android:detekt \
  --continue
```

On Apple Silicon macOS, also run `:core:macosArm64Test` (Linux hosts skip Apple native test tasks).

The Android tasks require JDK 21 and an Android SDK configured via `ANDROID_HOME` or `sdk.dir` in `local.properties`.

## Static analysis and lint guardrails

- **Android Lint**: Configured in `editor-android/build.gradle.kts` with `abortOnError = true` and HTML/XML reports written to `editor-android/build/reports/`.
- **Detekt**: Configured in both `:core` and `:editor-android` using the shared ruleset at `config/detekt/detekt.yml` (aligned with `kotlin.code.style=official` in `gradle.properties`). Generated sources under `build/generated/` (including `generateMarkdownSpecExamples` output in `core/build/generated/markdownSpecExamples/kotlin`) are excluded from Detekt analysis.
- Do not disable lint checks, weaken Detekt rules, or add `continue-on-error: true` to test/lint CI steps. Fix violations directly rather than suppressing them globally.

## Commits

Every commit must include a Developer Certificate of Origin sign-off (`git commit -s`), as required by `CONTRIBUTING.md`.
