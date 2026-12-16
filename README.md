# NotchClip

<p align="center"><img src="design/NotchClip-Logo.svg" width="96" alt="NotchClip logo"></p>

<p align="center">
  <a href="https://github.com/Sowan3k/NotchClip/raw/main/download/NotchClip.apk"><img src="https://img.shields.io/badge/Download%20APK-v1.3.2-D6452B?style=for-the-badge&logo=android&logoColor=white" alt="Download APK"></a>
</p>

NotchClip turns speech into clipboard text on Android. While a Reel or Short plays in any app, you shake the phone (or tap the Quick Settings tile, the edge button or the notification) and NotchClip starts listening. A small capsule appears at the top of the screen near the camera notch, and the other app keeps playing. Shake again or tap the capsule to stop. NotchClip transcribes the speech on the phone, copies the text, shows "Copied" and the capsule disappears.

It also brings back the old Assistant "What's on my screen": **Screen text** freezes the current screen so you can copy any text on it, or translate it in place.

Everything runs offline. Audio, screenshots and text never leave the phone, and nothing is uploaded anywhere.

## Download

Tap the **Download APK** button above, or use [this direct link](https://github.com/Sowan3k/NotchClip/raw/main/download/NotchClip.apk) (version 1.3.2, 20.6 MB, SHA-256 `bc9e8e3508f4e2a76353bc1c0ff9510f89a0383141bedfcc99b4bc9b0bd05ce3`). Open the file on your phone and allow installing from your browser or file manager when Android asks. On first launch the app guides you through picking a speech model (about 148 MB for the recommended one), microphone access and the shortcuts.

Requirements: Android 8.0 or newer, a 64-bit phone (arm64), and about 300 MB free space. Screen text needs Android 11 or newer.

## Features

- Start and stop from a shake, the Quick Settings tile, a home screen widget, app shortcuts, an edge button, the notification, or the assistant gesture.
- A notch capsule that shows recording, transcribing and copied states, with a live level and timer.
- Local transcription with whisper.cpp (English models: base.en, base.en q5_1 and small.en q5_1).
- Transcription runs in chunks while you record, so after stop only the last few seconds are left to process.
- Voice activity detection (Silero VAD) skips silence and music, so silent clips never overwrite your clipboard.
- History with search, pin, edit, share, export and retention settings.
- Optional filler-word removal, paragraph breaks and "append to last copy" mode.
- Light and dark themes in warm off-white and charcoal with a vermilion accent.
- A floating pill-shaped tab bar at the bottom with Transcribe, History, Model and Settings, so every main screen is one tap away.

<p align="center"><img src="design/screenshots/navbar-light.png" width="380" alt="Bottom tab bar, light theme"> <img src="design/screenshots/navbar-dark.png" width="380" alt="Bottom tab bar, dark theme"></p>

## Screen text: copy and translate what's on screen

Start Screen text from its Quick Settings tile (Settings, then Screen text, then Add). Screen text doesn't use Android's floating accessibility button. If one appears on the edge of your screen, open Android Settings, then Accessibility, then NotchClip Screen text, and turn off its shortcut. Keep Screen text itself on.

On Xiaomi, Redmi and POCO phones, HyperOS can close NotchClip in the background and then block Screen text from restarting. Android Accessibility then shows "Not working", and NotchClip shows "Stopped" with a Restart button. To prevent it, open NotchClip's App info, turn on Autostart and set Battery saver to No restrictions. Also lock NotchClip in Recents. NotchClip's Screen text settings link to these.

The screen freezes under a small dark bar:

- **Copy**: text lines stay bright while the rest dims. Tap a block to copy it, drag across words to select exactly what you want, or tap **Copy all**.
- **Translate**: each block is translated on the phone and drawn over the original, on a patch of the original background colour, in a matching text colour and weight, sized to fit. Tap any translated block to copy it. The chip shows the languages; tap it to switch the target.
- Back, the close button or a tap outside the text closes it. Going home closes it too.

Turn it on in Settings, Screen text. Android lists it under Accessibility as "NotchClip Screen text". Android 13 and newer mark apps installed from a file as restricted: if the switch is greyed out, open App info, tap the menu at the top right and choose "Allow restricted settings".

<p align="center"><img src="design/screenshots/screentext-copy.png" width="300" alt="Screen text, copy mode with a drag selection"> <img src="design/screenshots/screentext-translate.png" width="300" alt="Screen text, translate mode"></p>

The two images above are rendered on a computer from the real overlay code, over a made-up Spanish page with hand-written English. On a phone, ML Kit does the reading and translating.

How it works:

1. An accessibility service, used only for this, calls `AccessibilityService.takeScreenshot()` (Android 11+). There is no screen-recording prompt. It has no access to window content and listens to no events, except while the overlay is open, when it only notices the home screen so it can close.
2. The frozen frame is shown at once in an accessibility overlay window, with a scanning shimmer while ML Kit Text Recognition v2 (bundled Latin model) finds blocks, lines and words with their exact positions.
3. Translate mode detects the language of each block with ML Kit Language ID, translates with ML Kit on-device Translation, samples the background around each block and the colour and weight of its letters, masks the original and lays the translation out with the largest font size that fits.
4. Protected screens (banking apps, DRM video) come back black from Android. Screen text notices and shows a short message instead.

Language packs are about 30 MB each and download only when you tap Download, from Google's ML Kit servers. After that, translation works with no connection. Manage them in Settings, Screen text, Language packs. You can limit downloads to Wi-Fi.

Limits: ML Kit reads Latin-script text (English, Spanish, French, German, Indonesian, Malay, Vietnamese and many more). It cannot read Bengali, Hindi, Arabic or other scripts from the screen yet, but it can translate into all of its 50+ languages, Bengali included.

## How it works

1. The microphone records 16 kHz mono PCM through a foreground service of type microphone. Audio goes to a temporary WAV file in the app's private cache.
2. `SpeechChunker` cuts the live audio at natural pauses into chunks of about 8 to 20 seconds. Each finished chunk is transcribed in the background while recording continues.
3. Each chunk is normalized for loudness, run through Silero VAD and decoded by whisper.cpp with greedy decoding (Fast, the default) or beam search (Thorough). The end of the previous chunk's text is passed as a prompt, so names, casing and punctuation stay consistent across chunks.
4. The encoder window is sized to the chunk (dynamic `audio_ctx`) instead of Whisper's fixed 30 seconds, which cuts encoder time for short clips.
5. If VAD removed a quiet stretch that still holds sound, `ChunkTranscriber` raises its level and checks it again with a lower VAD threshold. It keeps the result only if Whisper is confident in at least two words, which recovers speech from a phone speaker while dropping music. Every pass uses VAD, and every native call has a time limit, so music can never keep the app transcribing.
6. `TranscriptCleaner` joins segments, removes repeated or hallucinated lines, and the result goes to the clipboard.

## Privacy and permissions

| Permission | Why |
|---|---|
| Microphone | Records speech only after you start a capture. |
| Foreground service (microphone) | Lets the shake shortcut start the mic while another app is on screen. Android requires a notification for it. |
| Notifications | Shows recording controls and the Ready mode notification. |
| Display over other apps | Shows the notch capsule and the optional edge button. |
| Internet | Downloads the speech model once, from Hugging Face, and translation packs you ask for, from Google ML Kit. Recordings, screenshots and text are never sent anywhere. |
| Run at startup | Offers to turn Ready mode back on after a reboot. It never starts the mic by itself. |
| Accessibility service (optional, Screen text) | Takes a screenshot only when you start Screen text. Off until you turn it on. It cannot read window content, and the screenshot is kept in memory only while Screen text is open. |

NotchClip does not use root, and it never listens to the power, volume, screenshot or emergency buttons itself. The only accessibility service is the optional Screen text one above. It doesn't ask for Android's floating accessibility button or a volume-key shortcut. NotchClip does not read your clipboard, and it does not log audio, screen or transcript contents.

If NotchClip ever closes unexpectedly, Settings, then About shows a "Last crash" report with Copy and Delete buttons. It holds only the error and where it happened in the code: no audio, screen text or transcripts. It stays on the phone unless you copy it.

ML Kit includes Google's usage-statistics uploader. NotchClip removes its upload backend in the manifest, so those statistics are deleted on the phone instead of being sent.

If you only use the tile or the widget, you can leave Ready mode off and no notification stays in the shade. Ready mode is only needed for the shake shortcut and the edge button. Its notification has its own "Ready mode" channel. Open Settings, then Reliability, then "Hide the Ready notification" to turn it off without hiding recording alerts.

## Build from source

You need JDK 17, the Android SDK (platform 36, build tools 36.0.0), NDK 28.2.13676358 and CMake 3.31.6.

```bash
git clone https://github.com/Sowan3k/NotchClip.git
```

```bash
cd NotchClip
```

```bash
./gradlew assembleDebug
```

Builds include arm64-v8a only. Add `-PwithX86=true` for an x86_64 build that runs on emulators.

The debug APK is written to `app/build/outputs/apk/debug/`. It installs alongside the release app as `app.notchclip.debug`.

For a signed release build, create `keystore.properties` in the project root (it is ignored by git):

```properties
storeFile=/path/to/your-release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

```bash
./gradlew assembleRelease
```

The signing key for the published APK is not in this repository. An APK you build with your own key cannot update an installed copy of the published one; uninstall first.

## Tests

```bash
./gradlew testDebugUnitTest
```

The unit tests cover Screen text's word selection, text joining and colour sampling, closing Screen text right after a copy (the 1.3.0 crash), the shake detector, the capture state machine, the chunker, the chunk merger and the transcript cleaner. `HostPipelineTest` runs the app's real JNI and transcription path on a Linux host build of whisper.cpp against WAV files. It is skipped unless `NOTCHCLIP_HOSTLIB`, `NOTCHCLIP_BACKENDS`, `NOTCHCLIP_MODEL`, `NOTCHCLIP_VAD` and `NOTCHCLIP_AUDIO` are set.

Measured with that host test (base.en, 4 x86 threads, LibriSpeech clips joined into 11 to 65 second files, some mixed with music or played through a simulated phone speaker): 12 second chunks matched 20 second chunks in accuracy, while 5 second chunks doubled the word error rate. The dynamic encoder window was 30 to 40% faster with the same accuracy (11.0% vs 10.9% word error rate). Greedy decoding was as accurate as beam search (10.4% vs 11.0%) and about 30% faster, so it is the default. On music-only audio, 1.1.1 returns nothing in about 1 second, where 1.1.0 took about 15 seconds and invented text. These are desktop numbers; phones are slower, and the relative gains are what carry over.

## Project layout

```
app/src/main/java/app/notchclip/
  audio/        mic capture, chunker, PCM math, WAV files
  capture/      foreground service, capture session, notifications, clipboard, trampoline
  core/         capture state machine and settings
  data/         Room history
  model/        model catalog, download service, checksum verification
  overlay/      notch capsule and edge button views
  screentext/   Screen text: accessibility capture, OCR, overlay, translation
  shake/        shake detector
  shortcuts/    Quick Settings tile and widget
  transcribe/   whisper.cpp bridge, chunk transcriber, transcript cleaner
  ui/           Compose screens, components and theme
app/src/main/cpp/
  notchclip_jni.cpp   JNI bridge to whisper.cpp
  whisper.cpp/        vendored whisper.cpp (CPU backend only)
design/          logo and mark SVGs
```

## Third-party software

- [whisper.cpp](https://github.com/ggml-org/whisper.cpp), MIT License, vendored at commit c331e9ca. See `app/src/main/cpp/whisper.cpp/LICENSE`.
- [Silero VAD](https://github.com/snakers4/silero-vad) v6.2.0 in ggml format, MIT License.
- [Geist](https://github.com/vercel/geist-font) fonts, SIL Open Font License 1.1. See `THIRD_PARTY_NOTICES.md`.
- Whisper models by OpenAI (MIT License), downloaded at runtime from [ggerganov/whisper.cpp on Hugging Face](https://huggingface.co/ggerganov/whisper.cpp).
- AndroidX, Jetpack Compose, Room, DataStore and Kotlin coroutines, Apache License 2.0.
- [Google ML Kit](https://developers.google.com/ml-kit) Text Recognition v2, Language ID and Translation, under the [ML Kit Terms of Service](https://developers.google.com/ml-kit/terms). Translation packs are downloaded at runtime.
