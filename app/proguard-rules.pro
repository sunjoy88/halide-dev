# ProGuard / R8 keep rules for Halide (release shrinking & minification)

# Preserve JNI native methods and classes invoked from C++ NDK pipeline
-keepclasseswithmembernames class * {
    native <methods>;
}
-keep class com.cinemacamera.camera.NativePipeline { *; }
-keep class com.cinemacamera.camera.NativePipeline$* { *; }

# Keep domain models & enums serialized/deserialized via org.json or reflection
-keep class com.cinemacamera.domain.** { *; }
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Preserve Camera2 & Android lifecycle callbacks
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    <init>(...);
}

# Hilt / Dagger generated factories
-keep class * extends dagger.hilt.android.internal.managers.ViewComponentManager$FragmentContextWrapper
-dontwarn dagger.hilt.**
-dontwarn javax.annotation.**

# Compose & Kotlin Coroutines runtime safety
-dontwarn kotlin.reflect.**
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Suppress benign warnings from optional desktop/JDK org.json references
-dontwarn org.json.**
