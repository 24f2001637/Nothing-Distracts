# Nothing Distracts

A minimalist, completely offline native Android notification blocker crafted for **Nothing OS** (and compatible with Android 7.0+ / API 24–36 devices). Silence distracting apps with a single tap from the app or 1×1 / 2×2 Jetpack Glance home screen widgets—without blocking access to the apps themselves, without root, and without losing your original notification preferences.

---

## Core Capabilities

- **One-Tap Batch Notification Control**: Enable or disable notifications for multiple selected apps simultaneously while keeping every application accessible.
- **Automatic Social Media Detection**: Detects installed social apps including **Instagram**, **WhatsApp**, **Facebook**, **Snapchat**, **Telegram**, **Reddit**, **X (Twitter)**, **YouTube**, and Android `CATEGORY_SOCIAL` apps, while letting you manually select or deselect any installed application.
- **Exact State Preservation & Restoration**: Snapshots each controlled package's exact pre-block state (`ALLOW`, `DEFAULT`, `IGNORE`, `DENY`, and optional API 33+ runtime grant state) into DataStore before modifying it. Restoring never alters unselected apps and never re-enables notifications for an app you had already muted in Android Settings.
- **Responsive 1×1 & 2×2 Glance Home Screen Widgets**:
  - Single-tap toggle works directly in the background without opening the app.
  - Monochrome bell icon when notifications are allowed; crossed-out bell icon with Nothing Red (`#D71920`) container when silenced.
  - 2×2 widget shows live status, active profile name, and exact controlled app count.
  - Synchronized bidirectionally with the main app and Focus Timer.
- **Custom Profiles & Focus Timer**: Create multiple custom profiles (e.g., *Social Media*, *Deep Work*, *Weekend*) and schedule automatic notification restoration with WorkManager (`15m`, `30m`, `1h`, `2h`) persisted across restarts and device reboots.
- **Strict Offline Privacy**: Declares **zero `INTERNET` permission**, no analytics, no accounts, no ads, and never reads, logs, stores, or transmits notification contents.

---

## Notification Control Architecture & Android Version Compatibility

Nothing Distracts verifies real system capabilities on-device and **never simulates blocking** if permissions are missing or an operation fails.

| Engine | Android Versions | Privilege Required | How It Works | Trade-offs |
| :--- | :--- | :--- | :--- | :--- |
| **Shizuku AppOps (`POST_NOTIFICATION`)** *(Recommended)* | Android 7.0–16 (API 24–36) | Shizuku (`UID 2000` ADB Shell or `UID 0` Root) | Runs `cmd appops get/set --user <id> <pkg> POST_NOTIFICATION ignore` (API 28+) or `appops` (API 24–27) inside an AIDL `Shizuku.bindUserService` process and reads back the state to verify every write. | Preserves all notification channels, sounds, and vibration settings; does not kill or restart target apps. |
| **Shizuku Strict Permission Mode** *(Optional)* | Android 13–16 (API 33–36) | Shizuku (`UID 2000` ADB Shell or `UID 0` Root) | In addition to AppOps, revokes/restores `android.permission.POST_NOTIFICATIONS` via `pm revoke` / `pm grant` and verifies via `PackageManager`. | Flips Android's runtime permission switch for API 33+ apps, but revoking a runtime permission may restart the target app process. |
| **Fallback NotificationListenerService** *(Optional)* | Android 7.0–16 (API 24–36) | Notification Access (`BIND_NOTIFICATION_LISTENER_SERVICE`) | Dismisses incoming notifications matching selected package names (`sbn.packageName` & `sbn.key` only; never inspects notification text/extras). | Works without Shizuku, but notifications may briefly appear, vibrate, or sound before instant dismissal. |

---

## Setup Instructions (No Root Required)

### 1. Shizuku Setup (Recommended)
1. Install **Shizuku** from Google Play or the official GitHub releases.
2. On your Nothing Phone / Android device, enable **Settings → About phone → Build number** (tap 7 times) to unlock **Developer Options**.
3. Open **Settings → System → Developer options → Wireless debugging** and enable it.
4. Open **Shizuku → Pairing → Pair via Wireless Debugging**, enter the pairing code in the notification, then tap **Start** in Shizuku.
5. Open **Nothing Distracts → SETUP → Grant Shizuku**, then tap **Verify Engine** to confirm verified `AppOps POST_NOTIFICATION` capability.

### 2. Optional Fallback Setup (Without Shizuku)
1. Open **Nothing Distracts → SETUP**.
2. Tap **Open Listener Settings** and enable **Nothing Distracts Fallback**.
3. Return to the **CONTROL** tab and tap the master bell puck.

### 3. Adding Home Screen Widgets
1. Long-press an empty space on your Nothing OS home screen and choose **Widgets**.
2. Locate **Nothing Distracts** and drag either **Nothing Distracts 1×1** or **Nothing Distracts 2×2** onto your home screen.

---

## Building & Running Tests

### Build Debug APK
```bash
./gradlew :app:assembleDebug
```
The output APK is generated at:
`app/build/outputs/apk/debug/app-debug.apk`

### Install on a Connected Device
```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Run Local Unit & Robolectric Tests
```bash
./gradlew :app:testDebugUnitTest
```
Automated tests verify:
- Exact restoration of `ALLOW`, `DEFAULT`, and pre-muted `IGNORE` states without re-enabling previously muted apps.
- Zero-touch guarantee for unselected applications.
- Strict refusal to simulate success when Shizuku and Fallback Listener are both inactive.
- Partial restore failure retention so snapshots are never lost.
- Live incremental synchronization when apps are added/removed while silencing is active.
- Strict API 33+ runtime permission snapshot and restoration.
- Social media package detection, shell argument validation, `appops` output parsing, and DataStore persistence round-trips.

---

## Functionality Requiring Physical Device Verification

Because cloud build environments do not provide a physical Android device with Wireless Debugging or the Nothing OS launcher, the following behaviors are implemented against official Android/Shizuku APIs and should be verified directly on hardware:

1. **Live Shizuku Binder & Wireless Debugging IPC**: Binding `ShizukuNotificationUserService` under `UID 2000` (ADB shell) on Nothing OS 2.x/3.x and verifying real `cmd appops set <pkg> POST_NOTIFICATION ignore` enforcement across OEM ROM policies.
2. **Notification Channel Preservation on Device**: Confirming per-channel sound/vibration settings inside Android Settings remain unchanged across repeated silence/restore cycles on target apps (e.g., WhatsApp, Instagram).
3. **Nothing OS Launcher Widget Rendering & Background Tap**: Confirming 1×1 and 2×2 Glance widget layout proportions, red accent transitions, and direct background toggling without launching the main activity.
4. **Device Reboot Persistence**: Verifying `BootCompletedReceiver` reschedules or restores an active WorkManager Focus Timer after a full hardware reboot.
5. **Fallback Listener Real-Time Dismissal**: Measuring real-world dismissal latency (and audible/haptic chime behavior) when using `FallbackNotificationBlockerService` without Shizuku.
