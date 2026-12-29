# Shrink unused code without changing serialized class names or reflection keys.
-dontobfuscate
# Android 17 rejected R8's optimized playUri lambda at startup in build 148.
-keep class app.dazzit.player.hardware.LocalAudioEngine { *; }
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
-keep class uniffi.dazzit_core.** { *; }
-keep class com.sun.jna.** { *; }
-keep class * extends com.sun.jna.Structure { *; }
-keep class * implements com.sun.jna.Callback { *; }

# Kuromoji resolves resources relative to the tokenizer and constructs tokens reflectively.
-keep class com.atilika.kuromoji.** { *; }
-keep class app.dazzit.player.**$$serializer { *; }
# This includes the Companion field. Serialization also ships conditional
# rules for companion serializers, including named companions.
-keep @kotlinx.serialization.Serializable class app.dazzit.player.** { *; }
-keepclassmembers class app.dazzit.player.**$Companion {
    kotlinx.serialization.KSerializer serializer(...);
}

# Optional desktop integrations absent from Android. Dazz It uses JNA for UniFFI
# and does not invoke AWT, Rhino JavaBeans serialization or JSR-223 discovery.
-dontwarn java.awt.Component
-dontwarn java.awt.GraphicsEnvironment
-dontwarn java.awt.HeadlessException
-dontwarn java.awt.Window
-dontwarn java.beans.BeanDescriptor
-dontwarn java.beans.BeanInfo
-dontwarn java.beans.IntrospectionException
-dontwarn java.beans.Introspector
-dontwarn java.beans.PropertyDescriptor
-dontwarn javax.script.ScriptEngineFactory

# The platform invokes these methods through framework media callbacks.
-keep class * extends android.media.session.MediaSession$Callback { *; }
-keep class * implements app.dazzit.player.hardware.PlaybackSessionTransport { *; }

# ONNX Runtime: native code looks up these classes and constructors by name, and OnnxRuntimePack
# starts the package-private loader through reflection.
-keep class ai.onnxruntime.** { *; }
