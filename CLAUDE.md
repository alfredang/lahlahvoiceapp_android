# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

LahLah Voice for Android turns speech into finished text, in the app and in any other app through its own voice keyboard (an input method). Kotlin, Jetpack Compose, Material 3, single `:app` module. There is no LahLah Voice server and no account: speech goes through Android's `SpeechRecognizer` (on-device when the language pack is installed), then rule-based cleaning, then Gemini Nano through ML Kit GenAI (`mlkit.genai.prompt`) on phones that have it. All data stays on the phone. It is the Android version of LahLah Voice for Mac, Windows and iPhone at `../../iOS/lahlahvoiceapp`. Always write "LahLah" with two capital Ls.

## Identity (never change)

- applicationId and namespace are both `sg.com.tertiarycourses.lahlahvoice`.
- Publishes on the corporate Google Play account only (Tertiary Infotech Academy Pte Ltd).

## Commands

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
export ANDROID_HOME="$HOME/Library/Android/sdk"
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest      # CleanerTest: rules, dictionary, faithfulness, languages, HeardText
./gradlew :app:testDebugUnitTest --tests "sg.com.tertiarycourses.lahlahvoice.CleanerTest.spokenCorrections"
./gradlew :app:lintDebug
./gradlew :app:bundleRelease          # signed AAB, needs keystore.properties and upload-keystore.jks
```

All unit tests are in one class, `app/src/test/java/sg/com/tertiarycourses/lahlahvoice/CleanerTest.kt`. There are no instrumented tests (`app/src/androidTest` does not exist). There is no `scripts/` folder and no release script in this repo.

## Architecture

Source is in `app/src/main/java/sg/com/tertiarycourses/lahlahvoice/`. The data flow is:

```
Microphone -> speech/Dictation -> core/DictationPipeline (rules -> Gemini Nano -> dictionary) -> text
```

- `speech/Dictation.kt` wraps `SpeechRecognizer` for one dictation. It prefers the on-device recogniser, asks Android to download a missing offline pack and uses the standard recogniser meanwhile, and keeps listening through pauses until `stop` is called. It must be used from the main thread. `speech/SpeechLanguages.kt` asks the recogniser which languages it has and under which names.
- `core/HeardText.kt` joins the pieces of one dictation. With several languages (Android 14 and later) the recogniser restarts its running text at a pause or a change of language, so the earlier parts are kept here.
- `core/DictationPipeline.process` is the one entry point for turning a raw transcript into text. `TranscriptCleaner` (rules: fillers, stutters, "scratch that", "no wait", spoken punctuation, numbered lists) always runs. `GeminiEditor` then rewrites in the chosen `WritingStyle`; it returns null on any failure and the rule-based text is kept. `Faithfulness` rejects model output that answers a dictated question, invents or loses a number, or drops a phrase. The user's dictionary is applied last.
- `core/Store.kt` is the only persistence: a singleton (`Store.get(context)`) over the `lahlah` SharedPreferences file, exposing settings, history, dictionary and notes as `StateFlow`s. Lists are stored as JSON through `toJson`/`fromJson` in `core/Models.kt`. The app and the keyboard run in the same process and share this one store.
- There are two front ends over the same pipeline. `MainActivity` hosts three tabs (Dictate, Personalize, About) switched by a `rememberSaveable` index, with no Navigation library and no ViewModels: screens take the `Store` directly. `ime/VoiceKeyboardService.kt` is an `InputMethodService` built with a classic XML layout (`res/layout/keyboard.xml`), not Compose, declared through `res/xml/method.xml`.
- `core/` is plain Kotlin apart from `Store` and `GeminiEditor`, which is why `CleanerTest` can cover the rules, the faithfulness check, language detection and `HeardText` as JVM unit tests.

`TranscriptCleaner`, `Faithfulness`, the writing styles and the `ui/Theme.kt` palette (`Brand`) are ports of the Mac and iPhone app. Keep the rules the same on both sides.

Config and signing: `local.properties` holds `sdk.dir`. Release signing is read from `keystore.properties` at the repo root (keys `storeFile`, `storePassword`, `keyAlias`, `keyPassword`), with the upload keystore `upload-keystore.jks` beside it. Both are gitignored. There are no API keys. `BuildConfig` is used for `VERSION_NAME`, `VERSION_CODE` and `DEBUG` only.

## Gotchas

- Recogniser language names differ from the app's tags: Google's recogniser calls Mandarin `cmn-Hans-CN`, and asking for `zh-CN` finds nothing. Go through `Languages.match` and `SpeechLanguages.Support.nameOf`, never pass a tag from `Languages.all` straight to the recogniser.
- Do not call `SpeechLanguages.refresh` during a dictation: closing its recogniser disconnects the one that is listening.
- A pause or an "um" on its own must add nothing: `DictationPipeline.isSilence` is checked before and after the rules (fixed in 1.1.1, covered by `aPauseAloneIsNotSpeech` and `hesitationAloneLeavesNothing`).
- The spoken-correction rules are English only. Other languages get `removeRepeats` and rely on Gemini Nano.
- AICore may decline Gemini Nano requests from the keyboard, because the keyboard is not the app in front. The rules are used then (README, "Known limits").
- minSdk is 26 for ML Kit GenAI. On-device recognition needs Android 12, recogniser language lists Android 13, and several languages at once Android 14, so these paths are guarded by SDK checks.
- Debug builds only, Android 13 and later: if `files/test.pcm` exists in the app's files folder (16 kHz, mono, 16-bit PCM), `Dictation` plays it to the recogniser once in place of the microphone and then deletes it. Use it to check recognition on an emulator.
- `Store` runs a one-time migration (`clearStyleOnce`) that moves a stored Casual style to the new default, Clear and concise. Keep the SharedPreferences keys stable or saved history and settings are lost.
- The release build is minified and resource-shrunk. `app/proguard-rules.pro` keeps `com.google.mlkit.genai.**`.
- Privacy wording matters for Play: the Data safety form declares voice recordings (processed ephemerally), diagnostics and device IDs because of ML Kit. Keep the README, `distribution/listing/full_description.txt` and the About screen consistent with that, and use only `https://www.tertiaryinfotech.com/privacy` and `/terms`.
- Each release is recorded at the top of `CHANGELOG.md` with its versionCode and a `### Play submission` section.
- `screenshots/` and `distribution/` hold the Play screenshots, icon and feature graphic.
