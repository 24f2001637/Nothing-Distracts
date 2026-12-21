# Nothing Distracts

Offline Android notification blocker for Nothing OS and Android 7.0+ (API 24 to 36), built by Sahil Bind.

It silences notifications from selected apps with one tap from the app or its 1x1 / 2x2 home screen widgets, without blocking access to the apps themselves.

## Features

- Silence and restore notifications for selected apps in one tap
- Auto-detects common social media apps (Instagram, WhatsApp, Facebook, Snapchat, Telegram, Reddit, X, YouTube, and apps tagged `CATEGORY_SOCIAL`)
- Custom profiles (for example Social Media, Deep Work, Sleep)
- Focus timers (Always, presets, or custom duration) persisted across restarts with WorkManager
- Optional vibration muting using Do Not Disturb, restoring your previous setting when finished
- 1x1 and 2x2 Jetpack Glance widgets that toggle directly in the background
- Dark, Light, and System themes

## Privacy

- No `INTERNET` permission and no cloud backup (`allowBackup="false"`)
- No `QUERY_ALL_PACKAGES` permission (uses a `<queries>` launcher intent filter)
- Uses Android's standard `NotificationListenerService` and checks only package name and notification key, never message contents
- Saved profiles and app states are encrypted locally using Android Keystore (AES-256-GCM)

## Setup

1. Install the app on Android 7.0+.
2. Grant **Notification access** when prompted.
   - If you sideloaded the APK on Android 13+ and see "Restricted setting", open **Settings -> Apps -> Nothing Distracts -> menu -> Allow restricted settings**, then enable Notification access.
3. Optional: add the 1x1 or 2x2 widget from **Settings -> Widgets** or your launcher's widget picker.

## Build

Debug APK:

```bash
./gradlew :app:assembleDebug
```

Signed release APK (provide `KEYSTORE_PATH`, `STORE_PASSWORD`, and `KEY_PASSWORD`):

```bash
./gradlew :app:assembleRelease
```

Tests:

```bash
./gradlew :app:testDebugUnitTest
```
