# Preserve runtime annotations, generic signatures, and inner-class metadata
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Preserve line numbers for symbolicated crash reports while scrubbing source filenames
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# WebView @JavascriptInterface bridges (AeroShieldBridge)
-keepclasseswithmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Room Database, Entities, and DAOs
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keep class com.example.data.local.** { *; }

# Moshi & Kotlin Metadata for JSON reflection/codegen
-keep class kotlin.Metadata { *; }
-keep class com.squareup.moshi.** { *; }
-keep @com.squareup.moshi.JsonClass class * { *; }
-keepclassmembers class * {
    @com.squareup.moshi.Json <fields>;
}
-keep class **JsonAdapter { *; }

# OkHttp & Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations
-keep class okhttp3.** { *; }
-keep interface okhttp3.** { *; }

# Media3 ExoPlayer reflective factories, HLS/DASH extractors, and OkHttp DataSource
-keep class androidx.media3.exoplayer.audio.DefaultAudioSink { *; }
-keep class androidx.media3.datasource.okhttp.OkHttpDataSource$Factory { *; }
-keep class androidx.media3.exoplayer.hls.** { *; }
-keep class androidx.media3.exoplayer.dash.** { *; }
-keep class androidx.media3.ui.** { *; }
-dontwarn androidx.media3.**

# Aero Cinema OpenGL ES 2.0 VideoEnhancer & Cinema models/enums
-keep class com.example.cinema.VideoEnhancerEngine { *; }
-keep class com.example.cinema.VideoEnhancerGLSurfaceView { *; }
-keep class com.example.cinema.VideoEnhancerRenderer { *; }
-keep class com.example.cinema.VideoEnhanceMode { *; }
-keep class com.example.cinema.CinemaPlayerActivity { *; }
-keep class com.example.cinema.CinemaBackgroundService { *; }
-keepclassmembers enum com.example.cinema.* {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepclassmembers enum com.example.ui.theme.AeroThemeId {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# HLS Downloader, Storage, & FileSecurityScanner Checkpost
-keep class com.example.engine.HlsQualityVariant { *; }
-keep class com.example.engine.SecurityVerdict { *; }
-keep class com.example.engine.SecurityScanResult { *; }
-keep class com.example.engine.SecurityScanService { *; }
-keepclassmembers enum com.example.data.model.StorageMode {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepclassmembers enum com.example.data.model.DownloadStatus {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
