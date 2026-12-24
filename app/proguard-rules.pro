# Nivert v3.3 R8 / ProGuard rules
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod

# Keep Android entry points & services
-keep class app.nivert.launcher.MainActivity { *; }
-keep class app.nivert.launcher.LauncherViewModel { public <init>(android.app.Application); }
-keep class app.nivert.launcher.NivertNotificationListener { *; }

# Keep enum values & valueOf() used by TileStorage JSON persistence
-keepclassmembers enum app.nivert.launcher.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Keep reflection for StatusBarManager expandNotificationsPanel
-dontwarn android.app.StatusBarManager

# Kotlin Coroutines & Compose safety
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}
-dontwarn java.lang.invoke.StringConcatFactory

# Keep kotlinx.serialization DTOs & generated serializers under R8
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class app.nivert.launcher.** {
    *** Companion;
}
-keepclasseswithmembers class app.nivert.launcher.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep WorkManager CoroutineWorker constructor under R8
-keep class app.nivert.launcher.AutoBackupWorker { *; }
