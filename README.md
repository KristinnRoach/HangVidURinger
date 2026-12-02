# HangVidU Ringer (Android)

Minimal native Android companion ringer for [HangVidU](https://hangvidu.com).

Web Push cannot reliably loop a native phone ringtone on Android. This app pairs with your HangVidU account in one tap from the browser (no passwords, Google Sign-In, or App Check required), receives high-priority data-only FCM call pushes, rings with the phone's default looping ringtone and vibration (including on the lock screen), and opens HangVidU when you answer.

## Features

- **One-tap web pairing:** Opens `https://hangvidu.com/?pairRinger=1`, receives `hangviduringer://pair?code=...` (with a paste-code fallback), registers the FCM token via `completeNativePushPairing`, and stores device credentials locally.
- **Background token sync & disconnect:** Keeps the FCM token registered using `Authorization: Device <deviceId>.<deviceSecret>` on app start and token refresh, automatically resets if revoked (`401`), and unregisters on Disconnect.
- **Native ringing & lock-screen call UI:** `phoneCall` foreground service, `NotificationCompat.CallStyle.forIncomingCall` notification with full-screen intent, looping `TYPE_RINGTONE` audio + vibration, 40-second safety timeout, and full-screen Answer/Decline controls (`IncomingCallActivity`).
- **Missed call handling:** Immediately stops active ringing on `missed_call` FCM and shows a missed-call notification linking back to the HangVidU conversation.
- **Simple setup checklist & local ringtone test:** Direct buttons for Notifications, Ring on lock screen (`canUseFullScreenIntent`), Background battery, and immediate or 5-second lock-screen ringtone tests.

## Developer Setup

Only Firebase Cloud Messaging (`app/google-services.json` from Firebase project `vidu-aae11` for package `com.hangvidu.ringer`) is needed — no Firebase Auth, SHA-1 fingerprints, or App Check configuration.

1. Place `google-services.json` at `app/google-services.json` (gitignored).
2. For signed release APKs, create a local gitignored `keystore.properties` pointing to a keystore in `keystore/`:
   ```properties
   storeFile=keystore/hangvidu-ringer-release.jks
   storePassword=...
   keyAlias=hangvidu-ringer
   keyPassword=...
   ```
3. Build and test:
   ```bash
   ./gradlew testDebugUnitTest assembleDebug assembleRelease
   ```

The signed shareable APK is written to `app/build/outputs/apk/release/app-release.apk`.
