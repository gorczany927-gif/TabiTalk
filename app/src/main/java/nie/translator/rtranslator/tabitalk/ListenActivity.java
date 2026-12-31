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

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 收听: Chinese subtitles for Japanese speech (guides, announcements), newest at the bottom. */
public class ListenActivity extends Activity {
    private static final int REQUEST_PERMS = 71;
    private final Handler main = new Handler(Looper.getMainLooper());
    private TabiUi ui;
    private LinearLayout subtitles, empty;
    private ScrollView scroll;
    private TextView status, partial, startText;
    private MicButton startStop;
    private TextView speakToggle;
    private int shownVersion = -1;
    private int shownLines = 0;
    private final List<TextView[]> lineViews = new ArrayList<>();
    private final SimpleDateFormat clock = new SimpleDateFormat("HH:mm", Locale.CHINA);

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            refresh();
            main.postDelayed(this, 100);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ModelRegistry.focus(this, ModelRegistry.Screen.LISTEN);
        SherpaAsr.japanese(this).preload();
        ui = new TabiUi(this);
        ui.applyWindow(this);
        LinearLayout root = ui.column();
        root.setBackgroundColor(ui.background);
        root.addView(ui.titleBar(this, "收听", ui.barIcon(nie.translator.rtranslator.R.drawable.tt_circle_question_mark, "怎么听得更清楚", v -> askHowMuchHeard())));

        android.widget.FrameLayout stage = new android.widget.FrameLayout(this);
        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(true);
        subtitles = ui.column();
        subtitles.setGravity(android.view.Gravity.BOTTOM);
        subtitles.setPadding(ui.dp(24), ui.dp(8), ui.dp(24), ui.dp(16));
        scroll.addView(subtitles);
        partial = ui.text("", 18, false);
        partial.setPadding(0, ui.dp(14), 0, 0);
        stage.addView(scroll);
        ScrollView emptyScroll = new ScrollView(this);
        emptyScroll.setFillViewport(true);
        emptyScroll.setVerticalScrollBarEnabled(false);
        empty = emptyState();
        emptyScroll.addView(empty);
        stage.addView(emptyScroll);
        root.addView(stage, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        status = ui.text("", 16, false);
        status.setGravity(android.view.Gravity.CENTER);
        status.setPadding(ui.dp(24), ui.dp(6), ui.dp(24), 0);
        root.addView(status);

        LinearLayout dock = ui.rowLayout();
        dock.setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(8));
        speakToggle = ui.text("", 16, false);
        speakToggle.setTextColor(ui.accent);
        speakToggle.setGravity(android.view.Gravity.CENTER);
        speakToggle.setMinHeight(ui.dp(56));
        speakToggle.setBackground(ui.pressable(ui.accentSoft, 18));
        speakToggle.setOnClickListener(v -> toggleSpeak());
        dock.addView(speakToggle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout mid = ui.column();
        mid.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        startStop = new MicButton(this, ui, ui.accentFill, Color.WHITE, "收听开关");
        startStop.setIcons(nie.translator.rtranslator.R.drawable.tt_ear, nie.translator.rtranslator.R.drawable.tt_pause);
        startStop.setOnClickListener(v -> toggle());
        mid.addView(startStop);
        startText = ui.text("开始收听", 18, true);
        startText.setTranslationY(-ui.dp(8));
        startText.setGravity(android.view.Gravity.CENTER);
        startText.setOnClickListener(v -> toggle());
        mid.addView(startText);
        dock.addView(mid);
        TextView history = ui.text("历史", 16, false);
        history.setTextColor(ui.accent);
        history.setGravity(android.view.Gravity.CENTER);
        history.setMinHeight(ui.dp(56));
        history.setBackground(ui.pressable(ui.accentSoft, 18));
        history.setOnClickListener(v -> startActivity(new android.content.Intent(this, HistoryActivity.class)));
        dock.addView(history, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(dock);
        setContentView(root);
    }

    private LinearLayout emptyState() {
        LinearLayout box = ui.column();
        box.setGravity(android.view.Gravity.CENTER);
        box.setPadding(ui.dp(28), ui.dp(12), ui.dp(28), ui.dp(12));
        box.addView(ui.iconTile(nie.translator.rtranslator.R.drawable.tt_audio_lines, ui.accent, 72));
        TextView t = ui.text("把日语广播变成中文字幕", 24, true);
        t.setGravity(android.view.Gravity.CENTER);
        t.setPadding(0, ui.dp(20), 0, ui.dp(6));
        box.addView(t);
        TextView s = ui.text("车站广播、导游讲解、电视都行。手机离喇叭或说话的人越近越准。要朗读中文请戴耳机。", 17, false);
        s.setGravity(android.view.Gravity.CENTER);
        box.addView(s);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ui.dp(20);
        if (!SherpaAsr.japanese(this).isInstalled()) {
            LinearLayout g = ui.group();
            ui.addRow(g, nie.translator.rtranslator.R.drawable.tt_download, ui.orange, "下载高精度日语识别", "听得更准，不会漏掉句子", null,
                    v -> startActivity(new android.content.Intent(this, OfflinePrepActivity.class)));
            box.addView(g, lp);
        } else if (Battery.restricted(this)) {
            LinearLayout g = ui.group();
            ui.addRow(g, nie.translator.rtranslator.R.drawable.tt_settings, ui.accent, "锁屏后也继续收听", "关掉省电限制；华为在“启动管理”里改成手动管理", null, v -> Battery.openSettings(this));
            box.addView(g, lp);
        }
        return box;
    }

    @Override
    protected void onResume() {
        super.onResume();
        shownVersion = -1;
        main.post(poll);
    }

    @Override
    protected void onPause() {
        super.onPause();
        main.removeCallbacks(poll);
    }

    private void toggle() {
        if (ListenService.state.running) {
            ListenService.stop(this);
            return;
        }
        List<String> need = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.RECORD_AUDIO);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.POST_NOTIFICATIONS);
        if (!need.isEmpty()) {
            status.setText("需要麦克风权限：用来听日语并变成字幕，声音只在手机里处理。");
            requestPermissions(need.toArray(new String[0]), REQUEST_PERMS);
            return;
        }
        ListenService.start(this);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != REQUEST_PERMS) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            ListenService.start(this);
        } else {
            status.setText("没有麦克风权限，收听用不了。可以在手机“设置 → 应用 → 旅日通 → 权限”里打开麦克风。");
        }
    }

    /** Only counts are kept: they tell the developer how 收听 does on this phone in real rooms. */
    private void askHowMuchHeard() {
        ui.choose(this, "这次听到了多少？", new String[]{"大部分听到了", "漏了一些", "基本没听到", "不评，只看怎么听得更清楚"}, which -> {
            if (which < 3) {
                android.content.SharedPreferences p = getSharedPreferences("tabitalk_listen_ratings", MODE_PRIVATE);
                String k = "r" + which;
                p.edit().putInt(k, p.getInt(k, 0) + 1).apply();
            }
            if (which == 0) return;
            ui.ask(this, "下次可以这样试", "1. 手机拿到离说话的人或喇叭 1 米以内。\n"
                    + "2. 旁边有人聊天、隔着房间听电视时最难听清，尽量靠近声音来源。\n"
                    + "3. 在“离线准备”里下载“日语语音识别（高精度）”，比原来的识别准一倍左右。\n"
                    + "4. 锁屏后也要听：把旅日通的省电限制关掉。", "知道了", null, null, null);
        });
    }

    static String ratingSummary(android.content.Context c) {
        android.content.SharedPreferences p = c.getSharedPreferences("tabitalk_listen_ratings", MODE_PRIVATE);
        int a = p.getInt("r0", 0), b = p.getInt("r1", 0), n = p.getInt("r2", 0);
        return a + b + n == 0 ? "" : "listen_rating=most:" + a + ",some_missed:" + b + ",none:" + n;
    }

    private void toggleSpeak() {
        ListenService.state.speakChinese = !ListenService.state.speakChinese;
        shownVersion = -1;
        refresh();
    }

    private void refresh() {
        ListenService.State s = ListenService.state;
        startStop.setListening(s.running);
        startStop.setShare(s.running ? s.level * (s.hearingSpeech ? 1f : 0.5f) : 0);
        if (s.version == shownVersion) return;
        shownVersion = s.version;
        startText.setText(s.running ? "停止" : "开始收听");
        speakToggle.setText(s.speakChinese ? "朗读中文\n开" : "朗读中文\n关");
        if (s.running) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        List<ListenEngine.Row> copy;
        List<ListenEngine.Row> src = s.lines;
        synchronized (src) { copy = new ArrayList<>(src); }
        if (s.status != null && !s.status.isEmpty()) {
            String st = s.running ? s.status : copy.isEmpty() ? "已停止。这次没有听到日语。" : "已停止。字幕已存进“历史”。";
            int waiting = s.waiting.get();
            if (s.running && waiting > 1) st += "（还有 " + (waiting - 1) + " 段在排队，不会丢）";
            status.setText(st);
        }
        ((View) empty.getParent()).setVisibility(s.running || !copy.isEmpty() ? View.GONE : View.VISIBLE);
        boolean atBottom = scroll.getScrollY() + scroll.getHeight() >= subtitles.getHeight() - ui.dp(100);
        String p = s.running ? s.partial : "";
        // in a quiet room the recogniser briefly guesses うん or えっ from the noise; not worth showing before it is confirmed
        String hearing = p == null || p.trim().length() <= 2 ? "" : "正在听：" + p;
        if (!hearing.contentEquals(partial.getText())) partial.setText(hearing);
        subtitles.removeView(partial);
        while (lineViews.size() < copy.size()) {
            LinearLayout box = ui.column();
            box.setPadding(0, ui.dp(12), 0, 0);
            TextView zh = ui.text("", 30, true);
            zh.setTextIsSelectable(true);
            TextView ja = ui.text("", 16, false);
            ja.setTextIsSelectable(true);
            box.addView(zh);
            box.addView(ja);
            subtitles.addView(box);
            lineViews.add(new TextView[]{zh, ja});
        }
        while (lineViews.size() > copy.size()) {
            subtitles.removeViewAt(0);
            lineViews.remove(0);
        }
        for (int i = 0; i < copy.size(); i++) {
            ListenEngine.Row l = copy.get(i);
            TextView[] v = lineViews.get(i);
            // the newest subtitle is what people read; the ones before it step back
            boolean newest = i == copy.size() - 1;
            float size = android.util.TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, newest ? 30 : 21, getResources().getDisplayMetrics());
            if (v[0].getTextSize() != size) {
                v[0].setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
                v[0].setTypeface(android.graphics.Typeface.create("sans-serif-medium", newest ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL));
            }
            String zh = l.chinese != null ? l.chinese : l.soFar != null ? l.soFar : "…";
            if (!zh.contentEquals(v[0].getText())) v[0].setText(zh);
            v[0].setAlpha(l.chinese == null ? 0.72f : newest ? 1f : 0.86f);
            String ja = clock.format(new Date(l.wallTimeMs)) + "  " + l.japanese;
            if (!ja.contentEquals(v[1].getText())) v[1].setText(ja);
        }
        subtitles.addView(partial);
        boolean grew = copy.size() != shownLines;
        shownLines = copy.size();
        if (atBottom || grew && scroll.getScrollY() == 0) scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }
}
