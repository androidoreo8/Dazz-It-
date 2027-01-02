plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.google.services) apply false
}

// A legacy Firebase client cannot serve the new application ID. Check the
// Android client field in every supplied variant before enabling the plugin.
val googleConfigs = listOf(
    "google-services.json",
    "src/debug/google-services.json",
    "src/Debug/google-services.json",
    "src/release/google-services.json",
    "src/Release/google-services.json",
).map { file(it) }.filter { it.isFile }
val hasGoogleServicesJson = googleConfigs.isNotEmpty() && googleConfigs.all { config ->
    val json = groovy.json.JsonSlurper().parse(config) as? Map<*, *>
    val clients = json?.get("client") as? List<*>
    clients?.any { client ->
        val info = (client as? Map<*, *>)?.get("client_info") as? Map<*, *>
        val androidClient = info?.get("android_client_info") as? Map<*, *>
        androidClient?.get("package_name") == "app.dazzit.player"
    } == true
}

if (hasGoogleServicesJson) {
    apply(plugin = "com.google.gms.google-services")
}

android {
    val generatedUniffiDir = file("src/generated/kotlin")
    val hasGeneratedUniffi = generatedUniffiDir.exists() &&
        generatedUniffiDir.walkTopDown().any { it.isFile && it.extension == "kt" }
    sourceSets.getByName("main").kotlin.srcDir(
        if (hasGeneratedUniffi) "src/generated/kotlin" else "src/uniffiFallback/kotlin"
    )
    namespace = "app.dazzit.player"
    compileSdk = 36
    // Match CI so AGP can strip native symbols after UniFFI reads the engine.
    ndkVersion = "27.2.12479018"

    androidResources {
        // App strings are English in values/. values-v31 only overrides themes.
        // Add new app translations here when introducing localized resources.
        localeFilters += listOf("en")
    }

    defaultConfig {
        applicationId = "app.dazzit.player"
        // Other ABIs may have JNA libraries but no matching Rust engine.
        if (hasGeneratedUniffi) {
            val nativeAbi = providers.environmentVariable("DAZZIT_ABI").orElse("arm64-v8a").get()
            require(nativeAbi in setOf("arm64-v8a", "armeabi-v7a"))
            ndk { abiFilters += nativeAbi }
        }
        minSdk = 26
        targetSdk = 36
        val origin = providers.environmentVariable("DAZZIT_AUTH_ORIGIN").orNull.orEmpty()
        require(origin.isEmpty() || origin.matches(Regex("https://[a-zA-Z0-9.-]+")))
        buildConfigField("String", "AUTH_ORIGIN", "\"$origin\"")
        // The editable public leaderboard URL must never receive an ID token.
        val matchOrigin = providers.environmentVariable("DAZZ_OFF_ORIGIN").orNull.orEmpty().trimEnd('/')
        require(matchOrigin.isEmpty() || matchOrigin.matches(Regex("https://[a-zA-Z0-9.-]+")))
        buildConfigField("String", "DAZZ_OFF_ORIGIN", "\"${if (hasGoogleServicesJson) matchOrigin else ""}\"")
        val dualLab = hasGeneratedUniffi && providers.gradleProperty("dualDazzLab").orNull == "true"
        buildConfigField("boolean", "DUAL_DAZZ_LAB", dualLab.toString())
        versionCode = 209
        versionName = "2.5.0-beta.2"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        getByName("debug") {
            storeFile = file("${rootDir}/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("debug")
        }
        debug {
            val branch = providers.environmentVariable("GITHUB_HEAD_REF").orNull
            if (branch == "codex/reconcile-audio" || branch == "codex/p6-bpa1-sender" ||
                branch == "codex/library-import-and-player-polish" || branch == "codex/dacit-transport" ||
                branch == "codex/receiver-recovery" || branch == "codex/receiver-controls" || branch == "codex/p8-release-check" || branch == "codex/dazu-v4") {
                applicationIdSuffix = ".bridge"
            }
            signingConfig = signingConfigs.getByName("debug")
        }
        // Side-by-side build outputs, same installation identity and data as debug.
        create("compact") {
            initWith(getByName("debug"))
            matchingFallbacks += "debug"
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "compact-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "META-INF/CONTRIBUTORS.md"
            excludes += "META-INF/LICENSE.md"
            excludes += "META-INF/INDEX.LIST"
            excludes += "META-INF/DEPENDENCIES"
            excludes += "META-INF/*.version"
            excludes += "DebugProbesKt.bin"
            excludes += "**/*.proto"
            // Fetched on first need by JapaneseDictionary. Unit tests still read them from the jar.
            excludes += "com/atilika/kuromoji/ipadic/*.bin"
        }
        jniLibs {
            // Smaller downloads in exchange for an extracted copy at install time.
            // ARM64 ELF segments still need 16 KiB alignment on 16 KiB devices.
            useLegacyPackaging = true
            // 18 MB that only optional models use. OnnxRuntimePack downloads them when needed.
            excludes += "**/libonnxruntime.so"
            excludes += "**/libonnxruntime4j_jni.so"
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

// Resolve Robolectric SDK jars from the same Maven Central endpoint as Gradle.
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
    testLogging.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
}

dependencies {
    implementation(files("libs/discord_partner_sdk.jar"))
    implementation("com.google.zxing:core:3.5.3")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.atilika.kuromoji:kuromoji-ipadic:0.9.0")
    implementation("net.crizin:korean-romanizer:2.0.1")
    implementation("io.github.biezhi:TinyPinyin:2.0.3.RELEASE")
    // Cast 23 requires compileSdk 37 through MediaRouter.
    implementation("com.google.android.gms:play-services-cast-framework:22.3.1")
    implementation("androidx.mediarouter:mediarouter:1.8.1")
    implementation("net.java.dev.jna:jna:5.17.0@aar")
    // Update the byte ranges and hashes in OnnxRuntimePack.kt together with this version.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.security.crypto)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.haze)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.datastore.preferences)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.auth)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services)
    implementation(libs.googleid)
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.google.mlkit:language-id:17.0.6")
    implementation(libs.kotlinx.coroutines.play.services)

    // Retain preview tooling in Android Studio, omit it from CI device builds.
    if (providers.environmentVariable("GITHUB_ACTIONS").orNull != "true") {
        debugImplementation(libs.androidx.compose.ui.tooling.preview)
        debugImplementation(libs.androidx.compose.ui.tooling)
    }

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}

// Public packaging entry point. Keep assembleDebug independent of the shrinker.
val useFullPlayer = providers.gradleProperty("dazzit.fullBuild").map { it.toBooleanStrict() }.orElse(false)
tasks.register("assemblePlayer") {
    group = "build"
    description = "Build Compact, or pass -Pdazzit.fullBuild=true for the full APK"
    dependsOn(if (useFullPlayer.get()) "assembleDebug" else "assembleCompact")
}
