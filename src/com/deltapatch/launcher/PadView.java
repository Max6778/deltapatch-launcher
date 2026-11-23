package com.deltapatch.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.InputStream;

/**
 * The on-screen controls, drawn like Kristal Launcher's virtual gamepad: floating joystick on the left half,
 * Z / X / C staggered on the right, gear button top-left. All sizes are in Kristal's 480-unit-high space
 * (unit = screen height / 480).
 *
 * Tap the gear: edit the layout, add buttons (any key), switch the joystick between floating and fixed, hide the
 * controls, save the layout as the default for all mods or reset it. A layout is saved per mod.
 */
final class PadView extends View {
    // picture indexes
    private static final int P_JB = 0, P_JS = 1, P_GEAR0 = 8, P_GEAR1 = 9;
    private static final String[] PICS = {"k_jb_0", "k_js_0", "k_z_0", "k_z_1", "k_x_0", "k_x_1", "k_c_0", "k_c_1",
            "k_s_0", "k_s_1", "k_blank_0", "k_blank_1"};
    private static final int[] DIR_KEYS = {KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_DOWN};
    private static final float FADE_SPEED = 3f; // joystick fade in / out, per second (Kristal: 3.0)

    private final Activity act;
    private final String profile;
    private final String modName;
    private final Bitmap[] pic;
    private final float size;     // Kristal's touchscreen_scale (2.5)
    private final float opacity;  // Kristal's touchscreen_opacity (0.7)

    private PadLayout lay;
    private PadLayout editBackup;
    private boolean editing;
    private PadLayout.Btn selBtn;
    private boolean selJoy;
    private float dragDx, dragDy;
    private int dragId = -1;

    private final Paint paint = new Paint();
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF dst = new RectF();

    // joystick state (floating base follows the first touch)
    private int joyId = -1;
    private float baseX, baseY, stickX, stickY;   // gui units
    private float joyAlpha;
    private long lastFrame;
    private final boolean[] dir = new boolean[4]; // right, up, left, down
    private int gearId = -1;

    private LinearLayout bar;
    private TextView barHint, btnKey, btnMinus, btnPlus, btnDelete;

    PadView(Activity a, String profile, String modName, float size, float opacity) {
        super(a);
        act = a;
        this.profile = profile;
        this.modName = modName;
        this.size = size;
        this.opacity = opacity;
        pic = loadPictures(a);
        paint.setFilterBitmap(false);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextAlign(Paint.Align.CENTER);
        outline.setStyle(Paint.Style.STROKE);
        outline.setColor(Color.YELLOW);
        outline.setPathEffect(new android.graphics.DashPathEffect(new float[]{6, 4}, 0));
        float aspect = aspectGuess(a);
        lay = PadLayout.load(a, profile, aspect);
        buildBar();
    }

    private static float aspectGuess(Context c) {
        android.util.DisplayMetrics m = c.getResources().getDisplayMetrics();
        float w = Math.max(m.widthPixels, m.heightPixels), h = Math.min(m.widthPixels, m.heightPixels);
        return h <= 0 ? 16f / 9f : w / h;
    }

    private static Bitmap[] loadPictures(Context c) {
        Bitmap[] out = new Bitmap[PICS.length];
        for (int i = 0; i < PICS.length; i++) {
            try (InputStream in = c.getAssets().open("ctl2/" + PICS[i] + ".png")) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inScaled = false;
                out[i] = BitmapFactory.decodeStream(in, null, o);
            } catch (Throwable t) {
                out[i] = null; // that picture falls back to a drawn shape
            }
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------ geometry

    private float u() { return getHeight() / PadLayout.GUI_H; }

    private float guiW() { return u() <= 0 ? 640f : getWidth() / u(); }

    private float bx(PadLayout.Btn b) { return b.fx * guiW(); }

    private float by(PadLayout.Btn b) { return b.fy * PadLayout.GUI_H; }

    private float bs(PadLayout.Btn b) { return size * b.scale; }

    private float js() { return size * lay.joyScale; }

    private float homeX() { return lay.joyFx * guiW(); }

    private float homeY() { return lay.joyFy * PadLayout.GUI_H; }

    private static final float GEAR_X = 36.666666f, GEAR_Y = 40f, GEAR_S = 2.5f;

    private boolean hitBtn(PadLayout.Btn b, float x, float y) {
        float s = bs(b), x0 = bx(b) - 14 * s, y0 = by(b) - 15 * s;
        return x > x0 && x < x0 + 27 * s && y > y0 && y < y0 + 29 * s;
    }

    private boolean hitGear(float x, float y) {
        float x0 = GEAR_X - 10 * GEAR_S, y0 = GEAR_Y - 12 * GEAR_S;
        return x > x0 && x < x0 + 19 * GEAR_S && y > y0 && y < y0 + 23 * GEAR_S;
    }

    private boolean hitJoyHome(float x, float y) {
        float s = js() * 1.25f; // a little forgiving
        return Math.abs(x - homeX()) < 30 * s && Math.abs(y - homeY()) < 30 * s;
    }

    private float radius() {
        float s = js();
        return (float) Math.hypot(59 * s, 59 * s) / 3f;
    }

    // ------------------------------------------------------------------------------------------ drawing

    private int a255(float a) { return Math.max(0, Math.min(255, Math.round(255 * a))); }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        releaseAll();
    }

    @Override protected void onDraw(Canvas c) {
        if (getHeight() <= 0) return;
        long now = System.nanoTime();
        float dt = lastFrame == 0 ? 0f : Math.min(0.1f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        boolean animating = false;

        float ctl = lay.hidden && !editing ? 0f : (editing ? Math.max(opacity, 0.9f) : opacity);
        float u = u();
        c.save();
        c.scale(u, u);

        // joystick
        boolean fixed = lay.joyType == PadLayout.JOY_FIXED;
        if (ctl > 0f) {
            if (fixed || editing) {
                joyAlpha = 1f;
            } else {
                float target = joyId >= 0 ? 1f : 0f;
                if (joyAlpha < target) joyAlpha = Math.min(target, joyAlpha + FADE_SPEED * dt);
                else if (joyAlpha > target) joyAlpha = Math.max(target, joyAlpha - FADE_SPEED * dt);
                if (joyAlpha != target) animating = true;
            }
            if (editing && !fixed) drawFloatingZone(c);
            boolean showJoy = fixed || (!editing && joyAlpha > 0f);
            if (showJoy) {
                float bxp = fixed ? homeX() : baseX, byp = fixed ? homeY() : baseY;
                float sx = joyId >= 0 ? stickX : bxp, sy = joyId >= 0 ? stickY : byp;
                drawJoystick(c, bxp, byp, sx, sy, ctl * joyAlpha);
                if (editing && selJoy) drawSelection(c, bxp - 30 * js(), byp - 30 * js(), 59 * js(), 59 * js());
            }
        }

        // buttons
        if (ctl > 0f) {
            for (PadLayout.Btn b : lay.btns) {
                drawBtn(c, b, b.down, ctl);
                if (editing && b == selBtn) {
                    float s = bs(b);
                    drawSelection(c, bx(b) - 14 * s, by(b) - 15 * s, 27 * s, 29 * s);
                }
            }
        }

        // gear (always there; it is the way back to the menu)
        drawGear(c, gearId >= 0);

        c.restore();
        if (animating) postInvalidateOnAnimation();
    }

    private void drawSelection(Canvas c, float l, float t, float w, float h) {
        outline.setStrokeWidth(1.2f);
        c.drawRect(l - 2, t - 2, l + w + 2, t + h + 2, outline);
    }

    private void drawFloatingZone(Canvas c) {
        Paint p = new Paint();
        p.setColor(Color.WHITE);
        p.setAlpha(28);
        c.drawRect(0, PadLayout.GUI_H / 3f, guiW() / 2f, PadLayout.GUI_H, p);
        text.setColor(Color.WHITE);
        text.setAlpha(120);
        text.setTextSize(11f);
        c.drawText("floating joystick appears where you touch here", guiW() / 4f, PadLayout.GUI_H * 0.66f, text);
    }

    private void drawJoystick(Canvas c, float jx, float jy, float sx, float sy, float alpha) {
        float s = js();
        paint.setAlpha(a255(alpha));
        if (pic[P_JB] != null && pic[P_JS] != null) {
            dst.set(jx - 30 * s, jy - 30 * s, jx - 30 * s + 59 * s, jy - 30 * s + 59 * s);
            c.drawBitmap(pic[P_JB], null, dst, paint);
            dst.set(sx - 21 * s, sy - 21 * s, sx - 21 * s + 41 * s, sy - 21 * s + 41 * s);
            c.drawBitmap(pic[P_JS], null, dst, paint);
        } else {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(Color.WHITE);
            p.setAlpha(a255(alpha * 0.5f));
            c.drawCircle(jx, jy, 29 * s, p);
            p.setAlpha(a255(alpha * 0.8f));
            c.drawCircle(sx, sy, 20 * s, p);
        }
    }

    private void drawBtn(Canvas c, PadLayout.Btn b, boolean down, float alpha) {
        float s = bs(b), x = bx(b), y = by(b);
        int base = b.art == PadLayout.ART_Z ? 2 : b.art == PadLayout.ART_X ? 4 : b.art == PadLayout.ART_C ? 6 : 10;
        Bitmap bm = pic[base + (down ? 1 : 0)];
        float left = x - 14 * s, top = y - 15 * s;
        paint.setAlpha(a255(alpha));
        if (bm != null) {
            dst.set(left, top, left + 27 * s, top + 29 * s);
            c.drawBitmap(bm, null, dst, paint);
        } else {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setStyle(down ? Paint.Style.FILL : Paint.Style.STROKE);
            p.setStrokeWidth(1.5f * s / 2.5f);
            p.setColor(Color.WHITE);
            p.setAlpha(a255(alpha));
            c.drawCircle(left + 13.5f * s, top + 11.5f * s, 11f * s, p);
        }
        if (b.art == PadLayout.ART_BLANK) {
            String face = PadLayout.Keys.face(b.label == null ? "?" : b.label);
            float cx = left + 13.5f * s, cy = top + 11.5f * s;
            float maxW = 17f * s;
            text.setTextSize(10f * s);
            float w = text.measureText(face);
            if (w > maxW) text.setTextSize(10f * s * maxW / w);
            text.setColor(down ? Color.rgb(30, 30, 30) : Color.WHITE);
            text.setAlpha(a255(alpha));
            float off = (text.descent() + text.ascent()) / 2f;
            c.drawText(face, cx, cy - off, text);
        }
    }

    private void drawGear(Canvas c, boolean down) {
        Bitmap bm = pic[down ? P_GEAR1 : P_GEAR0];
        paint.setAlpha(a255(opacity));
        float l = GEAR_X - 10 * GEAR_S, t = GEAR_Y - 12 * GEAR_S;
        if (bm != null) {
            dst.set(l, t, l + 19 * GEAR_S, t + 23 * GEAR_S);
            c.drawBitmap(bm, null, dst, paint);
        } else {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(Color.WHITE);
            p.setAlpha(a255(opacity));
            c.drawRect(l, t, l + 19 * GEAR_S, t + 23 * GEAR_S, p);
        }
    }

    // ------------------------------------------------------------------------------------------ keys

    private final java.util.HashMap<Integer, Long> downTimes = new java.util.HashMap<>();
    private int logged;

    private static boolean isDpad(int code) {
        return code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN
                || code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT;
    }

    private void send(int action, int code) {
        try {
            long now = android.os.SystemClock.uptimeMillis();
            KeyEvent ev;
            if (isDpad(code)) {
                // The arrows already work this way, so leave them exactly as they were.
                ev = new KeyEvent(now, now, action, code, 0);
            } else {
                // Letters, Enter, Shift, Ctrl and custom keys: build the event like a real keyboard sends it
                // (keyboard source, a device id, the modifier flag). A bare 5-argument KeyEvent has source 0,
                // which the runner can ignore for everything except the arrows.
                long down = now;
                if (action == KeyEvent.ACTION_DOWN) downTimes.put(code, now);
                else if (downTimes.containsKey(code)) down = downTimes.remove(code);
                int meta = 0;
                if (action == KeyEvent.ACTION_DOWN) {
                    if (code == KeyEvent.KEYCODE_SHIFT_LEFT) meta = KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON;
                    else if (code == KeyEvent.KEYCODE_CTRL_LEFT) meta = KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON;
                    else if (code == KeyEvent.KEYCODE_ALT_LEFT) meta = KeyEvent.META_ALT_ON | KeyEvent.META_ALT_LEFT_ON;
                }
                ev = new KeyEvent(down, now, action, code, 0, meta,
                        android.view.KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                        KeyEvent.FLAG_FROM_SYSTEM, android.view.InputDevice.SOURCE_KEYBOARD);
            }
            // Let RunnerActivity see synthetic input before it reaches GameMaker.
            boolean used = act.dispatchKeyEvent(ev);
            if (logged < 8) { // first few keys only: shows in Logs whether the runner took them
                logged++;
                CrashLog.note(act, "pad key " + KeyEvent.keyCodeToString(code)
                        + (action == KeyEvent.ACTION_DOWN ? " down" : " up") + " -> " + (used ? "taken" : "NOT taken"));
            }
        } catch (Throwable t) {
            if (logged < 8) { logged++; CrashLog.note(act, "pad key failed: " + t); }
        }
    }

    private void key(PadLayout.Btn b, int action) {
        send(action, b.key);
        if (b.alt != 0) send(action, b.alt);
    }

    void releaseAll() {
        for (PadLayout.Btn b : lay.btns) {
            if (b.down) key(b, KeyEvent.ACTION_UP);
            b.down = false;
            b.ptr = -1;
        }
        for (int i = 0; i < 4; i++) if (dir[i]) { send(KeyEvent.ACTION_UP, DIR_KEYS[i]); dir[i] = false; }
        joyId = -1;
        gearId = -1;
        dragId = -1;
        invalidate();
    }

    // ------------------------------------------------------------------------------------------ touch

    @Override public boolean onTouchEvent(MotionEvent ev) {
        if (getHeight() <= 0) return true;
        int act = ev.getActionMasked();
        float u = u();
        switch (act) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                int i = ev.getActionIndex();
                down(ev.getPointerId(i), ev.getX(i) / u, ev.getY(i) / u);
                break;
            }
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < ev.getPointerCount(); i++) move(ev.getPointerId(i), ev.getX(i) / u, ev.getY(i) / u);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                up(ev.getPointerId(ev.getActionIndex()));
                break;
            case MotionEvent.ACTION_CANCEL:
                releaseAll();
                break;
            default:
                break;
        }
        invalidate();
        return true;
    }

    private void down(int id, float x, float y) {
        if (hitGear(x, y) && gearId < 0) { gearId = id; return; }
        if (editing) { editDown(id, x, y); return; }
        if (lay.hidden) return;
        for (int i = lay.btns.size() - 1; i >= 0; i--) {
            PadLayout.Btn b = lay.btns.get(i);
            if (b.ptr < 0 && hitBtn(b, x, y)) {
                b.ptr = id;
                b.down = true;
                key(b, KeyEvent.ACTION_DOWN);
                return;
            }
        }
        if (joyId >= 0) return;
        if (lay.joyType == PadLayout.JOY_FIXED) {
            if (hitJoyHome(x, y)) { joyId = id; moveStick(x, y); }
        } else if (x < guiW() / 2f && y > PadLayout.GUI_H / 3f) {
            joyId = id;
            baseX = x; baseY = y; stickX = x; stickY = y;
            moveStick(x, y);
        }
    }

    private void move(int id, float x, float y) {
        if (editing) { editMove(id, x, y); return; }
        if (id == joyId) moveStick(x, y);
    }

    private void up(int id) {
        if (id == gearId) {
            gearId = -1;
            showMenu();
            return;
        }
        if (editing) { if (id == dragId) dragId = -1; return; }
        for (PadLayout.Btn b : lay.btns) {
            if (b.ptr == id) { key(b, KeyEvent.ACTION_UP); b.down = false; b.ptr = -1; }
        }
        if (id == joyId) {
            for (int i = 0; i < 4; i++) if (dir[i]) { send(KeyEvent.ACTION_UP, DIR_KEYS[i]); dir[i] = false; }
            joyId = -1;
            stickX = lay.joyType == PadLayout.JOY_FIXED ? homeX() : baseX;
            stickY = lay.joyType == PadLayout.JOY_FIXED ? homeY() : baseY;
        }
    }

    // Kristal's rules: the stick follows the finger up to radius (= base diagonal / 3); directions start after
    // half of that; eight directions (22.5 degree borders).
    private void moveStick(float x, float y) {
        boolean fixed = lay.joyType == PadLayout.JOY_FIXED;
        float cx = fixed ? homeX() : baseX, cy = fixed ? homeY() : baseY;
        float dx = x - cx, dy = y - cy;
        double dist = Math.sqrt(dx * dx + dy * dy);
        double angle = Math.toDegrees(Math.atan2(-dy, dx));
        if (angle < 0) angle += 360;
        float radius = radius();
        if (dist > radius) {
            stickX = cx + (float) Math.cos(Math.toRadians(angle)) * radius;
            stickY = cy - (float) Math.sin(Math.toRadians(angle)) * radius;
        } else { stickX = x; stickY = y; }
        boolean[] now = new boolean[4];
        if (dist > 0.5f * radius) {
            now[0] = angle < 67.5 || angle > 292.5;
            now[1] = angle > 22.5 && angle < 157.5;
            now[2] = angle > 112.5 && angle < 247.5;
            now[3] = angle > 202.5 && angle < 337.5;
        }
        for (int i = 0; i < 4; i++) {
            if (now[i] != dir[i]) { send(now[i] ? KeyEvent.ACTION_DOWN : KeyEvent.ACTION_UP, DIR_KEYS[i]); dir[i] = now[i]; }
        }
    }

    // ------------------------------------------------------------------------------------------ editing

    private void editDown(int id, float x, float y) {
        if (dragId >= 0) return;
        selBtn = null;
        selJoy = false;
        for (int i = lay.btns.size() - 1; i >= 0; i--) {
            PadLayout.Btn b = lay.btns.get(i);
            if (hitBtn(b, x, y)) {
                selBtn = b;
                dragId = id;
                dragDx = bx(b) - x; dragDy = by(b) - y;
                break;
            }
        }
        if (selBtn == null && lay.joyType == PadLayout.JOY_FIXED && hitJoyHome(x, y)) {
            selJoy = true;
            dragId = id;
            dragDx = homeX() - x; dragDy = homeY() - y;
        }
        refreshBar();
    }

    private void editMove(int id, float x, float y) {
        if (id != dragId) return;
        float gw = guiW();
        float nx = Math.max(0f, Math.min(gw, x + dragDx)), ny = Math.max(0f, Math.min(PadLayout.GUI_H, y + dragDy));
        if (selBtn != null) { selBtn.fx = nx / gw; selBtn.fy = ny / PadLayout.GUI_H; }
        else if (selJoy) { lay.joyFx = nx / gw; lay.joyFy = ny / PadLayout.GUI_H; stickX = nx; stickY = ny; }
    }

    private void startEditing() {
        releaseAll();
        editBackup = lay.copy();
        lay.hidden = false;
        editing = true;
        selBtn = null;
        selJoy = false;
        bar.setVisibility(View.VISIBLE);
        refreshBar();
        invalidate();
    }

    private void stopEditing(boolean keep) {
        if (!keep && editBackup != null) lay = editBackup;
        editBackup = null;
        editing = false;
        selBtn = null;
        selJoy = false;
        bar.setVisibility(View.GONE);
        if (keep) {
            if (lay.save(act, profile)) toast("Saved for " + modName);
            else toast("Could not save the layout");
        }
        invalidate();
    }

    private void refreshBar() {
        boolean any = selBtn != null || selJoy;
        barHint.setText(any
                ? (selJoy ? "Joystick selected" : "Button " + PadLayout.Keys.face(selBtn.label) + " selected") + " - drag to move"
                : "Drag a button to move it. Tap one to change it.");
        btnKey.setEnabled(selBtn != null);
        btnKey.setAlpha(selBtn != null ? 1f : 0.4f);
        btnDelete.setEnabled(selBtn != null);
        btnDelete.setAlpha(selBtn != null ? 1f : 0.4f);
        btnMinus.setAlpha(any ? 1f : 0.4f);
        btnPlus.setAlpha(any ? 1f : 0.4f);
    }

    private void resize(float delta) {
        if (selBtn != null) selBtn.scale = Math.max(0.4f, Math.min(2.5f, selBtn.scale + delta));
        else if (selJoy) lay.joyScale = Math.max(0.4f, Math.min(2.5f, lay.joyScale + delta));
        invalidate();
    }

    private void pickKey(final boolean addNew) {
        AlertDialog.Builder d = new AlertDialog.Builder(act)
                .setTitle(addNew ? "New button: which key?" : "Which key should this button press?")
                .setItems(PadLayout.Keys.NAMES, (dlg, which) -> {
                    int code = PadLayout.Keys.CODES[which];
                    if (addNew) {
                        PadLayout.Btn b = PadLayout.custom(code, 0.5f, 0.5f);
                        lay.btns.add(b);
                        selBtn = b;
                        selJoy = false;
                    } else if (selBtn != null) {
                        selBtn.key = code;
                        selBtn.alt = 0;
                        selBtn.label = PadLayout.Keys.label(code);
                        selBtn.art = PadLayout.ART_BLANK; // the picture of Z / X / C shows a letter, so use the blank one
                    }
                    refreshBar();
                    invalidate();
                })
                .setNegativeButton("Cancel", null);
        d.show();
    }

    // ------------------------------------------------------------------------------------------ menu + toolbar

    private void toast(String s) {
        try { Toast.makeText(act, s, Toast.LENGTH_SHORT).show(); } catch (Throwable ignored) { }
    }

    private void showMenu() {
        releaseAll();
        final boolean own = PadLayout.hasOwn(act, profile);
        final String joy = "Joystick: " + (lay.joyType == PadLayout.JOY_FLOATING ? "floating (tap to make it fixed)" : "fixed (tap to make it floating)");
        final String[] items = {
                editing ? "Done editing (save)" : "Edit layout",
                "Add a button",
                joy,
                lay.hidden ? "Show the controls" : "Hide the controls",
                "Use this layout for all mods",
                own ? "Reset this mod's layout" : "Reset layout",
                "Close"};
        new AlertDialog.Builder(act)
                .setTitle("Touch controls - " + modName)
                .setItems(items, (d, w) -> {
                    switch (w) {
                        case 0:
                            if (editing) stopEditing(true); else startEditing();
                            break;
                        case 1:
                            if (!editing) startEditing();
                            pickKey(true);
                            break;
                        case 2:
                            lay.joyType = lay.joyType == PadLayout.JOY_FLOATING ? PadLayout.JOY_FIXED : PadLayout.JOY_FLOATING;
                            stickX = homeX(); stickY = homeY();
                            lay.save(act, profile);
                            break;
                        case 3:
                            lay.hidden = !lay.hidden;
                            lay.save(act, profile);
                            break;
                        case 4: {
                            boolean ok = lay.save(act, "default");
                            toast(ok ? "Saved as the default for all mods" : "Could not save the layout");
                            break;
                        }
                        case 5:
                            PadLayout.delete(act, profile);
                            lay = PadLayout.load(act, profile, getHeight() > 0 ? (float) getWidth() / getHeight() : aspectGuess(act));
                            if (editing) { editBackup = lay.copy(); selBtn = null; selJoy = false; refreshBar(); }
                            toast("Layout reset");
                            break;
                        default:
                            break;
                    }
                    invalidate();
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private TextView barButton(String label, final Runnable r) {
        TextView t = new TextView(act);
        t.setText(label);
        t.setTextColor(Color.WHITE);
        t.setTextSize(14);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(12), dp(8), dp(12), dp(8));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(6));
        g.setColor(Color.argb(200, 60, 60, 60));
        g.setStroke(dp(1), Color.WHITE);
        t.setBackground(g);
        t.setOnClickListener(v -> r.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(3), 0, dp(3), 0);
        t.setLayoutParams(lp);
        return t;
    }

    private void buildBar() {
        bar = new LinearLayout(act);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setGravity(Gravity.CENTER_HORIZONTAL);
        bar.setPadding(dp(8), dp(6), dp(8), dp(6));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(190, 0, 0, 0));
        bg.setCornerRadius(dp(8));
        bar.setBackground(bg);
        barHint = new TextView(act);
        barHint.setTextColor(Color.WHITE);
        barHint.setTextSize(12);
        barHint.setGravity(Gravity.CENTER);
        bar.addView(barHint);
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        btnKey = barButton("Key", () -> { if (selBtn != null) pickKey(false); });
        btnMinus = barButton("-", () -> resize(-0.1f));
        btnPlus = barButton("+", () -> resize(0.1f));
        btnDelete = barButton("Delete", () -> {
            if (selBtn != null) { lay.btns.remove(selBtn); selBtn = null; refreshBar(); invalidate(); }
        });
        row.addView(btnKey);
        row.addView(btnMinus);
        row.addView(btnPlus);
        row.addView(barButton("Add", () -> pickKey(true)));
        row.addView(btnDelete);
        row.addView(barButton("Cancel", () -> stopEditing(false)));
        row.addView(barButton("Done", () -> stopEditing(true)));
        bar.addView(row);
        bar.setVisibility(View.GONE);
    }

    /** Put the editing toolbar into the same layer as this view. */
    void addBarTo(FrameLayout root) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        lp.setMargins(0, dp(6), 0, 0);
        root.addView(bar, lp);
    }
}
