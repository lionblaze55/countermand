// The Android app: the game view, touch, and the buttons around the board.
// The game itself (rules, bots, models, renderer, what a finger does) is in :core.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "io.github.lionblaze55.countermand"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.lionblaze55.countermand"
        minSdk = 26
        targetSdk = 35
        // the browser-based builds went up to code 2 (2.0.0); this one installs over them
        // Version names are plain numbers: the updater compares them number by number.
        versionCode = 25
        versionName = "3.11.0"
    }

    // Release signing. The keystore comes through environment variables; without them the release build is
    // left unsigned, and is signed afterwards with apksigner.
    val ksFile = System.getenv("COUNTERMAND_KEYSTORE")?.let { file(it) }?.takeIf { it.exists() }
    signingConfigs {
        if (ksFile != null) create("release") {
            storeFile = ksFile
            storePassword = System.getenv("COUNTERMAND_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("COUNTERMAND_KEY_ALIAS")
            keyPassword = System.getenv("COUNTERMAND_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            // Not shrunk yet: the previews go out without having run on a phone first, so they ship the
            // same code the tests ran. Turn on once a shrunk build has been tried on a device.
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    // the screens, which the desktop preview (and later the Linux version) is built from too
    sourceSets["main"].kotlin.srcDir("../shared/src/main/kotlin")
    // files every version ships (the display font)
    sourceSets["main"].assets.srcDir("../shared/src/main/assets")
    buildFeatures { compose = true; buildConfig = true }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
