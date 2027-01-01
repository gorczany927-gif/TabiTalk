"""Android reads regular expressions with ICU, which refuses some that Java takes (a quantifier after a lookbehind, say): one such rule stopped every
translation into Japanese on the emulated phone while all tests on the computer were green. This opens every expression with the ICU of this machine.
usage: PatternDump classes | icu_patterns.py source-dir..."""
import ctypes, ctypes.util, glob, re, sys
lib = ctypes.CDLL(ctypes.util.find_library("icui18n") or sorted(glob.glob("/usr/lib/*/libicui18n.so.*"))[0])
v = next(n for n in range(50, 100) if hasattr(lib, f"uregex_open_{n}"))
op = getattr(lib, f"uregex_open_{v}"); op.restype = ctypes.c_void_p; op.argtypes = [ctypes.c_void_p, ctypes.c_int32, ctypes.c_uint32, ctypes.c_void_p, ctypes.POINTER(ctypes.c_int)]
cl = getattr(lib, f"uregex_close_{v}"); cl.argtypes = [ctypes.c_void_p]
def refused(p):
    b = p.encode("utf-16-le"); e = ctypes.c_int(0); r = op(ctypes.create_string_buffer(b + b"\0\0"), len(b) // 2, 0, None, ctypes.byref(e))
    if r: cl(r)
    return e.value if e.value > 0 else 0
assert refused("(?<=a)?b") and not refused("(?<=a)b"), "this ICU does not behave as the phone's"
seen = [l.rstrip("\n") for l in sys.stdin]
lit = r'"((?:[^"\\]|\\.)*)"'
for d in sys.argv[1:]:
    for f in glob.glob(d + "/**/*.java", recursive=True):
        s = open(f, encoding="utf-8").read()
        for m in re.finditer(r'(?:Pattern\.compile|\.replaceAll|\.replaceFirst|\.matches|\.split)\(\s*' + lit + r'\s*[,)]', s):
            seen.append(re.sub(r'\\u([0-9a-fA-F]{4})|\\(.)', lambda x: chr(int(x.group(1), 16)) if x.group(1) else {"n": "\n", "t": "\t", "r": "\r"}.get(x.group(2), x.group(2)), m.group(1)))
bad = [(p, refused(p)) for p in dict.fromkeys(seen)]
bad = [(p, e) for p, e in bad if e and p]
print(len(dict.fromkeys(seen)), "expressions,", len(bad), "refused by ICU", v)
for p, e in bad: print("  ", e, p)
sys.exit(bool(bad))
