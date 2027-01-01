# Engine baseline (provisional)

Reference: https://github.com/Scripted27/nuvia-design/pull/3

Observed SHA: `6658ddc4e9749450b86eff78d5a60b2d19d5e6a8`.

CI https://github.com/Scripted27/nuvia-design/actions/runs/53145981197 failed at the build/test step; exact cause not established. Standalone CI correction: https://github.com/Scripted27/nuvia-design/pull/4 (merge not assumed).

Declared toolchain: Kotlin 2.5.0, AGP 9.4.1, Gradle 9.9.4, JDK 17, SDK 37.1, minSdk 24. Compatibility remains unverified.

First TV build includes only core:model. With JDK 17 and a verified Gradle installation, run `gradle :core:model:test`. No wrapper has been generated or verified yet.

Before adding the Android host, verify engine build and dependency resolution, pin an approved engine SHA and configure explicit composite dependency substitution. Never resolve a moving branch silently or copy engine source into TV.
