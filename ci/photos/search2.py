"""Looks for freely licensed real photographs of Japanese text through Openverse (Flickr + Wikimedia Commons)."""
import json, os, time, urllib.parse, urllib.request, urllib.error
OUT = os.environ["OUT"]; os.makedirs(OUT, exist_ok=True)
UA = {"User-Agent": "image-testset-fetcher/1.0 (automated; generic client)"}
Q = ["japanese menu", "izakaya menu", "japanese restaurant menu wall", "ramen ticket machine", "shokken food ticket machine", "japan station sign",
     "tokyo metro exit sign", "japan train departure board", "japan supermarket price", "japanese notice sign", "akihabara shop sign",
     "japanese warning sign", "onsen rules sign", "japan bus stop timetable", "japanese food package", "japanese convenience store",
     "japan restaurant sign board", "japan coin locker", "shrine sign japan", "japanese handwritten menu"]
def get(u, binary=False, tries=4):
    for i in range(tries):
        try:
            r = urllib.request.urlopen(urllib.request.Request(u, headers=UA), timeout=40).read()
            return r if binary else json.loads(r)
        except Exception as e:
            print("retry", e, u[:110], flush=True); time.sleep(6 * (i + 1))
rows, seen = [], set()
for q in Q:
    for src in ("flickr", "wikimedia"):
        d = get("https://api.openverse.org/v1/images/?" + urllib.parse.urlencode(dict(q=q, license="by,by-sa,cc0,pdm", source=src, page_size=12, size="large")))
        time.sleep(3.5)
        for p in (d or {}).get("results", []):
            if p["id"] in seen or not p.get("url"): continue
            seen.add(p["id"])
            t = get(p.get("thumbnail") or p["url"], True, 2)
            if not t: continue
            k = f"{len(rows):03d}"; open(f"{OUT}/{k}.jpg", "wb").write(t)
            rows.append([k, q, src, (p.get("title") or "")[:80], p["license"] + " " + str(p.get("license_version")), (p.get("creator") or "")[:50], f'{p.get("width")}x{p.get("height")}', p["url"], p.get("foreign_landing_url") or ""])
with open(f"{OUT}/index.tsv", "w", encoding="utf-8") as f:
    for r in rows: f.write("\t".join(str(x).replace("\n", " ").replace("\t", " ") for x in r) + "\n")
print(len(rows))
