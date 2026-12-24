# NotchClip

<p align="center"><img src="design/NotchClip-Logo.svg" width="96" alt="NotchClip logo"></p>

<p align="center">
  <a href="https://github.com/Sowan3k/NotchClip/raw/main/download/NotchClip.apk"><img src="https://img.shields.io/badge/Download%20APK-latest-D6452B?style=for-the-badge&logo=android&logoColor=white" alt="Download APK"></a>
</p>

NotchClip turns speech into clipboard text on Android. While a Reel or Short plays in any app, you shake the phone (or tap the Quick Settings tile, the edge button or the notification) and NotchClip starts listening. A small capsule appears at the top of the screen near the camera notch, and the other app keeps playing. Shake again or tap the capsule to stop. NotchClip transcribes the speech on the phone, copies the text, shows "Copied" and the capsule disappears.

Everything runs offline. Audio never leaves the phone, and nothing is uploaded anywhere.

## Download

Tap the **Download APK** button above, or use [this direct link](https://github.com/Sowan3k/NotchClip/raw/main/download/NotchClip.apk) (about 15 MB; the current version number and SHA-256 are in [`download/latest.json`](download/latest.json)). Open the file on your phone and allow installing from your browser or file manager when Android asks. On first launch the app guides you through picking a speech model (about 148 MB for the recommended one), microphone access and the shortcuts.

Version 1.4.0 removes Screen text, the screen copy and translate feature that 1.3 added. Updating also removes it from Android's Accessibility settings.

Requirements: Android 8.0 or newer, a 64-bit phone (arm64), and about 300 MB free space.

## Features

- Start and stop from a shake, the Quick Settings tile, a home screen widget, app shortcuts, an edge button, the notification, or the assistant gesture.
- A notch capsule that shows recording, transcribing and copied states, with a live level and timer. Tap it to stop and copy. It needs "Display over other apps"; on Xiaomi phones also allow "Display pop-up window" and "Display pop-up windows while running in the background" in Other permissions. Settings, then Notch capsule has a "Test the capsule" button, and the Transcribe screen says when the capsule can't appear.
- Local transcription with whisper.cpp (English models: base.en, base.en q5_1 and small.en q5_1).
- Transcription runs in chunks while you record, so after stop only the last few seconds are left to process.
- Voice activity detection (Silero VAD) skips silence and music, so silent clips never overwrite your clipboard.
- History with search, pin, edit, share and export. Auto-delete is a slider from 1 day to 3 months (or off); NotchClip asks before a new setting deletes anything. Pinned transcripts are always kept.
- Automatic updates from this repository, verified by checksum and signing key before they install.
- Optional filler-word removal, paragraph breaks and "append to last copy" mode.
- Dark mode by default, with a sun and moon button on the Transcribe screen to switch to the warm off-white light theme. Colours fade over when you switch.
- An animated ASCII field behind the record button. Rings drift outward while idle, speed up, warm to the accent and swell with your voice while recording, and a beam sweeps round while transcribing. It holds still when Android's "Remove animations" setting is on.
- Quiet ASCII art in empty places: an empty History, the end of Settings, About's wordmark, and each onboarding step. It decodes in when it appears.
- Screens slide in the direction of the tab you pick, and detail screens slide over the one behind it.
- A floating pill-shaped tab bar at the bottom with Transcribe, History, Model and Settings, so every main screen is one tap away.

<p align="center"><img src="design/screenshots/home-dark.png" width="300" alt="Transcribe screen in dark mode with the ASCII field"> <img src="design/screenshots/hero-recording-dark.png" width="380" alt="ASCII field while recording"></p>

<p align="center"><img src="design/screenshots/navbar-light.png" width="380" alt="Bottom tab bar, light theme"> <img src="design/screenshots/navbar-dark.png" width="380" alt="Bottom tab bar, dark theme"></p>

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
| Internet | Downloads the speech model once, from Hugging Face, and checks this GitHub repository for app updates. Recordings and text are never sent anywhere. |
| Install unknown apps | Lets NotchClip install its own updates. It only installs builds from this repository that match `download/latest.json` and are signed with the same key. |
| Run at startup | Offers to turn Ready mode back on after a reboot. It never starts the mic by itself. |

NotchClip does not use Accessibility services, root, or the power, volume, screenshot or emergency shortcuts. It does not read your clipboard, and it does not log audio or transcript contents.

If you only use the tile or the widget, you can leave Ready mode off and no notification stays in the shade. Ready mode is only needed for the shake shortcut and the edge button. Its notification has its own "Ready mode" channel. Open Settings, then Reliability, then "Hide the Ready notification" to turn it off without hiding recording alerts.

If NotchClip ever closes unexpectedly, Settings, then About shows a "Last crash" report with Copy and Delete buttons. It holds only the error and where it happened in the code: no audio or transcripts. It stays on the phone unless you copy it.

## Automatic updates

From version 1.6.0, NotchClip keeps itself up to date. Install 1.6.0 once from the Download button above; after that you don't need to download anything again.

1. A few times a day, and whenever you open NotchClip, it reads [`download/latest.json`](download/latest.json) from this repository.
2. If that file names a newer version, NotchClip downloads `download/NotchClip.apk` in the background.
3. It installs the file only if its size and SHA-256 match `latest.json`, it is NotchClip with a higher version number, and it is signed with the same certificate as the installed app. Android also refuses any update signed with a different key.
4. It installs while you're not recording. If NotchClip is open on screen, it waits and shows "Install now" on the Transcribe screen instead, because installing restarts the app.

The first time, Android asks you to allow NotchClip to install apps ("Allow from this source"), and it may ask you to confirm the first update. After that, most phones install updates without asking. On Xiaomi phones HyperOS may still show its own confirmation. If Ready mode was on, a notification lets you turn it back on after the update.

Settings, then Updates shows the status and has "Check now", "Update automatically" and "Only on Wi-Fi". Each update is about 15 MB. The check is an ordinary download from github.com and sends nothing about you, your recordings or your text.

### How new versions get published

Every change to the app merged into `main` is built by GitHub Actions ([`.github/workflows/release.yml`](.github/workflows/release.yml)). The workflow runs the tests, builds the release, checks that it is signed with NotchClip's key (certificate SHA-256 `8cfd3d2e…5f41a23`), and commits the new `download/NotchClip.apk`, then `download/latest.json` pointing to that exact commit. Installed copies pick it up within a few hours. Changes to docs only don't trigger a build.

The version code is 100 plus the number of commits on `main`, so every build is newer than the one before. The version name is the app version plus that code, for example `1.6.1 (113)`.

The workflow needs four repository secrets, under Settings, then Secrets and variables, then Actions: `NOTCHCLIP_KEYSTORE_B64` (the release keystore, base64), `NOTCHCLIP_STORE_PASSWORD`, `NOTCHCLIP_KEY_ALIAS` and `NOTCHCLIP_KEY_PASSWORD`. GitHub encrypts them, never prints them in logs, and doesn't give them to pull requests from forks. Without them the workflow stops before building. You can also build and publish by hand: sign the release, copy it to `download/NotchClip.apk` and commit it, then run `scripts/update-latest-json.sh <that commit>`, commit `download/latest.json` and push. `latest.json` points to the APK at that exact commit, so a briefly cached copy of it always matches the file it names.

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
