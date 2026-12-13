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

```sh
./gradlew :core:jvmTest :core:macosArm64Test :editor-android:testDebugUnitTest
```

The Android build needs an Android SDK, named by `ANDROID_HOME` or `sdk.dir` in `local.properties`.
