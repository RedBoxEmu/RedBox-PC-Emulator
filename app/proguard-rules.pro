# Proguard / R8 rules for RedBox PC Emulator

# 1. Native methods and JNI bindings
-keepclasseswithmembernames class * {
    native <methods>;
}

# 2. SDL (Simple DirectMedia Layer) classes and JNI entry points
-keep class org.libsdl.app.** { *; }
-dontwarn org.libsdl.app.**

# 3. RedBox IPC, models, services, and native coordinators
-keep class com.rimvydop.redboxpcemulator.QemuService { *; }
-keep class com.rimvydop.redboxpcemulator.QemuIpc { *; }
-keep class com.rimvydop.redboxpcemulator.VMModel { *; }
-keep class com.rimvydop.redboxpcemulator.rge.** { *; }
-keep class com.rimvydop.redboxpcemulator.MainActivity {
    public <methods>;
    native <methods>;
}

# 4. Google Play Billing Client
-keep class com.android.billingclient.** { *; }
-dontwarn com.android.billingclient.**

# 5. Parcelable and Serializable objects
-keepclassmembers class * implements android.os.Parcelable {
    static ** CREATOR;
}
-keepclassmembers class * implements java.io.Serializable {
    static final long serialVersionUID;
    private static final java.io.ObjectStreamField[] serialPersistentFields;
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
    java.lang.Object writeReplace();
    java.lang.Object readResolve();
}

# 6. Google Mobile Ads (AdMob) & UMP Consent SDK
-keep class com.google.android.gms.ads.** { *; }
-keep class com.google.android.ump.** { *; }
-dontwarn com.google.android.gms.ads.**
-dontwarn com.google.android.ump.**

# 7. Compose runtime and general reflection preservation
-dontwarn androidx.compose.**
-dontwarn kotlin.**

# 8. AndroidX WorkManager, Room, SQLite & App Startup (R8 Full Mode safety)
# Room instantiates generated *_Impl database classes (such as WorkDatabase_Impl) via reflection.
# Preserving the zero-argument constructor prevents InstantiationException under AGP 9 / R8 Full Mode.
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}
-keep class androidx.work.impl.WorkDatabase { *; }
-keep class androidx.work.impl.WorkDatabase_Impl {
    <init>();
}
-keep class * extends androidx.work.ListenableWorker {
    <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class * extends androidx.work.InputMerger {
    <init>();
}
-keep class * implements androidx.startup.Initializer {
    <init>();
}
