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
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Locale;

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

    private final Handler main = new Handler(Looper.getMainLooper());
    private TabiUi ui;
    private LinearLayout list;
    private TextView storageText;
    private TextView voiceStatus;
    private Button voiceButton;
    private final Runnable refresher = new Runnable() {
        @Override public void run() {
            refreshVoiceRow();
            main.postDelayed(this, 500);
        }
    };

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
            this.total = model.sizeBytes;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ui = new TabiUi(this);
        LinearLayout root = ui.column();
        root.setPadding(ui.dp(20), ui.dp(28), ui.dp(20), ui.dp(20));
        root.addView(ui.text("离线准备", 30, true));
        root.addView(ui.text("出国前连 Wi-Fi 把下面的模型都下好，到了日本不用联网也能用。", 18, false));
        storageText = ui.text("", 18, false);
        storageText.setPadding(0, ui.dp(8), 0, ui.dp(8));
        root.addView(storageText);
        list = ui.column();
        root.addView(list);

        Button all = ui.mediumButton("全部下载", v -> startDownload(ModelCatalog.JAPANESE_VOICE));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ui.dp(16);
        root.addView(all, lp);
        Button importButton = ui.mediumButton("从手机存储导入", v -> pickArchive());
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ip.topMargin = ui.dp(10);
        root.addView(importButton, ip);
        TextView importHint = ui.text("网络下载太慢时：先用浏览器下载日语语音文件（" + fileName(ModelCatalog.JAPANESE_VOICE) + "），再点上面的按钮选这个文件。", 18, false);
        importHint.setPadding(0, ui.dp(8), 0, 0);
        root.addView(importHint);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(ui.background);
        scroll.addView(root);
        setContentView(scroll);
        buildList();
    }

    @Override
    protected void onResume() {
        super.onResume();
        main.post(refresher);
    }

    @Override
    protected void onPause() {
        super.onPause();
        main.removeCallbacks(refresher);
    }

    private static String fileName(ModelCatalog.Model m) {
        String url = m.urls[0];
        return url.substring(url.lastIndexOf('/') + 1);
    }

    private void buildList() {
        list.removeAllViews();
        Global global = (Global) getApplication();
        DownloadManager dm = new DownloadManager(this);
        addUpstreamRow("语音识别（Whisper）", dm.checkDownloadCompleted(global.getInitialDownloadInfo()));
        addUpstreamRow("翻译模型 HY-MT（约 1.8 GB）", dm.checkDownloadCompleted(global.getHyMtDownloadInfo()));
        addUpstreamRow("Tatoeba 例句库（可选）", dm.checkDownloadCompleted(global.getTatoebaDownloadInfo()));

        LinearLayout row = ui.column();
        row.setPadding(0, ui.dp(12), 0, 0);
        row.addView(ui.text(ModelCatalog.JAPANESE_VOICE.displayName + "（约 " + mb(ModelCatalog.JAPANESE_VOICE.sizeBytes) + "）", 20, true));
        voiceStatus = ui.text("", 18, false);
        row.addView(voiceStatus);
        voiceButton = ui.mediumButton("下载", v -> onVoiceButton());
        row.addView(voiceButton);
        list.addView(row);
        refreshVoiceRow();
    }

    private void addUpstreamRow(String name, boolean installed) {
        LinearLayout row = ui.column();
        row.setPadding(0, ui.dp(12), 0, 0);
        row.addView(ui.text(name, 20, true));
        TextView status = ui.text(installed ? "✅ 已下载" : "❌ 还没下载：点这里去“管理模型”下载", 18, false);
        if (!installed) {
            status.setOnClickListener(v -> {
                Intent intent = new Intent(this, SettingsActivity.class);
                intent.putExtra("startWithModelManager", true);
                startActivity(intent);
            });
        }
        row.addView(status);
        list.addView(row);
    }

    private void refreshVoiceRow() {
        if (voiceStatus == null) return;
        Job job = runningJob;
        boolean installed = ModelCatalog.isInstalled(this, ModelCatalog.JAPANESE_VOICE);
        if (job != null && !job.finished && job.model == ModelCatalog.JAPANESE_VOICE) {
            int pct = job.total > 0 ? (int) (job.done * 100 / job.total) : 0;
            voiceStatus.setText(job.status + "  " + pct + "%（" + mb(job.done) + " / " + mb(job.total) + "）");
            voiceButton.setText("暂停");
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if (installed) {
                voiceStatus.setText("✅ 已安装（日语朗读不需要联网）");
                voiceButton.setText("删除");
            } else {
                long partial = ResumableDownloader.partFile(archiveFile(ModelCatalog.JAPANESE_VOICE)).length();
                String err = job != null && job.error != null ? "❌ " + job.error + "\n" : "";
                voiceStatus.setText(err + (partial > 0 ? "已下载 " + mb(partial) + "，点“继续”接着下" : "还没下载。你的手机没有日语语音包时，需要它来朗读日语。"));
                voiceButton.setText(partial > 0 ? "继续" : "下载");
            }
        }
        long used = ModelInstaller.folderSize(getFilesDir());
        storageText.setText("旅日通已用 " + mb(used) + "，手机剩余 " + mb(freeBytes()));
    }

    private void onVoiceButton() {
        Job job = runningJob;
        if (job != null && !job.finished) {
            job.cancelled = true;
            Toast.makeText(this, "已暂停，下次点“继续”接着下载", Toast.LENGTH_SHORT).show();
            return;
        }
        if (ModelCatalog.isInstalled(this, ModelCatalog.JAPANESE_VOICE)) {
            ModelInstaller.deleteRecursively(ModelCatalog.installDir(this, ModelCatalog.JAPANESE_VOICE));
            Toast.makeText(this, "已删除日语朗读语音", Toast.LENGTH_SHORT).show();
            refreshVoiceRow();
            return;
        }
        startDownload(ModelCatalog.JAPANESE_VOICE);
    }

    private long freeBytes() {
        return new StatFs(getFilesDir().getAbsolutePath()).getAvailableBytes();
    }

    private File archiveFile(ModelCatalog.Model model) {
        return new File(ModelCatalog.rootDir(this), model.id + ".download");
    }

    private void startDownload(ModelCatalog.Model model) {
        if (ModelCatalog.isInstalled(this, model)) {
            Toast.makeText(this, "已经下载好了", Toast.LENGTH_SHORT).show();
            return;
        }
        Job current = runningJob;
        if (current != null && !current.finished) return;
        long needed = (long) (model.sizeBytes * 2.3) - ResumableDownloader.partFile(archiveFile(model)).length();
        if (freeBytes() < needed) {
            Toast.makeText(this, "手机空间不够：还需要约 " + mb(needed) + "，请先清理手机", Toast.LENGTH_LONG).show();
            return;
        }
        final Job job = new Job(model);
        runningJob = job;
        final File archive = archiveFile(model);
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            try {
                job.status = "正在下载…";
                new ResumableDownloader().download(model.urls, archive, model.sizeBytes, model.sha256, new ResumableDownloader.Listener() {
                    @Override public void onProgress(long downloadedBytes, long totalBytes) {
                        job.done = downloadedBytes;
                        job.total = totalBytes;
                        job.status = "正在下载…";
                    }
                    @Override public void onRetry(int attempt, int maxAttempts, String reason) {
                        job.status = "网络断了，自动重试（第 " + attempt + " 次）…";
                    }
                    @Override public boolean isCancelled() {
                        return job.cancelled;
                    }
                });
                install(app, job, archive);
            } catch (ResumableDownloader.CancelledException e) {
                job.error = null;
            } catch (ResumableDownloader.VerificationException e) {
                job.error = "下载的文件不完整或被改动过，已删除，请重新下载";
            } catch (IOException e) {
                job.error = "下载失败：网络不稳定。请换个网络或开关一下 VPN，再点“继续”";
            } finally {
                job.finished = true;
            }
        }, "tabitalk-model-download").start();
        refreshVoiceRow();
    }

    /** Verifies (already done by the downloader) and installs the archive, then turns the voice on. */
    private static void install(android.content.Context app, Job job, File archive) throws IOException {
        job.status = "正在解压（约 1 分钟）…";
        job.done = job.total;
        ModelInstaller.installTarBz2(archive, job.model.archivePrefix, ModelCatalog.installDir(app, job.model), job.model.requiredFiles);
        //noinspection ResultOfMethodCallIgnored
        archive.delete();
        afterInstall(app);
    }

    private static void afterInstall(android.content.Context app) {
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
        final ModelCatalog.Model model = ModelCatalog.JAPANESE_VOICE;
        final Job job = new Job(model);
        runningJob = job;
        final File archive = archiveFile(model);
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            File part = ResumableDownloader.partFile(archive);
            try {
                job.status = "正在复制文件…";
                File parent = part.getParentFile();
                if (parent != null && !parent.exists() && !parent.mkdirs()) throw new IOException("mkdirs");
                try (InputStream in = app.getContentResolver().openInputStream(uri); OutputStream out = new FileOutputStream(part)) {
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
                if (part.length() != model.sizeBytes || !ResumableDownloader.sha256(part).equalsIgnoreCase(model.sha256)) {
                    //noinspection ResultOfMethodCallIgnored
                    part.delete();
                    job.error = "这个文件不对：请选择 " + fileName(model) + "（" + mb(model.sizeBytes) + "）";
                    return;
                }
                if (!part.renameTo(archive)) throw new IOException("rename");
                install(app, job, archive);
            } catch (ResumableDownloader.CancelledException e) {
                //noinspection ResultOfMethodCallIgnored
                part.delete();
            } catch (IOException e) {
                job.error = "导入失败：" + e.getMessage();
            } finally {
                job.finished = true;
            }
        }, "tabitalk-model-import").start();
    }

    static String mb(long bytes) {
        return String.format(Locale.US, "%.0f MB", bytes / 1_000_000.0);
    }
}
