/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.provider.Settings;
import android.util.AttributeSet;
import android.view.View;

import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxyMaterial;
import com.loxy.common.LoxySpringValue;
import com.loxy.common.LoxySprings;
import com.loxy.common.LoxySquircle;

/**
 * Schematic live preview of the current Loxy look: theme (light / dark /
 * extra dark / solar), accent, lock clock style and position, icon shape,
 * dock and shade materials. Purely visual; sits in the top third (no touch).
 */
public class LoxyPreviewView extends View {
    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mPath = new Path();
    private final RectF mRect = new RectF();
    private final LoxySpringValue mAppear;

    private int mBg, mSurface, mOnSurface, mAccent;
    private boolean mDarkUi;
    private String mClockFace = "LOXY_GLASS";
    private String mClockPos = "top";
    private boolean mClockGlass = true;
    private int mClockWeight = 500;
    private String mShape = "squircle";
    private int mDockMaterial, mShadeMaterial;

    public LoxyPreviewView(Context context) {
        this(context, null);
    }

    public LoxyPreviewView(Context context, AttributeSet attrs) {
        super(context, attrs);
        mText.setTextAlign(Paint.Align.CENTER);
        mAppear = new LoxySpringValue(0.92f, LoxySprings.CLOCK_MORPH, (v, vel, done) -> {
            setScaleX(v);
            setScaleY(v);
        });
        refresh();
    }

    /** Re-read every key and redraw with a small spring "pop". */
    public void refresh() {
        ContentResolver cr = getContext().getContentResolver();
        String mode = LoxyKeys.getString(cr, LoxyKeys.THEME_MODE, LoxyKeys.THEME_MODE_DEFAULT);
        int solar = LoxyKeys.getInt(cr, LoxyKeys.SOLAR_LEVEL, 30);
        String effective = mode;
        if ("solar".equals(mode)) {
            effective = solar >= 85 ? "extra_dark" : solar >= 58 ? "dark" : "light";
        }
        switch (effective) {
            case "light":
                mBg = 0xFFF4F5F8; mSurface = 0xFFFFFFFF; mOnSurface = 0xFF15171C; mDarkUi = false;
                break;
            case "extra_dark":
                mBg = 0xFF000000; mSurface = 0xFF1C1C1E; mOnSurface = 0xFFF2F2F7; mDarkUi = true;
                break;
            default:
                mBg = 0xFF121316; mSurface = 0xFF24262B; mOnSurface = 0xFFE6E7EB; mDarkUi = true;
        }
        int accent = LoxyKeys.getInt(cr, LoxyKeys.ACCENT_COLOR, 0);
        mAccent = accent != 0 ? accent : 0xFF38BDF8;
        mClockFace = LoxyKeys.getString(cr, LoxyKeys.CLOCK_STYLE, "LOXY_GLASS");
        mClockPos = LoxyKeys.getString(cr, LoxyKeys.CLOCK_POSITION, "top");
        mClockGlass = LoxyKeys.getBool(cr, LoxyKeys.CLOCK_GLASS, true);
        mClockWeight = LoxyKeys.getInt(cr, LoxyKeys.CLOCK_WEIGHT, 500);
        String overlays = Settings.Secure.getString(cr,
                Settings.Secure.THEME_CUSTOMIZATION_OVERLAY_PACKAGES);
        mShape = "squircle";
        if (overlays != null) {
            for (String s : new String[] {"circle", "rounded", "teardrop", "hexagon", "pebble"}) {
                if (overlays.contains("com.loxy.overlay.shape." + s)) mShape = s;
            }
        }
        mDockMaterial = LoxyMaterial.get(cr, LoxyMaterial.DOCK);
        mShadeMaterial = LoxyMaterial.get(cr, LoxyMaterial.SHADE);
        mAppear.snapTo(0.96f);
        mAppear.animateTo(1f);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float d = getResources().getDisplayMetrics().density;
        // Phone body centred, 9:19.5
        float ph = h - 16 * d, pw = ph * 9f / 19.5f;
        float left = (w - pw) / 2f, top = 8 * d;
        mRect.set(left, top, left + pw, top + ph);
        mPaint.setColor(0xFF2C2C2E);
        drawSquircle(c, mRect, 26 * d, LoxySquircle.N_ICON);
        mRect.inset(3 * d, 3 * d);
        // Wallpaper: accent gradient over the theme background
        mPaint.setShader(new LinearGradient(mRect.left, mRect.top, mRect.right, mRect.bottom,
                blend(mBg, mAccent, mDarkUi ? 0.35f : 0.25f), mBg, Shader.TileMode.CLAMP));
        drawSquircle(c, mRect, 23 * d, LoxySquircle.N_ICON);
        mPaint.setShader(null);
        RectF screen = new RectF(mRect);

        // Shade peek (top) using the shade material
        RectF shade = new RectF(screen.left + 6 * d, screen.top + 8 * d,
                screen.right - 6 * d, screen.top + screen.height() * 0.16f);
        mPaint.setColor(materialColor(mShadeMaterial, mSurface));
        drawSquircle(c, shade, 10 * d, LoxySquircle.N_CARD);
        if (mShadeMaterial == LoxyMaterial.GLASS) specular(c, shade, 10 * d);
        // QS tiles in the shade
        float tw = (shade.width() - 5 * 6 * d) / 4f;
        for (int i = 0; i < 4; i++) {
            RectF t = new RectF(shade.left + 6 * d + i * (tw + 6 * d), shade.top + 6 * d,
                    shade.left + 6 * d + i * (tw + 6 * d) + tw, shade.bottom - 6 * d);
            mPaint.setColor(i == 0 ? mAccent : withAlpha(mOnSurface, 40));
            drawSquircle(c, t, 6 * d, LoxySquircle.N_TILE);
        }

        // Lock clock
        float clockY;
        switch (mClockPos) {
            case "center": clockY = screen.top + screen.height() * 0.42f; break;
            case "bottom": clockY = screen.top + screen.height() * 0.6f; break;
            default: clockY = screen.top + screen.height() * 0.3f;
        }
        mText.setTypeface(clockTypeface());
        mText.setTextSize(screen.width() * 0.24f);
        float clockX = "left".equals(mClockPos) ? screen.left + screen.width() * 0.32f
                : screen.centerX();
        if (mClockGlass && "LOXY_GLASS".equals(mClockFace)) {
            mText.setColor(withAlpha(Color.WHITE, 120));
            mText.setShadowLayer(4 * d, 0, 0, withAlpha(mAccent, 160));
        } else {
            mText.clearShadowLayer();
            mText.setColor(mOnSurface);
        }
        c.drawText("12:45", clockX, clockY, mText);
        mText.clearShadowLayer();

        // App icons row using the selected shape
        float iconSize = screen.width() / 6f;
        float rowY = screen.top + screen.height() * 0.72f;
        for (int i = 0; i < 4; i++) {
            float cx = screen.left + screen.width() * (0.2f + i * 0.2f);
            RectF r = new RectF(cx - iconSize / 2, rowY, cx + iconSize / 2, rowY + iconSize);
            mPaint.setColor(i % 2 == 0 ? mAccent : blend(mSurface, mAccent, 0.3f));
            drawShape(c, r);
        }
        // Dock with its material
        RectF dock = new RectF(screen.left + 8 * d, screen.bottom - iconSize - 18 * d,
                screen.right - 8 * d, screen.bottom - 8 * d);
        if (mDockMaterial != LoxyMaterial.TRANSPARENT) {
            mPaint.setColor(materialColor(mDockMaterial, mSurface));
            drawSquircle(c, dock, dock.height() / 2.4f, LoxySquircle.N_CARD);
            if (mDockMaterial == LoxyMaterial.GLASS) specular(c, dock, dock.height() / 2.4f);
        }
        for (int i = 0; i < 4; i++) {
            float cx = dock.left + dock.width() * (0.14f + i * 0.24f);
            RectF r = new RectF(cx - iconSize / 2.4f, dock.centerY() - iconSize / 2.4f,
                    cx + iconSize / 2.4f, dock.centerY() + iconSize / 2.4f);
            mPaint.setColor(withAlpha(mOnSurface, 200));
            drawShape(c, r);
        }
    }

    private Typeface clockTypeface() {
        int weight = Math.max(100, Math.min(900, mClockWeight));
        switch (mClockFace) {
            case "LOXY_SERIF": return Typeface.create(Typeface.SERIF, 300, false);
            case "LOXY_CURSIVE": return Typeface.create("cursive", Typeface.NORMAL);
            case "LOXY_DOTS":
            case "LOXY_CYBER": return Typeface.MONOSPACE;
            case "LOXY_HAIRLINE": return Typeface.create(Typeface.DEFAULT, 100, false);
            default: return Typeface.create(Typeface.DEFAULT, weight, false);
        }
    }

    private void drawShape(Canvas c, RectF r) {
        float rad = r.width() / 2;
        switch (mShape) {
            case "circle":
                c.drawOval(r, mPaint);
                break;
            case "rounded":
                drawSquircle(c, r, r.width() * 0.12f, 2f);
                break;
            case "teardrop":
                mPath.reset();
                mPath.addRoundRect(r, new float[] {rad, rad, rad, rad, r.width() * .15f,
                        r.width() * .15f, rad, rad}, Path.Direction.CW);
                c.drawPath(mPath, mPaint);
                break;
            default:
                drawSquircle(c, r, rad, LoxySquircle.N_ICON);
        }
    }

    private void drawSquircle(Canvas c, RectF r, float radius, float n) {
        mPath.reset();
        LoxySquircle.addRect(mPath, r, radius, n);
        c.drawPath(mPath, mPaint);
    }

    private void specular(Canvas c, RectF r, float radius) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(getResources().getDisplayMetrics().density);
        p.setColor(0x55FFFFFF);
        mPath.reset();
        LoxySquircle.addRect(mPath, r, radius, LoxySquircle.N_CARD);
        c.drawPath(mPath, p);
    }

    private int materialColor(int material, int surface) {
        switch (material) {
            case LoxyMaterial.GLASS: return withAlpha(surface, mDarkUi ? 120 : 150);
            case LoxyMaterial.TRANSLUCENT: return withAlpha(surface, 190);
            case LoxyMaterial.TRANSPARENT: return Color.TRANSPARENT;
            default: return surface;
        }
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    private static int blend(int a, int b, float t) {
        return Color.rgb(
                Math.round(Color.red(a) * (1 - t) + Color.red(b) * t),
                Math.round(Color.green(a) * (1 - t) + Color.green(b) * t),
                Math.round(Color.blue(a) * (1 - t) + Color.blue(b) * t));
    }
}
