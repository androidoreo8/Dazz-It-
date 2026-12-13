plugins {
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    buildFeatures { compose = true }
    namespace = "app.dazzit.player"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.dazzit.player"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.0.1"
        // P0 builds only 64-bit ARM (nearly all modern phones and DAPs).
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    buildTypes {
        release { isMinifyEnabled = false }
    }
    // Optional side-by-side hardware test build. Leave the normal ID unchanged.
    if (providers.gradleProperty("dazzitLab").isPresent) {
        buildTypes.getByName("debug").applicationIdSuffix = ".lyricstest"
        defaultConfig.manifestPlaceholders["displayName"] = "Dazz-It Lyrics Test"
    } else {
        defaultConfig.manifestPlaceholders["displayName"] = "@string/app_name"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    sourceSets {
        // Kotlin code generated from rust-core/src/api.rs by scripts/gen-bindings.sh
        getByName("main").java.srcDir("src/generated/kotlin")
    }
}

dependencies {
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation("junit:junit:4.13.2")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.material3:material3")
    // UniFFI's generated Kotlin talks to Rust through JNA.
    implementation("net.java.dev.jna:jna:5.14.0@aar")
}
