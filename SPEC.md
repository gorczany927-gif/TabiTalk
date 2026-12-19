# SPEC — "旅日通 TabiTalk": an offline Chinese ⇄ Japanese travel interpreter for Android

## GOAL AND CONSTRAINTS
- Who it is for: a Chinese speaker who knows no Japanese, travelling in Japan for 9 days. They use it to ask directions, order food, shop, read menus, signs and notices, and follow guides and announcements.
- Offline: everything runs fully offline on the phone after a one-time model download on Wi-Fi. No cloud APIs, no accounts, no analytics.
- Target device: Android 10+, arm64-v8a, 8 GB RAM, mid-range CPU. Must not be killed by the OS for memory. Load and unload models so that at most two large models are resident at once.
- Reuse, don't rewrite: this repository is a fork of niedev/RTranslator.
  - Build on its existing architecture, ONNX Runtime integration, Whisper speech recognition, translation engine, conversation and walkie-talkie modes, and model download manager.
  - Prefer mature open-source components (Apache-2.0 / MIT / BSD) over new code.
  - Keep all original licence files and add a THIRD_PARTY.md that credits every reused project and model with its licence.
- Time box: the user leaves in under 2 weeks and has no computer. Every round must end with a working, installable APK. Cut features rather than leave the app broken.
- Owner: non-technical. All UI is in Simplified Chinese (Japanese text appears only as content). Error messages are in plain Chinese and say what to do.

## BUILD AND DELIVERY (no local computer)
- GitHub Actions workflow `.github/workflows/android.yml`:
  - on every push to main, build a release APK for arm64-v8a only;
  - sign it with ONE persistent keystore stored as repository secrets (KEYSTORE_BASE64, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD);
  - publish it as a GitHub Release asset named `TabiTalk-v<versionName>.apk`, and mark the newest release "latest" so the phone can always download from `/releases/latest`.
  - Why one keystore: the same signature lets each new build install over the previous one without uninstalling, so the gigabytes of downloaded models in app storage are kept.
  - If the secrets are missing, the workflow generates a keystore once and prints exact Chinese instructions for saving it as secrets.
- Package name: change the applicationId to `com.tabitalk.app` so it installs alongside the original RTranslator (kept as a backup). The app name is "旅日通".
- versionCode increments automatically from the run number.
- The repo must also build locally with `./gradlew assembleRelease` (for CI parity). Use the Android SDK, NDK and Gradle versions the upstream project already pins, unless they no longer work on GitHub-hosted runners.

## MODELS (verify current versions and URLs before use; do not guess)
- Speech recognition: keep upstream RTranslator's Whisper pipeline (Whisper-Small with KV cache, int8). Use its low-RAM mode automatically when free memory is low.
  - Listen mode should use segment-level output from a voice-activity detector (Silero VAD, via the existing pipeline or sherpa-onnx) so subtitles arrive sentence by sentence.
- Translation: default zh⇄ja to Tencent HY-MT1.5-1.8B as integrated in RTranslator 3.x.
  - Base the fork on the newest upstream 3.x tag that contains it, and record the tag in NOTES.md.
  - If HY-MT is not usable in that tag on an 8 GB phone, fall back to the best upstream model that is, and say so clearly.
  - Use a translation prompt / terminology hint for travel context, so that 「お会計」 comes out as 结账 rather than a literal rendering.
- OCR: PaddleOCR PP-OCRv5 mobile detection + recognition (Simplified/Traditional Chinese, Japanese, English in one model) as ONNX, run through the app's existing ONNX Runtime.
  - Reuse an existing Apache-2.0 Android ONNX implementation of the PP-OCR pre/post-processing (DB detection post-process, CTC decode) rather than writing it from scratch. Name the source in THIRD_PARTY.md.
  - Japanese vertical text (tategaki): detect tall boxes (height > 1.5 × width), rotate the crop or run recognition column-wise, and keep reading order right-to-left.
- Text-to-speech:
  1. Use Android system TTS when a voice for the language is installed and works offline.
  2. Otherwise fall back to sherpa-onnx offline TTS: a Japanese voice (e.g. the sherpa-onnx Supertonic multilingual int8 model, which includes Japanese) and a Chinese voice (e.g. matcha-icefall-zh-en).

  Check language support and licences in the sherpa-onnx docs at the time of building. Speaking must start within ~1 s for a short sentence on the target phone.
- Model downloads:
  - a "离线准备" (Offline Prep) screen lists every model with size, status and a single "全部下载" button, with resumable downloads, checksum verification and a free-storage check before starting;
  - download sources are configurable: GitHub / Hugging Face / a Hugging Face mirror (hf-mirror.com) / ModelScope, because some networks cannot reach Hugging Face;
  - "从手机存储导入" (import from phone storage) for model files downloaded elsewhere;
  - show the total storage used.

## FEATURES (home screen: four big buttons + a settings gear)
1. 对话 Conversation (one phone between two people)
   - Two large mic buttons: 「我说中文」 at the bottom and 「日本語で話す」 upside-down at the top, so the Japanese speaker reads their half.
   - Tap to speak, auto-stop on silence.
   - Show the recognised text and the translation in large type for each side, and speak the translation aloud automatically (toggle).
   - Reuse upstream's WalkieTalkie mode; restyle it.
   - Show 「再说一遍」 (replay) and 「请慢一点说」 / 「もう一度お願いします」 quick buttons.
2. 拍照翻译 Photo translate
   - Take a photo or pick from the gallery. OCR → group lines into text blocks → translate all blocks ja→zh in one batch.
   - Draw the Chinese translation over each original box on the image (a semi-opaque paper label, auto-fit font size), keeping numbers and prices like ¥980 unchanged.
   - Pinch to zoom.
   - Tap a block to see original + translation + a speaker button to read the Japanese or Chinese aloud.
   - "复制全部" copies everything; save to history.
3. 实时取景 Live camera
   - CameraX preview with ImageAnalysis at 1–2 fps.
   - Re-run OCR only when the image has changed meaningfully (frame-difference threshold) and cache translations by text, so battery and heat stay reasonable.
   - Overlay translations on the live preview, with a 「定格」 freeze button that switches to Photo mode on the frozen frame, plus a torch toggle.
   - Pause analysis when the phone heats up (thermal status API) and tell the user.
4. 收听 Listen (one-way subtitles)
   - Continuous Japanese listening with VAD segmentation → Chinese subtitles scrolling in large type, newest at the bottom, with timestamps.
   - Optional: speak the Chinese into earbuds (toggle).
   - Keep the screen on while active, plus a foreground service with a notification so Android doesn't kill it.
   - Show a live mic level bar so the user knows it is hearing.
- 常用语 Phrase book (small, offline): about 60 travel phrases in 8 groups:
  - greetings
  - restaurant
  - shopping
  - transport
  - hotel
  - directions
  - emergency
  - health/allergy

  Each has Chinese, Japanese and kana. Tap to show it full-screen to a Japanese person and play the Japanese audio. Phrases are pre-translated and stored as text, so playback uses TTS and there are no audio files.
- 历史 History: the last 200 items across all modes, searchable, deletable, stored locally only.

## UX RULES
- Simplified Chinese UI. Minimum font size 18 sp; translations 24–32 sp.
- High contrast; works in bright sunlight; dark mode follows the system.
- Every action gives feedback within 300 ms: a spinner with a Chinese status such as 「正在识别…」「正在翻译…」.
- Expected waits:
  - conversation: speech end → translation on screen ≤ 3 s for a 10-word sentence;
  - photo translation of a full menu: ≤ 8 s;
  - listen-mode subtitles: ≤ 4 s behind the speaker.
- Permissions (microphone, camera, notifications) are asked at first use, each with a one-line Chinese reason.
- No ads, no tracking, no network calls except model downloads started by the user.

## SELF-CHECK (一键自检) — essential, because the user cannot debug
A screen in Settings that, offline:
1. Lists device RAM, free storage, Android version, and which models are present.
2. Runs speech recognition on a bundled 5-second Japanese sample and a 5-second Chinese sample.
3. Translates 5 bundled travel sentences each way.
4. Runs OCR + translation on a bundled sample menu image and a sample vertical-text sign (generate both images in code at build time, or bundle tiny PNGs created by the build).
5. Speaks one Japanese and one Chinese sentence.

For each step it shows pass/fail and the time in ms. At the end, a 「复制报告」 button copies a plain-text report that the user can paste back to the developer (Claude Code).

## TESTING WITHOUT A PHONE IN THE LOOP
- Unit tests on the JVM for:
  - OCR box grouping and vertical-text ordering;
  - translation batching and cache;
  - VAD segmentation logic;
  - the TTS fallback decision;
  - the model manager (resume, checksum, mirror switching).
- CI runs `./gradlew test lint assembleRelease`. The workflow fails if any test fails, so a broken build never becomes "latest".
- Optional: a CI job runs the OCR + translation pipeline on the sample images through ONNX Runtime on the runner and uploads the overlay PNGs as artifacts, so they can be looked at.
- Every round: write a short entry in CHANGELOG.md (Chinese, plain words) and list exactly what the user should tap on the phone to verify that round.
