# ProGuard / R8 rules for Offline Chat

# Preserve Llamatik / llama.cpp JNI native bridge classes and callbacks
-keep class com.llamatik.library.platform.** { *; }
-keepclassmembers class com.llamatik.library.platform.** { *; }

# Preserve Kotlinx Serialization metadata & generated serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.example.core.model.**$$serializer { *; }
-keepclassmembers class com.example.core.model.** {
    *** Companion;
}

# Room & AndroidX startup
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**

# PDFBox-Android
-dontwarn org.apache.pdfbox.**
-dontwarn org.bouncycastle.**
-keep class com.tom_roush.pdfbox.** { *; }

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
