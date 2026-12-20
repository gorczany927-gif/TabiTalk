"""
Builds the hard OCR test set used by ci/OcrEval.java: realistic, messy menus and signs
(tight multi-column menus, dotted leaders, handwritten chalkboards, vertical wooden menus,
angled photos with shadow and blur, dim light, ticket-machine grids, multilingual station signs,
a wrapped notice paragraph). Each image comes with a .tsv of what a reader must get:
  item<TAB>text        one menu item / label that must be read and must stay its own block
  para<TAB>text        a paragraph that must come out as ONE block (wrapped lines joined)
Run: python3 make_testset.py <fonts_dir> <out_dir>
Fonts (SIL OFL, from github.com/google/fonts): YuseiMagic, ZenKurenaido, KleeOne, NotoSerifJP, DotGothic16;
plus IPAGothic from the system.
"""
import sys, os, random, math
from PIL import Image, ImageDraw, ImageFont, ImageFilter, ImageEnhance

FONTS, OUT = sys.argv[1], sys.argv[2]
os.makedirs(OUT, exist_ok=True)
GOTHIC = "/usr/share/fonts/opentype/ipafont-gothic/ipag.ttf"
def font(name, size):
    path = GOTHIC if name == "gothic" else os.path.join(FONTS, name)
    return ImageFont.truetype(path, size)
YUSEI, KURE, KLEE, SERIF, DOT = "YuseiMagic-Regular.ttf", "ZenKurenaido-Regular.ttf", "KleeOne-Regular.ttf", "NotoSerifJP%5Bwght%5D.ttf", "DotGothic16-Regular.ttf"

def save(name, img, truth, quality=None):
    if quality: img.convert("RGB").save(os.path.join(OUT, name + ".jpg"), quality=quality)
    else: img.convert("RGB").save(os.path.join(OUT, name + ".png"))
    with open(os.path.join(OUT, name + ".tsv"), "w", encoding="utf-8") as f:
        for kind, text in truth: f.write(f"{kind}\t{text}\n")

def noise(img, amount, seed):
    rnd = random.Random(seed); px = img.load(); w, h = img.size
    for _ in range(int(w * h * 0.02)):
        x, y = rnd.randrange(w), rnd.randrange(h); c = px[x, y]; n = rnd.randint(-amount, amount)
        px[x, y] = tuple(max(0, min(255, v + n)) for v in c)
    return img

def perspective(img, tilt, seed):
    """Photo of paper taken at an angle: keystone + slight rotation, background around it."""
    w, h = img.size; d = tilt
    # the whole sheet lands inside a keystoned quad (nothing is cut off), like a photo taken from one side
    inset = [(d * w, d * h * 0.8), (w - d * w * 0.4, d * h * 0.2), (w - d * w * 0.1, h - d * h * 0.1), (d * w * 0.5, h - d * h * 0.9)]
    coeffs = find_coeffs(inset, [(0, 0), (w, 0), (w, h), (0, h)])
    out = img.transform((w, h), Image.PERSPECTIVE, coeffs, Image.BICUBIC, fillcolor=(70, 60, 50))
    return out

def find_coeffs(pa, pb):
    import numpy as np
    m = []
    for p1, p2 in zip(pa, pb):
        m.append([p1[0], p1[1], 1, 0, 0, 0, -p2[0] * p1[0], -p2[0] * p1[1]])
        m.append([0, 0, 0, p1[0], p1[1], 1, -p2[1] * p1[0], -p2[1] * p1[1]])
    A = np.array(m, dtype=float); B = np.array(pb, dtype=float).reshape(8)
    res = np.linalg.solve(A, B)
    return list(res)

def shadow(img, strength=0.55):
    w, h = img.size
    mask = Image.new("L", (w, h), 0); d = ImageDraw.Draw(mask)
    d.polygon([(0, 0), (int(w * 0.55), 0), (int(w * 0.2), h), (0, h)], fill=int(255 * strength))
    mask = mask.filter(ImageFilter.GaussianBlur(60))
    dark = ImageEnhance.Brightness(img).enhance(0.45)
    return Image.composite(dark, img, mask)

ITEMS_L = [("唐揚げ定食", "980円"), ("生姜焼き定食", "950円"), ("鯖の味噌煮定食", "1,050円"), ("とんかつ定食", "1,100円"),
           ("刺身定食", "1,380円"), ("かけうどん", "550円"), ("きつねうどん", "650円"), ("天ぷらそば", "880円"), ("ざるそば", "780円")]
ITEMS_R = [("枝豆", "380円"), ("冷奴", "350円"), ("だし巻き玉子", "480円"), ("焼き鳥", "600円"), ("ポテトフライ", "450円"),
           ("生ビール", "580円"), ("ウーロン茶", "300円"), ("日本酒", "650円"), ("ハイボール", "500円")]

def menu_two_columns(name, fnt, size, spacing, bg, fg, post):
    W, H = 1200, 160 + spacing * 10 + 120
    img = Image.new("RGB", (W, H), bg); d = ImageDraw.Draw(img)
    d.text((440, 40), "お品書き", font=font(fnt, 60), fill=fg)
    f = font(fnt, size)
    truth = [("item", "お品書き")]
    for col, (x, items) in enumerate([(60, ITEMS_L), (640, ITEMS_R)]):
        y = 150
        for n, p in items:
            d.text((x, y), n, font=f, fill=fg); d.text((x + 390, y), p, font=f, fill=fg)
            truth.append(("item", n)); y += spacing
    img = post(img)
    save(name, img, truth, quality=80)

# 1. dense printed two-column menu (the case that failed on the phone)
menu_two_columns("01_dense_two_columns", "gothic", 34, 50, (246, 240, 226), (25, 20, 15),
                 lambda im: noise(im.rotate(2, resample=Image.BICUBIC, fillcolor=(120, 110, 100)).filter(ImageFilter.GaussianBlur(0.8)), 20, 1))
# 2. same menu photographed at an angle, shadow over one side, soft focus, strong JPEG
menu_two_columns("02_angled_shadow", "gothic", 36, 54, (250, 246, 236), (20, 20, 20),
                 lambda im: noise(shadow(perspective(im, 0.10, 2)).filter(ImageFilter.GaussianBlur(1.3)), 25, 2))
# 3. serif menu in dim light
menu_two_columns("03_serif_dim", SERIF, 34, 52, (235, 228, 210), (40, 30, 20),
                 lambda im: noise(ImageEnhance.Brightness(im).enhance(0.38).filter(ImageFilter.GaussianBlur(1.0)), 18, 3))

# 4. dotted leaders: name……price on one line
img = Image.new("RGB", (900, 760), (252, 250, 245)); d = ImageDraw.Draw(img); f = font(KLEE, 36)
truth = []
for i, (n, p) in enumerate(ITEMS_L[:8]):
    y = 60 + i * 80
    d.text((60, y), n, font=f, fill=(20, 20, 20))
    w = d.textlength(n, font=f); dots = "・" * int((600 - w) / 20)
    d.text((70 + w, y), dots, font=f, fill=(120, 120, 120)); d.text((700, y), p, font=f, fill=(20, 20, 20))
    truth.append(("item", n))
save("04_dotted_leaders", noise(img.filter(ImageFilter.GaussianBlur(0.6)), 15, 4), truth, quality=85)

# 5. handwritten chalkboard, two columns, chalk smudges
img = Image.new("RGB", (1100, 900), (32, 52, 40)); d = ImageDraw.Draw(img)
rnd = random.Random(5)
for _ in range(400):
    x, y = rnd.randrange(1100), rnd.randrange(900)
    d.ellipse([x, y, x + rnd.randint(4, 40), y + rnd.randint(2, 12)], fill=(60, 80, 66))
d.text((330, 40), "本日のおすすめ", font=font(YUSEI, 64), fill=(250, 245, 230))
truth = [("item", "本日のおすすめ")]
board = [("鮪の刺身", "880円"), ("ぶり大根", "680円"), ("牡蠣フライ", "780円"), ("ポテトサラダ", "450円"),
         ("焼きおにぎり", "380円"), ("あさりの酒蒸し", "720円"), ("揚げ出し豆腐", "520円"), ("鶏の唐揚げ", "650円")]
for i, (n, p) in enumerate(board):
    x = 60 if i < 4 else 580; y = 170 + (i % 4) * 160
    d.text((x, y), n, font=font(KURE if i % 2 else YUSEI, 46), fill=(245, 240, 225))
    d.text((x + 30, y + 64), p, font=font(YUSEI, 40), fill=(250, 220, 120))
    truth.append(("item", n))
save("05_chalkboard_handwritten", noise(img.filter(ImageFilter.GaussianBlur(0.9)), 20, 5), truth, quality=80)

# 6. vertical wooden menu boards: one dish per column, read right to left, tight columns
img = Image.new("RGB", (1100, 820), (196, 160, 112)); d = ImageDraw.Draw(img)
for x in range(0, 1100, 7): d.line([(x, 0), (x + rnd.randint(-20, 20), 820)], fill=(186 + rnd.randint(-12, 12), 150, 104))
dishes = ["まぐろ", "はまち", "たこ酢", "しめ鯖", "いか刺し", "穴子天", "茶碗蒸し", "赤だし", "冷奴", "枝豆", "焼き茄子", "だし巻き"]
f = font(SERIF, 52); truth = []
x = 1020
for dish in dishes:
    y = 40
    for ch in dish:
        d.text((x, y), ch, font=f, fill=(25, 15, 8)); y += 60
    truth.append(("item", dish)); x -= 85
save("06_vertical_wood_boards", noise(img.filter(ImageFilter.GaussianBlur(0.7)), 18, 6), truth, quality=80)

# 7. ticket machine (食券機): grid of short labels on coloured buttons
img = Image.new("RGB", (1000, 640), (210, 210, 215)); d = ImageDraw.Draw(img)
labels = ["醤油ラーメン", "味噌ラーメン", "塩ラーメン", "つけ麺", "チャーシュー麺", "餃子", "ライス", "替え玉", "瓶ビール", "大盛り", "味玉", "のり"]
cols = [(255, 214, 102), (255, 170, 160), (170, 210, 255), (200, 240, 190)]
truth = []
for i, lab in enumerate(labels):
    x = 30 + (i % 4) * 240; y = 40 + (i // 4) * 195
    d.rounded_rectangle([x, y, x + 220, y + 170], 14, fill=cols[i % 4], outline=(90, 90, 90), width=3)
    f = font("gothic", 30 if len(lab) < 6 else 24)
    tw = d.textlength(lab, font=f); d.text((x + (220 - tw) / 2, y + 50), lab, font=f, fill=(20, 20, 20))
    d.text((x + 70, y + 110), f"{(i * 50 + 100)}円", font=font("gothic", 26), fill=(60, 60, 60))
    truth.append(("item", lab))
save("07_ticket_machine", noise(perspective(img, 0.06, 7).filter(ImageFilter.GaussianBlur(0.8)), 20, 7), truth, quality=75)

# 8. station sign: stacked Japanese / English / Chinese / Korean lines, arrows
img = Image.new("RGB", (1200, 520), (30, 40, 70)); d = ImageDraw.Draw(img)
blocks = [(60, ["東口", "East Exit", "东口", "동쪽 출구"]), (640, ["JR線のりかえ", "Transfer to JR Lines", "换乘JR线", "JR선 환승"])]
truth = []
for x, lines in blocks:
    d.text((x, 60), lines[0], font=font("gothic", 72), fill=(255, 255, 255))
    d.text((x, 160), lines[1], font=font("gothic", 38), fill=(255, 255, 255))
    d.text((x, 220), lines[2], font=font("gothic", 34), fill=(230, 230, 230))
    truth.append(("item", lines[0]))
d.rectangle([0, 380, 1200, 520], fill=(250, 200, 0)); d.text((60, 410), "出口 3番", font=font("gothic", 60), fill=(20, 20, 20))
truth.append(("item", "出口"))
save("08_station_sign", noise(img.filter(ImageFilter.GaussianBlur(0.9)), 15, 8), truth, quality=80)

# 9. wrapped notice paragraph (must become ONE block) + a separate heading
img = Image.new("RGB", (1000, 560), (255, 255, 255)); d = ImageDraw.Draw(img)
d.text((60, 40), "お客様へのお願い", font=font("gothic", 48), fill=(160, 20, 20))
para = ["当店では混雑時のご利用時間を九十分とさせていただい", "ております。また、店内でのお電話はご遠慮ください。",
        "ご理解とご協力をお願いいたします。"]
for i, line in enumerate(para):
    d.text((60, 150 + i * 46), line, font=font("gothic", 34), fill=(20, 20, 20))
save("09_notice_paragraph", noise(perspective(img, 0.05, 9).filter(ImageFilter.GaussianBlur(0.7)), 15, 9),
     [("item", "お客様へのお願い"), ("para", "".join(para))], quality=80)

# 10. dot-matrix display (DotGothic) — departure board style
img = Image.new("RGB", (1200, 420), (10, 10, 10)); d = ImageDraw.Draw(img); f = font(DOT, 54)
rows = [("快速", "東京", "10:24"), ("各駅停車", "高尾", "10:31"), ("特急", "新宿", "10:40")]
truth = []
for i, (kind, dest, t) in enumerate(rows):
    y = 50 + i * 120
    d.text((40, y), kind, font=f, fill=(255, 140, 0)); d.text((420, y), dest, font=f, fill=(255, 220, 0)); d.text((900, y), t, font=f, fill=(255, 220, 0))
    truth.append(("item", kind)); truth.append(("item", dest))
save("10_departure_board", img.filter(ImageFilter.GaussianBlur(1.2)), truth, quality=75)
print("ok")
