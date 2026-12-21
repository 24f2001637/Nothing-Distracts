# Keep NotificationListenerService, Glance widget receivers, workers, and broadcast receivers
-keep class com.example.notification.NotificationBlockerService { *; }
-keep class com.example.widget.** { *; }
-keep class com.example.worker.** { *; }
-keep class com.example.receiver.** { *; }
