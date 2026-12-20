# 拍照识字难例测试集 / Hard photo test set

Each `NN_name.jpg` has a `NN_name.tsv` with the truth: `item<TAB>text` (must be read and be its own block)
or `para<TAB>text` (lines that must join into one block). CI runs `ci/OcrEval.java` on every push; a
build that reads less than 95% of items, or keeps less than 95% of them in their own block, fails.

- 01–10: made by `make_testset.py` (dense two-column menus, angled photo with shadow, dim serif menu,
  dotted price leaders, handwritten chalkboard, vertical wooden boards, ticket machine, station sign,
  notice paragraph, departure board), with blur, JPEG noise, perspective and uneven light.
  Fonts (SIL Open Font License 1.1, from github.com/google/fonts): Yusei Magic, Zen Kurenaido,
  Klee One, Noto Serif JP, DotGothic16, Reggae One. Regenerate with
  `python3 make_testset.py <fonts dir> <out dir>`.
- 11: real photo `doc/imgs/japan_2.jpg` from PaddleOCR release/2.7 (Apache-2.0).

Known misses (2026-12-20): a small low-contrast ticket-machine button (醤油ラーメン); words touching each
other in the word-cloud photo come out as one box. (Side-by-side two-character vertical boards, read by the
detector as one word, are rebuilt by `OcrLayout.joinStackedColumns`.)
