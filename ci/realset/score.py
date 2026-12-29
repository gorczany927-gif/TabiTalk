"""Scores what the app reads on real photographs against lines written down by eye.
usage: score.py <out.tsv from RealPhotoEval> <truth dir> [-v]
truth <photo>.txt: one line a traveller needs per row; '#' = comment; '?' prefix = hard to read even for a person (not counted).
Per needed line: ok (≥ 90 % of the characters), sure (read wrong but translated as if clear), unsure (shown as 看不清), miss."""
import collections, os, re, sys, unicodedata
SKIP = set(" 　・･.…,，、。:：;；!！?？-－ー—~〜～|｜/／()（）[]「」『』【】<>＜＞*＊※●○◎■□◆◇▲△▼▽★☆→←↑↓\"'“”‘’¥￥")
VARIANT = str.maketrans("黑麵豬雞鷄鹽燒價壓國會處當樣發", "黒麺猪鶏鶏塩焼価圧国会処当様発")   # same word to a reader
def norm(s): return "".join(c for c in unicodedata.normalize("NFKC", s).translate(VARIANT) if c not in SKIP and not c.isspace())
def sub_dist(a, b):
    """Smallest edit distance of a to any substring of b."""
    prev = [0] * (len(b) + 1)
    for i, ca in enumerate(a, 1):
        cur = [i]
        for j, cb in enumerate(b, 1): cur.append(min(prev[j] + 1, cur[-1] + 1, prev[j - 1] + (ca != cb)))
        prev = cur
    return min(prev)
def nums(s): return re.findall(r"\d+", unicodedata.normalize("NFKC", s).replace(",", ""))
blocks = collections.defaultdict(list)
for l in open(sys.argv[1], encoding="utf-8"):
    p = l.rstrip("\n").split("\t")
    blocks[p[0]].append((float(p[1]), p[3], p[4]))
tot, by = collections.Counter(), {}
src = os.path.join(os.path.dirname(os.path.abspath(__file__)), "SOURCES.tsv")
half = {l.split("\t")[0]: l.split("\t")[1] for l in open(src, encoding="utf-8")} if os.path.exists(src) else {}
part = collections.defaultdict(collections.Counter)
for f in sorted(os.listdir(sys.argv[2])):
    if not f.endswith(".txt") or f[:-4] not in blocks and "--all" not in sys.argv: continue
    k = f[:-4]; c = collections.Counter(); bad = []
    whole = norm("".join(b[2] for b in blocks[k]))
    rows = [t.strip() for t in open(os.path.join(sys.argv[2], f), encoding="utf-8").read().split("\n")]
    for t in [u for t in rows if t and t[0] not in "#?" for u in t.split()]:      # "dish price": two facts
        n = norm(t); best = min(((sub_dist(n, norm(b[2])), i) for i, b in enumerate(blocks[k])), default=(len(n), -1))
        d = min(best[0], sub_dist(n, whole)); sim = 1 - d / len(n)
        b = blocks[k][best[1]] if best[1] >= 0 else None
        if sim >= 0.9: r = "ok"
        elif sim < 0.5: r = "miss"
        else: r = "unsure" if b[1] == "BLUR" else "sure"
        c[r] += 1; c["n"] += 1
        want = nums(t)
        if want:
            c["num"] += 1
            got = nums(b[2]) if b else []
            if all(w in got or w in "".join(got) for w in want) and sim >= 0.5: c["num_ok"] += 1
        if r != "ok": bad.append(f"      {r:6} {t}  ≈ {b[2][:60] if b else ''}")
    by[k] = c; tot += c; part[half.get(k, 'other')] += c
    print(f"{k:22} {c['ok']:3}/{c['n']:<3} sure-wrong {c['sure']:2} unsure {c['unsure']:2} missed {c['miss']:2}  numbers {c['num_ok']}/{c['num']}")
    if "-v" in sys.argv: print("\n".join(bad))
def line(name, c): print(f"{name:6} read {c['ok']}/{c['n']} ({100*c['ok']/max(1,c['n']):.0f}%), wrong but shown as sure {c['sure']}, shown as unclear {c['unsure']}, missed {c['miss']}, numbers {c['num_ok']}/{c['num']}")
for h in sorted(part): line(h, part[h])          # tune = looked at while improving; held = only measured
line("TOTAL", tot)
