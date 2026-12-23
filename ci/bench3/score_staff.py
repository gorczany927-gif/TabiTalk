"""Short staff questions through ConvSim pieces → ReazonSpeech. A question counts as caught when the
recognised text keeps its first two characters and has a CER of at most 30%.
usage: python score_staff.py <reazonspeech dir> <staff dir> <ConvSim out dir> [min_recall]"""
import sys, re, numpy as np, sherpa_onnx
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
truth = {l.split("\t")[0]: l.rstrip("\n").split("\t") for l in open(sys.argv[2] + "/truth.tsv", encoding="utf-8")}
pieces = dict(l.rstrip("\n").split("\t") for l in open(sys.argv[3] + "/pieces.tsv"))
caught = 0; first_ok = 0; E = C = 0; misses = []
for k, t in truth.items():
    ref = norm(t[1]); got = ""
    if pieces.get(k, "-") != "-":
        a = np.fromfile(sys.argv[3] + "/" + pieces[k], dtype="<f4"); s = rec.create_stream(); s.accept_waveform(16000, a); rec.decode_stream(s)
        got = norm(s.result.text)
    e = ed(got, ref); E += e; C += len(ref)
    f = got[:2] == ref[:2]; first_ok += f
    if f and e <= 0.3 * len(ref): caught += 1
    else: misses.append(f"{t[1]}({t[2]})→{got or '（没听到）'}")
n = len(truth)
print(f"staff questions caught {caught}/{n}, first syllable kept {first_ok}/{n}, CER {100 * E / C:.1f}%  [synthetic voice, local replay]")
for m in misses: print("  miss:", m)
if len(sys.argv) > 4 and caught < float(sys.argv[4]) * n: sys.exit(1)
