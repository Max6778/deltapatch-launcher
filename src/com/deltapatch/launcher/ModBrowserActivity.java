package com.deltapatch.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Browse the DELTARUNE mods on GameBanana (public API v11) and download one. The finished zip is handed back to the
 * launcher, which looks inside it, picks the chapter of every patch and checks it against the game files.
 */
public class ModBrowserActivity extends Activity {
    private static final String API = "https://gamebanana.com/apiv11";
    /** A known DELTARUNE mod page; its record tells us the game id when we have none saved. */
    private static final long KNOWN_MOD = 701463L;
    private static final String[] SORTS = {"default", "new", "updated"};

    private final Handler ui = new Handler(Looper.getMainLooper());
    private LinearLayout list;
    private TextView status;
    private ProgressBar bar;
    private Button more, sortBtn, cancel;
    private EditText search;
    private final List<JSONObject> all = new ArrayList<>();
    private int page = 0, sortIdx = 0;
    private boolean complete, loading;
    private String query = "";
    private volatile boolean cancelled;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        int p = dp(12);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(p, p, p, p);

        TextView title = new TextView(this);
        title.setText("GameBanana: DELTARUNE mods");
        title.setTextSize(20);
        root.addView(title);

        LinearLayout row = new LinearLayout(this);
        search = new EditText(this);
        search.setHint("Search the loaded mods");
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT);
        row.addView(search, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(btn("Search", v -> { query = search.getText().toString().trim(); render(); }));
        root.addView(row);

        LinearLayout row2 = new LinearLayout(this);
        sortBtn = btn("Sort: default", v -> {
            sortIdx = (sortIdx + 1) % SORTS.length;
            sortBtn.setText("Sort: " + SORTS[sortIdx]);
            reload();
        });
        row2.addView(sortBtn, weight());
        row2.addView(btn("Reload", v -> reload()), weight());
        row2.addView(btn("Open in browser", v -> openSite()), weight());
        root.addView(row2);

        ScrollView sv = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        more = btn("Load more", v -> loadPage());
        root.addView(more);
        status = new TextView(this);
        status.setText("Loading...");
        root.addView(status);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        root.addView(bar);
        cancel = btn("Cancel download", v -> cancelled = true);
        cancel.setVisibility(View.GONE);
        root.addView(cancel);
        setContentView(root);
        reload();
    }

    // ---------------------------------------------------------------- network

    private static String get(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setRequestProperty("User-Agent", "DeltaPatchLauncher/1.0 (Android)");
            c.setRequestProperty("Accept", "application/json");
            int code = c.getResponseCode();
            if (code >= 400) throw new IOException("GameBanana answered HTTP " + code);
            try (InputStream in = c.getInputStream()) {
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[1 << 14];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                return new String(bo.toByteArray(), "UTF-8");
            }
        } finally {
            c.disconnect();
        }
    }

    private long gameId() throws IOException {
        long saved = Store.prefs(this).getLong("gbGameId", 0);
        if (saved > 0) return saved;
        try { // the record of a known DELTARUNE mod names its game
            JSONObject o = new JSONObject(get(API + "/Mod/" + KNOWN_MOD + "?_csvProperties=_aGame"));
            JSONObject g = o.optJSONObject("_aGame");
            if (g != null && g.optLong("_idRow") > 0) return save(g.optLong("_idRow"));
        } catch (Exception ignored) { }
        try { // ask GameBanana to match the name
            String r = get(API + "/Util/Game/NameMatch?_sName=" + URLEncoder.encode("DELTARUNE", "UTF-8"));
            Object root = new org.json.JSONTokener(r).nextValue();
            JSONArray arr = root instanceof JSONArray ? (JSONArray) root
                    : root instanceof JSONObject ? ((JSONObject) root).optJSONArray("_aRecords") : null;
            if (arr != null)
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject g = arr.optJSONObject(i);
                    if (g != null && g.optString("_sName").toLowerCase(Locale.ROOT).contains("deltarune") && g.optLong("_idRow") > 0)
                        return save(g.optLong("_idRow"));
                }
        } catch (Exception ignored) { }
        throw new IOException("Could not find DELTARUNE on GameBanana.");
    }

    private long save(long id) {
        Store.prefs(this).edit().putLong("gbGameId", id).apply();
        return id;
    }

    // ---------------------------------------------------------------- list

    private void reload() {
        all.clear();
        page = 0;
        complete = false;
        list.removeAllViews();
        loadPage();
    }

    private void loadPage() {
        if (loading || complete) return;
        loading = true;
        status.setText("Loading page " + (page + 1) + "...");
        more.setEnabled(false);
        final int next = page + 1;
        new Thread(() -> {
            try {
                long id = gameId();
                String r = get(API + "/Game/" + id + "/Subfeed?_nPage=" + next + "&_nPerpage=20&_sSort=" + SORTS[sortIdx]);
                JSONObject o = new JSONObject(r);
                JSONArray recs = o.optJSONArray("_aRecords");
                final List<JSONObject> got = new ArrayList<>();
                if (recs != null)
                    for (int i = 0; i < recs.length(); i++) {
                        JSONObject rec = recs.optJSONObject(i);
                        if (rec != null && "Mod".equalsIgnoreCase(rec.optString("_sModelName", "Mod"))) got.add(rec);
                    }
                JSONObject meta = o.optJSONObject("_aMetadata");
                final boolean done = recs == null || recs.length() == 0 || (meta != null && meta.optBoolean("_bIsComplete", false));
                ui.post(() -> {
                    loading = false;
                    page = next;
                    complete = done;
                    all.addAll(got);
                    more.setEnabled(true);
                    more.setVisibility(complete ? View.GONE : View.VISIBLE);
                    render();
                });
            } catch (final Exception e) {
                ui.post(() -> {
                    loading = false;
                    more.setEnabled(true);
                    status.setText("Could not load the list: " + e.getMessage());
                    if (String.valueOf(e.getMessage()).contains("find DELTARUNE")) askGameId();
                });
            }
        }).start();
    }

    private void askGameId() {
        final EditText t = new EditText(this);
        t.setInputType(InputType.TYPE_CLASS_NUMBER);
        t.setHint("Game id, for example 12345");
        new AlertDialog.Builder(this).setTitle("GameBanana game id")
                .setMessage("Open the DELTARUNE page on GameBanana. The number in the address (gamebanana.com/games/NUMBER) is the game id.")
                .setView(t)
                .setPositiveButton("Save", (d, w) -> {
                    try { save(Long.parseLong(t.getText().toString().trim())); reload(); }
                    catch (NumberFormatException e) { status.setText("That is not a number."); }
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void openSite() {
        long id = Store.prefs(this).getLong("gbGameId", 0);
        String url = id > 0 ? "https://gamebanana.com/games/" + id : "https://gamebanana.com/";
        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
    }

    private void render() {
        list.removeAllViews();
        int shown = 0;
        String q = query.toLowerCase(Locale.ROOT);
        for (final JSONObject rec : all) {
            String name = rec.optString("_sName", "(no name)");
            if (!q.isEmpty() && !name.toLowerCase(Locale.ROOT).contains(q)) continue;
            shown++;
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(4), dp(8), dp(4), dp(8));
            TextView t = new TextView(this);
            t.setText(name);
            t.setTextSize(16);
            card.addView(t);
            JSONObject sub = rec.optJSONObject("_aSubmitter");
            StringBuilder sb = new StringBuilder();
            if (sub != null && !sub.optString("_sName").isEmpty()) sb.append("by ").append(sub.optString("_sName"));
            if (rec.has("_nLikeCount")) sb.append("  \u00b7  ").append(rec.optInt("_nLikeCount")).append(" likes");
            if (rec.has("_nViewCount")) sb.append("  \u00b7  ").append(rec.optInt("_nViewCount")).append(" views");
            TextView s = new TextView(this);
            s.setText(sb.toString());
            s.setTextSize(12);
            card.addView(s);
            card.setOnClickListener(v -> details(rec.optLong("_idRow"), rec.optString("_sName")));
            list.addView(card);
            View line = new View(this);
            line.setBackgroundColor(0x22FFFFFF);
            list.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
        }
        status.setText(shown + " mod(s) shown" + (q.isEmpty() ? "" : " for \"" + query + "\"")
                + " of " + all.size() + " loaded" + (complete ? "." : ". Tap Load more to see more."));
    }

    // ---------------------------------------------------------------- one mod

    private static String plain(String html) {
        if (html == null) return "";
        String t = html.replaceAll("(?s)<br\\s*/?>", "\n").replaceAll("(?s)</p>", "\n").replaceAll("(?s)<[^>]*>", "");
        t = t.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#039;", "'");
        return t.trim();
    }

    private void details(final long id, final String name) {
        status.setText("Loading " + name + "...");
        new Thread(() -> {
            try {
                String r = get(API + "/Mod/" + id + "?_csvProperties=_sName,_aFiles,_sVersion,_sDescription,_sText,_aSubmitter");
                final JSONObject o = new JSONObject(r);
                ui.post(() -> showMod(id, name, o));
            } catch (final Exception e) {
                ui.post(() -> status.setText("Could not load that mod: " + e.getMessage()));
            }
        }).start();
    }

    private void showMod(final long id, final String name, JSONObject o) {
        status.setText("");
        final JSONArray files = o.optJSONArray("_aFiles");
        StringBuilder msg = new StringBuilder();
        String ver = o.optString("_sVersion", "");
        if (!ver.isEmpty()) msg.append("Version ").append(ver).append("\n");
        JSONObject sub = o.optJSONObject("_aSubmitter");
        if (sub != null) msg.append("By ").append(sub.optString("_sName")).append("\n");
        String d = plain(o.optString("_sDescription", ""));
        if (d.isEmpty()) d = plain(o.optString("_sText", ""));
        if (d.length() > 600) d = d.substring(0, 600) + "...";
        if (!d.isEmpty()) msg.append("\n").append(d).append("\n");
        if (files == null || files.length() == 0) {
            new AlertDialog.Builder(this).setTitle(name).setMessage(msg + "\nThis mod has no downloadable file here.")
                    .setPositiveButton("OK", null).show();
            return;
        }
        final List<String> labels = new ArrayList<>();
        final List<JSONObject> fl = new ArrayList<>();
        for (int i = 0; i < files.length(); i++) {
            JSONObject f = files.optJSONObject(i);
            if (f == null) continue;
            fl.add(f);
            labels.add(f.optString("_sFile") + "  (" + Store.human(f.optLong("_nFilesize")) + ")");
        }
        TextView t = new TextView(this);
        t.setText(msg.toString() + "\nPick a file to download (zip files only):");
        t.setPadding(dp(16), dp(10), dp(16), dp(6));
        ScrollView s = new ScrollView(this);
        s.addView(t);
        new AlertDialog.Builder(this).setTitle(name).setView(s)
                .setPositiveButton("Choose file", (dd, w) -> chooseFile(name, labels, fl))
                .setNeutralButton("Open page", (dd, w) -> startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://gamebanana.com/mods/" + id))))
                .setNegativeButton("Close", null).show();
    }

    private void chooseFile(final String modName, List<String> labels, final List<JSONObject> files) {
        new AlertDialog.Builder(this).setTitle("Download which file?")
                .setItems(labels.toArray(new String[0]), (d, w) -> {
                    final JSONObject f = files.get(w);
                    final String fname = f.optString("_sFile", "mod.zip");
                    final String url = f.optString("_sDownloadUrl", "");
                    final long size = f.optLong("_nFilesize");
                    if (!fname.toLowerCase(Locale.ROOT).endsWith(".zip")) {
                        new AlertDialog.Builder(this).setMessage("The launcher can only open .zip files. "
                                + "Open the mod page and look for a zip download.").setPositiveButton("OK", null).show();
                        return;
                    }
                    if (!url.startsWith("http")) { status.setText("This file has no download address."); return; }
                    if (size > 120L << 20)
                        new AlertDialog.Builder(this).setTitle("Big download")
                                .setMessage(fname + " is " + Store.human(size) + ". Download it now? "
                                        + "Use Wi-Fi if you can.")
                                .setPositiveButton("Download", (d2, w2) -> download(modName, fname, url, size))
                                .setNegativeButton("Cancel", null).show();
                    else download(modName, fname, url, size);
                }).setNegativeButton("Cancel", null).show();
    }

    private void download(final String modName, final String fname, final String url, final long expected) {
        cancelled = false;
        cancel.setVisibility(View.VISIBLE);
        bar.setProgress(0);
        status.setText("Downloading " + fname + "...");
        final File out = new File(Store.dir(this, "downloads"), fname.replaceAll("[\\\\/:*?\"<>|]", "_"));
        new Thread(() -> {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(15000);
                c.setReadTimeout(30000);
                c.setRequestProperty("User-Agent", "DeltaPatchLauncher/1.0 (Android)");
                int code = c.getResponseCode();
                if (code >= 400) throw new IOException("GameBanana answered HTTP " + code);
                long total = c.getContentLength() > 0 ? c.getContentLength() : expected;
                long got = 0;
                try (InputStream in = c.getInputStream(); FileOutputStream os = new FileOutputStream(out)) {
                    byte[] buf = new byte[1 << 16];
                    int n;
                    long lastUi = 0;
                    while ((n = in.read(buf)) > 0) {
                        if (cancelled) throw new IOException("Cancelled");
                        os.write(buf, 0, n);
                        got += n;
                        long now = System.currentTimeMillis();
                        if (now - lastUi > 250) {
                            lastUi = now;
                            final long g = got, tt = total;
                            ui.post(() -> {
                                bar.setProgress((int) (g * 1000 / Math.max(1, tt)));
                                status.setText("Downloading " + fname + ": " + Store.human(g) + " of " + Store.human(tt));
                            });
                        }
                    }
                }
                if (!startsWithZip(out)) throw new IOException("The download is not a zip file.");
                final String path = out.getAbsolutePath();
                ui.post(() -> {
                    cancel.setVisibility(View.GONE);
                    Intent r = new Intent();
                    r.putExtra("zip", path);
                    r.putExtra("name", fname);
                    setResult(RESULT_OK, r);
                    finish();
                });
            } catch (final Exception e) {
                out.delete();
                ui.post(() -> {
                    cancel.setVisibility(View.GONE);
                    bar.setProgress(0);
                    status.setText("Download failed: " + e.getMessage());
                });
            } finally {
                if (c != null) c.disconnect();
            }
        }).start();
    }

    private static boolean startsWithZip(File f) {
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            return in.read() == 0x50 && in.read() == 0x4B;
        } catch (IOException e) { return false; }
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

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
