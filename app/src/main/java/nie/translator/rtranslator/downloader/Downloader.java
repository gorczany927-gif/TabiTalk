package nie.translator.rtranslator.downloader;


import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;


import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import nie.translator.rtranslator.Global;
import nie.translator.rtranslator.tools.DownloaderTools;
import nie.translator.rtranslator.voice_translation.neural_networks.NeuralNetworkApi;

public class Downloader {
    public static final int GENERAL_ERROR = 1;
    public static final int UNZIP_FAILED = 2;
    public static final int INTEGRITY_CHECK_FAILED = 3;
    private Global global;
    private final DownloadGroupInfo downloadGroupInfo;
    private ClientCallback callback;
    private int lastDownloadSuccessIndex = -1;
    private int id;
    private Handler mainHandler;
    private boolean downloadsStarted = false;
    @Nullable
    private Thread unzipThread = null;
    @Nullable
    private Thread testIntegrityThread = null;
    private Integer lastProg = null;
    private Long lastTime = null;

    public Downloader(DownloadGroupInfo downloadGroupInfo, Global global, int id, ClientCallback callback) {
        this.downloadGroupInfo = downloadGroupInfo;
        this.mainHandler = new android.os.Handler(Looper.getMainLooper());
        //this.downloadGroupInfo.setRunningDownloadIndex(-1);
        this.global = global;
        this.id = id;
        this.callback = callback;
    }

    public void startDownloads(){
        if(!downloadsStarted && downloadGroupInfo.downloadsInfo.length > 0 && !downloadGroupInfo.isAllDownloadCompleted()) {
            downloadsStarted = true;
            // eventual resume of the download based on the previous ones that have been completed
            // (or start from 0 if none of the previous ones are completed)
            int startIndex = downloadGroupInfo.getRunningDownloadIndex() != -1 ? downloadGroupInfo.getRunningDownloadIndex() : findFirstIncompletedDownload();
            if(startIndex < downloadGroupInfo.downloadsInfo.length) {
                DownloadInfo startDownload = downloadGroupInfo.downloadsInfo[startIndex];
                if(startIndex > 0) lastDownloadSuccessIndex = startIndex-1;
                downloadGroupInfo.setRunningDownloadIndex(startIndex);
                int percentageTotalProgress = calculateTotalProgress(lastDownloadSuccessIndex + 1, 0);
                if (!startDownload.isDownloadCompleted()) {
                    startDownload(startIndex);
                } else {
                    if (startDownload.shouldUnzip() && !startDownload.isUnzipped()) {
                        unzipRunningDownloadAndTestIntegrity(percentageTotalProgress);
                    } else {
                        if (startDownload.shouldTestIntegrity() && !startDownload.isIntegrityTested()) {
                            testRunningDownloadIntegrity(percentageTotalProgress, startDownload.getInternalFolder());
                        } else {
                            startNextDownload();
                        }
                    }
                }
            }else{
                // the download group is completed even if for some errors the group is not marked as completed
                downloadGroupInfo.setAllDownloadCompleted(true);
                callback.onAllCompleted(downloadGroupInfo);
            }
        }
    }

    public void pauseDownloads(){
        int currentDownloadIndex = downloadGroupInfo.getRunningDownloadIndex();
        if(currentDownloadIndex != -1) {
            if(downloadGroupInfo.getRunningDownload().isDownloading()) {
                stopFetch();
            }else if(downloadGroupInfo.getRunningDownload().isUnzipping()){
                if(unzipThread != null){
                    unzipThread.interrupt();
                }
            }else if(downloadGroupInfo.getRunningDownload().isTestingIntegrity()){
                if(testIntegrityThread != null){
                    testIntegrityThread.interrupt();
                }
            }
            downloadGroupInfo.setRunningDownloadIndex(-1);
            downloadsStarted = false;
        }
    }

    public void cancelDownloads(){
        downloadsStarted = false;
        int currentDownloadIndex = downloadGroupInfo.getRunningDownloadIndex();
        if(currentDownloadIndex != -1) {
            if(downloadGroupInfo.getRunningDownload().isDownloading()) {
                // we cancel the current download
                stopFetch();
            }else if(downloadGroupInfo.getRunningDownload().isUnzipping()){
                if(unzipThread != null){
                    unzipThread.interrupt();
                }
            }else if(downloadGroupInfo.getRunningDownload().isTestingIntegrity()){
                if(testIntegrityThread != null){
                    testIntegrityThread.interrupt();
                }
            }
        } else {
            // in case the download is paused, we still cancel it
            int index = findFirstIncompletedDownload();
            if (index < downloadGroupInfo.downloadsInfo.length) {
                DownloadInfo startDownload = downloadGroupInfo.downloadsInfo[index];
                if (startDownload != null && startDownload.isDownloading()) {
                    // we cancel the current download
                    stopFetch();
                }
            }
        }
        downloadGroupInfo.setRunningDownloadIndex(-1);
        // we delete the already downloaded files of this group of download
        DownloaderTools.deleteDownloadedFiles(downloadGroupInfo);
    }

    public DownloadGroupInfo getDownloadGroupInfo() {
        return downloadGroupInfo;
    }

    public int getId() {
        return id;
    }

    @Override
    public boolean equals(@Nullable Object obj) {
        if(obj instanceof DownloadGroupInfo) {
            return downloadGroupInfo.equals(obj);
        }
        return super.equals(obj);
    }

    public int findFirstIncompletedDownload(){
        return DownloaderTools.findFirstIncompletedDownload(downloadGroupInfo);
    }

    private void startDownload(int index){
        downloadGroupInfo.setRunningDownloadIndex(index);
        downloadGroupInfo.getRunningDownload().setCurrentError(-1);
        if (fetch != null) return;   // already in progress, no second one
        fetch = new Fetch(downloadGroupInfo.downloadsInfo[index]);
        fetch.start();
    }

    @Nullable
    private volatile Fetch fetch;
    private static final java.util.concurrent.ConcurrentHashMap<String, Object> ONE_WRITER = new java.util.concurrent.ConcurrentHashMap<>();

    /** Stops the running transfer; what has arrived is kept and the next start continues from there. */
    void stopFetch() {
        Fetch f = fetch;
        fetch = null;
        if (f != null) f.cancelled = true;
    }

    /**
     * TabiTalk: downloads one file with the app's own ResumableDownloader. The library used before (PRDownloader) started
     * again from zero after a lost connection (seen on an emulated phone, 2026-12-29: 1.15 GB → 0.11 GB), which over a
     * dropping VPN means never finishing. One attempt per thread; the service starts the next one.
     */
    private class Fetch extends Thread {
        final DownloadInfo info;
        volatile boolean cancelled = false;

        Fetch(DownloadInfo info) { super("tabitalk-download"); this.info = info; }

        @Override
        public void run() {
            android.os.PowerManager.WakeLock awake = null;
            try {
                android.os.PowerManager pm = (android.os.PowerManager) global.getSystemService(android.content.Context.POWER_SERVICE);
                awake = pm.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "tabitalk:download");
                awake.acquire(6 * 3600 * 1000L);   // the screen may go off during 1.8 GB
            } catch (RuntimeException ignored) { }
            try {
                nie.translator.rtranslator.tabitalk.ResumableDownloader d = new nie.translator.rtranslator.tabitalk.ResumableDownloader();
                d.setMaxAttempts(1);
                // a transfer that was paused may still be waiting for its last bytes: never two writers on one file
                synchronized (ONE_WRITER.computeIfAbsent(info.getDestinationCompletePath(), k -> new Object())) {
                if (cancelled) return;
                d.download(new String[]{info.getUrl()}, new File(info.getDestinationPath(), info.getName()), 0, null, new nie.translator.rtranslator.tabitalk.ResumableDownloader.Listener() {
                    @Override public void onProgress(long bytes, long total) { mainHandler.post(() -> { if (!cancelled) onBytes(bytes / 1000); }); }
                    @Override public void onRetry(int attempt, int maxAttempts, String reason) { }
                    @Override public boolean isCancelled() { return cancelled; }
                });
                }
                mainHandler.post(() -> { if (!cancelled) { fetch = null; onFetched(); } });
            } catch (nie.translator.rtranslator.tabitalk.ResumableDownloader.CancelledException ignored) {
            } catch (IOException | RuntimeException e) {
                Log.e("download error", info.getName() + "    " + e);
                mainHandler.post(() -> { if (!cancelled) { fetch = null; onFetchError(); } });
            } finally {
                if (awake != null && awake.isHeld()) awake.release();
            }
        }
    }

    private void onBytes(long downloadedKb) {
        long currentTime = System.currentTimeMillis();
        int runningDownloadIndex = downloadGroupInfo.getRunningDownloadIndex();
        if (runningDownloadIndex == -1 || downloadGroupInfo.getRunningDownload().isDownloadCompleted()) return;
        int percentageProgress = calculateProgress(runningDownloadIndex, downloadedKb);
        // Only update if progress percentage changed
        if (lastProg != null && lastProg == percentageProgress) return;
        if (lastTime != null && (currentTime - lastTime < 100) && percentageProgress < 100) return;
        lastProg = percentageProgress;
        lastTime = currentTime;
        int percentageTotalProgress = calculateTotalProgress(lastDownloadSuccessIndex, downloadedKb);
        downloadGroupInfo.setCurrentProgress(percentageTotalProgress);
        downloadGroupInfo.downloadsInfo[runningDownloadIndex].setCurrentProgress(percentageProgress);
        callback.onProgress(downloadGroupInfo, downloadGroupInfo.downloadsInfo[runningDownloadIndex], percentageTotalProgress, percentageProgress, false, false);
    }

    private void onFetched() {
        int runningDownloadIndex = downloadGroupInfo.getRunningDownloadIndex();
        if (runningDownloadIndex == -1 || downloadGroupInfo.getRunningDownload().isDownloadCompleted()) return;
        DownloadInfo finishedDownload = downloadGroupInfo.downloadsInfo[runningDownloadIndex];
        int percentageTotalProgress = calculateTotalProgress(lastDownloadSuccessIndex + 1, 0);
        downloadGroupInfo.setCurrentProgress(percentageTotalProgress);
        finishedDownload.setCurrentProgress(100);
        finishedDownload.setDownloadCompleted(true);
        callback.onDownloadCompleted(downloadGroupInfo, finishedDownload);
        if (finishedDownload.shouldUnzip()) {
            unzipRunningDownloadAndTestIntegrity(percentageTotalProgress);
        } else if (finishedDownload.shouldTestIntegrity()) {
            testRunningDownloadIntegrity(percentageTotalProgress, null);
        } else {
            startNextDownload();
        }
    }

    private void onFetchError() {
        int runningDownloadIndex = downloadGroupInfo.getRunningDownloadIndex();
        if (runningDownloadIndex == -1 || downloadGroupInfo.getRunningDownload().isDownloadCompleted()) return;
        DownloadInfo download = downloadGroupInfo.downloadsInfo[runningDownloadIndex];
        download.setCurrentError(GENERAL_ERROR);
        downloadGroupInfo.setRunningDownloadIndex(-1);
        downloadsStarted = false;
        lastProg = null;   // so that the page shows the first bytes after the break
        callback.onError(downloadGroupInfo, download, GENERAL_ERROR);
    }

    private void unzipRunningDownloadAndTestIntegrity(int percentageTotalProgress){
        int runningDownloadIndex = downloadGroupInfo.getRunningDownloadIndex();
        if(runningDownloadIndex != -1) {
            downloadGroupInfo.getRunningDownload().setCurrentError(-1);
            DownloadInfo finishedDownload = downloadGroupInfo.downloadsInfo[runningDownloadIndex];
            callback.onProgress(downloadGroupInfo, downloadGroupInfo.downloadsInfo[runningDownloadIndex], percentageTotalProgress, 100, true, false);
            unpackZip(finishedDownload.destinationPath, finishedDownload.name, new UnpackListener() {
                @Override
                public void onSuccess(String topInternalFolder) {
                    downloadGroupInfo.downloadsInfo[runningDownloadIndex].setUnzipped(true);
                    downloadGroupInfo.downloadsInfo[runningDownloadIndex].setInternalFolder(topInternalFolder);
                    if (finishedDownload.shouldTestIntegrity()) {
                        testRunningDownloadIntegrity(percentageTotalProgress, topInternalFolder);
                    } else {
                        startNextDownload();
                    }
                }

                @Override
                public void onFailure() {
                    int runningDownloadIndex = downloadGroupInfo.getRunningDownloadIndex();
                    if (runningDownloadIndex >= 0) {
                        downloadGroupInfo.downloadsInfo[runningDownloadIndex].setCurrentError(UNZIP_FAILED);
                    }
                    downloadGroupInfo.setRunningDownloadIndex(-1);
                    downloadsStarted = false;
                    callback.onError(downloadGroupInfo, finishedDownload, UNZIP_FAILED);
                }
            });
        }
    }

    private void testRunningDownloadIntegrity(int percentageTotalProgress, @Nullable String internalFolder) {
        int runningDownloadIndex = downloadGroupInfo.getRunningDownloadIndex();
        if(runningDownloadIndex != -1) {
            downloadGroupInfo.getRunningDownload().setCurrentError(-1);
            DownloadInfo finishedDownload = downloadGroupInfo.downloadsInfo[runningDownloadIndex];
            callback.onProgress(downloadGroupInfo, downloadGroupInfo.downloadsInfo[runningDownloadIndex], percentageTotalProgress, 100, false, true);
            NeuralNetworkApi.InitListener listener = new NeuralNetworkApi.InitListener() {
                @Override
                public void onInitializationFinished() {
                    mainHandler.post(() -> {
                        testIntegrityThread = null;
                        downloadGroupInfo.downloadsInfo[runningDownloadIndex].setIntegrityTested(true);
                        callback.onIntegrityTestCompleted(downloadGroupInfo, downloadGroupInfo.downloadsInfo[runningDownloadIndex]);
                        startNextDownload();
                    });
                }

                @Override
                public void onError(int[] reasons, long value) {
                    mainHandler.post(() -> {
                        testIntegrityThread = null;
                        int runningDownloadIndex1 = downloadGroupInfo.getRunningDownloadIndex();
                        if (runningDownloadIndex1 >= 0) {
                            downloadGroupInfo.downloadsInfo[runningDownloadIndex1].setCurrentError(INTEGRITY_CHECK_FAILED);
                        }
                        downloadGroupInfo.setRunningDownloadIndex(-1);
                        downloadsStarted = false;
                        callback.onError(downloadGroupInfo, finishedDownload, INTEGRITY_CHECK_FAILED);
                    });
                }
            };
            if (internalFolder == null && !finishedDownload.shouldUnzip()) {  //it is null only when we downloaded a file, not a .zip folder
                testIntegrityThread = new Thread(new Runnable() {
                    @Override
                    public void run() {
                        NeuralNetworkApi.testModelIntegrity(global, finishedDownload.getDestinationCompletePath(), listener);
                    }
                });
                testIntegrityThread.start();
            } else if (internalFolder != null && finishedDownload.shouldUnzip) {  //if it is not null it means that we should test the models inside the top folder of an extracted .zip file
                testIntegrityThread = new Thread(new Runnable() {
                    @Override
                    public void run() {
                        String folderPath;
                        if (!internalFolder.isEmpty()) {
                            folderPath = finishedDownload.getDestinationPath() + "/" + internalFolder + "/";
                        } else {
                            folderPath = finishedDownload.getDestinationPath();
                        }
                        NeuralNetworkApi.testFolderIntegrity(global, folderPath, listener);
                    }
                });
                testIntegrityThread.start();
            } else {
                listener.onError(new int[]{GENERAL_ERROR}, 0);
            }
        }
    }

    private void startNextDownload(){
        int runningDownloadIndex = downloadGroupInfo.getRunningDownloadIndex();
        if (runningDownloadIndex < downloadGroupInfo.downloadsInfo.length - 1) {
            // we start the next download and notify the end of the current one
            lastDownloadSuccessIndex = runningDownloadIndex;
            callback.onCompleted(downloadGroupInfo, downloadGroupInfo.downloadsInfo[runningDownloadIndex]);
            // we eventually skip already completed operations (this will only be done for fixes of already completed downloads, normally this will execute startDownload(startIndex))
            int startIndex = runningDownloadIndex+1;
            DownloadInfo startDownload = downloadGroupInfo.downloadsInfo[startIndex];
            downloadGroupInfo.setRunningDownloadIndex(startIndex);
            int percentageTotalProgress = calculateTotalProgress(lastDownloadSuccessIndex + 1, 0);
            if (!startDownload.isDownloadCompleted()) {
                startDownload(startIndex);
            } else {
                if (startDownload.shouldUnzip() && !startDownload.isUnzipped()) {
                    unzipRunningDownloadAndTestIntegrity(percentageTotalProgress);
                } else {
                    if (startDownload.shouldTestIntegrity() && !startDownload.isIntegrityTested()) {
                        testRunningDownloadIntegrity(percentageTotalProgress, startDownload.getInternalFolder());
                    } else {
                        startNextDownload();
                    }
                }
            }
        } else {
            //we notify the end of all downloads
            downloadGroupInfo.setAllDownloadCompleted(true);
            callback.onAllCompleted(downloadGroupInfo);
        }
    }

    private int calculateTotalProgress(int lastDownloadSuccessIndex, long downloadedKb) {
        if(lastDownloadSuccessIndex <= downloadGroupInfo.downloadsInfo.length-1) {
            double totalSize = 0;
            for (DownloadInfo downloadInfo : downloadGroupInfo.downloadsInfo) {
                totalSize = totalSize + downloadInfo.getSize();
            }
            int baseProgress = 0;
            double baseSize = 0;
            for (int i = 0; i <= lastDownloadSuccessIndex; i++) {
                baseSize = baseSize + downloadGroupInfo.downloadsInfo[i].getSize();
            }
            baseProgress = (int) ((baseSize * 100) / totalSize);
            int currentProgress = (int) (((downloadedKb) * 100) / totalSize);
            return Math.min(baseProgress + currentProgress, 100);
        }else{
            return 100;
        }
    }

    private int calculateProgress(int downloadIndex, long downloadedKb){
        if(downloadIndex >= 0 && downloadIndex < downloadGroupInfo.downloadsInfo.length) {
            double totalSizeKb = downloadGroupInfo.downloadsInfo[downloadIndex].getSize();
            return Math.min((int) ((downloadedKb * 100) / totalSizeKb), 100);
        }else{
            return 0;
        }
    }

    private void unpackZip(String path, String zipname, UnpackListener listener) {
        if(unzipThread == null) {
            unzipThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    boolean success = true;
                    Path zipPath = Paths.get(path + zipname);
                    String topFolder = null;

                    if (new File(zipPath.toString()).exists()) {   //if the zip file is not present, very likely it has been deleted after the unzip and there has been some error in updating the status, so we consider the unpack successful.

                        // Using try-with-resources ensures streams close safely even on early exit
                        try (InputStream is = Files.newInputStream(zipPath);
                             ZipInputStream zis = new ZipInputStream(new BufferedInputStream(is))) {

                            ZipEntry ze;
                            byte[] buffer = new byte[1024];
                            int count;

                            while ((ze = zis.getNextEntry()) != null) {
                                // Check for interrupt in the outer loop
                                if (Thread.currentThread().isInterrupted()) {
                                    success = false;
                                    break;
                                }

                                String filename = ze.getName();

                                if (topFolder == null && filename.contains("/")) {
                                    topFolder = filename.substring(0, filename.indexOf("/"));
                                }

                                File destFile = new File(path + filename);

                                // --- RESUME LOGIC ---
                                // If the final destination file/folder already exists, it was successfully
                                // completely extracted in a previous run. We can safely skip it.
                                if (destFile.exists()) {
                                    zis.closeEntry();
                                    continue;
                                }

                                // Need to create directories if not exists, or
                                // it will generate an Exception...
                                if (ze.isDirectory()) {
                                    destFile.mkdirs();
                                    zis.closeEntry();
                                    continue;
                                } else if (destFile.getParentFile() != null) {
                                    // in the case the zip file does not indicate its internal folders as entries but only the files with the internal folders as path,
                                    // in this way we create recursively all the missing folders in the file path
                                    destFile.getParentFile().mkdirs();
                                }

                                // --- ATOMIC WRITE LOGIC ---
                                // Write to a temporary file first
                                File tmpFile = new File(path + filename + ".tmp");
                                boolean fileComplete = true;

                                try (FileOutputStream fout = new FileOutputStream(tmpFile)) {
                                    while ((count = zis.read(buffer)) != -1) {
                                        // Check for interrupt in the inner byte loop for immediate response
                                        if (Thread.currentThread().isInterrupted()) {
                                            fileComplete = false;
                                            break;
                                        }
                                        fout.write(buffer, 0, count);
                                    }
                                }

                                if (!fileComplete) {
                                    // Thread was interrupted mid-file.
                                    // Clean up the incomplete temp file and halt extraction.
                                    tmpFile.delete();
                                    success = false;
                                    break;
                                }

                                // File is completely unzipped! Rename .tmp to the final filename.
                                if (!tmpFile.renameTo(destFile)) {
                                    tmpFile.delete();
                                    success = false;
                                    break;
                                }
                                zis.closeEntry();
                            }

                        } catch (IOException e) {
                            e.printStackTrace();
                            success = false;
                        }

                        // If we stopped due to an interrupt, exit without deleting the zip or calling listeners
                        if (Thread.currentThread().isInterrupted()) return;

                        if (success) {
                            try {
                                Files.delete(zipPath);
                            } catch (IOException e) {
                                e.printStackTrace();
                                success = false;
                            }
                        }
                    }

                    if (topFolder == null) topFolder = "";

                    if (success) {
                        String finalTopFolder = topFolder;
                        mainHandler.post(() -> {
                            unzipThread = null;
                            if (listener != null) listener.onSuccess(finalTopFolder);
                        });
                    } else {
                        mainHandler.post(() -> {
                            unzipThread = null;
                            if (listener != null) listener.onFailure();
                        });
                    }
                }
            });
            unzipThread.start();
        }
    }

    public abstract static class ClientCallback {
        public abstract void onProgress(DownloadGroupInfo downloadGroup, DownloadInfo download, int totalProgress, int progress, boolean unzipping, boolean testingIntegrity);
        public void onDownloadCompleted(DownloadGroupInfo downloadGroup, DownloadInfo download){}
        public void onUnzippingCompleted(DownloadGroupInfo downloadGroup, DownloadInfo download){}
        public void onIntegrityTestCompleted(DownloadGroupInfo downloadGroup, DownloadInfo download){}
        public abstract void onCompleted(DownloadGroupInfo downloadGroup, DownloadInfo download);
        public abstract void onAllCompleted(DownloadGroupInfo downloadGroup);
        public abstract void onError(DownloadGroupInfo downloadGroup, DownloadInfo download, int reason);
    }

    public abstract static class UnpackListener {
        public abstract void onSuccess(String topInternalFolder);
        public abstract void onFailure();
    }

    public static class DownloadError {
        public DownloadInfo downloadInfo;
        public int reason;

        public DownloadError(DownloadInfo downloadInfo, int reason) {
            this.downloadInfo = downloadInfo;
            this.reason = reason;
        }
    }
}

