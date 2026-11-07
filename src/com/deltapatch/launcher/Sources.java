package com.deltapatch.launcher;

import android.content.Context;
import android.net.Uri;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The game files a mod can be applied to: the PC data.win versions bundled in the APK, and data.win files the user
 * imported from Steam (stored as sources/chapter<N>__<name>). Also the quick "does this mod fit?" test.
 */
final class Sources {
    private Sources() {}

    static final class Cand {
        String label;   // shown to the user
        String asset;   // bundled: name under assets/pc/
        File file;      // imported: the file itself
    }

    static final class Fit {
        boolean fits;
        String label = "";   // the file the mod fits
        String tried = "";   // everything that was tried
        long need;           // bytes of game file the patch asks for
        String error = "";   // a real error (not a plain mismatch)
    }

    static File dir(Context c) { return Store.dir(c, "sources"); }

    static List<File> userFiles(Context c, int ch) {
        List<File> out = new ArrayList<>();
        File[] fs = dir(c).listFiles();
        if (fs == null) return out;
        Arrays.sort(fs);
        for (File f : fs) if (f.isFile() && f.getName().startsWith("chapter" + ch + "__")) out.add(f);
        return out;
    }

    static List<File> allUserFiles(Context c) {
        List<File> out = new ArrayList<>();
        for (int ch = 0; ch <= 5; ch++) out.addAll(userFiles(c, ch));
        return out;
    }

    /** Imported files first (a mismatch fails fast and they need no copying), then every bundled PC version. */
    static List<Cand> candidates(Context c, int ch) {
        List<Cand> out = new ArrayList<>();
        for (File f : userFiles(c, ch)) {
            Cand d = new Cand();
            d.file = f;
            d.label = "your imported " + shortName(f);
            out.add(d);
        }
        for (String n : PatchEngine.bundledNames(c, ch)) {
            Cand d = new Cand();
            d.asset = n;
            d.label = "the bundled " + n;
            out.add(d);
        }
        return out;
    }

    static String shortName(File f) {
        String n = f.getName();
        int i = n.indexOf("__");
        return i >= 0 ? n.substring(i + 2) : n;
    }

    /** Changes when an imported file is added, replaced or removed, so built chapters are rebuilt. */
    static String signature(Context c, int ch) {
        StringBuilder sb = new StringBuilder();
        for (File f : userFiles(c, ch)) sb.append(f.getName()).append('=').append(f.length()).append(';');
        return sb.toString();
    }

    /** Copies a data.win the user picked into the launcher after checking it looks like a GameMaker data file. */
    static File importFile(Context c, int ch, Uri u, Vcdiff.Progress prog) throws IOException {
        String name = Store.displayName(c, u);
        File out = new File(dir(c), "chapter" + ch + "__" + name);
        File tmp = new File(dir(c), "importing.tmp");
        try (InputStream in = c.getContentResolver().openInputStream(u)) {
            if (in == null) throw new IOException("Cannot open the file");
            byte[] head = new byte[8];
            int n = 0;
            while (n < 8) { int r = in.read(head, n, 8 - n); if (r < 0) break; n += r; }
            if (n < 8 || head[0] != 'F' || head[1] != 'O' || head[2] != 'R' || head[3] != 'M')
                throw new IOException("This is not a GameMaker data.win (it should start with FORM).");
            long total = 0;
            try (java.io.OutputStream os = new java.io.BufferedOutputStream(new java.io.FileOutputStream(tmp), 1 << 20)) {
                os.write(head, 0, 8);
                total = 8;
                byte[] buf = new byte[1 << 16];
                int r;
                while ((r = in.read(buf)) > 0) {
                    os.write(buf, 0, r);
                    total += r;
                    if (prog != null) prog.onProgress(total, Math.max(total, 150L << 20));
                }
            }
        } catch (IOException e) {
            tmp.delete();
            throw e;
        }
        out.delete();
        if (!tmp.renameTo(out)) { Store.copy(tmp, out); tmp.delete(); }
        return out;
    }

    /**
     * Quick test of a patch against every candidate source (first few windows only, with checksums).
     * Does not change anything on disk except temporary files.
     */
    static Fit check(Context c, int ch, File patch, PatchEngine.Log log) {
        Fit res = new Fit();
        File tmp = Store.dir(c, "tmp");
        File chk = new File(tmp, "check.bin");
        try {
            try { res.need = Vcdiff.requiredSourceSize(patch); } catch (IOException e) {
                res.error = "This is not a usable patch: " + e.getMessage();
                return res;
            }
            List<Cand> cands = candidates(c, ch);
            int total = cands.size() + 1; // the Android game data last
            StringBuilder tried = new StringBuilder();
            for (int i = 0; i < total; i++) {
                File src;
                String label;
                try {
                    if (i < cands.size()) {
                        Cand d = cands.get(i);
                        label = d.label;
                        if (d.file != null) src = d.file;
                        else {
                            log.log("Checking " + label + "...");
                            chk.delete();
                            PatchEngine.copyAsset(c, "pc/" + d.asset, chk);
                            src = chk;
                        }
                    } else {
                        label = "the Android game data";
                        log.log("Checking " + label + "...");
                        chk.delete();
                        PatchEngine.extractEntry(c, "chapter" + ch + ".wad", PatchEngine.GAME_ENTRY, chk);
                        src = chk;
                    }
                } catch (IOException e) {
                    continue; // that source is not available in this build
                }
                if (tried.length() > 0) tried.append(", ");
                tried.append(label).append(" (").append(Store.human(src.length())).append(")");
                try {
                    Vcdiff.apply(patch, src, null, false, null, 4);
                    res.fits = true;
                    res.label = label;
                    break;
                } catch (Vcdiff.ChecksumMismatch e) {
                    // not this one
                } catch (IOException e) {
                    res.error = e.getMessage();
                    break;
                }
            }
            res.tried = tried.toString();
        } finally {
            chk.delete();
        }
        return res;
    }
}
