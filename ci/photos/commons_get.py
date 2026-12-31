"""The photographs named in commons.tsv, as they are (12 megapixels, like a phone's). One after the other, as Wikimedia asks."""
import os, time, urllib.request
OUT = os.environ["OUT"]; os.makedirs(OUT, exist_ok=True)
UA = {"User-Agent": "image-testset-fetcher/1.0 (automated; generic client)"}
for line in open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "commons.tsv"), encoding="utf-8"):
    k, url = line.split("\t")[:2]
    for i in range(4):
        try:
            b = urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=60).read()
            open(f"{OUT}/{k}.jpg", "wb").write(b); print(k, len(b), flush=True); break
        except Exception as e: print("retry", k, e, flush=True); time.sleep(15 * (i + 1))
    time.sleep(3)
