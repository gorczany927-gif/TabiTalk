"""Downloads the chosen photos (picks.tsv: name, file url, licence, author, page) and stores them at most 2400 px, as the app loads them."""
import io, os, time, urllib.request
from PIL import Image, ImageOps
OUT = os.environ["OUT"]; os.makedirs(OUT, exist_ok=True)
UA = {"User-Agent": "image-testset-fetcher/1.0 (automated; generic client)"}
for l in open(os.path.join(os.path.dirname(__file__), "picks.tsv"), encoding="utf-8"):
    if not l.strip() or l[0] == "#": continue
    name, url = l.rstrip("\n").split("\t")[:2]
    for i in range(6):
        try:
            im = ImageOps.exif_transpose(Image.open(io.BytesIO(urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=90).read()))).convert("RGB")
            im.thumbnail((2400, 2400), Image.LANCZOS); im.save(f"{OUT}/{name}.jpg", quality=86); print("ok", name, im.size, flush=True); break
        except Exception as e:
            print("retry", name, e, flush=True); time.sleep(8 * (i + 1))
    time.sleep(3)
