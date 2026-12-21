# Contributing

## Sign your commits

Every commit carries a [Developer Certificate of Origin](https://developercertificate.org/) sign-off:
a `Signed-off-by` line with your name and an email you can be reached at. `git commit -s` adds it.
By signing off you certify that you wrote the change, or have the right to submit it under this
repository's licence.

## Licence

Code in this repository is licensed under the Apache License 2.0 (`LICENSE`). The CommonMark and
GitHub Flavored Markdown spec files under `core/src/commonTest/resources/markdown-spec/` are test
data under CC-BY-SA 4.0, as their `NOTICE.md` says, and are not covered by `LICENSE`.

## Build and test

Unit tests, Android debug build, Android Lint and Detekt (matches `.github/workflows/ci.yml`):

```sh
./gradlew \
  :core:jvmTest :core:linuxX64Test \
  :editor-android:testDebugUnitTest :editor-android:assembleDebug \
  :editor-android:lintDebug \
  :core:detekt :editor-android:detekt
```

On macOS, also run the macOS native tests locally:

```sh
./gradlew :core:macosArm64Test
```

The Android build needs an Android SDK, named by `ANDROID_HOME` or `sdk.dir` in `local.properties`.
If Maven Central returns HTTP 429 on a shared network, pass `--init-script gradle/mirrors-first.init.gradle.kts`.
