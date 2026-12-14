# Keep Shizuku UserService and AIDL interfaces intact for reflection-based binding in release builds
-keep class com.example.shizuku.** { *; }
-keep class rikka.shizuku.** { *; }
-keepclassmembers class * extends android.os.IInterface {
    public *;
}

# Keep Glance widget receivers and callbacks
-keep class com.example.widget.** { *; }
-keep class com.example.worker.** { *; }
-keep class com.example.receiver.** { *; }
