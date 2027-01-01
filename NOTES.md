# NOTES — 旅日通 TabiTalk (fork of niedev/RTranslator)

## 中文简要说明

- 这个仓库是 RTranslator 的分支。最初基于上游 **3.0.0-beta2** 版本；12 月 19 日因为 beta2 在用户手机上下载模型卡在 0%，合并了上游 `development` 分支（2026-12-17，含下载修复），之后跟踪它。
- 上游 3.x 已经带了腾讯 **HY-MT1.5-1.8B** 翻译模型（约 1.8 GB 下载、运行时约 1.9 GB 内存）。8 GB 内存的手机可以用：HY-MT 加上 Whisper 语音识别约占 2.8 GB，低于应用可用的大约 4 GB。还要在你手机上实际跑一次自检确认。
- 第一次打开应用、下载完语音模型后，会出现“选择翻译模型”的页面，我们已经默认选好 HY-MT，你只要点下载。
- 应用名改成“旅日通”，包名 `com.tabitalk.app`，可以和原版 RTranslator 同时装。界面统一为简体中文，默认语言对是 中文 ⇄ 日语。
- 每次推送到 main，GitHub 会自动打包、签名、发布 APK。签名只需要一个仓库密钥 `KEYSTORE_PASSWORD`（原因见下文“Signing”）。

---

## Upstream base

| Item | Value |
|---|---|
| Upstream repo | https://github.com/niedev/RTranslator (Apache-2.0) |
| Upstream default branch | `v3.00` |
| Newest 3.x tag | `3.0.0-beta2` (2026-10-12, commit `8414d8d`) |
| Fork base commit | `ae96b00` on `v3.00` = `3.0.0-beta2` + 10 commits (dark theme, theme colours, README) |
| Now tracking | upstream `development` at `f773dac` (2026-12-17), merged 2026-12-19 |
| Fork working branch | `main` (CI builds `main`) |

Why `development` and not the tag: on the owner's phone (Huawei, Android 12, China + VPN) the
3.0.0-beta2 downloader stayed at 0 % while the browser could download the same file. Upstream
`development` has 37 newer commits incl. "Optimized download performance and fixed some bugs",
crash handling, step-based loading, OpenCC for Simplified/Traditional Chinese, a translator queue
(`translateQueued`) and ISO 639-3 language codes (`zho`, `jpn`, `eng`; `CustomLocale(context, code)`).
With it, downloads worked. Everything on `v3.00` is contained in `development` except a README
commit. To pull upstream fixes later: fetch `development` and merge into `main`; re-run the
strings merge (`values/strings.xml` = upstream English replaced by `values-zh-rCN`).

**Models must never be re-downloaded by an update:** keep the applicationId, the signing key and the
upstream `DownloadInfo` names/paths (`Global.get*DownloadInfo`). Check them after every upstream merge.

### Is HY-MT1.5-1.8B usable on an 8 GB phone?

Yes, in this tag:

- `Translator.HY_MT` (mode 8) is a decoder-only ONNX model with KV cache, tokenised with the
  HuggingFace tokenizer through DJL (`Tokenizer.HY_MT`). Prompt templates are in
  `Tokenizer.java` (Chinese template when source or target is Chinese).
- Download: `HY-MT.zip`, ~1.79 GB, from
  `https://github.com/niedev/OnnxModelsEnhancer/releases/download/v1.0.0-beta/` (see `Global.getHyMtDownloadInfo()`),
  unzipped to `files/Translation/HY-MT/`.
- Upstream's own RAM estimates (`ModelManagerFragment`): HY-MT 1900 MB, Whisper 900 MB
  (500 MB in reduced-RAM mode), dictionaries 140 MB. Upstream's per-app budget is
  `Global.getMaxAllocatableRAM()` = 55 % of total RAM ≈ 4.1 GB on a phone reporting ~7.5 GB.
  So Whisper + HY-MT ≈ 2.8 GB fits. Not yet measured on the owner's phone: the self-check
  (planned) must confirm it. If it fails there, fall back to Mozilla Bergamot ja/zh models
  (both are in `mozilla_supported_languages.xml`; pivot through English, ~100 MB RAM).
- Default translation model upstream is Mozilla. TabiTalk pre-selects **HY-MT** in the model
  manager on first run (`ModelManagerFragment.restoreGuiPreferenceState`). Applying still
  requires HY-MT to be downloaded (upstream check), so the app can't end up with a missing model;
  `LoadingActivity.adaptResourcesPreferencesToDownloads()` also falls back to whatever is installed.

## Module map

Single Gradle module `:app`, Java, package `nie.translator.rtranslator` (namespace kept to
make upstream merges easy; only the `applicationId` changed).

| Area | Where |
|---|---|
| App state, settings, language choice, model download definitions, RAM helpers | `Global.java` (Application) |
| Startup, model presence checks, fallback model choice | `LoadingActivity.java` |
| First-run flow: notice → user data → initial download → model manager | `access/` (`AccessActivity`, `DownloadFragment`) |
| **Model downloader** (PRDownloader-based, pause/resume, unzip, integrity test, foreground service) | `downloader/` (`DownloadManager`, `Downloader`, `DownloaderService`, `DownloadInfo`, `DownloadGroupInfo`) |
| Model manager screen (choose Mozilla / HY-MT / Madlad, Tatoeba, dictionaries, Whisper low-RAM switch, RAM bar) | `settings/ModelManagerFragment.java`, `settings/MozillaManagerFragment.java`, `settings/ResourceManager.java` |
| **Speech recognition** (Whisper-Small, ONNX, KV cache, int8, separated parts) | `voice_translation/neural_networks/voice/Recognizer.java` |
| Microphone + **VAD** (volume + Silero VAD via `com.github.gkonovalov.android-vad:silero`) | `voice_translation/neural_networks/voice/Recorder.java` |
| **Translation engine** (NLLB/Madlad/HY-MT via ONNX Runtime, beam search, cache) | `voice_translation/neural_networks/translation/Translator.java`, `Tokenizer.java` |
| Mozilla Bergamot (native, JNI) | `translation/BergamotTranslator.java`, `app/src/main/cpp/src/bergamot_translator/` |
| Dictionaries / Tatoeba | `translation/DictionaryTranslator.java`, `databases/tatoeba/` |
| Language detection (FastText + Lingua) | `translation/LanguageDetector.java` |
| **TTS** (Android system TTS wrapper) | `tools/TTS.java`, `voice_translation/TTSEngine.java` |
| **WalkieTalkie mode** (one phone, two languages, auto language detection) | `voice_translation/_walkie_talkie_mode/_walkie_talkie/` (`WalkieTalkieFragment`, `WalkieTalkieService`) |
| Conversation mode (two phones over Bluetooth LE) | `voice_translation/_conversation_mode/`, `bluetooth/` |
| Text translation screen | `voice_translation/_text_translation/TranslationFragment.java` |
| Main screen with the three modes | `voice_translation/VoiceTranslationActivity.java`, `VoiceTranslationFragment.java` |
| ONNX helpers | `tools/nn/` |
| Native code (SentencePiece, protobuf-lite, Bergamot, fastText, dictionary lookup) | `app/src/main/cpp/src/` (git submodules from github.com/niedev/*) |
| WalkieTalkie widget | `widgets/WalkieTalkieWidgetProvider.java` |

Native build: CMake 3.22.1, NDK 28.0.12674087, arm64-v8a only, `-GNinja`. This is the slow part
of the CI build; the workflow caches it with ccache.

## Changes made in this fork (round 1)

- `applicationId` → `com.tabitalk.app`; app name → 旅日通; FileProvider authority made
  `${applicationId}.fileprovider` (the old fixed authority would block installing next to RTranslator).
- UI Simplified Chinese: the default `values/strings.xml` now holds the Chinese text (from
  upstream `values-zh-rCN`), and `resourceConfigurations` keeps only `zh-rCN`, so the UI is
  Chinese whatever the phone language. A few hard-coded English layout labels were translated.
- Default language pair: first language `zh`, second language `ja` (`Global.TABITALK_*`).
- Version: `versionName 0.1.<run>`, `versionCode <run>` from `GITHUB_RUN_NUMBER`.
- Packaged ABIs restricted to arm64-v8a.
- Release signing from environment variables set by CI.

## Changes made in round 2

- `tabitalk/HomeActivity` (code-built UI, plain `android.app.Activity`): four big buttons + settings,
  text translation, self-check. `LoadingActivity` now opens it instead of `VoiceTranslationActivity`
  unless a `start_mode` extra is present (widget/Tasker keep working).
- `VoiceTranslationActivity`: `start_mode=text` opens text translation; `from_home=true` makes Back
  from WalkieTalkie stop its service and return to the home screen.
- `tabitalk/SelfCheckActivity` + `SelfCheckReport`: device info, model presence, 5+5 timed
  translations through `Global.getTranslator()` (WALKIE_TALKIE_MODE, beam 1), system TTS test with
  start latency and offline flag, copyable report. ASR samples and OCR are SKIP for now.
- `TravelGlossary` (pure Java, unit-tested): HY-MT prompt now uses the model card's Chinese template
  whenever Chinese is source or target, and adds terminology-intervention lines only for glossary
  terms present in the sentence (お会計→结账 …), so normal sentences keep the short prompt.

## Changes made in round 3

- **Offline Japanese voice** (owner's Huawei has no Japanese system TTS): sherpa-onnx 1.13.8 +
  Supertonic 3 int8 (31 languages incl. `ja`; ~0.35–0.6 s to synthesize a sentence on an x86 CPU,
  load 0.5 s). `tabitalk/JapaneseVoice` (synthesis + AudioTrack playback, TextToSpeech-style
  callbacks). Hooked into upstream `tools/TTS.java`: when the system can't set Japanese and the
  voice is installed, `setLanguage` switches to it, `speak/stop` go to it, `getVoice()` returns null
  (forces `TTSEngine` to call `setLanguage` for every sentence), and the supported-languages list gains Japanese.
- **ONNX Runtime clash:** sherpa's JNI lib needs `OrtGetApiBase@VERS_1.28.2`; the app ships ORT 1.32.0,
  whose symbols are versioned differently, so the two can't share one `libonnxruntime.so`. The
  JNI lib's `DT_NEEDED` and its ORT copy's `DT_SONAME` were renamed in place (same length, no
  layout change) to `libsherpa_ort1.so`; both are in `app/src/main/jniLibs/arm64-v8a/`. Classes
  come from the AAR's `classes.jar` (`app/libs/sherpa-onnx-1.13.8-classes.jar`, needs kotlin-stdlib).
  To update sherpa: take the new AAR, repeat the byte rename (see git history of this note).
- **Offline prep screen** `tabitalk/OfflinePrepActivity`: status of every model, storage used, download
  of TabiTalk's own models with `ResumableDownloader` (HTTP Range resume, 12 automatic retries with
  growing pauses, next source on failure, size + SHA-256 check, free-space check) and
  `ModelInstaller` (tar.bz2 → temp folder → swap in), plus "从手机存储导入" for an archive
  downloaded in the browser. Model list: `tabitalk/ModelCatalog` (URL, size, SHA-256 pinned).
- **Self-check** now also does voice round trips: synthesize a Japanese sentence (system voice or
  offline voice) and a Chinese one (system voice) → Whisper → similarity to the text → translation.

## Changes made in round 3.1 / 4

- **Japanese voice latency** (v0.1.10 self-check: 3.6 s to first sound): `SpeechChunker` splits text
  at sentence ends (and at a comma once a piece is long; the first piece sooner), `JapaneseVoice`
  generates piece by piece and plays them through one streaming `AudioTrack` on a player thread, so
  speech starts after the first piece. 4 ONNX threads on 8-core phones; the voice is preloaded when
  the home screen opens. Self-check reports "日语语音生成速度" (ms of audio vs ms of generation).
- **OCR** (`tabitalk/ocr/`, pure Java, runs in JVM tests): PP-OCRv5 mobile det + rec, official ONNX
  export, through the app's ONNX Runtime. Pre/post-processing ported from RapidOCR4j-Android
  (Apache-2.0) with OpenCV replaced: connected components instead of `findContours`, rotating
  calipers for `minAreaRect`, exact rectangle offset instead of Clipper for `unclip`, bilinear
  quad sampling instead of `warpPerspective`. Det: longest side ≤ 1280, BGR, ImageNet mean/std.
  Rec: height 48, batches of 6 sorted by aspect ratio, CTC greedy decode with
  `assets/ocr/ppocrv5_dict.txt` (= the model's `character_dict`, 18383 chars; output 18385 = blank +
  chars + space). Tall boxes (h > 1.5 w) are rotated 90° counter-clockwise (numpy rot90, as PaddleOCR)
  — tested: clockwise reverses the text.
  On an x86 CPU with 4 threads the sample menu takes ~0.15 s det + ~0.3 s rec; every line correct.
- **Model mirror**: `.github/workflows/mirror-models.yml` copies the files listed in
  `ci/mirror-models.txt` from Hugging Face to this repo's pre-release `models-v1` (sha256 checked),
  because Hugging Face is hard to reach from mainland China and from the developer sandbox.
  `ModelCatalog.OCR` tries GitHub, then Hugging Face, then hf-mirror.com.
- **Layout** `OcrLayout`: horizontal lines of one paragraph merge into a block (same left edge, similar
  height, gap < 0.45 h); vertical columns merge right-to-left; rows are assigned first, then blocks are
  ordered left→right (horizontal) / right→left (vertical). Numbers/prices/times are never translated.
- **Translation batch** `TranslationBatch`: dedupes identical texts, LRU cache (500) shared with the live
  camera, results reported one by one so labels appear progressively. HY-MT is called once per block
  through the existing queued translator (`AppTranslator`).
- **Photo translate** `PhotoTranslateActivity` + `PhotoOverlayView`: camera (ACTION_IMAGE_CAPTURE via
  FileProvider, no CAMERA permission needed) or gallery; `ImageDecoder` applies EXIF rotation; labels
  are semi-opaque paper with auto-fit text; pinch/drag/double-tap; tap → original + translation + read
  aloud; copy all; saved to history.
- **History** `History` (files/tabitalk/history.json, newest 200) + `HistoryActivity` (search, copy, delete).
- **Offline prep** now lists every TabiTalk model (`ModelCatalog.ALL`), supports multi-file models,
  "全部下载" queues them, and import recognises a file by its size and checks its SHA-256.

## Changes made in rounds 5–8

- **Live camera** `LiveCameraActivity` (CameraX 1.4.2: Preview + ImageAnalysis RGBA, 4:3, KEEP_ONLY_LATEST,
  portrait). `FrameGate` (unit-tested) runs OCR only when the 32×24 grey thumbnail is steady (mean diff < 6
  vs previous frame) and changed (> 10 vs the frame on screen), at most every 600 ms; labels are hidden while
  the picture moves. Translations come from the shared `TranslationBatch` cache. Torch, pause, 定格 (saves
  the frame and opens `PhotoTranslateActivity`), thermal pause at `THERMAL_STATUS_SEVERE`. Overlay maps
  frame coordinates with PreviewView's FIT_CENTER. Declaring CAMERA means 拍照翻译's system-camera intent now
  also asks for the permission first.
- **Listen mode** `ListenService` (foreground service, type microphone, notification) + `ListenActivity`:
  own `AudioRecord` 16 kHz → upstream Silero VAD (`Global.getVad()`, 512-sample frames) → `VadSegmenter`
  (unit-tested: 300 ms pre-roll, ends after 600 ms silence, cuts at 7 s, drops < 250 ms) → Whisper
  (`Asr`, blocking wrapper of upstream `Recognizer`) → HY-MT → subtitles (max 300, timestamps, newest at the
  bottom), live mic level bar, optional Chinese TTS, session saved to history on stop. Known Whisper
  hallucinations on noise ("ご視聴ありがとうございました") are dropped.
- **Phrase book** `PhraseBook` (61 phrases, 8 groups, zh/ja/kana; test checks the kana has no kanji) +
  `PhraseBookActivity` (full-screen display, reads the Japanese aloud).
- **Conversation** `ConversationActivity`: new layout on the same engines as upstream WalkieTalkie (Whisper,
  HY-MT, TTS): bottom 「我说中文」, top half rotated 180° with 「日本語で話す」; tap to speak, VAD stops after
  900 ms of silence (or a second tap, 25 s max, 8 s without speech); translation shown big on the other half
  and read aloud (toggle); quick buttons 再说一遍 / 请慢一点说 / もう一度お願いします; history. The upstream
  walkie-talkie stays reachable through the 「原版」 button.
- **TTS choice** `TtsChoice` (unit-tested): system voice if it works offline, else TabiTalk's offline
  Japanese voice, else an online-only system voice. Used by upstream `tools/TTS.setLanguage`.

## v1.0.1 — real-world menus and noise (2026-12-20)
- User report: photo/live translation of real menus wrong. Cause: `OcrLayout.continuesHorizontal` merged
  every item of a tightly packed column into one block, so HY-MT translated "唐揚げ定食生姜焼き定食…" as one
  sentence. Now lines merge only when the upper line wraps (`isWrappingLine`: ≥10 letters, not a heading,
  sentence end only if ≥16 letters), similar height, small gap, left-aligned, next line not wider. Same rule for
  vertical columns.
- `TranslationBatch.tidy` drops a trailing 。/． that the source didn't have; Chinese target is named 简体中文 in
  the HY-MT prompt; 31 menu/sign terms in `TravelGlossary`.
- Hard test set `ci/testset` (11 images incl. one real PaddleOCR photo) run by `ci/OcrEval.java` in CI before the
  build; thresholds read ≥95%, own-block ≥95%, all paragraphs. Local result: read 159/162, own block 152/159.
  Known misses: side-by-side 2-character vertical boards (detector joins 枝+冷), small low-contrast
  ticket-machine button, touching words in the word-cloud photo.
- Noise: `ci/audio_noise_test.py` (Supertonic speech + babble from 5 voices + hum + station echo → Silero VAD
  with the app's segment rules → sherpa-onnx Whisper-small int8). Single sentences: clean 97%, 10 dB 97%,
  5 dB 93%, 5 dB + echo 93%, 0 dB + echo 72%. Listen mode with continuous babble: VAD alone never sees silence
  (2 segments of 7 s instead of 5, 68% at 5 dB); with `LoudnessGate` (frame must be 2× the 20th percentile of
  the last 4 s) 5/5 segments, 92% at 5 dB, 82% with echo, 50% at 0 dB. Note: the app's Whisper is
  RTranslator's own export of the same model size, so phone numbers can differ.
- v1.0.2: `OcrLayout.joinStackedColumns` rebuilds side-by-side 2–4 character vertical labels that the
  detector reads as one horizontal word plus single characters below (only on mostly-vertical pages).
  Eval: read 161/162, own block 154/161.
- Self-check adds 密集菜单, 竖排木牌菜单 and 嘈杂环境识别 (NoiseMixer, 8 dB pass/fail and 3 dB + echo as info).

## v1.0.4 — menu dictionary, blur handling, OCR model comparison (2026-12-20)
- User's v1.0.2 phone report: menu translations wrong (鯖→鲑鱼, とんかつ→炸鸡, はまち→哈马奇…), blurry screen photo
  produced confident garbage, $ read as S, prices invented. Self-check had passed because it only checked for output.
- `assets/menu/ja_zh.tsv` (373 entries) + `MenuDictionary` (split price/amount/English, suffix/prefix composition,
  one-edit correction for ≥4 chars when unique) + `MenuEngine` (dictionary first, else HY-MT with dictionary hints via
  `TravelGlossary.extraJaZh`, reject answers with new digits or > 2·len+4 chars, keep simplified of "繁 /简").
- Blocks with min line confidence < 0.72 get dictionary-only lookup, else "看不清" (garbage reads measured at 56–68%).
- Photo mode detects at 2400 px (`OcrService.recognizePhoto`); live camera stays at 1280.
- OCR model comparison on 27 blurred/small images (ci/testset sweep, desktop CPU): mobile det1280 96/279 (0.45 s/img);
  mobile det2400 104/279 (1.2 s); server det + mobile rec 106/279 (3.7 s); server det + server rec 107/279 (13.7 s);
  mobile det + server rec 96/279 (8.5 s). Server models: 88 MB + 85 MB, and per PaddleOCR's own table server rec is
  worse on Japanese (0.737 vs 0.758) though better on handwriting. Blur ≥ ~2 px defeats every model. Decision: keep
  mobile models; server files stay mirrored in models-v1 but are not used.
- Self-check now checks expected answers (sentences and both hard menus).

## Round 4 — the real app on an emulated phone (2026-12-29)

**How to see the app run.** `.github/workflows/phone-walk.yml` (branches `phone/**`) builds an x86_64 test APK from the
same source, starts Android 12 in GitHub's runner, and `ci/phone/{empty,trip,update}.py` tap through it by the Chinese
labels. Pictures, texts and logs land on the branch `ci-results/<name>`. The ARM APK cannot run there: the emulator's ARM
translator crashes on the native libraries before any app code (Android 12 and 14); all arm64 libraries are byte-identical
to v1.0.2, which ran on the owner's phone. x86_64 is never published.

**What it found, and what no unit test had shown:**
- `DownloaderService` is bound without `BIND_AUTO_CREATE`: `stopSelf()` ends it although a client is bound. A download
  started from `onAllCompleted` or a retry after an error went to a dead service and nothing happened. Now `closing` marks
  it, `DownloadManager.service()` lets go of it, the first start chains Whisper → HY-MT inside the service, and lost
  connections are retried by the service (up to 60 times, 5–60 s apart).
- PRDownloader started from zero after a lost connection (1.15 GB → 0.11 GB). Replaced by `ResumableDownloader` (Range,
  `.part` file, one writer per file, wake lock while transferring).
- `values-zh*` still held upstream's strings and won over our Chinese `values/` on a Chinese phone. All locale folders are
  gone; `values/` is the only text.
- `OfflinePrepActivity` rewrote every label twice a second.

**Photographs.** `ci/realset`: 29 real photographs with the lines a traveller needs, written down by eye before any
OCR ran, 14 for tuning and 15 held out. `ci/RealPhotoEval.java` runs the app's own reading, `ci/realset/score.py` counts
lines with ≥ 90 % of the characters right. Kept: small pictures enlarged to 1800 px, three recognisers voting
(two that agree win), Chinese glyph forms → Japanese, 290m → 290円 on a price list, イ力 → イカ. Tried and dropped:
reading every picture at two sizes (more lines lost than won), longer boxes (tuning half +13, held-out half −7).
Handwriting and small print in a 1024 px picture stay hard.
- `OcrLayout.joinSentences`: lines of a notice set with wide line spacing become one sentence before translation. A run of
  lines is joined only when each break falls inside a sentence, the last line ends it, the text has sentence grammar and no
  price, and the spacing is even. testset2 (dishes above a notice) caught two too greedy versions: keep it in the gate.
- `ci/phone/update.py` stores the old version's user name directly; typing into that page fails on the emulator.

## Round 8 — v1.1.0: meaning and speed of the translation (2027-01-02)

No new model, no new download. Everything works with both translation models.

**One core, tested as it runs.** `Interpreter` (plain Java) is everything around the model: sentence tables, what was translated before, earlier turns, checks, second tries.
`AppTranslator` is only its Android side. `ci/blind8/AppEval.java` opens the same classes (`HyFast`, `HyRunner`, `MenuEngine` …) on a computer, so the gates test the app and not a copy
of its prompts. `ci/blind8/run.sh new|old` fetches libraries and weights; the gates run on an ARM server with both models.

**Several texts at once** (`HyFast.generateAll`). The graphs in `assets/hy` take a batch (`ci/hymt3/batch_graph.py`; `HyModel.GRAPHS` = 2). One block of memory holds four slots; a slot is filled alone through a view of
its part, then all take a step together, and a slot that is done takes the next text. 4 × 224 tokens, 117 MB, given back after the photograph. A sentence of 收听 or 对话 that is waiting gets its turn: texts not begun yet are put back.
What does not fit or is cut off for want of room is done alone at the end.

**Two warm beginnings** (`HyFast.warm`), one per direction: changing sides or looking back no longer throws the instruction away. 对话 reads the instruction and the earlier turns when recording starts.

**Earlier turns** (`Turns`). At most three, 120 characters, three minutes (收听: two pieces, 25 s). The template is the one of the model card. Three things had to be learned:
the turns go in the language of the sentence (in their original languages the model sometimes answered with a line of the conversation), only short sentences get them (≤ 18 Chinese, ≤ 32 Japanese characters: longer ones
say what they mean, and other people's words cost 5 of 130), and an answer that equals an earlier turn is not believed.

**Rules in front of the model.** `SpokenChinese` (about 100 patterns: 回头, 倒车, 找得开, 一扎 …; what the model keeps mistaking even with its meaning beside it goes in as Japanese: 双肩包 → リュックサック), `SpokenJapanese` (Osaka, slurred endings), `TravelWords` (about 840 words), `TravelPhrases` (about 490), `Discounts` (arithmetic: 2割引 = 8折; less sugar is no discount).
Every rule has sentences beside it that must not change (`SpokenTest`, `DiscountsTest`).

**Where the words come from.** The first list was made from the sentences it was tuned on: on unseen ones it changed little. So 1,407 expressions were written by area of travel without looking at any test, each in a sentence
(`ci/blind8/words`), the model was asked without hints, and only what it got wrong (567) and then right with the hint was kept.
The other way round as well: 346 of these sentences had a hint from the older tables; 223 came out right without any. `KnownWords` holds the 76 verbs and everyday words the new model therefore gets no hint for (taking all of them was too many: 充电宝 became a charger, 明後日 tomorrow). A hint it does not need is copied
as it stands (別々に支払うでお願いします, ピーナッツアレルギーが入っていますか) and costs the warm beginning.

**Checks behind it.** `ChineseCheck` mends old character forms, words said twice, N时 → N点, discounts; what it objects to (kana, cut off, a lost "not", lost numbers, a lost word of an emergency: 报警, 火傷, 救急車) is asked again in other words. A doubtful answer is never kept on disk, or its mark would be lost.
Choosing among several answers by looking back was tried: 78 → 82 of 110 for four times the work, left out. Word hints behind the instruction instead of in front of it, so that the instruction stays warm with hints too: 98 → 90 of 110, 120 → 107 of 130, left out.

**Android reads expressions with ICU, not with Java.** `(?<=…)?` compiles on a computer and stops the class from loading on a phone: every Chinese sentence failed there while all tests were green.
`ci/icu_patterns.py` puts every `Pattern` of the app to ICU in the workflow.

**Kept on disk.** `TranslationStore`, `translations.tsv`, 2,000 texts, thrown away with every new version and with the history.

**Reading.** The recognisers run one thread each on several lines at once: 14 photographs, 408 lines, 34 → 27 s on a computer, one or two lines differ. Prices read with at least 0.98 are not read a third time.
Not done: translating the first lines while the rest is still being read; both want all cores.

**Sets** (`ci/blind8/sets`): `_t` was worked on, `_h` and `_f` were written by others and looked at for the first time after the code was done. Facts kept, new model:

| | v1.0.59 | first run of the new code | after working on what went wrong |
|---|---|---|---|
| zh → ja, worked on (110) | 78 | – | 97 |
| ja → zh, worked on (130) | 110 | – | 120 |
| short turns in a conversation, worked on (30) | 11 | – | 23 |
| dish names, worked on (160) | 71 | – | 111 |
| `_h`: zh → ja 110, ja → zh 130, notices 20, names 160 | 87, 95, 13, 77 | 86, 97, 15, 76 | see the workflow |
| `_h`: conversation (30) | 15 | 19 | – |
| `_f`: zh → ja 100, ja → zh 100, names 80 | 91, 88, 42 | 94, 88, 43 | see the workflow |

Facts kept is a coarse measure. What differed was therefore judged blind, old and new in random order, by a reader who did not know which was which:
`_h` 164 of 450 differed: new better 50, old better 34, equal 80; `_f` 83 of 280 differed: new better 23, old better 12, equal 48. Before the emergency words, `KnownWords` and the last rules, which came out of that reading.
The old model (HY-MT1.5) on the worked-on sets: zh → ja 70 → 87, ja → zh 105 → 110, notices 17 → 16, conversation 13 → 19.

**Speed**, ARM server with a phone's instructions, v1.0.59 in its own folder against this version: first word 180 → 188 ms, sentence 0.45 → 0.45 s although it reads the earlier turns (0.37 s of that is done while the person speaks),
64 lines of menu photographs 12.1 → 9.0 s (35 → 27 of them by the model, four at a time). On the emulated phone a printed menu of 37 lines took 7 s: everything was in the dictionary.

## Round 7 — from hearing to getting it done (2027-01-01)

No new model, no new download.

**Two recognisers, one sentence** (`HeardJapanese`, used by `SherpaAsr.recognizeJapanese` for 对话 and by `ListenEngine` for 收听). ReazonSpeech drops the beginning of a turn or a
whole first sentence without a sign; a blank penalty of 1 and 0.5 s of silence around the piece help, the rest comes from SenseVoice, which leaves out little but mistakes more words.
Aligned character by character: the first one's words where they agree, runs of 3+ characters only the second one has, numbers from the second one. When they differ in more than 35 %:
across a counter the first, from a loudspeaker the second. A word only one of them hears is a noise unless people do say it alone. SenseVoice is asked for Japanese ("auto" gave Korean in noise) and
still writes English announcements in English. No extra memory in 对话 (it is open for Chinese anyway); 收听 opens its second instance at the first sentence instead of the first odd one.
`goingOn` joins two pieces of 收听 when the first does not sound finished and the gap is under 0.9 s.

Test sets in `ci/heard`: `announce/staff/speak` (148 sentences, used for tuning, "held" means only that they were looked at last) and `blind_*` (42, written after the changes, other voices, other noise).
Sound → text → meaning with the app's own prompts (`score_heard.py`). All voices synthetic; hall = echo as strong as the voice, people talking behind.

| | v1.0.53 | round 7, first run | after fixing with these sentences in view |
|---|---|---|---|
| blind announcements, hall, 10 dB: characters wrong | 25.3 % | 7.6 % | 5.6 % |
| blind staff, 7 dB: characters wrong | 7.4 % | 3.2 % | 3.2 % |
| blind Japanese, meaning kept (clean + noise) | 30 / 56 | 40 / 56 | – |
| blind Chinese, meaning kept (clean + noise) | 22 / 28 | 22 / 28 | 26 / 28 |
| tuning set announcements, hall, 15 and 8 dB: meaning | 35, 38 / 48 | – | 47, 47 / 48 |
| tuning set staff, 10 and 5 dB: meaning | 44, 44 / 50 | – | 47, 46 / 50 |

Real human voices (20 clips of the device test): 对话 7.4 → 6.8 % characters wrong, 收听 7.4 → 8.5 %: the loudspeaker rule costs a little on a clear voice and wins a lot in a hall.
Gate: `ci/heard/gate.py` with the recognisers' texts kept in `ci/heard/kept`, seconds, no model.

**Same sound, other word** (`HeardChinese.sameSound`, `assets/heard`): a travel word is put back when what was heard has the same pinyin, shares a character with it and is no word itself.
Made by `ci/heard/make_sounds.py` from pypinyin and jieba's word list. 0 of 375 right sentences changed.

**点菜** (`Order`, `OrderActivity`): the dish as the menu writes it, fixed Japanese sentences, no translation. Plain Java with unit tests; kept in preferences because Android may end the app.

**Photographs.** Badges find a free place (`PhotoOverlayView.freePlace`). `MenuEngine.leftJapanese`. Tried: finding lines on the 2400-pixel copy but reading low ones from the 12-megapixel original.
Twelve drawn menus (`ci/testset4`, letters 24 to 64 pixels at full size): 332 of 360 names from the copy, 330 from the original, all prices in both. Nothing gained, left out. No freely licensed photograph of a menu in
full camera size was at hand, so this says nothing about real glare and shake.

## Round 6 — the half the owner cannot check (2026-12-31)

Judged by the last thing on the screen, both ways. No new model, no new download.

**Photo list.** `PriceLayout` decides which price and which small print belong to which dish (lists, buttons, vertical columns as a whole
row fitted over the names), `PriceText` reads prices (kanji too), `PhotoRows` makes the rows; all plain Java, shared by `PhotoResultList` and
`ci/PhotoList.java`. Test: `ci/realset2`, 37 photographs not used before (Openverse, CC BY / BY-SA, see SOURCES.tsv; 27 held out), truth
written by eye before the first run. First run, v1.0.45 → new code: Chinese right 57 % → 59 % of 254, prices with their dish 14 → 86 of 150,
wrong pairs 14 → 3. After the word list and layout were changed with these photographs in view (picture menus: `PriceLayout.pictures`): 74 %, 107, 4. Of the rest, 42 were never
read by the recogniser. A price belongs to nobody rather than to the wrong dish. `ci/realset2/lines` keeps what the readers saw, so the gate runs in seconds.

**Invented names.** The graph gives its scores as a second output (`HyFast.wantSure`): geometric mean of the probability of the words
chosen. On 370 short texts, below 0.62 (0.80 for names in kana only) about 8 of 10 answers were wrong; those get 「（推测）」.
Sentences are not judged: a low value there only means several good wordings. The old model's graph has no fixed size of vocabulary, so nothing is marked with it.

**Chinese → Japanese.** `FactCheck`: numbers, no/not, Chinese characters left over; one retry with plainer words, then a warning. On 311 sentences it
objects once, rightly (取っておいて for 别留着). `TravelGlossary.spokenChinese` rewrites speech (一千二 → 1200, 借过, 包 → 背包, 吃药 → 服用). `ci/mt_testset/spoken_zh_ja.tsv`
(124, first run 107 right by meaning, 102 by the strict word check) and `spoken2_zh_ja.tsv` (60, written after the changes, first run 54 / 53). Phrase book lookups are exact now: 芒果 and 苹果 are one letter apart.

**对话.** A turn stays open for `GOES_ON_MS` after its end; speech at the speaker's own level joins it (`TurnTaker.after`), unless it is being read aloud. A sentence
that does not sound finished is read aloud only when that time is over. SenseVoice ends every Chinese text with 。, which counted as finished: fixed.
`ci/pause_turns.py` + `ci/PauseSim.java`, 48 turns with 1.2–3.2 s of silence inside, clean and with a café at 10 dB: split 35 → 4 (reading aloud assumed 1.5 s after the end).
`HeardChinese`: a dozen same-sound mistakes; changes 0 of 311 correct sentences.
Chinese speech in noise (36 synthetic sentences, SenseVoice): usable down to about 5 dB, not at 0 dB.

**Memory.** ONNX Runtime's arena kept 2.5 GB after three photographs (every width of line is a new size); the OCR sessions run without arena and pattern now: 1.6 GB, same speed, same text.

## Round 5 — faster, more accurate, new look (2026-12-31)

**New translation model.** Tencent Hy-MT3-1.8B (Apache-2.0) has the architecture and tokenizer of HY-MT1.5. `ci/hymt3/build.py`
turns its weights into ONNX: 4 bits (symmetric, blocks of 32) weighted by an importance matrix (`imp.npz`, made from our own
travel sentences), the first and last three layers in 8 bits, and an output layer cut to the 71 449 tokens that Chinese,
Japanese and ASCII text can contain (`vocab.py` moves them to the front). `hymt3_all.onnx` is the same weights with the whole output layer
for the other languages. The graphs are in `assets/hy`, the weights on release `models-v1` (`hymt3-a..d.bin`, `HY-MT3.zip`
for a first install). When a graph changes, raise `HyModel.GRAPHS`. ONNX Runtime looks for the weights beside the graph.
- The old model stays: `HyModel.usesNew` needs every part of the new one present and checked. People who have the old one
  are offered the new one in 离线准备 and can switch back.
- `HyFast` runs both models: fixed KV buffers written in place, ArgMax in the graph, the part of the prompt that is equal to
  the last one is not computed again, stops on repetition. Same tokens as the Python reference on 25 sentences.
  If it cannot open, `Translator` uses the upstream engine.
- `CpuCores`: only the fast cores by default; 实机测试 measures 2 / fast / fast + 2 and keeps the best.
- Measured on an ARM server, both models on the same machine, 4 threads: 38.6 → 34.1 ms per token, 797 → 669 ms per
  sentence, 2.32 → 1.70 GB. **Not measured on a phone.** On the x86 emulator, which has none of the instructions either
  model relies on, times vary a lot from run to run (same photograph in one run: old 194 s, new 151 s; four photographs in
  separate runs: 692 and 727 s): those times say nothing about a phone.
- `AppTranslator` keeps the last 300 answers. The key holds the model that is *chosen* (`HyModel.usesNew`), not the one still
  open. With the open one, the first update walk passed its model-switch steps from the cache without running either
  model; `ci/phone/update.py` now reads from the log which graph was opened. That check then found the same fault in the
  photo page's own cache (`PhotoTranslateActivity.batch`), which is now thrown away when the model changes.

**Accuracy** (facts that must survive, `ci/bench3/score_mt.py`). Gate, both models: critical 59/59, zh_ja 24/24.
`scenes2_*` (177 sentences written for this round) were unseen on the first run: old 151, new 157. The word list was then
corrected with these same sentences (short hints such as たら, いか, タン matched inside other words), so later scores on them are
not blind.

**对话.** `TurnTaker`: recognition starts at the first 420 ms pause; the text decides how long to wait (finished 750 ms,
normal 1200, in mid-sentence or only an opening word 2000). `SpeakerLevel` ignores voices clearly softer than the person speaking, because in a café the voice
detector never stops. `ci/TurnSim.java` replays WAV turns through the real recognisers. 60 Japanese turns with café, street
and station noise at 10, 5 and 0 dB: turns that never ended by themselves 20 → 1, median wait after the last word 0.99 → 0.49 s.
Pauses of more than about 1.5 s in the middle of a sentence still split it (11 of 16 such turns; before, 11).

**Look.** `TabiUi` holds the colours (paper, indigo, vermilion), `WaveDrawable` the wave pattern. `PhotoResultList` pairs dish and price.

## Build and signing (CI)

`.github/workflows/android.yml`, on every push to `main`:
JDK 17 → NDK/CMake from the upstream pins → `./gradlew test lint assembleRelease` → verify the
signature → publish Release `v0.1.<run>` (marked latest) with assets `TabiTalk-v0.1.<run>.apk`
and `TabiTalk-latest.apk` (stable link `releases/latest/download/TabiTalk-latest.apk`).
If any step fails, nothing is published, so "latest" is always a working build.

### Signing

The spec asks for four secrets (KEYSTORE_BASE64, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD), and
for the workflow to generate a keystore and print instructions when they are missing. That last
part is **not safe here**: a fork of a public repo is public, including Actions logs and
artifacts, so a printed keystore would let anyone sign "updates". And the owner has no computer
to create a keystore.

So the workflow supports, in order:
1. `KEYSTORE_BASE64` + `KEYSTORE_PASSWORD` (+ optional `KEY_ALIAS`, default `tabitalk`, and
   `KEY_PASSWORD`, default = `KEYSTORE_PASSWORD`): use that keystore (spec behaviour).
2. Only `KEYSTORE_PASSWORD`: `ci/DeterministicKeystore.java` derives the **same** EC P-256 key
   and a byte-identical self-signed certificate from the password on every run
   (scrypt → private key; RFC 6979 deterministic ECDSA for the certificate). Nothing is stored
   or printed except the public certificate fingerprint. The password must be long: whoever
   knows it can sign updates. **If the password is lost or changed, the next APK cannot be
   installed over the old one** (uninstall → models must be downloaded again).
3. Nothing: build + tests run, nothing is published, the run fails with Chinese instructions
   in the run summary.

The proxy used by Claude Code cannot write Actions secrets, so the owner adds the secret on the phone.

Local build: `./gradlew assembleRelease` works without any of this (falls back to the debug key).

## Not done yet / ideas

1. Verify everything on the owner's phone (self-check report): speed of the offline Japanese voice,
   OCR and translation timings, live camera and listen mode in real use.
2. Self-check speech samples are synthesized by TTS at run time, not bundled recordings.
3. Whisper low-RAM mode is upstream's (default on for phones with ≤ 7 GB RAM); not switched automatically
   by free memory yet.
4. Chinese offline TTS fallback (matcha-icefall-zh-en) not added: the owner's phone has a working
   offline Chinese system voice.
5. Whisper and HY-MT still come from upstream's GitHub releases only (no second source).
