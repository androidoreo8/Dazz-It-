buildscript { dependencies { classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.5.0") } }

plugins { id("com.android.application") version "9.5.3" }

android {
    namespace = "app.dazzit.youtube"
    compileSdk = 37
    defaultConfig {
        applicationId = "app.dazzit.youtube"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "0.2.0"
    }
    // The add-on and the player must carry the same signature: only the player may call the add-on.
    val key = rootProject.file("../debug.keystore")
    signingConfigs.getByName("debug") {
        if (key.exists()) {
            storeFile = key
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    buildTypes.getByName("release") { signingConfig = signingConfigs.getByName("debug") }
    packaging.resources.excludes += setOf("META-INF/*.kotlin_module", "META-INF/INDEX.LIST", "META-INF/DEPENDENCIES")
}

dependencies {
    // A fixed commit: YouTubeStreams and the WebView token provider came after v0.14.0.
    implementation("com.github.MetrolistGroup.innertubex:innertubex:a5c34e83c0")
    implementation("io.ktor:ktor-client-okhttp:3.6.2")
}
