# Thyme108 Compose — R8 release rules (v1.0.0-beta).
#
# Keep annotations and generic/debug metadata used by the Android runtime and Kotlin/Compose.
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*,AnnotationDefault
-renamesourcefileattribute SourceFile

# JNI entry points: the library resolves these by the original class + native method names.
# This standard rule also keeps parameter/return descriptor classes reachable from JNI.
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
# Keep only each JNI class and its native surface; Java wrappers remain optimizable/obfuscatable.
-keep class app.camprobe.ThymeSof3 { native <methods>; }
-keep class app.camprobe.ThymeLinearRaw { native <methods>; }
# v1.2.0 mono108 nativeMono108ToFile / nativeMono108Sof3ToFile live on ThymeLinearRaw
# and are covered by the explicit native-method rule above; no Java wrapper may rename them.
-keep class app.camprobe.ThymeRawStats { native <methods>; }
-keep class app.camprobe.ThymeLookBaker { native <methods>; }

# ComposeCameraActivity reflects on LegacyActivity by literal field/method name at runtime.
# Preserve the whole legacy member surface (and its inner Overlay) rather than a brittle list:
# this is a conservative superset of every reflected field, getter and helper.
-keep class app.camprobe.LegacyActivity { *; }
-keep class app.camprobe.LegacyActivity$* { *; }

# The manifest keeps the Java-entry Activity; its called members are statically reachable.
# Do not pin its whole surface: that would retain DEBUG-only field names and literals in dex.
# Only the Java -> Kotlin shell entry is explicitly pinned.
-keep class app.thyme108.compose.CameraShellHostKt { *; }

# 48-method CameraBridge contract and its NativeCameraBridge implementation are called across
# Java/Kotlin and consumed by the Compose state model; keep exact names and signatures.
-keep interface app.thyme108.compose.bridge.CameraBridge { *; }
-keep class app.thyme108.compose.bridge.NativeCameraBridge { *; }

# Platform-provided JSON is loaded reflectively inside its own implementation; never rename it.
-keep class org.json.** { *; }

# Manifest FileProvider and paths metadata are resolved through AndroidX/reflection.
-keep class androidx.core.content.FileProvider { *; }

# Preserve enum valueOf/values and Parcelable CREATOR conventions used by Android/Compose.
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}
