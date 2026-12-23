"""Conversation bench (local replay): each turn decoded alone, like one tap-to-speak turn.
ja → ReazonSpeech, zh → SenseVoice 2024-07-17 (the app's models). Prints CER per condition.
usage: python score_conv.py <bench3 dir> <reazonspeech dir> <sensevoice dir> [trim]"""
import sys, glob, os, re, numpy as np, soundfile as sf, sherpa_onnx
B, RZ, SV = sys.argv[1], sys.argv[2] + "/", sys.argv[3] + "/"
ja = sherpa_onnx.OfflineRecognizer.from_transducer(encoder=RZ + "encoder-epoch-99-avg-1.int8.onnx", decoder=RZ + "decoder-epoch-99-avg-1.int8.onnx",
                                                   joiner=RZ + "joiner-epoch-99-avg-1.int8.onnx", tokens=RZ + "tokens.txt", num_threads=4)
zh = sherpa_onnx.OfflineRecognizer.from_sense_voice(model=SV + "model.int8.onnx", tokens=SV + "tokens.txt", language="zh", use_itn=True, num_threads=4)
def norm(s): return re.sub(r"[\s、。，,.!?！？「」『』・\-（）()]", "", s)
def ed(a, b):
    p = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        c = [i]
        for j, y in enumerate(b, 1): c.append(min(p[j] + 1, c[j - 1] + 1, p[j - 1] + (x != y)))
        p = c
    return p[-1]
pre = None
if len(sys.argv) > 4: exec(open(sys.argv[4]).read())   # optional: defines pre(audio, lang) -> audio
tot = {}
for d in sorted(glob.glob(B + "/conv/*")):
    name = os.path.basename(d); lang = name.split("_")[0]; rec = ja if lang == "ja" else zh
    E = C = 0
    for l in open(d + "/truth.tsv", encoding="utf-8"):
        i, t = l.rstrip("\n").split("\t")
        a, _ = sf.read(f"{d}/{i}.wav", dtype="float32")
        if pre: a = pre(a, lang)
        s = rec.create_stream(); s.accept_waveform(16000, a); rec.decode_stream(s)
        E += ed(norm(s.result.text), norm(t)); C += len(norm(t))
    tot.setdefault(lang, [0, 0]); tot[lang][0] += E; tot[lang][1] += C
    print(f"{name:18s} CER {100 * E / C:5.1f}%")
for k, (E, C) in tot.items(): print(f"{k} ALL CER {100 * E / C:5.1f}%")
