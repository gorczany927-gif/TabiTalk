"""Twelve menu pages as a phone's 12-megapixel camera would take them (4032 x 3024), drawn here because no freely licensed photograph of that size was
at hand: a whole page in the picture, so the rows are low (24 to 64 pixels), held at an angle, uneven light, blur of the lens and the hand, sensor noise,
JPEG. Names from ci/mt_testset/menu_*.tsv, prices at random. Truth: <name>.tsv with name and price.
usage: python make_testset4.py <font dir> <out dir>      Fonts: Klee One, Zen Kurenaido, Yusei Magic, Zen Kaku Gothic New, Zen Old Mincho (SIL OFL 1.1)"""
import sys, os, random, numpy as np
from PIL import Image, ImageDraw, ImageFont, ImageFilter
FD, OUT = sys.argv[1:3]; os.makedirs(OUT, exist_ok=True); H = os.path.dirname(os.path.abspath(__file__)); R = random.Random(20270101)
names = [l.split("\t")[0] for f in ("menu_blind", "menu_blind2", "menu_heldout") for l in open(f"{H}/../mt_testset/{f}.tsv", encoding="utf-8") if l.strip() and l[0] != "#"]
names = [n for n in dict.fromkeys(names) if 3 <= len(n) <= 14]; R.shuffle(names)
FONTS = ["ZenKakuGothicNew-Medium", "KleeOne-Regular", "ZenOldMincho-Regular", "YuseiMagic-Regular", "ZenKurenaido-Regular"]
NOTES = ["当店自慢の一品です", "辛さが選べます", "数量限定", "小麦・卵・乳を含みます", "ご飯・味噌汁付き", "二人前より承ります", "国産のみ使用"]
def coeffs(pa, pb):
    A = []
    for (x, y), (u, v) in zip(pa, pb): A += [[x, y, 1, 0, 0, 0, -u * x, -u * y], [0, 0, 0, x, y, 1, -v * x, -v * y]]
    return np.linalg.solve(np.array(A, float), np.array(pb, float).reshape(8))
for k in range(12):
    portrait = k % 3 != 2; W, Hh = (3024, 4032) if portrait else (4032, 3024)
    size = [64, 52, 44, 38, 34, 30, 28, 26, 24, 40, 48, 32][k]; cols = max(1, round(W / (size * 22))); font = ImageFont.truetype(f"{FD}/{FONTS[k % 5]}.ttf", size); small = ImageFont.truetype(f"{FD}/{FONTS[k % 5]}.ttf", max(18, int(size * .62)))
    dark = k in (3, 8); bg, ink = ((38, 34, 32), (238, 232, 220)) if dark else (R.choice([(247, 243, 232), (238, 226, 200), (250, 250, 248)]), (32, 26, 24))
    im = Image.new("RGB", (W, Hh), (110, 84, 60)); d = ImageDraw.Draw(im); m = int(W * .07); d.rectangle((m, m, W - m, Hh - m), fill=bg); truth = []; page = R.sample(names, 30)
    cw = (W - 2 * m - size * 2) / cols; step = int(size * 2.3); rows = int((Hh - 2 * m - size * 3) / step)
    for i in range(min(cols * rows, 30)):
        c, r = i // rows, i % rows; x, y = m + size + int(c * cw), m + size * 2 + r * step; n = page[i]
        p = str(R.choice([R.randrange(18, 98) * 10, R.randrange(10, 38) * 100 - 20 * R.randrange(2)])); shown = f"{int(p):,}円" if k % 2 else f"¥{p}"
        d.text((x, y), n, font=font, fill=ink); d.text((x + cw - size * 1.6 - font.getlength(shown), y), shown, font=font, fill=ink); truth.append((n, p))
        if R.random() < .3: d.text((x + size, y + int(size * 1.22)), R.choice(NOTES), font=small, fill=ink)
    j = lambda s: R.uniform(-s, s) * W; q = [(j(.03) + 0, j(.03)), (W + j(.03), j(.03)), (W + j(.03), Hh + j(.03)), (j(.03), Hh + j(.03))]
    im = im.transform((W, Hh), Image.PERSPECTIVE, coeffs([(0, 0), (W, 0), (W, Hh), (0, Hh)], q), Image.BICUBIC, fillcolor=(110, 84, 60))
    im = im.filter(ImageFilter.GaussianBlur(R.uniform(1.1, 2.0))); a = np.asarray(im).astype(np.float32); yy, xx = np.mgrid[0:Hh, 0:W].astype(np.float32)
    a *= (.62 + .38 * np.cos((xx / W - R.random()) * 2) * np.cos((yy / Hh - R.random()) * 1.6))[..., None]; rng = np.random.default_rng(k)
    a += np.stack([np.asarray(Image.fromarray(rng.normal(0, 9, (Hh // 2, W // 2)).astype(np.float32)).resize((W, Hh), Image.BILINEAR)) for _ in range(3)], -1) + rng.normal(0, 5, (Hh, W, 1))
    Image.fromarray(np.clip(a, 0, 255).astype(np.uint8)).save(f"{OUT}/{k:02}_{size}px.jpg", quality=88, subsampling=2)
    open(f"{OUT}/{k:02}_{size}px.tsv", "w", encoding="utf-8").write("".join(f"{n}\t{p}\n" for n, p in truth)); print(k, size, cols, len(truth))
