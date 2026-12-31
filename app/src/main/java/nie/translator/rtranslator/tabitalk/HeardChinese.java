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
            {"[干敢](?=(时间|飞机|火车|末班|电车|新干线|车)(?!站台))(?!车厢)", "赶"},
            {"放提(?:示|是)", "放题是"}, {"放提", "放题"},
            {"(?<=身高.{0,12})(能|可以|不能)做", "$1坐"}, {"(?<=座位?.{0,6})(能|可以|有人)做", "$1坐"},
            {"做(?=([0-9一二三四五六七八九十几]+|哪|什么)(号线|路公交|路车|条线|趟车|班车))|做(?=(电车|地铁|公交|巴士|出租车|飞机|新干线|船))", "坐"},
            {"([0-9]+)度([0-9])(?![0-9])", "$1.$2度"},
            {"免睡|免水(?=吗|店|柜)", "免税"}, {"退睡", "退税"}, {"(?<=^|，|要|请|，)买(?:弹|蛋)(?=$|。|，|吧)", "买单"}, {"刷咖", "刷卡"},
            {"(?<=[车门机])漂", "票"}, {"站抬", "站台"}, {"(?<=(不要|别|不|少)(放|加))(?:从|冲|聪|匆)(?=$|。|，|和|也|了|吧)", "葱"}, {"(?<=(不要|别|不|少)(放|加))(?:算|蒜泥)(?=$|。|，|和|也|了|吧)", "蒜"},
            {"^或对(?=.*过敏)", "我对"}, {"(?<=我们?.{0,6})[像向](?=坐(一张|一起|在一起|靠|窗|吧台))", "想"}, {"多高(才|就)?(能|可以)做(?=$|[？?。，]|(这个|那个)?(过山车|云霄飞车|摩天轮|缆车))", "多高$1$2坐"},
            {"过米", "过敏"}, {"(?<=(去|到|往|在))清水市", "清水寺"}, {"(?<=[改换订定取])(一下)?[午语雨与](?=约)", "$1预"}, {"面(?:药|叫|要|咬|摇)性一点", "面要硬一点"}, {"(?<=(面|硬|一点)[^。]{0,6})[仓苍沧舱](?=[胆淡蛋担单]一点)", "汤"}, {"汤[胆蛋担单]一点", "汤淡一点"},
            {"交通(?:怕|把它|把|咖|哈)刷[不补]", "交通卡刷不"}, {"秋叶[，,]?[原门源圆元]?[，,]?[店电][汽器气][街接]", "秋叶原电器街"}, {"(?<=(去|到|在|从))[玷卞电店垫殿颠]屋桥", "淀屋桥"},
            {"(?<!服)(?<=^|[，。！？])务员", "服务员"}, {"(?<=(收到|要|点|份|等)(的)?)战机", "炸鸡"}, {"(?<=[定订]([的着了])?.{0,6}(人的|人))(?:会子|柜子|位置子)", "位子"}, {"(?:想还|小还|小海)(?=(多高|能|可以|几岁|要不要|半价|免费))", "小孩"}, {"(3[6-9]|4[0-2])度[物无午](?=$|[，。！？])", "$1.5度"}, {"充电保", "充电宝"}, {"储物贵", "储物柜"}, {"行礼(?=(箱|太|放|有|寄|在|能|可|丢|忘|没))", "行李"}, {"(?<=寄存)行礼", "行李"},
    };

    static String fix(String text) {
        String t = text;
        for (String[] r : RULES) t = t.replaceAll(r[0], r[1]);
        return sameSound(t);
    }

    // ---------- travel words by their sound ----------

    private static final class Word {
        final String word; final String[] sounds; final java.util.Set<String> keep;
        Word(String word, String[] sounds, java.util.Set<String> keep) { this.word = word; this.sounds = sounds; this.keep = keep; }
    }

    private static volatile java.util.List<Word> words = java.util.Collections.emptyList();
    private static final java.util.Map<Character, java.util.Set<String>> SOUNDS = new java.util.HashMap<>();
    /** What southern and northern speakers, and the recogniser, take for each other. */
    private static final String[][] ALIKE = {{"zh", "z"}, {"ch", "c"}, {"sh", "s"}, {"ang", "an"}, {"eng", "en"}, {"ing", "in"}};

    static String alike(String sound) {
        String s = sound;
        for (String[] a : ALIKE) s = a[0].length() == 2 ? s.startsWith(a[0]) ? a[1] + s.substring(2) : s : s.endsWith(a[0]) ? s.substring(0, s.length() - a[0].length()) + a[1] : s;
        return s;
    }

    /** assets/heard/pinyin.tsv and words_zh.tsv (made by ci/heard/make_sounds.py). Once; later calls do nothing. */
    static synchronized void load(java.io.InputStream pinyin, java.io.InputStream list) throws java.io.IOException {
        if (!words.isEmpty()) return;
        for (String[] l : lines(pinyin)) for (char c : l[1].toCharArray()) SOUNDS.computeIfAbsent(c, k -> new java.util.HashSet<>(2)).add(l[0]);
        java.util.List<Word> all = new java.util.ArrayList<>();
        for (String[] l : lines(list)) all.add(new Word(l[0], l[1].split(" "), new java.util.HashSet<>(java.util.Arrays.asList(l.length > 2 ? l[2].split(" ") : new String[0]))));
        all.sort((a, b) -> b.word.length() - a.word.length());
        words = all;
    }

    private static java.util.List<String[]> lines(java.io.InputStream in) throws java.io.IOException {
        java.util.List<String[]> out = new java.util.ArrayList<>();
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8))) {
            for (String l; (l = r.readLine()) != null; ) if (!l.isEmpty() && l.charAt(0) != '#') out.add(l.split("\t"));
        }
        return out;
    }

    /**
     * 炸机 → 炸鸡, 电屋桥 → 淀屋桥: characters that sound like a travel word, share at least one character with it and are no
     * word of their own. In words of three characters and more zh and z, ing and in count as the same.
     */
    static String sameSound(String text) {
        StringBuilder t = new StringBuilder(text);
        boolean[] done = new boolean[t.length()];
        for (Word w : words) {
            int n = w.word.length();
            for (int i = 0; i + n <= t.length(); i++) {
                String heard = t.substring(i, i + n);
                if (done[i] || done[i + n - 1] || w.keep.contains(heard)) continue;
                if (heard.equals(w.word)) { java.util.Arrays.fill(done, i, i + n, true); continue; }
                int shared = 0;
                boolean fits = true;
                for (int k = 0; k < n && fits; k++) {
                    char c = heard.charAt(k);
                    if (c == w.word.charAt(k)) { shared++; continue; }
                    fits = false;
                    for (String s : SOUNDS.getOrDefault(c, java.util.Collections.emptySet())) if (s.equals(w.sounds[k]) || n >= 3 && alike(s).equals(alike(w.sounds[k]))) { fits = true; break; }
                }
                if (!fits || shared == 0 || shared * 3 < n) continue;
                t.replace(i, i + n, w.word);
                java.util.Arrays.fill(done, i, i + n, true);
            }
        }
        return t.toString();
    }
}
