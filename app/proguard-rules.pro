# Keep rules for NotiCue release minification (SPEC.md §2)
# Kotlin serialization type-safe navigation routes
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class dev.premtechworks.noticue.navigation.**$$serializer { *; }
-keepclassmembers class dev.premtechworks.noticue.navigation.** {
    *** Companion;
}
-keepclasseswithmembers class dev.premtechworks.noticue.navigation.** {
    kotlinx.serialization.KSerializer serializer(...);
}
