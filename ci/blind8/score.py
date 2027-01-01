"""What the app's translations kept. Input: the .out files of AppEval (source, facts, translation, ms).
usage: score.py out-dir [-v] set[:least]...   a set with :least fails the run when fewer are right.
facts: groups separated by ';', one of the words of a group (separated by '|') has to be there. names…: the accepted names.
critical…, zh_ja: also polite, and nothing of the meaning lost (the rules of the app's own 实机测试)."""
import collections, re, sys
LEAK = "们这吗说话请问为东车门见语银钱对过还让给买卖饭馆厅时间场气关开线进头发么吧该谢您钟边离远队两样个"
POLITE = r"(です|ます|ください|ません|でしょうか|お願いします|ました|でした)"
CN = "零一二三四五六七八九"
COUNTED = "[次片个回号点时分岁位元日年月周天张杯人名枚粒包瓶层楼站度米成颗块折本件台間间號円割階泊時歳錠個]"

def norm(s):
    return re.sub(r"[\s、。，,.!?！？「」『』・\-（）()…：:；;~～〜“”\"'’]", "", s.translate({c: c - 0xFEE0 for c in range(0xFF01, 0xFF5F)})).lower()

def number(w):
    total = cur = 0
    for c in w:
        d = 2 if c == "两" else 0 if c == "〇" else CN.find(c)
        if d >= 0: cur = cur * 10 + d; continue
        u = {"十": 10, "百": 100, "千": 1000}.get(c)
        if not u: return None
        total += (cur or 1) * u; cur = 0
    return total + cur

def as_digits(s):
    return re.sub("[零〇一二两三四五六七八九十百千]+(?=" + COUNTED + ")", lambda m: m.group() if number(m.group()) is None else str(number(m.group())), s)

def readings(s):        # 下午3点 is also 15点
    a = norm(as_digits(s))
    b = re.sub(r"(下午|晚上|傍晚|午後|夜)([0-9]{1,2})(点|時|时)", lambda m: str(int(m.group(2)) + 12 if 1 <= int(m.group(2)) <= 11 else int(m.group(2))) + m.group(3), a)
    return a + "|" + b + "|" + norm(s)

def missing(facts, out):
    o, lost = readings(out), []
    d = re.findall("[0-9]+", o)
    for f in facts.split(";"):
        alts = [norm(a) for a in f.split("|") if a.strip()]
        if alts and not any(a in d if a.isdigit() else a in o for a in alts): lost.append(f)
    return lost

def named(accepted, out):        # 1 when it is one of the names, else how much they have in common
    o = norm(out)
    if any(norm(a) in o or o and o in norm(a) and len(o) * 3 >= len(norm(a)) * 2 for a in accepted.split("|")): return 1.0
    grams = lambda x: collections.Counter(list(x) + [x[i:i + 2] for i in range(len(x) - 1)])
    g = grams(o)
    return round(max(2 * sum((g & grams(norm(a))).values()) / max(1, sum(g.values()) + sum(grams(norm(a)).values())) for a in accepted.split("|")), 2)

def verdict(name, facts, out):
    if name.startswith("names"): return named(facts, out), ""
    why = missing(facts, out)
    if "zh" in name.split("_")[:2] or "zh_ja" in name:
        leak = "".join(sorted(set(c for c in out if c in LEAK)))
        if leak: why.append("简体字 " + leak)
        if name == "zh_ja" and not re.search(POLITE, out): why.append("不礼貌")
    return 0.0 if why else 1.0, " ".join(why)

if __name__ == "__main__":
    bad = False
    for arg in [a for a in sys.argv[2:] if a != "-v"]:
        name, _, least = arg.partition(":")
        rows = [l.rstrip("\n").split("\t") for l in open(f"{sys.argv[1]}/{name}.out", encoding="utf-8")]
        v = [verdict(name, r[1], r[2]) for r in rows]
        right = sum(x == 1 for x, _ in v)
        low = bool(least) and right < int(least)
        bad |= low
        print(f"{name}: {right}/{len(v)}" + (f", on average {sum(x for x, _ in v) / len(v):.3f}" if name.startswith("names") else "") + (f"  TOO FEW, at least {least}" if low else ""))
        if "-v" in sys.argv or low:
            for r, (x, why) in zip(rows, v):
                if x < (.8 if name.startswith("names") else 1): print("   ", r[0], "→", r[2], "|", why or r[1])
    sys.exit(bad)
