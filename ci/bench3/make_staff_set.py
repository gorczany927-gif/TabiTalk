"""Short staff questions (1–2 s) for 对话: does the recogniser catch them, first syllable included?
Voice: sherpa-onnx Supertonic Japanese (SYNTHETIC, labelled as such). Noise made in code (café, street, station)
at 5 dB SNR, the turn starts 0.3 s after the tap and is followed by 1.5 s of noise.
usage: python make_staff_set.py <fleurs dir> <supertonic dir> <out dir>"""
import sys, os
sys.argv = [sys.argv[0], sys.argv[1], sys.argv[2], "/tmp/_unused_bench"]
src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "make_audio_bench.py")).read().split("def pick(pool, k)")[0]
OUTDIR = sys.argv_out = None
exec(src)
OUTDIR = os.environ.get("STAFF_OUT", "/home/claude/bench3/staff")
STAFF = ["店内でお召し上がりですか？", "温めますか？", "袋はご利用ですか？", "お箸おつけしますか？", "ポイントカードはお持ちですか？",
         "お会計ご一緒ですか？", "何名様ですか？", "お煙草は吸われますか？", "ご注文はお決まりですか？", "お飲み物はいかがですか？",
         "以上でよろしいですか？", "レシートはご利用ですか？", "現金でよろしいですか？", "カードは一括払いでよろしいですか？",
         "暗証番号をお願いします。", "こちらでお待ちください。", "少々お待ちください。", "お先にどうぞ。", "大盛りにしますか？",
         "辛さはどうしますか？", "ご飯はおかわりできます。", "パスポートはお持ちですか？", "免税になさいますか？", "サイズはこちらでよろしいですか？",
         "ご予約はされていますか？", "お名前をお願いします。", "チェックインですか？", "朝食は付いていますか？", "お荷物お預かりしましょうか？",
         "どちらまで行かれますか？", "切符はお持ちですか？", "乗り換えですか？", "整理券はお持ちですか？", "身長を測ります。",
         "こちらに並んでください。", "あと何名様ですか？", "保冷剤はお付けしますか？", "賞味期限は明日までです。", "返品はできません。",
         "お釣りです。", "いらっしゃいませ。", "ありがとうございました。", "またお越しください。", "大丈夫ですか？"]
os.makedirs(OUTDIR, exist_ok=True)
with open(OUTDIR + "/truth.tsv", "w", encoding="utf-8") as f:
    for i, text in enumerate(STAFF):
        v = say(text)
        noise = ["cafe", "street", "station"][i % 3]
        a = np.concatenate([np.zeros(int(.3 * SR)), v, np.zeros(int(1.5 * SR))]); n = len(a)
        a = a / (rms(v) + 1e-9) * 10 ** (-24 / 20)
        if noise == "cafe": b = babble(n, JA_D + ZH_H, 6) + at(clatter(n), -30)
        elif noise == "street": b = street(n)
        else: b = np.convolve(babble(n, JA_D + ZH_H, 10), room_ir(1.0))[:n]
        y = a + at(b, -24 - 5)
        sf.write(f"{OUTDIR}/{i:03d}.wav", np.clip(y, -1, 1).astype(np.float32), SR, subtype="PCM_16")
        f.write(f"{i:03d}\t{text}\t{noise}\t{len(v) / SR:.2f}\n")
print(len(STAFF), "staff questions")
