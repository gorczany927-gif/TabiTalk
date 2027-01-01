/*
 * Copyright 2026 TabiTalk contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package nie.translator.rtranslator.voice_translation.neural_networks.translation;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Words of the tables that the new model translates rightly by itself. A hint it does not need is no help but a burden: it is copied as it
 * stands (別々に支払うでお願いします, ピーナッツアレルギーが入っていますか) and costs time. Found by asking without any hint
 * (AppEval -Dbare=true, ci/blind8/words). The old model still gets them.
 */
final class KnownWords {
    private KnownWords() { }

    static final Set<String> ZH = new HashSet<>(Arrays.asList((""
            + "三文鱼 中暑 买单 优先座 会员卡 保修 保质期 保险箱 儿童椅 充值 充电宝 免税 入住 分开付 分开结账 创可贴 别放 刷卡 前台 加床 包间 单程 卸妆油 厕所 去冰 发烧 合影 后备箱 含税 吹风机 嗓子疼 堵车 塑料袋 头晕 婴儿车 "
            + "孕妇 寄到 小偷 小样 小票 尺码 尿不湿 尿布 崴脚 帮我拍 干洗 床单 御守 微辣 忌口 快递 恶心 想吐 手办 手续费 打扫房间 托运行李 扭蛋 找不着 找零 抗生素 拉肚子 换乘 换货 插座 插线板 插队 摆渡车 改签 救护车 斑马线 "
            + "晕倒 暖气 朱印 机洗 来例假 棉签 止泻药 汇率 没拆封 洗手间 洗面奶 派出所 流鼻血 海关 消炎药 游乐设施 湿疹 漏水 烘干机 烟花 烫伤 热水壶 牛舌 现货 登机牌 盲盒 相机 眼药水 短信 礼品包装 积分 空腹 空调 米饭 "
            + "粉底 红绿灯 羽绒服 胃药 自拍杆 航站楼 色号 芥末 虫子 虾 螃蟹 蟑螂 被偷 试衣间 起步价 起球 超重 路口 身高限制 转换插头 迷路 退房 退货 遥控器 防晒霜 随身行李 靠过道 马桶 马桶堵了 验证码 ").trim().split(" ")));

    static final Set<String> JA = new HashSet<>(Arrays.asList((""
            + "ご了承ください あっさり うがい薬 おしぼり おむつ お一人様一点 お会計 お勘定 お忘れ物 お箸 お釣り かまへん ご一緒 さっぱり つけ麺 オートロック セルフサービス タイムセール チェックアウト マスク ラストオーダー レギュラー 並盛 交番 使い捨て "
            + "処方箋 別々 刺身 割り込み 変換プラグ 大盛り 女将 始発 安全バー 宛名 布団 席料 店内 手荷物 払い戻し 折り返し 明後日 最後尾 欠航 混んで 点検中 特急券 留守 目薬 相席 終電 絆創膏 落とし物 薬局 記入 試着 貸切風呂 賞味期限 "
            + "運休 運転を見合わせ 運転見合わせ 遺失届 遺失物 靴擦れ 食べ放題 駐輪場 高台 ").trim().split(" ")));
}
