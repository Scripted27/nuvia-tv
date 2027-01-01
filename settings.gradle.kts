pluginManagement {
    repositories { google(); gradlePluginPortal(); mavenCentral() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "nuvia-tv"
include(":core:model")
// Android modules need an SDK to configure. They are included when one is
// present (ANDROID_HOME / ANDROID_SDK_ROOT / local.properties) so the
// pure-Kotlin core:model CI stays green on runners without Android.
// Architect (M0/M6) to ratify: unconditional include once CI sets up the SDK.
val hasAndroidSdk = System.getenv("ANDROID_HOME") != null ||
    System.getenv("ANDROID_SDK_ROOT") != null ||
    file("local.properties").exists()
if (hasAndroidSdk) {
    include(":platform:android", ":app")
}
