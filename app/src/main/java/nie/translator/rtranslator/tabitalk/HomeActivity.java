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
 * Home: the two things a traveller reaches for most (对话, 拍照翻译) as large cards, 实时取景 and 收听 below them, then
 * the tools and one short group for getting ready. Built in code (no XML).
 */
public class HomeActivity extends Activity {
    private TabiUi ui;
    private TextView prepValue;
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
            boolean unpacked = true;
            for (ModelCatalog.Model m : new ModelCatalog.Model[]{ModelCatalog.OCR, ModelCatalog.JAPANESE_ASR, ModelCatalog.CHINESE_ASR, ModelCatalog.JAPANESE_VOICE})
                if (!ModelCatalog.isInstalled(this, m)) {
                    mb += m.sizeBytes() / 1_000_000;
                    unpacked &= OfflinePrepActivity.downloaded(this, m);
                }
            banner.setVisibility(mb == 0 ? View.GONE : View.VISIBLE);
            bannerText.setText(unpacked ? "模型已经下好，还差最后一步安装，不用联网。请点进去等它装完。" : (ocr ? "还差约 " : "拍照翻译还不能用，还差约 ") + mb + " MB 没下载。请连 Wi-Fi 下好再出发。");
        }
        if (prepValue != null) {
            boolean ready = voice && ocr && asr;
            boolean newer = ready && HyModel.hasOld(this) && !HyModel.hasNew(this);
            prepValue.setText(newer ? "有新模型" : ready ? "已就绪" : "需下载");
            prepValue.setTextColor(newer ? ui.accent : ready ? ui.green : ui.orange);
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ui = new TabiUi(this);
        LinearLayout root = ui.screen(this, "旅日通", false);
        // Title on the left, settings on the right, one quiet line below.
        TextView title = (TextView) root.getChildAt(0);
        root.removeView(title);
        LinearLayout head = ui.rowLayout();
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(ui.barIcon(R.drawable.tt_settings, "设置", v -> startActivity(new Intent(this, SettingsActivity.class))));
        head.setPadding(0, 0, 0, 0);
        root.addView(head);
        TextView sub = ui.text("中文 ⇄ 日本語，不联网也能用", 17, false);
        sub.setPadding(0, 0, 0, ui.dp(14));
        root.addView(sub);

        banner = ui.rowLayout();
        banner.setBackground(ui.pressable(ui.card, TabiUi.R_CARD));
        banner.setPadding(ui.dp(18), ui.dp(16), ui.dp(14), ui.dp(16));
        banner.addView(ui.iconTile(R.drawable.tt_download, ui.orange, 40));
        LinearLayout words = ui.column();
        words.setPadding(ui.dp(14), 0, 0, 0);
        bannerText = ui.text("", 17, false);
        bannerText.setTextColor(ui.foreground);
        words.addView(bannerText);
        TextView go = ui.text("去下载", 18, true);
        go.setTextColor(ui.accent);
        go.setPadding(0, ui.dp(4), 0, 0);
        words.addView(go);
        banner.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        banner.setOnClickListener(v -> startActivity(new Intent(this, OfflinePrepActivity.class)));
        banner.setVisibility(View.GONE);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bp.bottomMargin = ui.dp(12);
        root.addView(banner, bp);

        root.addView(pair(
                ui.heroCard(R.drawable.tt_messages_square, ui.accentFill, "对话", "两个人轮流说",
                        v -> startActivity(new Intent(this, ConversationActivity.class))),
                ui.heroCard(R.drawable.tt_camera, ui.shu, "拍照翻译", "菜单、招牌、说明",
                        v -> startActivity(new Intent(this, PhotoTranslateActivity.class)))));
        root.addView(pair(
                ui.featureTile(R.drawable.tt_scan_text, "实时取景", "对着文字看",
                        v -> startActivity(new Intent(this, LiveCameraActivity.class))),
                ui.featureTile(R.drawable.tt_ear, "收听", "广播变字幕",
                        v -> startActivity(new Intent(this, ListenActivity.class)))));

        LinearLayout tools = ui.group();
        ui.addRow(tools, R.drawable.tt_book_open, ui.accent, "常用语", PhraseBook.count() + " 句，能搜，能换数量", null,
                v -> startActivity(new Intent(this, PhraseBookActivity.class)));
        ui.addRow(tools, R.drawable.tt_keyboard, ui.accent, "文字翻译", "打字或粘贴，中日互译", null,
                v -> startActivity(new Intent(this, TextTranslateActivity.class)));
        ui.addRow(tools, R.drawable.tt_messages_square, ui.accent, "自动对讲", "放在桌上，自动分辨中文和日文", null, v -> openMode("walkieTalkie"));
        ui.addRow(tools, R.drawable.tt_clock, ui.accent, "历史", "最近 200 条", null,
                v -> startActivity(new Intent(this, HistoryActivity.class)));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tp.topMargin = ui.dp(14);
        root.addView(tools, tp);

        root.addView(ui.sectionHeader("出发前"));
        LinearLayout prep = ui.group();
        View prepRow = ui.addRow(prep, R.drawable.tt_download, ui.accent, "离线准备", null, "",
                v -> startActivity(new Intent(this, OfflinePrepActivity.class)));
        prepValue = findValue(prepRow);
        ui.addRow(prep, R.drawable.tt_activity, ui.accent, "检查和测试", null, null, v -> ui.choose(this, "检查和测试",
                new String[]{"出发检查：出发前一晚，开飞行模式做一次", "一键自检：出问题时用，可复制报告", "现在就能做的测试：在国内先试一试"}, k -> {
                    if (k == 2) showSelfTestGuide();
                    else startActivity(new Intent(this, k == 0 ? DepartureCheckActivity.class : SelfCheckActivity.class));
                }));
        root.addView(prep);
    }

    private void showLastExit(String raw) {
        if (isFinishing()) return;
        ui.ask(this, "上次异常退出", CrashLog.explain(raw) + "\n\n可以点“复制”，把记录粘贴给开发者（不含你说的话和拍的照片）。",
                "复制", () -> {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("旅日通异常记录", "schema=tabitalk-exit-1\n" + raw));
                    android.widget.Toast.makeText(this, "已复制", android.widget.Toast.LENGTH_SHORT).show();
                    CrashLog.markSeen(this);
                }, "知道了", () -> CrashLog.markSeen(this));
    }

    private void showSelfTestGuide() {
        ui.ask(this, "现在就能做的测试", "不用去日本，在国内就能先试：\n\n"
                        + "1. 拍日本包装：进口零食、饮料、日本化妆品或药品的包装，或者日料店的菜单。用“拍照翻译”拍，点一行再点“放大”，可以标对、错、看不懂。\n\n"
                        + "2. 听电脑外放：用电脑或电视放日语视频，手机放在 1 米外和 3 米外各试一次“收听”，感觉是“大部分听到了”“漏了一些”还是“基本没听到”。\n\n"
                        + "3. 保存对照图：拍照结果页点“保存对照图”，图会存进相册，开发者要时再发。\n\n"
                        + "4. 首页 → 检查和测试 → 一键自检 → “实机测试”，跑完点“复制诊断报告”，粘贴给开发者。",
                "好的", null, null, null);
    }

    /** The value label of a row made by {@link TabiUi#addRow} (the text view right before the chevron). */
    private static TextView findValue(View row) {
        if (!(row instanceof ViewGroup)) return null;
        ViewGroup g = (ViewGroup) row;
        for (int i = g.getChildCount() - 1; i >= 0; i--) if (g.getChildAt(i) instanceof TextView) return (TextView) g.getChildAt(i);
        return null;
    }

    /** Two cards of the same height side by side. */
    private LinearLayout pair(View left, View right) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        lp.setMarginEnd(ui.dp(6));
        row.addView(left, lp);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        rp.setMarginStart(ui.dp(6));
        row.addView(right, rp);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.bottomMargin = ui.dp(12);
        row.setLayoutParams(p);
        return row;
    }

    private void openMode(String mode) {
        Intent intent = new Intent(this, VoiceTranslationActivity.class);
        intent.putExtra("start_mode", mode);
        intent.putExtra("from_home", true);
        startActivity(intent);
    }
}
