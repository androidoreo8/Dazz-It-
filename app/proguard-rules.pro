# --- General ---
# Android 17 rejected R8's optimized playUri lambda at startup in build 148.
-keep class app.dazzit.player.hardware.LocalAudioEngine { *; }
# Keep attributes needed by kotlinx.serialization, Navigation Compose, reflection, and readable stack traces.
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*,Exceptions,SourceFile,LineNumberTable
# Keep readable method/class names for beta crash reports:
-dontobfuscate

# --- UniFFI + JNA ---
-keep class uniffi.dazzit_core.** { *; }
-keep class com.sun.jna.** { *; }
-keep class * extends com.sun.jna.Structure { *; }
-keep class * implements com.sun.jna.Callback { *; }

# --- kotlinx.serialization (including Navigation Compose type-safe routes) ---
-keepclassmembers class * {
    *** Companion;
}
-keepclasseswithmembers class * {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class app.dazzit.player.**$$serializer { *; }
-keep @kotlinx.serialization.Serializable class app.dazzit.player.** { *; }
-keepclassmembers class app.dazzit.player.** {
    public static ** Companion;
}
-keepclassmembers class app.dazzit.player.**$Companion {
    kotlinx.serialization.KSerializer serializer(...);
}

# --- Discord Social SDK AIDL RPC (app/libs/discord_partner_sdk.jar) ---
-keep interface com.discord.socialsdk.rpc.** { *; }
-keep class com.discord.socialsdk.rpc.** { *; }
-keep class com.discord.socialsdk.DiscordRpcClient** { *; }
-keep class com.discord.socialsdk.AuthenticationActivity { *; }
-keep class com.discord.socialsdk.ForegroundService { *; }
-keep class com.discord.socialsdk.NativeCalls { *; }
-keep class * extends android.os.Binder { *; }

# --- Firebase Auth & Firestore ---
-keep @androidx.annotation.Keep class ** { *; }
-keep @com.google.firebase.firestore.IgnoreExtraProperties class app.dazzit.player.** { *; }
-keepclassmembers class app.dazzit.player.integrations.widdit.** {
    @com.google.firebase.firestore.DocumentId <fields>;
    @com.google.firebase.firestore.ServerTimestamp <fields>;
    public <init>(...);
    public <methods>;
}

# --- NewPipeExtractor + Rhino JS engine + Jsoup ---
-keep class org.schabi.newpipe.extractor.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class org.jsoup.nodes.** { *; }
-dontwarn org.mozilla.javascript.**
-dontwarn java.awt.**
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn org.w3c.dom.**

# --- Kuromoji / TinyPinyin / KoreanRomanizer ---
-keep class com.atilika.kuromoji.** { *; }
-keep class com.github.promeg.pinyinhelper.** { *; }
-keep class net.crizin.** { *; }

# --- Coil 2.7.0 ---
-keep class coil.decode.** { *; }
-keep class coil.fetch.** { *; }
-keep class coil.map.** { *; }
-dontwarn okio.**
-dontwarn okhttp3.**

# --- Android Framework & App Callbacks ---
-keep class * extends android.media.session.MediaSession$Callback { *; }
-keep class * implements app.dazzit.player.hardware.PlaybackSessionTransport { *; }

# ONNX Runtime: native code looks up these classes and constructors by name, and OnnxRuntimePack
# starts the package-private loader through reflection.
-keep class ai.onnxruntime.** { *; }
