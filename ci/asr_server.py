"""Speech recognition for PauseSim: one line "ja|zh <tab> file of 32-bit floats at 16 kHz" in, one line of text out.
usage: asr_server.py <dir with asr-ja/ and asr-zh/>"""
import sys, numpy as np, sherpa_onnx as so
d = sys.argv[1]; J = d + "/asr-ja/"; Z = d + "/asr-zh/"
r = {"ja": so.OfflineRecognizer.from_transducer(encoder=J + "encoder-epoch-99-avg-1.int8.onnx", decoder=J + "decoder-epoch-99-avg-1.int8.onnx", joiner=J + "joiner-epoch-99-avg-1.int8.onnx", tokens=J + "tokens.txt", num_threads=2),
     "zh": so.OfflineRecognizer.from_sense_voice(model=Z + "model.int8.onnx", tokens=Z + "tokens.txt", language="zh", use_itn=True, num_threads=2)}
print("ready", flush=True)
for l in sys.stdin:
    k, f = l.rstrip("\n").split("\t"); s = r[k].create_stream(); s.accept_waveform(16000, np.fromfile(f, "<f4")); r[k].decode_stream(s); print(s.result.text.strip().replace("\n", " "), flush=True)
