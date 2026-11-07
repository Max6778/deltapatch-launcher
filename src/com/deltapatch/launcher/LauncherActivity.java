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

/** Launcher: list of mods on top, Play / Play original at the bottom. */
public class LauncherActivity extends Activity {
    private static final int REQ_FILE = 1, REQ_OGG = 2, REQ_DATAWIN = 3, REQ_BROWSE = 4;
    private static final String GAME = "com.hadrian.deltarune.RunnerActivity";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private LinearLayout modList;
    private TextView status, crashNote, bundleNote;
    private ProgressBar bar;
    private Button play, original;
    private View mainContent;
    private volatile boolean busy;
    private int pendingChapter = 3;
    private Mod pendingMod;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        CrashLog.install(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        int p = dp(12);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(p, p, p, p);
        root.setBackgroundColor(0xFF10131B);

        TextView title = new TextView(this);
        title.setText("DELTARUNE mods");
        title.setTextSize(26);
        title.setTextColor(0xFFF4F6FF);
        title.setPadding(0, dp(4), 0, dp(8));
        root.addView(title);

        bundleNote = new TextView(this);
        bundleNote.setTextSize(12);
        bundleNote.setTextColor(0xFFB8C3D8);
        bundleNote.setPadding(dp(12), dp(10), dp(12), dp(10));
        bundleNote.setBackground(roundRect(0xFF1D2432, dp(12)));
        root.addView(bundleNote);

        crashNote = new TextView(this);
        crashNote.setTextColor(0xFFFFA7A7);
        crashNote.setBackground(roundRect(0xFF382126, dp(12)));
        crashNote.setPadding(0, dp(6), 0, dp(6));
        crashNote.setOnClickListener(v -> showLogs());
        root.addView(crashNote);

        TextView mh = new TextView(this);
        mh.setText("Mods (tick the ones to play, tap a name for details)");
        mh.setTextSize(15);
        mh.setTextColor(0xFFF4F6FF);
        mh.setPadding(0, dp(8), 0, dp(2));
        root.addView(mh);

        ScrollView sv = new ScrollView(this);
        modList = new LinearLayout(this);
        modList.setOrientation(LinearLayout.VERTICAL);
        sv.addView(modList);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout tools = new LinearLayout(this);
        tools.addView(btn("Add mod", v -> addMod()), weight());
        tools.addView(btn("Browse GameBanana", v -> startActivityForResult(new Intent(this, ModBrowserActivity.class), REQ_BROWSE)), weight());
        tools.addView(btn("Saves", v -> startActivity(new Intent(this, SavesActivity.class))), weight());
        root.addView(tools);
        LinearLayout tools2 = new LinearLayout(this);
        tools2.addView(btn("Game files", v -> gameFiles()), weight());
        tools2.addView(btn("Restore", v -> restore()), weight());
        tools2.addView(btn("Settings", v -> settings()), weight());
        root.addView(tools2);

        status = new TextView(this);
        status.setText("Ready.");
        status.setTextColor(0xFFB8C3D8);
        root.addView(status);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        root.addView(bar);

        LinearLayout bottom = new LinearLayout(this);
        play = btn("PLAY", v -> play(true));
        play.setTextSize(18);
        original = btn("Play original", v -> play(false));
        bottom.addView(play, new LinearLayout.LayoutParams(0, dp(64), 2f));
        bottom.addView(original, new LinearLayout.LayoutParams(0, dp(64), 1f));
        root.addView(bottom);

        mainContent = root;
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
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
        if (mods.isEmpty()) {
            TextView t = new TextView(this);
            t.setText("No mods yet. Add a mod zip or .xdelta file, or browse GameBanana.");
            t.setTextColor(0xFFB8C3D8);
            t.setPadding(dp(14), dp(18), dp(14), dp(18));
            t.setBackground(roundRect(0xFF1D2432, dp(12)));
            modList.addView(t);
        }
        for (final Mod m : mods) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(8), dp(7), dp(6), dp(7));
            row.setBackground(roundRect(0xFF1D2432, dp(12)));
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
            cb.setTextColor(0xFFF4F6FF);
            cb.setChecked(m.enabled);
            cb.setOnCheckedChangeListener((v, on) -> m.setEnabled(this, on));
            mid.addView(cb);
            TextView info = new TextView(this);
            info.setTextSize(11);
            info.setTextColor(0xFFB8C3D8);
            info.setText(infoLine(m));
            info.setPadding(dp(32), 0, 0, 0);
            info.setOnClickListener(v -> details(m));
            mid.addView(info);
            row.addView(mid, weight());
            row.addView(btn("i", v -> details(m)));
            modList.addView(row, rowParams);
        }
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
        StringBuilder sb = new StringBuilder();
        sb.append(m.name).append("\n\n");
        sb.append("Chapter: ").append(m.chapter == 0 ? "menu" : String.valueOf(m.chapter)).append('\n');
        if (!m.version.isEmpty()) sb.append("Version: ").append(m.version).append('\n');
        if (!m.author.isEmpty()) sb.append("Author: ").append(m.author).append('\n');
        if (!m.source.isEmpty()) sb.append("Patch file: ").append(m.source).append('\n');
        sb.append("Size: ").append(Store.human(m.patch().length())).append('\n');
        sb.append("Music files: ").append(m.oggs().size()).append('\n');
        String f = m.fit(this);
        sb.append("Game file: ").append(f.isEmpty() ? "not checked yet" : f.equals("none") ? "no game file fits" : "fits " + f).append('\n');
        if (!m.description.isEmpty()) {
            String d = m.description.length() > 700 ? m.description.substring(0, 700) + "..." : m.description;
            sb.append('\n').append(d);
        }
        TextView t = new TextView(this);
        t.setTextColor(0xFFE9EDF7);
        t.setText(sb.toString());
        t.setTextSize(14);
        t.setTextIsSelectable(true);
        t.setPadding(dp(16), dp(10), dp(16), dp(6));
        ScrollView s = new ScrollView(this);
        s.addView(t);
        new AlertDialog.Builder(this).setView(s)
                .setPositiveButton("Actions", (d, w) -> actions(m))
                .setNegativeButton("Close", null).show();
    }

    private void actions(final Mod m) {
        final List<String> items = new ArrayList<>();
        items.add("Check if it fits my game files");
        items.add("Add music (.ogg)");
        if (m.url.startsWith("http")) items.add("Open the mod page");
        items.add("Import a data.win for chapter " + m.chapter);
        items.add("Remove this mod");
        new AlertDialog.Builder(this).setTitle(m.name)
                .setItems(items.toArray(new String[0]), (d, w) -> {
                    String it = items.get(w);
                    if (it.startsWith("Check")) checkMods(Collections.singletonList(m), true);
                    else if (it.startsWith("Add music")) { pendingMod = m; pick(REQ_OGG, true); }
                    else if (it.startsWith("Open")) startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(m.url)));
                    else if (it.startsWith("Import")) { pendingChapter = m.chapter; pick(REQ_DATAWIN, false); }
                    else new AlertDialog.Builder(this).setMessage("Remove \"" + m.name + "\"?")
                            .setPositiveButton("Remove", (d2, w2) -> { m.delete(this); refresh(); })
                            .setNegativeButton("Cancel", null).show();
                }).show();
    }

    // ---------------------------------------------------------------- add a mod

    private void addMod() {
        pick(REQ_FILE, false);
        status.setText("Pick a mod zip (from GameBanana) or an .xdelta file.");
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
        } else if (req == REQ_BROWSE) {
            String path = data.getStringExtra("zip");
            String name = data.getStringExtra("name");
            String modTitle = data.getStringExtra("modTitle");
            if (path != null) {
                final File f = new File(path);
                final String n = name == null ? f.getName() : name;
                final String title = modTitle == null ? "" : modTitle.trim();
                setBusy(true);
                status.setText("Looking inside " + n + "...");
                new Thread(() -> handleIncoming(f, n, true, title)).start();
            }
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

    /** A picked or downloaded file: a mod zip or a bare patch. Runs on a worker thread. */
    private void handleIncoming(final File f, final String name, final boolean deleteAfter) {
        handleIncoming(f, name, deleteAfter, "");
    }

    private void handleIncoming(final File f, final String name, final boolean deleteAfter, final String preferredName) {
        try {
            if (startsWith(f, 0x50, 0x4B)) {
                final ModZip.Scan scan = ModZip.scan(f);
                if (preferredName != null && !preferredName.trim().isEmpty()) scan.name = preferredName.trim();
                ui.post(() -> { setBusy(false); reviewZip(f, name, scan, deleteAfter); });
            } else if (startsWith(f, 0xD6, 0xC3, 0xC4)) {
                final int ch = ModZip.guessChapter(name);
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
                ui.post(() -> { setBusy(false); status.setText(name + " is neither a zip nor an .xdelta patch."); });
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

    private void reviewZip(final File zip, final String name, final ModZip.Scan scan, final boolean deleteAfter) {
        if (scan.items.isEmpty()) {
            if (deleteAfter) zip.delete();
            status.setText("No patch found in " + name + ".");
            new AlertDialog.Builder(this).setTitle("No .xdelta patch in this zip")
                    .setMessage(scan.fullDataWin
                            ? "This mod ships a whole game file (data.win) instead of a patch. The launcher can only use .xdelta patches."
                            : "The zip has no .xdelta file. Open the mod page and look for another download.")
                    .setPositiveButton("OK", null).show();
            return;
        }
        resolveChapters(zip, name, scan, deleteAfter, 0);
    }

    private void resolveChapters(final File zip, final String name, final ModZip.Scan scan, final boolean deleteAfter, final int from) {
        for (int i = from; i < scan.items.size(); i++) {
            final ModZip.Item it = scan.items.get(i);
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

    private void confirmZip(final File zip, final String name, final ModZip.Scan scan, final boolean deleteAfter) {
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (ModZip.Item it : scan.items) {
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

    private void installZip(final File zip, final ModZip.Scan scan, final boolean deleteAfter) {
        status.setText("Installing...");
        setBusy(true);
        new Thread(() -> {
            final List<String> notes = new ArrayList<>();
            try {
                final List<Mod> mods = ModZip.install(this, zip, scan, notes, null);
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

    private static long dirSize(File d) {
        long n = 0;
        File[] fs = d.listFiles();
        if (fs != null) for (File f : fs) n += f.isDirectory() ? dirSize(f) : f.length();
        return n;
    }

    private void settings() {
        final int mode = Store.prefs(this).getInt("ctlmode", 0);
        final int size = Store.prefs(this).getInt("ctlsize", 1);
        final int alpha = Store.prefs(this).getInt("ctlalpha", 1);
        final int orient = Store.prefs(this).getInt("orient", 0);
        String[] modes = {"Auto (launcher buttons only if the mod has no touch controls)",
                "Launcher buttons (works with any mod)", "Game's own controls (Hadrian's)"};
        String[] sizes = {"small", "medium (like Kristal)", "large"};
        String[] alphas = {"faint", "normal (like Kristal)", "strong"};
        String[] orients = {"landscape, locked", "reverse landscape, locked", "follow the sensor (can flip on its own)"};
        final long cache = dirSize(Store.dir(this, "built")) + dirSize(Store.dir(this, "tmp"));
        String[] items = {
                "Touch controls: " + modes[mode],
                "Launcher button size: " + sizes[size],
                "Launcher button opacity: " + alphas[alpha],
                "Screen: " + orients[orient],
                "Reset all saved button layouts",
                "Clear build cache (" + Store.human(cache) + ")",
                "Show logs"};
        new AlertDialog.Builder(this).setTitle("Settings")
                .setItems(items, (d, w) -> {
                    if (w == 0) Store.prefs(this).edit().putInt("ctlmode", (mode + 1) % 3).apply();
                    else if (w == 1) Store.prefs(this).edit().putInt("ctlsize", (size + 1) % 3).apply();
                    else if (w == 2) Store.prefs(this).edit().putInt("ctlalpha", (alpha + 1) % 3).apply();
                    else if (w == 3) Store.prefs(this).edit().putInt("orient", (orient + 1) % 3).apply();
                    else if (w == 4) {
                        PadLayout.deleteAll(this);
                        status.setText("Button layouts reset. In the game, tap the gear (top left) to edit them.");
                    }
                    else if (w == 5) {
                        for (String n : new String[]{"built", "tmp"}) {
                            File[] fs = Store.dir(this, n).listFiles();
                            if (fs != null) for (File f : fs) f.delete();
                        }
                        status.setText("Build cache cleared. The next PLAY rebuilds the chapters.");
                    }
                    else { showLogs(); return; }
                    settings();
                })
                .setNegativeButton("Close", null).show();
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
