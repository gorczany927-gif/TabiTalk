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

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import nie.translator.rtranslator.R;
import nie.translator.rtranslator.settings.SettingsActivity;
import nie.translator.rtranslator.voice_translation.VoiceTranslationActivity;

/**
 * TabiTalk home screen in the Apple style: a large title, four feature tiles (对话, 拍照翻译, 实时取景, 收听)
 * and grouped lists for the tools and for getting ready. Built in code (no XML).
 */
public class HomeActivity extends Activity {
    private TextView prepValue;
    private TextView hint;

    @Override
    protected void onResume() {
        super.onResume();
        JapaneseVoice.get(this).preload();  // so the first Japanese sentence in 对话 starts quickly
        boolean voice = ModelCatalog.isInstalled(this, ModelCatalog.JAPANESE_VOICE);
        boolean ocr = ModelCatalog.isInstalled(this, ModelCatalog.OCR);
        boolean asr = ModelCatalog.isInstalled(this, ModelCatalog.JAPANESE_ASR)
                && ModelCatalog.isInstalled(this, ModelCatalog.CHINESE_ASR);
        if (prepValue != null) prepValue.setText(voice && ocr && asr ? "已就绪" : "需下载");
        if (hint != null) {
            String h = "";
            if (!ocr) h += "拍照翻译需要先下载“拍照识字模型”。";
            if (!voice) h += (h.isEmpty() ? "" : "\n") + "手机读不出日语时（比如华为手机），请下载“日语朗读语音”。";
            if (!asr) h += (h.isEmpty() ? "" : "\n") + "下载“日语/中文语音识别（高精度）”后，语音识别的错字能少一半以上。";
            hint.setText(h.isEmpty() ? "第一次使用请连 Wi-Fi 下载模型。出问题时点“一键自检”，再点“复制报告”发给开发者。" : h + "\n点上面的“离线准备”去下载。");
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        TabiUi ui = new TabiUi(this);
        LinearLayout root = ui.screen(this, "旅日通", false);
        TextView sub = ui.text("离线中日翻译 · 不用联网", 18, false);
        sub.setPadding(ui.dp(4), 0, 0, ui.dp(8));
        root.addView(sub);

        root.addView(tiles(ui,
                ui.featureTile(R.drawable.tt_messages_square, ui.accent, "对话", "我说中文 ⇄ 日本語",
                        v -> startActivity(new Intent(this, ConversationActivity.class))),
                ui.featureTile(R.drawable.tt_camera, ui.orange, "拍照翻译", "菜单、招牌、说明",
                        v -> startActivity(new Intent(this, PhotoTranslateActivity.class)))));
        root.addView(tiles(ui,
                ui.featureTile(R.drawable.tt_scan_text, ui.green, "实时取景", "对着文字看翻译",
                        v -> startActivity(new Intent(this, LiveCameraActivity.class))),
                ui.featureTile(R.drawable.tt_ear, ui.pink, "收听", "广播、讲解变字幕",
                        v -> startActivity(new Intent(this, ListenActivity.class)))));

        root.addView(ui.sectionHeader("工具"));
        LinearLayout tools = ui.group();
        ui.addRow(tools, R.drawable.tt_keyboard, ui.gray, "文字翻译", "打字或粘贴", null, v -> openMode("text"));
        ui.addRow(tools, R.drawable.tt_book_open, ui.teal, "常用语", "61 句，给日本人看", null,
                v -> startActivity(new Intent(this, PhraseBookActivity.class)));
        ui.addRow(tools, R.drawable.tt_clock, ui.purple, "历史", "最近 200 条", null,
                v -> startActivity(new Intent(this, HistoryActivity.class)));
        root.addView(tools);

        root.addView(ui.sectionHeader("准备"));
        LinearLayout prep = ui.group();
        View prepRow = ui.addRow(prep, R.drawable.tt_download, ui.accent, "离线准备", "下载模型", "", 
                v -> startActivity(new Intent(this, OfflinePrepActivity.class)));
        prepValue = findValue(prepRow);
        ui.addRow(prep, R.drawable.tt_activity, ui.green, "一键自检", "出问题时用", null,
                v -> startActivity(new Intent(this, SelfCheckActivity.class)));
        ui.addRow(prep, R.drawable.tt_settings, ui.gray, "设置", null, null,
                v -> startActivity(new Intent(this, SettingsActivity.class)));
        root.addView(prep);

        hint = ui.text("", 18, false);
        hint.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16);
        hint.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), 0);
        hint.setOnClickListener(v -> startActivity(new Intent(this, OfflinePrepActivity.class)));
        root.addView(hint);
    }

    /** The value label of a row made by {@link TabiUi#addRow} (the text view right before the chevron). */
    private static TextView findValue(View row) {
        if (!(row instanceof ViewGroup)) return null;
        ViewGroup g = (ViewGroup) row;
        for (int i = g.getChildCount() - 1; i >= 0; i--) if (g.getChildAt(i) instanceof TextView) return (TextView) g.getChildAt(i);
        return null;
    }

    private LinearLayout tiles(TabiUi ui, View left, View right) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, ui.dp(6), 0, ui.dp(6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMarginEnd(ui.dp(6));
        row.addView(left, lp);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rp.setMarginStart(ui.dp(6));
        row.addView(right, rp);
        return row;
    }

    private void openMode(String mode) {
        Intent intent = new Intent(this, VoiceTranslationActivity.class);
        intent.putExtra("start_mode", mode);
        intent.putExtra("from_home", true);
        startActivity(intent);
    }
}
