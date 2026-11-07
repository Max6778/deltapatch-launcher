package com.deltapatch.launcher;

import android.content.Context;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/** One installed mod: mods/<id>/patch.xdelta, optional ogg/*.ogg, icon.png and mod.properties. */
final class Mod {
    final String id;
    final File dir;
    String name;
    int chapter;
    boolean enabled;
    boolean gmlTouch;
    String version = "", author = "", description = "", url = "", source = "";

    private Mod(String id, File dir) {
        this.id = id;
        this.dir = dir;
    }

    File patch() { return new File(dir, "patch.xdelta"); }

    File icon() { return new File(dir, "icon.png"); }

    File oggDir() { return new File(dir, "ogg"); }

    List<File> oggs() {
        List<File> out = new ArrayList<>();
        File[] fs = oggDir().listFiles();
        if (fs != null) {
            Arrays.sort(fs);
            for (File f : fs) if (f.isFile()) out.add(f);
        }
        return out;
    }

    static File root(Context c) { return Store.dir(c, "mods"); }

    /** The last result of the "does it fit" test: "" = not checked, "none" = no game file fits, else the file name. */
    String fit(Context c) { return Store.prefs(c).getString("fit." + id, ""); }

    void setFit(Context c, String v) { Store.prefs(c).edit().putString("fit." + id, v).apply(); }

    static List<Mod> list(Context c) {
        List<Mod> out = new ArrayList<>();
        File[] ds = root(c).listFiles();
        if (ds == null) return out;
        Arrays.sort(ds);
        for (File d : ds) {
            File pf = new File(d, "mod.properties");
            if (!d.isDirectory() || !pf.isFile() || !new File(d, "patch.xdelta").isFile()) continue;
            try (FileInputStream in = new FileInputStream(pf)) {
                Properties p = new Properties();
                p.load(in);
                Mod m = new Mod(d.getName(), d);
                m.name = p.getProperty("name", d.getName());
                m.chapter = Integer.parseInt(p.getProperty("chapter", "3"));
                m.enabled = Store.prefs(c).getBoolean("modon." + d.getName(), false);
                m.gmlTouch = Boolean.parseBoolean(p.getProperty("gmltouch", "false"));
                m.version = p.getProperty("version", "");
                m.author = p.getProperty("author", "");
                m.description = p.getProperty("description", "");
                m.url = p.getProperty("url", "");
                m.source = p.getProperty("source", "");
                out.add(m);
            } catch (Exception ignored) { }
        }
        return out;
    }

    /** A single .xdelta picked by hand. */
    static Mod create(Context c, String fileName, int chapter) throws IOException {
        String base = fileName;
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);
        boolean gml = fileName.toLowerCase(java.util.Locale.ROOT).contains("android");
        return create(c, base, base, chapter, gml, null);
    }

    static Mod create(Context c, String displayName, String idBase, int chapter, boolean gml, Map<String, String> extra) throws IOException {
        String clean = idBase.replaceAll("[^A-Za-z0-9_\\- ]", "_").trim();
        if (clean.isEmpty()) clean = "mod";
        if (clean.length() > 60) clean = clean.substring(0, 60);
        String id = clean.replace(' ', '_') + "_ch" + chapter;
        File d = new File(root(c), id);
        int n = 2;
        while (d.exists()) {
            d = new File(root(c), id + "_" + n);
            n++;
        }
        if (!d.mkdirs()) throw new IOException("Cannot create " + d);
        Properties p = new Properties();
        p.setProperty("name", displayName);
        p.setProperty("chapter", String.valueOf(chapter));
        p.setProperty("gmltouch", String.valueOf(gml));
        if (extra != null)
            for (Map.Entry<String, String> e : extra.entrySet())
                if (e.getValue() != null && !e.getValue().isEmpty()) p.setProperty(e.getKey(), e.getValue());
        try (FileOutputStream os = new FileOutputStream(new File(d, "mod.properties"))) {
            p.store(os, "DeltaPatch mod");
        }
        Mod m = new Mod(d.getName(), d);
        m.name = displayName;
        m.chapter = chapter;
        m.enabled = true;
        m.gmlTouch = gml;
        if (extra != null) {
            m.version = String.valueOf(extra.get("version") == null ? "" : extra.get("version"));
            m.author = String.valueOf(extra.get("author") == null ? "" : extra.get("author"));
            m.description = String.valueOf(extra.get("description") == null ? "" : extra.get("description"));
            m.url = String.valueOf(extra.get("url") == null ? "" : extra.get("url"));
        }
        Store.prefs(c).edit().putBoolean("modon." + m.id, true).apply();
        return m;
    }

    void setEnabled(Context c, boolean on) {
        enabled = on;
        Store.prefs(c).edit().putBoolean("modon." + id, on).apply();
    }

    void delete(Context c) {
        File[] all = oggDir().listFiles();
        if (all != null) for (File f : all) f.delete();
        oggDir().delete();
        File[] fs = dir.listFiles();
        if (fs != null) for (File f : fs) f.delete();
        dir.delete();
        Store.prefs(c).edit().remove("modon." + id).remove("fit." + id).apply();
    }
}
