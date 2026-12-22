# Companion for Charmera — R8 / ProGuard Keep Rules

# Keep readable source file names & line numbers in Play Console stack traces
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# WorkManager Workers instantiated via reflection
-keep class com.charmera.app.data.worker.** { *; }

# Keep kotlinx.serialization serializers if used at runtime
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

# Preserve Kotlin metadata for coroutines & Compose stability
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}

# Keep shared KMP data models for debuggability & reflection-safe serialization
-keep class com.charmera.core.model.** { *; }
