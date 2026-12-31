"""A phone with nothing downloaded: every screen must open, say in one sentence what is missing and offer the button that gets it."""
from phonelib import *
SCREENS = [("HomeActivity", "首页", "去下载"), ("PhotoTranslateActivity", "拍照翻译", "去下载"), ("LiveCameraActivity", "实时取景", "去下载"),
           ("ListenActivity", "收听", "开始收听"), ("ConversationActivity", "对话", "我说中文"), ("PhraseBookActivity", "常用语", "餐厅"),
           ("HistoryActivity", "历史", "还没有记录"), ("OfflinePrepActivity", "离线准备", "全部下载"), ("SelfCheckActivity", "一键自检", "开始自检"),
           ("DepartureCheckActivity", "出发检查", "开始检查")]
watch_log()
sh(f"am start -W -n {PKG}/{CLS}LoadingActivity"); time.sleep(5)
shot("第一次打开"); check(find("开始下载"), "第一次打开有“开始下载”")
for a, name, need in SCREENS:
    start("tabitalk." + a); shot(name)
    check(a in focus() and find(need), f"{name}：能打开，有“{need}”", focus().split(".")[-1])
    if a in ("HomeActivity", "OfflinePrepActivity"): swipe_up(); shot(name + "-下半")
    back()
# the button really leads to the download page
start("tabitalk.LiveCameraActivity"); tap("去下载", scroll=False); check("OfflinePrep" in focus(), "实时取景 → 去下载 → 离线准备"); 
check(find("中日翻译"), "离线准备里有中日翻译模型", texts()[:80] if "texts" in globals() else ""); back()
start("tabitalk.HomeActivity"); tap("检查和测试"); time.sleep(1); shot("首页-检查和测试"); check(find("一键自检") and find("出发检查"), "首页 → 检查和测试 → 三个选择"); back(); back()
# larger text and dark mode
sh("settings put system font_scale 1.3"); sh("cmd uimode night yes"); time.sleep(3)
for a, name, _ in SCREENS[:6] + SCREENS[7:8]:
    start("tabitalk." + a); shot(name + "-大字深色"); back()
check(not crashes().strip(), "没有闪退", crashes()[:300])
finish()
