# NotchClip

<p align="center"><img src="design/NotchClip-Logo.svg" width="96" alt="NotchClip logo"></p>

<p align="center">
  <a href="https://github.com/Sowan3k/NotchClip/raw/main/download/NotchClip.apk"><img src="https://img.shields.io/badge/Download%20APK-v1.1.0-D6452B?style=for-the-badge&logo=android&logoColor=white" alt="Download APK"></a>
</p>

NotchClip turns speech into clipboard text on Android. While a Reel or Short plays in any app, you shake the phone (or tap the Quick Settings tile, the edge button or the notification) and NotchClip starts listening. A small capsule appears at the top of the screen near the camera notch, and the other app keeps playing. Shake again or tap the capsule to stop. NotchClip transcribes the speech on the phone, copies the text, shows "Copied" and the capsule disappears.

Everything runs offline. Audio never leaves the phone, and nothing is uploaded anywhere.

## Download

Tap the **Download APK** button above, or use [this direct link](https://github.com/Sowan3k/NotchClip/raw/main/download/NotchClip.apk) (version 1.1.0, 14.9 MB, SHA-256 `78fc69edceac66e99b9883118cf6e151c88eaf4aba44bd9daac6be9eb9999966`). Open the file on your phone and allow installing from your browser or file manager when Android asks. On first launch the app guides you through picking a speech model (about 148 MB for the recommended one), microphone access and the shortcuts.

Requirements: Android 8.0 or newer, a 64-bit phone (arm64), and about 300 MB free space.

## Features

- Start and stop from a shake, the Quick Settings tile, a home screen widget, app shortcuts, an edge button, the notification, or the assistant gesture.
- A notch capsule that shows recording, transcribing and copied states, with a live level and timer.
- Local transcription with whisper.cpp (English models: base.en, base.en q5_1 and small.en q5_1).
- Transcription runs in chunks while you record, so after stop only the last few seconds are left to process.
- Voice activity detection (Silero VAD) skips silence and music, so silent clips never overwrite your clipboard.
- History with search, pin, edit, share, export and retention settings.
- Optional filler-word removal, paragraph breaks and "append to last copy" mode.
- Light and dark themes in warm off-white and charcoal with a vermilion accent.

## How it works

1. The microphone records 16 kHz mono PCM through a foreground service of type microphone. Audio goes to a temporary WAV file in the app's private cache.
2. `SpeechChunker` cuts the live audio at natural pauses into chunks of about 8 to 20 seconds. Each finished chunk is transcribed in the background while recording continues.
3. Each chunk is normalized for loudness, run through Silero VAD and decoded by whisper.cpp with beam search (Best) or greedy decoding (Faster). The end of the previous chunk's text is passed as a prompt, so names, casing and punctuation stay consistent across chunks.
4. The encoder window is sized to the chunk (dynamic `audio_ctx`) instead of Whisper's fixed 30 seconds, which cuts encoder time for short clips.
5. If VAD removed a quiet stretch that still holds speech, `ChunkTranscriber` transcribes that gap again and merges it without duplicate words at the seams.
6. `TranscriptCleaner` joins segments, removes repeated or hallucinated lines, and the result goes to the clipboard.

## Privacy and permissions

| Permission | Why |
|---|---|
| Microphone | Records speech only after you start a capture. |
| Foreground service (microphone) | Lets the shake shortcut start the mic while another app is on screen. Android requires a notification for it. |
| Notifications | Shows recording controls and the Ready mode notification. |
| Display over other apps | Shows the notch capsule and the optional edge button. |
| Internet | Downloads the speech model once, from Hugging Face. Recordings are never sent anywhere. |
| Run at startup | Offers to turn Ready mode back on after a reboot. It never starts the mic by itself. |

NotchClip does not use Accessibility services, root, or the power, volume, screenshot or emergency shortcuts. It does not read your clipboard, and it does not log audio or transcript contents.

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

The unit tests cover the shake detector, the capture state machine, the chunker, the chunk merger and the transcript cleaner. `HostPipelineTest` runs the app's real JNI and transcription path on a Linux host build of whisper.cpp against WAV files. It is skipped unless `NOTCHCLIP_HOSTLIB`, `NOTCHCLIP_BACKENDS`, `NOTCHCLIP_MODEL`, `NOTCHCLIP_VAD` and `NOTCHCLIP_AUDIO` are set.

Measured with that host test (base.en, beam 5, 4 x86 threads, LibriSpeech clips joined into 11 to 58 second files): word error rate 8.1% with the current 12 second chunks, compared with 8.3% for 20 second chunks and 16.7% for 5 second chunks. The dynamic encoder window cut decode time by 15 to 30% with identical text. These are desktop numbers; phones are slower, and the relative gains are what carry over.

## Project layout

```
app/src/main/java/app/notchclip/
  audio/        mic capture, chunker, PCM math, WAV files
  capture/      foreground service, capture session, notifications, clipboard, trampoline
  core/         capture state machine and settings
  data/         Room history
  model/        model catalog, download service, checksum verification
  overlay/      notch capsule and edge button views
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
