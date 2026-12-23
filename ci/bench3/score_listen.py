"""Scores ListenSim pieces on the round-3 listen bench with ReazonSpeech (local replay).
Per scene: targets fully covered by pieces (missed = covered < 80%), CER of all recognised text against the
target text, and characters produced over background talk or in the negative scenes (should be none).
usage: python score_listen.py <reazonspeech dir> <scene dir> <pieces dir> [more pieces dirs...]"""
import sys, glob, os, re, numpy as np, sherpa_onnx
D = sys.argv[1] + "/"
rec = sherpa_onnx.OfflineRecognizer.from_transducer(encoder=D + "encoder-epoch-99-avg-1.int8.onnx", decoder=D + "decoder-epoch-99-avg-1.int8.onnx",
                                                    joiner=D + "joiner-epoch-99-avg-1.int8.onnx", tokens=D + "tokens.txt", num_threads=4)
def norm(s): return re.sub(r"[\s、。，,.!?！？「」『』・\-（）()]", "", s)
def ed(a, b):
    p = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        c = [i]
        for j, y in enumerate(b, 1): c.append(min(p[j] + 1, c[j - 1] + 1, p[j - 1] + (x != y)))
        p = c
    return p[-1]
scenes, outs = sys.argv[2], sys.argv[3:]
cache = {}
for o in outs:
    tot_miss = tot_t = tot_e = tot_c = 0
    for name in sorted(os.path.basename(f)[:-4] for f in glob.glob(scenes + "/*.wav")):
        truth = [l.rstrip("\n").split("\t") for l in open(f"{scenes}/{name}.tsv", encoding="utf-8")]
        tg = [t for t in truth if t[3] == "target"]; bgs = [t for t in truth if t[3] == "background"]
        ref = norm("".join(t[2] for t in tg))
        pf = f"{o}/{name}.pieces.tsv"
        pieces = [l.rstrip("\n").split("\t") for l in open(pf)] if os.path.exists(pf) else []
        txt = ""; cov = [0.0] * len(tg); bg_chars = 0
        for fn, st, du in pieces:
            st = float(st); du = float(du)
            key = f"{o}/{fn}"
            if key not in cache:
                a = np.fromfile(key, dtype="<f4"); s = rec.create_stream(); s.accept_waveform(16000, a); rec.decode_stream(s)
                cache[key] = s.result.text
            t = norm(cache[key]); txt += t
            on_target = 0.0
            for k, (ts, te, _, _) in enumerate(tg):
                ov = max(0, min(float(te), st + du) - max(float(ts), st)); cov[k] += ov; on_target += ov
            if on_target < 0.2 * du: bg_chars += len(t)      # a piece that is mostly background or noise
        miss = sum(1 for k, (ts, te, _, _) in enumerate(tg) if cov[k] < 0.8 * (float(te) - float(ts)))
        if tg:
            cer = ed(txt, ref) / len(ref); tot_miss += miss; tot_t += len(tg); tot_e += ed(txt, ref); tot_c += len(ref)
            print(f"{os.path.basename(o):10s} {name:16s} missed {miss:2d}/{len(tg):2d}  CER {100 * cer:5.1f}%  chars-off-target {bg_chars}")
        else:
            print(f"{os.path.basename(o):10s} {name:16s} (negative) characters produced {len(txt)}")
    print(f"{os.path.basename(o):10s} ALL             missed {tot_miss}/{tot_t}  CER {100 * tot_e / max(1, tot_c):5.1f}%")
