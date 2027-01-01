plugins { alias(libs.plugins.android.library) }
android {
    namespace = "io.nuvia.tv.design.bridge"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig { minSdk = 24 }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
dependencies {
    api(platform("androidx.compose:compose-bom:2026.12.00"))
    api("io.nuvia:engine-core:0")
    api("io.nuvia:engine-ui:0")
}
