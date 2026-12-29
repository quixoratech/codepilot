# CodePilot AI — release keep rules (Phase 4).
# Minification is enabled for release builds; these rules protect reflective
# and generated code paths. SMOKE-TEST the release APK on a device after any
# change here (Room, serialization, JSch, JGit, coroutines all use reflection
# or generated accessors).

# Room
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao class * { *; }
-keep class * extends androidx.room.RoomDatabase

# kotlinx.serialization (canonical rules from the library docs)
-keepattributes Signature, InnerClasses, EnclosingMethod
-keep,includedescriptorclasses class com.codepilot.ai.**$$serializer { *; }
-keepclassmembers class com.codepilot.ai.** {
    *** Companion;
}
-keepclasseswithmembers class com.codepilot.ai.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep @kotlinx.serialization.Serializable class * { *; }
-keep class **$$serializer { *; }
-keep class **$serializer { *; }

# JSch — SSH client loads providers reflectively
-keep class com.jcraft.jsch.** { *; }
-dontwarn com.jcraft.jsch.**

# JGit — pure-Java Git; service loading + reflection heavy
-keep class org.eclipse.jgit.** { *; }
-dontwarn org.eclipse.jgit.**
-dontwarn java.awt.**
-dontwarn javax.management.**
-dontwarn org.slf4j.**
-dontwarn org.apache.http.**

# Coroutines (keep state-machine fields)
-keepclasseswithmembers class kotlinx.coroutines.** {
    volatile <fields>;
}

# Enums we persist by name (Room converters / settings)
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
