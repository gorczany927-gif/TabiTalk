"""What the largest-size page answers, and full-size files on Wikimedia Commons through Openverse."""
import json, os, re, time, urllib.parse, urllib.request
OUT = os.environ["OUT"]; os.makedirs(OUT, exist_ok=True)
UA = {"User-Agent": "image-testset-fetcher/1.0 (automated; generic client)"}
def get(u):
    try:
        r = urllib.request.urlopen(urllib.request.Request(u, headers=UA), timeout=20); return r.status, r.read()
    except urllib.error.HTTPError as e: return e.code, e.read()[:500]
    except Exception as e: return 0, repr(e).encode()
for u in ("https://www.flickr.com/photos/87807876@N00/26658433595/sizes/o/", "https://www.flickr.com/photos/87807876@N00/26658433595/"):
    s, b = get(u); t = b.decode("utf-8", "replace"); print(u, s, len(t)); print(re.findall(r"live\.staticflickr\.com[^\"'\s]{5,80}", t)[:12]); open(f"{OUT}/{'sizes' if 'sizes' in u else 'page'}.html", "w").write(t[:200000])
n = 0
for q in ["食券機", "Japanese menu", "ramen menu", "居酒屋 メニュー", "定食 メニュー", "発車標", "Japanese ticket machine restaurant", "ドラッグストア", "お品書き", "注意書き", "コインロッカー", "お好み焼き メニュー"]:
    s, b = get("https://api.openverse.org/v1/images/?" + urllib.parse.urlencode(dict(q=q, license="by,by-sa,cc0,pdm", source="wikimedia", page_size=20))); time.sleep(3)
    print(q, s)
    if s != 200: continue
    for p in json.loads(b)["results"]:
        open(f"{OUT}/commons.tsv", "a", encoding="utf-8").write("\t".join(str(x).replace("\t", " ") for x in (n, q, p.get("title"), p["license"], p.get("license_version"), p.get("creator"), p.get("width"), p.get("height"), p["url"], p.get("foreign_landing_url"))) + "\n"); n += 1
