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
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.view.View;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import nie.translator.rtranslator.Global;
import nie.translator.rtranslator.downloader.DownloadManager;
import nie.translator.rtranslator.settings.SettingsActivity;

/**
 * TabiTalk 离线准备: shows every model with its status and the storage used, and downloads
 * TabiTalk's own extra models (resumable, automatic retries, checksum, free-space check),
 * or imports them from phone storage when the phone can't download them.
 */
public class OfflinePrepActivity extends Activity {
    private static final int REQUEST_IMPORT = 41;

    /** One download at a time, kept across screen rotations / reopening this screen. */
    private static volatile Job runningJob;
    /** Models still waiting after “全部下载”. */
    private static final java.util.ArrayDeque<ModelCatalog.Model> queue = new java.util.ArrayDeque<>();

    private final Handler main = new Handler(Looper.getMainLooper());
    private TabiUi ui;
    private LinearLayout list;
    private TextView storageText;
    private Button all;
    private final Map<String, TextView> statusViews = new HashMap<>();
    private final Map<String, Button> buttons = new HashMap<>();
    private final Runnable refresher = new Runnable() {
        @Override public void run() {
            refreshRows();
            main.postDelayed(this, 500);
        }
    };

    /** Only what changed: this page refreshes twice a second, and a screen that never rests costs battery and confuses screen readers. */
    private static void set(TextView v, String t) { if (!t.contentEquals(v.getText())) v.setText(t); }

    static final class Job {
        final ModelCatalog.Model model;
        volatile long done;
        volatile long total;
        volatile String status = "准备中…";
        volatile boolean cancelled;
        volatile boolean finished;
        volatile String error;

        Job(ModelCatalog.Model model) {
            this.model = model;
            this.total = model.sizeBytes();
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ui = new TabiUi(this);
        LinearLayout root = ui.screen(this, "离线准备", true);
        TextView intro = ui.text("出国前连 Wi-Fi 把下面的模型都下好，到了日本不用联网也能用。", 18, false);
        intro.setPadding(ui.dp(4), 0, ui.dp(4), ui.dp(4));
        root.addView(intro);
        storageText = ui.text("", 18, false);
        storageText.setPadding(ui.dp(4), ui.dp(4), ui.dp(4), 0);
        root.addView(storageText);

        all = ui.filledButton("全部下载", v -> downloadAll());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ui.dp(16);
        root.addView(all, lp);

        root.addView(ui.sectionHeader("模型"));
        list = ui.group();
        root.addView(list);

        root.addView(ui.sectionHeader("下载来源"));
        LinearLayout sourceGroup = ui.group();
        final View sourceRow = ui.addRow(sourceGroup, nie.translator.rtranslator.R.drawable.tt_refresh_cw, ui.accent,
                "下载来源", "点一下换一个", ModelCatalog.preferredSource(this), null);
        sourceRow.setBackground(ui.pressable(android.graphics.Color.TRANSPARENT, 0));
        sourceRow.setOnClickListener(v -> {
            String cur = ModelCatalog.preferredSource(this);
            int i = java.util.Arrays.asList(ModelCatalog.SOURCES).indexOf(cur);
            String next = ModelCatalog.SOURCES[(i + 1) % ModelCatalog.SOURCES.length];
            ModelCatalog.setPreferredSource(this, next);
            android.view.ViewGroup g = (android.view.ViewGroup) sourceRow;
            for (int k = g.getChildCount() - 1; k >= 0; k--) if (g.getChildAt(k) instanceof TextView) { ((TextView) g.getChildAt(k)).setText(next); break; }
        });
        ui.addRow(sourceGroup, nie.translator.rtranslator.R.drawable.tt_download, ui.accent, "从手机存储导入", "用浏览器下好的模型文件", null, v -> pickArchive());
        root.addView(sourceGroup);
        StringBuilder names = new StringBuilder();
        for (ModelCatalog.Model m : ModelCatalog.ALL) for (ModelCatalog.Part p : m.parts) names.append("\n• ").append(p.fileName).append("（").append(mb(p.sizeBytes)).append("）");
        TextView importHint = ui.text("下得慢或下不动就换个来源；选中的来源下不了会自动试别的。语音识别和翻译模型只有 GitHub 一个来源。\n网络太慢时，可以先用浏览器下载下面的文件，再点“从手机存储导入”，会自动认出是哪个模型：" + names, 18, false);
        importHint.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16);
        importHint.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), 0);
        root.addView(importHint);
        buildList();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // a model that was downloaded but not unpacked when the app was closed needs no network and no tap
        for (ModelCatalog.Model m : ModelCatalog.ALL) if (!installed(m) && downloaded(this, m) && !(runningJob != null && runningJob.model == m)) enqueue(m);
        main.post(refresher);
    }

    @Override
    protected void onPause() {
        super.onPause();
        main.removeCallbacks(refresher);
    }

    private void buildList() {
        list.removeAllViews();
        statusViews.clear();
        buttons.clear();
        Global global = (Global) getApplication();
        DownloadManager dm = new DownloadManager(this);
        boolean whisper = dm.checkDownloadCompleted(global.getInitialDownloadInfo());
        addUpstreamRow("基础语音识别和词典", "约 0.4 GB", whisper, new Intent(this, nie.translator.rtranslator.access.AccessActivity.class), null);
        hadOld = HyModel.hasOld(this);
        if (hadOld) {
            boolean both = HyModel.hasNew(this);
            addUpstreamRow("中日翻译（旧一代）", "", true, null, both ? v -> askAboutOld() : null);
        }
        for (ModelCatalog.Model m : ModelCatalog.ALL) {
            View row = ui.addRow(list, nie.translator.rtranslator.R.drawable.tt_download, ui.accent,
                    m.displayName, " ", null, null);
            TextView status = subtitleOf(row);
            Button b = ui.smallButton("下载");
            b.setOnClickListener(v -> onModelButton(m));
            ((LinearLayout) row).addView(b);
            View bin = ui.barIcon(nie.translator.rtranslator.R.drawable.tt_trash, "删除" + m.displayName, v -> onModelButton(m));
            bin.setAlpha(0.6f);
            ((LinearLayout) row).addView(bin);
            statusViews.put(m.id, status);
            buttons.put(m.id, b);
        }
        refreshRows();
    }

    private boolean hadOld;

    /** Both generations are on the phone: which one works, and whether the old one may go. */
    private void askAboutOld() {
        boolean useNew = HyModel.usesNew(this);
        ui.choose(this, useNew ? "现在用的是新一代" : "现在用的是旧一代", new String[]{useNew ? "改用旧一代" : "改用新一代（更准、更快）", "删除旧一代，腾出约 2.1 GB"}, k -> {
            if (k == 0) {
                HyModel.preferOld(this, useNew);
                Toast.makeText(this, useNew ? "下一句开始用旧一代" : "下一句开始用新一代", Toast.LENGTH_SHORT).show();
            } else {
                ui.ask(this, "删除旧一代翻译模型？", "新一代已经装好，删掉旧的不影响翻译，能腾出约 2.1 GB。", "删除", () -> {
                    all.setEnabled(false);
                    new Thread(() -> {
                        HyModel.deleteOld((Global) getApplication());
                        main.post(() -> { if (!isDestroyed()) { all.setEnabled(true); buildList(); } });
                    }, "tabitalk-delete").start();
                }, "先留着", null);
            }
        });
    }

    /** What upstream's own downloader handles; tapping a missing one opens the page that downloads it. */
    private void addUpstreamRow(String name, String size, boolean installed, Intent downloadPage, View.OnClickListener more) {
        ui.addRow(list, installed ? nie.translator.rtranslator.R.drawable.tt_check : nie.translator.rtranslator.R.drawable.tt_download,
                installed ? ui.green : ui.orange, name, installed ? more == null ? "已装好" : "已装好，可以换回或删除" : "还没下载，" + size + "。点这里去下载", null,
                installed ? more : v -> startActivity(downloadPage));
    }

    /** The grey second line of a row made by {@link TabiUi#addRow}. */
    private static TextView subtitleOf(View row) {
        android.view.ViewGroup g = (android.view.ViewGroup) row;
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (c instanceof LinearLayout && ((LinearLayout) c).getChildCount() > 1 && ((LinearLayout) c).getChildAt(1) instanceof TextView)
                return (TextView) ((LinearLayout) c).getChildAt(1);
        }
        return null;
    }

    /** Same picture as the two upstream models: a green tick once the model is there. */
    private void showInstalled(LinearLayout row, boolean installed) {
        if (row == null || Boolean.valueOf(installed).equals(row.getTag())) return;
        row.setTag(installed);
        android.view.ViewGroup.LayoutParams lp = row.getChildAt(0).getLayoutParams();
        row.removeViewAt(0);
        row.addView(ui.iconTile(installed ? nie.translator.rtranslator.R.drawable.tt_check : nie.translator.rtranslator.R.drawable.tt_download,
                installed ? ui.green : ui.orange, 38), 0, lp);
    }

    private void refreshRows() {
        Job job = runningJob;
        boolean busy = job != null && !job.finished;
        if (!busy) startNextQueued();
        job = runningJob;
        busy = job != null && !job.finished;
        if (busy) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        for (ModelCatalog.Model m : ModelCatalog.ALL) {
            TextView status = statusViews.get(m.id);
            Button button = buttons.get(m.id);
            if (status == null || button == null) continue;
            boolean installed = installed(m);
            LinearLayout row = (LinearLayout) button.getParent();
            showInstalled(row, installed);
            button.setVisibility(installed ? View.GONE : View.VISIBLE);
            row.getChildAt(row.getChildCount() - 1).setVisibility(installed && !(m == ModelCatalog.HYMT3 && !hadOld) ? View.VISIBLE : View.GONE);
            if (busy && job.model == m) {
                int pct = job.total > 0 ? (int) (job.done * 100 / job.total) : 0;
                set(status, job.status + "  " + pct + "%（" + mb(job.done) + " / " + mb(job.total) + "）");
                set(button, "暂停");
            } else if (installed) {
                set(status, "已装好。" + m.purpose);
            } else {
                long partial = partialBytes(m);
                String err = job != null && job.model == m && job.error != null ? "没下成：" + job.error + "\n" : "";
                boolean waiting;
                synchronized (queue) { waiting = queue.contains(m); }
                set(status, err + (waiting ? "排队中，前一个下载完就开始…" : partial > 0 ? "已下载 " + mb(partial) + "，点“继续”接着下" : "约 " + mb(m.sizeBytes()) + "。" + (m == ModelCatalog.HYMT3 && hadOld ? "比现在的更准、更快、更省内存。不下也能照常用旧的。" : m.purpose)));
                set(button, partial > 0 ? "继续" : "下载");
            }
        }
        long used = ModelInstaller.folderSize(getFilesDir());
        long left = 0;
        for (ModelCatalog.Model m : ModelCatalog.ALL) if (!installed(m) && !optional(m)) left += m.sizeBytes() - Math.min(m.sizeBytes(), partialBytes(m));
        all.setVisibility(left == 0 && !busy ? View.GONE : View.VISIBLE);
        boolean queued;
        synchronized (queue) { queued = !queue.isEmpty(); }
        all.setEnabled(!busy || !queued);
        // the optional newer model does not count in "left"; with every byte here the last model is still being unpacked
        if (busy && left == 0) left = Math.max(0, job.total - job.done);
        set(all, busy ? (left > 0 ? "正在下载，还剩 " + mb(left) : "正在安装，先别关旅日通") : "全部下载（" + mb(left) + "）");
        set(storageText, "旅日通已用 " + mb(used) + "，手机剩余 " + mb(freeBytes()));
    }

    private boolean installed(ModelCatalog.Model m) { return m == ModelCatalog.HYMT3 ? HyModel.hasNew(this) : ModelCatalog.isInstalled(this, m); }

    /** The newer translation model is the owner's choice while the old one does the work. */
    private boolean optional(ModelCatalog.Model m) { return m == ModelCatalog.HYMT3 && hadOld; }

    private long partialBytes(ModelCatalog.Model m) {
        long n = 0;
        for (ModelCatalog.Part p : m.parts) {
            File f = downloadFile(this, m, p);
            n += f.isFile() ? f.length() : ResumableDownloader.partFile(f).length();
        }
        return n;
    }

    private void onModelButton(ModelCatalog.Model m) {
        Job job = runningJob;
        if (job != null && !job.finished && job.model == m) {
            job.cancelled = true;
            synchronized (queue) { queue.clear(); }
            Toast.makeText(this, "已暂停，下次点“继续”接着下载", Toast.LENGTH_SHORT).show();
            return;
        }
        if (installed(m)) {
            // one stray tap must not cost a download of hundreds of MB over a slow VPN
            ui.ask(this, "删除“" + m.displayName + "”？", "删除后，要用它得联网重新下载约 " + mb(m.sizeBytes()) + "。", "保留", null, "删除", () -> {
                if (m == ModelCatalog.HYMT3) HyModel.deleteNew(this);
                else ModelInstaller.deleteRecursively(ModelCatalog.installDir(this, m));
                Toast.makeText(this, "已删除" + m.displayName, Toast.LENGTH_SHORT).show();
                buildList();
            });
            return;
        }
        enqueue(m);
    }

    private void downloadAll() {
        boolean any = false;
        for (ModelCatalog.Model m : ModelCatalog.ALL) {
            if (!installed(m) && !optional(m)) { enqueue(m); any = true; }
        }
        if (!any) Toast.makeText(this, "这些都下好了。上面标“还没下载”的，请点它去下载", Toast.LENGTH_LONG).show();
    }

    private void enqueue(ModelCatalog.Model m) {
        synchronized (queue) { if (!queue.contains(m)) queue.add(m); }
        refreshRows();
    }

    private void startNextQueued() {
        ModelCatalog.Model next;
        synchronized (queue) {
            next = queue.poll();
            while (next != null && installed(next)) next = queue.poll();
        }
        if (next != null) startDownload(next);
    }

    private long freeBytes() {
        return new StatFs(getFilesDir().getAbsolutePath()).getAvailableBytes();
    }

    /** Where a part is downloaded to before it is installed. */
    static File downloadFile(android.content.Context c, ModelCatalog.Model m, ModelCatalog.Part p) {
        return new File(ModelCatalog.rootDir(c), m.id + "." + p.fileName + ".download");
    }

    /** Every byte is on the phone; only the installing is left. */
    static boolean downloaded(android.content.Context c, ModelCatalog.Model m) {
        for (ModelCatalog.Part p : m.parts) if (downloadFile(c, m, p).length() != p.sizeBytes) return false;
        return true;
    }

    private void startDownload(ModelCatalog.Model model) {
        if (installed(model)) return;
        Job current = runningJob;
        if (current != null && !current.finished) return;
        long needed = (long) (model.sizeBytes() * (model.isArchive() ? 2.3 : 1.1)) - partialBytes(model);
        if (freeBytes() < needed) {
            synchronized (queue) { queue.clear(); }
            Toast.makeText(this, "手机空间不够：还需要约 " + mb(needed) + "，请先清理手机", Toast.LENGTH_LONG).show();
            return;
        }
        final Job job = new Job(model);
        runningJob = job;
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            try {
                long before = 0;
                for (ModelCatalog.Part part : model.parts) {
                    final long base = before;
                    File target = downloadFile(app, model, part);
                    if (!target.isFile() || target.length() != part.sizeBytes) {
                        job.status = "正在下载…";
                        new ResumableDownloader().download(ModelCatalog.orderBySource(part.urls, ModelCatalog.preferredSource(app)), target, part.sizeBytes, part.sha256, new ResumableDownloader.Listener() {
                            @Override public void onProgress(long downloadedBytes, long totalBytes) {
                                job.done = base + downloadedBytes;
                                job.status = "正在下载…";
                            }
                            @Override public void onRetry(int attempt, int maxAttempts, String reason) {
                                job.status = "网络断了，自动重试（第 " + attempt + " 次）…";
                            }
                            @Override public boolean isCancelled() {
                                return job.cancelled;
                            }
                        });
                    }
                    before += part.sizeBytes;
                    job.done = before;
                }
                install(app, job);
            } catch (ResumableDownloader.CancelledException e) {
                job.error = null;
            } catch (ResumableDownloader.VerificationException e) {
                job.error = "下载的文件不完整或被改动过，已删除，请重新下载";
            } catch (IOException e) {
                job.error = ModelInstaller.isNoSpace(e) ? "手机空间不够了：请清理手机后再点“继续”" : "下载失败：网络不稳定。请换个网络或开关一下 VPN，再点“继续”";
            } catch (RuntimeException e) {
                job.error = "安装失败：" + e.getClass().getSimpleName() + "。请再点一次，或跑“一键自检”发给开发者";
            } finally {
                job.finished = true;
            }
        }, "tabitalk-model-download").start();
    }

    /** All parts are downloaded and verified: install them. */
    private static void install(android.content.Context app, Job job) throws IOException {
        ModelCatalog.Model m = job.model;
        File dir = ModelCatalog.installDir(app, m);
        if (m.isArchive()) {
            job.status = "正在解压（约 1 分钟）…";
            File archive = downloadFile(app, m, m.parts[0]);
            ModelInstaller.installTarBz2(archive, m.archivePrefix, dir, m.requiredFiles);
            //noinspection ResultOfMethodCallIgnored
            archive.delete();
        } else {
            job.status = "正在安装…";
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("mkdirs " + dir);
            for (ModelCatalog.Part p : m.parts) {
                File src = downloadFile(app, m, p);
                File dst = new File(dir, p.fileName);
                //noinspection ResultOfMethodCallIgnored
                dst.delete();
                if (!src.renameTo(dst)) throw new IOException("rename " + src);
            }
            if (!ModelCatalog.isInstalled(app, m)) throw new IOException("incomplete install");
        }
        afterInstall(app, m);
    }

    private static void afterInstall(android.content.Context app, ModelCatalog.Model m) {
        if (m != ModelCatalog.JAPANESE_VOICE) return;
        JapaneseVoice.get(app).preload();
        if (app instanceof Global) {
            // refresh the cached list of languages that can be read aloud
            ((Global) app).getTTSLanguages(false, true, new Global.GetLocalesListListener() {
                @Override public void onSuccess(ArrayList<nie.translator.rtranslator.tools.CustomLocale> result) { }
                @Override public void onFailure(int[] reasons, long value) { }
            });
        }
    }

    // ---- import from phone storage ----

    private void pickArchive() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        startActivityForResult(intent, REQUEST_IMPORT);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_IMPORT || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Job current = runningJob;
        if (current != null && !current.finished) {
            Toast.makeText(this, "正在下载，请先暂停再导入", Toast.LENGTH_LONG).show();
            return;
        }
        final Uri uri = data.getData();
        long size = -1;
        try (android.database.Cursor c = getContentResolver().query(uri, new String[]{android.provider.OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) size = c.getLong(0);
        } catch (RuntimeException ignored) { }
        final ModelCatalog.Model model = ModelCatalog.modelForSize(size);
        if (model == null) {
            Toast.makeText(this, "认不出这个文件：请选择下面列出的模型文件之一", Toast.LENGTH_LONG).show();
            return;
        }
        ModelCatalog.Part found = null;
        for (ModelCatalog.Part p : model.parts) if (p.sizeBytes == size) found = p;
        final ModelCatalog.Part part = found;
        final Job job = new Job(model);
        job.total = part.sizeBytes;
        runningJob = job;
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            File target = downloadFile(app, model, part);
            File tmp = ResumableDownloader.partFile(target);
            try {
                job.status = "正在复制文件…";
                File parent = tmp.getParentFile();
                if (parent != null && !parent.exists() && !parent.mkdirs()) throw new IOException("mkdirs");
                try (InputStream in = app.getContentResolver().openInputStream(uri); OutputStream out = new FileOutputStream(tmp)) {
                    if (in == null) throw new IOException("cannot open");
                    byte[] buf = new byte[256 * 1024];
                    int n;
                    long done = 0;
                    while ((n = in.read(buf)) != -1) {
                        if (job.cancelled) throw new ResumableDownloader.CancelledException();
                        out.write(buf, 0, n);
                        done += n;
                        job.done = done;
                    }
                }
                job.status = "正在校验…";
                if (tmp.length() != part.sizeBytes || !ResumableDownloader.sha256(tmp).equalsIgnoreCase(part.sha256)) {
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                    job.error = "这个文件不对：请选择 " + part.fileName + "（" + mb(part.sizeBytes) + "）";
                    return;
                }
                //noinspection ResultOfMethodCallIgnored
                target.delete();
                if (!tmp.renameTo(target)) throw new IOException("rename");
                boolean all = true;
                for (ModelCatalog.Part p : model.parts) {
                    File f = downloadFile(app, model, p);
                    if (!f.isFile() || f.length() != p.sizeBytes) all = false;
                }
                if (all) {
                    install(app, job);
                } else {
                    job.error = "已导入 " + part.fileName + "。这个模型还差其他文件，请继续导入或点“继续”下载";
                }
            } catch (ResumableDownloader.CancelledException e) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            } catch (IOException e) {
                job.error = ModelInstaller.isNoSpace(e) ? "手机空间不够了：请清理手机后再导入" : "导入失败：" + e.getMessage();
            } catch (RuntimeException e) {
                job.error = "导入失败：" + e.getClass().getSimpleName();
            } finally {
                job.finished = true;
            }
        }, "tabitalk-model-import").start();
    }

    static String mb(long bytes) {
        return bytes < 1_000_000_000L ? String.format(Locale.US, "%.0f MB", bytes / 1_000_000.0) : String.format(Locale.US, "%.1f GB", bytes / 1_000_000_000.0);
    }
}
