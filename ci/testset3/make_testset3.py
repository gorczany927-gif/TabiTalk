"""
Held-out photo test set 3 (36 images): trip scenes where a number is the point. Train boards (times,
platforms, car numbers), drugstore labels (dose, times a day), shop price tags (tax in/out), hotel and
theme-park notices (check-out time, height limit, waiting time). Written for this set only. Fonts: IPAGothic (IPA Font License, system package) and Noto Serif JP / Klee One / Zen
Kurenaido (SIL OFL 1.1, github.com/google/fonts). Each image gets photo-like damage: blur, small size,
perspective, uneven light, JPEG. Ground truth: <name>.tsv with "item" / "para" lines (paragraph text joined).
usage: python make_testset3.py <font dir> <out dir>
"""
import sys, os, random, math
import numpy as np
from PIL import Image, ImageDraw, ImageFont, ImageFilter
FD, OUT = sys.argv[1], sys.argv[2]
os.makedirs(OUT, exist_ok=True)
random.seed(20261224)
FONTS = ["/usr/share/fonts/opentype/ipafont-gothic/ipag.ttf", FD + "/NotoSerifJP%5Bwght%5D.ttf", FD + "/KleeOne-Regular.ttf", FD + "/ZenKurenaido-Regular.ttf"]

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


SCENES = {
    "train": [["のぞみ 23号 博多行", "14:33 発 22番線"], ["ひかり 507号 岡山行", "9:03 発 15番線"], ["快速 成田空港行", "10:21 発 3番線"],
              ["各駅停車 高尾行", "8:46 発 1番線"], ["特急 あずさ 15号", "12:00 発 9番線"], ["自由席は 1号車から 3号車", "グリーン車は 8号車"]],
    "drug": [["1回 2錠 1日 3回", "食後に服用"], ["1日 1回 1包", "就寝前に服用"], ["15歳以上 1回 3錠", "1日 2回まで"],
             ["7歳未満は服用しないこと", "1日 3回まで"], ["1回 10ml 1日 3回", "4時間以上あけて"], ["第2類医薬品", "24錠入り"]],
    "shop": [["おにぎり 鮭", "税込 162円"], ["緑茶 500ml", "本体 128円"], ["免税対象 5,000円以上", "パスポートをご提示ください"],
             ["2点で 10% OFF", "お一人様 3点まで"], ["賞味期限 2027.01.12", "要冷蔵 10℃以下"], ["返品 交換はできません", "セール品"]],
    "hotel": [["チェックイン 15:00", "チェックアウト 11:00"], ["朝食 6:30から 9:30", "2階 レストラン"], ["大浴場 23時まで", "タオルは 3階で"],
              ["Wi-Fi パスワード", "部屋番号 812"], ["門限 24時", "フロントは 7時から"], ["荷物預かり 18時まで", "無料"]],
    "park": [["待ち時間 45分", "身長 110cm以上"], ["次回公演 13:30", "整理券が必要です"], ["パレード 19:00から", "雨天中止"],
             ["身長 90cm未満は利用不可", "保護者同伴"], ["再入場できません", "チケットは 1日有効"], ["ファストパス 発券終了", "最終受付 20:00"]],
    "food": [["ランチ 11:30から 14:00", "ラストオーダー 13:30"], ["お通し代 300円", "税別"], ["2時間 飲み放題 1,980円", "4名様から"],
             ["そば 大盛り 150円増し", "えび天 2本"], ["本日の定食 980円", "ご飯おかわり 1回無料"], ["卵 乳 小麦を含みます", "そば粉使用"]],
}
k = 0
for scene, lines_list in SCENES.items():
    for i, lines in enumerate(lines_list):
        rows = []
        for t in lines: rows += [(t, 80, 70, "i"), ("", 0, 24, "")]
        save(damage(page("", rows, k, size=50), k), f"{scene}{i:02d}", [("item", t.replace(" ", "")) for t in lines]); k += 1
print(n, "images")
