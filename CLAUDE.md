# CLAUDE.md

Android app (Java 17, minSdk 28) that brings chosen apps' notifications and audio to Android Auto.
User documentation is in [README.md](README.md).

```bash
export JAVA_HOME=$(brew --prefix openjdk@21)/libexec/openjdk.jdk/Contents/Home
./gradlew testDebugUnitTest lintDebug assembleDebug --parallel
```

Always run lint: tests run on the computer's Java and miss calls that crash on older phones.

## Flow

```
notification → BridgeListener (chosen apps only) → NotificationKind → MirrorEngine
             → MirrorReader (content) + BridgeStore.Target (where answers go) → BridgeNotifier
car answer   → TargetResolver → ReplyReceiver → the app's reply, or VoiceCommand → its button
write first  → ChatBook (chats that wrote) → MediaBridgeService → WriteTo asks → ReplyReceiver
audio        → MediaBridgeService ↔ MediaMirror ↔ the other app's MediaSession
```

## Rules

- **Never add the `INTERNET` permission**, analytics or crash reporting.
- **Apps are off until the user chooses them.**
- **A button is pressed only on an unambiguous answer**, never when it needs an unlocked phone, and
  never after its notification is gone.
- **An answer is valid only for what was read out.** Every car action carries `Mirror.identity()`;
  apps reuse notifications, so compare it with the current target before acting.
- **Chats are found by the notification key**, never by their title. `ChatBook` matches names the
  driver says, but only one certain chat may fit, and the car names it before anything is sent.
- **Google's assistant never sees the list of chats**; `onGetRoot` checks the
  caller's uid and `childrenFor` its name, because it can ask for any folder.
- **Never impersonate another app** or fake the Google Play install mark.
- Android Auto shows a message only if it is a `MessagingStyle` notification with sound and with
  both a reply and a mark-as-read action. Sideloaded apps cannot use the Car App Library.
- Every string goes in `values/` and in each `values-<lang>/` (`TranslationsTest` checks it).
- Reproduce a bug with a failing test first.
- Record changes to inherited files in `CHANGES.md`; keep `LICENSE`, `NOTICE`, `ATTRIBUTIONS.md`.
