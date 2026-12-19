/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.WallpaperManager;
import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.ParcelFileDescriptor;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.util.Log;

import com.loxy.common.LoxyCanvasLayout;
import com.loxy.common.LoxyCanvasRenderer;
import com.loxy.common.LoxyCanvasStore;
import com.loxy.common.LoxyClockFace;
import com.loxy.common.LoxyKeys;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Item 142 / 188 (16 Dec): the saved lock screens of the lock screen gallery ({@link LoxyLockGalleryActivity}).
 *
 * <p>A lock screen is everything that makes one: the layout document (clock, date, widgets, LED, shortcuts; the lock
 * AND the AOD page, LoxyCanvasStore), the lock wallpaper (a copy of the file; none = the same as the home screen's),
 * the AOD style and the clock glass. The list is in Settings.Secure {@link #KEY_LIST} (no pictures), the wallpaper
 * copies in this app's files ("kilit_galeri/"). Wearing another one first stores the one being worn (edits made in
 * the editor since stay with their card, like iOS). Main thread for nothing here: every method may block on disk.
 */
final class LoxyLockGallery {
    private static final String TAG = "LoxyLockGallery";
    static final String KEY_LIST = "loxy_kilit_galeri";
    static final String KEY_WORN = "loxy_kilit_galeri_secili";
    private static final String DIR = "kilit_galeri";
    static final int MAX = 12;

    static final class Entry {
        String id;
        String name;
        String canvas;
        String aodStyle;
        String clockGlass;
        /** File name of the wallpaper copy in {@link #DIR}, "" = the home screen's wallpaper. */
        String wall = "";

        JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("ad", name);
            o.put("canvas", canvas);
            if (aodStyle != null) o.put("aod", aodStyle);
            if (clockGlass != null) o.put("cam", clockGlass);
            o.put("duvar", wall);
            return o;
        }

        static Entry fromJson(JSONObject o) {
            Entry e = new Entry();
            e.id = o.optString("id", UUID.randomUUID().toString());
            e.name = o.optString("ad", "");
            e.canvas = o.optString("canvas", null);
            e.aodStyle = o.has("aod") ? o.optString("aod") : null;
            e.clockGlass = o.has("cam") ? o.optString("cam") : null;
            e.wall = o.optString("duvar", "");
            return e;
        }
    }

    private LoxyLockGallery() {}

    /** The saved lock screens; the first call makes one from the lock screen being worn. */
    static List<Entry> load(Context c) {
        List<Entry> out = new ArrayList<>();
        String raw = Settings.Secure.getString(c.getContentResolver(), KEY_LIST);
        if (raw != null && !raw.isEmpty()) {
            try {
                JSONArray a = new JSONArray(raw);
                for (int i = 0; i < a.length(); i++) {
                    Entry e = Entry.fromJson(a.getJSONObject(i));
                    if (e.canvas != null) out.add(e);
                }
            } catch (JSONException e) {
                Log.w(TAG, "Gallery list unreadable, starting again", e);
                out.clear();
            }
        }
        if (out.isEmpty()) {
            Entry e = snapshot(c, null);
            e.name = name(c, 1);
            out.add(e);
            save(c, out);
            Settings.Secure.putString(c.getContentResolver(), KEY_WORN, e.id);
        }
        return out;
    }

    static void save(Context c, List<Entry> list) {
        JSONArray a = new JSONArray();
        try {
            for (Entry e : list) a.put(e.toJson());
        } catch (JSONException e) {
            Log.w(TAG, "Gallery not stored", e);
            return;
        }
        Settings.Secure.putString(c.getContentResolver(), KEY_LIST, a.toString());
    }

    static String worn(Context c) {
        return Settings.Secure.getString(c.getContentResolver(), KEY_WORN);
    }

    static String name(Context c, int n) {
        return "Kilit ekranı " + n;
    }

    /** The lock screen being worn now, into [into] (a new entry when null). */
    static Entry snapshot(Context c, Entry into) {
        ContentResolver cr = c.getContentResolver();
        Entry e = into != null ? into : new Entry();
        if (e.id == null) e.id = UUID.randomUUID().toString();
        e.canvas = LoxyCanvasStore.read(cr).toJson();
        e.aodStyle = Settings.Secure.getString(cr, LoxyKeys.AOD_STYLE);
        e.clockGlass = Settings.Secure.getString(cr, LoxyKeys.CLOCK_GLASS);
        File old = e.wall.isEmpty() ? null : new File(dir(c), e.wall);
        String wall = "";
        WallpaperManager wm = WallpaperManager.getInstance(c);
        // only a lock screen with its own (still) wallpaper has a file; otherwise it wears the home screen's
        try (ParcelFileDescriptor pfd = wm.getWallpaperFile(WallpaperManager.FLAG_LOCK)) {
            if (pfd != null) {
                String n = e.id + ".duvar";
                File tmp = new File(dir(c), n + ".yeni");
                try (InputStream in = new FileInputStream(pfd.getFileDescriptor());
                        OutputStream out = new FileOutputStream(tmp)) {
                    copy(in, out);
                }
                File f = new File(dir(c), n);
                if (tmp.renameTo(f)) wall = n;
            }
        } catch (IOException | RuntimeException ex) {
            Log.w(TAG, "Lock wallpaper not copied", ex);
            wall = e.wall; // keep what the card had
        }
        if (old != null && !wall.equals(e.wall) && old.exists()) old.delete();
        e.wall = wall;
        return e;
    }

    /** Wears [e]: the layout document (and what SystemUI reads from the old keys), the AOD keys, the wallpaper. */
    static boolean wear(Context c, Entry e) {
        ContentResolver cr = c.getContentResolver();
        LoxyCanvasLayout l = LoxyCanvasLayout.parse(e.canvas);
        if (!LoxyCanvasStore.write(cr, l)) return false;
        LoxyCanvasStore.mirrorLegacy(cr, l);
        if (e.aodStyle != null) Settings.Secure.putString(cr, LoxyKeys.AOD_STYLE, e.aodStyle);
        if (e.clockGlass != null) Settings.Secure.putString(cr, LoxyKeys.CLOCK_GLASS, e.clockGlass);
        WallpaperManager wm = WallpaperManager.getInstance(c);
        File f = e.wall.isEmpty() ? null : new File(dir(c), e.wall);
        try {
            if (f != null && f.exists()) {
                try (InputStream in = new FileInputStream(f)) {
                    wm.setStream(in, null, true, WallpaperManager.FLAG_LOCK);
                }
            } else {
                // no wallpaper of its own: the lock screen wears the home screen's
                wm.clear(WallpaperManager.FLAG_LOCK);
            }
        } catch (IOException | RuntimeException ex) {
            Log.w(TAG, "Lock wallpaper not set", ex);
        }
        Settings.Secure.putString(cr, KEY_WORN, e.id);
        return true;
    }

    static void delete(Context c, Entry e) {
        if (!e.wall.isEmpty()) new File(dir(c), e.wall).delete();
    }

    private static File dir(Context c) {
        File d = new File(c.getFilesDir(), DIR);
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] b = new byte[64 * 1024];
        int n;
        while ((n = in.read(b)) > 0) out.write(b, 0, n);
    }

    // ------------------------------------------------------------------ the picture of a card

    /**
     * The lock screen of [e] as a picture of [w] x [h] px (a screen of [screenW] x [screenH] scaled down): its
     * wallpaper, its clock (the same LoxyClockFace the lock screen draws) and what LoxyCanvasRenderer draws (date,
     * LED, text, shortcuts, battery). Widgets and notifications are hosted views on the phone; they are left out.
     */
    static Bitmap picture(Context c, Entry e, int w, int h, int screenW, int screenH) {
        Bitmap out = Bitmap.createBitmap(Math.max(1, w), Math.max(1, h), Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        cv.drawColor(0xFF000000);
        float s = w / (float) screenW;
        Bitmap wall = wallpaper(c, e, Math.max(1, w), Math.max(1, h));
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        if (wall != null) {
            Matrix m = new Matrix();
            float k = Math.max(w / (float) wall.getWidth(), h / (float) wall.getHeight());
            m.setScale(k, k);
            m.postTranslate((w - wall.getWidth() * k) / 2f, (h - wall.getHeight() * k) / 2f);
            cv.drawBitmap(wall, m, p);
        }
        cv.save();
        cv.scale(s, s);
        float density = c.getResources().getDisplayMetrics().density;
        int bars = 0;
        int id = c.getResources().getIdentifier("status_bar_height", "dimen", "android");
        if (id != 0) bars = c.getResources().getDimensionPixelSize(id);
        Rect area = new Rect(0, LoxyCanvasRenderer.canvasTop(bars, 0, density), screenW, screenH);
        LoxyCanvasLayout l = LoxyCanvasLayout.parse(e.canvas);
        long now = System.currentTimeMillis();
        try {
            LoxyClockFace face = new LoxyClockFace();
            LoxyClockFace.Env env = new LoxyClockFace.Env();
            env.density = density;
            env.system24 = DateFormat.is24HourFormat(c);
            env.screenW = screenW;
            env.screenH = screenH;
            RectF r = new RectF();
            for (LoxyCanvasLayout.Element el : l.canvas(LoxyCanvasLayout.LOCK)) {
                if (!LoxyCanvasLayout.CLOCK.equals(el.type)) continue;
                LoxyCanvasRenderer.cellRect(el, area, LoxyCanvasLayout.LOCK, r);
                LoxyClockFace.Style st = LoxyClockFace.Style.fromProps(el.props);
                int save = cv.saveLayerAlpha(r.left - 24 * density, r.top - 24 * density, r.right + 24 * density,
                        r.bottom + 24 * density, Math.round(255 * Math.max(0.1f, Math.min(1f, el.alpha))));
                face.draw(cv, r, now, st, env, el.align != null ? el.align : "center");
                cv.restoreToCount(save);
            }
            LoxyCanvasRenderer.State st = new LoxyCanvasRenderer.State();
            st.density = density;
            st.now = now;
            new LoxyCanvasRenderer().draw(cv, l, LoxyCanvasLayout.LOCK, area, st);
        } catch (RuntimeException ex) {
            Log.w(TAG, "Card picture incomplete", ex);
        }
        cv.restore();
        if (wall != null) wall.recycle();
        return out;
    }

    /** [e]'s wallpaper decoded near [w] x [h] (its copy, else the home screen's), null when none can be read. */
    private static Bitmap wallpaper(Context c, Entry e, int w, int h) {
        File f = e.wall.isEmpty() ? null : new File(dir(c), e.wall);
        try {
            if (f != null && f.exists()) {
                try (ParcelFileDescriptor pfd = ParcelFileDescriptor.open(f,
                        ParcelFileDescriptor.MODE_READ_ONLY)) {
                    return decode(pfd, w, h);
                }
            }
            try (ParcelFileDescriptor pfd = WallpaperManager.getInstance(c)
                    .getWallpaperFile(WallpaperManager.FLAG_SYSTEM)) {
                if (pfd != null) return decode(pfd, w, h);
            }
            // a live wallpaper: its still picture
            android.graphics.drawable.Drawable d = WallpaperManager.getInstance(c).getDrawable();
            if (d == null) return null;
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, w, h);
            d.draw(new Canvas(b));
            return b;
        } catch (IOException | RuntimeException ex) {
            Log.w(TAG, "Wallpaper unreadable", ex);
            return null;
        }
    }

    /** decodeFileDescriptor leaves the position where it was, so one descriptor serves both passes. */
    private static Bitmap decode(ParcelFileDescriptor pfd, int w, int h) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFileDescriptor(pfd.getFileDescriptor(), null, o);
        int sample = 1;
        while (o.outWidth / (sample * 2) >= w && o.outHeight / (sample * 2) >= h) sample *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = sample;
        return BitmapFactory.decodeFileDescriptor(pfd.getFileDescriptor(), null, o2);
    }
}
