/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.WallpaperManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Real data for the icon, motion and capsule previews of Loxy UI (no fake data, §8d): the
 * launchable apps with their icon LAYERS kept apart (background, foreground, monochrome glyph),
 * the current home wallpaper and one shared blurred copy of it (the "frost" texture every glass
 * icon samples from its own position, LOXY_SIMGE_VE_ANIMASYON_SARTNAMESI.md §1.4).
 *
 * <p>Loaded once per process on a worker thread; views register a listener and redraw when the
 * data arrives.
 */
final class LoxyIconAssets {
    private LoxyIconAssets() {}

    /** One launchable app. Bitmaps are square and full bleed (adaptive icon extent). */
    static final class Icon {
        String pkg;
        String label;
        /** Background layer; null for a legacy (non adaptive) icon. */
        Bitmap back;
        /** Foreground layer, or the legacy icon inset on a transparent square. */
        Bitmap fore;
        /** Monochrome glyph (Android 13 themed icon layer), else the foreground's silhouette. */
        Bitmap glyph;
        boolean hasMono;
        /** Back + fore merged (the icon as the app ships it). */
        Bitmap flat;
        /** Average colour of the icon (chromatic shadow, capsule tint). */
        int color;
    }

    interface Listener {
        void onAssetsReady();
    }

    private static final int MAX_ICONS = 16;
    private static final Object LOCK = new Object();
    private static volatile List<Icon> sIcons;
    private static volatile Bitmap sWall;
    private static boolean sLoading;
    private static final List<Listener> sWaiting = new ArrayList<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static Bitmap sBlurSrc;
    /** One blurred copy per pass count (1..5), made on first use. */
    private static final Bitmap[] sBlur = new Bitmap[6];

    /** The loaded icons (empty until ready, never null). */
    static List<Icon> icons() {
        List<Icon> l = sIcons;
        return l != null ? l : Collections.emptyList();
    }

    /** The home wallpaper scaled to at most 640 px tall, or null. */
    static Bitmap wallpaper() {
        return sWall;
    }

    static boolean ready() {
        return sIcons != null;
    }

    /** Finds a loaded icon by package. */
    static Icon find(String pkg) {
        for (Icon i : icons()) {
            if (i.pkg.equals(pkg)) return i;
        }
        return null;
    }

    /**
     * The shared blurred wallpaper. {@code frost} 0..100 picks the number of dual-filter
     * passes (down-sample by two, then up-sample by two: the dual Kawase idea, no Gaussian).
     */
    static Bitmap blurredWallpaper(int frost) {
        Bitmap src = sWall;
        if (src == null) return null;
        int passes = 1 + Math.round(Math.max(0, Math.min(100, frost)) / 100f * 4f);
        synchronized (LOCK) {
            if (sBlurSrc != src) {
                java.util.Arrays.fill(sBlur, null);
                sBlurSrc = src;
            }
            if (sBlur[passes] != null) return sBlur[passes];
            Bitmap b = src;
            List<int[]> sizes = new ArrayList<>();
            for (int i = 0; i < passes; i++) {
                sizes.add(new int[] {b.getWidth(), b.getHeight()});
                b = Bitmap.createScaledBitmap(b, Math.max(2, b.getWidth() / 2),
                        Math.max(2, b.getHeight() / 2), true);
            }
            for (int i = sizes.size() - 1; i >= 0; i--) {
                b = Bitmap.createScaledBitmap(b, sizes.get(i)[0], sizes.get(i)[1], true);
            }
            sBlur[passes] = b;
            return b;
        }
    }

    /** Icon pack the loaded glyphs come from ("" = none). */
    private static String sPack = "";

    /**
     * Starts loading (once, or again when the icon pack changed) and calls {@code l} on the
     * main thread when the data is there.
     */
    static void ensure(Context context, Listener l) {
        final String pack = currentPack(context);
        synchronized (LOCK) {
            if (sIcons != null && pack.equals(sPack)) return;
            if (l != null && !sWaiting.contains(l)) sWaiting.add(l);
            if (sLoading) return;
            sLoading = true;
        }
        final Context app = context.getApplicationContext();
        final int px = Math.round(64 * app.getResources().getDisplayMetrics().density);
        new Thread(() -> {
            List<Icon> icons = load(app, px);
            applyPack(app, pack, icons, px);
            Bitmap wall = loadWallpaper(app);
            final List<Listener> notify;
            synchronized (LOCK) {
                sWall = wall;
                sIcons = icons;
                sPack = pack;
                sLoading = false;
                notify = new ArrayList<>(sWaiting);
                sWaiting.clear();
            }
            MAIN.post(() -> {
                for (Listener x : notify) x.onAssetsReady();
            });
        }, "LoxyIconAssets").start();
    }

    static void remove(Listener l) {
        synchronized (LOCK) {
            sWaiting.remove(l);
        }
    }

    // ------------------------------------------------------------------ loading
    private static List<Icon> load(Context ctx, int px) {
        List<Icon> out = new ArrayList<>();
        try {
            PackageManager pm = ctx.getPackageManager();
            Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> list = pm.queryIntentActivities(main, 0);
            final Collator col = Collator.getInstance(Locale.getDefault());
            List<Object[]> labelled = new ArrayList<>();
            for (ResolveInfo ri : list) {
                if (ri.activityInfo == null) continue;
                labelled.add(new Object[] {ri.loadLabel(pm).toString(), ri});
            }
            labelled.sort((a, b) -> col.compare((String) a[0], (String) b[0]));
            List<String> seen = new ArrayList<>();
            for (Object[] o : labelled) {
                if (out.size() >= MAX_ICONS) break;
                ResolveInfo ri = (ResolveInfo) o[1];
                if (seen.contains(ri.activityInfo.packageName)) continue;
                seen.add(ri.activityInfo.packageName);
                Drawable d = ri.loadIcon(pm);
                if (d == null) continue;
                Icon icon = new Icon();
                icon.pkg = ri.activityInfo.packageName;
                icon.label = (String) o[0];
                layers(icon, d, px);
                out.add(icon);
            }
        } catch (RuntimeException ignored) {
            // no icons: the previews draw an empty, correct scene
        }
        return out;
    }

    /** Splits an icon into its layers (see {@link Icon}). */
    static void layers(Icon icon, Drawable d, int px) {
        int ext = px / 4; // adaptive layers are 108 dp for a 72 dp mask: draw them full bleed
        if (d instanceof AdaptiveIconDrawable) {
            AdaptiveIconDrawable a = (AdaptiveIconDrawable) d;
            if (a.getBackground() != null) {
                icon.back = render(a.getBackground(), px, ext);
            }
            if (a.getForeground() != null) {
                icon.fore = render(a.getForeground(), px, ext);
            }
            Drawable mono = a.getMonochrome();
            if (mono != null) {
                icon.glyph = render(mono, px, ext);
                icon.hasMono = true;
            }
        } else {
            Bitmap b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
            int in = px / 7;
            d.setBounds(in, in, px - in, px - in);
            d.draw(new Canvas(b));
            icon.fore = b;
        }
        if (icon.fore == null) icon.fore = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        if (icon.glyph == null) icon.glyph = icon.fore.extractAlpha();
        icon.flat = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(icon.flat);
        if (icon.back != null) {
            c.drawBitmap(icon.back, 0, 0, null);
        } else {
            c.drawColor(Color.WHITE);
        }
        c.drawBitmap(icon.fore, 0, 0, null);
        Bitmap one = Bitmap.createScaledBitmap(icon.flat, 1, 1, true);
        icon.color = one.getPixel(0, 0) | 0xFF000000;
    }

    // ------------------------------------------------------------------ icon pack
    private static String currentPack(Context ctx) {
        try {
            String p = com.loxy.common.LoxyKeys.getString(ctx.getContentResolver(),
                    com.loxy.common.LoxyKeys.ICON_PACK, "");
            // "loxy" is Launcher3's built-in set (not a package): previews keep app glyphs.
            return "loxy".equals(p) ? "" : p;
        } catch (RuntimeException e) {
            return "";
        }
    }

    /**
     * Glyphs from a standard ADW / Nova icon pack (appfilter.xml: ComponentInfo{pkg/cls} ->
     * drawable), e.g. the bundled Lawnicons. The pack glyph replaces the monochrome layer, as in
     * the launcher's glyph order (spec §1.1: monochrome layer, pack glyph, silhouette).
     */
    private static void applyPack(Context ctx, String pack, List<Icon> icons, int px) {
        if (pack.isEmpty() || icons.isEmpty()) return;
        try {
            PackageManager pm = ctx.getPackageManager();
            android.content.res.Resources res = pm.getResourcesForApplication(pack);
            int xml = res.getIdentifier("appfilter", "xml", pack);
            if (xml == 0) return;
            java.util.Map<String, String> map = new java.util.HashMap<>();
            try (android.content.res.XmlResourceParser p = res.getXml(xml)) {
                int ev;
                while ((ev = p.next()) != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                    if (ev != org.xmlpull.v1.XmlPullParser.START_TAG || !"item".equals(p.getName())) {
                        continue;
                    }
                    String comp = p.getAttributeValue(null, "component");
                    String draw = p.getAttributeValue(null, "drawable");
                    if (comp == null || draw == null) continue;
                    int a = comp.indexOf('{'), b = comp.indexOf('/');
                    if (a < 0 || b < a) continue;
                    map.putIfAbsent(comp.substring(a + 1, b), draw);
                }
            }
            for (Icon icon : icons) {
                String name = map.get(icon.pkg);
                if (name == null) continue;
                int id = res.getIdentifier(name, "drawable", pack);
                if (id == 0) continue;
                Drawable d = res.getDrawable(id, null);
                if (d == null) continue;
                Bitmap b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
                int in = px / 6;
                d.setBounds(in, in, px - in, px - in);
                d.draw(new Canvas(b));
                icon.glyph = b;
                icon.hasMono = true;
            }
        } catch (PackageManager.NameNotFoundException | RuntimeException
                | org.xmlpull.v1.XmlPullParserException | java.io.IOException e) {
            // pack missing or unreadable: keep the apps' own glyphs
        }
    }

    private static Bitmap render(Drawable d, int px, int ext) {
        Bitmap b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        d.setBounds(-ext, -ext, px + ext, px + ext);
        d.draw(new Canvas(b));
        return b;
    }

    private static Bitmap loadWallpaper(Context ctx) {
        try {
            WallpaperManager wm = WallpaperManager.getInstance(ctx);
            Drawable d = wm.getDrawable(WallpaperManager.FLAG_SYSTEM);
            if (d == null) return null;
            int iw = Math.max(1, d.getIntrinsicWidth()), ih = Math.max(1, d.getIntrinsicHeight());
            float sc = Math.min(1f, 640f / ih);
            int w = Math.max(1, Math.round(iw * sc)), h = Math.max(1, Math.round(ih * sc));
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, w, h);
            d.draw(new Canvas(b));
            return b;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
