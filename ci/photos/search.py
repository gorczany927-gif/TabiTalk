"""Looks for freely licensed real photographs of Japanese text on Wikimedia Commons (for choosing a test set by eye)."""
import json, os, re, sys, time, urllib.parse, urllib.request
OUT = os.environ["OUT"]; os.makedirs(OUT, exist_ok=True)
UA = {"User-Agent": "image-testset-fetcher/1.0 (automated; generic client)"}
QUERIES = [l.strip() for l in open(os.path.join(os.path.dirname(__file__), "queries.txt"), encoding="utf-8") if l.strip()]
def get(u, binary=False):
    for i in range(5):
        try:
            r = urllib.request.urlopen(urllib.request.Request(u, headers=UA), timeout=60).read()
            return r if binary else json.loads(r)
        except Exception as e:
            print("retry", e, u[:120]); time.sleep(4 * (i + 1))
seen, rows = set(), []
for qi, q in enumerate(QUERIES):
    d = get("https://commons.wikimedia.org/w/api.php?" + urllib.parse.urlencode(dict(action="query", format="json", generator="search",
        gsrsearch=q + " filetype:bitmap", gsrnamespace=6, gsrlimit=10, prop="imageinfo", iiprop="url|size|extmetadata|mime", iiurlwidth=640)))
    for p in sorted((d or {}).get("query", {}).get("pages", {}).values(), key=lambda p: p.get("index", 0)):
        ii = (p.get("imageinfo") or [{}])[0]; m = ii.get("extmetadata", {})
        lic = m.get("LicenseShortName", {}).get("value", "")
        if p["title"] in seen or ii.get("mime") != "image/jpeg" or min(ii.get("width", 0), ii.get("height", 0)) < 900: continue
        if not re.match(r"(CC0|Public domain|CC BY( |-SA ))", lic): continue
        seen.add(p["title"])
        t = get(ii["thumburl"], True)
        if not t: continue
        k = f"{len(rows):03d}"
        open(f"{OUT}/{k}.jpg", "wb").write(t); time.sleep(0.6)
        rows.append([k, q, p["title"], lic, re.sub("<[^>]+>", "", m.get("Artist", {}).get("value", "")).strip()[:80].replace("\n", " "), f'{ii["width"]}x{ii["height"]}', ii["url"], ii["descriptionurl"]])
    time.sleep(1)
with open(f"{OUT}/index.tsv", "w", encoding="utf-8") as f:
    for r in rows: f.write("\t".join(r) + "\n")
print(len(rows))
