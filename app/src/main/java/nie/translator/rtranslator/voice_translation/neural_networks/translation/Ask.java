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

/** One text on its way through the translation model: what is known about it before, and the answer after. */
public final class Ask {
    public final String text, from, to;
    /** What was said just before, one turn per line, each in its own language; empty when nothing was. */
    public String context = "";
    /** Without the word list: for a second try when the first answer lost something. */
    public boolean noHints;
    /** Told as what it is, a traveller talking to someone in Japan: another wording for a second try. */
    public boolean plainScene;
    /** Ask the model how sure it was; {@link #sure} holds the answer. */
    public boolean wantSure;
    public float sure = 1f;
    /** The translation, or null when it was stopped. */
    public volatile String answer;
    /** Name of the target language in the two languages the model is spoken to in; null for Chinese and Japanese. */
    public String toNameZh, toNameEn;

    public Ask(String text, String from, String to) { this.text = text; this.from = from; this.to = to; }

    public Ask context(String c) { context = c == null ? "" : c; return this; }

    Ask piece(String part) {
        Ask a = new Ask(part, from, to);
        a.context = context; a.noHints = noHints; a.plainScene = plainScene; a.wantSure = wantSure; a.toNameZh = toNameZh; a.toNameEn = toNameEn;
        return a;
    }
}
