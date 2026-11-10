/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;

import com.android.settings.R;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxySprings;
import com.loxy.common.LoxySquircle;

import org.json.JSONObject;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * The live preview scenes of the newer Loxy UI pages (icons, app open/close fine tuning,
 * navigation and edge gestures, multi-window, status bar icons, capsule apps). Hosted by
 * {@link LoxyPreviewView}; every scene uses real data (installed apps' icons, the current
 * wallpaper, the stored values) and animates with spring step responses only.
 */
final class LoxyScenes {
    static final String PAGE_ICONS = "loxy_page_icons";
    static final String PAGE_MOTION_TUNE = "loxy_page_motion_tune";
    static final String PAGE_NAVIGATION = "loxy_page_navigation";
    static final String PAGE_MULTIWINDOW = "loxy_page_multiwindow";
    /** Fragment pages that host a LoxyPreviewPreference. */
    static final String PAGE_STATUS_ICONS = "loxy_frag_status_icons";
    static final String PAGE_ISLAND_APPS = "loxy_frag_island_apps";

    private final Context mContext;
    private final LoxyIconRenderer mRenderer;
    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint mStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mPath = new Path();
    private final float mD;
    private final long mStart = SystemClock.uptimeMillis();

    private Map<String, Object> mStaged = Collections.emptyMap();
    private LoxyIconRenderer.Params mIcon;
    private int mAccent, mCard, mOnSurface, mTheme;

    // motion tuning (LOXY_SIMGE_VE_ANIMASYON_SARTNAMESI.md §2.2)
    private float mSpeed = 1.15f, mBounce = 50;
    private float mMoveZeta = 1f, mMoveK = 224f, mScaleZeta = 0.93f, mScaleK = 300f;
    private float mWallScale = 1.06f, mHomeScale = 0.92f, mCorner = 1f, mBlurLevel = 0.4f;
    private boolean mIconBlur, mWallBlur = true;

    // navigation / multi-window / status icons / capsule
    private float mBackLeft = 1f, mBackRight = 1f;
    private JSONObject mEdges = new JSONObject();
    private boolean mForceResizable, mFreeform;
    private String mHiddenIcons = "rotate,headset";
    private JSONObject mIslandApps = new JSONObject();
    private boolean mIslandSplit = true;

    LoxyScenes(Context context) {
        mContext = context;
        mRenderer = new LoxyIconRenderer(context);
        mD = context.getResources().getDisplayMetrics().density;
        mStroke.setStyle(Paint.Style.STROKE);
        mText.setTextAlign(Paint.Align.CENTER);
    }

    static boolean handles(String page) {
        switch (page) {
            case PAGE_ICONS:
            case PAGE_MOTION_TUNE:
            case PAGE_NAVIGATION:
            case PAGE_MULTIWINDOW:
            case PAGE_STATUS_ICONS:
            case PAGE_ISLAND_APPS:
                return true;
            default:
                return false;
        }
    }

    /** Scenes that move all the time (otherwise the host's 1 s tick is enough). */
    boolean animating(String page) {
        return PAGE_MOTION_TUNE.equals(page) || PAGE_ISLAND_APPS.equals(page)
                || (PAGE_ICONS.equals(page) && mIcon != null && mIcon.tilt > 0);
    }

    void refresh(Map<String, Object> staged, int accent, int card, int onSurface, int theme) {
        mStaged = staged != null ? staged : Collections.emptyMap();
        mAccent = accent;
        mCard = card;
        mOnSurface = onSurface;
        mTheme = theme;
        ContentResolver cr = mContext.getContentResolver();
        mIcon = LoxyIconRenderer.read(mContext, mStaged);
        mSpeed = num(cr, LoxyKeys.MOTION_SPEED, com.loxy.common.LoxySprings.MOTION_SPEED_DEFAULT) / 100f;
        mBounce = num(cr, LoxyKeys.MOTION_BOUNCE, 50);
        mMoveZeta = flt(cr, LoxyKeys.MOTION_MOVE_DAMPING, 1.00f);
        mMoveK = flt(cr, LoxyKeys.MOTION_MOVE_STIFFNESS, 224f);
        mScaleZeta = flt(cr, LoxyKeys.MOTION_SCALE_DAMPING, 0.93f);
        mScaleK = flt(cr, LoxyKeys.MOTION_SCALE_STIFFNESS, 300f);
        mWallScale = flt(cr, LoxyKeys.MOTION_WALL_SCALE, 1.06f);
        mHomeScale = flt(cr, LoxyKeys.MOTION_HOME_SCALE, 0.92f);
        mCorner = num(cr, LoxyKeys.MOTION_CORNER, 100) / 100f;
        mIconBlur = num(cr, LoxyKeys.MOTION_ICON_BLUR, 0) != 0;
        mWallBlur = num(cr, LoxyKeys.MOTION_WALL_BLUR, 1) != 0;
        mBlurLevel = num(cr, LoxyKeys.MOTION_BLUR_LEVEL, 40) / 100f;

        float[] scales = LoxySecureDataStore.backScales();
        mBackLeft = backScale(cr, LoxySecureDataStore.V_BACK_LEFT,
                Settings.Secure.BACK_GESTURE_INSET_SCALE_LEFT, scales);
        mBackRight = backScale(cr, LoxySecureDataStore.V_BACK_RIGHT,
                Settings.Secure.BACK_GESTURE_INSET_SCALE_RIGHT, scales);
        mEdges = LoxySecureDataStore.edgeGestures(cr);
        for (String slot : LoxySecureDataStore.EDGE_SLOTS) {
            Object v = mStaged.get(LoxySecureDataStore.V_EDGE_PREFIX + slot);
            if (v != null) {
                try {
                    mEdges.put(slot, String.valueOf(v));
                } catch (org.json.JSONException ignored) {
                    // keep the stored value
                }
            }
        }
        mForceResizable = bool(LoxySecureDataStore.V_FORCE_RESIZABLE, Settings.Global.getInt(cr,
                Settings.Global.DEVELOPMENT_FORCE_RESIZABLE_ACTIVITIES, 0) != 0);
        mFreeform = bool(LoxySecureDataStore.V_FREEFORM, Settings.Global.getInt(cr,
                Settings.Global.DEVELOPMENT_ENABLE_FREEFORM_WINDOWS_SUPPORT, 0) != 0);
        String hidden = Settings.Secure.getString(cr, LoxyStatusIconsFragment.ICON_HIDE_LIST);
        mHiddenIcons = hidden != null ? hidden : LoxyStatusIconsFragment.DEFAULT_HIDDEN;
        try {
            String raw = Settings.Secure.getString(cr, LoxyKeys.ISLAND_APPS);
            mIslandApps = TextUtils.isEmpty(raw) ? new JSONObject() : new JSONObject(raw);
        } catch (org.json.JSONException e) {
            mIslandApps = new JSONObject();
        }
        mIslandSplit = LoxyKeys.getBool(cr, LoxyKeys.ISLAND_SPLIT, true);
    }

    void draw(String page, Canvas c, float w, float h) {
        switch (page) {
            case PAGE_ICONS:
                drawIcons(c, w, h);
                break;
            case PAGE_MOTION_TUNE:
                drawMotionTune(c, w, h);
                break;
            case PAGE_NAVIGATION:
                drawNavigation(c, w, h);
                break;
            case PAGE_MULTIWINDOW:
                drawPhoneSplit(c, w * 0.30f, h);
                drawPhoneFreeform(c, w * 0.70f, h);
                break;
            case PAGE_STATUS_ICONS:
                drawStatusIcons(c, w, h);
                break;
            case PAGE_ISLAND_APPS:
                drawIslandApps(c, w, h);
                break;
            default:
                break;
        }
    }

    // ================================================================== icons
    /** Real app icons on the real wallpaper in the selected mode with the glass details. */
    private void drawIcons(Canvas c, float w, float h) {
        RectF card = new RectF(8 * mD, 8 * mD, w - 8 * mD, h - 8 * mD);
        int save = c.save();
        mPath.reset();
        LoxySquircle.addRect(mPath, card, LoxyDesign.RADIUS_CARD * mD, LoxySquircle.N_CARD);
        c.clipPath(mPath);
        wallpaper(c, card, 1f);
        List<LoxyIconAssets.Icon> icons = LoxyIconAssets.icons();
        float t = (SystemClock.uptimeMillis() - mStart) / 1000f;
        float tx = (float) Math.sin(t * 0.9f), ty = (float) Math.cos(t * 0.7f) * 0.6f;
        if (!icons.isEmpty()) {
            // Hero icon on the left (details readable), a 4 x 2 grid on the right.
            float hero = Math.min(card.height() * 0.52f, card.width() * 0.30f);
            float hx = card.left + card.width() * 0.20f, hy = card.centerY() - hero * 0.12f;
            RectF hr = new RectF(hx - hero / 2f, hy - hero / 2f, hx + hero / 2f, hy + hero / 2f);
            mRenderer.draw(c, hr, icons.get(0), mIcon, card, tx, ty);
            label(c, icons.get(0).label, hx, hr.bottom + 16 * mD, hero * 1.4f, 13f);
            float gl = card.left + card.width() * 0.40f, gw = card.right - gl - 10 * mD;
            float cell = gw / 4f;
            float is = Math.min(cell * 0.62f, card.height() * 0.24f);
            for (int i = 1; i < Math.min(9, icons.size()); i++) {
                int k = i - 1;
                float x = gl + cell * (k % 4 + 0.5f);
                float y = card.top + card.height() * (k < 4 ? 0.30f : 0.68f);
                RectF r = new RectF(x - is / 2f, y - is / 2f, x + is / 2f, y + is / 2f);
                mRenderer.draw(c, r, icons.get(i), mIcon, card, tx, ty);
                label(c, icons.get(i).label, x, r.bottom + 12 * mD, cell * 0.95f, 10f);
            }
        }
        c.restoreToCount(save);
    }

    /** One mode on a small wallpaper crop with two real icons (mode picker cells). */
    void drawModeCell(Canvas c, RectF r, String mode) {
        int save = c.save();
        mPath.reset();
        LoxySquircle.addRect(mPath, r, 14 * mD, LoxySquircle.N_CARD);
        c.clipPath(mPath);
        wallpaper(c, r, 1f);
        List<LoxyIconAssets.Icon> icons = LoxyIconAssets.icons();
        LoxyIconRenderer.Params p = (mIcon != null ? mIcon : new LoxyIconRenderer.Params()).copy();
        p.mode = mode;
        float is = Math.min(r.width() * 0.36f, r.height() * 0.40f);
        for (int i = 0; i < Math.min(4, icons.size()); i++) {
            float x = r.left + r.width() * (i % 2 == 0 ? 0.29f : 0.71f);
            float y = r.top + r.height() * (i < 2 ? 0.29f : 0.71f);
            mRenderer.draw(c, new RectF(x - is / 2f, y - is / 2f, x + is / 2f, y + is / 2f),
                    icons.get(i), p, r, 0f, 0f);
        }
        c.restoreToCount(save);
    }

    // ================================================================== motion tuning
    /** Step response of a damped spring (k, zeta) after t seconds. */
    static float step(float k, float zeta, float t) {
        float w0 = (float) Math.sqrt(Math.max(1f, k));
        zeta = Math.max(0.2f, Math.min(1f, zeta));
        if (zeta < 0.999f) {
            float wd = w0 * (float) Math.sqrt(1 - zeta * zeta);
            return 1f - (float) Math.exp(-zeta * w0 * t) * ((float) Math.cos(wd * t)
                    + zeta * w0 / wd * (float) Math.sin(wd * t));
        }
        return 1f - (float) Math.exp(-w0 * t) * (1 + w0 * t);
    }

    /** Time a spring needs to settle within 0.2 % (bounded for the preview loop). */
    static float settle(float k, float zeta) {
        float w0 = (float) Math.sqrt(Math.max(1f, k));
        return Math.max(0.35f, Math.min(2.6f, 6.2f / (Math.max(0.2f, Math.min(1f, zeta)) * w0)));
    }

    private float zeta(float base) {
        // Same rule as LoxySprings.tuned: "Esneklik" lowers the damping around 50.
        return Math.max(0.35f, Math.min(1f, base - (mBounce - 50f) / 250f));
    }

    /**
     * App open / close inside a mini phone with the CURRENT values: position spring
     * (move damping/stiffness), size spring (scale damping/stiffness), home scale and dim,
     * wallpaper zoom and blur, icon blur, icon-to-screen corner morph. Speed scales stiffness
     * by speed² (LoxySprings.tuned). Next to it: the two spring curves.
     */
    private void drawMotionTune(Canvas c, float w, float h) {
        float kMove = mMoveK * mSpeed * mSpeed, kScale = mScaleK * mSpeed * mSpeed;
        float zMove = zeta(mMoveZeta), zScale = zeta(mScaleZeta);
        // Closing settles with a little bounce (spec §2.1: ζ 0.85 against the 1.0 opening).
        float zMoveC = zMove * 0.85f, zScaleC = zScale * 0.85f;
        float tOpen = Math.max(settle(kMove, zMove), settle(kScale, zScale));
        float tClose = Math.max(settle(kMove, zMoveC), settle(kScale, zScaleC));
        float idle = 0.6f, hold = 0.8f;
        float cycle = idle + tOpen + hold + tClose;
        float t = ((SystemClock.uptimeMillis() - mStart) / 1000f) % cycle;
        float pos, size;
        if (t < idle) {
            pos = size = 0f;
        } else if (t < idle + tOpen) {
            float u = t - idle;
            pos = step(kMove, zMove, u);
            size = step(kScale, zScale, u);
        } else if (t < idle + tOpen + hold) {
            pos = size = 1f;
        } else {
            float u = t - idle - tOpen - hold;
            pos = 1f - step(kMove, zMoveC, u);
            size = 1f - step(kScale, zScaleC, u);
        }

        RectF s = phone(c, w * 0.30f, h);
        int save = clip(c, s);
        float open = Math.max(0f, Math.min(1f, size));
        // Wallpaper: zooms (wall scale) and blurs (wall blur + level) while the app opens.
        int ws = c.save();
        float wz = 1f + (mWallScale - 1f) * open;
        c.scale(wz, wz, s.centerX(), s.centerY());
        wallpaper(c, s, 1f);
        if (mWallBlur && mBlurLevel > 0f) {
            Bitmap blur = LoxyIconAssets.blurredWallpaper(Math.round(40 + 60 * mBlurLevel));
            if (blur != null) drawCover(c, blur, s, Math.round(255 * open * mBlurLevel * 1.4f));
        }
        c.restoreToCount(ws);
        // Home: shrinks to the home scale and dims up to 30 %.
        List<LoxyIconAssets.Icon> icons = LoxyIconAssets.icons();
        float cellW = s.width() / 4f;
        float is = cellW * 0.58f;
        RectF from = null;
        int hs = c.save();
        float hz = 1f + (mHomeScale - 1f) * open;
        c.scale(hz, hz, s.centerX(), s.centerY());
        for (int i = 0; i < Math.min(12, icons.size()); i++) {
            float x = s.left + cellW * (i % 4 + 0.5f);
            float y = s.top + s.height() * (0.20f + 0.15f * (i / 4));
            RectF r = new RectF(x - is / 2f, y - is / 2f, x + is / 2f, y + is / 2f);
            if (i == 5) {
                from = mapThrough(r, hz, s);
                if (open > 0.02f) continue; // the window replaces the icon
            }
            if (mIconBlur && open > 0.02f) {
                drawBlurredIcon(c, r, icons.get(i), open * (0.4f + 0.6f * mBlurLevel));
            } else {
                drawFlat(c, r, icons.get(i), 255);
            }
        }
        c.restoreToCount(hs);
        mPaint.setShader(null);
        mPaint.setColor(LoxyDesign.withAlpha(Color.BLACK, 0.30f * open));
        c.drawRect(s, mPaint);

        // The window grows from the icon rect: centre on the move spring, size on the scale one.
        if (from != null && icons.size() > 5 && size > 0.001f) {
            LoxyIconAssets.Icon app = icons.get(5);
            float cx = lerp(from.centerX(), s.centerX(), pos);
            float cy = lerp(from.centerY(), s.centerY(), pos);
            float ww = lerp(from.width(), s.width(), size);
            float wh = lerp(from.height(), s.height(), size);
            RectF win = new RectF(cx - ww / 2f, cy - wh / 2f, cx + ww / 2f, cy + wh / 2f);
            float iconRadius = from.width() / 2f;
            float screenRadius = s.width() * 0.14f;
            float endRadius = lerp(iconRadius, screenRadius, mCorner);
            float radius = lerp(iconRadius, endRadius, Math.max(0f, Math.min(1f, size)));
            radius = Math.min(radius, Math.min(win.width(), win.height()) / 2f);
            mPaint.setColor(LoxyDesign.tint(mTheme == LoxyDesign.THEME_LIGHT ? Color.WHITE
                    : 0xFF121212, app.color, 0.10f));
            mPath.reset();
            LoxySquircle.addRect(mPath, win, radius, LoxySquircle.N_ICON);
            c.drawPath(mPath, mPaint);
            // The app's own top bar tint, so the window reads as that app.
            int s2 = c.save();
            c.clipPath(mPath);
            mPaint.setColor(LoxyDesign.withAlpha(app.color, 0.55f));
            c.drawRect(win.left, win.top, win.right, win.top + win.height() * 0.16f, mPaint);
            c.restoreToCount(s2);
            // The icon fades out over the window during the first 30 % of the path.
            float fade = Math.max(0f, 1f - pos / 0.30f);
            if (fade > 0f) {
                float icw = Math.min(win.width(), win.height());
                RectF ir = new RectF(win.centerX() - icw / 2f, win.centerY() - icw / 2f,
                        win.centerX() + icw / 2f, win.centerY() + icw / 2f);
                drawFlat(c, ir, app, Math.round(255 * fade));
            }
        }
        c.restoreToCount(save);

        // Right: the two spring curves of the opening and a dot at the current time.
        RectF g = new RectF(w * 0.56f, h * 0.14f, w - 14 * mD, h * 0.80f);
        mPaint.setColor(mCard);
        mPath.reset();
        LoxySquircle.addRect(mPath, new RectF(g.left - 10 * mD, g.top - 10 * mD,
                g.right + 10 * mD, g.bottom + 26 * mD), 18 * mD, LoxySquircle.N_CARD);
        c.drawPath(mPath, mPaint);
        mStroke.setShader(null);
        mStroke.setMaskFilter(null);
        mStroke.setStrokeWidth(Math.max(1f, 0.6f * mD));
        mStroke.setColor(LoxyDesign.withAlpha(mOnSurface, 0.15f));
        float y1 = g.top + g.height() * 0.2f;
        c.drawLine(g.left, y1, g.right, y1, mStroke);
        c.drawLine(g.left, g.bottom, g.right, g.bottom, mStroke);
        float span = Math.max(tOpen, 0.5f);
        curve(c, g, y1, kMove, zMove, span, mAccent);
        curve(c, g, y1, kScale, zScale, span, LoxyDesign.withAlpha(mOnSurface, 0.55f));
        if (t >= idle && t < idle + tOpen) {
            float u = (t - idle) / span;
            float dx = g.left + g.width() * Math.min(1f, u);
            mPaint.setColor(mAccent);
            c.drawCircle(dx, g.bottom - (g.bottom - y1) * step(kMove, zMove, t - idle),
                    3.5f * mD, mPaint);
        }
        mText.setTextAlign(Paint.Align.LEFT);
        mText.setTextSize(11f * mD);
        mText.setColor(mAccent);
        c.drawText(mContext.getString(R.string.loxy_gl_curve_move), g.left, g.bottom + 16 * mD,
                mText);
        mText.setColor(LoxyDesign.withAlpha(mOnSurface, 0.6f));
        c.drawText(mContext.getString(R.string.loxy_gl_curve_scale), g.centerX(),
                g.bottom + 16 * mD, mText);
        mText.setTextAlign(Paint.Align.CENTER);
    }

    private void curve(Canvas c, RectF g, float top, float k, float zeta, float span, int color) {
        mPath.reset();
        int n = 48;
        for (int i = 0; i <= n; i++) {
            float u = i / (float) n;
            float v = step(k, zeta, u * span);
            float x = g.left + g.width() * u, y = g.bottom - (g.bottom - top) * v;
            if (i == 0) mPath.moveTo(x, y); else mPath.lineTo(x, y);
        }
        mStroke.setColor(color);
        mStroke.setStrokeWidth(2f * mD);
        c.drawPath(mPath, mStroke);
    }

    /** Where {@code r} drawn under scale(hz) around the screen centre ends up. */
    private static RectF mapThrough(RectF r, float hz, RectF s) {
        return new RectF(s.centerX() + (r.left - s.centerX()) * hz,
                s.centerY() + (r.top - s.centerY()) * hz,
                s.centerX() + (r.right - s.centerX()) * hz,
                s.centerY() + (r.bottom - s.centerY()) * hz);
    }

    /** App open / close variant cell: the variant's own spring (LoxySprings.APP_VARIANTS). */
    void drawVariantCell(Canvas c, RectF r, int variant, boolean open) {
        float[] base = LoxySprings.APP_VARIANTS[Math.max(0,
                Math.min(LoxySprings.APP_VARIANTS.length - 1, variant))];
        float k = base[0] * mSpeed * mSpeed, z = zeta(base[1]);
        float dur = settle(k, z);
        float cycle = dur + 1.1f;
        float t = ((SystemClock.uptimeMillis() - mStart) / 1000f + variant * 0.17f) % cycle;
        float p = t < 0.5f ? 0f : (t < 0.5f + dur ? step(k, z, t - 0.5f) : 1f);
        float v = open ? p : 1f - p;
        int save = c.save();
        mPath.reset();
        LoxySquircle.addRect(mPath, r, 14 * mD, LoxySquircle.N_CARD);
        c.clipPath(mPath);
        wallpaper(c, r, 1f);
        List<LoxyIconAssets.Icon> icons = LoxyIconAssets.icons();
        float cell = r.width() / 3f, is = cell * 0.55f;
        RectF from = new RectF(r.left + cell * 0.5f - is / 2f, r.top + r.height() * 0.62f - is / 2f,
                r.left + cell * 0.5f + is / 2f, r.top + r.height() * 0.62f + is / 2f);
        for (int i = 0; i < Math.min(3, icons.size()); i++) {
            RectF ir = new RectF(from);
            ir.offset(cell * i, 0);
            drawFlat(c, ir, icons.get(i), 255);
        }
        RectF start = new RectF(from);
        switch (variant) {
            case 1: start.offset(0, r.height() * 0.25f); break;
            case 4: start.offsetTo(r.centerX() - start.width() / 2f, r.centerY() - start.height() / 2f); break;
            case 5: start.set(r.left, r.bottom, r.right, r.bottom + 2 * mD); break;
            case 6: start.set(r.right, r.top, r.right + 2 * mD, r.bottom); break;
            case 9: start.set(r.centerX() - 1, r.centerY() - 1, r.centerX() + 1, r.centerY() + 1); break;
            default: break;
        }
        RectF win = new RectF(lerp(start.left, r.left, v), lerp(start.top, r.top, v),
                lerp(start.right, r.right, v), lerp(start.bottom, r.bottom, v));
        if (variant == 1) win.offset(0, -(float) Math.sin(Math.max(0, Math.min(1, v)) * Math.PI) * r.height() * 0.08f);
        if (variant == 3) {
            mPaint.setColor(LoxyDesign.withAlpha(Color.BLACK, 0.4f * Math.max(0f, Math.min(1f, v))));
            c.drawRect(r, mPaint);
        }
        if (win.width() > 1 && win.height() > 1 && v > 0.001f) {
            int col = icons.isEmpty() ? mAccent : icons.get(0).color;
            mPaint.setColor(LoxyDesign.tint(mTheme == LoxyDesign.THEME_LIGHT ? Color.WHITE
                    : 0xFF121212, col, 0.12f));
            if (variant == 8) mPaint.setAlpha(Math.round(255 * Math.max(0f, Math.min(1f, v))));
            float rad = lerp(is / 2f, 14 * mD, Math.max(0f, Math.min(1f, v)));
            mPath.reset();
            LoxySquircle.addRect(mPath, win, Math.min(rad, Math.min(win.width(), win.height()) / 2f),
                    LoxySquircle.N_ICON);
            c.drawPath(mPath, mPaint);
            mPaint.setAlpha(255);
        }
        c.restoreToCount(save);
    }

    // ================================================================== navigation
    /** Back gesture zones (width = the AOSP inset scale) and the four edge swipe actions. */
    private void drawNavigation(Canvas c, float w, float h) {
        RectF s = phone(c, w / 2f, h);
        int save = clip(c, s);
        wallpaper(c, s, 1f);
        List<LoxyIconAssets.Icon> icons = LoxyIconAssets.icons();
        float cellW = s.width() / 4f, is = cellW * 0.58f;
        for (int i = 0; i < Math.min(8, icons.size()); i++) {
            float x = s.left + cellW * (i % 4 + 0.5f);
            float y = s.top + s.height() * (0.55f + 0.14f * (i / 4));
            drawFlat(c, new RectF(x - is / 2f, y - is / 2f, x + is / 2f, y + is / 2f),
                    icons.get(i), 255);
        }
        // AOSP back inset is ~18 dp on a ~411 dp wide phone: 4.4 % of the width per 1.0 scale.
        float base = s.width() * 0.044f;
        mPaint.setColor(LoxyDesign.withAlpha(mAccent, 0.38f));
        c.drawRect(s.left, s.top, s.left + base * mBackLeft, s.bottom, mPaint);
        c.drawRect(s.right - base * mBackRight, s.top, s.right, s.bottom, mPaint);
        // Edge swipe zones: upper / lower half of each edge, lit when an action is set.
        for (String slot : LoxySecureDataStore.EDGE_SLOTS) {
            String a = mEdges.optString(slot, LoxySecureDataStore.EDGE_NONE);
            if (LoxySecureDataStore.EDGE_NONE.equals(a) || a.isEmpty()) continue;
            boolean left = slot.startsWith("left");
            boolean up = slot.endsWith("up");
            float x = left ? s.left + 2 * mD : s.right - 2 * mD;
            float y0 = s.top + s.height() * (up ? 0.12f : 0.52f);
            float y1 = s.top + s.height() * (up ? 0.46f : 0.88f);
            mStroke.setShader(null);
            mStroke.setMaskFilter(null);
            mStroke.setStrokeCap(Paint.Cap.ROUND);
            mStroke.setStrokeWidth(3f * mD);
            mStroke.setColor(Color.WHITE);
            c.drawLine(x, y0, x, y1, mStroke);
            arrow(c, x + (left ? 7 : -7) * mD, (y0 + y1) / 2f, up);
        }
        c.restoreToCount(save);
        // Action names beside the phone.
        mText.setTextSize(11f * mD);
        String[] names = mContext.getResources().getStringArray(R.array.loxy_edge_action_entries);
        String[] values = mContext.getResources().getStringArray(R.array.loxy_edge_action_values);
        for (String slot : LoxySecureDataStore.EDGE_SLOTS) {
            String a = mEdges.optString(slot, LoxySecureDataStore.EDGE_NONE);
            String name = null;
            for (int i = 0; i < values.length; i++) if (values[i].equals(a)) name = names[i];
            if (name == null) continue;
            boolean left = slot.startsWith("left");
            boolean up = slot.endsWith("up");
            mText.setTextAlign(left ? Paint.Align.RIGHT : Paint.Align.LEFT);
            mText.setColor(LoxySecureDataStore.EDGE_NONE.equals(a)
                    ? LoxyDesign.withAlpha(mOnSurface, 0.4f) : mOnSurface);
            float x = left ? s.left - 10 * mD : s.right + 10 * mD;
            float y = s.top + s.height() * (up ? 0.30f : 0.70f);
            c.drawText((up ? "↑ " : "↓ ") + name, x, y, mText);
        }
        mText.setTextAlign(Paint.Align.CENTER);
    }

    private void arrow(Canvas c, float x, float y, boolean up) {
        float a = 4f * mD * (up ? -1 : 1);
        mPath.reset();
        mPath.moveTo(x - 3.5f * mD, y - a * 0.4f);
        mPath.lineTo(x, y + a * 0.6f - a);
        mPath.lineTo(x + 3.5f * mD, y - a * 0.4f);
        mStroke.setStrokeWidth(1.6f * mD);
        mStroke.setColor(Color.WHITE);
        c.drawPath(mPath, mStroke);
    }

    // ================================================================== multi-window
    private void drawPhoneSplit(Canvas c, float cx, float h) {
        RectF s = phone(c, cx, h);
        int save = clip(c, s);
        mPaint.setColor(Color.BLACK);
        c.drawRect(s, mPaint);
        List<LoxyIconAssets.Icon> icons = LoxyIconAssets.icons();
        float gap = 3f * mD;
        RectF top = new RectF(s.left, s.top, s.right, s.centerY() - gap);
        RectF bottom = new RectF(s.left, s.centerY() + gap, s.right, s.bottom);
        appWindow(c, top, icons.size() > 2 ? icons.get(2) : null, 0f);
        appWindow(c, bottom, icons.size() > 3 ? icons.get(3) : null, 0f);
        mPaint.setColor(LoxyDesign.withAlpha(Color.WHITE, 0.8f));
        RectF handle = new RectF(s.centerX() - 12 * mD, s.centerY() - 1.5f * mD,
                s.centerX() + 12 * mD, s.centerY() + 1.5f * mD);
        c.drawRoundRect(handle, handle.height(), handle.height(), mPaint);
        if (!mForceResizable) {
            // Without "every app" only resizable apps split: show the bottom one dimmed.
            mPaint.setColor(LoxyDesign.withAlpha(Color.BLACK, 0.45f));
            c.drawRect(bottom, mPaint);
        }
        c.restoreToCount(save);
    }

    private void drawPhoneFreeform(Canvas c, float cx, float h) {
        RectF s = phone(c, cx, h);
        int save = clip(c, s);
        wallpaper(c, s, 1f);
        List<LoxyIconAssets.Icon> icons = LoxyIconAssets.icons();
        float cellW = s.width() / 4f, is = cellW * 0.58f;
        for (int i = 0; i < Math.min(12, icons.size()); i++) {
            float x = s.left + cellW * (i % 4 + 0.5f);
            float y = s.top + s.height() * (0.18f + 0.15f * (i / 4));
            drawFlat(c, new RectF(x - is / 2f, y - is / 2f, x + is / 2f, y + is / 2f),
                    icons.get(i), 255);
        }
        if (mFreeform) {
            RectF win = new RectF(s.left + s.width() * 0.12f, s.top + s.height() * 0.30f,
                    s.right - s.width() * 0.12f, s.top + s.height() * 0.72f);
            mPaint.setColor(LoxyDesign.withAlpha(Color.BLACK, 0.25f));
            mPaint.setMaskFilter(new BlurMaskFilter(8 * mD, BlurMaskFilter.Blur.NORMAL));
            RectF sh = new RectF(win);
            sh.offset(0, 3 * mD);
            c.drawRoundRect(sh, 12 * mD, 12 * mD, mPaint);
            mPaint.setMaskFilter(null);
            appWindow(c, win, icons.size() > 4 ? icons.get(4) : null, 12 * mD);
        }
        c.restoreToCount(save);
    }

    private void appWindow(Canvas c, RectF r, LoxyIconAssets.Icon app, float radius) {
        int col = app != null ? app.color : mAccent;
        mPaint.setColor(LoxyDesign.tint(mTheme == LoxyDesign.THEME_LIGHT ? Color.WHITE
                : 0xFF121212, col, 0.10f));
        mPath.reset();
        if (radius > 0) {
            LoxySquircle.addRect(mPath, r, radius, LoxySquircle.N_CARD);
        } else {
            mPath.addRect(r, Path.Direction.CW);
        }
        c.drawPath(mPath, mPaint);
        int save = c.save();
        c.clipPath(mPath);
        mPaint.setColor(LoxyDesign.withAlpha(col, 0.55f));
        c.drawRect(r.left, r.top, r.right, r.top + Math.min(r.height() * 0.22f, 18 * mD), mPaint);
        c.restoreToCount(save);
        if (app != null) {
            float is = Math.min(r.width(), r.height()) * 0.30f;
            drawFlat(c, new RectF(r.centerX() - is / 2f, r.centerY() - is / 2f,
                    r.centerX() + is / 2f, r.centerY() + is / 2f), app, 255);
        }
    }

    // ================================================================== status bar icons
    /** A big status bar with the slots that stay visible (the icon_blacklist list). */
    private void drawStatusIcons(Canvas c, float w, float h) {
        RectF bar = new RectF(10 * mD, h * 0.22f, w - 10 * mD, h * 0.22f + 56 * mD);
        int save = c.save();
        mPath.reset();
        LoxySquircle.addRect(mPath, new RectF(bar.left, 8 * mD, bar.right, h - 8 * mD),
                LoxyDesign.RADIUS_CARD * mD, LoxySquircle.N_CARD);
        c.clipPath(mPath);
        wallpaper(c, new RectF(bar.left, 8 * mD, bar.right, h - 8 * mD), 1f);
        mPaint.setColor(LoxyDesign.withAlpha(Color.BLACK, 0.18f));
        c.drawRect(bar.left, 8 * mD, bar.right, bar.bottom, mPaint);
        float iconSize = 22 * mD;
        float y = bar.centerY();
        // Left: clock, right: the system icons in their usual order.
        if (!hidden("clock")) {
            mText.setTextAlign(Paint.Align.LEFT);
            mText.setTextSize(20 * mD);
            mText.setColor(Color.WHITE);
            c.drawText(android.text.format.DateFormat.getTimeFormat(mContext)
                    .format(new java.util.Date()), bar.left + 18 * mD, y + 7 * mD, mText);
            mText.setTextAlign(Paint.Align.CENTER);
        }
        float x = bar.right - 18 * mD - iconSize / 2f;
        for (String slot : LoxyStatusIconsFragment.PREVIEW_ORDER) {
            if (hidden(slot)) continue;
            int res = LoxyStatusIconsFragment.iconFor(slot);
            if (res == 0) continue;
            Drawable d = mContext.getDrawable(res);
            if (d == null) continue;
            d = d.mutate();
            d.setTint(Color.WHITE);
            d.setBounds(Math.round(x - iconSize / 2f), Math.round(y - iconSize / 2f),
                    Math.round(x + iconSize / 2f), Math.round(y + iconSize / 2f));
            d.draw(c);
            x -= iconSize + 8 * mD;
            if (x < bar.centerX()) break;
        }
        c.restoreToCount(save);
    }

    private boolean hidden(String slot) {
        for (String s : mHiddenIcons.split(",")) {
            if (s.trim().equals(slot)) return true;
        }
        return false;
    }

    // ================================================================== capsule apps
    /**
     * The capsule for real apps in their chosen mode: "show" expands to the half stage, "compact"
     * stays a pill with the icon, "hide" is not drawn. Two shown apps split the capsule
     * (main + bubble) when ISLAND_SPLIT is on. Cycles through the installed apps.
     */
    private void drawIslandApps(Canvas c, float w, float h) {
        RectF s = phone(c, w / 2f, h);
        int save = clip(c, s);
        wallpaper(c, s, 1f);
        List<LoxyIconAssets.Icon> icons = LoxyIconAssets.icons();
        if (icons.isEmpty()) {
            c.restoreToCount(save);
            return;
        }
        float t = (SystemClock.uptimeMillis() - mStart) / 1000f;
        int idx = ((int) (t / 2.4f)) % icons.size();
        LoxyIconAssets.Icon a = icons.get(idx);
        LoxyIconAssets.Icon b = icons.get((idx + 1) % icons.size());
        String ma = mIslandApps.optString(a.pkg, "show");
        String mb = mIslandApps.optString(b.pkg, "show");
        float local = (t % 2.4f);
        float grow = step(450f, 0.76f, local); // LoxySprings.ISLAND
        float capH = 26 * mD;
        float baseW = s.width() * 0.30f;
        float cy = s.top + 18 * mD;
        boolean showA = !"hide".equals(ma);
        boolean showB = !"hide".equals(mb) && mIslandSplit && !b.pkg.equals(a.pkg);
        if (showA) {
            float target = "compact".equals(ma) ? baseW : s.width() * 0.62f;
            float capW = lerp(baseW, target, grow);
            float capHh = "compact".equals(ma) ? capH : lerp(capH, capH * 1.9f, grow);
            float left = s.centerX() - capW / 2f - (showB ? capH * 0.7f : 0f);
            RectF cap = new RectF(left, cy - capH / 2f, left + capW, cy - capH / 2f + capHh);
            capsule(c, cap, a);
            if (showB) {
                RectF bub = new RectF(cap.right + 4 * mD, cy - capH / 2f,
                        cap.right + 4 * mD + capH, cy + capH / 2f);
                capsule(c, bub, b);
            }
        } else if (showB) {
            RectF bub = new RectF(s.centerX() - capH / 2f, cy - capH / 2f, s.centerX() + capH / 2f,
                    cy + capH / 2f);
            capsule(c, bub, b);
        }
        c.restoreToCount(save);
    }

    private void capsule(Canvas c, RectF cap, LoxyIconAssets.Icon app) {
        mPaint.setColor(Color.BLACK);
        float r = Math.min(cap.height(), cap.width()) / 2f;
        c.drawRoundRect(cap, Math.min(r, 16 * mD), Math.min(r, 16 * mD), mPaint);
        float is = Math.min(cap.height(), 26 * mD) * 0.72f;
        float ix = cap.left + Math.min(cap.height(), 26 * mD) / 2f;
        float iy = cap.top + Math.min(cap.height(), 26 * mD) / 2f;
        drawFlat(c, new RectF(ix - is / 2f, iy - is / 2f, ix + is / 2f, iy + is / 2f), app, 255);
        if (cap.width() > cap.height() * 2.2f) {
            // Progress / content line in the app's colour (no invented text).
            mPaint.setColor(LoxyDesign.withAlpha(app.color | 0xFF000000, 0.9f));
            float lx = ix + is, ly = cap.bottom - Math.min(cap.height() * 0.28f, 10 * mD);
            c.drawRoundRect(new RectF(lx, ly - 1.5f * mD, cap.right - 12 * mD, ly + 1.5f * mD),
                    2 * mD, 2 * mD, mPaint);
        }
    }

    // ================================================================== helpers
    private RectF phone(Canvas c, float cx, float h) {
        float ph = h - 12 * mD;
        float pw = ph * 0.47f;
        RectF body = new RectF(cx - pw / 2f, 6 * mD, cx + pw / 2f, 6 * mD + ph);
        mPaint.setShader(null);
        mPaint.setMaskFilter(null);
        mPaint.setColor(LoxyDesign.TEXT_PRIMARY[LoxyDesign.THEME_LIGHT]);
        mPath.reset();
        LoxySquircle.addRect(mPath, body, pw * 0.16f, LoxySquircle.N_ICON);
        c.drawPath(mPath, mPaint);
        RectF screen = new RectF(body);
        screen.inset(3 * mD, 3 * mD);
        return screen;
    }

    private int clip(Canvas c, RectF screen) {
        int save = c.save();
        mPath.reset();
        LoxySquircle.addRect(mPath, screen, screen.width() * 0.14f, LoxySquircle.N_ICON);
        c.clipPath(mPath);
        return save;
    }

    private void wallpaper(Canvas c, RectF dst, float alpha) {
        Bitmap b = LoxyIconAssets.wallpaper();
        if (b != null) {
            drawCover(c, b, dst, Math.round(255 * alpha));
            return;
        }
        mPaint.setShader(null);
        mPaint.setColor(LoxyDesign.tint(mCard, mAccent, 0.35f));
        c.drawRect(dst, mPaint);
    }

    private void drawCover(Canvas c, Bitmap b, RectF dst, int alpha) {
        float scale = Math.max(dst.width() / b.getWidth(), dst.height() / b.getHeight());
        float bw = b.getWidth() * scale, bh = b.getHeight() * scale;
        RectF r = new RectF(dst.centerX() - bw / 2f, dst.centerY() - bh / 2f,
                dst.centerX() + bw / 2f, dst.centerY() + bh / 2f);
        mPaint.setShader(null);
        mPaint.setColorFilter(null);
        mPaint.setAlpha(Math.max(0, Math.min(255, alpha)));
        c.drawBitmap(b, null, r, mPaint);
        mPaint.setAlpha(255);
    }

    /** The icon as the app ships it, in the current icon shape. */
    private void drawFlat(Canvas c, RectF r, LoxyIconAssets.Icon icon, int alpha) {
        if (icon == null || icon.flat == null) return;
        int save = c.save();
        c.clipPath(LoxyIconRenderer.shapePath(r, mIcon != null ? mIcon.shape : "squircle"));
        mPaint.setColorFilter(null);
        mPaint.setAlpha(alpha);
        c.drawBitmap(icon.flat, null, r, mPaint);
        mPaint.setAlpha(255);
        c.restoreToCount(save);
    }

    /** Icon blur while an app opens: a down-sampled copy cross-faded over the sharp one. */
    private final java.util.Map<LoxyIconAssets.Icon, Bitmap> mSmall = new java.util.HashMap<>();

    private void drawBlurredIcon(Canvas c, RectF r, LoxyIconAssets.Icon icon, float amount) {
        if (icon.flat == null) return;
        Bitmap small = mSmall.get(icon);
        if (small == null) {
            small = Bitmap.createScaledBitmap(icon.flat, 6, 6, true);
            mSmall.put(icon, small);
        }
        drawFlat(c, r, icon, Math.round(255 * (1f - Math.min(1f, amount))));
        int save = c.save();
        c.clipPath(LoxyIconRenderer.shapePath(r, mIcon != null ? mIcon.shape : "squircle"));
        mPaint.setAlpha(Math.round(255 * Math.min(1f, amount)));
        c.drawBitmap(small, null, r, mPaint);
        mPaint.setAlpha(255);
        c.restoreToCount(save);
    }

    private void label(Canvas c, String text, float x, float y, float max, float sp) {
        if (text == null) return;
        mText.setTextSize(sp * mD);
        mText.setColor(Color.WHITE);
        mText.setShadowLayer(3 * mD, 0, mD, LoxyDesign.withAlpha(Color.BLACK, 0.5f));
        String s = text;
        if (mText.measureText(s) > max) {
            int n = s.length();
            while (n > 1 && mText.measureText(s, 0, n) + mText.measureText("…") > max) n--;
            s = s.substring(0, n) + "…";
        }
        c.drawText(s, x, y, mText);
        mText.clearShadowLayer();
    }

    private float backScale(ContentResolver cr, String vKey, String key, float[] scales) {
        Object v = mStaged.get(vKey);
        if (v instanceof Integer) {
            int i = Math.max(0, Math.min(scales.length - 1, (Integer) v));
            return scales[i];
        }
        return Settings.Secure.getFloat(cr, key, 1.0f);
    }

    private boolean bool(String vKey, boolean stored) {
        Object v = mStaged.get(vKey);
        return v instanceof Boolean ? (Boolean) v : stored;
    }

    private int num(ContentResolver cr, String key, int def) {
        Object v = mStaged.get(key);
        if (v instanceof Integer) return (Integer) v;
        if (v instanceof Boolean) return ((Boolean) v) ? 1 : 0;
        try {
            return LoxyKeys.getInt(cr, key, def);
        } catch (RuntimeException e) {
            return def;
        }
    }

    /** Float key: staged slider ints are hundredths (or the raw value for stiffness). */
    private float flt(ContentResolver cr, String key, float def) {
        float scale = LoxySecureDataStore.floatScale(key);
        Object v = mStaged.get(key);
        if (v instanceof Integer) return (Integer) v / (scale > 0 ? scale : 1f);
        String raw = Settings.Secure.getString(cr, key);
        if (TextUtils.isEmpty(raw)) return def;
        try {
            return Float.parseFloat(raw.trim().replace(',', '.'));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
