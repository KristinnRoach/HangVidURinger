# Working on HangVidU Ringer

Small Android app that rings for HangVidU calls and hands off to HangVidU in the browser. Solo side project, maintained mostly by agents. Use the terms in [GLOSSARY.md](GLOSSARY.md).

## Layout

`app/src/main/java/com/hangvidu/ringer/`:

- `auth/`: pairing state, device credentials, token sync
- `call/`: ringing, call notification, full-screen call screen
- `fcm/`: push entry point
- `model/`: call payload parsing
- `net/`: HangVidU HTTP API and URLs
- `ui/`: main screen and onboarding steps

## Commands

- `./gradlew testDebugUnitTest assembleDebug lintDebug`: what CI runs. Lint fails only on errors.
- `./gradlew assembleRelease`: signed APK; needs local `keystore.properties`.

## HangVidU contract

Endpoints, push `type` values and data keys, URL params, and the `Device` auth header are owned by HangVidU. With a sibling checkout at `../HangVidU`:

- Backend: `backend/firebase/index.js`, `backend/firebase/push-notifications/`
- Web: `src/push/native-ringer-pairing.ts`, `src/shared/native-ringer-device.ts`

Renaming any of these needs a matching HangVidU change, and installed Ringer builds keep using the old names.

## Constraints

- Never change the release keystore, `applicationId`, or SharedPreferences name/keys without a migration. In-place updates and existing pairings depend on them.
- Don't enable Gradle configuration cache; it freezes the build-time version stamp.
- Bump `baseVersionName` only for user-facing changes.
- `app/google-services.json` and `keystore.properties` are local secrets; never commit them. The app builds without `google-services.json` (push disabled).

## Validation

Unit tests cover parsing, URLs, the API client, and onboarding logic. Ringing, lock-screen, and full-screen behaviour need a real device or emulator; say when a change wasn't checked on one.
