# Claude Glasses

**Claude inside your Ray-Ban Meta glasses, on Android.**

Say "Hey Claude" (or tap a button), talk through the glasses' microphone and hear Claude answer
through their speakers. When your question is about what you're looking at ("what's this?",
"read this to me", "translate the menu"), Claude takes a photo with the glasses' camera on its own
and looks at it. It can also use your phone: calls, messages, maps, music, timers, reminders,
calendar, weather, news and more.

It's a personal side project, not an official Meta or Anthropic product. Everything runs on your
phone and talks directly to the Anthropic API with **your own API key**. There is no server in
between.

> **Languages:** English, Italiano, Español, Français, Deutsch and Português. The app follows
> your phone's language (or the per-app language in Android settings) and falls back to English.
> Claude answers, listens and speaks in that language too. Want another one? See
> [Contributing](#contributing).

## Screenshots

| Talk | Conversation | What I can do | Memory | Settings |
| --- | --- | --- | --- | --- |
| <img src="https://raw.githubusercontent.com/martucc/rayban-claude/ui-shots/dev.martucc.raybanclaude.ui_ScreensSnapshotTest_homeEmpty.png" width="160"> | <img src="https://raw.githubusercontent.com/martucc/rayban-claude/ui-shots/dev.martucc.raybanclaude.ui_ScreensSnapshotTest_homeConversation.png" width="160"> | <img src="https://raw.githubusercontent.com/martucc/rayban-claude/ui-shots/dev.martucc.raybanclaude.ui_ScreensSnapshotTest_guide.png" width="160"> | <img src="https://raw.githubusercontent.com/martucc/rayban-claude/ui-shots/dev.martucc.raybanclaude.ui_ScreensSnapshotTest_memory.png" width="160"> | <img src="https://raw.githubusercontent.com/martucc/rayban-claude/ui-shots/dev.martucc.raybanclaude.ui_ScreensSnapshotTest_settings.png" width="160"> |

(The screenshots are rendered automatically by CI from the real UI code.)

## What it does

- **Vision**: "what's in front of me?", "translate this menu", "summarize this page", "what plant
  is this?", "how many calories?", "save this receipt".
- **Hands-free**: "Hey Claude" wake word, offline (Vosk), even with the screen off. Music is
  paused while you talk and resumed after.
- **Phone**: calls (with a 3-second "cancel" window), WhatsApp/SMS with voice confirmation,
  Google Maps navigation, Spotify, timers, alarms, reminders, calendar, flashlight, Do Not Disturb.
- **Messages**: incoming notifications read in the glasses, reply by voice.
- **Your day**: "good morning" briefing with weather, agenda, reminders and news.
- **Live translator**: listens to someone speaking another language and translates in your ear.
- **Notes and memories**: "take a note…", "remember this" (with a photo), "where did I park?".
- **Health** (optional): steps, sleep, heart rate, weight and workouts from Health Connect, read-only.
- **It gets to know you**: Claude starts knowing nothing about you, not even your name. As you
  talk, it learns your name, the people in your life, your tastes and habits, and keeps a short
  diary of your conversations. You can see, edit or wipe all of it in the **Memory** tab. It's
  stored only on your phone. You can also import what another AI assistant knows about you.
- **Voices**: Android TTS, free offline neural voices (Kokoro / Piper via sherpa-onnx), or
  [Cartesia](https://cartesia.ai) with your own key.

## How it works

```
glasses ──BT──▶ mic ─▶ speech recognition (Android, or Meta on-glasses speech)
                              │
                              ▼
                    Anthropic API (Claude) ◀── photo from the glasses
                              │                (Meta Wearables Device Access Toolkit,
                              ▼                 only when needed)
glasses ◀──BT── voice (Android TTS / neural voice on the phone)
```

- **Camera**: [Meta Wearables Device Access Toolkit](https://wearables.developer.meta.com/) 1.1.0.
  The camera stream only starts for the photo and stops right after (battery, privacy LED).
- **Claude**: official Java SDK `com.anthropic:anthropic-java`, direct calls from the phone to
  `api.anthropic.com`. Model and effort are configurable in Settings.
- **Keys**: encrypted with AES-256-GCM, key held in the Android Keystore; app backups are disabled.
- **All processing on the phone**, never on the glasses.

## Requirements

- Ray-Ban Meta glasses (tested on Gen 2) paired with the **Meta AI** app.
- An Android phone, **Android 12+, 64-bit ARM** (arm64-v8a).
- **Your own Anthropic API key** from [console.anthropic.com](https://console.anthropic.com).
  Usage is billed to you by Anthropic, so set a low monthly spending limit.
- **Developer Mode** enabled in the Meta AI app (third-party apps can't use the glasses' camera
  without it).

## Install

1. **API key**: create one at [console.anthropic.com](https://console.anthropic.com) and set a
   monthly spending limit.
2. **Meta Developer Mode**: in the Meta AI app go to Settings → App info, tap the version number
   several times until Developer Mode appears, then turn it on.
3. **APK**: on your phone open the [latest release](../../releases/latest), download
   `ClaudeGlasses-N.apk` and install it (allow your browser to install unknown apps).
4. Open **Claude Glasses**, paste your API key, tap **Connect glasses** (Meta AI opens, confirm),
   then **Allow camera**.
5. Tap the orb and talk, or turn on "Hey Claude" in Settings. Say "stop" to end.

Updates install over the previous version and keep your settings and memory.

## Limitations

- "Hey Meta" can't be used by third-party apps, so the wake word is "Hey Claude", detected on
  the phone.
- The Meta toolkit is a developer preview: the app can't be published on the Play Store and is
  for personal use. You need Developer Mode.
- While Claude listens through the glasses' Bluetooth "call" channel, music quality drops; the app
  closes that channel as soon as it can.

## Build it yourself

Android Studio or the command line, JDK 17:

```
./gradlew assembleRelease
```

Without a signing key the build is signed with the debug key. The neural voice needs the
sherpa-onnx native libraries: see the `Download sherpa-onnx native libs` step in
[`.github/workflows/build-apk.yml`](.github/workflows/build-apk.yml).

CI: every pull request is built by `pr-check.yml` without any secrets (debug-signed APK as an
artifact). Every push to `main` is built by `build-apk.yml`, signed with the release key from the
repository secrets, and published as a GitHub Release.

## Feedback

In the app: **Settings → Language and help → Report a problem / Suggest a feature**. It opens a
GitHub issue with your build, phone and language already filled in. You can also
[open an issue](../../issues/new/choose) directly.

## Contributing

Contributions are welcome, from bug reports to code. See [CONTRIBUTING.md](CONTRIBUTING.md).
Good places to start:

- **Translations**: new languages, or better wording in the existing ones (`app/src/main/res/values-xx/strings.xml`).
- **Testing on other phones and glasses** (Oakley Meta, Ray-Ban Meta Gen 1) and reporting what breaks.
- **Wake word**: better accuracy, fewer false triggers.
- **Tap-to-talk** using the glasses' touchpad events (`mwdat-inputs`).

## Support the project

If Claude Glasses is useful to you and you want to help me keep working on it, you can donate on
[PayPal](https://www.paypal.me/nicolomartuccio). Thank you!

## Disclaimer

Not affiliated with, endorsed by or sponsored by Meta or Anthropic. Ray-Ban is a trademark of
Luxottica; Meta and Claude are trademarks of their owners. Use at your own risk, especially while
driving: keep your eyes on the road.
