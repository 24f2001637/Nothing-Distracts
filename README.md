# Nothing Distracts

A minimalist, completely offline native Android notification blocker crafted for **Nothing OS** (and compatible with Android 7.0+ / API 24–36 devices) by **Sahil Bind**. Silence distracting apps with a single tap from the app or 1×1 / 2×2 Jetpack Glance home screen widgets—without blocking access to the apps themselves, without root, and without losing your original notification preferences.

---

## Core Capabilities

- **One-Tap Batch Notification Control**: Silence or restore notifications for multiple selected apps simultaneously while keeping every application accessible.
- **Automatic Social Media Detection**: Detects installed social apps including **Instagram**, **WhatsApp**, **Facebook**, **Snapchat**, **Telegram**, **Reddit**, **X (Twitter)**, **YouTube**, and Android `CATEGORY_SOCIAL` apps, while letting you search, select, or deselect any installed application.
- **Responsive 1×1 & 2×2 Nothing OS Home Screen Widgets**:
  - Single-tap toggle works directly in the background without opening the app.
  - Matte obsidian finish when allowed; iconic Nothing Red (`#D71920`) when silenced.
  - 16-dot Nothing OS LED ring on the 1×1 widget; circular badge, controlled app count, dot-matrix divider, and status/profile readout on the 2×2 widget.
  - Synchronized bidirectionally with the main app and Focus Timer.
- **Custom Profiles & Focus Timer**: Create multiple custom profiles (e.g., *Social Media*, *Deep Work*, *Weekend*) and silence indefinitely (**Always**) or set quick presets / custom durations with WorkManager auto-restoration persisted across restarts and device reboots.
- **Google Play & Privacy Compliant**:
  - **Zero `INTERNET` permission** — completely offline; no accounts, analytics, or ads.
  - **Zero `QUERY_ALL_PACKAGES` permission** — uses standard `<queries>` launcher intent visibility.
  - **Zero root, ADB, or shell execution** — uses only Android's official content-blind `NotificationListenerService` API (inspects only `packageName` and notification `key`, never reads message text or extras).
  - `android:allowBackup="false"` and `android:usesCleartextTraffic="false"`.

---

## Setup & Installation

1. Install the APK on your Android device (Android 7.0+).
2. Open **Nothing Distracts** and tap **ALLOW ACCESS** on the Notification Access prompt.
   - *Android 13+ sideloading note:* If Android displays *"Restricted setting"* when enabling Notification Access for a sideloaded APK, go to **Settings → Apps → Nothing Distracts → ⋮ (top-right) → Allow restricted settings**, then enable Notification Access.
3. Optional: Pin the **1×1 Toggle** or **2×2 Status** widget directly from **Settings → Widgets** (or from your home screen widget picker).

---

## Building & Running Tests

### Build Debug APK
```bash
./gradlew :app:assembleDebug
```
Output: `app/build/outputs/apk/debug/app-debug.apk`

### Build Signed Release APK
For public distribution (GitHub Releases / Google Play) without Play Protect unrecognized-certificate warnings, sign with your own release keystore via `KEYSTORE_PATH`, `STORE_PASSWORD`, and `KEY_PASSWORD`:
```bash
./gradlew :app:assembleRelease
```

### Run Local Unit & Robolectric Tests
```bash
./gradlew :app:testDebugUnitTest
```
