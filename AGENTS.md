# Working on HangVidU Ringer

Android app that makes HangVidU (web video calls) ring the phone like a normal phone call, with a lock-screen Answer/Decline screen; answering opens the call in HangVidU. Solo side project. Use the terms in [GLOSSARY.md](GLOSSARY.md).

## Layout

`app/src/main/java/com/hangvidu/ringer/`:

- `auth/`: pairing state, device credentials, token sync, daily check-in
- `call/`: ringing, call notification, full-screen call screen
- `fcm/`: push entry point
- `model/`: call payload parsing
- `net/`: HangVidU HTTP API and URLs
- `ui/`: main screen and onboarding steps

## Commands

- `./gradlew testDebugUnitTest assembleDebug lintDebug`: what CI runs. Lint fails only on errors.
- `ANDROID_SERIAL=<emulator> ./gradlew connectedDebugAndroidTest`: smoke test that rings a test call. Run it on an emulator before merging changes to `call/`; it installs and then uninstalls a debug build, so never run it on a phone that has a paired release install.
- `./gradlew assembleRelease`: signed APK; needs local `keystore.properties`.
- Install test builds on phones with `adb install` or Gradle's install task only. On 2026-12-04 Play Protect flagged every APK carrying the then-current Firebase API key as harmful, likely after many sideloaded builds and "Scan app" uploads; a new key fixed it.
- Before sending a release APK, open that exact file on a test phone the way users do (download, then Open), tap "Scan app" if asked, and wait for Play Protect's final verdict (it can appear minutes after install). Send that same file, not a rebuild.
- If Play Protect flags a build, scan a few debug builds that each differ by one thing, starting with the embedded config (`google-services.json`) before code changes. Each scan uploads the APK, so keep it to as few builds as possible.

## HangVidU contract

Endpoints, push `type` values and data keys, URL params, and the `Device` auth header are owned by HangVidU. With a sibling checkout at `../HangVidU`:

- Backend: `backend/firebase/index.js`, `backend/firebase/push-notifications/`
- Web: `src/push/native-ringer-pairing.ts`, `src/shared/native-ringer-device.ts`

Renaming any of these needs a matching HangVidU change, and installed Ringer builds keep using the old names.

HangVidU pins them in `backend/firebase/tests/ringer-contract.test.js` and `src/push/ringer-links.test.ts`. When the Ringer starts sending or reading something new from HangVidU, add it there too.

## Constraints

- Never change the release keystore, `applicationId`, or SharedPreferences name/keys without a migration. In-place updates and existing pairings depend on them.
- Don't enable Gradle configuration cache; it freezes the build-time version stamp.
- Bump `baseVersionName` only for user-facing changes.
- `app/google-services.json` and `keystore.properties` are local secrets; never commit them. The app builds without `google-services.json` (push disabled).

## Validation

Unit tests cover parsing, URLs, the API client, and onboarding logic. The smoke test covers starting and stopping ringing. Lock-screen behaviour, setup screens, and Samsung battery behaviour still need a manual check on a device or emulator (Android 13 and the latest stable, plus a real Samsung when possible); say when a change wasn't checked on one.
