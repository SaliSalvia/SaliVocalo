# Keep kotlinx.serialization runtime & generated serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.example.data.**$$serializer { *; }
-keepclassmembers class com.example.data.** {
    *** Companion;
}
-keepclasseswithmembers class com.example.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep @kotlinx.serialization.Serializable class com.example.** { *; }
-keepclassmembers class com.example.*Route { *; }

# Keep pure-JVM jump3r MP3 encoder and ignore desktop javax.sound.sampled references
-keep class de.sciss.jump3r.** { *; }
-dontwarn javax.sound.sampled.**
-dontwarn de.sciss.jump3r.lowlevel.LameEncoder
-dontwarn de.sciss.jump3r.lowlevel.LameDecoder
