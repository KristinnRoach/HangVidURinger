# Glossary

Plain-English definitions for key terms in this project. Use these exact words in code, comments, and replies.

## Apps and pairing

- **HangVidU**: The web app at hangvidu.com and its backend. Not this repo.
- **Ringer**: This Android app. It only rings for HangVidU calls and hands off to HangVidU in the browser.
  - *Avoid*: companion app, native app, client. HangVidU code calls it the "native ringer".
- **Pairing**: The one-way flow that ties this phone to a HangVidU account. The Ringer starts it, the user finishes it by tapping Connect in HangVidU. Code says "pairing"; UI text says "connect".
  - *Avoid*: linking, registering, login
- **Pairing stage**: `UNPAIRED` (no device credentials) → `PENDING` (credentials sent, HangVidU not confirmed yet) → `CONNECTED`.
  - *Not to confuse with*: `OnboardingStep.CONNECT`/`CONNECTED`, which are UI screens, not stored state.
- **Connected**: Pairing confirmed by HangVidU. Stored as the `is_confirmed` pref; "confirmed" means the same thing.
- **Pairing session**: Short-lived server session (`sessionId`) from `startNativePushPairing`, opened in HangVidU via `?pairRinger=<sessionId>`.
- **Device credentials**: `deviceId` + `deviceSecret`, generated on the phone. Pairing sends only `deviceSecretHash`; later calls send the secret itself as `Authorization: Device <deviceId>.<deviceSecret>`, which the server checks against the hash.
  - *Not to confuse with*: FCM token.
- **Account label**: Display name of the paired HangVidU account, shown as "Connected as …".
- **Disconnect**: User-triggered unpair: calls `removeNativePushToken`, then clears local state.
  - *Not to confuse with*: **Revoked**, when the server answers `401` for a connected phone and the Ringer resets itself.
- **Onboarding step**: One screen of the main-screen flow: notifications → full-screen intent → battery → connect.

## Push and tokens

- **FCM token**: Firebase push address of this phone.
- **Token ID**: Server-side ID of the stored FCM token record (`tokenId`). Not the FCM token itself.
- **Token sync**: Sending the current FCM token to HangVidU (`registerNativePushToken`). Also how a pending pairing learns it is connected.
  - Note: `TokenSyncManager`/`TokenSyncStore` own all pairing state, not just token sync.
- **Daily check-in**: A token sync run once a day in the background (`CheckInWorker`). If HangVidU no longer accepts the phone, it posts one "stopped working" notification until a sync succeeds again.
- **Call push**: A data-only FCM message about a call. Parsed into a **call payload** (`CallPayload`).
- **Push message type**: `incoming_call`, `missed_call`, or `stop_ringing`. The wire values `call_answered` and `call_declined` both map to `stop_ringing`.

## Calls

- **Room ID**: HangVidU conversation ID (`roomId` in the push). Sent to HangVidU as `conversationId` in URLs.
  - *Not to confuse with*: **join room ID** (`joinRoomId`), passed through unchanged to the answer URL.
- **Call invite ID**: ID of one specific call attempt. Preferred over room ID when checking whether two pushes are the same call.
- **Ringing**: Looping ringtone + vibration + call notification/full-screen UI, run by `IncomingCallService` and `CallRinger`. Stops on answer, decline, stop-ringing push, missed-call push, call audio starting, or the 40 s timeout.
- **Active call**: The call that is currently ringing (`ActiveCallState`). Not a call in progress; the Ringer never handles the call itself.
- **Answer**: Stop ringing and open HangVidU's answer URL. The URL param is `accept=1`; use "answer" everywhere else.
  - *Avoid*: accept (outside the URL param)
- **Decline**: Stop ringing and call `declineNativeCall` so the caller stops ringing too.
- **Test call**: A fake incoming call started on this phone (`CallPayload.testCall()`). It rings like a real call but never contacts HangVidU. The button is labelled "Test ringtone".
- **App hibernation**: Android pausing an app that hasn't been used for a few months. A hibernated Ringer gets no call pushes and loses its permissions. The "All set" screen offers an optional button to turn this off.
  - *Avoid*: sleeping apps, pause-if-unused, unused app restrictions (Android's API name)
- **Ringer marker**: `ringer=1` on every URL the Ringer opens, so HangVidU on this phone skips its own call dialog, ringtone, and Web Push.

## Build and release

- **Signing key**: The release keystore certificate that signs the APK. Android only installs an update over an app with the same signing key. Never change it.
- **Firebase API key**: The `current_key` in `app/google-services.json`, built into every APK. Lets the app reach Firebase push services; it is not a secret. Play Protect flagged the old one on 2026-12-04.
  - *Not to confuse with*: signing key, device credentials.
