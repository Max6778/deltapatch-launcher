package com.deltapatch.launcher;

import android.content.Context;
import android.view.KeyEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Where the on-screen buttons are and which key each one sends. Copies Kristal Launcher's default layout
 * (floating joystick on the left, Z / X / C staggered on the right, 480 units high) and keeps one saved layout
 * per mod (controls/&lt;mod id&gt;.json) plus an optional default for every mod (controls/default.json).
 *
 * Positions are stored as fractions of the screen (0..1), so a layout still fits after the phone is turned or
 * the screen size changes.
 */
final class PadLayout {
    static final float GUI_H = 480f;
    static final int ART_Z = 0, ART_X = 1, ART_C = 2, ART_BLANK = 3;
    static final int JOY_FLOATING = 0, JOY_FIXED = 1;

    static final class Btn {
        String id;
        String label;
        int key;          // Android key code that is sent
        int alt;          // second key sent together with it (Enter / Shift / Ctrl for Z / X / C), 0 = none
        float fx, fy;     // centre as a fraction of the screen width / height
        float scale = 1f; // multiplier on top of the global button size
        int art;
        boolean builtin;
        // touch state while playing (never saved)
        int ptr = -1;
        boolean down;

        Btn copy() {
            Btn b = new Btn();
            b.id = id; b.label = label; b.key = key; b.alt = alt;
            b.fx = fx; b.fy = fy; b.scale = scale; b.art = art; b.builtin = builtin;
            return b;
        }
    }

    int joyType = JOY_FLOATING;
    float joyFx, joyFy;   // home of the fixed joystick
    float joyScale = 1f;
    boolean hidden;       // controls hidden (only the gear stays)
    final List<Btn> btns = new ArrayList<>();

    // ------------------------------------------------------------------------------------------ defaults

    /** Kristal Launcher's layout (storage.lua: DEFAULT_RIGHT / DEFAULT_BOTTOM / DEFAULT_J_LEFT). */
    static PadLayout defaults(float aspect) {
        float guiW = GUI_H * aspect;
        PadLayout l = new PadLayout();
        l.joyType = JOY_FLOATING;
        l.joyFx = 120f / guiW;
        l.joyFy = (GUI_H - 130f) / GUI_H;
        l.btns.add(builtin("z", "Z", KeyEvent.KEYCODE_Z, KeyEvent.KEYCODE_ENTER, ART_Z, (guiW - 198f) / guiW, (GUI_H - 55f) / GUI_H));
        l.btns.add(builtin("x", "X", KeyEvent.KEYCODE_X, KeyEvent.KEYCODE_SHIFT_LEFT, ART_X, (guiW - 143f) / guiW, (GUI_H - 115f) / GUI_H));
        l.btns.add(builtin("c", "C", KeyEvent.KEYCODE_C, KeyEvent.KEYCODE_CTRL_LEFT, ART_C, (guiW - 88f) / guiW, (GUI_H - 175f) / GUI_H));
        return l;
    }

    private static Btn builtin(String id, String label, int key, int alt, int art, float fx, float fy) {
        Btn b = new Btn();
        b.id = id; b.label = label; b.key = key; b.alt = alt; b.art = art;
        b.fx = fx; b.fy = fy; b.builtin = true;
        return b;
    }

    static Btn custom(int key, float fx, float fy) {
        Btn b = new Btn();
        b.id = "k" + System.currentTimeMillis();
        b.key = key;
        b.label = Keys.label(key);
        b.art = ART_BLANK;
        b.fx = fx; b.fy = fy;
        return b;
    }

    PadLayout copy() {
        PadLayout l = new PadLayout();
        l.joyType = joyType; l.joyFx = joyFx; l.joyFy = joyFy; l.joyScale = joyScale; l.hidden = hidden;
        for (Btn b : btns) l.btns.add(b.copy());
        return l;
    }

    // ------------------------------------------------------------------------------------------ json

    JSONObject toJson() throws org.json.JSONException {
        JSONObject o = new JSONObject();
        o.put("v", 1);
        o.put("joyType", joyType);
        o.put("joyFx", joyFx);
        o.put("joyFy", joyFy);
        o.put("joyScale", joyScale);
        o.put("hidden", hidden);
        JSONArray a = new JSONArray();
        for (Btn b : btns) {
            JSONObject j = new JSONObject();
            j.put("id", b.id);
            j.put("label", b.label);
            j.put("key", b.key);
            j.put("alt", b.alt);
            j.put("fx", b.fx);
            j.put("fy", b.fy);
            j.put("scale", b.scale);
            j.put("art", b.art);
            j.put("builtin", b.builtin);
            a.put(j);
        }
        o.put("btns", a);
        return o;
    }

    static PadLayout fromJson(JSONObject o, float aspect) {
        PadLayout l = defaults(aspect);
        l.joyType = o.optInt("joyType", l.joyType) == JOY_FIXED ? JOY_FIXED : JOY_FLOATING;
        l.joyFx = clamp01((float) o.optDouble("joyFx", l.joyFx));
        l.joyFy = clamp01((float) o.optDouble("joyFy", l.joyFy));
        l.joyScale = clampScale((float) o.optDouble("joyScale", 1.0));
        l.hidden = o.optBoolean("hidden", false);
        JSONArray a = o.optJSONArray("btns");
        if (a != null) {
            l.btns.clear();
            for (int i = 0; i < a.length(); i++) {
                JSONObject j = a.optJSONObject(i);
                if (j == null) continue;
                Btn b = new Btn();
                b.id = j.optString("id", "b" + i);
                b.key = j.optInt("key", KeyEvent.KEYCODE_Z);
                b.alt = j.optInt("alt", 0);
                b.label = j.optString("label", Keys.label(b.key));
                b.fx = clamp01((float) j.optDouble("fx", 0.5));
                b.fy = clamp01((float) j.optDouble("fy", 0.5));
                b.scale = clampScale((float) j.optDouble("scale", 1.0));
                b.art = j.optInt("art", ART_BLANK);
                if (b.art < 0 || b.art > ART_BLANK) b.art = ART_BLANK;
                b.builtin = j.optBoolean("builtin", false);
                l.btns.add(b);
            }
        }
        return l;
    }

    private static float clamp01(float v) {
        if (Float.isNaN(v)) return 0.5f;
        return Math.max(0f, Math.min(1f, v));
    }

    private static float clampScale(float v) {
        if (Float.isNaN(v)) return 1f;
        return Math.max(0.4f, Math.min(2.5f, v));
    }

    // ------------------------------------------------------------------------------------------ files

    private static File dir(Context c) { return Store.dir(c, "controls"); }

    static String safe(String profile) {
        String p = profile == null || profile.isEmpty() ? "default" : profile;
        return p.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    static File file(Context c, String profile) { return new File(dir(c), safe(profile) + ".json"); }

    /** True when this mod has its own saved layout. */
    static boolean hasOwn(Context c, String profile) { return file(c, profile).isFile(); }

    /** The mod's own layout, else the saved default for all mods, else Kristal's defaults. */
    static PadLayout load(Context c, String profile, float aspect) {
        File[] order = {file(c, profile), file(c, "default")};
        for (File f : order) {
            if (!f.isFile()) continue;
            try {
                return fromJson(new JSONObject(new String(Store.readBytes(f), "UTF-8")), aspect);
            } catch (Throwable t) {
                CrashLog.note(c, "controls layout " + f.getName() + " unreadable: " + t);
            }
        }
        return defaults(aspect);
    }

    boolean save(Context c, String profile) {
        try {
            Store.writeBytes(file(c, profile), toJson().toString(1).getBytes("UTF-8"));
            return true;
        } catch (Throwable t) {
            CrashLog.note(c, "controls layout not saved: " + t);
            return false;
        }
    }

    static void delete(Context c, String profile) { file(c, profile).delete(); }

    static void deleteAll(Context c) {
        File[] fs = dir(c).listFiles();
        if (fs != null) for (File f : fs) f.delete();
    }

    // ------------------------------------------------------------------------------------------ keys

    /** The keys a button can send, for the key picker. */
    static final class Keys {
        private Keys() {}

        static final String[] NAMES;
        static final int[] CODES;

        static {
            List<String> n = new ArrayList<>();
            List<Integer> k = new ArrayList<>();
            for (char ch = 'A'; ch <= 'Z'; ch++) { n.add(String.valueOf(ch)); k.add(KeyEvent.KEYCODE_A + (ch - 'A')); }
            for (char ch = '0'; ch <= '9'; ch++) { n.add(String.valueOf(ch)); k.add(KeyEvent.KEYCODE_0 + (ch - '0')); }
            add(n, k, "Space", KeyEvent.KEYCODE_SPACE);
            add(n, k, "Enter", KeyEvent.KEYCODE_ENTER);
            add(n, k, "Esc", KeyEvent.KEYCODE_ESCAPE);
            add(n, k, "Tab", KeyEvent.KEYCODE_TAB);
            add(n, k, "Shift", KeyEvent.KEYCODE_SHIFT_LEFT);
            add(n, k, "Ctrl", KeyEvent.KEYCODE_CTRL_LEFT);
            add(n, k, "Alt", KeyEvent.KEYCODE_ALT_LEFT);
            add(n, k, "Backspace", KeyEvent.KEYCODE_DEL);
            add(n, k, "Up", KeyEvent.KEYCODE_DPAD_UP);
            add(n, k, "Down", KeyEvent.KEYCODE_DPAD_DOWN);
            add(n, k, "Left", KeyEvent.KEYCODE_DPAD_LEFT);
            add(n, k, "Right", KeyEvent.KEYCODE_DPAD_RIGHT);
            for (int i = 1; i <= 12; i++) add(n, k, "F" + i, KeyEvent.KEYCODE_F1 + (i - 1));
            NAMES = n.toArray(new String[0]);
            CODES = new int[k.size()];
            for (int i = 0; i < CODES.length; i++) CODES[i] = k.get(i);
        }

        private static void add(List<String> n, List<Integer> k, String name, int code) {
            n.add(name);
            k.add(code);
        }

        static String label(int code) {
            for (int i = 0; i < CODES.length; i++) if (CODES[i] == code) return NAMES[i];
            String s = KeyEvent.keyCodeToString(code);
            return s.startsWith("KEYCODE_") ? s.substring(8) : s;
        }

        /** Short text for the button face. */
        static String face(String label) {
            switch (label) {
                case "Space": return "Sp";
                case "Enter": return "Ent";
                case "Backspace": return "Bk";
                case "Shift": return "Sh";
                case "Ctrl": return "Ct";
                default: return label;
            }
        }
    }
}
