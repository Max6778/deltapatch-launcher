package com.deltapatch.launcher;

import android.content.Context;
import android.os.Build;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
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

/** Reads only mod metadata, patches, icons, and music from ZIP, RAR, or supported 7z files. */
final class ModArchive {
    enum Kind { ZIP, RAR, SEVEN_Z }
    private static final long MAX_EXTRACTED_ENTRY_BYTES = 512L * 1024 * 1024;
    private ModArchive() { }

    static final class Item {
        String entry;
        int chapter = -1;
        String how = "";
        long size;
    }
    static final class Scan {
        final List<Item> items = new ArrayList<>();
        final List<String> oggs = new ArrayList<>();
        String name = "", version = "", author = "", description = "", url = "", packageId = "";
        String iconEntry;
        boolean fullDataWin;
        String zipBase = "";
        Kind kind;
    }
    static final class Entry { final String name; final long size; final boolean directory; Entry(String n,long s,boolean d){name=n;size=s;directory=d;} }

    static Kind detect(File file) throws IOException {
        byte[] b = new byte[8]; int n = 0;
        try (java.io.FileInputStream in = new java.io.FileInputStream(file)) { while (n < b.length) { int r=in.read(b,n,b.length-n); if(r<0)break; n+=r; } }
        if (n >= 4 && b[0]==0x50 && b[1]==0x4b && ((b[2]==3 && b[3]==4)||(b[2]==5 && b[3]==6)||(b[2]==7 && b[3]==8))) return Kind.ZIP;
        if (n >= 7 && b[0]=='R' && b[1]=='a' && b[2]=='r' && b[3]=='!' && b[4]==0x1a && b[5]==7 && (b[6]==0 || (n>=8 && b[6]==1 && b[7]==0))) return Kind.RAR;
        if (n >= 6 && b[0]==0x37 && b[1]==0x7a && b[2]==(byte)0xbc && b[3]==(byte)0xaf && b[4]==0x27 && b[5]==0x1c) return Kind.SEVEN_Z;
        return null;
    }
    static boolean isArchive(File file) throws IOException { return detect(file) != null; }

    private static String norm(String n) { n=n.replace('\\','/'); while(n.startsWith("./")) n=n.substring(2); return n; }
    static boolean isPatchName(String lower) { return lower.endsWith(".xdelta") || lower.endsWith(".vcdiff") || lower.endsWith(".xdelta3"); }

    static Scan scan(File file) throws IOException {
        Scan s = new Scan(); s.kind=detect(file);
        if (s.kind == null) throw new IOException("This is not a ZIP, RAR, or 7z archive.");
        if (s.kind == Kind.SEVEN_Z) requireSevenZ();
        s.zipBase=base(file); s.name=s.zipBase;
        List<Entry> entries = entries(file,s.kind);
        Map<String,String> modding = new LinkedHashMap<>();
        String moddingDir="";
        for (Entry e:entries) {
            if(e.directory) continue;
            String path=norm(e.name), lower=path.toLowerCase(Locale.ROOT);
            if(lower.startsWith("__macosx/") || lower.contains("/._") || lower.startsWith("._")) continue;
            String b=lower.substring(lower.lastIndexOf('/')+1);
            if(isPatchName(lower)){ Item it=new Item();it.entry=e.name;it.size=e.size;s.items.add(it); }
            else if(lower.endsWith(".ogg")) s.oggs.add(e.name);
            else if(b.equals("modding.xml")){moddingDir=path.contains("/")?path.substring(0,path.lastIndexOf('/')+1):"";parseModdingXml(readText(file,s.kind,e.name,e.size),moddingDir,modding);}
            else if(b.equals("_deltamodinfo.json")) parseInfo(readText(file,s.kind,e.name,e.size),s);
            else if(b.equals("icon.png")){if(s.iconEntry==null||!path.contains("/"))s.iconEntry=e.name;}
            else if(b.equals("data.win")||(b.endsWith(".win")&&b.startsWith("chapter")))s.fullDataWin=true;
        }
        for(Item it:s.items){String key=norm(it.entry).toLowerCase(Locale.ROOT),to=null;for(Map.Entry<String,String>m:modding.entrySet())if(m.getKey().toLowerCase(Locale.ROOT).equals(key)){to=m.getValue();break;}if(to!=null){int ch=chapterOfTarget(to);if(ch>=0){it.chapter=ch;it.how="modding.xml";continue;}}int ch=guessChapter(it.entry);if(ch>=0){it.chapter=ch;it.how="its name";continue;}if(s.items.size()==1){ch=guessChapter(s.zipBase);if(ch>=0){it.chapter=ch;it.how="the archive name";}}}
        finish(s); return s;
    }
    private static void finish(Scan s){ if(s.name.isEmpty())s.name=s.zipBase; }
    private static String base(File f){String n=f.getName();int d=n.lastIndexOf('.');return d>0?n.substring(0,d):n;}
    private static void requireSevenZ() throws IOException { if(Build.VERSION.SDK_INT<26)throw new IOException("7z files need Android 8.0 or newer. ZIP and RAR files still work on this Android version."); }

    static List<Entry> entries(File file, Kind kind) throws IOException {
        List<Entry> out = new ArrayList<>();
        if (kind == Kind.ZIP) {
            try (ZipFile zip = new ZipFile(file)) {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    out.add(new Entry(entry.getName(), entry.getSize(), entry.isDirectory()));
                }
            }
        } else if (kind == Kind.RAR) {
            out.addAll(rarEntries(file));
        } else {
            out.addAll(sevenEntries(file));
        }
        return out;
    }

    private static InputStream open(File file, Kind kind, String name) throws IOException {
        if (kind == Kind.ZIP) {
            final ZipFile zip = new ZipFile(file);
            ZipEntry entry = zip.getEntry(name);
            if (entry == null) {
                zip.close();
                throw new IOException("Archive entry is missing: " + name);
            }
            final InputStream stream = zip.getInputStream(entry);
            return new java.io.FilterInputStream(stream) {
                @Override public void close() throws IOException {
                    try { super.close(); } finally { zip.close(); }
                }
            };
        }
        if (kind == Kind.RAR) return openRar(file, name);
        requireSevenZ();
        return openSeven(file, name);
    }

    @SuppressWarnings("unchecked")
    private static List<Entry> rarEntries(File file) throws IOException {
        return (List<Entry>) invokeRar("entries", new Class<?>[]{File.class}, new Object[]{file});
    }

    private static InputStream openRar(File file, String name) throws IOException {
        return (InputStream) invokeRar("open", new Class<?>[]{File.class, String.class}, new Object[]{file, name});
    }

    private static Object invokeRar(String method, Class<?>[] types, Object[] args) throws IOException {
        try {
            return Class.forName("com.deltapatch.launcher.RarReader")
                    .getDeclaredMethod(method, types).invoke(null, args);
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException) throw (IOException) cause;
            throw new IOException("Could not read this RAR archive.", cause);
        } catch (ReflectiveOperationException e) {
            throw new IOException("The RAR reader is unavailable.", e);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Entry> sevenEntries(File file) throws IOException {
        return (List<Entry>) invokeSeven("entries", new Class<?>[]{File.class}, new Object[]{file});
    }

    private static InputStream openSeven(File file, String name) throws IOException {
        return (InputStream) invokeSeven("open", new Class<?>[]{File.class, String.class}, new Object[]{file, name});
    }

    private static Object invokeSeven(String method, Class<?>[] types, Object[] args) throws IOException {
        requireSevenZ();
        try {
            return Class.forName("com.deltapatch.launcher.SevenZipReader")
                    .getDeclaredMethod(method, types).invoke(null, args);
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException) throw (IOException) cause;
            throw new IOException("Could not read this 7z archive.", cause);
        } catch (ReflectiveOperationException e) {
            throw new IOException("The 7z reader is unavailable on this Android version.", e);
        }
    }

    private static String readText(File f,Kind k,String name,long size)throws IOException { if(size>1<<20)return "";try(InputStream in=open(f,k,name)){ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] buf=new byte[8192];int n,total=0;while((n=in.read(buf))>0){total+=n;if(total>1<<20)throw new IOException("Archive metadata is too large.");b.write(buf,0,n);}String t=new String(b.toByteArray(),"UTF-8");return t.startsWith("\uFEFF")?t.substring(1):t;} }
    static void extract(File archive, String entry, File out) throws IOException {
        Kind kind = detect(archive);
        if (kind == null) throw new IOException("Unsupported archive format.");
        File parent = out.getParentFile();
        if (parent != null) parent.mkdirs();
        try (InputStream in = open(archive, kind, entry);
             FileOutputStream os = new FileOutputStream(out)) {
            byte[] buffer = new byte[65536];
            int count;
            long total = 0;
            while ((count = in.read(buffer)) > 0) {
                total += count;
                if (total > MAX_EXTRACTED_ENTRY_BYTES)
                    throw new IOException("This archive entry is larger than the 512 MiB install limit.");
                os.write(buffer, 0, count);
            }
        } catch (IOException e) {
            out.delete();
            throw e;
        }
    }

    private static final Pattern P_CHAPTER=Pattern.compile("chap(?:ter)?[ _.\\-]*([0-5])(?![0-9])"),P_CH=Pattern.compile("(?<![a-z0-9])ch[ _.\\-]*([0-5])(?![0-9a-z])"),P_C=Pattern.compile("(?<![a-z0-9])c([1-5])(?![0-9a-z])"),P_RANGE_AFTER=Pattern.compile("^\\s*[-\\u2013]\\s*[0-9]");
    static int guessChapter(String path){if(path==null)return-1;String[]p=path.toLowerCase(Locale.ROOT).replace('\\','/').split("/");for(int i=p.length-1;i>=0;i--){String seg=p[i];if(seg.isEmpty()||seg.equals(".")||seg.equals(".."))continue;int v=inSegment(seg);if(v!=-2)return v;}return-1;}
    private static int inSegment(String seg){int found=-2;for(Pattern p:new Pattern[]{P_CHAPTER,P_CH,P_C}){Matcher m=p.matcher(seg);while(m.find()){if(P_RANGE_AFTER.matcher(seg.substring(m.end())).find())return-1;int v=Integer.parseInt(m.group(1));if(found==-2)found=v;else if(found!=v)return-1;}if(found!=-2)return found;}if(seg.contains("chapterselect")||seg.contains("chapter select")||seg.contains("chapter_select")||seg.equals("menu"))return 0;return-2;}
    private static int chapterOfTarget(String to){String t=norm(to).toLowerCase(Locale.ROOT);return t.equals("data.win")?0:guessChapter(t);}
    private static final Pattern P_PATCH_TAG=Pattern.compile("<patch\\b[^>]*>",Pattern.CASE_INSENSITIVE);
    private static String attr(String tag,String name){Matcher m=Pattern.compile("\\b"+name+"\\s*=\\s*\"([^\"]*)\"",Pattern.CASE_INSENSITIVE).matcher(tag);return m.find()?m.group(1):null;}
    private static void parseModdingXml(String xml,String dir,Map<String,String>out){Matcher m=P_PATCH_TAG.matcher(xml);while(m.find()){String p=attr(m.group(),"patch"),to=attr(m.group(),"to");if(p!=null&&to!=null)out.put(dir+norm(p),to);}}
    private static void parseInfo(String json,Scan s){try{org.json.JSONObject root=new org.json.JSONObject(json),md=root.optJSONObject("metadata");if(md==null)md=root;s.name=md.optString("name",s.name);s.version=md.optString("version","");s.description=md.optString("description","");s.url=md.optString("url","");s.packageId=md.optString("packageID","");Object a=md.opt("author");if(a instanceof org.json.JSONArray){org.json.JSONArray ar=(org.json.JSONArray)a;StringBuilder b=new StringBuilder();for(int i=0;i<ar.length();i++)b.append(i>0?", ":"").append(ar.optString(i));s.author=b.toString();}else if(a!=null)s.author=String.valueOf(a);}catch(Exception ignored){}}

    static List<Mod> install(Context context, File archive, Scan scan, List<String> notes,
                             Map<String, String> extra) throws IOException {
        List<Mod> installed = new ArrayList<>();
        List<Item> selected = new ArrayList<>();
        for (Item item : scan.items) if (item.chapter >= 0) selected.add(item);
        boolean multiple = selected.size() > 1;
        File installParent = Mod.root(context);
        String groupName = "";
        if (multiple) {
            String folder = (scan.name.isEmpty() ? scan.zipBase : scan.name)
                    .replaceAll("[^A-Za-z0-9_\\- ]", "_").trim();
            if (folder.isEmpty()) folder = "Mod pack";
            if (folder.length() > 60) folder = folder.substring(0, 60);
            String candidate = folder;
            int suffix = 2;
            while (new File(Mod.root(context), candidate).exists()) candidate = folder + "_" + suffix++;
            installParent = new File(Mod.root(context), candidate);
            if (!installParent.mkdirs()) throw new IOException("Cannot create mod pack folder " + installParent);
            groupName = candidate;
        }
        File scratch = new File(Store.dir(context, "tmp"), "mod-archive-entry.tmp");

        try {
            for (Item item : selected) {
                String shortName = item.entry.substring(Math.max(item.entry.lastIndexOf('/'),
                        item.entry.lastIndexOf('\\')) + 1);
                String displayName = scan.name.isEmpty() ? shortName : scan.name;
                if (multiple) displayName += " (chapter " + item.chapter + ")";
                boolean androidPatch = (archive.getName() + " " + shortName)
                        .toLowerCase(Locale.ROOT).contains("android");
                Map<String, String> properties = new HashMap<>();
                if (extra != null) properties.putAll(extra);
                properties.put("version", scan.version);
                properties.put("author", scan.author);
                properties.put("description", scan.description);
                properties.put("url", scan.url);
                properties.put("package", scan.packageId);
                properties.put("source", shortName);

                extract(archive, item.entry, scratch);
                try {
                    Vcdiff.requiredSourceSize(scratch);
                } catch (IOException e) {
                    scratch.delete();
                    notes.add(shortName + ": " + e.getMessage());
                    continue;
                }

                String folderBase = multiple ? "Chapter " + item.chapter : displayName;
                Mod mod = Mod.create(context, displayName, folderBase, item.chapter, androidPatch,
                        properties, installParent, groupName);
                try {
                    Store.copy(scratch, mod.patch());
                } catch (IOException e) {
                    mod.delete(context);
                    throw e;
                } finally {
                    scratch.delete();
                }

                if (scan.iconEntry != null) {
                    try {
                        extract(archive, scan.iconEntry, mod.icon());
                        if (mod.icon().length() > 600 * 1024) mod.icon().delete();
                    } catch (IOException ignored) { }
                }
                installed.add(mod);
            }
            attachMusic(archive, scan, installed, notes);
            if (multiple && installed.isEmpty()) installParent.delete();
            else if (multiple) notes.add("Installed together in the \"" + groupName + "\" folder");
            return installed;
        } catch (IOException e) {
            scratch.delete();
            for (Mod mod : installed) mod.delete(context);
            if (multiple) installParent.delete();
            throw e;
        }
    }

    private static void attachMusic(File archive, Scan scan, List<Mod> mods, List<String> notes) {
        if (scan.oggs.isEmpty() || mods.isEmpty()) return;
        int copied = 0;
        for (String ogg : scan.oggs) {
            int chapter = guessChapter(ogg);
            List<Mod> targets = new ArrayList<>();
            if (mods.size() == 1) {
                targets.add(mods.get(0));
            } else {
                for (Mod mod : mods) if (mod.chapter == chapter) targets.add(mod);
                if (targets.isEmpty()) targets.add(mods.get(0));
            }
            String baseName = ogg.substring(Math.max(ogg.lastIndexOf('/'), ogg.lastIndexOf('\\')) + 1);
            for (Mod mod : targets) {
                try {
                    extract(archive, ogg, new File(mod.oggDir(), baseName));
                    copied++;
                } catch (IOException e) {
                    notes.add("music " + baseName + ": " + e.getMessage());
                }
            }
        }
        if (copied > 0) notes.add(copied + " music file(s) added from the archive");
    }
}
