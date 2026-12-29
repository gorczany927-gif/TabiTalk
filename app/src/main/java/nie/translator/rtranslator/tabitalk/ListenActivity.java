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
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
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
    private LinearLayout subtitles;
    private ScrollView scroll;
    private TextView status;
    private TextView rate;
    private LinearLayout help;
    private TextView partial;
    private LevelBar level;
    private Button startStop;
    private Button speakToggle;
    private int shownVersion = -1;
    private int shownLines = 0;
    private final List<TextView[]> lineViews = new ArrayList<>();
    private final SimpleDateFormat clock = new SimpleDateFormat("HH:mm:ss", Locale.CHINA);

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            refresh();
            main.postDelayed(this, 150);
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
        root.setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(12));
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        backLp.setMarginStart(-ui.dp(16));
        root.addView(ui.backBar(this), backLp);
        root.addView(ui.largeTitle("收听"));

        status = ui.text("点“开始收听”，把手机对着说日语的人或广播。", 18, false);
        root.addView(status);
        level = new LevelBar(this, ui);
        root.addView(level, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ui.dp(14)));

        if (!SherpaAsr.japanese(this).isInstalled()) {
            TextView need = ui.text("建议先到「离线准备」下载“日语语音识别（高精度）”：收听会更准，而且不会漏掉句子。", 18, false);
            need.setTextColor(ui.orange);
            need.setOnClickListener(v -> startActivity(new android.content.Intent(this, OfflinePrepActivity.class)));
            root.addView(need);
        }
        scroll = new ScrollView(this);
        subtitles = ui.column();
        subtitles.setPadding(0, ui.dp(8), 0, ui.dp(8));
        scroll.addView(subtitles);
        partial = ui.text("", 20, false);
        partial.setTextColor(ui.secondary);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        startStop = ui.filledButton("开始收听", v -> toggle());
        speakToggle = ui.mediumButton("朗读中文：关", v -> toggleSpeak());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(ui.dp(4), ui.dp(6), ui.dp(4), 0);
        bar.addView(startStop, lp);
        bar.addView(speakToggle, new LinearLayout.LayoutParams(lp));
        root.addView(bar);
        rate = ui.text("漏听了？点这里看怎么听得更清楚", 18, false);
        rate.setTextColor(ui.accent);
        rate.setPadding(0, ui.dp(8), 0, ui.dp(8));
        rate.setOnClickListener(v -> askHowMuchHeard());
        rate.setVisibility(View.GONE);
        root.addView(rate);
        help = ui.column();
        root.addView(help);
        TextView tip = ui.text("提示：人多或离得远（比如隔着房间听电视、旁边有人说话）时，把手机拿近说话的人或喇叭，会准很多。要“朗读中文”请戴耳机，不然手机会听到自己的声音。", 18, false);
        help.addView(tip);
        if (Battery.restricted(this)) {
            TextView battery = ui.text("锁屏后也要继续收听？点这里关掉旅日通的省电限制（华为手机：在“启动管理”里把旅日通改成手动管理）。", 18, false);
            battery.setTextColor(ui.accent);
            battery.setPadding(0, ui.dp(8), 0, 0);
            battery.setOnClickListener(v -> Battery.openSettings(this));
            help.addView(battery);
        }
        setContentView(root);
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
            rate.setVisibility(View.VISIBLE);   // an offer, not a pop-up in the traveller's way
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
        new android.app.AlertDialog.Builder(this)
                .setTitle("这次大概听到了多少？")
                .setItems(new String[]{"大部分听到了", "漏了一些", "基本没听到", "不评"}, (d, which) -> {
                    if (which < 3) {
                        android.content.SharedPreferences p = getSharedPreferences("tabitalk_listen_ratings", MODE_PRIVATE);
                        String k = "r" + which;
                        p.edit().putInt(k, p.getInt(k, 0) + 1).apply();
                    }
                    if (which == 1 || which == 2) {
                        new android.app.AlertDialog.Builder(this)
                                .setTitle("下次可以这样试")
                                .setMessage("1. 把手机拿到离说话的人或喇叭 1 米以内。\n"
                                        + "2. 旁边有人聊天、隔着房间听电视时最难听清，尽量靠近声音来源。\n"
                                        + "3. 在「离线准备」里下载「日语语音识别（高精度）」，比原来的识别准一倍左右。\n"
                                        + "4. 锁屏后也要听：把旅日通的省电限制关掉。")
                                .setPositiveButton("知道了", null)
                                .show();
                    }
                })
                .show();
    }

    static String ratingSummary(android.content.Context c) {
        android.content.SharedPreferences p = c.getSharedPreferences("tabitalk_listen_ratings", MODE_PRIVATE);
        int a = p.getInt("r0", 0), b = p.getInt("r1", 0), n = p.getInt("r2", 0);
        return a + b + n == 0 ? "" : "listen_rating=most:" + a + ",some_missed:" + b + ",none:" + n;
    }

    private void toggleSpeak() {
        ListenService.state.speakChinese = !ListenService.state.speakChinese;
        speakToggle.setText(ListenService.state.speakChinese ? "朗读中文：开" : "朗读中文：关");
    }

    private void refresh() {
        ListenService.State s = ListenService.state;
        level.set(s.running ? s.level : 0, s.hearingSpeech);
        if (s.version == shownVersion) return;
        shownVersion = s.version;
        startStop.setText(s.running ? "停止" : "开始收听");
        startStop.setBackground(ui.pressable(s.running ? ui.red : ui.accent, 14));
        speakToggle.setText(s.speakChinese ? "朗读中文：开" : "朗读中文：关");
        boolean subtitlesFirst = s.running || !lineViews.isEmpty();   // give the subtitles the whole screen
        help.setVisibility(subtitlesFirst ? View.GONE : View.VISIBLE);
        if (s.running) rate.setVisibility(View.GONE);
        if (s.running) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (s.status != null && !s.status.isEmpty()) {
            String st = s.running ? s.status : s.lines == null || s.lines.isEmpty() ? "已停止。这次没有听到日语。" : "已停止。字幕已存进“历史”。";
            int waiting = s.waiting.get();
            if (s.running && waiting > 1) st += "（还有 " + (waiting - 1) + " 段排队识别，一句都不会丢）";
            status.setText(st);
        }
        String p = s.running ? s.partial : "";
        // in a quiet room the recogniser briefly guesses うん or えっ from the noise; not worth showing before it is confirmed
        partial.setText(p == null || p.trim().length() <= 2 ? "" : "正在听：" + p);
        if (partial.getParent() != null) ((android.view.ViewGroup) partial.getParent()).removeView(partial);
        subtitles.addView(partial);
        boolean atBottom = scroll.getScrollY() + scroll.getHeight() >= subtitles.getHeight() - ui.dp(80);
        List<ListenEngine.Row> copy;
        List<ListenEngine.Row> src = s.lines;
        synchronized (src) { copy = new ArrayList<>(src); }
        while (lineViews.size() < copy.size()) {
            LinearLayout box = ui.column();
            box.setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(12));
            box.setBackground(ui.rounded(ui.card, 16));
            TextView time = ui.text("", 18, false);
            time.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            TextView zh = new TextView(this);
            zh.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
            zh.setTextColor(ui.foreground);
            zh.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD));
            zh.setTextIsSelectable(true);
            TextView ja = ui.text("", 20, false);
            ja.setTextIsSelectable(true);
            box.addView(time);
            box.addView(zh);
            box.addView(ja);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            blp.topMargin = ui.dp(8);
            subtitles.addView(box, blp);
            lineViews.add(new TextView[]{time, zh, ja});
        }
        if (partial.getParent() != null) ((android.view.ViewGroup) partial.getParent()).removeView(partial);
        while (lineViews.size() > copy.size()) {
            subtitles.removeViewAt(0);
            lineViews.remove(0);
        }
        for (int i = 0; i < copy.size(); i++) {
            ListenEngine.Row l = copy.get(i);
            TextView[] v = lineViews.get(i);
            v[0].setText(clock.format(new Date(l.wallTimeMs)));
            v[1].setText(l.chinese == null ? "正在翻译…" : l.chinese);
            v[2].setText(l.japanese);
        }
        subtitles.addView(partial);
        boolean grew = copy.size() != shownLines;
        shownLines = copy.size();
        if (grew && atBottom) scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    /** Live microphone level, so the user can see that the phone is hearing. */
    static final class LevelBar extends View {
        private final Paint back = new Paint(), fill = new Paint();
        private float value;
        LevelBar(Activity a, TabiUi ui) {
            super(a);
            back.setColor(ui.card);
            fill.setColor(ui.accent);
        }
        void set(float v, boolean speech) {
            value = v;
            fill.setAlpha(speech ? 255 : 140);
            invalidate();
        }
        @Override protected void onDraw(Canvas c) {
            float r = getHeight() / 2f;
            c.drawRoundRect(0, 0, getWidth(), getHeight(), r, r, back);
            float w = getWidth() * Math.max(0, Math.min(1, value));
            if (w > 0) c.drawRoundRect(0, 0, Math.max(w, 2 * r), getHeight(), r, r, fill);
        }
    }
}
