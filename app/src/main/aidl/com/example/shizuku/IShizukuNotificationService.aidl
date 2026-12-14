package com.example.shizuku;

interface IShizukuNotificationService {
    // Standard Shizuku UserService destroy transaction code
    void destroy() = 16777114;

    int getUid() = 1;
    int getSdkInt() = 2;

    /**
     * Probes real capabilities on the current Android version and privilege level (shell UID 2000 vs root UID 0).
     * Returns a pipe-delimited diagnostic payload:
     * "appOpsSupported|runtimePermSupported|summary"
     */
    String probeCapabilities(String samplePackage) = 3;

    /**
     * Reads current POST_NOTIFICATION AppOps mode ("allow", "ignore", "deny", "default", or "unknown").
     */
    String getAppOpsMode(String packageName, int userId) = 4;

    /**
     * Sets POST_NOTIFICATION AppOps mode ("allow", "ignore", "deny", "default") and verifies by reading back.
     */
    boolean setAppOpsMode(String packageName, int userId, String mode) = 5;

    /**
     * Returns 1 if android.permission.POST_NOTIFICATIONS is granted (API 33+),
     * 0 if denied, -1 if unsupported or not requested by target package.
     */
    int getRuntimeNotificationPermissionState(String packageName) = 6;

    /**
     * Grants or revokes android.permission.POST_NOTIFICATIONS on API 33+ and verifies via PackageManager.
     */
    boolean setRuntimeNotificationPermission(String packageName, int userId, boolean grant) = 7;
}
