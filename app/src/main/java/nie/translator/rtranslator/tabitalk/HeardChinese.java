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

package nie.translator.rtranslator.tabitalk;

/**
 * Words the recogniser writes with the wrong character of the same sound, where the words around leave no doubt: 赶时间 comes out
 * as 干时间, 发烧 as 发少. Only such pairs; everything else the owner corrects with a tap on the sentence. Measured on
 * ci/mt_testset (no sentence written correctly may change) and on spoken sentences in café noise (NOTES, round 6).
 */
final class HeardChinese {
    private HeardChinese() { }

    private static final String[][] RULES = {
            {"发(?:少|梢|哨|骚)(?=[0-9零一二三四]|了|到|，|。|$)", "发烧"},
            {"干(?=(时间|飞机|火车|末班|电车|新干线|车)(?!站台))(?!车厢)", "赶"},
            {"放提(?:示|是)", "放题是"}, {"放提", "放题"},
            {"(?<=身高.{0,12})(能|可以|不能)做", "$1坐"}, {"(?<=座位?.{0,6})(能|可以|有人)做", "$1坐"},
            {"做(?=([0-9一二三四五六七八九十几]+|哪|什么)(号线|路公交|路车|条线|趟车|班车))|做(?=(电车|地铁|公交|巴士|出租车|飞机|新干线|船))", "坐"},
            {"([0-9]+)度([0-9])(?![0-9])", "$1.$2度"},
            {"免睡|免水(?=吗|店|柜)", "免税"}, {"退睡", "退税"}, {"(?<=^|，|要|请|，)买(?:弹|蛋)(?=$|。|，|吧)", "买单"}, {"刷咖", "刷卡"},
            {"(?<=[车门机])漂", "票"}, {"站抬", "站台"}, {"(?<=(不要|别|不|少)(放|加))(?:从|冲|聪|匆)(?=$|。|，|和|也|了|吧)", "葱"}, {"(?<=(不要|别|不|少)(放|加))(?:算|蒜泥)(?=$|。|，|和|也|了|吧)", "蒜"},
            {"过米", "过敏"}, {"充电保", "充电宝"}, {"储物贵", "储物柜"}, {"行礼(?=(箱|太|放|有|寄|在|能|可|丢|忘|没))", "行李"}, {"(?<=寄存)行礼", "行李"},
    };

    static String fix(String text) {
        String t = text;
        for (String[] r : RULES) t = t.replaceAll(r[0], r[1]);
        return t;
    }
}
