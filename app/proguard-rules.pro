# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

## NewPipeExtractor / Rhino JS engine keep rules
-keep class org.schabi.newpipe.extractor.** { *; }
-dontwarn org.schabi.newpipe.extractor.**
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.** { *; }
-dontwarn org.mozilla.javascript.tools.**
-dontwarn org.mozilla.javascript.jdk18.**

## InnerTubeX keep rules
-keep class com.metrolist.innertubex.** { *; }
-dontwarn com.metrolist.innertubex.**

## Ktor & kotlinx.serialization keep rules
-keepattributes *Annotation*, InnerClasses, Signature
-keep,includedescriptorclasses class io.ktor.** { *; }
-dontwarn io.ktor.**
-keepclassmembers class * {
    @kotlinx.serialization.Serializable *;
}
-keepclassmembers class * {
    static kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class kotlinx.serialization.** { *; }
-keepclassmembers class **$serializer {
    static ** INSTANCE;
}
-keepclassmembers class * {
    public static ** Companion;
}
-dontwarn kotlinx.serialization.**

## protobuf-lite keep rules
-keep class * extends com.google.protobuf.GeneratedMessageLite { *; }
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite {
    <fields>;
}
-dontwarn com.google.protobuf.**


## Enbees Music R8 safety rules (CI publishes the optimized debug variant)
# Keep crash stack traces readable in crash_last.txt
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
# JNI entry points for the USB DAC driver are looked up by name
-keep class com.example.player.usb.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
# Moshi reflective adapters (converter-moshi / moshi-kotlin)
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keepclassmembers class * {
    @com.squareup.moshi.Json <fields>;
}
-keep @com.squareup.moshi.JsonClass class *
-dontwarn com.squareup.moshi.**
# Room generated implementations
-keep class * extends androidx.room.RoomDatabase { *; }
-dontwarn androidx.room.**
# Enums and Parcelables are commonly reached reflectively
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keep class * implements android.os.Parcelable {
    public static final android.os.Parcelable$Creator *;
}

## Optional / reference-only classes R8 must not fail the build over.
## These libraries ship consumer rules for their real entry points; the
## warnings are for optional integrations (Play services variants, Rhino
## desktop APIs, annotation-only jars) that are absent on Android.
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**
-dontwarn com.google.android.libraries.**
-dontwarn com.google.errorprone.**
-dontwarn com.google.protobuf.**
-dontwarn androidx.credentials.**
-dontwarn androidx.media3.**
-dontwarn org.mozilla.**
-dontwarn org.schabi.newpipe.**
-dontwarn com.metrolist.**
-dontwarn io.ktor.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn retrofit2.**
-dontwarn com.squareup.**
-dontwarn kotlinx.**
-dontwarn javax.annotation.**
-dontwarn javax.script.**
-dontwarn org.checkerframework.**
-dontwarn org.codehaus.mojo.**
-dontwarn org.jetbrains.annotations.**
-dontwarn java.awt.**
-dontwarn sun.misc.**
