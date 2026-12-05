package com.deltapatch.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Main launcher screen for starting the game and managing mods and downloads. */
public class LauncherActivity extends Activity {
    private static final int REQ_FILE = 1, REQ_OGG = 2, REQ_DATAWIN = 3, REQ_BROWSE = 4, REQ_DETAILS = 5, REQ_DOWNLOADS = 6;
    private static final String GAME = "com.hadrian.deltarune.RunnerActivity";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable downloadRefresh = new Runnable() {
        @Override public void run() {
            refreshDownloadSummary();
            if (!isFinishing() && !isDestroyed()) ui.postDelayed(this, 3000);
        }
    };
    private LinearLayout modList;
    private TextView status, crashNote, bundleNote;
    private TextView modsSummary, downloadsSummary;
    private ProgressBar bar;
    private Button play, original;
    private ScrollView mainScroll;
    private LinearLayout modsSection;
    private View mainContent;
    private volatile boolean busy;
    private int pendingChapter = 3;
    private Mod pendingMod;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        CrashLog.install(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(LauncherUi.BG);
        getWindow().setNavigationBarColor(LauncherUi.BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(LauncherUi.BG);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(18), dp(10), dp(18), dp(8));
        LinearLayout identity = new LinearLayout(this);
        identity.setOrientation(LinearLayout.VERTICAL);
        TextView title = LauncherUi.title(this, "DELTARUNE");
        title.setTextSize(24);
        title.setLetterSpacing(0.045f);
        identity.addView(title);
        TextView label = LauncherUi.muted(this, "PATCH LAUNCHER");
        label.setTextSize(10);
        label.setLetterSpacing(0.12f);
        identity.addView(label);
        top.addView(identity, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(LauncherUi.button(this, "Settings", v -> settings(), false));
        root.addView(top);

        mainScroll = new ScrollView(this);
        mainScroll.setClipToPadding(false);
        mainScroll.setPadding(0, dp(4), 0, dp(12));
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18), 0, dp(18), dp(14));
        mainScroll.addView(content);
        root.addView(mainScroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setPadding(dp(18), dp(18), dp(18), dp(16));
        hero.setBackground(roundRect(0xFF14283A, dp(20)));
        TextView heroTitle = LauncherUi.heading(this, "Ready for another run?");
        heroTitle.setTextSize(22);
        hero.addView(heroTitle);
        bundleNote = LauncherUi.muted(this, "");
        bundleNote.setPadding(0, dp(7), 0, dp(12));
        hero.addView(bundleNote);
        LinearLayout playRow = new LinearLayout(this);
        play = LauncherUi.button(this, "PLAY WITH MODS", v -> play(true), true);
        original = LauncherUi.button(this, "Play original", v -> play(false), false);
        playRow.addView(play, new LinearLayout.LayoutParams(0, dp(58), 1.4f));
        LinearLayout.LayoutParams originalParams = new LinearLayout.LayoutParams(0, dp(58), 1f);
        originalParams.leftMargin = dp(8);
        playRow.addView(original, originalParams);
        hero.addView(playRow);
        status = LauncherUi.muted(this, "Ready.");
        status.setPadding(0, dp(12), 0, 0);
        hero.addView(status);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        hero.addView(bar);
        content.addView(hero, sectionMargin());

        crashNote = LauncherUi.text(this, "");
        crashNote.setTextColor(0xFFFFB4AB);
        crashNote.setPadding(dp(14), dp(12), dp(14), dp(12));
        crashNote.setBackground(roundRect(0xFF351D23, dp(14)));
        crashNote.setOnClickListener(v -> showLogs());
        content.addView(crashNote, sectionMargin());

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.VERTICAL);
        TextView actionTitle = LauncherUi.heading(this, "Find your next mod");
        actionTitle.setPadding(0, dp(4), 0, dp(10));
        actions.addView(actionTitle);
        actions.addView(LauncherUi.button(this, "Browse GameBanana", v ->
                startActivityForResult(new Intent(this, ModBrowserActivity.class), REQ_BROWSE), true));
        actions.addView(LauncherUi.button(this, "Add from device", v -> addMod(), false));
        content.addView(actions, sectionMargin());

        LinearLayout downloadCard = LauncherUi.card(this);
        LinearLayout downloadHeader = new LinearLayout(this);
        downloadHeader.setGravity(Gravity.CENTER_VERTICAL);
        downloadHeader.addView(LauncherUi.heading(this, "Your downloads"), new LinearLayout.LayoutParams(0, -2, 1f));
        downloadCard.addView(downloadHeader);
        downloadsSummary = LauncherUi.muted(this, "");
        downloadsSummary.setPadding(0, dp(4), 0, 0);
        downloadCard.addView(downloadsSummary);
        TextView downloadHint = LauncherUi.muted(this, "Transfers continue in the background. Files stay here until you remove them.");
        downloadHint.setPadding(0, dp(5), 0, dp(10));
        downloadCard.addView(downloadHint);
        downloadCard.addView(LauncherUi.button(this, "Open downloads", v ->
                startActivityForResult(new Intent(this, DownloadsActivity.class), REQ_DOWNLOADS), false));
        content.addView(downloadCard, sectionMargin());

        modsSection = new LinearLayout(this);
        modsSection.setOrientation(LinearLayout.VERTICAL);
        LinearLayout modsHeading = new LinearLayout(this);
        modsHeading.setGravity(Gravity.CENTER_VERTICAL);
        TextView modsTitle = LauncherUi.heading(this, "Installed mods");
        modsHeading.addView(modsTitle, new LinearLayout.LayoutParams(0, -2, 1f));
        modsSummary = LauncherUi.muted(this, "");
        modsHeading.addView(modsSummary);
        modsSection.setPadding(0, dp(4), 0, 0);
        modsSection.addView(modsHeading);
        modList = new LinearLayout(this);
        modList.setOrientation(LinearLayout.VERTICAL);
        modsSection.addView(modList);
        content.addView(modsSection, sectionMargin());

        TextView toolsTitle = LauncherUi.heading(this, "More");
        toolsTitle.setPadding(0, dp(4), 0, dp(9));
        content.addView(toolsTitle);
        LinearLayout tools = new LinearLayout(this);
        tools.addView(LauncherUi.button(this, "Game files", v -> gameFiles(), false), weight());
        Button saves = LauncherUi.button(this, "Saves", v -> startActivity(new Intent(this, SavesActivity.class)), false);
        LinearLayout.LayoutParams savesParams = weight();
        savesParams.leftMargin = dp(8);
        tools.addView(saves, savesParams);
        content.addView(tools, sectionMargin());
        content.addView(LauncherUi.button(this, "Restore original game files", v -> restore(), false), sectionMargin());

        LinearLayout navigation = new LinearLayout(this);
        navigation.setPadding(dp(10), dp(7), dp(10), dp(7));
        navigation.setBackgroundColor(0xFF111B27);
        navigation.addView(LauncherUi.button(this, "Home", v -> mainScroll.smoothScrollTo(0, 0), true), weight());
        navigation.addView(LauncherUi.button(this, "Mods", v -> mainScroll.smoothScrollTo(0, modsSection.getTop()), false), weight());
        navigation.addView(LauncherUi.button(this, "Downloads", v ->
                startActivityForResult(new Intent(this, DownloadsActivity.class), REQ_DOWNLOADS), false), weight());
        navigation.addView(LauncherUi.button(this, "Settings", v -> settings(), false), weight());
        root.addView(navigation);

        mainContent = root;
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
        ui.removeCallbacks(downloadRefresh);
        ui.post(downloadRefresh);
    }

    @Override protected void onPause() {
        ui.removeCallbacks(downloadRefresh);
        super.onPause();
    }

    // ---------------------------------------------------------------- list

    private String bundledSummary() {
        List<Integer> bundled = PatchEngine.bundledChapters(this);
        if (bundled.isEmpty()) return "No PC data.win is bundled in this build. Mods must be made for the Android game files.";
        StringBuilder sb = new StringBuilder("Game files: ");
        for (int i = 0; i < bundled.size(); i++) {
            int ch = bundled.get(i);
            if (i > 0) sb.append("  |  ");
            sb.append(ch == 0 ? "menu" : "ch" + ch);
            int n = PatchEngine.bundledNames(this, ch).size() + Sources.userFiles(this, ch).size();
            if (n > 1) sb.append(" (").append(n).append(" versions)");
        }
        return sb.toString();
    }

    private void refresh() {
        bundleNote.setText(bundledSummary());

        File last = newestCrash();
        long seen = Store.prefs(this).getLong("crashSeen", 0);
        if (last != null && last.lastModified() > seen) {
            crashNote.setText("The app crashed last time. Tap here to read the log.");
            crashNote.setVisibility(View.VISIBLE);
        } else {
            crashNote.setVisibility(View.GONE);
        }

        modList.removeAllViews();
        List<Mod> mods = Mod.list(this);
        modsSummary.setText(mods.size() + (mods.size() == 1 ? " mod" : " mods"));
        refreshDownloadSummary();
        if (mods.isEmpty()) {
            TextView t = new TextView(this);
            t.setText("No mods yet. Add a ZIP, RAR, or 7z archive or an .xdelta patch, or browse GameBanana.");
            t.setTextColor(LauncherUi.MUTED);
            t.setPadding(dp(14), dp(18), dp(14), dp(18));
            t.setBackground(roundRect(LauncherUi.SURFACE, dp(14)));
            modList.addView(t);
        }
        for (final Mod m : mods) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(8), dp(7), dp(6), dp(7));
            row.setBackground(roundRect(LauncherUi.SURFACE, dp(14)));
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowParams.bottomMargin = dp(7);
            if (m.icon().isFile()) {
                try {
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inSampleSize = 4;
                    Bitmap bm = BitmapFactory.decodeFile(m.icon().getAbsolutePath(), o);
                    if (bm != null) {
                        ImageView iv = new ImageView(this);
                        iv.setImageBitmap(bm);
                        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                        row.addView(iv, new LinearLayout.LayoutParams(dp(44), dp(44)));
                    }
                } catch (Throwable ignored) { }
            }
            LinearLayout mid = new LinearLayout(this);
            mid.setOrientation(LinearLayout.VERTICAL);
            CheckBox cb = new CheckBox(this);
            cb.setText(m.name);
            cb.setTextColor(LauncherUi.TEXT);
            cb.setChecked(m.enabled);
            cb.setOnCheckedChangeListener((v, on) -> m.setEnabled(this, on));
            mid.addView(cb);
            TextView info = new TextView(this);
            info.setTextSize(11);
            info.setTextColor(LauncherUi.MUTED);
            info.setText(infoLine(m));
            info.setPadding(dp(32), 0, 0, 0);
            info.setOnClickListener(v -> details(m));
            mid.addView(info);
            row.addView(mid, weight());
            row.addView(btn("i", v -> details(m)));
            modList.addView(row, rowParams);
        }
    }

    private void refreshDownloadSummary() {
        if (downloadsSummary == null) return;
        int active = 0, paused = 0, ready = 0, failed = 0;
        for (DownloadStore.Entry entry : DownloadStore.list(this)) {
            if (entry.state == DownloadStore.RUNNING) active++;
            else if (entry.state == DownloadStore.PAUSED) paused++;
            else if (entry.state == DownloadStore.READY) ready++;
            else if (entry.state == DownloadStore.FAILED) failed++;
        }
        int total = active + paused + ready + failed;
        downloadsSummary.setText(total == 0 ? "No downloads yet"
                : active + " downloading · " + paused + " paused · " + ready + " ready"
                + (failed == 0 ? "" : " · " + failed + " failed"));
    }

    private String infoLine(Mod m) {
        StringBuilder sb = new StringBuilder(m.chapter == 0 ? "menu" : "chapter " + m.chapter);
        if (!m.group.isEmpty()) sb.insert(0, "Pack: " + m.group + "  ·  ");
        if (!m.version.isEmpty()) sb.append("  \u00b7  v").append(m.version);
        if (!m.author.isEmpty()) sb.append("  \u00b7  by ").append(m.author);
        int n = m.oggs().size();
        if (n > 0) sb.append("  \u00b7  ").append(n).append(" music");
        String f = m.fit(this);
        if (f.isEmpty()) sb.append("\nnot checked against your game files yet");
        else if (f.equals("none")) sb.append("\n\u2716 does not fit your game files (tap for help)");
        else sb.append("\n\u2714 fits ").append(f);
        return sb.toString();
    }

    private void details(final Mod m) {
        Intent i = new Intent(this, ModDetailsActivity.class);
        i.putExtra("id", m.id);
        startActivityForResult(i, REQ_DETAILS);
    }

    // ---------------------------------------------------------------- add a mod

    private void addMod() {
        pick(REQ_FILE, false);
        status.setText("Pick a ZIP, RAR, or 7z mod archive, or an .xdelta patch.");
    }

    private void pick(int req, boolean multiple) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        if (multiple) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(i, req);
    }

    private static boolean startsWith(File f, int... magic) {
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            for (int m : magic) if (in.read() != m) return false;
            return true;
        } catch (Exception e) { return false; }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null) return;
        if (req == REQ_DOWNLOADS || req == REQ_BROWSE) {
            String path = data.getStringExtra("zip");
            if (path == null) return;
            File file = new File(path);
            String name = data.getStringExtra("name");
            String title = data.getStringExtra("modTitle");
            setBusy(true);
            status.setText("Looking inside " + (name == null ? file.getName() : name) + "...");
            new Thread(() -> handleIncoming(file, name == null ? file.getName() : name, false,
                    title == null ? "" : title.trim())).start();
            return;
        }
        if (req == REQ_DETAILS) {
            refresh();
            String action = data.getStringExtra("action");
            if ("check".equals(action)) {
                Mod m = Mod.byId(this, data.getStringExtra("id"));
                if (m != null) checkMods(Collections.singletonList(m), true);
            } else if ("game_file".equals(action)) {
                pendingChapter = data.getIntExtra("chapter", 3);
                pick(REQ_DATAWIN, false);
            }
            return;
        }
        if (req == REQ_FILE && data.getData() != null) {
            final Uri u = data.getData();
            setBusy(true);
            status.setText("Reading the file...");
            new Thread(() -> {
                try {
                    String name = Store.displayName(this, u);
                    File tmp = new File(Store.dir(this, "tmp"), "incoming.bin");
                    try (java.io.InputStream in = getContentResolver().openInputStream(u)) {
                        if (in == null) throw new java.io.IOException("Cannot open the file");
                        Store.copy(in, tmp);
                    }
                    handleIncoming(tmp, name, true);
                } catch (final Exception e) {
                    CrashLog.note(this, "add mod failed: " + e);
                    ui.post(() -> { setBusy(false); status.setText("Could not read that file: " + e.getMessage()); });
                }
            }).start();
        } else if (req == REQ_DATAWIN && data.getData() != null) {
            final Uri u = data.getData();
            final int ch = pendingChapter;
            setBusy(true);
            new Thread(() -> {
                try {
                    File f = Sources.importFile(getApplicationContext(), ch, u,
                            (d, t) -> ui.post(() -> bar.setProgress((int) (d * 1000 / Math.max(1, t)))));
                    CrashLog.note(this, "imported game file " + f.getName() + " for chapter " + ch);
                    ui.post(() -> { setBusy(false); bar.setProgress(0); status.setText("Imported " + Sources.shortName(f) + "."); refresh(); });
                    List<Mod> same = new ArrayList<>();
                    for (Mod m : Mod.list(this)) if (m.chapter == ch) same.add(m);
                    if (!same.isEmpty()) ui.post(() -> checkMods(same, true));
                } catch (final Exception e) {
                    CrashLog.note(this, "import data.win failed: " + e);
                    ui.post(() -> { setBusy(false); bar.setProgress(0); status.setText("Import failed: " + e.getMessage()); });
                }
            }).start();
        } else if (req == REQ_OGG && pendingMod != null) {
            final List<Uri> uris = new ArrayList<>();
            ClipData cd = data.getClipData();
            if (cd != null) for (int i = 0; i < cd.getItemCount(); i++) uris.add(cd.getItemAt(i).getUri());
            else if (data.getData() != null) uris.add(data.getData());
            final Mod m = pendingMod;
            pendingMod = null;
            setBusy(true);
            status.setText("Copying music...");
            new Thread(() -> {
                int n = 0;
                for (Uri u : uris) {
                    try {
                        Store.copyFromUri(this, u, m.oggDir());
                        n++;
                    } catch (Exception e) { CrashLog.note(this, "music copy failed: " + e); }
                }
                final int cnt = n;
                ui.post(() -> { setBusy(false); status.setText(cnt + " music file(s) added."); refresh(); });
            }).start();
        }
    }

    /** A picked or downloaded archive or bare patch. Runs on a worker thread. */
    private void handleIncoming(final File f, final String name, final boolean deleteAfter) {
        handleIncoming(f, name, deleteAfter, "");
    }

    private void handleIncoming(final File f, final String name, final boolean deleteAfter, final String preferredName) {
        try {
            if (ModArchive.detect(f) != null) {
                final ModArchive.Scan scan = ModArchive.scan(f);
                if (preferredName != null && !preferredName.trim().isEmpty()) scan.name = preferredName.trim();
                ui.post(() -> { setBusy(false); reviewZip(f, name, scan, deleteAfter); });
            } else if (startsWith(f, 0xD6, 0xC3, 0xC4)) {
                final int ch = ModArchive.guessChapter(name);
                ui.post(() -> {
                    setBusy(false);
                    if (ch >= 0) installSingle(f, name, ch, deleteAfter, preferredName);
                    else askChapter("Which chapter is " + name + " for?", c2 -> {
                        if (c2 < 0) { status.setText("Cancelled."); if (deleteAfter) f.delete(); }
                        else installSingle(f, name, c2, deleteAfter, preferredName);
                    });
                });
            } else {
                if (deleteAfter) f.delete();
                ui.post(() -> { setBusy(false); status.setText(name + " is not a supported ZIP, RAR, 7z, or .xdelta file."); });
            }
        } catch (final Exception e) {
            CrashLog.note(this, "reading " + name + " failed: " + e);
            if (deleteAfter) f.delete();
            ui.post(() -> { setBusy(false); status.setText("Could not read " + name + ": " + e.getMessage()); });
        }
    }

    private interface IntCallback { void got(int v); }

    /** Asks for a chapter; calls back with 0 (menu), 1..5, or -1 when cancelled. */
    private void askChapter(String title, final IntCallback cb) {
        String[] items = {"Chapter 1", "Chapter 2", "Chapter 3", "Chapter 4", "Chapter 5", "Chapter select (menu)"};
        new AlertDialog.Builder(this).setTitle(title)
                .setItems(items, (d, w) -> cb.got(w == 5 ? 0 : w + 1))
                .setOnCancelListener(d -> cb.got(-1)).show();
    }

    private void installSingle(final File f, final String name, final int ch, final boolean deleteAfter) {
        installSingle(f, name, ch, deleteAfter, "");
    }

    private void installSingle(final File f, final String name, final int ch, final boolean deleteAfter, final String preferredName) {
        status.setText("Adding the mod...");
        new Thread(() -> {
            try {
                Vcdiff.requiredSourceSize(f); // throws if this is not an xdelta/VCDIFF patch
                String sourceName = name;
                int dot = sourceName.lastIndexOf('.');
                if (dot > 0) sourceName = sourceName.substring(0, dot);
                String displayName = preferredName == null || preferredName.trim().isEmpty() ? sourceName : preferredName.trim();
                boolean gml = name.toLowerCase(java.util.Locale.ROOT).contains("android");
                final Mod m = Mod.create(this, displayName, displayName, ch, gml, null);
                Store.copy(f, m.patch());
                if (deleteAfter) f.delete();
                CrashLog.note(this, "added mod " + m.name + " for chapter " + m.chapter);
                ui.post(() -> {
                    refresh();
                    checkMods(Collections.singletonList(m), false);
                    new AlertDialog.Builder(this).setTitle("Add music?")
                            .setMessage("Optional: add .ogg music files for this mod.")
                            .setPositiveButton("Add music", (d, w) -> { pendingMod = m; pick(REQ_OGG, true); })
                            .setNegativeButton("Skip", null).show();
                });
            } catch (final Exception e) {
                if (deleteAfter) f.delete();
                CrashLog.note(this, "add mod failed: " + e);
                ui.post(() -> status.setText("That file is not a usable .xdelta patch: " + e.getMessage()));
            }
        }).start();
    }

    private void reviewZip(final File zip, final String name, final ModArchive.Scan scan, final boolean deleteAfter) {
        if (scan.items.isEmpty()) {
            if (deleteAfter) zip.delete();
            status.setText("No patch found in " + name + ".");
            new AlertDialog.Builder(this).setTitle("No .xdelta patch in this archive")
                    .setMessage(scan.fullDataWin
                            ? "This mod ships a whole game file (data.win) instead of a patch. The launcher can only use .xdelta patches."
                            : "This archive has no .xdelta patch. Open the mod page and look for another download.")
                    .setPositiveButton("OK", null).show();
            return;
        }
        resolveChapters(zip, name, scan, deleteAfter, 0);
    }

    private void resolveChapters(final File zip, final String name, final ModArchive.Scan scan, final boolean deleteAfter, final int from) {
        for (int i = from; i < scan.items.size(); i++) {
            final ModArchive.Item it = scan.items.get(i);
            if (it.chapter >= 0) continue;
            final int next = i + 1;
            askChapter("Which chapter is " + it.entry.substring(it.entry.lastIndexOf('/') + 1) + " for?", c2 -> {
                it.chapter = c2;
                it.how = "your choice";
                resolveChapters(zip, name, scan, deleteAfter, next);
            });
            return;
        }
        confirmZip(zip, name, scan, deleteAfter);
    }

    private void confirmZip(final File zip, final String name, final ModArchive.Scan scan, final boolean deleteAfter) {
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (ModArchive.Item it : scan.items) {
            if (it.chapter < 0) continue;
            n++;
            sb.append(it.chapter == 0 ? "menu" : "chapter " + it.chapter).append(":  ")
                    .append(it.entry.substring(it.entry.lastIndexOf('/') + 1))
                    .append("  (").append(it.how).append(")\n");
        }
        if (!scan.oggs.isEmpty()) sb.append("\n").append(scan.oggs.size()).append(" music file(s) will be added.");
        if (n == 0) {
            if (deleteAfter) zip.delete();
            status.setText("Nothing to install.");
            return;
        }
        String head = scan.name + (scan.version.isEmpty() ? "" : "  v" + scan.version)
                + (scan.author.isEmpty() ? "" : "\nby " + scan.author) + "\n\n";
        new AlertDialog.Builder(this).setTitle("Install " + n + " patch" + (n > 1 ? "es" : "") + "?")
                .setMessage(head + sb)
                .setPositiveButton("Install", (d, w) -> installZip(zip, scan, deleteAfter))
                .setNegativeButton("Cancel", (d, w) -> { if (deleteAfter) zip.delete(); status.setText("Cancelled."); })
                .setOnCancelListener(d -> { if (deleteAfter) zip.delete(); }).show();
    }

    private void installZip(final File zip, final ModArchive.Scan scan, final boolean deleteAfter) {
        status.setText("Installing...");
        setBusy(true);
        new Thread(() -> {
            final List<String> notes = new ArrayList<>();
            try {
                final List<Mod> mods = ModArchive.install(this, zip, scan, notes, null);
                CrashLog.note(this, "installed " + mods.size() + " mod(s) from " + zip.getName());
                if (deleteAfter) zip.delete();
                ui.post(() -> {
                    setBusy(false);
                    refresh();
                    if (mods.isEmpty()) {
                        status.setText("Nothing was installed.");
                        new AlertDialog.Builder(this).setMessage(notes.isEmpty() ? "No patch could be installed." : listOf(notes))
                                .setPositiveButton("OK", null).show();
                    } else {
                        status.setText(mods.size() + " mod(s) installed. Checking them against your game files...");
                        checkMods(mods, false);
                    }
                });
            } catch (final Exception e) {
                if (deleteAfter) zip.delete();
                CrashLog.note(this, "install failed: " + e);
                ui.post(() -> { setBusy(false); status.setText("Install failed: " + e.getMessage()); });
            }
        }).start();
    }

    private static String listOf(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (String s : l) sb.append("\u2022 ").append(s).append('\n');
        return sb.toString().trim();
    }

    // ---------------------------------------------------------------- does the mod fit?

    /** Quick test of each mod against every game file we have; then tells what to do if one does not fit. */
    private void checkMods(final List<Mod> mods, final boolean alwaysShow) {
        if (busy) { status.setText("Wait for the current job to finish."); return; }
        setBusy(true);
        final Context c = getApplicationContext();
        new Thread(() -> {
            final List<String> lines = new ArrayList<>();
            final List<Mod> bad = new ArrayList<>();
            final List<Sources.Fit> badFit = new ArrayList<>();
            for (Mod m : mods) {
                Sources.Fit f = Sources.check(c, m.chapter, m.patch(), s -> ui.post(() -> status.setText(m.name + ": " + s)));
                if (f.fits) {
                    m.setFit(c, f.label);
                    lines.add("\u2714 " + m.name + " fits " + f.label);
                } else if (!f.error.isEmpty()) {
                    lines.add("? " + m.name + ": " + f.error);
                } else {
                    m.setFit(c, "none");
                    bad.add(m);
                    badFit.add(f);
                    lines.add("\u2716 " + m.name + " does not fit (tried " + f.tried + ")");
                }
            }
            ui.post(() -> {
                setBusy(false);
                refresh();
                status.setText(bad.isEmpty() ? "Check done." : "Some mods do not fit your game files.");
                if (bad.isEmpty() && !alwaysShow) return;
                AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(bad.isEmpty() ? "Fit check" : "Version problem")
                        .setNegativeButton("Keep it", null);
                if (bad.isEmpty()) {
                    b.setMessage(listOf(lines)).setPositiveButton("OK", null);
                } else {
                    final Mod first = bad.get(0);
                    Sources.Fit ff = badFit.get(0);
                    b.setMessage(listOf(lines) + "\n\nThe mod was made for another version of the game"
                            + (ff.need > 0 ? " (it needs a game file of at least " + Store.human(ff.need) + ")" : "")
                            + ".\n\nYou can import your own data.win of the right version. On a PC with Steam it is in "
                            + "steamapps/common/DELTARUNE/" + (first.chapter == 0 ? "" : "chapter" + first.chapter + "_windows/")
                            + "data.win (the mod page usually says which game version it needs).")
                            .setPositiveButton("Import data.win for chapter " + first.chapter,
                                    (d, w) -> { pendingChapter = first.chapter; pick(REQ_DATAWIN, false); });
                }
                b.show();
            });
        }).start();
    }

    // ---------------------------------------------------------------- game files

    private void gameFiles() {
        final String[] names = new String[6];
        for (int ch = 0; ch <= 5; ch++) {
            StringBuilder sb = new StringBuilder(ch == 0 ? "Chapter select (menu)" : "Chapter " + ch);
            List<String> b = PatchEngine.bundledNames(this, ch);
            List<File> u = Sources.userFiles(this, ch);
            sb.append("\n  bundled: ").append(b.isEmpty() ? "none" : joinNames(b));
            if (!u.isEmpty()) {
                sb.append("\n  imported: ");
                for (int i = 0; i < u.size(); i++) sb.append(i > 0 ? ", " : "").append(Sources.shortName(u.get(i)));
            }
            names[ch] = sb.toString();
        }
        new AlertDialog.Builder(this).setTitle("Game files (tap a chapter)")
                .setItems(names, (d, w) -> chapterFiles(w))
                .setNegativeButton("Close", null).show();
    }

    private static String joinNames(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < l.size(); i++) sb.append(i > 0 ? ", " : "").append(l.get(i));
        return sb.toString();
    }

    private void chapterFiles(final int ch) {
        final List<File> u = Sources.userFiles(this, ch);
        final List<String> items = new ArrayList<>();
        items.add("Import a data.win from Steam");
        for (File f : u) items.add("Remove imported: " + Sources.shortName(f) + " (" + Store.human(f.length()) + ")");
        new AlertDialog.Builder(this).setTitle(ch == 0 ? "Chapter select" : "Chapter " + ch)
                .setItems(items.toArray(new String[0]), (d, w) -> {
                    if (w == 0) { pendingChapter = ch; pick(REQ_DATAWIN, false); }
                    else {
                        File f = u.get(w - 1);
                        if (!f.delete()) {
                            status.setText("Could not remove " + Sources.shortName(f));
                            return;
                        }
                        status.setText("Removed " + Sources.shortName(f));
                        refresh();
                        List<Mod> affected = new ArrayList<>();
                        for (Mod m : Mod.list(this)) if (m.chapter == ch) affected.add(m);
                        if (!affected.isEmpty()) checkMods(affected, true);
                    }
                }).setNegativeButton("Back", (d, w) -> gameFiles()).show();
    }

    // ---------------------------------------------------------------- play / restore

    private List<Mod> enabledMods() {
        List<Mod> out = new ArrayList<>();
        for (Mod m : Mod.list(this)) if (m.enabled) out.add(m);
        return out;
    }

    private void setBusy(boolean b) {
        busy = b;
        if (mainContent != null) setControlsEnabled(mainContent, !b);
        play.setEnabled(!b);
        original.setEnabled(!b);
    }

    private void setControlsEnabled(View view, boolean enabled) {
        if (view == status || view == bar) return;
        view.setEnabled(enabled);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) setControlsEnabled(group.getChildAt(i), enabled);
        }
    }

    private void play(final boolean withMods) {
        if (busy) return;
        setBusy(true);
        bar.setProgress(0);
        final Context c = getApplicationContext();
        new Thread(() -> {
            try {
                PatchEngine.Log lg = s -> ui.post(() -> status.setText(s));
                if (withMods) {
                    List<Mod> on = enabledMods();
                    CrashLog.note(c, "Play with " + on.size() + " mod(s)");
                    PatchEngine.apply(c, on, (d, t) -> ui.post(() -> bar.setProgress((int) (d * 1000 / Math.max(1, t)))), lg);
                } else {
                    CrashLog.note(c, "Play original");
                    SaveStore.backup(c);
                    PatchEngine.unpatchAll(c);
                }
                ui.post(() -> { setBusy(false); startGame(); });
            } catch (final Throwable t) {
                CrashLog.write(c, "Patch failed", t);
                ui.post(() -> {
                    setBusy(false);
                    bar.setProgress(0);
                    new AlertDialog.Builder(this).setTitle("Could not apply the mods")
                            .setMessage(String.valueOf(t.getMessage()) + "\n\nThe details were saved in Logs. Nothing was changed for the failed chapter.")
                            .setPositiveButton("Play original", (d, w) -> play(false))
                            .setNegativeButton("OK", null).show();
                });
            }
        }).start();
    }

    private void restore() {
        if (busy) return;
        new AlertDialog.Builder(this).setTitle("Restore original")
                .setMessage("Switch every mod off and remove the patched game files. The mods stay in the list and your saves are backed up first.")
                .setPositiveButton("Restore", (d, w) -> {
                    setBusy(true);
                    status.setText("Backing up saves and restoring original files...");
                    new Thread(() -> {
                        try {
                            SaveStore.backup(getApplicationContext());
                            PatchEngine.restoreOriginal(getApplicationContext());
                            CrashLog.note(this, "Restored original files");
                            ui.post(() -> { setBusy(false); status.setText("Original files restored."); refresh(); });
                        } catch (final Throwable e) {
                            CrashLog.write(getApplicationContext(), "Restore failed", e);
                            ui.post(() -> { setBusy(false); status.setText("Restore failed: " + e.getMessage()); });
                        }
                    }).start();
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void startGame() {
        int mode = Store.prefs(this).getInt("ctlmode", 0);
        if (mode != 0) SaveStore.writeTouchConfig(this, mode == 2);
        Intent i = new Intent();
        i.setComponent(new ComponentName(getPackageName(), GAME));
        // The overlay hook needs the chapter name; without it Overlay.attach skipped the pad.
        if (mode != 2) {
            for (Mod m : enabledMods()) {
                String wad = "chapter" + m.chapter + ".wad";
                if (new File(Store.dir(this, "patched"), wad).isFile()) {
                    i.putExtra("wad", wad);
                    break;
                }
            }
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
        finish();
    }

    // ---------------------------------------------------------------- settings

    private void settings() {
        startActivity(new Intent(this, SettingsActivity.class));
    }

    // ---------------------------------------------------------------- logs

    private File newestCrash() {
        File[] fs = CrashLog.dir(this).listFiles();
        File best = null;
        if (fs != null) for (File f : fs) if (f.getName().startsWith("crash-") && (best == null || f.lastModified() > best.lastModified())) best = f;
        return best;
    }

    private void showLogs() {
        File[] fs = CrashLog.dir(this).listFiles();
        if (fs == null) fs = new File[0];
        Arrays.sort(fs, new Comparator<File>() {
            public int compare(File a, File b) { return Long.compare(b.lastModified(), a.lastModified()); }
        });
        final List<File> list = new ArrayList<>();
        Collections.addAll(list, fs);
        String[] names = new String[list.size() + 1];
        names[0] = ">> Save the game's log now (use right after the game showed an error)";
        for (int i = 0; i < list.size(); i++) names[i + 1] = list.get(i).getName();
        Store.prefs(this).edit().putLong("crashSeen", System.currentTimeMillis()).apply();
        crashNote.setVisibility(View.GONE);
        new AlertDialog.Builder(this).setTitle("Logs")
                .setItems(names, (d, w) -> {
                    if (w == 0) {
                        status.setText("Saving the log...");
                        new Thread(() -> {
                            final File f = CrashLog.capture(getApplicationContext());
                            ui.post(() -> {
                                if (f == null) status.setText("Could not read the system log.");
                                else { status.setText("Saved " + f.getName()); viewLog(f); }
                            });
                        }).start();
                    } else {
                        viewLog(list.get(w - 1));
                    }
                }).show();
    }

    private void viewLog(File f) {
        String text;
        try {
            byte[] b = Store.readBytes(f);
            text = new String(b, 0, Math.min(b.length, 120 * 1024), "UTF-8");
        } catch (Exception e) { text = "Cannot read: " + e; }
        final String shown = text;
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(11);
        t.setTextIsSelectable(true);
        t.setPadding(dp(10), dp(8), dp(10), dp(8));
        ScrollView s = new ScrollView(this);
        s.addView(t);
        new AlertDialog.Builder(this).setTitle(f.getName()).setView(s)
                .setPositiveButton("Share", (d, w) -> {
                    Intent i = new Intent(Intent.ACTION_SEND);
                    i.setType("text/plain");
                    i.putExtra(Intent.EXTRA_TEXT, shown);
                    startActivity(Intent.createChooser(i, "Share log"));
                })
                .setNegativeButton("Close", null).show();
    }

    // ---------------------------------------------------------------- helpers

    private Button btn(String t, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(t);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    private LinearLayout.LayoutParams sectionMargin() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(18);
        return lp;
    }

    private android.graphics.drawable.GradientDrawable roundRect(int color, int radius) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
