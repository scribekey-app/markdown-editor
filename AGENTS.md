# Markdown Editor Agent Guide

## Repository layout

- `:core` — Kotlin Multiplatform Markdown parser, offset mapping, and pure editor actions (`jvm`, `macosArm64`, `iosArm64`, `iosSimulatorArm64`, `linuxX64`).
- `:editor-android` — Android Compose editor library over `:core`.

## Local verification commands

Run this command from the repository root to match `.github/workflows/ci.yml`:

```sh
./gradlew :core:jvmTest :core:linuxX64Test :editor-android:testDebugUnitTest :editor-android:assembleDebug
```

### Local macOS tests (macOS hardware only)

Linux CI runners cannot execute Apple binaries. On macOS, also run:

```sh
./gradlew :core:macosArm64Test
```

### Environment notes

- The Android build requires an Android SDK configured via `ANDROID_HOME` or `sdk.dir` in `local.properties`.
- If Maven Central or the Gradle Plugin Portal returns HTTP 429 on shared egress, pass `--init-script gradle/mirrors-first.init.gradle.kts` to `./gradlew`.
- Every commit must carry a Developer Certificate of Origin sign-off (`git commit -s`); see `CONTRIBUTING.md`.
