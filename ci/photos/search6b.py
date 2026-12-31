"""Looks for freely licensed real photographs of Japanese text through Openverse (Flickr + Wikimedia Commons)."""
import json, os, time, urllib.parse, urllib.request, urllib.error
OUT = os.environ["OUT"]; os.makedirs(OUT, exist_ok=True)
UA = {"User-Agent": "image-testset-fetcher/1.0 (automated; generic client)"}
Q = ["yakitori menu", "soba udon menu japanese", "japan cafe menu board", "japan drugstore", "japanese medicine", "japan electronics store price", "akihabara shop price", "japan platform sign",
     "osaka metro sign", "JR ticket machine", "women only car japan", "japan train timetable", "japanese poster notice", "張り紙", "お知らせ", "注意 看板 日本", "japan vending machine drinks",
     "onsen notice", "ゴミ 分別", "japan bento price", "メニュー 看板", "ラーメン メニュー", "定食 メニュー", "居酒屋 メニュー", "値段 日本", "営業時間 看板", "japan parking sign price", "theme park sign japan"]
def get(u, binary=False, tries=2):
    for i in range(tries):
        try:
            r = urllib.request.urlopen(urllib.request.Request(u, headers=UA), timeout=15).read()
            return r if binary else json.loads(r)
        except Exception as e:
            print("retry", e, u[:110], flush=True); time.sleep(25)
rows, seen = [], set()
for q in Q:
    for src in ("flickr",):
        d = get("https://api.openverse.org/v1/images/?" + urllib.parse.urlencode(dict(q=q, license="by,by-sa,cc0,pdm", source=src, page_size=10)))
        time.sleep(9)
        for p in (d or {}).get("results", []):
            if p["id"] in seen or not p.get("url"): continue
            seen.add(p["id"])
            t = get(p["url"], True, 1)
            if not t: continue
            k = f"{len(rows):03d}"; open(f"{OUT}/{k}.jpg", "wb").write(t)
            rows.append([k, q, src, (p.get("title") or "")[:80], p["license"] + " " + str(p.get("license_version")), (p.get("creator") or "")[:50], f'{p.get("width")}x{p.get("height")}', p["url"], p.get("foreign_landing_url") or "", p["id"]])
            open(f"{OUT}/index.tsv", "a", encoding="utf-8").write("\t".join(str(x).replace("\n", " ").replace("\t", " ") for x in rows[-1]) + "\n")
print(len(rows))
