# HangVidU Ringer (Android)

Minimal native Android companion ringer for [HangVidU](https://hangvidu.com).

Web Push cannot reliably loop a native phone ringtone on Android. This app receives high-priority data-only FCM call pushes from HangVidU (`vidu-aae11`), rings with the phone's default looping ringtone and vibration (including on the lock screen), and opens HangVidU in your browser or installed PWA when you answer.

## Features

- **Firebase Auth + FCM token sync:** Email/Password and Google Sign-In (Credential Manager), automatic token registration to `registerNativePushToken` on sign-in, app start, and token refresh, plus `removeNativePushToken` before sign-out.
- **Native ringing & lock-screen call UI:** `phoneCall` foreground service, `NotificationCompat.CallStyle.forIncomingCall` notification with full-screen intent, looping `TYPE_RINGTONE` audio + vibration, 40-second safety timeout, and full-screen Answer/Decline controls (`IncomingCallActivity`).
- **Missed call handling:** Immediately stops active ringing on `missed_call` FCM and shows a missed-call notification linking back to the HangVidU conversation.
- **Setup checklist & local ringtone test:** Direct buttons for Notifications (`POST_NOTIFICATIONS`), Full-screen call alerts (`canUseFullScreenIntent`), Battery optimization exemption, and immediate or 5-second delayed local ringtone testing.

## Firebase Setup (`vidu-aae11`)

The project builds out of the box without `app/google-services.json` (you can install it and use **Test Ringtone** immediately). To enable sign-in and live FCM calls:

1. Open the Firebase Console for project **`vidu-aae11`**.
2. Add an Android app with package name **`com.hangvidu.ringer`**.
3. For Google Sign-In, add your debug signing keystore SHA-1 fingerprint to the Android app in Firebase Console (Project Settings -> Your apps -> Android app -> Add fingerprint). Get your debug SHA-1 with:

   ```bash
   keytool -list -v \
     -keystore ~/.android/debug.keystore \
     -alias androiddebugkey \
     -storepass android \
     -keypass android
   ```

   *(If `~/.android/debug.keystore` does not exist yet, running `./gradlew assembleDebug` once will generate it automatically.)*

4. Download `google-services.json` and place it at:

   ```text
   app/google-services.json
   ```

   (`app/google-services.json` is listed in `.gitignore` and must not be committed.)

5. Rebuild and reinstall the app.
6. **Firebase App Check (debug builds):** `vidu-aae11` enforces Firebase App Check on Firebase Auth. Debug builds use `DebugAppCheckProviderFactory` (release builds use Play Integrity). After launching the debug build on your device, grab its debug token from logcat:

   ```bash
   adb logcat | grep DebugAppCheckProvider
   ```

   Then register that token in **Firebase Console → App Check → Apps → HangVidURinger → Manage debug tokens**.

## Building & Testing

Requires JDK 17 and Android SDK (`platforms;android-35`, `build-tools;35.0.0`). Both `./gradlew` and `settings.gradle.kts` automatically fall back to `/opt/homebrew/share/android-commandlinetools` if `ANDROID_HOME` is not set.

```bash
./gradlew testDebugUnitTest assembleDebug
```

The debug APK is written to:

```text
app/build/outputs/apk/debug/app-debug.apk
```

## Installing on a Device

Connect your Android phone with USB debugging enabled and run:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

After opening the app on your phone:
1. Grant **Notifications**, enable **Full-screen call alerts** (Android 14+), and allow **Unrestricted background battery**.
2. Tap **Test in 5s** and lock your phone screen to verify the full-screen lock-screen ringer.
3. Sign in with your HangVidU account and confirm the status shows **Registered for native calls**.
