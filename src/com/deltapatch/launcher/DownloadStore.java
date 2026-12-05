package com.deltapatch.launcher;

import android.app.DownloadManager;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;

/** Persistent records for GameBanana downloads managed by Android's DownloadManager. */
final class DownloadStore {
    private static final String PREFIX = "gbDownload.";
    static final int RUNNING = 1, READY = 2, FAILED = 3, PAUSED = 4;

    static final class Entry {
        final long id;
        final String title, fileName, path, tempPath, url;
        final int state;
        final long downloaded, total;
        final String error;

        Entry(long id, String title, String fileName, String path, String tempPath, String url, int state,
              long downloaded, long total, String error) {
            this.id = id;
            this.title = title;
            this.fileName = fileName;
            this.path = path;
            this.tempPath = tempPath;
            this.url = url;
            this.state = state;
            this.downloaded = downloaded;
            this.total = total;
            this.error = error;
        }
    }

    private DownloadStore() { }

    static long enqueue(Context context, String title, String fileName, String url, long expectedSize) {
        Context app = context.getApplicationContext();
        File directory = Store.dir(app, "downloads");
        File tempDirectory = Store.dir(app, "tmp");
        String safe = fileName.replaceAll("[\\\\/:*?\"<>|]", "_");
        String storedName = java.util.UUID.randomUUID().toString().substring(0, 8) + "-" + safe;
        File target = new File(directory, storedName);
        File temporary = new File(tempDirectory, "gamebanana-" + storedName);

        DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
        request.setTitle(title == null || title.isEmpty() ? safe : title);
        request.setDescription(safe + " · DeltaPatch Launcher");
        request.addRequestHeader("User-Agent", "DeltaPatchLauncher/1.0 (Android)");
        request.addRequestHeader("Accept", "application/octet-stream,*/*");
        request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
        request.setAllowedOverMetered(true);
        File external = app.getExternalFilesDir(null);
        if (external == null || !directory.getAbsolutePath().startsWith(external.getAbsolutePath()))
            throw new IllegalStateException("Android app storage is unavailable. Check your free space and try again.");
        String relative = external.toURI().relativize(temporary.toURI()).getPath();
        request.setDestinationInExternalFilesDir(app, null, relative);

        DownloadManager manager = (DownloadManager) app.getSystemService(Context.DOWNLOAD_SERVICE);
        long id = manager.enqueue(request);
        JSONObject record = new JSONObject();
        try {
            record.put("title", title == null ? "" : title);
            record.put("fileName", safe);
            record.put("path", target.getAbsolutePath());
            record.put("tempPath", temporary.getAbsolutePath());
            record.put("url", url);
            record.put("expected", expectedSize);
        } catch (Exception ignored) { }
        Store.prefs(app).edit().putString(PREFIX + id, record.toString()).apply();
        return id;
    }

    static List<Entry> list(Context context) {
        Context app = context.getApplicationContext();
        Map<String, ?> all = Store.prefs(app).getAll();
        List<Entry> entries = new ArrayList<>();
        DownloadManager manager = (DownloadManager) app.getSystemService(Context.DOWNLOAD_SERVICE);
        for (Map.Entry<String, ?> pref : all.entrySet()) {
            if (!pref.getKey().startsWith(PREFIX) || !(pref.getValue() instanceof String)) continue;
            long id;
            try { id = Long.parseLong(pref.getKey().substring(PREFIX.length())); }
            catch (NumberFormatException ignored) { continue; }
            try {
                JSONObject record = new JSONObject((String) pref.getValue());
                int state = FAILED;
                long downloaded = 0, total = record.optLong("expected", 0);
                String error = "Download record could not be found.";
                Cursor cursor = manager.query(new DownloadManager.Query().setFilterById(id));
                if (cursor != null) {
                    try {
                        if (cursor.moveToFirst()) {
                            int status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                            downloaded = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                            long reported = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                            if (reported > 0) total = reported;
                            if (status == DownloadManager.STATUS_SUCCESSFUL) {
                                promote(app, id);
                                File output = new File(record.optString("path"));
                                String lower = record.optString("fileName").toLowerCase(java.util.Locale.ROOT);
                                boolean archive = lower.endsWith(".zip") || lower.endsWith(".rar") || lower.endsWith(".7z");
                                boolean valid = output.isFile() && (archive ? ModArchive.detect(output) != null : startsWithVcdiff(output));
                                state = valid ? READY : FAILED;
                                error = valid ? "" : "The downloaded file is missing or has the wrong file type.";
                            } else if (status == DownloadManager.STATUS_FAILED) {
                                int reason = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON));
                                state = FAILED;
                                error = readableError(reason);
                            } else if (status == DownloadManager.STATUS_PAUSED) {
                                state = PAUSED;
                                int reason = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON));
                                error = pausedMessage(reason);
                            } else {
                                state = RUNNING;
                                error = "";
                            }
                        }
                    } finally { cursor.close(); }
                }
                entries.add(new Entry(id, record.optString("title"), record.optString("fileName"),
                        record.optString("path"), record.optString("tempPath"), record.optString("url"),
                        state, downloaded, total, error));
            } catch (Exception ignored) { }
        }
        Collections.sort(entries, (a, b) -> Long.compare(b.id, a.id));
        return entries;
    }

    static void remove(Context context, Entry entry) {
        Context app = context.getApplicationContext();
        DownloadManager manager = (DownloadManager) app.getSystemService(Context.DOWNLOAD_SERVICE);
        manager.remove(entry.id);
        new File(entry.path).delete();
        new File(entry.tempPath).delete();
        Store.prefs(app).edit().remove(PREFIX + entry.id).apply();
    }

    static synchronized void promote(Context context, long id) {
        Context app = context.getApplicationContext();
        String value = Store.prefs(app).getString(PREFIX + id, null);
        if (value == null) return;
        try {
            JSONObject record = new JSONObject(value);
            File source = new File(record.optString("tempPath"));
            File destination = new File(record.optString("path"));
            if (!source.isFile()) return;
            if (destination.isFile() && destination.length() == source.length()) return;
            if (destination.exists()) destination.delete();
            File parent = destination.getParentFile();
            if (parent != null) parent.mkdirs();
            if (!source.renameTo(destination)) {
                Store.copy(source, destination);
                if (destination.length() != source.length()) {
                    destination.delete();
                    return;
                }
                source.delete();
            }
        } catch (Exception ignored) { }
    }

    private static boolean startsWithVcdiff(File file) {
        try (java.io.FileInputStream in = new java.io.FileInputStream(file)) {
            return in.read() == 0xD6 && in.read() == 0xC3 && in.read() == 0xC4;
        } catch (Exception ignored) { return false; }
    }

    private static String readableError(int reason) {
        if (reason == DownloadManager.ERROR_INSUFFICIENT_SPACE) return "Not enough free storage space.";
        if (reason == DownloadManager.ERROR_DEVICE_NOT_FOUND) return "Storage is unavailable.";
        if (reason == DownloadManager.ERROR_CANNOT_RESUME) return "The download could not resume. Retry it.";
        if (reason == DownloadManager.ERROR_UNHANDLED_HTTP_CODE) return "GameBanana rejected the download request.";
        if (reason == DownloadManager.ERROR_HTTP_DATA_ERROR) return "The download was interrupted. Retry it.";
        if (reason == DownloadManager.ERROR_FILE_ERROR) return "Android could not save the downloaded file.";
        return "The download failed. Check your connection and retry.";
    }

    private static String pausedMessage(int reason) {
        if (reason == DownloadManager.PAUSED_WAITING_FOR_NETWORK) return "Paused · waiting for a connection";
        if (reason == DownloadManager.PAUSED_QUEUED_FOR_WIFI) return "Paused · waiting for Wi-Fi";
        if (reason == DownloadManager.PAUSED_WAITING_TO_RETRY) return "Paused · will retry automatically";
        return "Paused";
    }
}
