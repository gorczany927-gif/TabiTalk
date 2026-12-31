"""From sound to meaning: what was recognised (asr.tsv: line number, text; several pieces per line possible) goes through the app's own prompts
(ci/MtPlan) and the translation model, and the pieces of one line together must keep the facts of the set.
usage: score_heard.py <set.tsv> <ja|zh> <asr.tsv> <MtPlan class path> <assets> <hymt3 dir> <out.txt> [threads]"""
import sys, os, re, subprocess, tempfile
H = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, H + "/../hymt3")
import engine
src, lang, asr, cp, assets, D, out = sys.argv[1:8]; m = engine.Fast(D + "/hymt3.onnx", D + "/tokenizer.json", int(sys.argv[8]) if len(sys.argv) > 8 else 4)
code = open(H + "/../bench3/score_mt.py", encoding="utf-8").read(); g = {"re": re}
exec(code[code.index('def norm(s)'):code.index("ok = n = 0")], g); norm, as_digits, digits = g["norm"], g["as_digits"], g["digits"]
rows = [l.rstrip("\n").split("\t") for l in open(src, encoding="utf-8") if l.strip() and l[0] != "#"]
heard = [l.rstrip("\n").split("\t") for l in open(asr, encoding="utf-8")]
with tempfile.NamedTemporaryFile("w", suffix=".tsv", delete=False, encoding="utf-8") as f: f.write("".join(f"{t}\t{i}\n" for i, t in heard))
plan = subprocess.run(["java", "-Dstdout.encoding=UTF-8", "-Dmt3=true", "-cp", cp, "MtPlan", assets, f.name, lang], capture_output=True, text=True).stdout.splitlines()
res = {}
for l in plan:
    p = l.split("\t"); o = p[3].replace("\\n", "\n") if p[2] == "FIXED" else m.generate(p[3].replace("\\n", "\n"))
    if p[2] == "PROMPT" and len(p) > 4:
        lost = lambda o: [d for d in set(digits(p[0])) if d not in digits(o) and not (d == "1" and re.search("[每一单]", o))]
        if lost(o):
            a = m.generate(p[4].replace("\\n", "\n"))
            if len(lost(a)) < len(lost(o)): o = a
    res.setdefault(int(p[1]), []).append((p[0], o))
ok = 0; w = open(out, "w", encoding="utf-8")
for i, r in enumerate(rows):
    h = " / ".join(a for a, _ in res.get(i, [])); o = " / ".join(b for _, b in res.get(i, [])); miss = []
    for f in r[1].split(";"):
        alts = [norm(a).replace(",", "") for a in f.split("|") if a.strip()]
        dg = digits(o)
        if not any((a in dg) if a.isdigit() else (a in norm(as_digits(o))) for a in alts): miss.append(f)
    ok += not miss
    w.write(f"{'OK ' if not miss else 'BAD'}\t{i}\t{r[3]}\t{r[0]}\t{h}\t{o}\t{miss or ''}\n")
w.write(f"TOTAL {ok}/{len(rows)}\n"); print(os.path.basename(asr), f"{ok}/{len(rows)}")
