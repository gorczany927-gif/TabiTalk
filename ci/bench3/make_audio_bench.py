"""
Round-3 frozen audio bench (local replay, synthetic mixing of real read speech).
Speech: FLEURS ja_jp / cmn_hans_cn test sets (CC BY 4.0). Sentences are split by FLEURS sentence id:
odd ids = HELD-OUT (scored only), even ids = DEV (may be used for tuning). Short replies are generated with
the sherpa-onnx Supertonic Japanese voice (synthetic, labelled as such). Noise, clatter, music and room
reverb are generated in code (no third-party noise files).
usage: python make_audio_bench.py <fleurs dir> <supertonic dir> <out dir>
writes  <out>/listen/<scene>.wav + .tsv (start, end, text, role: target|background)
        <out>/conv/<lang>_<noise>_<snr>/<n>.wav + truth.tsv
"""
import sys, os, csv, random, numpy as np, soundfile as sf
from scipy.signal import butter, lfilter, fftconvolve
FL, ST, OUT = sys.argv[1], sys.argv[2], sys.argv[3]
SR = 16000
rng = random.Random(20261223); nrng = np.random.default_rng(20261223)

def rows(lang):
    d = f"{FL}/{lang}/{lang}/"
    out = []
    for r in csv.reader(open(d + "test.tsv", encoding="utf-8"), delimiter="\t"):
        out.append((int(r[0]), d + "audio/test/" + r[1], r[2]))
    return out
JA, ZH = rows("ja_jp"), rows("cmn_hans_cn")
def split(rs, held): return [r for r in rs if (r[0] % 2 == 1) == held]
JA_H, JA_D, ZH_H = split(JA, True), split(JA, False), split(ZH, True)

def load(p):
    a, sr = sf.read(p, dtype="float32")
    if a.ndim > 1: a = a.mean(1)
    assert sr == SR
    return a.astype(np.float64)
def rms(x): return float(np.sqrt(np.mean(x ** 2)) + 1e-12)
def db(x): return 20 * np.log10(rms(x))
def at(x, level): return x * 10 ** ((level - db(x)) / 20)
def band(x, lo, hi, order=2):
    b, a = butter(order, [lo / (SR / 2), hi / (SR / 2)], btype="band"); return lfilter(b, a, x)
def laptop(x):  # small speaker 1 m away
    y = band(x, 300, 5000); ir = np.zeros(4000); ir[0] = 1
    for d, g in [(400, .35), (1100, .2), (2300, .12), (3700, .06)]: ir[d] = g
    return np.convolve(y, ir)[:len(x)]
def tv(x):      # TV across a room
    return np.convolve(band(x, 200, 6000), room_ir(0.6))[:len(x)]
def room_ir(rt60):
    n = int(rt60 * SR); t = np.arange(n) / SR
    ir = nrng.standard_normal(n) * np.exp(-6.9 * t / rt60); ir[0] = 4.0
    return ir / np.sqrt(np.sum(ir ** 2))
def pa(x):      # station announcement: horn speaker + big hall
    y = band(x, 400, 3800, 3); y = np.tanh(y * 1.2 / (np.max(np.abs(y)) + 1e-9))   # mild horn compression
    return np.convolve(y, room_ir(1.2))[:len(x)]
def babble(n, pool, k=10):
    b = np.zeros(n)
    for _ in range(k):
        a = load(rng.choice(pool)[1]); i = rng.randrange(0, max(1, n - len(a) // 2))
        a = a[:n - i]; b[i:i + len(a)] += at(a, -30)
    return b
def clatter(n):  # cutlery and plates: short bright bursts
    y = np.zeros(n)
    for _ in range(int(n / SR * 3)):
        i = rng.randrange(0, n - 2000); L = rng.randrange(300, 1800)
        y[i:i + L] += band(nrng.standard_normal(L), 2000, 7000) * np.exp(-np.arange(L) / (L / 4)) * rng.uniform(.3, 1)
    return y
def street(n):   # traffic rumble + pink-ish noise
    w = nrng.standard_normal(n); return band(w, 40, 400) * 3 + band(w, 400, 4000) * .5
def music(n):
    t = np.arange(n) / SR; y = np.zeros(n)
    for k, f in enumerate([196, 247, 294, 392, 494]): y += np.sin(2 * np.pi * f * t + k) * (.5 + .5 * np.sin(2 * np.pi * .25 * t + k))
    return band(y + nrng.standard_normal(n) * .3, 80, 5000)

_tts = None
def say(text):
    global _tts
    import sherpa_onnx
    if _tts is None:
        d = ST + "/"
        c = sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(supertonic=sherpa_onnx.OfflineTtsSupertonicModelConfig(
            duration_predictor=d + "duration_predictor.int8.onnx", text_encoder=d + "text_encoder.int8.onnx",
            vector_estimator=d + "vector_estimator.int8.onnx", vocoder=d + "vocoder.int8.onnx", tts_json=d + "tts.json",
            unicode_indexer=d + "unicode_indexer.bin", voice_style=d + "voice.bin"), num_threads=4, provider="cpu"))
        _tts = sherpa_onnx.OfflineTts(c)
    gc = sherpa_onnx.GenerationConfig(); gc.sid = 0; gc.speed = 1.0; gc.num_steps = 5; gc.extra = {"lang": "ja"}
    a = _tts.generate(text, gc); x = np.array(a.samples, dtype=np.float64)
    if a.sample_rate != SR:
        from scipy.signal import resample_poly
        x = resample_poly(x, SR, a.sample_rate)
    return x

def scene(name, targets, *, chan, level, gap=(.3, .8), bg=None, side=None, side_rel=-4, floor=-64, length=0):
    """targets: list of (audio, text). side: list of (audio, text) background talkers placed in the gaps and over speech."""
    t = 1.0; segs = []; truth = []
    for a, txt in targets:
        segs.append((t, a)); truth.append((t, t + len(a) / SR, txt, "target")); t += len(a) / SR + rng.uniform(*gap)
    n = int((max(t, length) + 1.0) * SR); x = np.zeros(n)
    for s, a in segs:
        y = chan(a) if chan else a; i = int(s * SR); x[i:i + len(y)] += y[:n - i]
    x = at(x, level) if np.any(x) else x
    tgt_level = level
    if side:
        st = 0.5
        for a, txt in side:
            i = int(st * SR); y = tv(a) if chan is tv else a
            y = at(y, tgt_level + side_rel); x[i:i + len(y)] += y[:n - i]
            truth.append((st, st + len(a) / SR, txt, "background")); st += len(a) / SR + rng.uniform(1.0, 4.0)
            if st * SR > n: break
    if bg:
        for kind, rel in bg:
            b = {"babble": lambda: babble(n, JA_D + ZH_H), "clatter": lambda: clatter(n), "music": lambda: music(n),
                 "street": lambda: street(n)}[kind]()
            x += at(b, (tgt_level if np.any(x) else -40) + rel)
    x += nrng.standard_normal(n) * 10 ** (floor / 20)
    os.makedirs(OUT + "/listen", exist_ok=True)
    sf.write(f"{OUT}/listen/{name}.wav", np.clip(x, -1, 1).astype(np.float32), SR, subtype="PCM_16")
    with open(f"{OUT}/listen/{name}.tsv", "w", encoding="utf-8") as f:
        for s, e, txt, role in sorted(truth): f.write(f"{s:.2f}\t{e:.2f}\t{txt}\t{role}\n")
    print("listen", name, f"{n / SR:.0f}s", sum(1 for r in truth if r[3] == "target"), "targets",
          sum(1 for r in truth if r[3] == "background"), "background")

def pick(pool, k): return [(load(p), txt) for _, p, txt in rng.sample(pool, k)]
# --- listen scenes (held-out speech only) ---
scene("laptop_1m", pick(JA_H, 12), chan=laptop, level=-40)
scene("quiet_far", pick(JA_H, 10), chan=laptop, level=-52, floor=-68)
scene("tv_side_talkers", pick(JA_H, 10), chan=tv, level=-44,
      side=[(load(p), t) for _, p, t in rng.sample(ZH_H, 3) + rng.sample(JA_D, 3)], side_rel=-3, bg=[("babble", -14)])
scene("station_pa", pick(JA_H, 8), chan=pa, level=-38, bg=[("babble", -14)])
scene("restaurant", pick(JA_H, 10), chan=None, level=-30, gap=(.4, 1.2), bg=[("babble", -10), ("clatter", -12)])
two = pick(JA_H, 14)
scene("rapid_handoff", two, chan=None, level=-26, gap=(.25, .35))
SHORT = ["はい。", "えっ？", "結構です。", "ありがとうございました。", "いいえ。", "大丈夫です。", "すみません。", "お願いします。",
         "三つです。", "いりません。", "はい、そうです。", "ちょっと待ってください。"]
scene("short_replies", [(say(s), s) for s in SHORT], chan=None, level=-28, gap=(1.0, 2.0), bg=[("clatter", -16)])
scene("music_only", [], chan=None, level=-40, bg=[("music", -2)], length=60)
scene("crowd_only", [], chan=None, level=-40, bg=[("babble", 0), ("clatter", -6)], length=60)

# --- conversation turns (held-out): 60 ja + 30 zh, café / street / station, 10 / 5 / 0 dB ---
def conv(lang, pool, k):
    items = rng.sample(pool, k)
    for noise in ("cafe", "street", "station"):
        for snr in (10, 5, 0):
            d = f"{OUT}/conv/{lang}_{noise}_{snr}"; os.makedirs(d, exist_ok=True)
            with open(d + "/truth.tsv", "w", encoding="utf-8") as f:
                for i, (_, p, txt) in enumerate(items):
                    a = np.concatenate([np.zeros(int(.5 * SR)), load(p), np.zeros(int(.6 * SR))]); n = len(a)
                    a = at(a, -24)
                    if noise == "cafe": b = babble(n, JA_D + ZH_H, 6) + at(clatter(n), -30)
                    elif noise == "street": b = street(n)
                    else: b = np.convolve(babble(n, JA_D + ZH_H, 10), room_ir(1.0))[:n]
                    y = a + at(b, -24 - snr) + nrng.standard_normal(n) * 1e-4
                    sf.write(f"{d}/{i:03d}.wav", np.clip(y, -1, 1).astype(np.float32), SR, subtype="PCM_16")
                    f.write(f"{i:03d}\t{txt}\n")
    print("conv", lang, k, "turns x 9 conditions")
conv("ja", JA_H, 60)
conv("zh", ZH_H, 30)
