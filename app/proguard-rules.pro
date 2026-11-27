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

# 6. Compose runtime and general reflection preservation
-dontwarn androidx.compose.**
-dontwarn kotlin.**
