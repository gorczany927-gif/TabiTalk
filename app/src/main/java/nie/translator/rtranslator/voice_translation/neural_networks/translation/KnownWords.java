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
 * (AppEval -Dbare=true, ci/blind8/words), and only verbs and everyday words were
 * taken: names of things came out right once and wrong the next time (充电宝 as a charger, 创可贴 as a bandage, 明後日 as tomorrow). The old model still gets them.
 */
final class KnownWords {
    private KnownWords() { }

    static final Set<String> ZH = new HashSet<>(Arrays.asList((""
            + "分开付 分开结账 刷卡 发烧 后备箱 头晕 嗓子疼 堵车 别放 帮我拍 想吐 恶心 拉肚子 找不着 找零 换乘 换货 打扫房间 插队 改签 晕倒 退房 退货 迷路 被偷 机洗 干洗 来例假 流鼻血 漏水 忌口 微辣 合影 "
            + "寄到 超重 免税 入住 空调 厕所 洗手间 米饭 小偷 买单 积分 相机 红绿灯 含税 单程 蟑螂 虫子 螃蟹 虾 烟花 救护车 ").trim().split(" ")));

    static final Set<String> JA = new HashSet<>(Arrays.asList((""
            + "ご了承ください あっさり お会計 お勘定 お箸 ご一緒 別々 セルフサービス チェックアウト マスク 混んで かまへん さっぱり 並盛 大盛り 店内 布団 刺身 使い捨て 割り込み 記入 試着 ").trim().split(" ")));
}
