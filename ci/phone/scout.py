"""First look: does the real APK start on an emulated Android 12 phone, and what does a new user see?"""
import re, time
from phonelib import *

log("abis", sh("getprop ro.product.cpu.abilist").strip(), "sdk", sh("getprop ro.build.version.sdk").strip(), sh("cat /proc/meminfo | head -2"))
sh(f"am start -W -n {PKG}/{CLS}LoadingActivity"); time.sleep(6)
shot("first-launch"); check(alive(), "应用启动", focus())
tap("^继续$|^下一步$|buttonConfirm"); shot("after-notice")
tap("cancel_button|^取消$|稍后", optional=True, scroll=False); shot("user-data")
tap("input_name", optional=True); sh("input text Lin"); back(); shot("name-typed")
n = find("checkBoxPrivacy"); 
if n: sh("input tap %d %d" % n.center)
time.sleep(1); shot("privacy-ticked")
tap("buttonConfirm|^继续$|^下一步$"); time.sleep(3); shot("download")
t0 = time.time()
while time.time() - t0 < 1200:
    ns = dump(); s = " ".join(x.text for x in ns)
    log("dl", int(time.time() - t0), s[:160].replace("\n", " "))
    if "GB" not in s and "下载" not in s[:400] or "HY" in s: break
    time.sleep(20)
shot("model-manager"); swipe_up(); shot("model-manager-2")
check(alive(), "第一次下载完成", focus())
for a in ("HomeActivity", "PhotoTranslateActivity", "LiveCameraActivity", "ListenActivity", "ConversationActivity", "PhraseBookActivity",
          "HistoryActivity", "OfflinePrepActivity", "SelfCheckActivity", "DepartureCheckActivity"):
    start("tabitalk." + a); time.sleep(2); shot(a); check(a in focus() or "ermission" in focus(), "打开 " + a, focus())
    if a in ("HomeActivity", "OfflinePrepActivity", "SelfCheckActivity"): swipe_up(); shot(a + "-2")
    while "ermission" in focus():
        tap("仅限这一次|使用该应用时|While using|Only this time|允许|Allow", scroll=False); shot(a + "-granted")
    back()
finish()
