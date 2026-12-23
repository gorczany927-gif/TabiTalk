"""收听 language check (LanguageCheck.java + SenseVoice second opinion), local replay.
1. Japanese: 540 FLEURS turns in café/street/station noise. How many get flagged, does SenseVoice call any of
   them not Japanese (that would hide real Japanese), and does taking its longer reading help or hurt (CER)?
2. English: 12 announcements (Supertonic, synthetic) clean and in station noise at 5 dB. How many are labelled
   English and translated rather than read as Japanese?
usage: python score_langcheck.py <reazon> <sensevoice> <silero_vad.onnx> <bench3 dir> <supertonic dir>"""
import sys, os, re, glob, numpy as np, soundfile as sf, sherpa_onnx
RZ, SV, VAD, B, ST = [a.rstrip("/") + "/" if i < 2 else a for i, a in enumerate(sys.argv[1:6])]
rz = sherpa_onnx.OfflineRecognizer.from_transducer(encoder=RZ + "encoder-epoch-99-avg-1.int8.onnx", decoder=RZ + "decoder-epoch-99-avg-1.int8.onnx",
                                                   joiner=RZ + "joiner-epoch-99-avg-1.int8.onnx", tokens=RZ + "tokens.txt", num_threads=4)
sv = sherpa_onnx.OfflineRecognizer.from_sense_voice(model=SV + "model.int8.onnx", tokens=SV + "tokens.txt", language="auto", use_itn=True, num_threads=4)
def speech_seconds(a):
    c = sherpa_onnx.VadModelConfig(); c.silero_vad.model = VAD; c.silero_vad.min_silence_duration = 0.25; c.sample_rate = 16000
    v = sherpa_onnx.VoiceActivityDetector(c, buffer_size_in_seconds=60)
    for i in range(0, len(a) - 512, 512): v.accept_waveform(a[i:i + 512])
    v.flush(); n = 0
    while not v.empty(): n += len(v.front.samples); v.pop()
    return n / 16000
def run(r, a):
    s = r.create_stream(); s.accept_waveform(16000, a); r.decode_stream(s); return s.result
def length(t): return sum(1 for ch in t if ch.isalnum())
def latin(t): return sum(1 for ch in t if ("A" <= ch <= "Z") or ("a" <= ch <= "z"))
def kata(t): return sum(1 for ch in t if "\u30a0" <= ch <= "\u30ff")
def suspicious(t, sec): return latin(t) >= 3 or (length(t) >= 8 and kata(t) * 10 >= length(t) * 9) or (sec >= 1.2 and length(t) / sec < 2.0)
def foreign(t, sec):
    if latin(t) >= 3 and latin(t) * 2 >= length(t): return True
    if length(t) <= 2 and sec >= 1.5: return True
    return sec >= 1.8 and length(t) / sec < 1.25
def norm(s): return re.sub(r"[\s、。，,.!?！？「」『』・\-（）()]", "", s)
def ed(a, b):
    p = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        c = [i]
        for j, y in enumerate(b, 1): c.append(min(p[j] + 1, c[j - 1] + 1, p[j - 1] + (x != y)))
        p = c
    return p[-1]
# 1. Japanese
flag = other = took = labelled_wo = 0; e0 = e1 = C = 0; n = 0; hidden = []
for d in sorted(glob.glob(B + "/conv/ja_*")):
    truth = {l.split("\t")[0]: l.rstrip("\n").split("\t")[1] for l in open(d + "/truth.tsv", encoding="utf-8")}
    for k, ref in truth.items():
        a, _ = sf.read(f"{d}/{k}.wav", dtype="float32"); n += 1
        t = run(rz, a).text; sec = speech_seconds(a); out = t
        if foreign(t, sec): labelled_wo += 1
        if suspicious(t, sec):
            flag += 1; r = run(sv, a); lang = r.lang.strip("<|>")
            if lang == "ja":
                if length(r.text) >= length(t) + 4: out = r.text; took += 1
            elif lang == "en": other += 1; hidden.append(f"{os.path.basename(d)}/{k} {lang}: {r.text[:30]}")
        R = norm(ref); e0 += ed(norm(t), R); e1 += ed(norm(out), R); C += len(R)
print(f"Japanese turns {n}: flagged {flag}, SenseVoice said not Japanese {other}, took longer reading {took}, labelled not-Japanese without SenseVoice {labelled_wo}, CER {100*e0/C:.2f}% -> {100*e1/C:.2f}%")
for h in hidden[:8]: print("   not-Japanese call:", h)
if len(sys.argv) > 6 and sys.argv[6] == "ja": sys.exit(0)
# 2. English
cfg = sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(supertonic=sherpa_onnx.OfflineTtsSupertonicModelConfig(
    duration_predictor=ST + "/duration_predictor.int8.onnx", text_encoder=ST + "/text_encoder.int8.onnx", vector_estimator=ST + "/vector_estimator.int8.onnx",
    vocoder=ST + "/vocoder.int8.onnx", tts_json=ST + "/tts.json", unicode_indexer=ST + "/unicode_indexer.bin", voice_style=ST + "/voice.bin"), num_threads=4))
tts = sherpa_onnx.OfflineTts(cfg)
import scipy.signal as ss
EN = ["The next station is Shinjuku. Please change here for the Chuo line.", "Please stand behind the yellow line.", "This train is bound for Tokyo.",
      "The doors on the left side will open.", "Thank you for using the Yamanote line.", "Please do not leave your belongings unattended.",
      "This is a rapid service train for Narita Airport.", "The next stop is Ueno. The doors on the right side will open.",
      "Please refrain from talking on your mobile phone.", "We will soon make a brief stop at Kyoto.", "The last train has departed.", "Please mind the gap."]
rng = np.random.default_rng(7)
for cond in ("clean", "station_5"):
    lab = trans = foreign_only = 0
    for t in EN:
        g = sherpa_onnx.GenerationConfig(); g.sid = 0; g.num_steps = 8; g.speed = 1.0; g.extra = {"lang": "en"}
        au = tts.generate(t, g); y = ss.resample_poly(np.array(au.samples, dtype=np.float32), 16000, au.sample_rate).astype(np.float32)
        y = np.concatenate([np.zeros(4800, np.float32), y, np.zeros(8000, np.float32)])
        if cond != "clean":
            noise = sf.read(sorted(glob.glob(B + "/conv/ja_station_0/*.wav"))[0], dtype="float32")[0]
            noise = np.resize(noise, len(y)); y = y / (np.sqrt(np.mean(y**2)) + 1e-9) * 0.06; y = y + noise / (np.sqrt(np.mean(noise**2)) + 1e-9) * 0.06 * 10 ** (-5 / 20)
        jt = run(rz, y).text; sec = speech_seconds(y)
        svl = ""
        if suspicious(jt, sec):
            r = run(sv, y); svl = r.lang.strip("<|>") + " " + r.text[:40]
            if r.lang.strip("<|>") == "en": lab += 1; trans += 1
        if foreign(jt, sec): foreign_only += 1
        print(f"   {cond}: RZ={jt!r} sec={sec:.1f} SV={svl}")
    print(f"English {cond}: labelled and translated with SenseVoice {trans}/{len(EN)}; labelled without it {foreign_only}/{len(EN)}")
