plugins {
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0"
    alias(libs.plugins.android.application)
}

android {
    namespace = "io.nuvia.tv"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    buildFeatures { compose = true }

    defaultConfig {
        applicationId = "io.nuvia.tv"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0-alpha.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    val validationStore = providers.environmentVariable("NUVIA_KEYSTORE_PATH").orNull
    val validationPassword = providers.environmentVariable("NUVIA_KEYSTORE_PASSWORD").orNull
    val validationAlias = providers.environmentVariable("NUVIA_KEY_ALIAS").orNull
    val validationRequested = listOf(validationStore, validationPassword, validationAlias).any { it != null }
    if (validationRequested) {
        require(listOf(validationStore, validationPassword, validationAlias).all { !it.isNullOrBlank() }) {
            "Incomplete validation signing configuration"
        }
        signingConfigs.create("validation") {
            storeFile = file(requireNotNull(validationStore))
            storePassword = validationPassword
            keyAlias = validationAlias
            keyPassword = validationPassword
            storeType = "PKCS12"
        }
    }
    val validationVersion = providers.gradleProperty("nuviaValidationVersionCode").orNull
    if (validationVersion != null) {
        require(validationRequested) { "Validation version requires signing" }
        defaultConfig.versionCode = validationVersion.toInt().also { require(it in 1..2) }
        defaultConfig.versionName = "0.1.0-alpha.validation.$validationVersion"
    }
    buildTypes {
        release {
            if (validationRequested) signingConfig = signingConfigs.getByName("validation")
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}


dependencies {
    implementation(libs.datastore.preferences)
    implementation(project(":design:bridge"))
    implementation(project(":feature:home"))
    implementation(project(":feature:apps"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:live"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation(project(":core:model"))
    implementation(project(":platform:android"))
    implementation(project(":feature:diagnostics"))
    implementation(project(":feature:provisioning"))
    implementation(libs.kotlinx.coroutines.android)
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit:${libs.versions.kotlin.get()}")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}

