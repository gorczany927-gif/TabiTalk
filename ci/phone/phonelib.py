"""Small driver for an emulated phone: finds buttons by their visible Chinese text, takes a picture after every step.

Used by the walk scripts in this folder. Standard library + Pillow only. Everything is written to $OUT:
NN_name.jpg (screenshot, half size), NN_name.txt (texts on screen), log.txt, crash.txt."""
import io, os, re, subprocess, sys, time, xml.etree.ElementTree as ET

PKG = "com.tabitalk.app"
CLS = "nie.translator.rtranslator."
OUT = os.environ.get("OUT", "out")
os.makedirs(OUT, exist_ok=True)
_n = [0]
results = []          # (ok, name, detail)


def adb(*a, timeout=60, binary=False):
    try:
        r = subprocess.run(["adb", *a], capture_output=True, timeout=timeout)
    except subprocess.TimeoutExpired:
        return b"" if binary else ""
    return r.stdout if binary else (r.stdout.decode("utf-8", "replace") + r.stderr.decode("utf-8", "replace"))


def sh(cmd, timeout=60):
    return adb("shell", cmd, timeout=timeout)


def log(*a):
    s = time.strftime("%H:%M:%S ") + " ".join(str(x) for x in a)
    print(s, flush=True)
    with open(os.path.join(OUT, "log.txt"), "a", encoding="utf-8") as f:
        f.write(s + "\n")


class Node:
    def __init__(self, e):
        g = e.attrib
        self.text, self.desc, self.id = g.get("text", ""), g.get("content-desc", ""), g.get("resource-id", "").split("/")[-1]
        self.cls = g.get("class", "").split(".")[-1]
        self.click, self.enabled, self.checked = g.get("clickable") == "true", g.get("enabled") == "true", g.get("checked") == "true"
        self.scroll = g.get("scrollable") == "true"
        self.pkg = g.get("package", "")
        self.b = tuple(int(x) for x in re.findall(r"-?\d+", g.get("bounds", "0,0,0,0")))[:4]

    @property
    def label(self):
        return self.text or self.desc

    @property
    def center(self):
        return (self.b[0] + self.b[2]) // 2, (self.b[1] + self.b[3]) // 2


def dump():
    for _ in range(5):
        raw = adb("exec-out", "uiautomator", "dump", "/dev/tty", timeout=40)
        i, j = raw.find("<?xml"), raw.rfind("</hierarchy>")
        if i >= 0 and j > 0:
            try:
                return [Node(e) for e in ET.fromstring(raw[i:j + 12]).iter("node")]
            except ET.ParseError:
                pass
        time.sleep(1.5)
    return []


def find(pat, nodes=None):
    nodes = dump() if nodes is None else nodes
    rx = re.compile(pat)
    hits = [n for n in nodes if (n.text and rx.search(n.text)) or (n.desc and rx.search(n.desc)) or n.id == pat]
    hits.sort(key=lambda n: (len(n.label), not n.click))
    return hits[0] if hits else None


def wait(pat, secs=20):
    end = time.time() + secs
    while True:
        n = find(pat)
        if n or time.time() > end:
            return n
        time.sleep(1)


def tap(pat, secs=10, scroll=True, optional=False):
    n = wait(pat, 2 if scroll else secs)
    if not n and scroll:
        for _ in range(6):
            swipe_up()
            n = find(pat)
            if n:
                break
    if not n:
        if not optional:
            check(False, "找不到按钮：" + pat)
        return None
    x, y = n.center
    sh(f"input tap {x} {y}")
    time.sleep(1.2)
    return n


def swipe_up():
    sh("input swipe 600 1900 600 900 350"); time.sleep(0.8)


def swipe_down():
    sh("input swipe 600 900 600 2100 350"); time.sleep(0.8)


def back():
    sh("input keyevent 4"); time.sleep(1)


def watch_log():
    """The app's own log and the system's word on its processes and services, written while the walk goes on."""
    f = open(os.path.join(OUT, "app.log"), "w", encoding="utf-8")
    subprocess.Popen("adb logcat -v time | grep --line-buffered -iE 'tabitalk|rtranslator|HyFast|download|AndroidRuntime|lowmemory|am_kill|ANR in'", shell=True, stdout=f, stderr=subprocess.DEVNULL)


def shot(name):
    from PIL import Image
    _n[0] += 1
    base = os.path.join(OUT, f"{_n[0]:02d}_{re.sub(r'[^0-9A-Za-z_\-一-鿿]+', '-', name)}")
    png = adb("exec-out", "screencap", "-p", binary=True)
    try:
        im = Image.open(io.BytesIO(png)).convert("RGB")
        im.resize((im.width // 2, im.height // 2), Image.LANCZOS).save(base + ".jpg", quality=82)
    except Exception as e:
        log("screenshot failed", name, e)
    nodes = dump()
    with open(base + ".txt", "w", encoding="utf-8") as f:
        for n in nodes:
            if n.label:
                f.write(f"{'*' if n.click else ' '} {n.b} {n.cls} {n.label!r}\n")
    return nodes


def check(ok, name, detail=""):
    results.append((bool(ok), name, detail))
    log("OK  " if ok else "FAIL", name, detail)
    if not ok:
        shot("FAIL-" + name[:30])
    return ok


def crashes():
    """Crashes of our app only: the emulator's own radio service dies now and then."""
    raw = adb("logcat", "-b", "crash", "-d", "-v", "time", timeout=30)
    pids = set(re.findall(r"\(\s*(\d+)\).*(?:" + re.escape(PKG) + "|rtranslator)", raw))
    return "\n".join(l for l in raw.split("\n") if any(re.search(rf"\(\s*{p}\)", l) for p in pids))


def focus():
    m = re.search(r"mCurrentFocus=.*?(\S+/\S+)}", sh("dumpsys window | grep mCurrentFocus"))
    return m.group(1) if m else ""


def start(activity, extra=""):
    """Open one screen directly (needs `adb root`, the screens are not exported)."""
    r = sh(f"am start -W -n {PKG}/{CLS}{activity} {extra}")
    time.sleep(2)
    return r


def alive():
    return sh(f"pidof {PKG}").strip()


def finish():
    c = crashes()
    with open(os.path.join(OUT, "crash.txt"), "w", encoding="utf-8") as f:
        f.write(c)
    adb_log = adb("logcat", "-d", "-v", "time", "-t", "4000", timeout=60)
    with open(os.path.join(OUT, "logcat.txt"), "w", encoding="utf-8") as f:
        f.write(adb_log)
    bad = [r for r in results if not r[0]]
    with open(os.path.join(OUT, "result.txt"), "w", encoding="utf-8") as f:
        for ok, n, d in results:
            f.write(("OK   " if ok else "FAIL ") + n + ("  " + d if d else "") + "\n")
        f.write(f"\n{len(results) - len(bad)}/{len(results)} ok\n")
    return len(bad)
