# Conscrypt: native code calls back into Java classes by name -> keep everything.
-keep class org.conscrypt.** { *; }
-keepclassmembers class org.conscrypt.** { native <methods>; }
-dontwarn com.android.org.conscrypt.**
-dontwarn org.apache.harmony.xnet.provider.jsse.**
-dontwarn dalvik.system.CloseGuard
-dontwarn javax.annotation.**

# OkHttp 3.12 / Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Keep stack traces readable in crash reports
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# The optional codec pack (libfivecodec.so) binds to these native methods by name
-keep class com.fivecord.codec.NativePlayer { native <methods>; }

# Voice calls: libfivevoice.so binds to these native methods by name
-keep class com.fivecord.voice.VoiceNative { native <methods>; }

# Room builds databases (WorkManager's included) with Class.newInstance(): keep their no-arg constructors.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
