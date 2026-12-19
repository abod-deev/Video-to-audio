# Preserve FFmpegKit classes and JNI callbacks invoked from native libffmpegkit.so
-keep class com.antonkarpenko.ffmpegkit.** { *; }
-dontwarn com.antonkarpenko.ffmpegkit.**

# Preserve TagLib Kotlin/JNI bindings invoked from native libtaglib.so
-keep class com.kyant.taglib.** { *; }
-dontwarn com.kyant.taglib.**

# Preserve Kotlinx Serialization metadata and generated serializers for type-safe Navigation routes
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.example.ui.navigation.**$$serializer { *; }
-keepclassmembers class com.example.ui.navigation.** {
    *** Companion;
}
-keepclasseswithmembers class com.example.ui.navigation.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Preserve Room database implementations and entities
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# Preserve stack trace line info without exposing original local source paths
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
