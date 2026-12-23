"""Critical facts with HY-MT1.5-1.8B int8 (RTranslator's ONNX export, local replay) through the app's own prompt.
Input lines: source \\t facts \\t prompt (written by the app's TravelGlossary.buildHyUserPrompt).
usage: python score_mt.py <prompts.tsv> <ja|zh>"""
import sys, re; sys.path.insert(0, "/home/claude/scripts")
import hymt
m = hymt.HyMT(4)
LEAK = "们这吗说话请问为东车门见语银钱对过还让给买卖饭馆厅时间场气关开线进头发么吧该谢您钟边离远队两样个"
def norm(s): return re.sub(r"[\s、。，,.!?！？「」『』・\-（）()…：:；;]", "", s.translate({c: c - 0xFEE0 for c in range(0xFF01, 0xFF5F)}))
CN = "零一二三四五六七八九"
def parse_cn(w):
    total = cur = 0
    for c in w:
        d = 2 if c == "两" else (0 if c == "〇" else CN.find(c))
        if d >= 0: cur = cur * 10 + d; continue
        u = {"十": 10, "百": 100, "千": 1000}.get(c)
        if not u: return None
        total += (cur or 1) * u; cur = 0
    return total + cur
def as_digits(s):   # same rule as DeviceTestScoring.numbersAsDigits
    s = re.sub(r"[零〇一二两三四五六七八九十百千]+(?=[次片个回号点时分岁位元日年月周天张杯人名枚粒包瓶层楼站])", lambda m: str(parse_cn(m.group())) if parse_cn(m.group()) is not None else m.group(), s)
    return re.sub(r"(下午|晚上|傍晚)([0-9]{1,2})(点|時|时)", lambda m: str(int(m.group(2)) + 12 if 1 <= int(m.group(2)) <= 11 else int(m.group(2))) + m.group(3), s)
def digits(s): return re.findall(r"[0-9]+", norm(as_digits(s)).replace(",", ""))
ok = n = 0; leaks = 0
for line in open(sys.argv[1], encoding="utf-8"):
    src, facts, prompt = line.rstrip("\n").split("\t", 2)
    out = m.generate(prompt.replace("\\n", "\n")); n += 1
    missing = []
    for f in facts.split(";"):
        alts = [norm(a).replace(",", "") for a in f.split("|") if a.strip()]
        if not any((a in digits(out)) if a.isdigit() else (a in norm(as_digits(out))) for a in alts): missing.append(f)
    leak = "".join(sorted(set(c for c in out if c in LEAK))) if sys.argv[2] == "zh" else ""
    if leak: leaks += 1
    good = not missing and not leak
    ok += good
    print(("OK  " if good else "BAD ") + src + " -> " + out + ("" if good else f"   [missing {missing} leak '{leak}']"), flush=True)
print(f"TOTAL {ok}/{n} kept all critical facts" + (f", simplified leak in {leaks}" if sys.argv[2] == "zh" else ""))
