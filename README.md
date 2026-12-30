# Omni Auto Bridge

Brings to Android Auto what it leaves out: chats from apps without car support, alerts whose
buttons you press by voice, and the controls of audio apps that never made it to the car.

> **Unofficial.** Not affiliated with, endorsed by, or sponsored by Google or by the makers of the
> apps it works with. See [DISCLAIMER.md](DISCLAIMER.md).

> **Early version.** Tested automatically and on an emulator, not yet in a real car. There is no
> signed release: build it from source. Translations other than Italian and English have not been
> reviewed by native speakers.

## What it does

| | In the car |
|---|---|
| **Messages** | Read out, with a voice reply sent by the original app |
| **New messages** to people who wrote to you | Pick a chat and dictate: see [below](#write-first) |
| **Alerts** (calendar, intercom, home, …) | Read out, with the buttons you can say: "You can answer: Open, Ignore" |
| **Audio** from apps without car support | Title, cover, play, pause, skip and seek under "Omni Auto Bridge" |

Every app is **off until you choose it**, in one of two modes: *Messages only* or *Messages and all
alerts*. Audio needs no choice: apps that already support Android Auto are left alone.

The app has **no Internet permission**, and copies disappear when the car disconnects.

## Write first

Google's assistant does not pass "send a Telegram message to Anna" to apps like this one. There are
two other ways:

- **On the car screen:** open Omni Auto Bridge among the audio apps, then *Write a message*, and tap
  the chat.
- **By voice (not verified in a car yet):** "Hey Google, play *Telegram Anna* on Omni Auto Bridge".
  "Play" is the only request the assistant hands over.

Either way the car shows "Message for Anna (Telegram)": open it and dictate. Nothing is sent before.

The original app sends the message, through the reply action of a notification it has shown. So a
chat is listed only **after it has written to you** since the app was started, and the list is never
saved. Two chats that look the same, groups without a name and apps that do not identify their chats
are left out.

## Voice buttons: when nothing is pressed

A button may open a gate, so a guess is worse than asking again.

- The answer must be the button's label or its first words, and must fit one button only.
  "Open" presses *Open gate*; it presses nothing if there is also *Open garage*. "Don't open"
  presses nothing.
- Buttons that require unlocking the phone, open a screen, or ask for text are not offered. Older
  versions cannot tell them apart, so voice buttons need **Android 12**.
- An answer counts only for the alert that was read out. If the app changes it meanwhile, nothing
  is pressed and the new alert is read instead.
- Each announcement can be answered once. When the notification goes away, so do its buttons.

"Button pressed" means the app accepted the command, not that the gate has opened.

## Limits

- **No messages to people who have not written yet**: see [Write first](#write-first).
- **Alerts reach the car as messages**, because Android Auto shows no other notifications.
- **Quiet notifications stay on the phone**, and so do calls, progress bars and whatever is hidden
  on the lock screen.
- **Audio must be started on the phone.** The car cannot browse the other app's catalogue, and
  custom buttons such as "like" are not copied.
- **No dashboards.** Apps with their own screens reach Android Auto only through Google Play.

## Set up

Needs Android 9 or newer. [Build the APK](#build), install it, open the app and follow the rows on the main screen:
notifications, notification access, Android Auto's own notification access, battery, and *Unknown
sources* in Android Auto's developer settings. Then tap **Choose apps**.

The app follows the system language: English, Italian, Spanish, French, German, Portuguese, Russian,
Ukrainian, Turkish, Arabic (right-to-left) and Simplified Chinese. On Android 13 and newer you can
also pick it in the system settings.

First time, **while parked**, tap **Send a test message** and check that it shows in the car. If it is only in
the car's notification list, turn on pop-ups (banners) for the app's messages in the phone settings.

## Build

Needs JDK 17+ and the Android SDK (platform 36).

```bash
echo "sdk.dir=$HOME/Library/Android/sdk" > local.properties
./gradlew testDebugUnitTest lintDebug assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Credits and license

Built on [mmiller7/telegram_bridge](https://github.com/mmiller7/telegram_bridge) by way of Telegram
Auto Bridge. [Apache License 2.0](LICENSE); see [CHANGES.md](CHANGES.md), [NOTICE](NOTICE) and
[ATTRIBUTIONS.md](ATTRIBUTIONS.md).
