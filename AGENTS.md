# Markdown Editor Agent Guide

## Repository layout

- `:core` — Kotlin Multiplatform Markdown parser, offset mapping, and pure editor actions (`jvm`, `macosArm64`, `iosArm64`, `iosSimulatorArm64`, `linuxX64`).
- `:editor-android` — Android Compose editor library over `:core`.

## Local verification commands

Run this command from the repository root to match `.github/workflows/ci.yml`:

```sh
LANG=C.UTF-8 LC_ALL=C.UTF-8 ./gradlew \
  :core:jvmTest :core:linuxX64Test \
  :editor-android:testDebugUnitTest :editor-android:assembleDebug \
  :editor-android:lintDebug \
  :core:detekt :editor-android:detekt \
  --continue
```

When editing GitHub Actions workflows, also lint them locally to match CI's pinned `actionlint` step:

```sh
find .github/workflows -maxdepth 1 \( -name '*.yml' -o -name '*.yaml' \) ! -name '*.lock.yml' -exec actionlint {} +
```

### Local macOS tests (macOS hardware only)

Linux CI runners cannot execute Apple binaries. On macOS, also run:

```sh
./gradlew :core:macosArm64Test
```

### Environment notes

- The Android tasks require JDK 21 and an Android SDK configured via `ANDROID_HOME` or `sdk.dir` in `local.properties`.
- If Maven Central or the Gradle Plugin Portal returns HTTP 429 on shared egress, pass `--init-script gradle/mirrors-first.init.gradle.kts` to `./gradlew`.
- Every commit must carry a Developer Certificate of Origin sign-off (`git commit -s`); see `CONTRIBUTING.md`.

## Static analysis and lint guardrails

- **Android Lint**: Configured in `editor-android/build.gradle.kts` with `abortOnError = true` and HTML/XML reports written to `editor-android/build/reports/`.
- **Detekt**: Configured in both `:core` and `:editor-android` using the shared ruleset at `config/detekt/detekt.yml` (aligned with `kotlin.code.style=official` in `gradle.properties`). Generated sources under `build/generated/` (including `generateMarkdownSpecExamples` output in `core/build/generated/markdownSpecExamples/kotlin`) are excluded from Detekt analysis.
- Do not disable lint checks, weaken Detekt rules, or add `continue-on-error: true` to test/lint CI steps. Fix violations directly rather than suppressing them globally.
