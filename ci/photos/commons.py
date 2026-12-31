"""Freely licensed photographs on Wikimedia Commons in their full size (a phone's picture has 12 megapixels, Flickr's public copies one):
found through Openverse; index.tsv plus a small copy of each to choose from."""
import io, json, os, time, urllib.parse, urllib.request, concurrent.futures as cf
from PIL import Image
OUT = os.environ["OUT"]; os.makedirs(OUT, exist_ok=True)
UA = {"User-Agent": "image-testset-fetcher/1.0 (automated; generic client)"}
Q = ["食券機", "食券販売機", "Japanese menu", "ramen menu", "居酒屋 メニュー", "定食 メニュー", "発車標", "restaurant menu Japan", "ドラッグストア 店内", "お品書き", "注意書き 看板", "コインロッカー", "お好み焼き メニュー",
     "Japanese restaurant signboard menu", "牛丼 メニュー", "駅 案内板", "akihabara store", "Japan supermarket shelf price", "Japan vending machine", "izakaya menu"]
def get(u): return urllib.request.urlopen(urllib.request.Request(u, headers=UA), timeout=25).read()
rows, seen = [], set()
for q in Q:
    for i in range(3):
        try: d = json.loads(get("https://api.openverse.org/v1/images/?" + urllib.parse.urlencode(dict(q=q, license="by,by-sa,cc0,pdm", source="wikimedia", page_size=20)))); break
        except Exception as e: print("retry", q, e, flush=True); d = {}; time.sleep(20)
    time.sleep(6)
    for p in d.get("results", []):
        if p["id"] in seen or max(p.get("width") or 0, p.get("height") or 0) < 2600: continue
        seen.add(p["id"]); rows.append(dict(k=f"{len(rows):03d}", q=q, **{x: p.get(x) for x in ("id", "title", "license", "license_version", "creator", "width", "height", "url", "foreign_landing_url")}))
    print(q, len(rows), flush=True)
def small(r):
    for i in range(3):
        try:
            im = Image.open(io.BytesIO(get(f"https://api.openverse.org/v1/images/{r['id']}/thumb/"))).convert("RGB"); im.thumbnail((600, 600)); im.save(f"{OUT}/{r['k']}.jpg", quality=80); return 1
        except Exception as e: time.sleep(6)
    return 0
with cf.ThreadPoolExecutor(3) as ex: print("small copies", sum(ex.map(small, rows)))
open(f"{OUT}/index.tsv", "w", encoding="utf-8").write("".join("\t".join(str(v).replace("\t", " ").replace("\n", " ") for v in r.values()) + "\n" for r in rows))
