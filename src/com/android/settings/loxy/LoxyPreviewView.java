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
    // Page-specific preview and the "Önizlemede oynat" test (LOXY_TASARIM_DILI.md §8b).
    private String mPage = "";
    private String mNotifCard = "pixel";
    private String mIsland = "auto";
    private String mScreenOff = "fade";
    private String mWallEffect = "rain";
    private boolean mLock3dObject = true;
    private float mCrystalSpin = 0f;
    private float mCrystalTilt = 0f;
    private float mCrystalVelocity = 0f;
    private float mDownTouchX = 0f;
    private float mDownTouchY = 0f;
    private boolean mDraggingCrystal = false;
    private float mTest;
    private LoxySpringValue mTestSpring;
    // Values waiting for "Uygula" (apply mode = button); the preview shows them already.
    private java.util.Map<String, Object> mStaged = java.util.Collections.emptyMap();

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
        mTestSpring = new LoxySpringValue(0f, new float[] {140f, 0.9f}, (v, vel, done) -> {
            mTest = Math.max(0f, Math.min(1f, v));
            invalidate();
            if (done && v > 0.99f) mTestSpring.animateTo(0f);
        });
        setClickable(true);
        refresh();
    }

    /** Re-read every key and redraw with a small spring "pop". */
    public void refresh() {
        ContentResolver cr = getContext().getContentResolver();
        String mode = str(cr, LoxyKeys.THEME_MODE, LoxyKeys.THEME_MODE_DEFAULT);
        int solar = num(cr, LoxyKeys.SOLAR_LEVEL, 30);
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
        int accent = num(cr, LoxyKeys.ACCENT_COLOR, 0);
        mAccent = accent != 0 ? accent : com.loxy.common.LoxyDesign.accent(getContext());
        mClockFace = str(cr, LoxyKeys.CLOCK_STYLE, "LOXY_GLASS");
        mClockPos = str(cr, LoxyKeys.CLOCK_POSITION, "top");
        mClockGlass = bool(cr, LoxyKeys.CLOCK_GLASS, true);
        mClockWeight = num(cr, LoxyKeys.CLOCK_WEIGHT, 500);
        String overlays = Settings.Secure.getString(cr,
                Settings.Secure.THEME_CUSTOMIZATION_OVERLAY_PACKAGES);
        mShape = "squircle";
        if (overlays != null) {
            for (String s : new String[] {"circle", "rounded", "teardrop", "hexagon", "pebble"}) {
                if (overlays.contains("com.loxy.overlay.shape." + s)) mShape = s;
            }
        }
        mDockMaterial = material(cr, LoxyMaterial.DOCK);
        mShadeMaterial = material(cr, LoxyMaterial.SHADE);
        mNotifCard = str(cr, LoxyKeys.NOTIF_CARD_STYLE, "pixel");
        mIsland = str(cr, LoxyKeys.ISLAND_MODE, "auto");
        mScreenOff = str(cr, LoxyKeys.SCREEN_OFF_ANIM, "fade");
        mWallEffect = str(cr, LoxyKeys.WALL_EFFECT, "rain");
        mLock3dObject = bool(cr, "loxy_lock_3d_object", true);
        mAppear.snapTo(0.96f);
        mAppear.animateTo(1f);
        invalidate();
    }

    /** Staged (not yet applied) values; they win over the stored ones in the preview. */
    public void setStaged(java.util.Map<String, Object> staged) {
        mStaged = staged != null ? staged : java.util.Collections.emptyMap();
    }

    private String str(ContentResolver cr, String key, String def) {
        Object v = mStaged.get(key);
        return v != null ? String.valueOf(v) : LoxyKeys.getString(cr, key, def);
    }

    private int num(ContentResolver cr, String key, int def) {
        Object v = mStaged.get(key);
        if (LoxyKeys.ACCENT_COLOR.equals(key)) v = mStaged.get(LoxySecureDataStore.V_ACCENT);
        if (v instanceof Integer) return (Integer) v;
        if (v instanceof String) {
            String s = (String) v;
            try {
                return s.startsWith("#") ? Color.parseColor(s) : Integer.parseInt(s);
            } catch (IllegalArgumentException e) {
                if (LoxyKeys.ACCENT_COLOR.equals(key)) return 0;
            }
        }
        return LoxyKeys.getInt(cr, key, def);
    }

    private boolean bool(ContentResolver cr, String key, boolean def) {
        Object v = mStaged.get(key);
        return v instanceof Boolean ? (Boolean) v : LoxyKeys.getBool(cr, key, def);
    }

    private int material(ContentResolver cr, String surface) {
        return num(cr, LoxyKeys.MATERIAL_PREFIX + surface, LoxyMaterial.get(cr, surface));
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
        drawPageExtras(c, screen, d);
        drawTestOverlay(c, screen, d);
    }

    /** The Loxy UI page this preview belongs to (changes what it shows). */
    public void setPage(String page) {
        mPage = page != null ? page : "";
        invalidate();
    }

    /** Plays the page test inside the preview (never the real screen / reboot). */
    public void playTest() {
        mTestSpring.snapTo(0f);
        mTestSpring.animateTo(1f);
        if ("loxy_page_lockscreen".equals(mPage) || "loxy_page_display".equals(mPage)) {
            mAppear.snapTo(0.85f);
            mAppear.animateTo(1f);
            mCrystalVelocity = 0.42f;
        }
    }

    @Override
    public boolean onTouchEvent(android.view.MotionEvent event) {
        if ("loxy_page_lockscreen".equals(mPage) || "loxy_page_display".equals(mPage)) {
            switch (event.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    mDownTouchX = event.getX();
                    mDownTouchY = event.getY();
                    mDraggingCrystal = true;
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    return true;
                case android.view.MotionEvent.ACTION_MOVE:
                    if (mDraggingCrystal) {
                        float dx = event.getX() - mDownTouchX;
                        float dy = event.getY() - mDownTouchY;
                        mCrystalSpin += dx * 0.02f;
                        mCrystalTilt = Math.max(-0.55f, Math.min(0.55f, mCrystalTilt - dy * 0.01f));
                        mCrystalVelocity = dx * 0.035f;
                        mDownTouchX = event.getX();
                        mDownTouchY = event.getY();
                        invalidate();
                    }
                    return true;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    mDraggingCrystal = false;
                    mCrystalVelocity = Math.max(-0.25f, Math.min(0.25f, mCrystalVelocity));
                    performClick();
                    invalidate();
                    return true;
            }
        }
        return super.onTouchEvent(event);
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    private void drawPageExtras(Canvas c, RectF screen, float d) {
        if ("loxy_page_notifications".equals(mPage)) {
            float r = "ios".equals(mNotifCard) ? 26 : "oneui".equals(mNotifCard) ? 24
                    : "minimal".equals(mNotifCard) ? 10 : 16;
            RectF card = new RectF(screen.left + 8 * d, screen.top + screen.height() * 0.2f,
                    screen.right - 8 * d, screen.top + screen.height() * 0.2f + 30 * d);
            if (mTest > 0.001f) {
                // Mini "Çentikten Kopma": a black drop leaves the top and becomes the card.
                float t = mTest;
                float w = 14 * d + (card.width() - 14 * d) * t;
                float h = 6 * d + (card.height() - 6 * d) * t;
                float top = screen.top + 4 * d + (card.top - screen.top - 4 * d) * t;
                RectF drop = new RectF(screen.centerX() - w / 2, top, screen.centerX() + w / 2,
                        top + h);
                mPaint.setColor(blend(Color.BLACK, mSurface, t));
                drawSquircle(c, drop, Math.min(r * d * 0.6f, h / 2), LoxySquircle.N_CARD);
            } else {
                mPaint.setColor(mSurface);
                drawSquircle(c, card, r * d * 0.6f, LoxySquircle.N_CARD);
                mPaint.setColor(mAccent);
                c.drawCircle(card.left + 14 * d, card.centerY(), 7 * d, mPaint);
                mPaint.setColor(withAlpha(mOnSurface, 160));
                c.drawRect(card.left + 26 * d, card.centerY() - 6 * d, card.right - 30 * d,
                        card.centerY() - 3 * d, mPaint);
                mPaint.setColor(withAlpha(mOnSurface, 90));
                c.drawRect(card.left + 26 * d, card.centerY() + 2 * d, card.right - 14 * d,
                        card.centerY() + 5 * d, mPaint);
            }
        } else if ("loxy_page_island".equals(mPage) && !"off".equals(mIsland)) {
            mPaint.setColor(Color.BLACK);
            if ("nowbar".equals(mIsland)) {
                RectF bar = new RectF(screen.left + 14 * d, screen.bottom - 30 * d - mTest * 8 * d,
                        screen.right - 14 * d, screen.bottom - 18 * d);
                drawSquircle(c, bar, bar.height() / 2, LoxySquircle.N_CARD);
            } else if ("notch".equals(mIsland)) {
                float w = screen.width() * 0.34f * (1f + mTest * 0.5f);
                RectF n = new RectF(screen.centerX() - w / 2, screen.top - 6 * d,
                        screen.centerX() + w / 2, screen.top + 9 * d + mTest * 10 * d);
                drawSquircle(c, n, 8 * d, LoxySquircle.N_CARD);
            } else {
                float w = 22 * d * (1f + mTest * 1.6f);
                float h = 8 * d * (1f + mTest * 0.9f);
                RectF p = new RectF(screen.centerX() - w / 2, screen.top + 6 * d,
                        screen.centerX() + w / 2, screen.top + 6 * d + h);
                drawSquircle(c, p, h / 2, LoxySquircle.N_CARD);
            }
        } else if ("loxy_page_lockscreen".equals(mPage) || "loxy_page_display".equals(mPage)) {
            drawLockscreenPreview(c, screen, d);
        }
    }

    private void drawLockscreenPreview(Canvas c, RectF screen, float d) {
        int save = c.save();
        mPath.reset();
        LoxySquircle.addRect(mPath, screen, 23 * d, LoxySquircle.N_ICON);
        c.clipPath(mPath);

        // Update 3D crystal spin physics
        if (!mDraggingCrystal) {
            mCrystalSpin += 0.016f + mCrystalVelocity;
            mCrystalVelocity *= 0.96f;
            mCrystalTilt *= 0.95f;
        }

        float cx = screen.centerX();
        float cy = screen.top + screen.height() * 0.52f;
        float cw = screen.width() * 0.27f;
        float ch = screen.height() * 0.18f;

        float rot = mCrystalSpin;
        float cosR = (float) Math.cos(rot);
        float sinR = (float) Math.sin(rot);

        // 3D projected crystal facet vertices with rotation & tilt
        float topApexX = cx, topApexY = cy - ch;
        float botApexX = cx, botApexY = cy + ch;
        float midLeftX = cx - cw * cosR, midLeftY = cy + cw * 0.18f * sinR + mCrystalTilt * ch;
        float midRightX = cx + cw * cosR, midRightY = cy - cw * 0.18f * sinR - mCrystalTilt * ch;
        float shoulderLX = cx - cw * 0.65f * cosR + cw * 0.25f * sinR;
        float shoulderLY = cy - ch * 0.45f + mCrystalTilt * ch * 0.4f;
        float shoulderRX = cx + cw * 0.65f * cosR - cw * 0.25f * sinR;
        float shoulderRY = cy - ch * 0.45f - mCrystalTilt * ch * 0.4f;
        float centerPeakX = cx + cw * 0.45f * sinR;
        float centerPeakY = cy - ch * 0.08f + mCrystalTilt * ch * 0.5f;

        if (mLock3dObject) {
            // Glowing 3D crystal translucent facet fills
            Paint polyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            polyPaint.setStyle(Paint.Style.FILL);
            polyPaint.setColor(withAlpha(mAccent, 55));

            Path facetPath = new Path();
            facetPath.moveTo(topApexX, topApexY);
            facetPath.lineTo(shoulderLX, shoulderLY);
            facetPath.lineTo(centerPeakX, centerPeakY);
            facetPath.close();
            c.drawPath(facetPath, polyPaint);

            facetPath.reset();
            facetPath.moveTo(topApexX, topApexY);
            facetPath.lineTo(shoulderRX, shoulderRY);
            facetPath.lineTo(centerPeakX, centerPeakY);
            facetPath.close();
            c.drawPath(facetPath, polyPaint);

            polyPaint.setColor(withAlpha(mAccent, 35));
            facetPath.reset();
            facetPath.moveTo(shoulderLX, shoulderLY);
            facetPath.lineTo(midLeftX, midLeftY);
            facetPath.lineTo(centerPeakX, centerPeakY);
            facetPath.close();
            c.drawPath(facetPath, polyPaint);

            facetPath.reset();
            facetPath.moveTo(shoulderRX, shoulderRY);
            facetPath.lineTo(midRightX, midRightY);
            facetPath.lineTo(centerPeakX, centerPeakY);
            facetPath.close();
            c.drawPath(facetPath, polyPaint);

            // Pavilion bottom facets
            polyPaint.setColor(withAlpha(mAccent, 70));
            facetPath.reset();
            facetPath.moveTo(centerPeakX, centerPeakY);
            facetPath.lineTo(midLeftX, midLeftY);
            facetPath.lineTo(botApexX, botApexY);
            facetPath.close();
            c.drawPath(facetPath, polyPaint);

            facetPath.reset();
            facetPath.moveTo(centerPeakX, centerPeakY);
            facetPath.lineTo(midRightX, midRightY);
            facetPath.lineTo(botApexX, botApexY);
            facetPath.close();
            c.drawPath(facetPath, polyPaint);

            // 3D Crystal facet ridge wireframe
            Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            linePaint.setStyle(Paint.Style.STROKE);
            linePaint.setColor(withAlpha(mAccent, 210));
            linePaint.setStrokeWidth(1.2f * d);

            c.drawLine(topApexX, topApexY, shoulderLX, shoulderLY, linePaint);
            c.drawLine(topApexX, topApexY, shoulderRX, shoulderRY, linePaint);
            c.drawLine(shoulderLX, shoulderLY, midLeftX, midLeftY, linePaint);
            c.drawLine(shoulderRX, shoulderRY, midRightX, midRightY, linePaint);
            c.drawLine(midLeftX, midLeftY, botApexX, botApexY, linePaint);
            c.drawLine(midRightX, midRightY, botApexX, botApexY, linePaint);
            c.drawLine(topApexX, topApexY, centerPeakX, centerPeakY, linePaint);
            c.drawLine(shoulderLX, shoulderLY, centerPeakX, centerPeakY, linePaint);
            c.drawLine(shoulderRX, shoulderRY, centerPeakX, centerPeakY, linePaint);
            c.drawLine(midLeftX, midLeftY, centerPeakX, centerPeakY, linePaint);
            c.drawLine(midRightX, midRightY, centerPeakX, centerPeakY, linePaint);
            c.drawLine(centerPeakX, centerPeakY, botApexX, botApexY, linePaint);

            // Protruding crown peak specular highlight
            Paint glintP = new Paint(Paint.ANTI_ALIAS_FLAG);
            glintP.setStyle(Paint.Style.FILL);
            glintP.setColor(0xE0FFFFFF);
            c.drawCircle(centerPeakX, centerPeakY, 2.2f * d, glintP);
        }

        // Falling Rain Simulation with 3D Crystal Facet Collision Physics
        if ("rain".equals(mWallEffect)) {
            long now = System.currentTimeMillis();
            Paint dropPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            dropPaint.setStrokeCap(Paint.Cap.ROUND);

            for (int i = 0; i < 34; i++) {
                float seedX = (float) Math.sin(i * 997.0) * 0.5f + 0.5f;
                float rx = screen.left + 6 * d + seedX * (screen.width() - 12 * d);
                float speed = 0.44f + ((i % 5) * 0.14f);
                float travelDist = screen.height() * 0.88f;
                float ry = screen.top + ((now * speed + i * 47) % travelDist);

                float cdx = Math.abs(rx - cx);
                float slopeY = (topApexY) + (ch * 0.94f * (cdx / Math.max(1f, cw))) + mCrystalTilt * ch * 0.35f;

                if (mLock3dObject && cdx <= cw && ry >= slopeY - 3 * d && ry <= slopeY + 18 * d) {
                    // Splash collision on 3D crystal facet!
                    dropPaint.setStyle(Paint.Style.FILL);
                    dropPaint.setColor(0xFFFFFFFF);
                    c.drawCircle(rx, slopeY, 2.0f * d, dropPaint);

                    dropPaint.setStyle(Paint.Style.STROKE);
                    dropPaint.setStrokeWidth(1.25f * d);
                    dropPaint.setColor(withAlpha(mAccent, 245));
                    float bounceDir = rx >= cx ? 1f : -1f;
                    c.drawLine(rx, slopeY, rx + bounceDir * 6f * d, slopeY - 4f * d, dropPaint);
                    c.drawLine(rx, slopeY, rx + bounceDir * 3f * d, slopeY - 6f * d, dropPaint);

                    // Micro spray droplets bouncing off
                    dropPaint.setStyle(Paint.Style.FILL);
                    dropPaint.setColor(withAlpha(0xFFBAE6FD, 220));
                    c.drawCircle(rx + bounceDir * 7f * d, slopeY - 5f * d, 1.2f * d, dropPaint);
                    c.drawCircle(rx + bounceDir * 4f * d, slopeY - 7f * d, 1.0f * d, dropPaint);
                } else if (ry < (mLock3dObject && cdx <= cw ? slopeY : screen.bottom - 16 * d)) {
                    // Falling rain streak
                    dropPaint.setStyle(Paint.Style.STROKE);
                    dropPaint.setStrokeWidth(1.15f * d);
                    dropPaint.setColor(withAlpha(0xFFA0D8EF, 150));
                    c.drawLine(rx, ry, rx - 1.2f * d, ry - 7.5f * d, dropPaint);
                }
            }
        }

        c.restoreToCount(save);
        postInvalidateOnAnimation();
    }

    private void drawTestOverlay(Canvas c, RectF screen, float d) {
        if (mTest <= 0.001f || !"loxy_page_motion".equals(mPage)) return;
        float t = mTest;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.BLACK);
        int save = c.save();
        mPath.reset();
        LoxySquircle.addRect(mPath, screen, 23 * d, LoxySquircle.N_ICON);
        c.clipPath(mPath);
        switch (mScreenOff) {
            case "crt": {
                float half = screen.height() / 2f * (1f - Math.min(1f, t * 1.4f)) + d;
                float halfW = screen.width() / 2f * (t > 0.7f ? 1f - (t - 0.7f) / 0.3f : 1f);
                c.drawRect(screen.left, screen.top, screen.right, screen.centerY() - half, p);
                c.drawRect(screen.left, screen.centerY() + half, screen.right, screen.bottom, p);
                c.drawRect(screen.left, screen.top, screen.centerX() - halfW, screen.bottom, p);
                c.drawRect(screen.centerX() + halfW, screen.top, screen.right, screen.bottom, p);
                break;
            }
            case "sweep":
                c.drawRect(screen.left, screen.top, screen.right,
                        screen.top + screen.height() * t, p);
                break;
            case "crystal":
            case "notch": {
                float cy = "notch".equals(mScreenOff) ? screen.top + 8 * d : screen.centerY();
                float r = (float) Math.hypot(screen.width(), screen.height()) * (1f - t);
                Path hole = new Path();
                hole.addCircle(screen.centerX(), cy, Math.max(0f, r), Path.Direction.CW);
                hole.setFillType(Path.FillType.INVERSE_WINDING);
                c.drawPath(hole, p);
                break;
            }
            case "off":
                break;
            default: // fade
                p.setAlpha(Math.round(255 * t));
                c.drawRect(screen, p);
        }
        c.restoreToCount(save);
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
