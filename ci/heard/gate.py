"""What the two Japanese recognisers wrote is kept in ci/heard/kept (sentence, start, end, first, second); this checks what the app makes of it,
and that the same-sound correction leaves right Chinese alone. Needs no model. usage: gate.py <class path of HeardJoin and HeardFix> <assets>"""
import glob, os, re, subprocess, sys, unicodedata
H = os.path.dirname(os.path.abspath(__file__)); cp, assets = sys.argv[1:3]; Q = "nie.translator.rtranslator.tabitalk."
J = ["java", "-Dstdout.encoding=UTF-8", "-Dstdin.encoding=UTF-8", "-cp", cp]
LIMIT = {"announce_clean": 2.5, "announce_hall15": 7.5, "announce_hall8": 6.5, "blind_announce_hall10": 7, "staff_10": 4, "staff_5": 4, "blind_staff_7": 4.5}   # characters wrong, per cent
def num(m):
    t = c = 0
    for ch in m.group():
        d = "〇一二三四五六七八九".find(ch)
        if d >= 0: c = c * 10 + d; continue
        u = {"十": 10, "百": 100, "千": 1000, "万": 10000}[ch]
        if u == 10000: t = (t + c or 1) * u
        else: t += (c or 1) * u
        c = 0
    return str(t + c)
def norm(s):
    s = re.sub("[〇一二三四五六七八九十百千万]+", num, unicodedata.normalize("NFKC", s))
    for a, b in (("下さい", "ください"), ("致し", "いたし"), ("頂", "いただ"), ("椅子", "いす"), ("時頃", "時ごろ"), ("宜し", "よろし"), ("明日", "あした")): s = s.replace(a, b)
    return re.sub(r"[\W_]", "", s).upper()
def wrong(a, b):
    d = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        p, d[0] = d[0], i
        for j, y in enumerate(b, 1): p, d[j] = d[j], min(d[j] + 1, d[j - 1] + 1, p + (x != y))
    return d[-1]
bad = 0
for f in sorted(glob.glob(H + "/kept/*.tsv")):
    n = os.path.basename(f)[:-4]; far = "announce" in n
    src = ("blind_" if n.startswith("blind") else "") + ("announce" if far else "staff") + ("" if n.startswith("blind") else "_ja_zh")
    want = [l.split("\t")[0] for l in open(f"{H}/{src}.tsv", encoding="utf-8") if l.strip() and l[0] != "#"]
    r = subprocess.run(J + [Q + "HeardJoin", f] + (["loudspeaker"] if far else []), capture_output=True, text=True, encoding="utf-8"); got = {}
    if r.returncode: print(r.stderr[-600:]); sys.exit(2)
    for l in r.stdout.splitlines(): i, t = l.split("\t"); got[int(i)] = got.get(int(i), "") + t
    e = 100 * sum(wrong(norm(w), norm(got.get(i, ""))) for i, w in enumerate(want)) / sum(len(norm(w)) for w in want)
    ok = e <= LIMIT[n]; bad += not ok; print("OK " if ok else "BAD", n, f"{e:.1f} % of the characters wrong (limit {LIMIT[n]})")
# right sentences stay as they are
lines = []
for f in glob.glob(H + "/../mt_testset/*zh_ja.tsv") + [H + "/speak_zh_ja.tsv", H + "/blind_speak.tsv"]: lines += [l.split("\t")[0] for l in open(f, encoding="utf-8") if l.strip() and l[0] != "#"]
r = subprocess.run(J + [Q + "HeardFix", assets], input="\n".join(lines) + "\n", capture_output=True, text=True, encoding="utf-8"); out = r.stdout.splitlines()
if r.returncode or len(out) != len(lines): print(r.stderr[-600:]); sys.exit(2)
changed = [(a, b) for a, b in zip(lines, out) if a != b and not re.search(r"\d度\d", a)]
for a, b in changed: print("BAD", a, "→", b)
print(len(lines), "right Chinese sentences,", len(changed), "changed"); sys.exit(bool(bad or changed))
