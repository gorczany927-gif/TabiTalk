"""Looks for freely licensed real photographs of Japanese text through Openverse (Flickr + Wikimedia Commons)."""
import json, os, time, urllib.parse, urllib.request, urllib.error
OUT = os.environ["OUT"]; os.makedirs(OUT, exist_ok=True)
UA = {"User-Agent": "image-testset-fetcher/1.0 (automated; generic client)"}
ALL = ["券売機", "張り紙", "お品書き 居酒屋", "メニュー 看板 価格", "ドラッグストア", "駅 案内表示",
     "ラーメン メニュー", "お知らせ 掲示", "コンビニ 棚", "時刻表 バス停", "秋葉原 価格", "注意書き",
     "定食屋 メニュー", "発車標", "スーパー 値札", "自動販売機 日本 飲み物 価格", "遊園地 案内", "営業時間 貼り紙",
     "うどん 食券", "大阪 地下鉄 駅名標", "弁当 価格", "お願い 貼紙", "薬 パッケージ", "立ち食いそば",
     "牛丼 メニュー", "寿司 メニュー 値段", "たこ焼き 看板", "銭湯 料金", "コインロッカー 使用方法", "禁止 看板 日本語"]
Q = [q for k, q in enumerate(ALL) if k % 6 == int(os.environ["PART"])]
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
        d = get("https://api.openverse.org/v1/images/?" + urllib.parse.urlencode(dict(q=q, license="by,by-sa,cc0,pdm", source=src, page_size=20)))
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
