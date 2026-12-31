# Third-party software and models used by 旅日通 TabiTalk

TabiTalk is a fork of **RTranslator** by niedev (Luca Martino), licensed under the
Apache License 2.0 (`LICENSE.txt`, `NOTICE.txt` in this repository are kept unchanged).
TabiTalk's own changes are released under the same licence.

Licences below were taken from each project's repository or model card. Where a licence was
not checked for this file it says "see project"; check before redistributing.

## Code (bundled in the APK)

| Component | Used for | Licence |
|---|---|---|
| [RTranslator](https://github.com/niedev/RTranslator) | Whole app base: Whisper/translation pipelines, downloader, WalkieTalkie, UI | Apache-2.0 |
| [ONNX Runtime Android](https://github.com/microsoft/onnxruntime) 1.30.0 | Running all AI models | MIT |
| [ONNX Runtime Extensions](https://github.com/microsoft/onnxruntime-extensions) 0.13.0 | Pre/post-processing ops | MIT |
| [SentencePiece](https://github.com/google/sentencepiece) (niedev fork, git submodule) | Tokenisation | Apache-2.0 |
| [bergamot-translator](https://github.com/browsermt/bergamot-translator) (niedev fork, git submodule) | Mozilla translation models | MPL-2.0 |
| [fastText](https://github.com/facebookresearch/fastText) (niedev fork, git submodule) | Language identification | MIT |
| [Protocol Buffers](https://github.com/protocolbuffers/protobuf) (lite, git submodule + protobuf-javalite) | Dictionary data | BSD-3-Clause |
| [Lingua](https://github.com/pemistahl/lingua) 1.2.2 | Language identification | Apache-2.0 |
| [android-vad (Silero)](https://github.com/gkonovalov/android-vad) 2.0.10 | Voice activity detection (also used by 收听 and the new 对话 screen) | MIT |
| [AndroidX CameraX](https://developer.android.com/jetpack/androidx/releases/camera) 1.4.2 (camera-core, camera2, lifecycle, view) | 实时取景 camera preview and frame analysis | Apache-2.0 |
| [DJL HuggingFace tokenizers](https://github.com/deepjavalibrary/djl) 0.33.0 | HY-MT / Madlad tokeniser | Apache-2.0 |
| [Bouncy Castle](https://www.bouncycastle.org/) (bcprov 1.83 in app; 1.87 in CI only) | Crypto in app; deterministic signing key in CI | Bouncy Castle Licence (MIT-style) |
| [Nimbus JOSE+JWT](https://connect2id.com/products/nimbus-jose-jwt) 5.1 | JWS parsing | Apache-2.0 |
| [sqlite4java](https://bitbucket.org/almworks/sqlite4java) (bundled AAR) | Dictionary database | Apache-2.0 |
| [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) 1.13.8 (classes + JNI lib from the official Android AAR) | Offline Japanese text-to-speech | Apache-2.0 |
| ONNX Runtime 1.28.2 bundled inside sherpa-onnx's AAR (file renamed to `libsherpa_ort1.so`) | Runs the TTS models | MIT |
| [Apache Commons Compress](https://commons.apache.org/proper/commons-compress/) 1.27.1 (+ Commons IO, Commons Lang) | Unpacking `.tar.bz2` model archives | Apache-2.0 |
| [Kotlin standard library](https://kotlinlang.org/) 1.9.24 | Needed by sherpa-onnx's Kotlin API | Apache-2.0 |
| [Gson](https://github.com/google/gson), AndroidX (Room, WorkManager, Preference, …), Material Components | App framework | Apache-2.0 |
| [RadioGroupPlus](https://github.com/worker8/RadioGroupPlus) 1.0.1 | UI widget | see project |
| [RapidOCR4j-Android](https://github.com/hzkitty/RapidOCR4j-Android) (Java port of [RapidOCR](https://github.com/RapidAI/RapidOCR)) | PP-OCR pre/post-processing (DB box detection post-process, crop/rotate of text lines, CTC decoding) was ported from it into `tabitalk/ocr/`, with its OpenCV calls replaced by pure Java | Apache-2.0 |
| [Lucide](https://lucide.dev/) icons (34 SVGs converted to `res/drawable/tt_*.xml`) | Icons in the Apple-style UI | ISC |
| [PaddleOCR](https://github.com/PaddlePaddle/PaddleOCR) `ppocr/utils/dict/ppocrv5_dict.txt` (bundled as `assets/ocr/ppocrv5_dict.txt`) | Character list of the PP-OCRv5 recogniser | Apache-2.0 |

## AI models (downloaded by the app on first use, not bundled in the APK)

All are downloaded from niedev's releases (`github.com/niedev/RTranslator/releases/download/2.0.0/`
and `github.com/niedev/OnnxModelsEnhancer/releases/download/v1.0.0-beta/`), converted to ONNX by
RTranslator's author.

| Model | Used for | Licence |
|---|---|---|
| [OpenAI Whisper](https://github.com/openai/whisper) Small, int8, KV cache | Speech recognition | MIT |
| [Tencent Hy-MT3-1.8B](https://huggingface.co/tencent/Hy-MT3-1.8B) | Default zh ⇄ ja translation (new installs since 2026-12-31; others can choose it). Changed: quantised to 4 bits and laid out for ONNX Runtime by `ci/hymt3` | Apache-2.0 |
| [Tencent HY-MT1.5-1.8B](https://huggingface.co/tencent/HY-MT1.5-1.8B) | zh ⇄ ja translation on phones that already have it | Tencent HY Community License Agreement (not licensed in the EU, UK and South Korea; separate licence needed above 100 M monthly users) |
| [Mozilla Firefox Translations models](https://github.com/mozilla/firefox-translations-models) | Lightweight fallback translation | MPL-2.0 |
| [MADLAD-400 3B](https://github.com/google-research/google-research/tree/master/madlad_400) | Optional translation model | Apache-2.0 |
| [Tatoeba](https://tatoeba.org) sentences | Optional translation improvement | CC BY 2.0 FR |
| Translation dictionaries (Wiktionary, FreeDict, Apertium data, prepared by RTranslator) | Word-level help | see project (sources include CC BY-SA and GPL data) |
| [Supertonic 3](https://huggingface.co/Supertone/supertonic-3) multilingual TTS, int8, packaged by sherpa-onnx (`sherpa-onnx-supertonic-3-tts-int8-2026-05-11`, from github.com/k2-fsa/sherpa-onnx releases "tts-models") | Offline Japanese voice when the phone has none | Model weights: OpenRAIL-M (use-based restrictions); Supertone sample code: MIT |
| NLLB-200 distilled 600M (code still present upstream, not used by default) | — | CC BY-NC 4.0 |

| [PaddleOCR PP-OCRv5 mobile](https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_rec_onnx) detection + recognition, official ONNX export (`PaddlePaddle/PP-OCRv5_mobile_det_onnx`, `PaddlePaddle/PP-OCRv5_mobile_rec_onnx`); downloaded from an identical, checksum-verified copy in this repository's release `models-v1`, or from Hugging Face / hf-mirror.com | Photo translation: reading Japanese (incl. vertical), Chinese and English text | Apache-2.0 |

| [PaddleOCR PP-OCRv6 medium](https://huggingface.co/PaddlePaddle/PP-OCRv6_medium_rec_onnx) recognition, official ONNX export, with its character list (bundled as `assets/ocr/ppocrv6_small_dict.txt`, identical for small and medium, taken from the model's `inference.yml`); downloaded from release `models-v1` | Optional second reading of unsure text lines in photos | Apache-2.0 |
| [NDLOCR-Lite](https://github.com/ndl-lab/ndlocr-lite) text-line recognisers (PARSeq-tiny, `parseq-ndl-24x256-30-tiny-499epoch-261124.onnx` and `parseq-ndl-24x384-50-tiny-278epoch-261124.onnx`) and their character list (7141 characters, bundled as `assets/ocr/ndlmoji_charset.txt`, taken from `NDLmoji.yaml`), by the National Diet Library of Japan (国立国会図書館); downloaded from an identical, checksum-verified copy in release `models-v1`. Only the line recognisers are used; the layout model (which carries a separate DINOv3 licence) is not. | Optional third reading of every Japanese line in photos (rare kanji such as 鯵 鰊, old kana such as ヱ) | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) — 「NDLOCR-Lite」国立国会図書館, used unchanged |
| [ReazonSpeech k2 v2](https://huggingface.co/reazon-research/reazonspeech-k2-v2) (Zipformer transducer, int8 files of sherpa-onnx's `sherpa-onnx-zipformer-ja-reazonspeech-2024-08-01`); downloaded from an identical, checksum-verified copy in release `models-v1` | Japanese speech recognition (对话, 收听, 自检) when downloaded | Apache-2.0 |
| [SenseVoice Small](https://github.com/FunAudioLLM/SenseVoice) (FunAudioLLM, Alibaba), int8, packaged by sherpa-onnx as `sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17`; downloaded from an identical, checksum-verified copy in release `models-v1` | Chinese speech recognition (对话, 自检) when downloaded | [FunASR Model Open Source License 1.1](https://github.com/modelscope/FunASR/blob/main/MODEL_LICENSE) (free use with attribution; model name kept) |

## Speech clips bundled for 实机测试 (assets/devicetest/asr, about 6 MB)
- 20 clips from [FLEURS](https://huggingface.co/datasets/google/fleurs) Japanese and Mandarin test sets
  (Google, CC BY 4.0), held-out sentences (odd sentence ids), some mixed with generated café or station noise by
  `ci/bench3/make_audio_bench.py`. Changed: trimmed, mixed with noise, converted to 16-bit WAV. Their
  transcripts are in `assets/devicetest/asr/asr.tsv`.

## Speech test data (used only in tests, not shipped)
- [FLEURS](https://huggingface.co/datasets/google/fleurs) Japanese and Mandarin test sets (CC BY 4.0), read speech
  mixed with other FLEURS voices and noise, used to compare speech recognisers (`ci` notes in NOTES.md).

## Real photographs (ci/realset/imgs, used only in tests, not shipped)
- 29 photographs of Japanese menus, notices, timetables and signs from Flickr, CC BY 2.0 or CC BY-SA 2.0. Author,
  title, licence and page of each one: `ci/realset/SOURCES.tsv`. Unchanged, 1024 px or smaller as served by Flickr.

## Same-sound correction (assets/heard)
- `pinyin.tsv` comes from pypinyin (MIT, github.com/mozillazg/python-pinyin); `words_zh.tsv` is our own list of travel words,
  with the everyday words of the same sound taken from jieba's dictionary (MIT, github.com/fxsjy/jieba) so that they are left alone.
  Made by `ci/heard/make_sounds.py`.

## App icon
- The character 旅 is drawn from Noto Sans JP Bold (SIL Open Font License 1.1).

## Test images (ci/testset, ci/testset2, assets/selfcheck/dense_menu.jpg, assets/selfcheck/wood_boards.jpg)
- Rendered by `ci/testset/make_testset.py` with fonts from github.com/google/fonts under the SIL Open Font
  License 1.1 (Yusei Magic, Zen Kurenaido, Klee One, Noto Serif JP, DotGothic16, Reggae One). No font files
  are shipped in the app.
- `ci/testset/imgs/11_real_photo_food_words.jpg`: `doc/imgs/japan_2.jpg` from PaddleOCR release/2.7,
  Apache-2.0, https://github.com/PaddlePaddle/PaddleOCR
- `ci/testset2/imgs`: 60 held-out images rendered by `ci/testset2/make_testset2.py` (notices on short centred
  lines, rare kanji, mixed kana, katakana, prices) with IPAGothic (IPA Font License 1.0, not shipped) and the
  same OFL fonts. Used to measure photo reading. Not used to build the dictionary; its four paragraph failures
  led to two general layout rules (「…の上」 continues a sentence, line-final 「てす」 is 「です」).
- `ci/bench3`: the round-3 bench is generated on a computer from FLEURS (CC BY 4.0) with noise, music, clatter and
  room reverberation made in code; short replies are spoken by the sherpa-onnx Supertonic Japanese voice
  (synthetic). Nothing from it is shipped except the 20 clips above.
- `ci/staffset`: 44 short staff questions spoken by the sherpa-onnx Supertonic Japanese voice (synthetic) and mixed
  with generated café, street and station noise (FLEURS CC BY 4.0 voices in the babble), made by
  `ci/bench3/make_staff_set.py`. Used only in CI. Silero VAD (MIT, github.com/snakers4/silero-vad) is downloaded
  by CI with a pinned SHA-256 to run the same speech detector as the phone.
