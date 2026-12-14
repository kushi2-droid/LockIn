# Preserve Room database & DAO generated implementations
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keepclassmembers class * {
    @androidx.room.Query <methods>;
    @androidx.room.Insert <methods>;
    @androidx.room.Update <methods>;
    @androidx.room.Delete <methods>;
}

# Preserve offline ML Kit Latin Text Recognition & component discovery cleanly under R8
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_text_common.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_text_bundled_common.** { *; }
-keep class * implements com.google.firebase.components.ComponentRegistrar { *; }
-keep class com.google.firebase.components.** { *; }
-keep class com.google.firebase.encoders.** { *; }
-dontwarn com.google.android.gms.**

# Preserve AndroidX Startup & ProcessLifecycleInitializer cleanly
-keep class androidx.startup.** { *; }
-keep class * implements androidx.startup.Initializer { *; }

# Preserve AndroidManifest components cleanly
-keep public class * extends android.app.Service
-keep public class * extends android.content.BroadcastReceiver
-keep public class * extends android.app.Activity
