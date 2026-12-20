"""
Far-away and low-quality variants of the hard test set (run after make_testset.py):
  12_far_station_sign   the station sign as a small part of a 4000x3000 phone photo (text ~22 px tall)
  13_far_menu_blurry    the dense menu photographed from across the table: small, out of focus, noisy
  14_screen_photo       the dense menu photographed off a screen: moire stripes, glare, blur
  15_far_chalkboard     the handwritten board, small and soft
Truth files are copied from the source images.
Usage: python3 make_far.py <imgs dir>
"""
import sys, os, shutil, random
import numpy as np
from PIL import Image, ImageFilter, ImageEnhance
d = sys.argv[1]
random.seed(11); rng = np.random.default_rng(11)

def place(src, scale, canvas=(4000, 3000), bg=(120, 118, 110)):
    im = Image.open(os.path.join(d, src + ".jpg")).convert("RGB")
    im = im.resize((int(im.width * scale), int(im.height * scale)), Image.LANCZOS)
    c = np.zeros((canvas[1], canvas[0], 3), np.float32) + np.array(bg, np.float32)
    c += rng.normal(0, 12, (canvas[1] // 50 + 1, canvas[0] // 50 + 1, 1)).repeat(50, 0).repeat(50, 1)[:canvas[1], :canvas[0]]
    out = Image.fromarray(np.clip(c, 0, 255).astype(np.uint8))
    x = (canvas[0] - im.width) // 2 + random.randint(-300, 300); y = (canvas[1] - im.height) // 2 + random.randint(-200, 200)
    out.paste(im, (x, y))
    return out

def noise(im, sigma):
    a = np.asarray(im).astype(np.float32) + rng.normal(0, sigma, (im.height, im.width, 1))
    return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8))

def save(im, name, src, q):
    im.save(os.path.join(d, name + ".jpg"), quality=q)
    shutil.copy(os.path.join(d, src + ".tsv"), os.path.join(d, name + ".tsv"))

# 12: station sign far away (sharp but small)
im = place("08_station_sign", 1.35)
save(noise(im.filter(ImageFilter.GaussianBlur(1.2)), 3), "12_far_station_sign", "08_station_sign", 85)

# 13: dense menu across the table: small, out of focus, dim, sensor noise
im = place("01_dense_two_columns", 1.6, bg=(90, 80, 70))
im = ImageEnhance.Brightness(im.filter(ImageFilter.GaussianBlur(2.2))).enhance(0.8)
save(noise(im, 6), "13_far_menu_blurry", "01_dense_two_columns", 80)

# 14: photo of a screen: moire, glare, blur
im = Image.open(os.path.join(d, "01_dense_two_columns.jpg")).convert("RGB").resize((2400, 1560), Image.BICUBIC)
a = np.asarray(im).astype(np.float32)
yy, xx = np.mgrid[0:a.shape[0], 0:a.shape[1]]
moire = 14 * np.sin((xx * 0.9 + yy * 0.35) / 3.1) * np.sin(yy / 2.3)
glare = 70 * np.exp(-(((xx - 1700) / 600.0) ** 2 + ((yy - 400) / 380.0) ** 2))
a = a * 0.85 + moire[..., None] + glare[..., None] + np.array([0, 6, 18])
im = Image.fromarray(np.clip(a, 0, 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(1.6))
save(noise(im, 5), "14_screen_photo", "01_dense_two_columns", 75)

# 15: chalkboard far and soft
im = place("05_chalkboard_handwritten", 1.6, bg=(60, 60, 55))
save(noise(im.filter(ImageFilter.GaussianBlur(1.8)), 5), "15_far_chalkboard", "05_chalkboard_handwritten", 80)
print("ok")
