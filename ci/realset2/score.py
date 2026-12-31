"""Scores the list the app shows under a photograph: is the Chinese right, and does every dish carry its own price?
usage: score.py <truth.txt> <SOURCES.tsv> <list.txt> [-v]
list.txt: "=== photo" then "- Chinese  [[notes]]  ==>  prices  « Japanese" per row (PhotoList in ci/).
right = the Chinese says it, wrong = something else shown as if sure, unclear = 看不清 or marked 推测, missing = no such row."""
import collections, re, sys, unicodedata
SKIP = set(" 　・･.…,，、。:：;；!！?？-－ー—~〜～|｜/／()（）[]「」『』【】<>＜＞*＊※●○◎■□◆◇▲△▼▽★☆→←↑↓\"'")
def norm(s): return "".join(c for c in unicodedata.normalize("NFKC", s) if c not in SKIP and not c.isspace())
def dist(a, b, sub):
    prev = [0] * (len(b) + 1) if sub else list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        cur = [i]
        for j, y in enumerate(b, 1): cur.append(min(prev[j] + 1, cur[-1] + 1, prev[j - 1] + (x != y)))
        prev = cur
    return min(prev) if sub else prev[-1]
half = {l.split("\t")[0]: l.split("\t")[1] for l in open(sys.argv[2], encoding="utf-8") if "\t" in l}
got, k = collections.defaultdict(list), None
for l in open(sys.argv[3], encoding="utf-8"):
    l = l.rstrip("\n")
    if l.startswith("=== "): k = l.split()[1]; continue
    if "«" not in l: 
        if got[k]: got[k][-1][2] += l
        continue
    left, ja = l.rsplit("«", 1); left = left[2:]
    price = left.split("==>")[1] if "==>" in left else ""
    zh = left.split("==>")[0].strip()
    if re.fullmatch(r"[\d,¥￥円 日元每种约起]+", zh): continue            # a price nobody owns
    if not price: price = (re.search(r"\s([¥￥]?[\d,]+)\s*(円|日元)?$", zh) or [""])[0]       # the price stands behind the Chinese in the same row
    got[k].append([zh, re.findall(r"\d+", price.replace(",", "")), ja.strip()])
tot = collections.defaultdict(collections.Counter); k = None; out = []
for l in open(sys.argv[1], encoding="utf-8"):
    l = l.strip()
    if not l or l[0] == "#": continue
    if l.startswith("== "): k = l[3:].strip(); out.append("== " + k); continue
    ja, rx, price = ([p.strip() for p in re.split(r"\s\|(?:\s|$)", l)] + [""])[:3]
    n = norm(ja); best = None
    for zh, ps, src in got.get(k, []):
        m = norm(src)
        if not m: continue
        d = dist(n, m, False) / max(len(n), len(m)); s = dist(n, m, True) / len(n)
        c = (min(d, s + 0.25 * (len(m) > len(n))), 0 if price and price in ps else 1)
        if s <= 0.4 and (best is None or c < best[0]): best = (c, zh, ps, src)
    c = tot[half.get(k, "?")]; c["n"] += 1
    if best is None: v = "missing"
    elif "看不清" in best[1] or "推测" in best[1]: v = "unclear"
    elif re.search(rx, best[1].replace("\\n", "")): v = "right"
    else: v = "wrong"
    c[v] += 1; pv = ""
    if price:
        c["p"] += 1
        pv = "no row" if best is None else "ok" if price in best[2] else "WRONG" if best[2] else "none"
        c["p_" + pv] += 1
    if v != "right" or pv not in ("", "ok"): out.append(f"   {v:8}{pv:7}{ja} {price}  → {best[1] + ' ' + ' '.join(best[2]) + ' « ' + best[3] if best else ''}")
if "-v" in sys.argv: print("\n".join(out))
def show(n, c): print(f"{n:6} right {c['right']}/{c['n']} ({100*c['right']/max(1,c['n']):.0f}%)  wrong {c['wrong']}  unclear {c['unclear']}  missing {c['missing']}   prices {c['p_ok']}/{c['p']} right, {c['p_WRONG']} wrong, {c['p_none']} unattached, {c['p_no row']} without row")
for h in sorted(tot): show(h, tot[h])
show("TOTAL", sum(tot.values(), collections.Counter()))

if "--gate" in sys.argv:         # smallest number of right prices, largest number of wrong ones (needs no translations)
    i = sys.argv.index("--gate"); t = sum(tot.values(), collections.Counter())
    if t["p_ok"] < int(sys.argv[i + 1]) or t["p_WRONG"] > int(sys.argv[i + 2]): sys.exit("prices got worse")
