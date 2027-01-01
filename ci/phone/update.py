"""The owner's phone: the previous release with every model on it, then the new version installed over it.
Nothing may be asked again, nothing may be downloaded again, no model may be lost. $NEW is the new APK; the old one is installed."""
from phonelib import *
F = f"/data/data/{PKG}/files"


def files():
    """Every model file with its size, except what is rewritten while the app runs."""
    out = sh(f"cd {F} && find . -type f -size +200k -exec stat -c '%s %n' {{}} +", timeout=120)
    return {l.split(" ", 1)[1]: int(l.split(" ", 1)[0]) for l in out.split("\n") if re.match(r"\d+ \./", l) and not re.search(r"_g\d+\.onnx$", l)}   # the graphs come with the app and are replaced


def texts(): return " ".join(n.text for n in dump())


watch_log()
log("old", re.findall(r"version(?:Name|Code)=\S+", sh(f"dumpsys package {PKG}")))
# the previous release downloads both parts by itself, then opens its home screen
sh(f"am start -W -n {PKG}/{CLS}LoadingActivity"); time.sleep(5); tap("开始下载"); shot("旧版-下载"); t0 = time.time()
while time.time() - t0 < 2400 and "HomeActivity" not in focus(): time.sleep(15); log("old", int(time.time() - t0), texts()[-90:].replace("\n", " "))
check("HomeActivity" in focus(), "旧版：两部分下完进首页", f"{time.time()-t0:.0f}s"); shot("旧版-首页")
start("tabitalk.OfflinePrepActivity"); tap("全部下载"); t0 = time.time()
while time.time() - t0 < 1500:
    d = dump()
    if d and not [x for x in d if x.text.startswith(("正在下载，还剩", "正在安装", "全部下载"))] and not sh(f"ls {F}/tabitalk/*.download {F}/tabitalk/*.part 2>/dev/null").strip(): break
    time.sleep(10)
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
while time.time() - t0 < 500 and not re.search("完成：|出错", s): time.sleep(4); s = texts()
shot("新版-断网拍照"); check("完成：" in s, "新版：断网拍照翻译", (re.findall("完成：[^。]*", s) or [s[-80:]])[0])
# the owner chooses the newer translation model: download, use, go back, return, delete the old one
# answers of either model are remembered while the app runs, so going back is tried on a photograph that model has not seen
for q in ("vertical_sink",):
    adb("push", os.path.join(here, f"../realset/imgs/{q}.jpg"), "/data/local/tmp/q.jpg")
    sh(f"cp /data/local/tmp/q.jpg {C}/{q}.jpg; chown $(stat -c %u:%g /data/data/{PKG}/cache) {C}/{q}.jpg; chmod 666 {C}/{q}.jpg; restorecon -R {C}")


def opened(): return re.findall(r"HyFast (hymt\w+?)_g", sh("logcat -d -s performance_init:I translator:E", timeout=60))


def translate_seen(name, model, photo="p"):
    n = len(opened())
    start("tabitalk.PhotoTranslateActivity", f"--es image_file {C}/{photo}.jpg"); t0 = time.time(); s = ""
    while time.time() - t0 < 500 and not re.search("完成：|出错", s): time.sleep(4); s = texts()
    shot(name); check("完成：" in s, name, (re.findall("完成：[^。]*", s) or [s[-80:]])[0]); back()
    if model: got = opened(); check(len(got) > n and got[-1] == model, name + "：真的换了模型", " ".join(got[-4:]))
if not sh(f"ls {F}/Translation/HY-MT 2>/dev/null").strip():      # a release since v1.0.45 downloads the newer model at once: nothing to switch
    check(not crashes().strip(), "没有闪退", crashes()[:400])
    sys.exit(finish() and 1)
sh("cmd connectivity airplane-mode disable"); time.sleep(8); start("tabitalk.OfflinePrepActivity"); time.sleep(2); tap("^下载$|^继续$"); t0 = time.time()
while time.time() - t0 < 1500 and not find("可以换回或删除"):
    time.sleep(12)
    if int(time.time() - t0) % 60 < 14: log("new model", int(time.time() - t0), sh(f"du -sm {F}/tabitalk").split()[:1])
    if time.time() - t0 > 60 and find("^下载$|^继续$"): tap("^下载$|^继续$", optional=True)
    if sh(f"ls {F}/tabitalk/mt-hymt3 2>/dev/null").count("hymt3-") >= 4: start("tabitalk.OfflinePrepActivity")
check(find("可以换回或删除"), "新一代翻译模型下好了", f"{time.time()-t0:.0f}s"); shot("新一代-下好"); back()
sh("cmd connectivity airplane-mode enable"); time.sleep(2); translate_seen("新一代-断网拍照", "hymt3"); log(sh(f"ls -la {F}/tabitalk/mt-hymt3 {F}/Translation/HY-MT | tail -20"))
start("tabitalk.OfflinePrepActivity"); tap("旧一代"); time.sleep(1); shot("新旧选择"); tap("改用旧一代"); time.sleep(1); back(); translate_seen("换回旧一代", "hymt15", "vertical_sink")
start("tabitalk.OfflinePrepActivity"); tap("旧一代"); time.sleep(1); tap("删除旧一代"); time.sleep(1); shot("删除前再问"); tap("^删除$"); time.sleep(8); shot("删除旧一代后")
check(not sh(f"ls {F}/Translation/HY-MT 2>/dev/null").strip() and not find("旧一代"), "旧模型删掉了"); back(); translate_seen("只剩新一代", "hymt3", "vertical_sink")
sh(f"am force-stop {PKG}"); sh(f"am start -W -n {PKG}/{CLS}LoadingActivity"); time.sleep(12); check("HomeActivity" in focus() and not find("去下载"), "删掉旧模型后重开：直接进首页", focus())
# downloads that ended while the app was closed, before the first start was finished: straight home, no expert page
sh(f"am force-stop {PKG}"); P = f"/data/data/{PKG}/shared_prefs/default.xml"
sh(f"""sed -i 's/name="firstStart" value="false"/name="firstStart" value="true"/' {P}"""); log("first start again:", sh(f"grep -c 'firstStart. value=.true' {P}").strip())
sh(f"am start -W -n {PKG}/{CLS}LoadingActivity"); time.sleep(15); shot("新版-下载完才打开"); check("HomeActivity" in focus(), "模型在关着应用时下完：打开直接进首页", focus())
check(not crashes().strip(), "没有闪退", crashes()[:400])
finish()
