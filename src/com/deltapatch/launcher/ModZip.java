package com.deltapatch.launcher;

import android.content.Context;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Looks inside a mod zip: finds the .xdelta patches, works out which chapter each one is for (modding.xml, then the
 * file and folder names), reads the mod info (_deltamodInfo.json), the icon and the music files, and installs the mods.
 */
final class ModZip {
    private ModZip() {}

    static final class Item {
        String entry;        // path inside the zip
        int chapter = -1;    // 0 = chapter select, 1..5, -1 = unknown
        String how = "";     // where the chapter came from
        long size;
    }

    static final class Scan {
        final List<Item> items = new ArrayList<>();
        final List<String> oggs = new ArrayList<>();
        String name = "", version = "", author = "", description = "", url = "", packageId = "";
        String iconEntry;
        boolean fullDataWin;           // the zip carries a whole data.win instead of a patch
        String zipBase = "";
    }

    // ------------------------------------------------------------------ chapter from names

    private static final Pattern P_CHAPTER = Pattern.compile("chap(?:ter)?[ _.\\-]*([0-5])(?![0-9])");
    private static final Pattern P_CH = Pattern.compile("(?<![a-z0-9])ch[ _.\\-]*([0-5])(?![0-9a-z])");
    private static final Pattern P_C = Pattern.compile("(?<![a-z0-9])c([1-5])(?![0-9a-z])");
    private static final Pattern P_RANGE_AFTER = Pattern.compile("^\\s*[-\\u2013]\\s*[0-9]");

    /** 0..5 from a path (nearest name wins: file name first, then folders upwards), or -1 when unknown or ambiguous. */
    static int guessChapter(String path) {
        if (path == null) return -1;
        String[] parts = path.toLowerCase(Locale.ROOT).replace('\\', '/').split("/");
        for (int i = parts.length - 1; i >= 0; i--) {
            String seg = parts[i];
            if (seg.isEmpty() || seg.equals(".") || seg.equals("..")) continue;
            int v = inSegment(seg);
            if (v != -2) return v;
        }
        return -1;
    }

    // -2 = nothing here, -1 = ambiguous (several different chapters), else the chapter
    private static int inSegment(String seg) {
        int found = -2;
        Pattern[] ps = {P_CHAPTER, P_CH, P_C};
        for (Pattern p : ps) {
            Matcher m = p.matcher(seg);
            while (m.find()) {
                if (P_RANGE_AFTER.matcher(seg.substring(m.end())).find()) return -1; // "chapter1-4"
                int v = Integer.parseInt(m.group(1));
                if (found == -2) found = v;
                else if (found != v) return -1;
            }
            if (found != -2) return found;
        }
        if (seg.contains("chapterselect") || seg.contains("chapter select") || seg.contains("chapter_select")
                || seg.equals("menu")) return 0;
        return -2;
    }

    // ------------------------------------------------------------------ scan

    private static String norm(String n) {
        n = n.replace('\\', '/');
        while (n.startsWith("./")) n = n.substring(2);
        return n;
    }

    static boolean isPatchName(String lower) {
        return lower.endsWith(".xdelta") || lower.endsWith(".vcdiff") || lower.endsWith(".xdelta3");
    }

    static Scan scan(File zip) throws IOException {
        Scan s = new Scan();
        String zn = zip.getName();
        int dot = zn.lastIndexOf('.');
        s.zipBase = dot > 0 ? zn.substring(0, dot) : zn;
        Map<String, String> modding = new LinkedHashMap<>(); // patch path -> target path
        String moddingDir = "";
        try (ZipFile z = new ZipFile(zip)) {
            Enumeration<? extends ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (e.isDirectory()) continue;
                String path = norm(e.getName());
                String lower = path.toLowerCase(Locale.ROOT);
                if (lower.startsWith("__macosx/") || lower.contains("/._") || lower.startsWith("._")) continue;
                String base = lower.substring(lower.lastIndexOf('/') + 1);
                if (isPatchName(lower)) {
                    Item it = new Item();
                    it.entry = e.getName();
                    it.size = e.getSize();
                    s.items.add(it);
                } else if (lower.endsWith(".ogg")) {
                    s.oggs.add(e.getName());
                } else if (base.equals("modding.xml")) {
                    moddingDir = path.contains("/") ? path.substring(0, path.lastIndexOf('/') + 1) : "";
                    parseModdingXml(readText(z, e), moddingDir, modding);
                } else if (base.equals("_deltamodinfo.json")) {
                    parseInfo(readText(z, e), s);
                } else if (base.equals("icon.png")) {
                    if (s.iconEntry == null || !path.contains("/")) s.iconEntry = e.getName();
                } else if (base.equals("data.win") || (base.endsWith(".win") && base.startsWith("chapter"))) {
                    s.fullDataWin = true;
                }
            }
        }
        for (Item it : s.items) {
            String key = norm(it.entry).toLowerCase(Locale.ROOT);
            String to = null;
            for (Map.Entry<String, String> m : modding.entrySet())
                if (m.getKey().toLowerCase(Locale.ROOT).equals(key)) { to = m.getValue(); break; }
            if (to != null) {
                int ch = chapterOfTarget(to);
                if (ch >= 0) { it.chapter = ch; it.how = "modding.xml"; continue; }
            }
            int ch = guessChapter(it.entry);
            if (ch >= 0) { it.chapter = ch; it.how = "its name"; continue; }
            if (s.items.size() == 1) {
                ch = guessChapter(s.zipBase);
                if (ch >= 0) { it.chapter = ch; it.how = "the zip name"; }
            }
        }
        if (s.name.isEmpty()) s.name = s.zipBase;
        return s;
    }

    /** modding.xml targets look like ./chapter5_windows/data.win, ./data.win is the chapter select. */
    private static int chapterOfTarget(String to) {
        String t = norm(to).toLowerCase(Locale.ROOT);
        if (t.equals("data.win")) return 0;
        return guessChapter(t);
    }

    private static final Pattern P_PATCH_TAG = Pattern.compile("<patch\\b[^>]*>", Pattern.CASE_INSENSITIVE);

    private static String attr(String tag, String name) {
        Matcher m = Pattern.compile("\\b" + name + "\\s*=\\s*\"([^\"]*)\"", Pattern.CASE_INSENSITIVE).matcher(tag);
        return m.find() ? m.group(1) : null;
    }

    private static void parseModdingXml(String xml, String dir, Map<String, String> out) {
        Matcher m = P_PATCH_TAG.matcher(xml);
        while (m.find()) {
            String tag = m.group();
            String patch = attr(tag, "patch"), to = attr(tag, "to");
            if (patch == null || to == null) continue;
            out.put(dir + norm(patch), to);
        }
    }

    private static void parseInfo(String json, Scan s) {
        try {
            org.json.JSONObject root = new org.json.JSONObject(json);
            org.json.JSONObject md = root.optJSONObject("metadata");
            if (md == null) md = root;
            s.name = md.optString("name", s.name);
            s.version = md.optString("version", "");
            s.description = md.optString("description", "");
            s.url = md.optString("url", "");
            s.packageId = md.optString("packageID", "");
            Object a = md.opt("author");
            if (a instanceof org.json.JSONArray) {
                org.json.JSONArray arr = (org.json.JSONArray) a;
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < arr.length(); i++) sb.append(i > 0 ? ", " : "").append(arr.optString(i));
                s.author = sb.toString();
            } else if (a != null) s.author = String.valueOf(a);
        } catch (Exception ignored) { }
    }

    private static String readText(ZipFile z, ZipEntry e) throws IOException {
        if (e.getSize() > 1 << 20) return "";
        try (InputStream in = z.getInputStream(e)) {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            String t = new String(bo.toByteArray(), "UTF-8");
            return t.startsWith("\uFEFF") ? t.substring(1) : t;
        }
    }

    // ------------------------------------------------------------------ install

    static void extract(File zip, String entry, File out) throws IOException {
        try (ZipFile z = new ZipFile(zip)) {
            ZipEntry e = z.getEntry(entry);
            if (e == null) throw new IOException(entry + " is not in the zip");
            try (InputStream in = z.getInputStream(e)) {
                Store.copy(in, out);
            }
        }
    }

    /** Installs every item that has a chapter. Returns the new mods; problems are listed in notes. */
    static List<Mod> install(Context c, File zip, Scan s, List<String> notes, Map<String, String> extra) throws IOException {
        List<Mod> out = new ArrayList<>();
        List<Item> use = new ArrayList<>();
        for (Item it : s.items) if (it.chapter >= 0) use.add(it);
        boolean multi = use.size() > 1;
        File installParent = Mod.root(c);
        String groupName = "";
        if (multi) {
            groupName = s.name.isEmpty() ? s.zipBase : s.name;
            String folder = groupName.replaceAll("[^A-Za-z0-9_\\- ]", "_").trim();
            if (folder.isEmpty()) folder = "Mod pack";
            if (folder.length() > 60) folder = folder.substring(0, 60);
            String candidate = folder;
            int suffix = 2;
            while (new File(Mod.root(c), candidate).exists()) candidate = folder + "_" + suffix++;
            installParent = new File(Mod.root(c), candidate);
            if (!installParent.mkdirs()) throw new IOException("Cannot create mod pack folder " + installParent);
            groupName = candidate;
        }
        for (Item it : use) {
            String shortName = it.entry.substring(Math.max(it.entry.lastIndexOf('/'), it.entry.lastIndexOf('\\')) + 1);
            String display = s.name.isEmpty() ? shortName : s.name;
            if (multi) display += " (chapter " + it.chapter + ")";
            boolean gml = (zip.getName() + " " + shortName).toLowerCase(Locale.ROOT).contains("android");
            Map<String, String> props = new HashMap<>();
            if (extra != null) props.putAll(extra);
            props.put("version", s.version);
            props.put("author", s.author);
            props.put("description", s.description);
            props.put("url", s.url);
            props.put("package", s.packageId);
            props.put("source", shortName);
            String folderBase = multi ? "Chapter " + it.chapter : display;
            Mod m = Mod.create(c, display, folderBase, it.chapter, gml, props, installParent, groupName);
            try {
                extract(zip, it.entry, m.patch());
                Vcdiff.requiredSourceSize(m.patch()); // throws if it is not a VCDIFF patch
            } catch (IOException e) {
                m.delete(c);
                notes.add(shortName + ": " + e.getMessage());
                continue;
            }
            if (s.iconEntry != null) {
                try { extract(zip, s.iconEntry, m.icon()); if (m.icon().length() > 600 * 1024) m.icon().delete(); }
                catch (IOException ignored) { }
            }
            out.add(m);
        }
        if (multi && out.isEmpty()) installParent.delete();
        else if (multi) notes.add("Installed together in the \"" + groupName + "\" folder");
        attachMusic(zip, s, out, notes);
        return out;
    }

    private static void attachMusic(File zip, Scan s, List<Mod> mods, List<String> notes) {
        if (s.oggs.isEmpty() || mods.isEmpty()) return;
        int copied = 0;
        for (String o : s.oggs) {
            int ch = guessChapter(o);
            List<Mod> targets = new ArrayList<>();
            if (mods.size() == 1) targets.add(mods.get(0));
            else {
                for (Mod m : mods) if (m.chapter == ch) targets.add(m);
                if (targets.isEmpty()) targets.add(mods.get(0));
            }
            String base = o.substring(Math.max(o.lastIndexOf('/'), o.lastIndexOf('\\')) + 1);
            for (Mod m : targets) {
                try { extract(zip, o, new File(m.oggDir(), base)); copied++; }
                catch (IOException e) { notes.add("music " + base + ": " + e.getMessage()); }
            }
        }
        if (copied > 0) notes.add(copied + " music file(s) added from the zip");
    }
}
