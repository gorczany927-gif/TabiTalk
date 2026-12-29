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
    private LinearLayout banner;
    private TextView bannerText;
    private static boolean coldStartRecorded;

    @Override
    protected void onResume() {
        super.onResume();
        if (!coldStartRecorded) {   // tap on the icon → first usable screen
            coldStartRecorded = true;
            Timings.record("cold_start", android.os.SystemClock.uptimeMillis() - android.os.Process.getStartUptimeMillis());
        }
        JapaneseVoice.get(this).preload();  // so the first Japanese sentence in 对话 starts quickly
        new Thread(() -> {
            String crash = CrashLog.unseen(this);
            if (crash != null) runOnUiThread(() -> showLastExit(crash));
        }, "tabitalk-lastexit").start();
        boolean voice = ModelCatalog.isInstalled(this, ModelCatalog.JAPANESE_VOICE);
        boolean ocr = ModelCatalog.isInstalled(this, ModelCatalog.OCR);
        boolean asr = ModelCatalog.isInstalled(this, ModelCatalog.JAPANESE_ASR)
                && ModelCatalog.isInstalled(this, ModelCatalog.CHINESE_ASR);
        if (banner != null) {
            long mb = 0;
            for (ModelCatalog.Model m : new ModelCatalog.Model[]{ModelCatalog.OCR, ModelCatalog.JAPANESE_ASR, ModelCatalog.CHINESE_ASR, ModelCatalog.JAPANESE_VOICE})
                if (!ModelCatalog.isInstalled(this, m)) mb += m.sizeBytes() / 1_000_000;
            banner.setVisibility(mb == 0 ? View.GONE : View.VISIBLE);
            bannerText.setText((ocr ? "" : "拍照翻译和实时取景现在还不能用。") + "还差约 " + mb + " MB 模型没下载，请连 Wi-Fi 下好再出发。");
        }
        if (prepValue != null) prepValue.setText(voice && ocr && asr ? "已就绪" : "需下载");
        if (hint != null) {
            hint.setText("出问题时点“一键自检”，再点“复制报告”发给开发者。");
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

        banner = ui.column();
        banner.setBackground(ui.pressable(ui.card, 16));
        banner.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
        bannerText = ui.text("", 18, false);
        bannerText.setTextColor(ui.foreground);
        banner.addView(bannerText);
        TextView go = ui.text("去下载 ›", 19, true);
        go.setTextColor(ui.accent);
        go.setPadding(0, ui.dp(6), 0, 0);
        banner.addView(go);
        banner.setOnClickListener(v -> startActivity(new Intent(this, OfflinePrepActivity.class)));
        banner.setVisibility(View.GONE);
        root.addView(banner);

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
        ui.addRow(tools, R.drawable.tt_messages_square, ui.indigo, "自动对讲", "自动分辨中文和日文，不用按两个按钮", null, v -> openMode("walkieTalkie"));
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
        ui.addRow(prep, R.drawable.tt_activity, ui.red, "出发检查", "出发前一晚，开飞行模式做一次", null,
                v -> startActivity(new Intent(this, DepartureCheckActivity.class)));
        ui.addRow(prep, R.drawable.tt_scan_text, ui.orange, "现在就能做的测试", "在国内先试一试", null, v -> showSelfTestGuide());
        ui.addRow(prep, R.drawable.tt_settings, ui.gray, "设置", null, null,
                v -> startActivity(new Intent(this, SettingsActivity.class)));
        root.addView(prep);

        hint = ui.text("", 18, false);
        hint.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16);
        hint.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), 0);
        root.addView(hint);
    }

    private void showLastExit(String raw) {
        if (isFinishing()) return;
        new android.app.AlertDialog.Builder(this)
                .setTitle("上次异常退出")
                .setMessage(CrashLog.explain(raw) + "\n\n可以点“复制”，把记录粘贴给开发者（不含你说的话和拍的照片）。")
                .setPositiveButton("复制", (d, w) -> {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("旅日通异常记录", "schema=tabitalk-exit-1\n" + raw));
                    android.widget.Toast.makeText(this, "已复制", android.widget.Toast.LENGTH_SHORT).show();
                    CrashLog.markSeen(this);
                })
                .setNegativeButton("知道了", (d, w) -> CrashLog.markSeen(this))
                .show();
    }

    private void showSelfTestGuide() {
        new android.app.AlertDialog.Builder(this)
                .setTitle("现在就能做的测试")
                .setMessage("不用去日本，在国内就能先试：\n\n"
                        + "1. 拍日本包装：进口零食、饮料、日本化妆品或药品的包装，或者日料店的菜单。用“拍照翻译”拍，结果下面每段可以点 ✓（对）、✗（错）、?（看不懂）。\n\n"
                        + "2. 听电脑外放：用电脑或电视放日语视频，手机放在 1 米外和 3 米外各试一次“收听”，感觉是“大部分听到了”“漏了一些”还是“基本没听到”。\n\n"
                        + "3. 保存对照图：拍照结果页点“保存对照图”，图会存进相册，开发者要时再发。\n\n"
                        + "4. 设置 → 一键自检 → “实机测试”，跑完点“复制诊断报告”，粘贴给开发者。")
                .setPositiveButton("好的", null)
                .show();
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
