"""Builds app/src/main/assets/heard/{pinyin,words_zh}.tsv for HeardChinese (words the recogniser wrote with other characters of the same sound).
pinyin.tsv: syllable without tone, characters that can be read so (the 5000 most used). words_zh.tsv: travel word, its syllables, and the real words that sound
the same and must stay (from jieba's frequencies). Needs pypinyin (MIT) and jieba (MIT); only their data goes into the app."""
import os, collections, jieba
from pypinyin import pinyin, lazy_pinyin, Style
H = os.path.dirname(os.path.abspath(__file__)); OUT = H + "/../../app/src/main/assets/heard"; os.makedirs(OUT, exist_ok=True)
WORDS = """炸鸡 香菜 味噌 味噌汤 乌冬 乌冬面 荞麦面 天妇罗 拉面 豚骨 豚骨拉面 叉烧 叉烧面 溏心蛋 温泉蛋 生鸡蛋 玉子烧 章鱼烧 大阪烧 文字烧 寿喜烧 寿喜锅 涮涮锅 关东煮 鳗鱼饭 牛肉饭 牛丼 亲子丼 猪排饭 炸猪排 咖喱饭 咖喱猪排
饭团 刺身 生鱼片 三文鱼 金枪鱼 海胆 扇贝 牡蛎 毛豆 纳豆 梅酒 清酒 生啤 生啤酒 乌龙茶 抹茶 抹茶冰淇淋 冰淇淋 苏打水 威士忌 芥末 酱油 辣椒 花生 荞麦 麸质 乳制品 鸡蛋 虾 螃蟹 贝类 海鲜 猪肉 牛肉 鸡肉 羊肉 素食 白饭 米饭 小碗 筷子 勺子 叉子 吸管 湿巾 餐巾纸 儿童椅
淀屋桥 心斋桥 日本桥 御堂筋线 难波 梅田 天王寺 道顿堀 黑门市场 通天阁 大阪城 新大阪 环球影城 马里奥 哈利波特 秋叶原 浅草 浅草寺 上野 新宿 涩谷 银座 池袋 原宿 筑地 台场 晴空塔 东京塔 明治神宫 中央线 山手线 京都 奈良 神户 关西机场 成田机场 羽田机场
新干线 地铁站 电车 末班车 首班车 换乘 检票口 闸机 站台 自由席 指定席 对号座 靠窗 靠过道 补票 西瓜卡 交通卡 储物柜 寄存行李 行李箱 出租车 机场大巴 登机口 登机牌 护照 签证 海关 免税 免税店 退税 小票 收据 发票 刷卡 支付宝 微信支付 现金 零钱 换钱 充电宝 充电器 充电线 转换插头 电话卡 无线网 密码
手办 扭蛋 限定 限量 未拆封 保质期 试衣间 试穿 尺码 打折 含税 包装 购物袋 塑料袋 退货 换货 退房 入住 前台 房卡 双床房 大床房 吹风机 牙刷 毛巾 拖鞋 空调 暖气 热水 早餐 温泉 大浴场 洗衣机 叫醒服务
感冒药 退烧药 止痛药 止泻药 肠胃药 晕车药 创可贴 口罩 过敏 青霉素 发烧 拉肚子 肚子疼 头疼 牙疼 喉咙疼 救护车 急救 报警 警察 派出所 钱包 走散 洗手间 厕所 快速通票 过山车 排队 队尾 整理券 花车巡游 演出 烟花""".split()
# two characters of the same sound turn up across the edge of two ordinary words (不含|说话 sounds like 含税): only words with a rare sound
TWO = set("炸鸡 难波 涩谷 浅草 纳豆 海胆 抹茶 味噌 拉面 签证 免税 退税 刷卡 芥末 叉烧".split())
jieba.initialize(); freq = jieba.dt.FREQ
chars = sorted({w for w in freq if len(w) == 1 and "一" <= w <= "鿿"}, key=lambda c: -freq.get(c, 0))[:5500]
for w in WORDS:
    for c in w:
        if c not in chars: chars.append(c)
by = collections.defaultdict(list)
for c in chars:
    for s in set(pinyin(c, style=Style.NORMAL, heteronym=True)[0]): by[s].append(c)
open(OUT + "/pinyin.tsv", "w", encoding="utf-8").write("".join(f"{s}\t{''.join(v)}\n" for s, v in sorted(by.items())))
same = collections.defaultdict(list)
for w, f in freq.items():
    if f >= 8 and 2 <= len(w) <= 4 and all("一" <= c <= "鿿" for c in w): same[" ".join(lazy_pinyin(w))].append(w)
rows = []
for w in dict.fromkeys(WORDS):
    if len(w) < 2 or len(w) == 2 and w not in TWO: continue
    p = " ".join(lazy_pinyin(w)).replace("wei ceng", "wei zeng"); keep = [x for x in same.get(p, []) if x != w] + {"拉面": ["辣面"], "炸鸡": ["闸机"], "叉烧": ["茶烧"]}.get(w, [])
    rows.append(f"{w}\t{p}\t{' '.join(keep)}")
open(OUT + "/words_zh.tsv", "w", encoding="utf-8").write("# travel word, how it sounds, real words of the same sound that stay as they are (made by ci/heard/make_sounds.py)\n" + "\n".join(rows) + "\n")
print(len(rows), "words", len(chars), "characters", len(by), "syllables")
