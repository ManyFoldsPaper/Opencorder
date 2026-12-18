# Opencorder R8 / ProGuard rules.
# The app uses no reflection-based serialization; framework classes are kept by
# the default Android rules bundled with AGP. Keep line numbers for useful
# release stack traces and strip verbose/debug logging in release builds.

-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Services / receivers / tiles referenced from the manifest are kept automatically
# by AAPT-generated rules. Keep MediaProjection callback signatures.
-keep class android.media.projection.MediaProjection$Callback { *; }

# Silence verbose logs in release.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}

# Compose / Kotlin metadata is handled by consumer rules shipped with the libraries.
-dontwarn org.jetbrains.annotations.**
