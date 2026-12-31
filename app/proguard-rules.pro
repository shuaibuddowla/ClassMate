# Add project specific ProGuard / R8 rules here.
# See: https://developer.android.com/build/shrink-code

# Preserve line numbers for readable crash stack traces in release builds
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Preserve annotations, generics, and enclosing methods for Gson / Retrofit / Supabase / Serialization
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,Exceptions

# Strip debug and verbose Logcat messages from release APK
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int d(...);
    public static int v(...);
}

# ---- App Models (Gson / Room / Serialization reflection safety) ----
-keep class com.shuaib.classmate.models.** { *; }
-keep class com.shuaib.classmate.domain.** { *; }
-keep class com.shuaib.classmate.data.local.** { *; }
-keep class com.shuaib.classmate.data.remote.supabase.** { *; }
-keep class com.shuaib.classmate.ui.fund.** { *; }
-keep class com.shuaib.classmate.notices.*Model { *; }

# ---- Gson ----
-keep class com.google.gson.** { *; }
-keep class * extends com.google.gson.TypeAdapter
-keep class * implements com.google.gson.TypeAdapterFactory
-keep class * implements com.google.gson.JsonSerializer
-keep class * implements com.google.gson.JsonDeserializer
-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.SerializedName <fields>;
}

# ---- Kotlinx Serialization ----
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.shuaib.classmate.**$$serializer { *; }
-keepclassmembers class com.shuaib.classmate.** {
    *** Companion;
}
-keepclasseswithmembers class com.shuaib.classmate.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# ---- Supabase & Ktor ----
-dontwarn io.ktor.**
-dontwarn io.github.jan.supabase.**
-dontwarn org.slf4j.**
-keep class io.ktor.** { *; }

# ---- OkHttp ----
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**

# ---- Firebase & Google Play Services ----
-dontwarn com.google.firebase.**
-keepclassmembers class * {
    @com.google.firebase.firestore.PropertyName <fields>;
    @com.google.firebase.firestore.PropertyName <methods>;
}

# ---- OneSignal ----
-dontwarn com.onesignal.**
-keep class com.onesignal.** { *; }

# ---- Glide ----
-keep public class * implements com.bumptech.glide.module.GlideModule
-keep class * extends com.bumptech.glide.module.AppGlideModule {
    <init>(...);
}
-keep public enum com.bumptech.glide.load.ImageHeaderParser$** {
    **[] $VALUES;
    public *;
}

# ---- Room ----
-keep class * extends androidx.room.RoomDatabase { *; }
-dontwarn androidx.room.paging.**

# ---- Markwon / Lottie / PhotoView / iTextPDF / OSMDroid ----
-dontwarn io.noties.markwon.**
-dontwarn com.airbnb.lottie.**
-dontwarn com.itextpdf.**
-dontwarn org.osmdroid.**
-dontwarn org.apache.harmony.**
-dontwarn org.bouncycastle.**
-keep class com.itextpdf.** { *; }
-keep class org.osmdroid.** { *; }

# ---- WebView JavaScript Interface (MBSTU Live Bus Transit) ----
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.shuaib.classmate.transit.ClassMateTransitBridge { *; }

# ---- Update metadata & WorkManager workers ----
-keep class com.shuaib.classmate.update.** { *; }
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
