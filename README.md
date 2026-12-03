# HangVidU Ringer (Android)

[![CI](https://github.com/KristinnRoach/HangVidURinger/actions/workflows/ci.yml/badge.svg)](https://github.com/KristinnRoach/HangVidURinger/actions/workflows/ci.yml)

Makes [HangVidU](https://hangvidu.com) ([source](https://github.com/KristinnRoach/HangVidU)) video calls ring an Android phone like a normal phone call.

HangVidU is a web app, so on its own an incoming call arrives as a browser push notification: one short sound that is easy to miss. Install the Ringer once and pair it with your HangVidU account. After that, HangVidU calls ring with the phone's own looping ringtone and vibration and show a full-screen Answer/Decline screen, even when the phone is locked. Answering opens the call in HangVidU.

<img src="docs/images/call-screen.png" alt="Incoming call screen with Decline and Answer buttons" width="240">

## How it works

Web Push cannot loop a native ringtone on Android, so HangVidU sends the Ringer high-priority data-only FCM pushes instead. Pairing is one-way: no passwords, Google Sign-In, App Check, or custom URL scheme bounce-back.

Built with Kotlin, coroutines, Firebase Cloud Messaging, and OkHttp (Android 8+). Unit tests use JUnit and MockWebServer; CI runs tests, build, and lint.

## Features

- **Permissions-first linear setup:** Guides granting Notifications, Ring on lock screen (`canUseFullScreenIntent`), and Background battery, so pairing is the last step and finishes inside HangVidU.
- **1-way web pairing:** Generates local device credentials (`deviceId`, `deviceSecret`), calls `startNativePushPairing`, and opens `https://hangvidu.com/?pairRinger=<sessionId>`. Tapping **Connect** in HangVidU finishes pairing without needing to return to the ringer app.
- **Background token sync & disconnect:** Discovers confirmed status + `accountLabel` on reopen (`onResume`) and keeps FCM tokens synced on `onNewToken` using `Authorization: Device <deviceId>.<deviceSecret>`, automatically resets if revoked (`401`), and unregisters on Disconnect.
- **Native ringing & lock-screen call UI:** `phoneCall` foreground service, `NotificationCompat.CallStyle.forIncomingCall` notification with full-screen intent, looping `TYPE_RINGTONE` audio + vibration, 40-second safety timeout, and full-screen Answer/Decline controls (`IncomingCallActivity`).
- **Missed call handling:** Immediately stops active ringing on `missed_call` FCM and shows a missed-call notification linking back to the HangVidU conversation.
- **Stops when handled elsewhere:** Stops ringing on `call_answered` / `call_declined` FCM (answered or declined on another device) or when call audio starts.
- **Decline:** Declining on the phone calls `declineNativeCall`, so the caller stops ringing too.
- **Single call alert:** Links into HangVidU carry `ringer=1`, so HangVidU on this phone skips its own call dialog, ringtone and Web Push.

## Developer Setup

Only Firebase Cloud Messaging (`app/google-services.json` from Firebase project `vidu-aae11` for package `com.hangvidu.ringer`) is needed.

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
   ./gradlew testDebugUnitTest assembleRelease
   ```

The signed shareable APK is written to `app/build/outputs/apk/release/HangVidURinger-<versionName>-release.apk`.

## Distribution

The signed release APK is shared as a file attachment in a HangVidU chat. Updates install in place and keep the pairing, as long as every shared build uses the same release keystore. `versionCode` and the build-date part of `versionName` are stamped automatically at build time; bump `baseVersionName` in `app/build.gradle.kts` only for user-facing changes.
