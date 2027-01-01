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

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import nie.translator.rtranslator.voice_translation.neural_networks.translation.Ask;
import nie.translator.rtranslator.voice_translation.neural_networks.translation.Discounts;
import nie.translator.rtranslator.voice_translation.neural_networks.translation.HyRunner;
import nie.translator.rtranslator.voice_translation.neural_networks.translation.TravelGlossary;

/**
 * Everything between a text and the translation the owner sees: fixed sentences, what was translated before, the model, and
 * the checks of its answer with a second try. Plain Java: the app and the tests on a computer (ci/blind8) run this same class.
 */
public final class Interpreter {
    /** The translation model of the phone, or of the test. */
    public interface Model {
        /** One text; null when it was stopped or failed. */
        @Nullable String run(Ask ask, @Nullable HyRunner.Partial partial) throws InterruptedException;
        /** Several texts, in whatever order they are finished. */
        void runAll(List<Ask> asks, HyRunner.Each each) throws InterruptedException;
        /** Which model answers: answers of one are never shown as the other's. */
        String name();
    }

    /** Remembers answers after the app was closed; null in tests. */
    public interface Store {
        @Nullable String get(String key);
        void put(String key, String value);
    }

    private final Model model;
    @Nullable private final Store store;
    private final PhraseTable jaToZh, zhToJa;
    @Nullable private final MenuDictionary menu;

    public Interpreter(Model model, PhraseTable jaToZh, PhraseTable zhToJa, @Nullable MenuDictionary menu, @Nullable Store store) {
        this.model = model;
        this.jaToZh = jaToZh;
        this.zhToJa = zhToJa;
        this.menu = menu;
        this.store = store;
    }

    /** One that remembers nothing yet, for measuring how long the model takes. */
    public Interpreter fresh() { return new Interpreter(model, jaToZh, zhToJa, menu, null); }

    private static <T> Map<String, T> keep(int most) {
        return java.util.Collections.synchronizedMap(new LinkedHashMap<String, T>(64, 0.75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<String, T> e) { return size() > most; }
        });
    }

    private final Map<String, String> recent = keep(300), warnings = keep(100);
    private final Map<String, Float> sureness = keep(300);

    /** How sure the model was of the answer to a short name, 0 to 1. */
    public float sureOf(String text) { Float f = sureness.get(text); return f == null ? 1f : f; }

    /** What is wrong with the Japanese given for this Chinese sentence, in Chinese for the owner; null when no rule objects. */
    @Nullable public String warningFor(String chinese) { return warnings.get(chinese); }

    public void forget() { recent.clear(); warnings.clear(); sureness.clear(); }

    static boolean isJa(String code) { return code.startsWith("ja") || code.startsWith("jpn"); }
    static boolean isZh(String code) { return code.startsWith("zh"); }

    /** A fixed translation for a common sentence (shop staff, announcements, phrase book), or null. */
    @Nullable
    public String fixed(String text, String from, String to) {
        if (isJa(from) && isZh(to)) {
            String s = jaToZh.lookup(text);
            if (s != null) return s;
            MenuDictionary.Hit h = menu != null ? menu.lookup(text, false) : null;   // a single word or a menu line
            return h != null && text.trim().length() <= 20 ? h.chinese : null;
        }
        if (isZh(from) && isJa(to)) return zhToJa.lookup(text);
        return null;
    }

    private String key(String text, String from, String to, String context) { return model.name() + from + '>' + to + '\n' + (context.isEmpty() ? "" : context + "\n\n") + text; }

    @Nullable
    private String known(String key, boolean context) {
        String k = recent.get(key);
        if (k == null && !context && store != null && (k = store.get(key)) != null) recent.put(key, k);
        return k;
    }

    /** {@code kept}: nothing speaks against it, so it may still be there next week; the marks of a doubtful answer are not kept with it. */
    private void remember(String key, String value, boolean kept) {
        if (value.contains("…（只译了一部分）")) return;
        recent.put(key, value);
        if (kept && store != null) store.put(key, value);
    }

    /**
     * The translation as the owner sees it; null when it failed or {@code partial} stopped it. {@code before} is what was said
     * just before, or null.
     */
    @Nullable
    public String translate(String text, String from, String to, @Nullable Turns before, @Nullable HyRunner.Partial partial) throws InterruptedException {
        String fixed = fixed(text, from, to);
        if (fixed != null) return fixed;
        String context = before == null ? "" : before.contextFor(text, from);
        // announcements and menu lines repeat: the same words get the same answer at once
        String key = key(text, from, to, context), known = known(key, !context.isEmpty());
        if (known != null) return known;
        Ask ask = new Ask(text, from, to).context(context);
        ask.wantSure = isName(text, from);
        String out = model.run(ask, partial == null ? null : t -> partial.onText(tidy(text, t, to, false)));
        if (out == null) return null;
        if (ask.wantSure) sureness.put(text, ask.sure);
        out = checked(ask, out, before, partial);
        if (out == null) return null;
        remember(key, out, context.isEmpty() && sound(ask, out));
        return out;
    }

    private static boolean isName(String text, String from) { return isJa(from) && text.length() <= 14; }   // names on menus and signs

    /**
     * Many short texts, as from a photograph: what is known at once, the rest several at a time. {@code each} gets the index and the
     * translation (null when it failed) and returns false to stop.
     */
    public void translateAll(List<String> texts, String from, String to, Found each) throws InterruptedException {
        List<Ask> asks = new ArrayList<>();
        List<Integer> which = new ArrayList<>();
        for (int i = 0; i < texts.size(); i++) {
            String t = texts.get(i), k = fixed(t, from, to);
            if (k == null) k = known(key(t, from, to, ""), false);
            if (k != null) { if (!each.found(i, k)) return; continue; }
            Ask a = new Ask(t, from, to);
            a.wantSure = isName(t, from);
            asks.add(a);
            which.add(i);
        }
        boolean[] stopped = {false};
        boolean[] seen = new boolean[asks.size()];
        List<Integer> again = new ArrayList<>();       // not now: the model is busy with the others
        model.runAll(asks, (k, a) -> {
            seen[k] = true;
            if (a.wantSure) sureness.put(a.text, a.sure);
            String out = a.answer == null ? null : tidy(a.text, mended(a, a.answer), a.to, true);
            if (out != null && objection(a, out) != null) { again.add(k); return true; }
            if (out != null) remember(key(a.text, from, to, ""), out, sound(a, out));
            if (!each.found(which.get(k), out)) stopped[0] = true;
            return !stopped[0];
        });
        if (stopped[0]) return;
        for (int k : again) {
            Ask a = asks.get(k);
            String out = checked(a, a.answer, null, null);
            remember(key(a.text, from, to, ""), out, sound(a, out));
            if (!each.found(which.get(k), out)) return;
        }
        for (int k = 0; k < seen.length; k++) if (!seen[k] && !each.found(which.get(k), null)) return;
    }

    public interface Found { boolean found(int index, @Nullable String translation); }

    // ---------- is it right? ----------

    private static String mended(Ask a, String out) {
        if (isZh(a.from) && isJa(a.to)) return JapaneseLetters.mend(out.replace("We微信", "WeChat"), TravelGlossary.termsFor(a.text, a.from, a.to));
        return isZh(a.to) && isJa(a.from) ? ChineseCheck.mend(a.text, out) : out;
    }

    /** Why this answer should not be believed yet; null when nothing speaks against it. */
    @Nullable
    private static String objection(Ask a, String out) {
        if (isJa(a.from) && isZh(a.to)) {
            String w = ChineseCheck.wrong(a.text, out);
            return w != null ? w : missingNumbers(a.text, out).isEmpty() ? null : "数字";
        }
        if (isZh(a.from) && isJa(a.to)) return FactCheck.warning(a.text, out);
        return null;
    }

    private static boolean sound(Ask a, String out) { return a.sure >= 0.8f && !out.contains("（没把握") && objection(a, out) == null; }

    /** Null when {@code partial} says that nobody waits for it any more. */
    @Nullable
    private String checked(Ask a, String raw, @Nullable Turns before, @Nullable HyRunner.Partial partial) throws InterruptedException {
        String out = tidy(a.text, mended(a, raw), a.to, true), wrong = objection(a, out);
        boolean repeats = before != null && !a.context.isEmpty() && before.repeats(a.text, out);   // it translated what was said before instead
        if (wrong != null || repeats) {
            for (Ask second : otherWays(a, "数字".equals(wrong))) {
                final String shown = out;            // the first answer stays on the screen meanwhile
                boolean[] stopped = {false};
                String t = model.run(second, partial == null ? null : x -> !(stopped[0] = !partial.onText(shown)));
                if (stopped[0]) return null;
                if (t == null) continue;
                t = tidy(a.text, mended(a, t), a.to, true);
                String w = objection(a, t);
                if (w == null && !(before != null && before.repeats(a.text, t))) { out = t; wrong = null; break; }
                if (repeats || "数字".equals(wrong) && missingNumbers(a.text, t).size() < missingNumbers(a.text, out).size()) { out = t; wrong = w; repeats = false; }
            }
        }
        if (isJa(a.from) && isZh(a.to)) {
            // Critical facts: a number of the source that is missing is said, not hidden
            List<String> missing = missingNumbers(a.text, out);
            List<String> left = ChineseCheck.missingAllergens(a.text, out);
            if (!left.isEmpty()) out += "（原文里还有：" + String.join("、", left) + "）";
            else if ("要紧的词".equals(wrong)) out += "（没把握，请对方再说一遍）";
            if (!missing.isEmpty()) out += "（没把握：原文里的数字 " + String.join("、", missing) + "）";
        } else if (isZh(a.from) && isJa(a.to)) {
            if (wrong == null) warnings.remove(a.text); else warnings.put(a.text, wrong);
        }
        return out;
    }

    /** The same sentence put to the model differently, the most promising way first. */
    private static List<Ask> otherWays(Ask a, boolean hintsToBlame) {
        List<Ask> out = new ArrayList<>();
        boolean zh = isZh(a.from) && isJa(a.to);
        Ask b = new Ask(zh ? FactCheck.plainer(a.text) : a.text, a.from, a.to);
        b.noHints = true;
        out.add(b);
        if (isJa(a.from) || zh) {
            Ask c = new Ask(zh ? FactCheck.plainer(a.text) : a.text, a.from, a.to);
            c.plainScene = true;
            out.add(hintsToBlame || zh ? 1 : 0, c);   // a hint can push a number out of the sentence; what else goes wrong is not its fault
        }
        return out;
    }

    /** Numbers in the Japanese (kanji numbers before counters included) that the Chinese does not contain. */
    static List<String> missingNumbers(String japanese, String chinese) {
        for (String d : Discounts.inJapanese(japanese).keySet()) japanese = japanese.replace(d, " ");   // 2割引 is 8折: counted in Discounts
        String src = TravelGlossary.kanjiNumbersToDigits(japanese);
        String facts = DeviceTestScoring.digitsOf(src).replace(' ', ';');
        List<String> missing = new ArrayList<>(DeviceTestScoring.missingFacts(facts, chinese));
        missing.removeIf(d -> d.matches("[0-9]+") && chinese.matches("(?s)(.*[^0-9])?" + d + "([^0-9].*)?"));   // 晚上11点 counts as 23 above, but 夜11時 says 11
        // 一人 / 1人 / 一品 come out as 每人, 每位, 一种: a one in words is not a lost number
        if (chinese.matches("(?s).*[每一单].*")) missing.removeIf("1"::equals);
        return missing;
    }

    private static final Pattern GAP_IN_CHINESE = Pattern.compile("(?<=[\\p{IsHan}，。、！？（）：；“”])[ \u3000]+(?=[\\p{IsHan}，。、！？（）：；“”])");

    /** Small slips of the model that a rule can mend without touching the meaning. */
    static String tidy(String source, String out, String to, boolean whole) {
        // 关系者以外立入禁止 この先は…: two lines of a sign stay two
        String gap = isZh(to) && GAP_OF_LINES.matcher(source.trim()).find() && GAP_IN_CHINESE.matcher(out.trim()).find() ? out.trim() : null;
        String s = tidy(out, to, whole);
        return gap == null ? s : gap.replace("请请", "请");
    }

    private static final Pattern GAP_OF_LINES = Pattern.compile("[^\\x00-\\x7F][ \u3000]+[^\\x00-\\x7F]");

    static String tidy(String out, String to, boolean whole) {
        String s = out.trim();
        if (isZh(to)) {
            s = GAP_IN_CHINESE.matcher(s).replaceAll("");       // 今日内 吃
            s = s.replace("请请", "请");
        } else if (isJa(to) && whole && s.matches("(?s).*[をは]")) {
            s += s.endsWith("を") ? "お願いします。" : "？";      // もう一杯同じものを
        }
        if (isJa(to)) s = s.replace("ご飢", "ご飯").replaceAll("(?<=[ぁ-ん一-龥、。])[ \u3000]+(?=[ぁ-ん一-龥])", "");   // 飢: one stroke group away in the model's vocabulary
        return s;
    }

    /** What the next sentence will begin with, for computing it ahead. */
    static Ask ahead(String from, String to, @Nullable Turns before) { return new Ask("", from, to).context(before == null ? "" : before.context(from)); }
}
