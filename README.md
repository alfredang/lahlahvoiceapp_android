# LahLah Voice for Android

Say what you mean, in any app. LahLah Voice turns natural speech into finished text: it removes
pause fillers and false starts, follows spoken corrections ("Tuesday, no wait, Wednesday"), and
writes what you intended, with Gemini Nano on phones that have it.

**[Get it on Google Play](https://play.google.com/store/apps/details?id=sg.com.tertiarycourses.lahlahvoice)**

This is the Android version of [LahLah Voice for Mac, Windows and iPhone](https://github.com/alfredang/lahlahvoiceapp).

| Dictate | Keyboard | Personalize | About you |
|---|---|---|---|
| ![Dictate](screenshots/01-dictate.png) | ![Keyboard](screenshots/02-keyboard.png) | ![Personalize](screenshots/03-personalize.png) | ![About you](screenshots/04-about-you.png) |

## Features

- **Dictate in the app:** tap the mic, speak, tap again. Copy or share the result.
- **Voice keyboard:** turn on the LahLah Voice keyboard and dictate into any app. Android lets a
  keyboard use the microphone once the app has permission.
- **Several languages at once** (Android 14 and later): choose a main language and up to two more,
  such as English and Mandarin. LahLah Voice hears which one you use and writes in it.
- **Gemini Nano** (on supported phones such as the Pixel 9 and Galaxy S25) works out what you meant,
  fixes words the recogniser misheard and applies your writing style. Other phones use the
  built-in rules.
- **Writing styles:** Clear and concise (the default), Casual, Polished, Very casual, As spoken.
- **About you:** notes ("I teach group theory") and a sample of your writing. They help the model hear
  the right word and match your tone, and are never added to your text.
- **Dictionary** for names and terms, and **history**, both kept on the phone.

## How it works

```
Microphone → Android SpeechRecognizer (on-device when available) → rules → Gemini Nano → dictionary → text
```

- **Rules** (`core/TranscriptCleaner.kt`) are a port of the Mac and iPhone rules: fillers,
  stutters, "scratch that", "no wait" and "five, no, six" corrections, spoken punctuation and numbered
  lists.
- **Gemini Nano** (`core/GeminiEditor.kt`) runs through Android AICore with ML Kit GenAI. Its output
  is rejected (`core/Faithfulness.kt`) if it answers a dictated question, invents or loses a number, or
  leaves out a phrase. Any failure keeps the rule-based text.
- **Speech** (`speech/Dictation.kt`) prefers the on-device recogniser. If the phone lacks the offline
  pack for the language, it asks Android to download it and uses the standard recogniser meanwhile.
  `speech/SpeechLanguages.kt` asks the recogniser which languages it has and what it calls them:
  Google's knows Mandarin as `cmn-Hans-CN`, not `zh-CN`.
- **Several languages:** on Android 14 and later the recogniser detects the language and switches by
  itself. It starts its running text again at a pause or a change of language, so `core/HeardText.kt`
  keeps the earlier parts.
  Pauses don't end a dictation; tapping the mic again does. A pause or an "um" on its own adds nothing.
- **Keyboard** (`ime/VoiceKeyboardService.kt`) is an input method with a mic, space, delete,
  enter and a key to switch back to your usual keyboard.

## Build

Requires JDK 17+ (Android Studio's bundled JBR) and the Android SDK (platform 36).

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew :app:testDebugUnitTest      # Rule, dictionary and faithfulness tests
./gradlew :app:assembleDebug          # Debug APK
./gradlew :app:bundleRelease          # Signed AAB for Google Play
```

Release signing reads `keystore.properties` and `upload-keystore.jks`, which are git-ignored.

| Path | Contents |
|---|---|
| `app/src/main/java/.../core` | Rules, Gemini Nano editor, faithfulness check, pipeline, storage |
| `app/src/main/java/.../speech` | Speech recogniser wrapper |
| `app/src/main/java/.../ime` | The LahLah Voice keyboard |
| `app/src/main/java/.../ui` | Dictate, Personalize and About screens (Jetpack Compose) |
| `screenshots`, `distribution` | Play Store screenshots, icon and feature graphic |

## Known limits

- Gemini Nano is only on recent flagship phones. Elsewhere the rules handle English fillers and
  corrections, but not tone or misheard words.
- AICore may decline Gemini Nano requests from the keyboard, since it isn't the app in front. The
  rules are used then.
- Detecting languages needs Android 14 and each language's offline pack. Google's on-device
  recogniser has no Malay, so choose Malay as the main language to use it.
- Spoken-correction rules are English. Other languages rely on Gemini Nano.

## Privacy and terms

No account and no LahLah Voice server. Dictation history stays on the phone. Speech is recognised on
the phone when it has the language pack, otherwise by the phone's speech service. Google's ML Kit
(which runs Gemini Nano) sends Google anonymous diagnostics such as timings and error codes, never the
text. The Play Data safety form declares voice recordings (processed ephemerally), diagnostics and
device IDs. See the
[privacy policy](https://www.tertiaryinfotech.com/privacy) and
[terms of service](https://www.tertiaryinfotech.com/terms).

© 2026 Tertiary Infotech Academy Pte Ltd
