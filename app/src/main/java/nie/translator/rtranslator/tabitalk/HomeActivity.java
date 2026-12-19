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
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import nie.translator.rtranslator.settings.SettingsActivity;
import nie.translator.rtranslator.voice_translation.VoiceTranslationActivity;

/**
 * TabiTalk home screen: four big buttons (对话, 拍照翻译, 实时取景, 收听) and a settings gear.
 * Built in code (no XML) to keep it small and easy to restyle.
 */
public class HomeActivity extends Activity {
    private TextView voiceHint;

    @Override
    protected void onResume() {
        super.onResume();
        JapaneseVoice.get(this).preload();  // so the first Japanese sentence in 对话 starts quickly
        if (voiceHint != null) {
            boolean installed = ModelCatalog.isInstalled(this, ModelCatalog.JAPANESE_VOICE);
            boolean ocr = ModelCatalog.isInstalled(this, ModelCatalog.OCR);
            String hint = "";
            if (!ocr) hint += "提示：拍照翻译需要先下载“拍照识字模型”（约 21 MB），点这里去下载。\n";
            if (!installed) hint += "提示：如果手机读不出日语（比如华为手机），点这里下载“日语朗读语音”。";
            voiceHint.setText(hint.trim());
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        TabiUi ui = new TabiUi(this);

        LinearLayout root = ui.column();
        root.setPadding(ui.dp(20), ui.dp(28), ui.dp(20), ui.dp(20));

        // header: title + settings gear
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = ui.column();
        titles.addView(ui.text("旅日通", 34, true));
        titles.addView(ui.text("离线中日翻译 · 不用联网", 18, false));
        header.addView(titles, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button gear = ui.smallButton("⚙ 设置");
        gear.setContentDescription("设置");
        gear.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        header.addView(gear);
        root.addView(header);

        // four big buttons in a 2 x 2 grid
        root.addView(row(ui,
                ui.bigButton("对话", "我说中文 ⇄ 日本語", v -> startActivity(new Intent(this, ConversationActivity.class))),
                ui.bigButton("拍照翻译", "菜单、招牌、说明", v -> startActivity(new Intent(this, PhotoTranslateActivity.class)))));
        root.addView(row(ui,
                ui.bigButton("实时取景", "对着文字看翻译", v -> startActivity(new Intent(this, LiveCameraActivity.class))),
                ui.bigButton("收听", "日语广播、讲解变字幕", v -> startActivity(new Intent(this, ListenActivity.class)))));

        // smaller tools
        root.addView(row(ui,
                ui.mediumButton("文字翻译", v -> openMode("text")),
                ui.mediumButton("一键自检", v -> startActivity(new Intent(this, SelfCheckActivity.class)))));

        root.addView(row(ui,
                ui.mediumButton("常用语", v -> startActivity(new Intent(this, PhraseBookActivity.class))),
                ui.mediumButton("历史", v -> startActivity(new Intent(this, HistoryActivity.class)))));
        Button prep = ui.mediumButton("离线准备（下载模型）", v -> startActivity(new Intent(this, OfflinePrepActivity.class)));
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pp.topMargin = ui.dp(12);
        root.addView(prep, pp);

        voiceHint = ui.text("", 18, true);
        voiceHint.setPadding(0, ui.dp(12), 0, 0);
        voiceHint.setOnClickListener(v -> startActivity(new Intent(this, OfflinePrepActivity.class)));
        root.addView(voiceHint);

        TextView hint = ui.text("第一次使用请连 Wi-Fi 下载模型。出问题时点“一键自检”，再点“复制报告”发给开发者。", 18, false);
        hint.setPadding(0, ui.dp(16), 0, 0);
        root.addView(hint);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(ui.background);
        scroll.addView(root);
        setContentView(scroll);
    }

    private LinearLayout row(TabiUi ui, View left, View right) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, ui.dp(12), 0, 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMarginEnd(ui.dp(6));
        row.addView(left, lp);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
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

    private void comingSoon(String name) {
        Toast.makeText(this, name + "：正在开发，下一版推出", Toast.LENGTH_LONG).show();
    }
}
