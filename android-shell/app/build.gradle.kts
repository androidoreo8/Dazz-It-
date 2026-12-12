plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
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
        buildTypes.getByName("debug").applicationIdSuffix = ".library"
        defaultConfig.manifestPlaceholders["displayName"] = "Dazz-It Library"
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
    // UniFFI's generated Kotlin talks to Rust through JNA.
    implementation("net.java.dev.jna:jna:5.14.0@aar")
}
