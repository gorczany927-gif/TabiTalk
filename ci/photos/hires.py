"""Fetches the largest public size of the photographs in ci/realset, ci/realset2 (and hires_more.tsv) from their Flickr pages, at most 4000 px
like a phone's 12 megapixel picture. The test photographs in the repository are 1024 px; a phone gives four times that."""
import io, os, re, sys, time, urllib.request, concurrent.futures as cf
from PIL import Image, ImageOps
OUT = os.environ["OUT"]; os.makedirs(OUT, exist_ok=True); H = os.path.dirname(os.path.abspath(__file__))
UA = {"User-Agent": "Mozilla/5.0 (X11; Linux x86_64) image-testset-fetcher/1.0"}
def get(u): return urllib.request.urlopen(urllib.request.Request(u, headers=UA), timeout=60).read()
todo = []
for f in ("../realset/SOURCES.tsv", "../realset2/SOURCES.tsv", "hires_more.tsv"):
    p = os.path.join(H, f)
    if not os.path.exists(p): continue
    for l in open(p, encoding="utf-8"):
        m = re.search(r"https://www\.flickr\.com/photos/[^/\s]+/\d+", l)
        if m: todo.append((l.split("\t")[0], m.group(0)))
def one(t):
    name, page = t
    for size in ("o", "6k", "5k", "4k", "3k", "k", "h"):
        for i in range(2):
            try:
                h = get(f"{page}/sizes/{size}/").decode("utf-8", "replace")
                m = re.search(r'id="allsizes-photo".*?<img[^>]+src="([^"]+)"', h, re.S)
                if not m: break
                im = ImageOps.exif_transpose(Image.open(io.BytesIO(get(m.group(1))))).convert("RGB")
                full = im.size; im.thumbnail((4000, 4000), Image.LANCZOS)
                if max(im.size) < 1500: return f"small\t{name}\t{full}"
                im.save(f"{OUT}/{name}.jpg", quality=88); return f"ok\t{name}\t{full}\t{im.size}\t{m.group(1).rsplit('/', 1)[1]}"
            except Exception as e: err = e; time.sleep(4)
    return f"none\t{name}\t{page}"
with cf.ThreadPoolExecutor(4) as ex:
    rows = list(ex.map(one, todo))
open(f"{OUT}/index.tsv", "w").write("\n".join(rows) + "\n"); print("\n".join(rows))
