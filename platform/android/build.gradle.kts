plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.nuvia.tv.platform"
    compileSdk = 36

    defaultConfig {
        minSdk = 24
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}


dependencies {
    implementation(project(":core:model"))
    // NUV-LUM-007 INT-V34 step 03: platform implements the diagnostics and
    // provisioning contracts owned by Lumo. Both modules are pure Kotlin,
    // already included unconditionally in settings.gradle.kts; no cycle.
    implementation(project(":feature:diagnostics"))
    implementation(project(":feature:provisioning"))
    implementation(libs.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit:${libs.versions.kotlin.get()}")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}

