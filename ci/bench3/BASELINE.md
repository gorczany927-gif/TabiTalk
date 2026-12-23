# Round-3 baseline (v1.0.15, commit 4039309)

All numbers are **local replay (synthetic mixing of real read speech)** on a 4-core x86 runner, not the phone.
Speech: FLEURS held-out sentences (odd ids). Regenerate with `make_audio_bench.py`; score with
`score_listen.py` (after `ci/ListenSim … cont`), `score_conv.py`, `score_mt.py`.

## 收听 (ListenSim continuous mode → ReazonSpeech k2 v2)
| scene | targets missed | CER | best possible cut (oracle) |
|---|---|---|---|
| laptop_1m | 0/12 | 7.1% | 10.4% |
| quiet_far (−52 dBFS) | 1/10 | 22.7% | 20.3% |
| rapid_handoff (0.3 s gaps) | 0/14 | 9.5% | 6.7% |
| restaurant (babble + clatter) | 0/10 | 29.1% | 24.8% |
| short_replies (synthetic voice) | 0/12 | 0.0% | 3.1% |
| station_pa (horn + 1.2 s reverb + crowd) | 0/8 | 84.3% | 81.9% |
| tv_side_talkers (far TV + 2 bystanders) | 0/10 | 61.1% | 56.4% |
| **all** | **1/76** | **31.4%** | |
| music_only (negative) | 0 characters | | |
| crowd_only (negative) | 97 characters | | |

Reading: segmentation is no longer the problem (cuts are within a few points of the oracle). The losses are
acoustic: reverberant announcements and bystander speech. crowd_only produces text because the crowd is real speech.

## 对话 (one turn per tap; ReazonSpeech for ja, SenseVoice 2024-07-17 for zh)
| | café 10/5/0 dB | street 10/5/0 dB | station 10/5/0 dB | all |
|---|---|---|---|---|
| ja (60 turns) | 11.1 / 13.8 / 33.8 | 8.2 / 8.5 / 10.6 | 8.7 / 11.5 / 21.3 | 14.2% |
| zh (30 turns) | 21.0 / 29.3 / 47.2 | 12.4 / 15.9 / 20.4 | 13.7 / 18.9 / 30.1 | 23.2% |

## Critical facts (HY-MT1.5-1.8B int8 through the app's prompt; assets/devicetest/mt_*.tsv)
- ja→zh 17/20 before the shop/train dictionary additions of this round, 20/20 after
  (failures: 中古品 → "中世纪物品"; 一日三次 and 下午6点 were right but the checker did not read Chinese numerals).
- zh→ja 10/10, no Simplified-only characters, all polite.
