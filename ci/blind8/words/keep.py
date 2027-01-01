"""Which word hints earn their place? keep.py zh|ja without.out with.out
The .out files are those of AppEval for {zh,ja}_sentences.tsv (sentence, meanings, expression), once without and once with the hints.
Prints expression=meaning for every expression whose sentence was wrong without the hint and is right with it."""
import os, re, sys
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
import score

def right(meanings, out, to_japanese):
    o = score.norm(out) + "|" + score.norm(score.as_digits(out))
    for a in meanings.split("|"):
        n = score.norm(a)
        if to_japanese:
            stem = re.sub(r"[ぁ-ん]+$", "", n)                     # verbs change their ending
            if not (len(stem) >= 2 or re.match("[一-龥]", stem)): stem = n[:max(2, len(n) * 2 // 3)]
            parts = re.findall("[一-龥ァ-ヺーA-Za-z0-9]+", n)
            if stem in o or parts and all(p in o for p in parts): return True
        elif n in o or len(n) >= 2 and sum(c in o for c in n) >= 0.7 * len(n): return True
    return False

lang, without, with_ = sys.argv[1:4]
sentences = {t[0]: t for t in (l.rstrip("\n").split("\t") for l in open(os.path.join(os.path.dirname(__file__), lang + "_sentences.tsv"), encoding="utf8"))}
read = lambda f: {t[0]: t[2] for t in (l.rstrip("\n").split("\t") for l in open(f, encoding="utf8")) if len(t) > 2}
a, b = read(without), read(with_)
for s, (_, meanings, word) in sentences.items():
    if s in a and s in b and not right(meanings, a[s], lang == "zh") and right(meanings, b[s], lang == "zh"): print(word + "=" + meanings.split("|")[0])
