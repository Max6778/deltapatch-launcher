package com.deltapatch.launcher;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.HorizontalScrollView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import android.util.LruCache;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Browse the DELTARUNE mods on GameBanana (public API v11) and download one. The finished archive is handed back to the
 * launcher, which looks inside it, picks the chapter of every patch and checks it against the game files.
 */
public class ModBrowserActivity extends Activity {
    private static final String API = "https://gamebanana.com/apiv11";
    /** A known DELTARUNE mod page; its record tells us the game id when we have none saved. */
    private static final long KNOWN_MOD = 701463L;
    private static final String[] SORTS = {"default", "new", "updated"};

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable downloadLabelRefresh = new Runnable() {
        @Override public void run() {
            refreshDownloadButton();
            if (!isFinishing() && !isDestroyed()) ui.postDelayed(this, 3000);
        }
    };
    private final ExecutorService imageWorker = Executors.newSingleThreadExecutor();
    private final LruCache<String, Bitmap> previewCache = new LruCache<String, Bitmap>(8 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) { return value.getByteCount(); }
    };
    private LinearLayout root;
    private LinearLayout list;
    private TextView status;
    private Button more, sortBtn, downloadsButton;
    private EditText search;
    private final List<JSONObject> all = new ArrayList<>();
    private int page = 0, sortIdx = 0, pageRequestId = 0;
    private boolean complete, loading;
    private String query = "";
    private boolean detailsShown;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LauncherUi.applyWindow(this);
        int p = dp(12);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(p, p, p, p);
        root.setBackgroundColor(LauncherUi.BG);

        TextView title = LauncherUi.title(this, "GameBanana mods");
        title.setPadding(0, dp(4), 0, dp(10));
        root.addView(title);

        LinearLayout row = new LinearLayout(this);
        search = new EditText(this);
        search.setHint("Search mods");
        search.setSingleLine(true);
        search.setTextColor(LauncherUi.TEXT);
        search.setHintTextColor(LauncherUi.MUTED);
        search.setPadding(dp(12), dp(2), dp(12), dp(2));
        search.setBackground(roundRect(LauncherUi.SURFACE, dp(12)));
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

        downloadsButton = LauncherUi.button(this, "Downloads", v ->
                startActivityForResult(new Intent(this, DownloadsActivity.class), 41), false);
        root.addView(downloadsButton);

        ScrollView sv = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        more = btn("Load more", v -> loadPage());
        root.addView(more);
        status = new TextView(this);
        status.setText("Loading...");
        status.setTextColor(0xFFB8C3D8);
        status.setPadding(dp(2), dp(8), dp(2), dp(4));
        root.addView(status);
        setContentView(root);
        reload();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 41 && resultCode == RESULT_OK && data != null) {
            setResult(RESULT_OK, data);
            finish();
        } else {
            refreshDownloadButton();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        ui.removeCallbacks(downloadLabelRefresh);
        ui.post(downloadLabelRefresh);
    }

    @Override protected void onPause() {
        ui.removeCallbacks(downloadLabelRefresh);
        super.onPause();
    }

    private void refreshDownloadButton() {
        if (downloadsButton == null) return;
        int active = 0, paused = 0, ready = 0;
        for (DownloadStore.Entry entry : DownloadStore.list(this)) {
            if (entry.state == DownloadStore.RUNNING) active++;
            else if (entry.state == DownloadStore.PAUSED) paused++;
            else if (entry.state == DownloadStore.READY) ready++;
        }
        downloadsButton.setText(active + paused + ready == 0 ? "Downloads" : "Downloads  ·  " + (active + paused + ready));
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
        pageRequestId++;
        loading = false;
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
        final int requestId = ++pageRequestId;
        final String sort = SORTS[sortIdx];
        new Thread(() -> {
            try {
                long id = gameId();
                String r = get(API + "/Game/" + id + "/Subfeed?_nPage=" + next + "&_nPerpage=20&_sSort=" + sort);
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
                    if (requestId != pageRequestId) return;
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
                    if (requestId != pageRequestId) return;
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
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(dp(9), dp(9), dp(9), dp(9));
            card.setBackground(roundRect(LauncherUi.SURFACE, dp(14)));
            ImageView preview = new ImageView(this);
            preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
            preview.setBackgroundColor(LauncherUi.SURFACE_RAISED);
            card.addView(preview, new LinearLayout.LayoutParams(dp(118), dp(74)));
            loadPreview(preview, previewUrl(rec), 480);

            LinearLayout info = new LinearLayout(this);
            info.setOrientation(LinearLayout.VERTICAL);
            info.setPadding(dp(12), 0, 0, 0);
            LinearLayout.LayoutParams infoParams = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            card.addView(info, infoParams);
            TextView t = new TextView(this);
            t.setText(name);
            t.setTextColor(LauncherUi.TEXT);
            t.setTextSize(15);
            t.setMaxLines(2);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            info.addView(t);
            JSONObject sub = rec.optJSONObject("_aSubmitter");
            StringBuilder sb = new StringBuilder();
            if (sub != null && !sub.optString("_sName").isEmpty()) sb.append("by ").append(sub.optString("_sName"));
            if (rec.has("_nLikeCount")) sb.append(sb.length() > 0 ? "  ·  " : "").append(rec.optInt("_nLikeCount")).append(" likes");
            TextView meta = new TextView(this);
            meta.setText(sb.length() == 0 ? "View screenshots and files" : sb.toString());
            meta.setTextColor(LauncherUi.MUTED);
            meta.setTextSize(11);
            meta.setPadding(0, dp(5), 0, 0);
            info.addView(meta);
            card.setOnClickListener(v -> details(rec.optLong("_idRow"), name));
            card.setClickable(true);
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cp.bottomMargin = dp(8);
            list.addView(card, cp);
        }
        status.setText(shown + " mods shown" + (q.isEmpty() ? "" : " for \"" + query + "\"")
                + " · " + all.size() + " loaded" + (complete ? "" : " · load more for more"));
    }

    private String previewUrl(JSONObject rec) {
        JSONObject media = rec.optJSONObject("_aPreviewMedia");
        JSONArray images = media == null ? null : media.optJSONArray("_aImages");
        JSONObject first = images == null ? null : images.optJSONObject(0);
        if (first == null) return "";
        String base = first.optString("_sBaseUrl", "");
        String file = first.optString("_sFile530", first.optString("_sFile220", first.optString("_sFile", "")));
        return base.isEmpty() || file.isEmpty() ? "" : base + "/" + file;
    }

    private void loadPreview(final ImageView target, final String url, final int maxSide) {
        if (url == null || url.isEmpty()) {
            target.setImageDrawable(null);
            return;
        }
        target.setTag(url + "#" + maxSide);
        Bitmap cached = previewCache.get(url + "#" + maxSide);
        if (cached != null) { target.setImageBitmap(cached); return; }
        imageWorker.execute(() -> {
            Bitmap bitmap = null;
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(12000);
                c.setReadTimeout(20000);
                c.setRequestProperty("User-Agent", "DeltaPatchLauncher/1.0 (Android)");
                c.setRequestProperty("Accept", "image/*");
                try (InputStream in = c.getInputStream(); java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
                    byte[] buf = new byte[8192]; int n;
                    while ((n = in.read(buf)) > 0 && out.size() < 12 * 1024 * 1024) out.write(buf, 0, n);
                    byte[] bytes = out.toByteArray();
                    BitmapFactory.Options bounds = new BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
                    int sample = 1;
                    while (Math.max(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2;
                    BitmapFactory.Options opts = new BitmapFactory.Options(); opts.inSampleSize = sample;
                    bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
                }
            } catch (Exception ignored) { }
            finally { if (c != null) c.disconnect(); }
            if (bitmap != null) {
                previewCache.put(url + "#" + maxSide, bitmap);
                final Bitmap result = bitmap;
                ui.post(() -> { if ((url + "#" + maxSide).equals(target.getTag())) target.setImageBitmap(result); });
            }
        });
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
                String r = get(API + "/Mod/" + id + "?_csvProperties=_sName,_aFiles,_sVersion,_sDescription,_sText,_aSubmitter,_aPreviewMedia");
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
        JSONObject sub = o.optJSONObject("_aSubmitter");
        StringBuilder msg = new StringBuilder();
        String ver = o.optString("_sVersion", "");
        if (!ver.isEmpty()) msg.append("Version ").append(ver);
        if (sub != null && !sub.optString("_sName").isEmpty()) msg.append(msg.length() > 0 ? "  ·  " : "").append("by ").append(sub.optString("_sName"));
        String d = plain(o.optString("_sDescription", ""));
        if (d.isEmpty()) d = plain(o.optString("_sText", ""));
        if (d.length() > 1200) d = d.substring(0, 1200) + "…";

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(6), dp(16), dp(8));
            content.setBackgroundColor(LauncherUi.SURFACE);
        if (msg.length() > 0) {
            TextView metadata = new TextView(this); metadata.setText(msg.toString());
            metadata.setTextColor(LauncherUi.MUTED); metadata.setTextSize(12);
            content.addView(metadata);
        }
        JSONObject media = o.optJSONObject("_aPreviewMedia");
        JSONArray images = media == null ? null : media.optJSONArray("_aImages");
        if (images != null && images.length() > 0) {
            HorizontalScrollView gallery = new HorizontalScrollView(this);
            gallery.setHorizontalScrollBarEnabled(false);
            LinearLayout strip = new LinearLayout(this);
            strip.setOrientation(LinearLayout.HORIZONTAL);
            strip.setPadding(0, dp(12), 0, dp(10));
            for (int i = 0; i < Math.min(images.length(), 8); i++) {
                JSONObject image = images.optJSONObject(i);
                if (image == null) continue;
                String base = image.optString("_sBaseUrl", "");
                String file = image.optString("_sFile530", image.optString("_sFile", ""));
                if (base.isEmpty() || file.isEmpty()) continue;
                final String imageUrl = base + "/" + file;
                ImageView iv = new ImageView(this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setBackgroundColor(LauncherUi.SURFACE_RAISED);
                LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(244), dp(138));
                ip.rightMargin = dp(8);
                strip.addView(iv, ip);
                loadPreview(iv, imageUrl, 1280);
                iv.setOnClickListener(v -> openPreview(imageUrl));
                String caption = image.optString("_sCaption", "");
                if (!caption.isEmpty()) iv.setContentDescription(caption);
            }
            gallery.addView(strip);
            content.addView(gallery);
        } else {
            TextView noPreview = new TextView(this); noPreview.setText("No preview images provided.");
            noPreview.setTextColor(LauncherUi.MUTED); noPreview.setPadding(0, dp(12), 0, dp(12));
            content.addView(noPreview);
        }
        if (!d.isEmpty()) {
            TextView description = new TextView(this); description.setText(d);
            description.setTextColor(LauncherUi.TEXT); description.setTextSize(14);
            description.setPadding(0, 0, 0, dp(8)); content.addView(description);
        }
        ScrollView scroll = new ScrollView(this); scroll.addView(content);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(14), dp(14), dp(14), dp(12));
        page.setBackgroundColor(LauncherUi.BG);
        page.addView(LauncherUi.title(this, name));
        page.addView(LauncherUi.muted(this, "GAMEBANANA MOD"));
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        page.addView(btn("Open GameBanana page", v -> startActivity(new Intent(Intent.ACTION_VIEW,
                Uri.parse("https://gamebanana.com/mods/" + id)))));
        if (files == null || files.length() == 0) {
            TextView unavailable = new TextView(this);
            unavailable.setText("This mod has no downloadable file here.");
            unavailable.setTextColor(LauncherUi.MUTED);
            unavailable.setPadding(0, dp(12), 0, dp(12));
            content.addView(unavailable);
            page.addView(btn("Back to mods", v -> backToList()));
        } else {
            page.addView(btn("Choose a download", v -> {
                List<String> labels = new ArrayList<>();
                List<JSONObject> fl = new ArrayList<>();
                for (int i = 0; i < files.length(); i++) {
                    JSONObject f = files.optJSONObject(i); if (f == null) continue;
                    fl.add(f); labels.add(f.optString("_sFile") + "  (" + Store.human(f.optLong("_nFilesize")) + ")");
                }
                chooseFile(name, labels, fl);
            }));
            page.addView(btn("Back to mods", v -> backToList()));
        }
        detailsShown = true;
        setContentView(page);
    }

    private void backToList() {
        detailsShown = false;
        setContentView(root);
        render();
    }

    @Override public void onBackPressed() {
        if (detailsShown) backToList();
        else super.onBackPressed();
    }

    private void openPreview(String url) {
        ImageView image = new ImageView(this);
        image.setAdjustViewBounds(true);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setBackgroundColor(LauncherUi.BG);
        loadPreview(image, url, 1800);
        new AlertDialog.Builder(this).setView(image).setPositiveButton("Close", null).show();
    }

    private void chooseFile(final String modName, List<String> labels, final List<JSONObject> files) {
        new AlertDialog.Builder(this).setTitle("Download which file?")
                .setItems(labels.toArray(new String[0]), (d, w) -> {
                    final JSONObject f = files.get(w);
                    final String fname = f.optString("_sFile", "mod.zip");
                    final String url = f.optString("_sDownloadUrl", "");
                    final long size = f.optLong("_nFilesize");
                    String lower = fname.toLowerCase(Locale.ROOT);
                    boolean archive = lower.endsWith(".zip") || lower.endsWith(".rar") || lower.endsWith(".7z");
                    boolean patch = lower.endsWith(".xdelta") || lower.endsWith(".vcdiff") || lower.endsWith(".xdelta3");
                    if (!archive && !patch) {
                        new AlertDialog.Builder(this).setMessage("Choose a .zip, .rar, or .7z mod pack, or a direct .xdelta patch.")
                                .setPositiveButton("OK", null).show();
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
        try {
            DownloadStore.enqueue(this, modName, fname, url, expected);
            status.setText("Added " + fname + " to Downloads. It will keep downloading if you leave this screen.");
            refreshDownloadButton();
        } catch (Exception e) {
            status.setText("Could not start the download: " + e.getMessage());
        }
    }

    // ---------------------------------------------------------------- helpers

    private android.graphics.drawable.GradientDrawable roundRect(int color, int radius) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setColor(color); d.setCornerRadius(radius); return d;
    }

    private Button btn(String t, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(t);
        return LauncherUi.button(this, t, l, false);
    }

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    @Override protected void onDestroy() {
        imageWorker.shutdownNow();
        super.onDestroy();
    }
}
