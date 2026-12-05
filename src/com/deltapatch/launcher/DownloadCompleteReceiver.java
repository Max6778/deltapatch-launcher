package com.deltapatch.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Moves completed files out of DownloadManager's temporary folder into the durable queue. */
public final class DownloadCompleteReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null || !android.app.DownloadManager.ACTION_DOWNLOAD_COMPLETE.equals(intent.getAction())) return;
        long id = intent.getLongExtra(android.app.DownloadManager.EXTRA_DOWNLOAD_ID, -1);
        if (id < 0) return;
        Context app = context.getApplicationContext();
        PendingResult pending = goAsync();
        new Thread(() -> {
            try { DownloadStore.promote(app, id); }
            finally { pending.finish(); }
        }).start();
    }
}
