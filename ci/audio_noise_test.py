"""Noisy-audio test: Supertonic Japanese speech + babble/echo/hum -> Silero VAD segmentation (same rules
as the app's VadSegmenter) -> Whisper-small int8 (sherpa-onnx export) -> character accuracy."""
import sys, numpy as np, sherpa_onnx, difflib, time
# usage: python3 audio_noise_test.py <supertonic dir>/ <sherpa-onnx-whisper-small dir>/ <silero_vad.onnx> [--listen]
# models: github.com/k2-fsa/sherpa-onnx/releases (tts-models: supertonic int8; asr-models: whisper-small, silero_vad)
ST, WH, VAD = sys.argv[1], sys.argv[2], sys.argv[3]
SR=16000
tts=sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(supertonic=sherpa_onnx.OfflineTtsSupertonicModelConfig(
  duration_predictor=ST+"duration_predictor.int8.onnx",text_encoder=ST+"text_encoder.int8.onnx",vector_estimator=ST+"vector_estimator.int8.onnx",
  vocoder=ST+"vocoder.int8.onnx",tts_json=ST+"tts.json",unicode_indexer=ST+"unicode_indexer.bin",voice_style=ST+"voice.bin"),num_threads=4,provider="cpu")))
nspk=tts.num_speakers
def say(text, sid=0, speed=1.0):
    gc=sherpa_onnx.GenerationConfig(); gc.sid=sid%max(1,nspk); gc.speed=speed; gc.num_steps=5; gc.extra={"lang":"ja"}
    a=tts.generate(text, gc); x=np.array(a.samples,dtype=np.float32)
    n=int(len(x)*SR/a.sample_rate); return np.interp(np.linspace(0,len(x)-1,n),np.arange(len(x)),x).astype(np.float32)
rec=sherpa_onnx.OfflineRecognizer.from_whisper(encoder=WH+"small-encoder.int8.onnx",decoder=WH+"small-decoder.int8.onnx",tokens=WH+"small-tokens.txt",language="ja",task="transcribe",num_threads=4)
def asr(x):
    s=rec.create_stream(); s.accept_waveform(SR,x); rec.decode_stream(s); return s.result.text.strip()
def norm(s): return "".join(c for c in s if c.isalnum())
def acc(exp,got):
    e,g=norm(exp),norm(got)
    if not e: return 0
    m=sum(b.size for b in difflib.SequenceMatcher(None,e,g).get_matching_blocks())
    return 2*m/(len(e)+len(g)) if g else 0
rng=np.random.default_rng(5)
def rms(x): return float(np.sqrt(np.mean(x*x))+1e-9)
def reverb(x,wet):
    y=x.copy()
    for k,d in enumerate([23,41,67,97,131,173,229,293,367,449]):
        d=d*SR//1000; y[d:]+=wet*(0.72**k)*x[:-d]
    return y
def hum(n):
    w=rng.standard_normal(n); b=np.zeros(n); acc_=0
    for i in range(n): acc_=0.97*acc_+0.03*w[i]; b[i]=acc_
    return (b+0.15*rng.standard_normal(n)).astype(np.float32)
BABBLE_TXT=["いらっしゃいませ、何名様ですか。こちらのお席へどうぞ。","次の電車は快速、東京行きです。黄色い線の内側までお下がりください。",
 "今日はすごく寒いね、温かいものでも食べに行こうか。","ポイントカードはお持ちですか？袋はご利用になりますか？","えー、それ本当？昨日の話と全然違うじゃん。"]
babble=[say(t,sid=i+1,speed=1.1) for i,t in enumerate(BABBLE_TXT)]
def noise_bed(n, talkers):
    z=np.zeros(n,np.float32)
    for t in babble[:talkers]:
        off=rng.integers(len(t)); z+=(0.6+0.4*rng.random())*np.resize(np.roll(t,-off),n)
    h=hum(n); z+=0.35*rms(z)/rms(h)*h if talkers else h
    return z
def mix(speech, snr, echo, talkers, pad=SR//2):
    n=len(speech)+2*pad; clean=np.zeros(n,np.float32); clean[pad:pad+len(speech)]=speech
    if echo: clean=reverb(clean,echo)
    z=noise_bed(n,talkers); y=clean+z*rms(speech)/(rms(z)*10**(snr/20))
    p=np.abs(y).max(); return (y*0.98/p if p>0.98 else y).astype(np.float32)
SENT=["すみません、駅はどこですか。","お会計をお願いします。","このバスは空港に行きますか。","トイレはどこですか。","これはいくらですか。",
      "醤油ラーメンを一つください。","チェックインは何時からですか。","クレジットカードは使えますか。"]
speech=[say(s,sid=0) for s in SENT]
CONDS=[("安静",None,0,0),("餐厅人声 15dB",15,0,3),("餐厅人声 10dB",10,0,3),("多人说话 5dB",5,0,5),("车站回声+人声 5dB",5,0.5,4),("车站回声+人声 0dB",0,0.5,5)]
print("== 单句识别（Whisper-small int8，和应用同一个模型大小）")
for name,snr,echo,tk in ([] if "--listen" in sys.argv else CONDS):
    a=[]
    for s,x in zip(SENT,speech):
        y=x if snr is None else mix(x,snr,echo,tk)
        a.append(acc(s,asr(y)))
    print(f"{name:16s} 平均准确度 {np.mean(a)*100:5.1f}%  最差 {min(a)*100:5.1f}%  ≥60%的句子 {sum(v>=0.6 for v in a)}/{len(a)}")
    if snr is not None and snr<=5: print("   例：", SENT[0], "→", asr(mix(speech[0],snr,echo,tk)))
# listen mode: 5 sentences with 1.2 s gaps over continuous babble; Silero VAD + app's segment rules
vad_cfg=sherpa_onnx.VadModelConfig(); vad_cfg.silero_vad.model=VAD; vad_cfg.silero_vad.threshold=0.5; vad_cfg.sample_rate=SR
sil=sherpa_onnx.VoiceActivityDetector(vad_cfg, buffer_size_in_seconds=60)
def speech_prob_frames(x):
    # per 512-sample frame speech flag, using silero via sherpa (window 512)
    flags=[]; sil.reset()
    for i in range(0,len(x)-511,512):
        sil.accept_waveform(x[i:i+512]); flags.append(sil.is_speech_detected())
    return flags
def gate(x, flags, k=2.0, win_s=4.0, pct=20):
    """speech only when the frame is clearly louder than the recent background (20th percentile of the last 4 s)"""
    r=[rms(x[i*512:(i+1)*512]) for i in range(len(flags))]; out=[]; hist=[]
    W=int(win_s*SR/512)
    for i,fl in enumerate(flags):
        hist.append(r[i]); hist=hist[-W:]
        floor=np.percentile(hist,pct) if len(hist)>=8 else 0
        out.append(fl and r[i]>k*floor)
    return out
def segment(x, flags, pre=300,end=600,mx=7000,minsp=250):
    f=lambda ms:max(1,round(ms*SR/1000/512)); out=[]; inS=False; cur=[]; pr=[]; sp=0; si=0
    for k,fl in enumerate(flags):
        fr=x[k*512:(k+1)*512]
        if not inS:
            pr.append(fr); pr=pr[-f(pre):]
            if fl: inS=True; cur=list(pr); pr=[]; sp=1; si=0
            continue
        cur.append(fr)
        if fl: sp+=1; si=0
        else: si+=1
        if si>=f(end) or len(cur)>=f(mx):
            if sp>=f(minsp): out.append(np.concatenate(cur))
            inS=False; cur=[]; sp=0; si=0
    return out
print("== 收听模式（5 句话连续播放，句间停 1.2 秒，背景一直有声音）")
order=[0,2,5,6,7]
for name,snr,echo,tk in [("安静",60,0,0)]+CONDS[2:]:
    gap=np.zeros(int(SR*1.2),np.float32); parts=[]
    for i in order: parts+= [speech[i],gap]
    clean=np.concatenate([gap]+parts)
    if echo: clean=reverb(clean,echo)
    z=noise_bed(len(clean),tk); sp_rms=rms(np.concatenate([speech[i] for i in order]))
    y=clean+z*sp_rms/(rms(z)*10**(snr/20)); y=(y*0.98/max(0.98,np.abs(y).max())).astype(np.float32)
    fl=speech_prob_frames(y)
    for label,flags in (("只用VAD",fl),("VAD+音量",gate(y,fl))):
      segs=segment(y,flags)
      txt="".join(asr(s) for s in segs); exp="".join(SENT[i] for i in order)
      print(f"{label} {name:16s} 切出 {len(segs)} 段（应为 5），最长 {max(len(s) for s in segs)/SR if segs else 0:.1f} 秒，整体准确度 {acc(exp,txt)*100:.1f}%")
