# Wear OS R8 / ProGuard rules

# QuickJS JNI bridge (shared via :nativelib)
-keep class com.whl.quickjs.** { *; }

# Kotlinx Serialization (Navigation3 routes, playback persistence, :core models)
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class cn.guoyujie666.music.compose.**$$serializer { *; }
-keepclassmembers class cn.guoyujie666.music.compose.** {
    *** Companion;
}
-keepclasseswithmembers class cn.guoyujie666.music.compose.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Hilt
-keep class dagger.hilt.** { *; }
-keep class javax.inject.** { *; }
-keep class * extends dagger.hilt.android.internal.managers.ViewComponentManager$FragmentContextWrapper { *; }

# WorkManager Workers instantiated via reflection
-keep class * extends androidx.work.CoroutineWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Ktor / Media3 / Coroutines
-dontwarn io.ktor.**
-dontwarn com.google.common.**
-dontwarn org.slf4j.**
