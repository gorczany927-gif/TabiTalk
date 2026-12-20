"""
Held-out photo test set 2 (60 images) for the slices the user asked for: paragraphs broken into short lines,
rare kanji (鯵 鰊 鰺 鱚 鱧 鰆 鰤 鰻 𩸽), mixed hiragana/katakana, all-katakana words (incl. ヱビス), and menu items
with prices that must stay separate. Text written for this set only (not taken from the dictionary or the
first test set). Fonts: IPAGothic (IPA Font License, system package) and Noto Serif JP / Klee One / Zen
Kurenaido (SIL OFL 1.1, github.com/google/fonts). Each image gets photo-like damage: blur, small size,
perspective, uneven light, JPEG. Ground truth: <name>.tsv with "item" / "para" lines (paragraph text joined).
usage: python make_testset2.py <font dir> <out dir>
"""
import sys, os, random, math
import numpy as np
from PIL import Image, ImageDraw, ImageFont, ImageFilter
FD, OUT = sys.argv[1], sys.argv[2]
os.makedirs(OUT, exist_ok=True)
random.seed(20261220)
FONTS = ["/usr/share/fonts/opentype/ipafont-gothic/ipag.ttf", FD + "/NotoSerifJP%5Bwght%5D.ttf", FD + "/KleeOne-Regular.ttf", FD + "/ZenKurenaido-Regular.ttf"]

PARAS = [
    ["ご利用の際は", "こちらで", "お待ちください"],
    ["お会計の際は", "レジにて", "お申し付けください"],
    ["店内での", "お食事は", "九十分制となっております"],
    ["ペットを連れての", "ご入店は", "ご遠慮ください"],
    ["混雑時は", "相席を", "お願いする場合がございます"],
    ["食券を", "お買い求めの上", "席でお待ちください"],
    ["お手洗いは", "二階に", "ございます"],
    ["小さなお子様は", "保護者の方と", "ご一緒にお入りください"],
    ["ラストオーダーは", "閉店の", "三十分前です"],
    ["アレルギーのある方は", "スタッフに", "お申し出ください"],
    ["荷物は", "足元の", "カゴをご利用ください"],
    ["整理券を", "お取りになって", "順番をお待ちください"],
]
RARE = ["真鯵の塩焼き", "鰊そば", "鰺フライ定食", "鱚の天ぷら", "鱧の湯引き", "鰆の西京焼き", "鰤大根", "鰻重 上",
        "𩸽の開き", "鮟肝ポン酢", "鱈ちり鍋", "鮪の漬け丼", "鰹のたたき", "鰯の梅煮", "鯖の棒寿司", "鮎の塩焼き",
        "蛸の唐揚げ", "海鞘の酢の物", "蛤の酒蒸し", "鰈の煮付け"]
MIXED = ["きのこクリームパスタ", "ふわとろオムライス", "しらすピザ", "ほうれん草のバターソテー", "たまごサンド",
         "いちごパフェ", "わらび餅ドリンク", "ごぼうチップス", "なすの揚げびたし", "とろろ昆布おにぎり",
         "からあげクン", "まぐろユッケ", "えびマヨ", "ちくわの磯辺揚げ", "おでんセット"]
KATA = ["アイスコーヒー", "ヱビスビール", "ドリンクバー", "シーザーサラダ", "ペペロンチーノ", "ソフトクリーム",
        "ジンジャーエール", "カフェラテ", "ハイボール", "モッツァレラチーズ", "ミックスジュース", "ロコモコ",
        "ツナマヨ", "ソーセージ", "シューアイス", "メロンソーダ", "ヱビス", "ショートケーキ", "ポテトフライ", "クリームソーダ"]
PRICED = [("ラーメン", "850円"), ("カレー", "900円"), ("チャーハン", "780円"), ("ギョーザ", "380円"), ("唐揚げ", "550円"),
          ("天丼", "1,050円"), ("親子丼", "880円"), ("味噌汁", "150円"), ("ビール", "600円"), ("烏龍茶", "300円")]

def damage(im, k):
    w, h = im.size
    # perspective: a slight tilt
    if k % 3 == 1:
        dx, dy = w * 0.06, h * 0.05
        coeffs = find_coeffs([(0, 0), (w, 0), (w, h), (0, h)], [(dx, 0), (w - dx * 0.4, dy), (w, h - dy * 0.3), (0, h)])
        im = im.transform((w, h), Image.PERSPECTIVE, coeffs, Image.BICUBIC, fillcolor=(235, 230, 220))
    # uneven light
    a = np.asarray(im).astype(np.float32)
    yy, xx = np.mgrid[0:h, 0:w]
    light = 0.75 + 0.25 * np.cos((xx / w - 0.3 * (k % 4)) * math.pi) * np.cos((yy / h) * math.pi / 2)
    a = np.clip(a * light[..., None], 0, 255)
    im = Image.fromarray(a.astype(np.uint8))
    # blur and shrink (distance)
    im = im.filter(ImageFilter.GaussianBlur([0.6, 1.0, 1.4, 1.8][k % 4]))
    scale = [1.0, 0.75, 0.6, 0.5][(k // 2) % 4]
    im = im.resize((max(1, int(w * scale)), max(1, int(h * scale))), Image.BILINEAR)
    a = np.asarray(im).astype(np.float32) + np.random.default_rng(k).normal(0, 6, (im.size[1], im.size[0], 3))
    return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8))

def find_coeffs(pa, pb):
    m = []
    for p1, p2 in zip(pa, pb):
        m.append([p1[0], p1[1], 1, 0, 0, 0, -p2[0] * p1[0], -p2[0] * p1[1]])
        m.append([0, 0, 0, p1[0], p1[1], 1, -p2[1] * p1[0], -p2[1] * p1[1]])
    A = np.matrix(m, dtype=float); B = np.array(pb).reshape(8)
    return np.array(np.dot(np.linalg.inv(A.T * A) * A.T, B)).reshape(8)

def page(name, rows, k, centred=False, size=44):
    font = ImageFont.truetype(FONTS[k % len(FONTS)], size)
    W = 1200; H = 120 + sum(r[2] for r in rows)
    im = Image.new("RGB", (W, H), random.choice([(250, 246, 236), (238, 238, 232), (252, 250, 244)]))
    d = ImageDraw.Draw(im)
    y = 60; truth = []
    for text, x, step, kind in [(r[0], r[1], r[2], r[3]) for r in rows]:
        if text:
            tw = font.getlength(text)
            xx = (W - tw) / 2 if centred else x
            d.text((xx, y), text, font=font, fill=(25, 20, 20))
        y += step
    return im

n = 0
def save(im, name, truth):
    global n
    im.save(f"{OUT}/{name}.jpg", quality=random.choice([70, 80, 88]))
    with open(f"{OUT}/{name}.tsv", "w", encoding="utf-8") as f:
        for kind, t in truth: f.write(f"{kind}\t{t}\n")
    n += 1

k = 0
for i, p in enumerate(PARAS):                       # 12 notices, short lines, centred like signs
    im = page("", [(l, 0, 58, "p") for l in p], k, centred=True)
    save(damage(im, k), f"p{i:02d}_notice", [("para", "".join(p))]); k += 1
for i in range(0, len(RARE), 2):                    # 10 rare-kanji menus, 2 items + price each
    a, b = RARE[i], RARE[i + 1]
    rows = [(a, 80, 64, "i"), ("", 0, 30, ""), (b, 80, 64, "i")]
    im = page("", rows, k, size=48)
    save(damage(im, k), f"r{i // 2:02d}_rare", [("item", a), ("item", b)]); k += 1
for i in range(0, 15, 3):                           # 5 mixed-kana menus, 3 items
    items = MIXED[i:i + 3]
    rows = []
    for t in items: rows += [(t, 80, 64, "i"), ("", 0, 26, "")]
    save(damage(page("", rows, k), k), f"m{i // 3:02d}_mixed", [("item", t) for t in items]); k += 1
for i in range(0, 20, 2):                           # 10 all-katakana labels, 2 items
    items = KATA[i:i + 2]
    rows = []
    for t in items: rows += [(t, 80, 64, "i"), ("", 0, 26, "")]
    save(damage(page("", rows, k, size=50), k), f"k{i // 2:02d}_katakana", [("item", t) for t in items]); k += 1
for i in range(0, 10, 2):                           # 5 price lists: two items must stay apart
    (a, pa), (b, pb) = PRICED[i], PRICED[i + 1]
    rows = [(a + "　" + pa, 80, 60, "i"), (b + "　" + pb, 80, 60, "i")]
    save(damage(page("", rows, k), k), f"x{i // 2:02d}_priced", [("item", a + pa), ("item", b + pb)]); k += 1
# mixed pages: a heading, a notice paragraph and items together (18)
for j in range(18):
    p = PARAS[j % len(PARAS)]
    items = [RARE[(j * 3) % len(RARE)], KATA[(j * 5) % len(KATA)], MIXED[(j * 7) % len(MIXED)]]
    rows = [(t, 80, 70, "i") for t in items] + [("", 0, 40, "")] + [(l, 80, 56, "p") for l in p]
    save(damage(page("", rows, k), k), f"z{j:02d}_mixed_page", [("item", t) for t in items] + [("para", "".join(p))]); k += 1
print(n, "images")
