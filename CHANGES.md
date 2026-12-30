# Changes from Telegram Auto Bridge 1.2

Every source file moved from `dev.matthew.aamessagebridge` to `dev.omniautobridge`.

- **Any app, chosen by the user.** `AppRules` and `AppMode` replace the fixed list of Telegram
  packages; `AppsActivity` is the screen to choose them.
- **Alerts.** `NotificationKind` tells messages, alerts and phone-only notifications apart;
  `MirrorReader` turns each into what the car says.
- **Buttons by voice.** `VoiceCommand` reads a notification's buttons and matches the answer.
- **Answers are bound to what was read out** (`Answer`, `Mirror.identity()`), because any app may
  reuse a notification for another chat or alert.
- **Audio.** `MediaBridgeService` and `MediaMirror` show and control other apps' audio.
- **Writing first.** `ChatBook` remembers the chats that wrote, `WriteTo` asks for the text.
- Messages name the app they come from, and messages written by the user are not read back.
- `MirrorEngine` was split: `MirrorReader`, `NotificationActions` and `Bitmaps` are new files.
- Texts no longer mention Telegram, in all 11 languages.
- Lint errors stop the build. New icon colour and `applicationId`.
