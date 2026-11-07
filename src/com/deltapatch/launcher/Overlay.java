package com.deltapatch.launcher;

import android.app.Activity;
import android.content.pm.ActivityInfo;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.view.Gravity;
import android.graphics.Color;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.FrameLayout;
import java.io.File;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Entry point called from RunnerActivity.onCreate through a smali hook (see tools/inject.py). Two jobs:
 *
 * 1. Keep the screen from turning on its own. The game's own settings allow "landscape" and "flipped landscape",
 *    so with auto-rotate the whole game (and the buttons) flipped upside down whenever the phone was tilted.
 *    The orientation is now locked (Settings > Screen) and re-applied if the game changes it.
 * 2. Show the on-screen controls (PadView) while a chapter built from a PC file is running: Kristal Launcher's look,
 *    an editor, custom keys, one saved layout per mod.
 */
public final class Overlay {
    private Overlay() {}

    public static void attach(final Activity a) {
        try {
            lockOrientation(a);
        } catch (Throwable t) {
            CrashLog.note(a, "orientation lock failed: " + t);
        }
        try {
            String wad = a.getIntent() == null ? null : a.getIntent().getStringExtra("wad");
            if (wad == null || !new File(Store.dir(a, "patched"), wad).exists()) return;
            int mode = Store.prefs(a).getInt("ctlmode", 0); // 0 auto, 1 launcher buttons, 2 game's own controls
            if (mode == 2) return;
            boolean gml = new File(Store.dir(a, "patched"), wad.replace(".wad", ".gmltouch")).exists();
            if (mode == 0 && gml) return; // auto: the game has its own touch UI
            build(a, wad);
            showStartup(a);
            CrashLog.note(a, "touch buttons shown for " + wad);
        } catch (Throwable t) {
            CrashLog.note(a, "touch buttons failed: " + t);
        }
    }

    // ------------------------------------------------------------------------------------------ orientation

    /** Settings value: 0 = landscape (default), 1 = reverse landscape, 2 = follow the sensor (the old behaviour). */
    static int wantedOrientation(android.content.Context c) {
        int o = Store.prefs(c).getInt("orient", 0);
        if (o == 1) return ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE;
        if (o == 2) return -1;
        return ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
    }

    private static void lockOrientation(final Activity a) {
        final int want = wantedOrientation(a);
        if (want < 0) return;
        a.setRequestedOrientation(want);
        // The runner can call RestrictOrientation again later (it reads the flipped-landscape flag from the game's
        // preferences), so look every couple of seconds and put it back.
        final Handler h = new Handler(Looper.getMainLooper());
        h.postDelayed(new Runnable() {
            @Override public void run() {
                try {
                    if (a.isFinishing() || a.isDestroyed()) return;
                    if (a.getRequestedOrientation() != want) a.setRequestedOrientation(want);
                } catch (Throwable ignored) { }
                h.postDelayed(this, 2000);
            }
        }, 2000);
    }

    // ------------------------------------------------------------------------------------------ controls

    private static final Pattern CHAPTER = Pattern.compile("chapter(\\d+)");

    /** The layout belongs to the enabled mod of the chapter being played (or "default" when there is none). */
    private static String[] profileFor(Activity a, String wad) {
        int ch = -1;
        Matcher m = CHAPTER.matcher(wad);
        if (m.find()) ch = Integer.parseInt(m.group(1));
        try {
            for (Mod mod : Mod.list(a)) {
                if (mod.enabled && (ch < 0 || mod.chapter == ch)) return new String[]{mod.id, mod.name};
            }
        } catch (Throwable ignored) { }
        return new String[]{"default", "all mods"};
    }

    private static void build(Activity a, String wad) {
        int sizeIdx = Store.prefs(a).getInt("ctlsize", 1);
        int alphaIdx = Store.prefs(a).getInt("ctlalpha", 1);
        float size = sizeIdx == 0 ? 2.0f : sizeIdx == 1 ? 2.5f : 3.0f;        // Kristal uses 2.5
        float opacity = alphaIdx == 0 ? 0.45f : alphaIdx == 1 ? 0.7f : 0.9f;  // Kristal uses 0.7
        String[] prof = profileFor(a, wad);
        FrameLayout root = new FrameLayout(a);
        PadView pad = new PadView(a, prof[0], prof[1], size, opacity);
        root.addView(pad, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        pad.addBarTo(root);
        a.addContentView(root, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** Briefly cover the native black startup frames with clear loading feedback. */
    private static void showStartup(final Activity a) {
        final FrameLayout cover = new FrameLayout(a);
        cover.setBackgroundColor(0xEE10131B);
        FrameLayout card = new FrameLayout(a);
        card.setBackgroundColor(0xFF1D2432);
        cover.addView(card, new FrameLayout.LayoutParams(dp(a, 300), dp(a, 128), Gravity.CENTER));
        TextView title = new TextView(a);
        title.setText("Loading DELTARUNE");
        title.setTextColor(Color.WHITE);
        title.setTextSize(18);
        title.setGravity(Gravity.CENTER);
        card.addView(title, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 68), Gravity.TOP));
        ProgressBar progress = new ProgressBar(a);
        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(dp(a, 40), dp(a, 40), Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
        pp.bottomMargin = dp(a, 10);
        card.addView(progress, pp);
        a.addContentView(cover, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        cover.postDelayed(() -> {
            if (cover.getParent() instanceof ViewGroup) ((ViewGroup) cover.getParent()).removeView(cover);
        }, 1800);
    }

    private static int dp(Activity a, int value) {
        return (int) (value * a.getResources().getDisplayMetrics().density + 0.5f);
    }
}
