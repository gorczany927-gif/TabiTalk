"""One long walk of a new user: first download (with the network cut in the middle), all models, then airplane mode and every feature."""
import subprocess
from phonelib import *


def net(on):
    for x in ("wifi", "data"): sh(f"svc {x} {'enable' if on else 'disable'}")
    log("network", on)


def texts(): return " ".join(n.text for n in dump())


def wait_for(pat, secs, every=10, note=""):
    t0 = time.time(); last = ""
    while time.time() - t0 < secs:
        s = texts()
        if re.search(pat, s): return s
        if s != last: log(note, int(time.time() - t0), s[-170:].replace("\n", " ")); last = s
        time.sleep(every)
    return ""


MODE = os.environ.get("RUN_NAME", "trip")   # trip: the network is cut while downloading, then photos; use: everything else
CUT = MODE != "use"
watch_log()
sh(f"am start -W -n {PKG}/{CLS}LoadingActivity"); time.sleep(5); shot("欢迎")
t0 = time.time(); tap("开始下载"); time.sleep(6); shot("第1步")
if CUT:
    def part():
        n = sh(f"stat -c %s /data/data/{PKG}/files/Translation/HY-MT3.zip.part 2>/dev/null").strip()
        return int(n) if n.isdigit() else 0
    end = time.time() + 900
    while part() < 500_000_000 and time.time() < end: time.sleep(0.5)
    net(False); wait_for("自动接着下", 40, 3, "cut"); had = part(); shot("第2步断网"); check("自动接着下" in texts(), "断网后自动重试的提示", texts()[-80:])
    time.sleep(8); net(True); low = had
    for _ in range(40): time.sleep(1); now = part(); low = min(low, now or had)
    check(had > 400_000_000 and low >= had and (part() > had or part() == 0), "断网后从断点接着下，不从头来", f"{had // 1000000} MB → {part() // 1000000} MB")
    shot("第2步-又连上")
else:
    # the phone lies on the table with the screen off, as it would for a long download
    sh("input keyevent 223"); time.sleep(150); sh("input keyevent 224; wm dismiss-keyguard"); time.sleep(2); a = texts(); shot("锁屏150秒后")
    check("第 2 步" in a or "HomeActivity" in focus(), "锁屏时第 1 步下完自动进第 2 步", a[-60:])
    sh("input keyevent 223"); time.sleep(60); sh("input keyevent 224; wm dismiss-keyguard"); time.sleep(2)
    m = lambda t: float((re.findall(r"([\d.]+) / ", t) or ["9"])[-1])
    b = texts(); check(m(b) > m(a) or "HomeActivity" in focus(), "锁屏时下载在继续", f"{m(a)} → {m(b)}")
t1 = time.time()
while time.time() - t1 < 2400 and "HomeActivity" not in focus():
    log("step2", int(time.time() - t1), texts()[-120:].replace("\n", " ")); time.sleep(20)
check("HomeActivity" in focus(), "下完自动进首页", f"{time.time()-t0:.0f}s"); time.sleep(3); shot("首页")
tap("去下载"); time.sleep(1); shot("离线准备"); tap("全部下载")
if CUT:
    time.sleep(12); net(False); time.sleep(14); swipe_up(); shot("离线准备断网"); check("自动重试" in texts() or "网络断了" in texts(), "离线准备断网提示", ""); swipe_down(); net(True)
t1 = time.time()
while time.time() - t1 < 1500:
    d = dump(); n = [x for x in d if x.text.startswith(("正在下载，还剩", "正在安装", "全部下载"))]
    if d and not n: break
    if not n: continue
    log("prep", n[0].text); time.sleep(12)
check(time.time() - t1 < 1500, "全部模型下完", f"{time.time()-t1:.0f}s"); shot("离线准备完成")
sh(f"cd /data/data/{PKG}/files && du -sh . tabitalk/*"); log(sh(f"du -sh /data/data/{PKG}/files /data/data/{PKG}/files/tabitalk/*"))
back(); shot("首页-齐全")

# from here on: airplane mode, app restarted
sh("cmd connectivity airplane-mode enable"); time.sleep(3)
for p in ("CAMERA", "RECORD_AUDIO"): sh(f"pm grant {PKG} android.permission.{p}")
sh(f"am force-stop {PKG}"); time.sleep(1); t0 = time.time()
sh(f"am start -W -n {PKG}/{CLS}LoadingActivity"); 
while "HomeActivity" not in focus() and time.time() - t0 < 60: time.sleep(0.5)
log("cold start", round(time.time() - t0, 1), "s"); time.sleep(20)
log(sh(f"dumpsys meminfo {PKG} | grep -E 'TOTAL|Native Heap|Dalvik Heap'"))
here = os.path.dirname(os.path.abspath(__file__))
REAL = ["zangi_menu", "ticket_machine", "vertical_sink"]      # few lines each: the translator is slow without a phone's processor
photos = [("dense_menu", "app/src/main/assets/selfcheck/dense_menu.jpg")] + ([(n, f"ci/realset/imgs/{n}.jpg") for n in REAL] if CUT else [])
sh(f"mkdir -p /data/data/{PKG}/cache/temporary_images; chmod 777 /data/data/{PKG}/cache/temporary_images")
for name, f in photos:
    adb("push", os.path.join(here, "../..", f), "/data/local/tmp/p.jpg")
    sh(f"cp /data/local/tmp/p.jpg /data/data/{PKG}/cache/temporary_images/{name}.jpg; chmod 666 /data/data/{PKG}/cache/temporary_images/{name}.jpg; restorecon -R /data/data/{PKG}/cache; chown $(stat -c %u:%g /data/data/{PKG}/cache) /data/data/{PKG}/cache/temporary_images/{name}.jpg")
    start("tabitalk.PhotoTranslateActivity", f"--es image_file /data/data/{PKG}/cache/temporary_images/{name}.jpg")
    s = wait_for("完成：|出错了|没有找到文字|内存不够", 400, 4, "photo"); shot("拍照-" + name)
    check("完成：" in s, "断网拍照翻译 " + name, (re.findall("完成：[^。]*", s) or [s[-80:]])[0])
    if name == "dense_menu":
        sh("settings put system accelerometer_rotation 0; settings put system user_rotation 1"); time.sleep(3); shot("拍照-横屏")
        check("完成：" in texts(), "转成横屏结果还在"); sh("settings put system user_rotation 0"); time.sleep(3)
        check("完成：" in texts(), "转回来结果还在")
        tap("^唐揚げ定食", scroll=False); time.sleep(1.5); shot("拍照-点一行"); check(find("读日语"), "点一行：圈出位置，出现读日语和放大")
        tap("^放大$", scroll=False); time.sleep(1.5); shot("拍照-放大"); check(find("读中文"), "放大：大字、两种朗读"); back()
        tap("看原文", scroll=False); time.sleep(1); shot("拍照-看原文"); tap("看译文", scroll=False)
        # round 7: put dishes on the order, look at it, hand it to the staff
        plus = lambda: [n for n in dump() if n.desc.startswith("点一份") and n.click]
        for _ in range(6): swipe_down()
        a = plus(); check(len(a) >= 2, "菜单每行有＋", str([n.desc for n in a])[:160])
        for _ in range(2): sh("input tap %d %d" % a[0].center); time.sleep(1.5)
        a = plus(); sh("input swipe 600 1700 600 1500 300"); time.sleep(1); a = plus(); sh("input tap %d %d" % a[1].center); time.sleep(1)       # the list is lower now
        shot("点菜-选了三份"); check("已点 3 份" in texts(), "点了三份，底部有合计", texts()[-120:])
        sh("settings put system user_rotation 1"); time.sleep(3); check("已点 3 份" in texts(), "横屏后点的菜还在"); shot("点菜-横屏"); sh("settings put system user_rotation 0"); time.sleep(3)
        tap("给店员看", scroll=False); time.sleep(5); s = texts(); shot("点菜单"); check("注文をお願いします" in s and "二つ" in s and "一つ" in s and "合计" in s, "点菜单：日语菜名、数量、合计", s[:200])
        tap("売り切れがあります"); time.sleep(1); shot("点菜单-卖完了"); d = [n for n in dump() if n.click and "2 份" in n.desc]
        if d: sh("input tap %d %d" % d[0].center); time.sleep(2)
        s = texts(); shot("点菜单-划掉"); check("卖完了" in s and "売切" in s, "店员点卖完的菜，中文显示卖完了", s[:200])
        tap("^水$"); time.sleep(1); shot("点菜单-加要求"); tap("过敏…"); time.sleep(1); shot("点菜单-过敏"); tap("^花生$", scroll=False); time.sleep(1)
        for _ in range(4): swipe_down()
        s = texts(); shot("点菜单-齐全"); check("ピーナッツアレルギーがあります" in s and "お水をお願いします" in s, "要求和过敏写在点菜单上", s[:260])
        tap("入っている料理があります"); time.sleep(1); d = [n for n in dump() if n.click and "1 份" in n.desc]
        if d: sh("input tap %d %d" % d[0].center); time.sleep(2)
        shot("点菜单-有过敏食材"); check("里有你过敏的东西" in texts(), "店员点出含过敏食材的菜")
        sh("settings put system user_rotation 1"); time.sleep(3); shot("点菜单-横屏"); check("ピーナッツ" in texts(), "点菜单转成横屏还在"); sh("settings put system user_rotation 0"); time.sleep(3)
        back(); check("已点 1 份" in texts(), "回到照片，份数一致", texts()[-120:])
        sh("settings put system font_scale 1.3; cmd uimode night yes"); time.sleep(4); start("tabitalk.OrderActivity"); shot("点菜单-大字深色"); swipe_up(); shot("点菜单-大字深色-下"); check("注文をお願いします" in texts() or "顺便说一句" in texts(), "点菜单大字深色"); back()
        sh("settings put system font_scale 1.0; cmd uimode night no"); time.sleep(4); shot("拍照-点菜后")
    back()
start("tabitalk.HistoryActivity"); shot("历史"); check("拍照翻译" in texts(), "历史里有记录"); back()
if CUT:
    # the user refuses camera and microphone: every page must stay open and say what to do
    for p in ("CAMERA", "RECORD_AUDIO"): sh(f"pm revoke {PKG} android.permission.{p}")
    for page, button, name in (("LiveCameraActivity", None, "实时取景"), ("PhotoTranslateActivity", "^拍照$", "拍照翻译"), ("ListenActivity", "开始收听", "收听"), ("ConversationActivity", "我说中文", "对话")):
        start("tabitalk." + page); time.sleep(3)
        if button: tap(button, scroll=False); time.sleep(3)
        asked = find("permission_deny_button|permission_deny_and_dont_ask_again_button|^不允许$|^拒绝$"); shot(name + "-要权限")
        if asked: sh("input tap %d %d" % asked.center); time.sleep(3)
        shot(name + "-不给权限"); check(re.search("没有(相机|麦克风)权限|相机权限没打开", texts()), name + "：不给权限时说明怎么办", texts()[:120]); back()
    for p in ("CAMERA", "RECORD_AUDIO"): sh(f"pm grant {PKG} android.permission.{p}")
    # Android throws the app away in the background: it must come back without a crash
    start("tabitalk.HomeActivity"); sh("input keyevent 3"); time.sleep(3); sh(f"am kill {PKG}"); time.sleep(2)
    log("killed", not alive()); sh(f"am start -W -n {PKG}/{CLS}LoadingActivity"); time.sleep(8); check("HomeActivity" in focus(), "被系统关掉后能重新打开", focus())
    check(not crashes().strip(), "没有闪退", crashes()[:400])
    sys.exit(finish() and 1)
start("tabitalk.LiveCameraActivity"); time.sleep(12); shot("实时取景"); check("LiveCamera" in focus() and not re.search("打不开相机|出错", texts()), "实时取景打开相机", texts()[:60]); back()
start("tabitalk.ConversationActivity"); time.sleep(5); shot("对话"); tap("请慢一点说", scroll=False); time.sleep(8); shot("对话-请慢一点说")
tap("我说中文", scroll=False); time.sleep(2); shot("对话-正在听"); s = wait_for("没听到说话|没听清|你说：(?!请慢一点说)", 60, 3, "mic"); shot("对话-没听到")
check(s, "没人说话时会自己停下并说明", s[-60:]); back()
start("tabitalk.ListenActivity"); tap("开始收听", scroll=False); time.sleep(8); shot("收听中"); check(find("^停止$"), "收听开始了", texts()[:90])
sh("input keyevent 3"); time.sleep(30); check(alive() and "ListenService" in sh(f"dumpsys activity services {PKG}"), "切到后台 30 秒收听还在")
start("tabitalk.ListenActivity"); tap("^停止$", scroll=False); shot("收听停止"); back()
# round 6: type a sentence, look at what the other person understands, correct it; a phrase with a blank and an answer
start("tabitalk.TextTranslateActivity", "--es text '我们两个人不要放葱'"); s = wait_for("对方看到的意思|翻译出错|没有译出来", 240, 4, "text"); shot("文字翻译-结果"); check("对方看到的意思" in texts(), "文字翻译：译文下面有“对方看到的意思”", s[-120:])
tap("给对方看", scroll=False); time.sleep(6); shot("给对方看大字"); check(find("^はい$"), "大字页有对方回答的按钮"); tap("^あります$", scroll=False); time.sleep(3); shot("对方回答"); check("对方回答：有" in texts(), "对方点了回答，显示中文"); back(); back()
start("tabitalk.PhraseBookActivity"); time.sleep(2); shot("常用语"); tap("搜一句", scroll=False); sh("input text wifi"); time.sleep(1); sh("input keyevent 62"); time.sleep(2); shot("常用语-搜索"); check("Wi-Fi 密码是什么" in texts(), "常用语能搜到", texts()[:160]); back()
start("tabitalk.PhraseBookActivity"); tap("^餐厅$", scroll=False); time.sleep(1); tap("^这个请给我"); time.sleep(4); tap("^三个$", scroll=False); time.sleep(3); shot("常用语-换数量"); check("三つ" in texts(), "点一下换数量", texts()[:120]); back()
start("tabitalk.PhraseBookActivity"); time.sleep(2); shot("常用语-最近用过"); check("最近用过" in texts() and "三个" in texts(), "最近用过的排在最前"); back()
# the pages that came from upstream, in the app's colours
for button, name in (("文字翻译", "文字翻译"), ("自动对讲", "自动对讲"), ("^设置$", "设置")):
    start("tabitalk.HomeActivity"); tap(button); time.sleep(12); shot(name); page = texts(); check("HomeActivity" not in focus() and alive(), name + "：能打开", focus().split(".")[-1]); check("Japanese" not in page, name + "：没有英文的语言名", page[:100]) if name != "设置" else None; back(); time.sleep(1)
start("tabitalk.DepartureCheckActivity"); tap("开始检查", scroll=False)
s = wait_for("全部通过|项需要处理", 420, 6, "departure"); shot("出发检查-上"); swipe_up(); shot("出发检查-中"); swipe_up(); shot("出发检查-下")
check(s, "出发检查跑完", (re.findall("全部通过|\\d+ 项需要处理", s) or [""])[0]); back()
start("tabitalk.SelfCheckActivity"); tap("实机测试", scroll=False)
s = wait_for("点“复制报告”，粘贴", 2700, 20, "device"); shot("实机测试完成"); check(s, "实机测试跑完")
with open(os.path.join(OUT, "devicetest.txt"), "w", encoding="utf-8") as f: f.write("\n".join(n.text for n in dump() if len(n.text) > 60))
log(sh(f"dumpsys meminfo {PKG} | grep -E 'TOTAL|Native Heap'"))
sh(f"am kill {PKG}")
check(not crashes().strip(), "没有闪退", crashes()[:400])
finish()
