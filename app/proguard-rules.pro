# Filmi Play · R8 rules (code shrinking + renaming for the release build)

# Crash reports stay readable after renaming (Crashlytics de-obfuscates with the uploaded mapping)
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod
-renamesourcefileattribute SourceFile

# Our own native code (AI subtitles): JNI names and the progress callback must not be renamed
-keepclasseswithmembernames class * { native <methods>; }
-keep class com.drishya.player.WhisperLib { *; }
-keep interface com.drishya.player.WhisperLib$Listener { *; }
-keep class * implements com.drishya.player.WhisperLib$Listener { void onProgress(int); }

# Cast options provider is looked up by name from the manifest
-keep class com.drishya.player.CastOptionsProvider { *; }

# Torrent engine: SWIG/JNI bindings
-keep class org.libtorrent4j.** { *; }
-dontwarn org.libtorrent4j.**

# FFmpeg audio decoder (JNI)
-keep class androidx.media3.decoder.ffmpeg.** { *; }

# PC / NAS (SMB): reflection inside smbj and its helpers
-keep class com.hierynomus.** { *; }
-keep class net.engio.mbassy.** { *; }
-keep class org.bouncycastle.** { *; }
-dontwarn com.hierynomus.**
-dontwarn net.engio.mbassy.**
-dontwarn org.bouncycastle.**
-dontwarn org.slf4j.**
-dontwarn javax.el.**
-dontwarn javax.naming.**
-dontwarn javax.security.auth.**
-dontwarn org.ietf.jgss.**
-dontwarn java.lang.management.**
-dontwarn sun.**

# Glide generated module
-keep public class * implements com.bumptech.glide.module.GlideModule
-keep class * extends com.bumptech.glide.module.AppGlideModule { <init>(...); }
