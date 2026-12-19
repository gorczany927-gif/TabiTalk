package nie.translator.rtranslator.tabitalk;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import nie.translator.rtranslator.tabitalk.TtsChoice.Engine;

public class TtsChoiceTest {
    @Test
    public void offlineSystemVoiceWins() {
        assertEquals(Engine.SYSTEM, TtsChoice.decide(true, false, true, true));
        assertEquals(Engine.SYSTEM, TtsChoice.decide(true, false, false, false));
    }

    @Test
    public void japaneseWithoutSystemVoiceUsesOfflineVoice() {
        // e.g. Huawei phones without a Japanese voice
        assertEquals(Engine.OFFLINE_JAPANESE, TtsChoice.decide(false, false, true, true));
    }

    @Test
    public void onlineOnlySystemVoiceLosesToOfflineVoice() {
        assertEquals(Engine.OFFLINE_JAPANESE, TtsChoice.decide(true, true, true, true));
        assertEquals(Engine.SYSTEM, TtsChoice.decide(true, true, true, false));
    }

    @Test
    public void nothingAvailable() {
        assertEquals(Engine.NONE, TtsChoice.decide(false, false, true, false));
        assertEquals(Engine.NONE, TtsChoice.decide(false, false, false, true));
    }
}
