/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.ContentResolver;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.provider.Settings;
import android.text.TextUtils;

import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyIconColors;
import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxySquircle;

import org.json.JSONObject;

import java.util.Collections;
import java.util.Map;

/**
 * Draws one app icon in a Loxy icon mode with the glass parameters of
 * LOXY_SIMGE_VE_ANIMASYON_SARTNAMESI.md §1.2 / §1.3, for the Loxy UI previews.
 *
 * <p>This is a Canvas approximation of the launcher's renderer (§1.4): layer shadow from the
 * foreground silhouette, depth (layer lift), top / bottom rim light along the light angle with a
 * band width from edge definition, inside / outside specular, glass modes that sample ONE shared
 * blurred wallpaper texture at the icon's own screen position with a refraction zoom and
 * chromatic dispersion at the rim, translucency, frost, the system glass intensity and a tilt
 * shimmer.
 * TODO(lead): when the Launcher track lands LoxyCommon's LoxyGlassShader, draw the glass modes
 * through it here so the preview is pixel-identical to the home screen.
 */
final class LoxyIconRenderer {
    /** Every value the renderer reads; {@link #read} fills it from Settings + staged values. */
    static final class Params {
        String mode = "default";
        String bg = "";
        String glyph = "";
        String detail = "";
        boolean glass = true;
        String specular = "auto";
        int hlTop = 60, hlBottom = 35, edgeDef = 50, refraction = 30, refrHeight = 40;
        int dispersion = 15, translucency = 40, frost = 30;
        String shadow = "neutral";
        int shadowAmt = 35, depth = 40, lightAngle = 90, tilt = 0, liquid = 70;
        String shape = "squircle";
        boolean dark;

        Params copy() {
            Params p = new Params();
            p.mode = mode; p.bg = bg; p.glyph = glyph; p.detail = detail; p.glass = glass;
            p.specular = specular; p.hlTop = hlTop; p.hlBottom = hlBottom; p.edgeDef = edgeDef;
            p.refraction = refraction; p.refrHeight = refrHeight; p.dispersion = dispersion;
            p.translucency = translucency; p.frost = frost; p.shadow = shadow;
            p.shadowAmt = shadowAmt; p.depth = depth; p.lightAngle = lightAngle; p.tilt = tilt;
            p.liquid = liquid; p.shape = shape; p.dark = dark;
            return p;
        }
    }

    static Params read(Context ctx, Map<String, Object> staged) {
        if (staged == null) staged = Collections.emptyMap();
        ContentResolver cr = ctx.getContentResolver();
        Params p = new Params();
        p.mode = str(cr, staged, LoxyKeys.ICON_MODE, "duo");
        p.bg = str(cr, staged, LoxyKeys.ICON_COLOR_BG, "");
        p.glyph = str(cr, staged, LoxyKeys.ICON_COLOR_GLYPH, "");
        p.detail = str(cr, staged, LoxyKeys.ICON_COLOR_DETAIL, "");
        p.glass = num(cr, staged, LoxyKeys.ICON_GLASS, 0) != 0;
        p.specular = str(cr, staged, LoxyKeys.ICON_SPECULAR, "auto");
        p.hlTop = num(cr, staged, LoxyKeys.ICON_HL_TOP, 60);
        p.hlBottom = num(cr, staged, LoxyKeys.ICON_HL_BOTTOM, 35);
        p.edgeDef = num(cr, staged, LoxyKeys.ICON_EDGE_DEF, 50);
        p.refraction = num(cr, staged, LoxyKeys.ICON_REFRACTION, 30);
        p.refrHeight = num(cr, staged, LoxyKeys.ICON_REFR_HEIGHT, 40);
        p.dispersion = num(cr, staged, LoxyKeys.ICON_DISPERSION, 15);
        p.translucency = num(cr, staged, LoxyKeys.ICON_TRANSLUCENCY, 40);
        p.frost = num(cr, staged, LoxyKeys.ICON_FROST, 30);
        p.shadow = str(cr, staged, LoxyKeys.ICON_SHADOW, "neutral");
        p.shadowAmt = num(cr, staged, LoxyKeys.ICON_SHADOW_AMT, 35);
        p.depth = num(cr, staged, LoxyKeys.ICON_DEPTH, 40);
        p.lightAngle = num(cr, staged, LoxyKeys.ICON_LIGHT_ANGLE, 90);
        p.tilt = num(cr, staged, LoxyKeys.ICON_TILT, 0);
        p.liquid = num(cr, staged, LoxyKeys.GLASS_LIQUID, 70);
        String shapePkg = str(cr, staged, LoxySecureDataStore.V_SHAPE, "");
        if (TextUtils.isEmpty(shapePkg) || shapePkg.startsWith("loxy_v_")) {
            shapePkg = overlayShape(cr);
        }
        if (cacheMask(ctx, shapePkg)) {
            // 246b: the overlay's own mask (every shape, the new ones too) — the preview draws what the system will
            p.shape = shapePkg;
        } else {
            for (String s : new String[] {"circle", "rounded", "teardrop", "hexagon", "pebble"}) {
                if (shapePkg.endsWith("." + s)) p.shape = s;
            }
        }
        p.dark = (ctx.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        return p;
    }

    private final Context mContext;
    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint mStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect mSrc = new Rect();

    LoxyIconRenderer(Context context) {
        mContext = context;
        mStroke.setStyle(Paint.Style.STROKE);
    }

    /**
     * Draws {@code icon} into {@code r}. {@code screen} is the rect the wallpaper covers in
     * canvas coordinates (glass modes sample it at the icon position); {@code tiltX/Y} -1..1
     * is the device tilt used when {@code p.tilt > 0}.
     */
    void draw(Canvas c, RectF r, LoxyIconAssets.Icon icon, Params p, RectF screen,
            float tiltX, float tiltY) {
        if (icon == null || r.width() < 2) return;
        if ("auto".equals(p.mode)) {
            // item 140: "Otomatik" previews as the launcher draws it in the current theme
            p = p.copy();
            p.mode = p.dark ? "dark" : "default";
        }
        float size = r.width();
        double ang = Math.toRadians(p.lightAngle);
        // Light direction in screen space (90° = from above: the light vector points up).
        float lx = (float) Math.cos(ang), ly = -(float) Math.sin(ang);
        float tilt = p.tilt / 100f;
        float px = tiltX * tilt * size * 0.05f, py = tiltY * tilt * size * 0.05f;
        boolean glassMode = "clear_light".equals(p.mode) || "clear_dark".equals(p.mode);
        float liquid = Math.max(0f, Math.min(1.4f, p.liquid / 70f));

        Path shape = shapePath(r, p.shape);
        int save = c.save();
        c.clipPath(shape);

        // ---- plate (background layer)
        int plate = 0; // 0 = image, else plate colour (for auto specular)
        switch (p.mode) {
            case "dark":
                plate = role("neutral1_900", 0xFF1B1B1F);
                fill(c, r, plate);
                break;
            case "tinted":
                plate = p.dark ? role("neutral1_900", 0xFF1B1B1F) : role("neutral1_10", 0xFFFCFCFF);
                fill(c, r, plate);
                break;
            case "duo":
            case "trio":
                plate = iconColor(p.bg, LoxyIconColors.DEFAULT_BG, true);
                fill(c, r, plate);
                break;
            case "pixel":
                plate = resolve(p.bg, "accent2_600");
                fill(c, r, plate);
                break;
            case "clear_light":
            case "clear_dark":
                drawWallGlass(c, r, screen, p, liquid);
                plate = "clear_dark".equals(p.mode) ? 0xFF202020 : 0xFFE0E0E0;
                break;
            default:
                if (icon.back != null) {
                    drawBitmap(c, icon.back, r, 255);
                } else {
                    fill(c, r, Color.WHITE);
                }
        }

        // ---- layer shadow: the foreground silhouette, blurred and pushed away from the light
        RectF fg = new RectF(r);
        float lift = p.depth / 100f;
        fg.inset(-size * 0.03f * lift, -size * 0.03f * lift);
        fg.offset(lx * size * 0.015f * lift + px, ly * size * 0.015f * lift + py);
        // The colour modes are flat (LoxyGlassShader.Params.flat): no layer shadow, no coat.
        boolean flat = "pixel".equals(p.mode) || "tinted".equals(p.mode) || "duo".equals(p.mode)
                || "trio".equals(p.mode);
        if (!flat && !"none".equals(p.shadow) && p.shadowAmt > 0) {
            float off = size * (0.02f + 0.06f * lift);
            RectF sh = new RectF(fg);
            sh.offset(-lx * off, -ly * off);
            int col = "chromatic".equals(p.shadow)
                    ? LoxyDesign.tint(icon.color, Color.BLACK, 0.45f) : Color.BLACK;
            mPaint.setColorFilter(null);
            mPaint.setMaskFilter(new BlurMaskFilter(Math.max(1f, size * 0.05f),
                    BlurMaskFilter.Blur.NORMAL));
            mPaint.setColor(LoxyDesign.withAlpha(col, 0.7f * p.shadowAmt / 100f));
            drawMask(c, icon.glyph, sh);
            mPaint.setMaskFilter(null);
        }

        // ---- foreground / glyph
        switch (p.mode) {
            case "dark":
                drawBitmap(c, icon.fore, fg, 255);
                break;
            case "tinted":
                tintGlyph(c, icon, fg, p.dark ? role("accent1_200", 0xFFB0C6FF)
                        : role("accent1_600", 0xFF3E5F90));
                break;
            case "duo":
                tintGlyph(c, icon, fg, iconColor(p.glyph, LoxyIconColors.DEFAULT_GLYPH, false));
                break;
            case "pixel":
                tintGlyph(c, icon, fg, p.glyph == null || p.glyph.isEmpty() ? Color.WHITE
                        : resolve(p.glyph, "accent1_100"));
                break;
            case "trio": {
                int detail = iconColor(p.detail, LoxyIconColors.DEFAULT_DETAIL, false);
                // Detail: the ring along the inside of the edge (as the launcher draws it).
                tintGlyph(c, icon, fg, iconColor(p.glyph, LoxyIconColors.DEFAULT_GLYPH, false));
                mStroke.setShader(null);
                mStroke.setMaskFilter(null);
                mStroke.setStrokeWidth(size * 0.07f);
                mStroke.setColor(detail);
                c.drawPath(shape, mStroke);
                break;
            }
            case "clear_light":
                tintGlyph(c, icon, fg, Color.WHITE);
                break;
            case "clear_dark":
                tintGlyph(c, icon, fg, LoxyDesign.tint(Color.WHITE, icon.color, 0.25f));
                break;
            default:
                drawBitmap(c, icon.fore, fg, 255);
                if (p.glass) {
                    // Thin glass coat: a translucent sheen whose strength is the translucency.
                    float a = (0.06f + 0.16f * (1f - p.translucency / 100f)) * liquid;
                    mPaint.setShader(new LinearGradient(r.left, r.top, r.right, r.bottom,
                            LoxyDesign.withAlpha(Color.WHITE, a), LoxyDesign.withAlpha(Color.WHITE, 0f),
                            Shader.TileMode.CLAMP));
                    c.drawRect(r, mPaint);
                    mPaint.setShader(null);
                }
        }

        // ---- tilt shimmer (iOS 26 style; off by default in iOS 27)
        if (tilt > 0f) {
            float sx = r.centerX() + tiltX * size * 0.5f, sy = r.centerY() + tiltY * size * 0.5f;
            mPaint.setShader(new RadialGradient(sx, sy, size * 0.6f,
                    LoxyDesign.withAlpha(Color.WHITE, 0.30f * tilt), 0, Shader.TileMode.CLAMP));
            c.drawRect(r, mPaint);
            mPaint.setShader(null);
        }

        // ---- specular rim light, inside the shape
        String spec = flat ? "off" : p.specular;
        if ("auto".equals(spec)) {
            spec = glassMode || (plate != 0 && luminance(plate) < 0.5f)
                    || (plate == 0 && "default".equals(p.mode) && luminance(icon.color) < 0.45f)
                    ? "outside" : "inside";
        }
        if (!"off".equals(spec)) {
            float band = size * (0.13f - 0.10f * p.edgeDef / 100f);
            float soft = Math.max(0.5f, band * 0.6f * (1f - p.edgeDef / 100f));
            if ("inside".equals(spec)) rim(c, shape, r, lx, ly, band, soft, p, liquid, 1f);
        }
        c.restoreToCount(save);

        // ---- outside specular: the band sits on the rim, mostly outside the shape
        if ("outside".equals(spec)) {
            float band = size * (0.10f - 0.07f * p.edgeDef / 100f);
            float soft = Math.max(0.5f, band * 0.5f * (1f - p.edgeDef / 100f));
            int out = c.save();
            c.clipOutPath(shape);
            rim(c, shape, r, lx, ly, band, soft, p, liquid, 0.8f);
            c.restoreToCount(out);
            // A hairline on the edge itself keeps the outer band attached to the shape.
            rim(c, shape, r, lx, ly, Math.max(1f, size * 0.012f), 0f, p, liquid, 0.6f);
        }

        // ---- chromatic dispersion at the rim (glass modes and the glass coat)
        if (p.dispersion > 0 && (glassMode || ("default".equals(p.mode) && p.glass))) {
            float d = size * 0.012f * p.dispersion / 100f * (1f + Math.abs(p.refraction) / 100f);
            float a = 0.55f * p.dispersion / 100f * liquid;
            mStroke.setMaskFilter(null);
            mStroke.setShader(null);
            mStroke.setStrokeWidth(Math.max(1f, size * 0.02f));
            int s2 = c.save();
            c.translate(-d, 0);
            mStroke.setColor(LoxyDesign.withAlpha(0xFFFF3B30, a));
            c.drawPath(shape, mStroke);
            c.restoreToCount(s2);
            s2 = c.save();
            c.translate(d, 0);
            mStroke.setColor(LoxyDesign.withAlpha(0xFF0A84FF, a));
            c.drawPath(shape, mStroke);
            c.restoreToCount(s2);
        }
    }

    /** Glass plate: the shared blurred wallpaper under the icon, refracted, frosted, tinted. */
    private void drawWallGlass(Canvas c, RectF r, RectF screen, Params p, float liquid) {
        Bitmap sharp = LoxyIconAssets.wallpaper();
        if (sharp == null || screen == null || screen.width() < 1) {
            fill(c, r, "clear_dark".equals(p.mode) ? 0xFF2A2A2A : 0xFFBDBDBD);
        } else {
            // Refraction: the icon acts like a lens; positive values magnify the centre,
            // negative values shrink it. refr_height decides how strong the lens is.
            float lens = 1f + 0.35f * (p.refraction / 100f) * (0.3f + 0.7f * p.refrHeight / 100f);
            RectF src = new RectF(r);
            float cx = r.centerX(), cy = r.centerY();
            src.set(cx - r.width() / 2f / lens, cy - r.height() / 2f / lens,
                    cx + r.width() / 2f / lens, cy + r.height() / 2f / lens);
            sample(c, sharp, screen, src, r, 255);
            int frost = Math.round(Math.min(100, p.frost * liquid));
            Bitmap blur = LoxyIconAssets.blurredWallpaper(frost);
            if (blur != null) {
                sample(c, blur, screen, src, r, Math.round(255 * Math.min(1f,
                        0.35f + 0.65f * frost / 100f)));
            }
        }
        // Body tint: lower translucency = more of the tint, less of the wallpaper.
        float body = (1f - p.translucency / 100f) * 0.5f + 0.08f;
        int tint = "clear_dark".equals(p.mode) ? LoxyDesign.withAlpha(0xFF101010, 0.30f + body)
                : LoxyDesign.withAlpha(Color.BLACK, 0.06f + body * 0.35f);
        fill(c, r, tint);
    }

    /** Draws the part of {@code wall} (covering {@code screen}) under {@code src} into dst. */
    private void sample(Canvas c, Bitmap wall, RectF screen, RectF src, RectF dst, int alpha) {
        float scale = Math.max(screen.width() / wall.getWidth(), screen.height() / wall.getHeight());
        float ox = screen.centerX() - wall.getWidth() * scale / 2f;
        float oy = screen.centerY() - wall.getHeight() * scale / 2f;
        mSrc.set(Math.round((src.left - ox) / scale), Math.round((src.top - oy) / scale),
                Math.round((src.right - ox) / scale), Math.round((src.bottom - oy) / scale));
        mPaint.setColorFilter(null);
        mPaint.setAlpha(alpha);
        c.drawBitmap(wall, mSrc, dst, mPaint);
        mPaint.setAlpha(255);
    }

    /** Top and bottom rim light: a stroke along the shape with a gradient along the light. */
    private void rim(Canvas c, Path shape, RectF r, float lx, float ly, float band, float soft,
            Params p, float liquid, float k) {
        float cx = r.centerX(), cy = r.centerY(), h = r.width() / 2f;
        int top = LoxyDesign.withAlpha(Color.WHITE, Math.min(1f, k * 0.95f * p.hlTop / 100f * liquid));
        int bottom = LoxyDesign.withAlpha(Color.WHITE,
                Math.min(1f, k * 0.75f * p.hlBottom / 100f * liquid));
        int clear = LoxyDesign.withAlpha(Color.WHITE, 0f);
        mStroke.setShader(new LinearGradient(cx + lx * h, cy + ly * h, cx - lx * h, cy - ly * h,
                new int[] {top, clear, clear, bottom}, new float[] {0f, 0.38f, 0.62f, 1f},
                Shader.TileMode.CLAMP));
        mStroke.setStrokeWidth(band);
        mStroke.setMaskFilter(soft > 0.6f ? new BlurMaskFilter(soft, BlurMaskFilter.Blur.NORMAL)
                : null);
        c.drawPath(shape, mStroke);
        mStroke.setShader(null);
        mStroke.setMaskFilter(null);
    }

    private void tintGlyph(Canvas c, LoxyIconAssets.Icon icon, RectF dst, int color) {
        if (icon.glyph == null) return;
        // As the launcher (LoxyGlassIconRenderer.normalizeGlyph): the glyph's ink, centred,
        // its larger side at half the plate, so every app has the same visual size.
        Rect ink = inkBounds(icon.glyph);
        float scale = dst.width() * GLYPH_EXTENT / Math.max(ink.width(), ink.height());
        float gw = ink.width() * scale;
        float gh = ink.height() * scale;
        RectF to = new RectF(dst.centerX() - gw / 2f, dst.centerY() - gh / 2f,
                dst.centerX() + gw / 2f, dst.centerY() + gh / 2f);
        if (icon.hasMono || icon.glyph.getConfig() != Bitmap.Config.ALPHA_8) {
            mPaint.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
            c.drawBitmap(icon.glyph, ink, to, mPaint);
            mPaint.setColorFilter(null);
        } else {
            mPaint.setColor(color);
            c.drawBitmap(icon.glyph, ink, to, mPaint);
        }
    }

    private static final float GLYPH_EXTENT = 0.5f;
    private static final java.util.WeakHashMap<Bitmap, Rect> sInk = new java.util.WeakHashMap<>();

    /** Bounds of the glyph's ink (alpha above 24), the whole bitmap when it has none. */
    private static Rect inkBounds(Bitmap b) {
        Rect cached = sInk.get(b);
        if (cached != null) return cached;
        int w = b.getWidth();
        int h = b.getHeight();
        int minX = w, minY = h, maxX = -1, maxY = -1;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (Color.alpha(b.getPixel(x, y)) > 24) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        Rect r = maxX < minX ? new Rect(0, 0, w, h) : new Rect(minX, minY, maxX + 1, maxY + 1);
        sInk.put(b, r);
        return r;
    }

    /** Draws an alpha mask (ALPHA_8 silhouette or a mono layer) in the paint colour. */
    private void drawMask(Canvas c, Bitmap mask, RectF dst) {
        if (mask == null) return;
        if (mask.getConfig() == Bitmap.Config.ALPHA_8) {
            c.drawBitmap(mask, null, dst, mPaint);
        } else {
            mPaint.setColorFilter(new PorterDuffColorFilter(mPaint.getColor(),
                    PorterDuff.Mode.SRC_IN));
            c.drawBitmap(mask, null, dst, mPaint);
            mPaint.setColorFilter(null);
        }
    }

    private void drawBitmap(Canvas c, Bitmap b, RectF dst, int alpha) {
        if (b == null) return;
        mPaint.setColorFilter(null);
        mPaint.setShader(null);
        mPaint.setAlpha(alpha);
        c.drawBitmap(b, null, dst, mPaint);
        mPaint.setAlpha(255);
    }

    private void fill(Canvas c, RectF r, int color) {
        mPaint.setShader(null);
        mPaint.setColorFilter(null);
        mPaint.setColor(color);
        c.drawRect(r, mPaint);
    }

    // ------------------------------------------------------------------ colours
    /**
     * A duo / trio colour as the launcher resolves it (LoxyIconStyle): "#RRGGBB", a Monet role
     * or a wallpaper role; empty = {@code def}. {@code plate}: wallpaper roles take the plate tone.
     */
    int iconColor(String value, String def, boolean plate) {
        String v = TextUtils.isEmpty(value) ? def : value.trim();
        if (LoxyIconColors.isWallpaperRole(v)) return LoxyIconColors.wallpaper(mContext, v, plate);
        int c = parseRole(mContext, v);
        if (c != 0) return c;
        return LoxyIconColors.isWallpaperRole(def)
                ? LoxyIconColors.wallpaper(mContext, def, plate)
                : role(def, LoxyDesign.ACCENT_DEFAULT);
    }

    /** "accent1_600" style Monet role or "#RRGGBB"; empty = {@code defRole}. */
    int resolve(String value, String defRole) {
        int v = parseRole(mContext, value);
        return v != 0 ? v : role(defRole, 0xFF808080);
    }

    private int role(String role, int fallback) {
        int v = parseRole(mContext, role);
        return v != 0 ? v : fallback;
    }

    /** Resolves a stored colour role; 0 when empty or unknown. */
    static int parseRole(Context ctx, String value) {
        if (TextUtils.isEmpty(value)) return 0;
        if (value.startsWith("#")) {
            try {
                return Color.parseColor(value) | 0xFF000000;
            } catch (IllegalArgumentException e) {
                return 0;
            }
        }
        int id = ctx.getResources().getIdentifier("system_" + value, "color", "android");
        if (id == 0) return 0;
        try {
            return ctx.getColor(id);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    // ------------------------------------------------------------------ shape
    /** Masks of icon shape overlays (package → config_icon_mask in a 100 × 100 box; null = none), see cacheMask. */
    private static final java.util.HashMap<String, Path> sMasks = new java.util.HashMap<>();

    /**
     * 246b (16 Dec): reads and caches the icon mask of shape overlay [pkg] (its own config_icon_mask string). The
     * previews only knew five names by package suffix; the seven new shapes (Yumuşak, Organik, Kurabiye, …) fell
     * back to another shape — the preview showed something the system would not. False when [pkg] has no mask.
     */
    static boolean cacheMask(Context ctx, String pkg) {
        if (TextUtils.isEmpty(pkg) || pkg.indexOf('.') < 0) return false;
        synchronized (sMasks) {
            if (sMasks.containsKey(pkg)) return sMasks.get(pkg) != null;
        }
        Path path = null;
        try {
            android.content.res.Resources res = ctx.getPackageManager().getResourcesForApplication(pkg);
            int id = res.getIdentifier("config_icon_mask", "string", pkg);
            if (id != 0) path = android.util.PathParser.createPathFromPathData(res.getString(id));
        } catch (Exception e) {
            path = null;
        }
        synchronized (sMasks) {
            sMasks.put(pkg, path);
        }
        return path != null;
    }

    static Path shapePath(RectF r, String shape) {
        Path mask;
        synchronized (sMasks) {
            mask = sMasks.get(shape);
        }
        if (mask != null) {
            Path m = new Path(mask);
            android.graphics.Matrix t = new android.graphics.Matrix();
            t.setScale(r.width() / 100f, r.height() / 100f);
            t.postTranslate(r.left, r.top);
            m.transform(t);
            return m;
        }
        Path p = new Path();
        float w = r.width();
        switch (shape) {
            case "circle":
                p.addOval(r, Path.Direction.CW);
                break;
            case "rounded":
                p.addRoundRect(r, w * 0.2f, w * 0.2f, Path.Direction.CW);
                break;
            case "teardrop": {
                float rad = w / 2f, small = w * 0.12f;
                p.addRoundRect(r, new float[] {rad, rad, rad, rad, small, small, rad, rad},
                        Path.Direction.CW);
                break;
            }
            case "hexagon":
                for (int i = 0; i < 6; i++) {
                    double a = Math.toRadians(60 * i - 90);
                    float x = r.centerX() + (float) Math.cos(a) * w * 0.52f;
                    float y = r.centerY() + (float) Math.sin(a) * w * 0.52f;
                    if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
                }
                p.close();
                break;
            case "pebble":
                LoxySquircle.addRect(p, r, w / 2f, 2.6f);
                break;
            default:
                LoxySquircle.addRect(p, r, w / 2f, LoxySquircle.N_APP_ICON);
        }
        return p;
    }

    // ------------------------------------------------------------------ values
    private static String overlayShape(ContentResolver cr) {
        String raw = Settings.Secure.getString(cr,
                Settings.Secure.THEME_CUSTOMIZATION_OVERLAY_PACKAGES);
        try {
            return TextUtils.isEmpty(raw) ? "" : new JSONObject(raw)
                    .optString("android.theme.customization.adaptive_icon_shape", "");
        } catch (org.json.JSONException e) {
            return "";
        }
    }

    private static String str(ContentResolver cr, Map<String, Object> staged, String key,
            String def) {
        Object v = staged.get(key);
        if (v != null) return String.valueOf(v);
        if (key.startsWith("loxy_v_")) return def;
        return LoxyKeys.getString(cr, key, def);
    }

    private static int num(ContentResolver cr, Map<String, Object> staged, String key, int def) {
        Object v = staged.get(key);
        if (v instanceof Integer) return (Integer) v;
        if (v instanceof Boolean) return ((Boolean) v) ? 1 : 0;
        try {
            return LoxyKeys.getInt(cr, key, def);
        } catch (RuntimeException e) {
            return def;
        }
    }

    static float luminance(int c) {
        return (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f;
    }
}
