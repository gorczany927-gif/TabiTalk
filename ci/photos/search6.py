"""Looks for freely licensed real photographs of Japanese text through Openverse (Flickr + Wikimedia Commons)."""
import json, os, time, urllib.parse, urllib.request, urllib.error
OUT = os.environ["OUT"]; os.makedirs(OUT, exist_ok=True)
UA = {"User-Agent": "image-testset-fetcher/1.0 (automated; generic client)"}
Q = ["券売機 ラーメン", "食券機", "ramen vending machine tickets", "居酒屋 お品書き", "izakaya wall menu paper strips", "メニュー 定食 看板", "たこ焼き メニュー", "okonomiyaki menu japan", "kaiten sushi menu price",
     "gyudon menu japan", "japanese curry shop menu", "yakitori menu", "soba udon menu japanese", "teishoku menu board", "japan cafe menu board handwritten",
     "コンビニ おにぎり", "japan drugstore shelf", "japanese medicine box", "値札 日本", "japan electronics store price tag", "akihabara price", "中古 秋葉原",
     "駅 案内板", "osaka metro station sign", "namba station sign", "JR ticket machine japan", "女性専用車", "運行情報", "japan platform timetable", "shinkansen departure board",
     "universal studios japan sign", "待ち時間 遊園地", "japan theme park notice", "張り紙 お願い", "お知らせ 張り紙", "japanese store hours sign", "自動販売機 飲み物",
     "japan hotel notice", "温泉 注意", "ゴミ 分別 看板", "駐輪禁止", "japan coin laundry", "スーパー 惣菜", "弁当 スーパー 価格"]
def get(u, binary=False, tries=2):
    for i in range(tries):
        try:
            r = urllib.request.urlopen(urllib.request.Request(u, headers=UA), timeout=15).read()
            return r if binary else json.loads(r)
        except Exception as e:
            print("retry", e, u[:110], flush=True); time.sleep(3)
rows, seen = [], set()
for q in Q:
    for src in ("flickr",):
        d = get("https://api.openverse.org/v1/images/?" + urllib.parse.urlencode(dict(q=q, license="by,by-sa,cc0,pdm", source=src, page_size=12)))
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
