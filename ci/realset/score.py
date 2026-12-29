"""Scores what the app reads on real photographs against lines written down by eye.
usage: score.py <out.tsv from RealPhotoEval> <truth dir> [-v]
truth <photo>.txt: one line a traveller needs per row; '#' = comment; '?' prefix = hard to read even for a person (not counted).
Per needed line: ok (≥ 90 % of the characters), sure (read wrong but translated as if clear), unsure (shown as 看不清), miss."""
import collections, os, re, sys, unicodedata
SKIP = set(" 　・･.…,，、。:：;；!！?？-－ー—~〜～|｜/／()（）[]「」『』【】<>＜＞*＊※●○◎■□◆◇▲△▼▽★☆→←↑↓\"'“”‘’¥￥")
def norm(s): return "".join(c for c in unicodedata.normalize("NFKC", s) if c not in SKIP and not c.isspace())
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
for f in sorted(os.listdir(sys.argv[2])):
    if not f.endswith(".txt") or f[:-4] not in blocks and "--all" not in sys.argv: continue
    k = f[:-4]; c = collections.Counter(); bad = []
    whole = norm("".join(b[2] for b in blocks[k]))
    for t in open(os.path.join(sys.argv[2], f), encoding="utf-8").read().split("\n"):
        t = t.strip()
        if not t or t[0] in "#?": continue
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
    by[k] = c; tot += c
    print(f"{k:22} {c['ok']:3}/{c['n']:<3} sure-wrong {c['sure']:2} unsure {c['unsure']:2} missed {c['miss']:2}  numbers {c['num_ok']}/{c['num']}")
    if "-v" in sys.argv: print("\n".join(bad))
print(f"TOTAL read {tot['ok']}/{tot['n']} ({100*tot['ok']/max(1,tot['n']):.0f}%), wrong but shown as sure {tot['sure']}, shown as unclear {tot['unsure']}, missed {tot['miss']}, numbers {tot['num_ok']}/{tot['num']}")
