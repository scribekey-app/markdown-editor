# Markdown spec test data

These files are test data for `MarkdownSpecConformanceTest` (#2087). They are not part of the
shipped app or library, and keep their own licence: **CC BY-SA 4.0**
(https://creativecommons.org/licenses/by-sa/4.0/). They are unchanged copies, downloaded on
22 Nov 2026 and read as data only.

| File | What | Version and date | Source | SHA-256 |
| --- | --- | --- | --- | --- |
| `commonmark-0.31.2-spec.json` | CommonMark spec examples, 652 | 0.31.2, 28 Jan 2024 | https://spec.commonmark.org/0.31.2/spec.json | `d431b29d97b6f73e69d547109cf5081578fac931e72afe95639ebe766c1b2a20` |
| `gfm-spec.txt` | GitHub Flavored Markdown spec, `test/spec.txt` of `github/cmark-gfm`; 24 of its 672 examples are used, the ones tagged with an extension | 0.29, 6 Apr 2019; file last changed 25 Mar 2023 (commit `828322d1`) | https://raw.githubusercontent.com/github/cmark-gfm/master/test/spec.txt | `7d8e5814befec287ac116786d81ff14e0adc9b13295b4494649e995408fd871c` |
| `gfm-extensions.txt` | cmark-gfm extension examples, `test/extensions.txt`; 30 examples | 0.1, 31 Aug 2016; file last changed 20 Jul 2023 (commit `63dd7b72`) | https://raw.githubusercontent.com/github/cmark-gfm/master/test/extensions.txt | `a2a45e98be9fca95f564f927265a0f63beea6cae5369d1cf4bde44caa51b2a3a` |

Authors: John MacFarlane and the CommonMark contributors; GitHub, Inc. for the GFM files.

`generateMarkdownSpecExamples` in `shared/build.gradle.kts` turns them into Kotlin at build time.
