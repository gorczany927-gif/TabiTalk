"""Turns in which the speaker stops to think in the middle: 24 sentences in two parts with 1.2 to 3 s between them, synthetic
voices, clean and with a café behind (other voices at 10 dB below the speaker).
usage: pause_turns.py <tts dir> <out dir>      writes NN.wav (16 kHz) and truth.tsv: name, language, pause, noise, text"""
import sys, wave, numpy as np, sherpa_onnx as so
T, O = sys.argv[1], sys.argv[2]
S = T + "/sherpa-onnx-supertonic-3-tts-int8-2026-05-11/"; Z = T + "/kokoro-int8-multi-lang-v1_1/"
ja = so.OfflineTts(so.OfflineTtsConfig(model=so.OfflineTtsModelConfig(num_threads=2, supertonic=so.OfflineTtsSupertonicModelConfig(
    duration_predictor=S + "duration_predictor.int8.onnx", text_encoder=S + "text_encoder.int8.onnx", vector_estimator=S + "vector_estimator.int8.onnx",
    vocoder=S + "vocoder.int8.onnx", tts_json=S + "tts.json", unicode_indexer=S + "unicode_indexer.bin", voice_style=S + "voice.bin"))))
zh = so.OfflineTts(so.OfflineTtsConfig(model=so.OfflineTtsModelConfig(num_threads=2, kokoro=so.OfflineTtsKokoroModelConfig(model=Z + "model.int8.onnx", voices=Z + "voices.bin",
    tokens=Z + "tokens.txt", data_dir=Z + "espeak-ng-data", dict_dir=Z + "dict", lexicon=Z + "lexicon-us-en.txt," + Z + "lexicon-zh.txt")), rule_fsts=Z + "date-zh.fst," + Z + "number-zh.fst"))
JA = [("この電車は", "京都には止まりません"), ("申し訳ございませんが", "本日は満席です"), ("お会計は", "3800円になります"), ("右に曲がって", "二つ目の信号を左です"), ("チェックインは3時からですが", "お荷物は預かれます"),
      ("すみません、こちらの商品は", "免税の対象外です"), ("今日はもう終わりなので", "明日の朝また来てください"), ("ラーメンのほうは", "ニンニクを入れますか"), ("8番線から", "10時15分に出ます"), ("少し待っていただければ", "席をご用意できます"),
      ("パスポートを見せていただいて", "ここに名前を書いてください"), ("そのチケットだと", "この門からは入れません")]
ZH = [("我想要一个", "靠窗的座位"), ("请问一下", "去机场的车在哪里坐"), ("我们预约了", "晚上七点两个人"), ("这个菜里面", "有没有花生"), ("我的行李", "忘在刚才那趟车上了"), ("这个多少钱", "能不能便宜一点"),
      ("我想寄存两个箱子", "明天早上来拿"), ("我对虾过敏", "请不要放虾"), ("帮我叫一辆出租车", "要去车站"), ("我要三份这个", "一份不要辣"), ("明天早上六点", "能不能叫醒我"), ("我买的是两点的票", "现在还来得及吗")]
PAUSE = [1.2, 1.6, 2.0, 2.4, 2.8, 3.2]
def rs(x, r):
    n = int(len(x) * 16000 / r); return np.interp(np.arange(n) * r / 16000, np.arange(len(x)), x).astype(np.float32)
def say(t, text, sid, lang=None):
    if lang is None: a = t.generate(text, sid=sid, speed=1.0)
    else:
        g = so.GenerationConfig(); g.sid = sid; g.speed = 1.0; g.num_steps = 5; g.extra = {"lang": lang}; a = t.generate(text, g)
    x = rs(np.array(a.samples, np.float32), a.sample_rate)
    e = np.where(np.abs(x) > 0.02 * np.abs(x).max())[0]; x = x[e[0]:e[-1] + 1]
    return x / (np.sqrt(np.mean(x ** 2)) + 1e-9) * 0.08
rng = np.random.default_rng(6); rows = []
sj = lambda t, s: say(ja, t, s, "ja")
talk = [sj(a + b, 3 + i % 4) for i, (a, b) in enumerate(JA[:6])] + [say(zh, a + b, 5 + 3 * i) for i, (a, b) in enumerate(ZH[:6])]
def babble(n):
    b = np.zeros(n, np.float32)
    for k in range(4):
        i = -int(rng.integers(0, 16000))
        while i < n:
            x = talk[rng.integers(len(talk))]; s = max(0, i); e = min(n, i + len(x))
            if e > s: b[s:e] += x[s - i:e - i]
            i += len(x) + int(rng.integers(0, 12000))
    return b / (np.sqrt(np.mean(b ** 2)) + 1e-9)
k = 0
for lang, L in (("ja", JA), ("zh", ZH)):
    for i, (a, b) in enumerate(L):
        p = PAUSE[i % 6]; sid = i % 3 if lang == "ja" else 4 + 5 * i
        f = (lambda t: sj(t, sid)) if lang == "ja" else (lambda t: say(zh, t, sid))
        x = np.concatenate([np.zeros(9600, np.float32), f(a), np.zeros(int(16000 * p), np.float32), f(b), np.zeros(16000 * 5, np.float32)])
        for noise in ("clean", "cafe10"):
            y = x + (rng.normal(0, 0.0008, len(x)) if noise == "clean" else babble(len(x)) * 0.08 * 10 ** (-10 / 20))
            w = wave.open(f"{O}/{k:02}.wav", "wb"); w.setnchannels(1); w.setsampwidth(2); w.setframerate(16000)
            w.writeframes((np.clip(y, -1, 1) * 32767).astype("<i2").tobytes()); w.close()
            rows.append(f"{k:02}\t{lang}\t{p}\t{noise}\t{a}{b}"); k += 1
open(O + "/truth.tsv", "w", encoding="utf-8").write("\n".join(rows) + "\n"); print(k)
