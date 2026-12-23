"""Picks the 实机测试 audio clips from the frozen held-out bench (FLEURS CC BY 4.0) and copies them as 16-bit WAV.
usage: python make_devicetest_assets.py <fleurs dir> <bench3 dir> <assets/devicetest dir>"""
import sys, csv, os, numpy as np, soundfile as sf
FL, B, OUT = sys.argv[1], sys.argv[2], sys.argv[3]
def fleurs(lang):
    d = f"{FL}/{lang}/{lang}/"; m = {}
    for r in csv.reader(open(d + "test.tsv", encoding="utf-8"), delimiter="\t"): m.setdefault(r[2], d + "audio/test/" + r[1])
    return m
def conv_items(lang):
    return [l.rstrip("\n").split("\t") for l in open(f"{B}/conv/{lang}_cafe_5/truth.tsv", encoding="utf-8")]
rows = []
for lang, code, nclean, nnoisy in (("ja_jp", "ja", 6, 8), ("cmn_hans_cn", "zh", 4, 2)):
    src = fleurs(lang); items = conv_items(code)
    dur = [(sf.info(src[t]).duration, i, t) for i, t in items if t in src]
    dur.sort()
    short = dur[:nclean + nnoisy]
    for k, (d, i, t) in enumerate(short):
        if k < nclean:
            a, sr = sf.read(src[t], dtype="float32"); a = a if a.ndim == 1 else a.mean(1)
            a = a / (np.max(np.abs(a)) + 1e-9) * 0.5; cond = "clean"
        else:
            cond = ["cafe_5", "station_5"][(k - nclean) % 2]
            a, sr = sf.read(f"{B}/conv/{code}_{cond}/{i}.wav", dtype="float32")
        name = f"{code}_{k:02d}_{cond}.wav"
        sf.write(f"{OUT}/asr/{name}", a, 16000, subtype="PCM_16")
        rows.append((name, code, cond, t))
with open(f"{OUT}/asr/asr.tsv", "w", encoding="utf-8") as f:
    for r in rows: f.write("\t".join(r) + "\n")
print(len(rows), "clips", sum(os.path.getsize(f"{OUT}/asr/{r[0]}") for r in rows) // 1024, "KB")
