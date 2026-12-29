"""The owner's phone: the previous release with every model on it, then the new version installed over it.
Nothing may be asked again, nothing may be downloaded again, no model may be lost. $NEW is the new APK; the old one is installed."""
from phonelib import *
F = f"/data/data/{PKG}/files"


def files():
    """Every model file with its size, except what is rewritten while the app runs."""
    out = sh(f"cd {F} && find . -type f -size +200k -exec stat -c '%s %n' {{}} +", timeout=120)
    return {l.split(" ", 1)[1]: int(l.split(" ", 1)[0]) for l in out.split("\n") if re.match(r"\d+ \./", l)}


def texts(): return " ".join(n.text for n in dump())


watch_log()
log("old", re.findall(r"version(?:Name|Code)=\S+", sh(f"dumpsys package {PKG}")))
# The old version asked for a name first. Typing into that page does not work on this emulator, so the answer is stored the way the page stores it.
D = f"/data/data/{PKG}"
own = sh(f"stat -c %U {D}").strip()
sh(f"""mkdir -p {D}/shared_prefs; echo '<?xml version="1.0" encoding="utf-8" standalone="yes" ?><map><string name="name">Lin</string></map>' > {D}/shared_prefs/default.xml; chown -R {own}:{own} {D}/shared_prefs; chmod 771 {D}/shared_prefs; chmod 660 {D}/shared_prefs/default.xml; restorecon -R {D}/shared_prefs""")
sh(f"am start -W -n {PKG}/{CLS}LoadingActivity"); time.sleep(5)
tap("cancel_button|^取消$|稍后", optional=True, scroll=False)
shot("旧版-下载")
t0 = time.time()
while time.time() - t0 < 900 and not find("腾讯"): time.sleep(6)
check(find("腾讯"), "旧版：第一部分下完", f"{time.time()-t0:.0f}s"); shot("旧版-选翻译模型")
nodes = dump(); q = find("腾讯", nodes); row = [n for n in nodes if n.desc == "开始下载" and abs(n.b[1] - q.b[1]) < 260]
if row: x, y = row[0].center; sh(f"input tap {x} {y}")
time.sleep(5); shot("旧版-下载HY-MT"); t0 = time.time()
while time.time() - t0 < 1200:
    n = sh(f"ls {F}/Translation/ 2>/dev/null"); time.sleep(10)
    if "HY-MT.zip" not in n and "HY" in n and not find("正在解压|检查|校验|暂停"): break
shot("旧版-HY-MT下完"); log(sh(f"ls -la {F}/Translation {F}/Translation/*")[:900])
sh(f"am start -W -n {PKG}/{CLS}LoadingActivity"); time.sleep(8)
for _ in range(3):
    if "HomeActivity" in focus(): break
    d = dump(); q = find("腾讯", d); r = [n for n in d if n.cls == "RadioButton" and q and 0 <= q.b[1] - n.b[1] < 260]
    if r: sh("input tap %d %d" % r[0].center); time.sleep(2)
    tap("^应用$", optional=True); time.sleep(8); shot("旧版-选好模型")
shot("旧版-首页"); log(focus())
# the old version rewrites this page all the time, so its texts can't be read: tap by position, wait by the files
def tap_blue():
    """Taps the wide blue button (全部下载), wherever it is on the screen."""
    im = Image.open(io.BytesIO(adb("exec-out", "screencap", "-p", binary=True))).convert("RGB")
    rows = [y for y in range(200, im.height - 200, 10) if sum(b > 200 and r < 60 for r, g, b in (im.getpixel((x, y)) for x in range(100, im.width - 100, 20))) > 30]
    if rows: sh(f"input tap {im.width // 4} {rows[len(rows) // 2]}")
    return bool(rows)


from PIL import Image
start("tabitalk.OfflinePrepActivity"); time.sleep(2); hit = tap_blue()
for _ in range(8):
    if hit: break
    swipe_up(); hit = tap_blue()
time.sleep(10); log("全部下载 tapped:", hit, sh(f"ls {F}/tabitalk").split()); check(hit, "旧版：点到“全部下载”"); t0 = time.time(); calm = 0
while time.time() - t0 < 1200 and calm < 3:
    d = sh(f"ls {F}/tabitalk").split(); time.sleep(6)
    calm = calm + 1 if sum(x.startswith(("asr-", "ocr-", "tts-")) and "." not in x for x in d) >= 6 and not sh(f"find {F}/tabitalk -name '*.part' -o -name '*.download'").strip() else 0
shot("旧版-离线准备"); before = files(); log(len(before), "files", sum(before.values()) // 1000000, "MB"); check(len(before) >= 20, "旧版：模型都在", str(len(before)))
sh(f"am force-stop {PKG}")

# ---- the update, without any network
sh("cmd connectivity airplane-mode enable"); time.sleep(2)
r = adb("install", "-r", os.environ["NEW"], timeout=240); check("Success" in r, "新版直接装在旧版上面", r.strip()[-80:])
log("new", re.findall(r"version(?:Name|Code)=\S+", sh(f"dumpsys package {PKG}")))
sh(f"am start -W -n {PKG}/{CLS}LoadingActivity"); time.sleep(12); shot("新版-打开")
check("HomeActivity" in focus() and not find("去下载"), "新版：直接进首页，不要求重新下载", focus())
after = files(); lost = [k for k, v in before.items() if after.get(k) != v]
check(not lost, "模型文件一个不少、大小不变", f"{len(before)} → {len(after)} " + " ".join(lost)[:300])
start("tabitalk.OfflinePrepActivity"); shot("新版-离线准备"); s = texts(); swipe_up(); s += texts(); swipe_up(); s += texts(); shot("新版-离线准备-下半")
check("还没下载" not in s and "全部下载" not in s, "离线准备：全部显示已安装"); back()
here = os.path.dirname(os.path.abspath(__file__)); C = f"/data/data/{PKG}/cache/temporary_images"
adb("push", os.path.join(here, "../realset/imgs/toilet_paper.jpg"), "/data/local/tmp/p.jpg")
sh(f"mkdir -p {C}; cp /data/local/tmp/p.jpg {C}/p.jpg; chown -R $(stat -c %u:%g /data/data/{PKG}/cache) {C}; chmod 666 {C}/p.jpg; restorecon -R /data/data/{PKG}/cache")
start("tabitalk.PhotoTranslateActivity", f"--es image_file {C}/p.jpg"); t0 = time.time(); s = ""
while time.time() - t0 < 300 and not re.search("完成：|出错", s): time.sleep(4); s = texts()
shot("新版-断网拍照"); check("完成：" in s, "新版：断网拍照翻译", (re.findall("完成：[^。]*", s) or [s[-80:]])[0])
# downloads that ended while the app was closed, before the first start was finished: straight home, no expert page
sh(f"am force-stop {PKG}"); P = f"/data/data/{PKG}/shared_prefs/default.xml"
sh(f"""sed -i 's/name="firstStart" value="false"/name="firstStart" value="true"/' {P}"""); log("first start again:", sh(f"grep -c 'firstStart. value=.true' {P}").strip())
sh(f"am start -W -n {PKG}/{CLS}LoadingActivity"); time.sleep(15); shot("新版-下载完才打开"); check("HomeActivity" in focus(), "模型在关着应用时下完：打开直接进首页", focus())
check(not crashes().strip(), "没有闪退", crashes()[:400])
finish()
