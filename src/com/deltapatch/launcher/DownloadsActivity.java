package com.deltapatch.launcher;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A durable list of downloads; items stay here until the user removes them. */
public final class DownloadsActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private LinearLayout items;
    private TextView summary;
    private LinearLayout emptyState;
    private final Map<Long, Row> rows = new HashMap<>();

    private static final class Row {
        LinearLayout card;
        TextView title, file, state;
        ProgressBar progress;
        android.widget.Button primary, remove;
        LinearLayout actions;
    }

    private final Runnable refreshLoop = new Runnable() {
        @Override public void run() {
            if (!isFinishing() && !isDestroyed()) {
                refresh();
                handler.postDelayed(this, 1000);
            }
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LauncherUi.applyWindow(this);
        LinearLayout page = LauncherUi.page(this);
        LinearLayout header = new LinearLayout(this);
        header.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView title = LauncherUi.title(this, "Downloads");
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(LauncherUi.button(this, "Back", v -> finish(), false));
        page.addView(header);
        summary = LauncherUi.muted(this, "Downloads keep running when you leave GameBanana.");
        summary.setPadding(0, 0, 0, LauncherUi.dp(this, 12));
        page.addView(summary);
        ScrollView scroll = new ScrollView(this);
        items = new LinearLayout(this);
        items.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(items);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(page);
    }

    @Override protected void onResume() {
        super.onResume();
        handler.removeCallbacks(refreshLoop);
        handler.post(refreshLoop);
    }

    @Override protected void onPause() {
        handler.removeCallbacks(refreshLoop);
        super.onPause();
    }

    private void refresh() {
        List<DownloadStore.Entry> downloads = DownloadStore.list(this);
        Set<Long> current = new HashSet<>();
        int active = 0, paused = 0, ready = 0, failed = 0;
        for (DownloadStore.Entry entry : downloads) {
            current.add(entry.id);
            if (entry.state == DownloadStore.RUNNING) active++;
            if (entry.state == DownloadStore.PAUSED) paused++;
            if (entry.state == DownloadStore.READY) ready++;
            if (entry.state == DownloadStore.FAILED) failed++;
            Row row = rows.get(entry.id);
            if (row == null) {
                row = createRow(entry);
                rows.put(entry.id, row);
                items.addView(row.card);
            }
            updateRow(row, entry);
        }
        for (Long id : new HashSet<>(rows.keySet())) {
            if (!current.contains(id)) {
                Row removed = rows.remove(id);
                items.removeView(removed.card);
            }
        }
        summary.setText(downloads.isEmpty()
                ? "Your GameBanana downloads will stay here until you remove them."
                : active + " downloading  ·  " + paused + " paused  ·  " + ready + " ready  ·  " + failed + " failed");
        if (downloads.isEmpty()) {
            if (emptyState == null) {
                emptyState = LauncherUi.card(this);
                emptyState.addView(LauncherUi.heading(this, "Nothing downloaded yet"));
                TextView body = LauncherUi.muted(this, "Downloads from GameBanana stay here, even after you leave browsing.");
                body.setPadding(0, LauncherUi.dp(this, 6), 0, 0);
                emptyState.addView(body);
            }
            if (emptyState.getParent() == null) items.addView(emptyState, 0, bottomRow());
        } else if (emptyState != null && emptyState.getParent() == items) {
            items.removeView(emptyState);
        }
    }

    private Row createRow(DownloadStore.Entry entry) {
        Row row = new Row();
        row.card = LauncherUi.card(this);
        row.card.setLayoutParams(bottomRow());
        row.title = LauncherUi.heading(this, "");
        row.card.addView(row.title);
        row.file = LauncherUi.muted(this, "");
        row.file.setPadding(0, LauncherUi.dp(this, 4), 0, 0);
        row.card.addView(row.file);
        row.state = LauncherUi.muted(this, "");
        row.state.setPadding(0, LauncherUi.dp(this, 6), 0, 0);
        row.card.addView(row.state);
        row.progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        row.progress.setMax(1000);
        row.card.addView(row.progress);
        row.actions = new LinearLayout(this);
        row.primary = LauncherUi.button(this, "Install", v -> { }, true);
        row.remove = LauncherUi.button(this, "Remove", v -> { }, false);
        row.actions.addView(row.primary, weighted());
        row.actions.addView(row.remove, weighted());
        row.card.addView(row.actions);
        return row;
    }

    private void updateRow(Row row, DownloadStore.Entry entry) {
        row.title.setText(entry.title.isEmpty() ? entry.fileName : entry.title);
        row.file.setText(entry.fileName);
        boolean transferring = entry.state == DownloadStore.RUNNING || entry.state == DownloadStore.PAUSED;
        row.progress.setVisibility(transferring ? View.VISIBLE : View.GONE);
        if (transferring) {
            String progress = entry.total > 0
                    ? Store.human(entry.downloaded) + " of " + Store.human(entry.total)
                    : Store.human(entry.downloaded) + " downloaded";
            row.state.setText(entry.state == DownloadStore.PAUSED ? entry.error + " · " + progress : "Downloading · " + progress);
            row.progress.setIndeterminate(entry.total <= 0);
            if (entry.total > 0) row.progress.setProgress((int) Math.min(1000L, entry.downloaded * 1000 / entry.total));
            row.primary.setVisibility(View.GONE);
            row.remove.setText("Cancel");
            row.remove.setOnClickListener(v -> { DownloadStore.remove(this, entry); refresh(); });
        } else if (entry.state == DownloadStore.READY) {
            row.state.setText("Downloaded · " + Store.human(new File(entry.path).length()));
            row.primary.setVisibility(View.VISIBLE);
            row.primary.setText("Install");
            row.primary.setOnClickListener(v -> install(entry));
            row.remove.setText("Remove");
            row.remove.setOnClickListener(v -> { DownloadStore.remove(this, entry); refresh(); });
        } else {
            row.state.setText("Download failed · " + entry.error);
            row.primary.setVisibility(View.VISIBLE);
            row.primary.setText("Retry");
            row.primary.setOnClickListener(v -> {
                DownloadStore.remove(this, entry);
                DownloadStore.enqueue(this, entry.title, entry.fileName, entry.url, entry.total);
                refresh();
            });
            row.remove.setText("Remove");
            row.remove.setOnClickListener(v -> { DownloadStore.remove(this, entry); refresh(); });
        }
    }

    private void install(DownloadStore.Entry entry) {
        if (!new File(entry.path).isFile()) {
            refresh();
            return;
        }
        Intent result = new Intent();
        result.putExtra("zip", entry.path);
        result.putExtra("name", entry.fileName);
        result.putExtra("modTitle", entry.title);
        result.putExtra("downloadId", entry.id);
        setResult(RESULT_OK, result);
        finish();
    }

    private LinearLayout.LayoutParams bottomRow() {
        LinearLayout.LayoutParams lp = LauncherUi.row();
        lp.bottomMargin = LauncherUi.dp(this, 10);
        return lp;
    }

    private LinearLayout.LayoutParams weighted() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMarginEnd(LauncherUi.dp(this, 6));
        return lp;
    }
}
