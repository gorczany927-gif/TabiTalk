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
 * Which voice reads a language aloud. Rule from the spec: the phone's own (system) voice when it
 * has one for the language that works offline; otherwise, for Japanese, the offline voice that
 * TabiTalk downloads (sherpa-onnx). Pure Java, unit-tested.
 */
public final class TtsChoice {
    private TtsChoice() { }

    public enum Engine { SYSTEM, OFFLINE_JAPANESE, NONE }

    /**
     * @param systemAvailable    the system TTS accepted the language (≥ LANG_AVAILABLE)
     * @param systemNeedsNetwork the system voice for it only works online (or isn't downloaded)
     * @param japanese           the language is Japanese
     * @param offlineInstalled   TabiTalk's offline Japanese voice is installed
     */
    public static Engine decide(boolean systemAvailable, boolean systemNeedsNetwork, boolean japanese, boolean offlineInstalled) {
        boolean systemOk = systemAvailable && !systemNeedsNetwork;
        if (systemOk) return Engine.SYSTEM;
        if (japanese && offlineInstalled) return Engine.OFFLINE_JAPANESE;
        return systemAvailable ? Engine.SYSTEM : Engine.NONE;   // an online-only voice is still better than none
    }
}
