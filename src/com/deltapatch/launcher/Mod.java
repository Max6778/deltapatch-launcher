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
    String version = "", author = "", description = "", url = "", source = "", group = "";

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
        File[] top = root(c).listFiles();
        if (top == null) return out;
        Arrays.sort(top);
        for (File entry : top) {
            if (!entry.isDirectory()) continue;
            if (new File(entry, "mod.properties").isFile()) {
                Mod m = read(c, entry, "");
                if (m != null) out.add(m);
                continue;
            }
            // A GameBanana pack with multiple chapter patches has one folder per patch.
            File[] children = entry.listFiles();
            if (children == null) continue;
            Arrays.sort(children);
            for (File child : children) {
                if (!child.isDirectory()) continue;
                Mod m = read(c, child, entry.getName());
                if (m != null) out.add(m);
            }
        }
        return out;
    }

    private static Mod read(Context c, File d, String groupName) {
        File pf = new File(d, "mod.properties");
        if (!pf.isFile() || !new File(d, "patch.xdelta").isFile()) return null;
        try (FileInputStream in = new FileInputStream(pf)) {
            Properties p = new Properties();
            p.load(in);
            String id = p.getProperty("id", d.getName());
            Mod m = new Mod(id, d);
            m.name = p.getProperty("name", d.getName());
            m.chapter = Integer.parseInt(p.getProperty("chapter", "3"));
            m.enabled = Store.prefs(c).getBoolean("modon." + id, false);
            m.gmlTouch = Boolean.parseBoolean(p.getProperty("gmltouch", "false"));
            m.version = p.getProperty("version", "");
            m.author = p.getProperty("author", "");
            m.description = p.getProperty("description", "");
            m.url = p.getProperty("url", "");
            m.source = p.getProperty("source", "");
            m.group = p.getProperty("group", groupName);
            return m;
        } catch (Exception ignored) { return null; }
    }

    static Mod byId(Context c, String id) {
        if (id == null || !id.matches("[A-Za-z0-9_ -]{1,80}")) return null;
        for (Mod m : list(c)) if (m.id.equals(id)) return m;
        return null;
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
        return create(c, displayName, idBase, chapter, gml, extra, root(c), "");
    }

    static Mod create(Context c, String displayName, String idBase, int chapter, boolean gml,
                      Map<String, String> extra, File parent, String groupName) throws IOException {
        String clean = idBase.replaceAll("[^A-Za-z0-9_\\- ]", "_").trim();
        if (clean.isEmpty()) clean = "mod";
        if (clean.length() > 60) clean = clean.substring(0, 60);
        boolean nestedPackItem = !parent.equals(root(c));
        String stem = nestedPackItem ? "Chapter " + chapter : clean;
        parent.mkdirs();
        String localId = stem;
        File d = new File(parent, localId);
        int n = 2;
        while (d.exists()) {
            localId = stem + " (" + n++ + ")";
            d = new File(parent, localId);
        }
        String prefId = localId.replaceAll("[^A-Za-z0-9_-]", "_");
        String id = parent.equals(root(c)) ? prefId : parent.getName().replaceAll("[^A-Za-z0-9_-]", "_") + "__" + prefId;
        if (!d.mkdirs()) throw new IOException("Cannot create " + d);
        Properties p = new Properties();
        p.setProperty("id", id);
        p.setProperty("name", displayName);
        p.setProperty("chapter", String.valueOf(chapter));
        p.setProperty("gmltouch", String.valueOf(gml));
        if (!groupName.isEmpty()) p.setProperty("group", groupName);
        if (extra != null)
            for (Map.Entry<String, String> e : extra.entrySet())
                if (e.getValue() != null && !e.getValue().isEmpty()) p.setProperty(e.getKey(), e.getValue());
        try (FileOutputStream os = new FileOutputStream(new File(d, "mod.properties"))) {
            p.store(os, "DeltaPatch mod");
        }
        Mod m = new Mod(id, d);
        m.name = displayName;
        m.chapter = chapter;
        m.enabled = true;
        m.gmlTouch = gml;
        m.group = groupName;
        if (extra != null) {
            m.version = String.valueOf(extra.get("version") == null ? "" : extra.get("version"));
            m.author = String.valueOf(extra.get("author") == null ? "" : extra.get("author"));
            m.description = String.valueOf(extra.get("description") == null ? "" : extra.get("description"));
            m.url = String.valueOf(extra.get("url") == null ? "" : extra.get("url"));
            m.source = String.valueOf(extra.get("source") == null ? "" : extra.get("source"));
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
        File parent = dir.getParentFile();
        if (parent != null && !parent.equals(root(c)) && parent.isDirectory()) {
            File[] remaining = parent.listFiles();
            if (remaining == null || remaining.length == 0) parent.delete();
        }
        Store.prefs(c).edit().remove("modon." + id).remove("fit." + id).apply();
    }
}
