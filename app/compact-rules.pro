# Shrink unused code without changing serialized class names or reflection keys.
-dontobfuscate
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
-keep class uniffi.dazzit_core.** { *; }
-keep class com.sun.jna.** { *; }
-keep class * extends com.sun.jna.Structure { *; }
-keep class * implements com.sun.jna.Callback { *; }

# Kuromoji resolves resources relative to the tokenizer and constructs tokens reflectively.
-keep class com.atilika.kuromoji.** { *; }
-keep class app.dazzit.player.**$$serializer { *; }
-keep @kotlinx.serialization.Serializable class app.dazzit.player.** { *; }
-keepclassmembers class app.dazzit.player.** {
    public static ** Companion;
}
-keepclassmembers class app.dazzit.player.**$Companion {
    kotlinx.serialization.KSerializer serializer(...);
}
