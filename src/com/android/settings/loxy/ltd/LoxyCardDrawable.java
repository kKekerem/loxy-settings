/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy.ltd;

import android.app.ActivityThread;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.util.AttributeSet;

import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyMaterial;
import com.loxy.common.LoxySpringValue;
import com.loxy.common.LoxySquircle;

import org.xmlpull.v1.XmlPullParser;

/**
 * Loxy Tasarım Dili grouped-list card (iOS-style inset grouped list).
 *
 * <p>Replaces SettingsLib's {@code settingslib_round_background_*} drawables (overridden by name
 * in Settings' res/drawable-v36), so every grouped preference in Settings becomes part of one
 * G2-squircle card per group: corners only on the first / last row, a hairline separator between
 * rows (inset like iOS when the row has an icon), spring-driven press feedback instead of a ripple
 * and the user's material for the {@link LoxyMaterial#CARD} surface.
 *
 * <p>Inflated from XML as {@code <drawable class="...LoxyCardDrawable$Top"/>} etc.
 */
@androidx.annotation.Keep
public class LoxyCardDrawable extends Drawable {
    public static final int SINGLE = 0;
    public static final int TOP = 1;
    public static final int CENTER = 2;
    public static final int BOTTOM = 3;

    static final int NORMAL = 0;
    static final int SELECTED = 1;
    static final int HIGHLIGHTED = 2;

    private final int mPosition;
    private final int mVariant;
    private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mPath = new Path();
    private final RectF mCard = new RectF();
    private float mDensity = 1f;
    private boolean mPressed;
    private boolean mHasIconSpace;
    private float mPress;
    private int mAlpha = 255;
    private LoxySpringValue mPressSpring;

    public static void resetCache() {
        Colors.resetCache();
    }

    public static void resetColorCache() {
        Colors.resetCache();
    }

    protected LoxyCardDrawable(int position, int variant) {
        mPosition = position;
        mVariant = variant;
        mLine.setStyle(Paint.Style.STROKE);
    }

    // ------------------------------------------------------------------ variants
    public static class Single extends LoxyCardDrawable {
        public Single() { super(SINGLE, NORMAL); }
    }

    public static class Top extends LoxyCardDrawable {
        public Top() { super(TOP, NORMAL); }
    }

    public static class Center extends LoxyCardDrawable {
        public Center() { super(CENTER, NORMAL); }
    }

    public static class Bottom extends LoxyCardDrawable {
        public Bottom() { super(BOTTOM, NORMAL); }
    }

    public static class SingleSelected extends LoxyCardDrawable {
        public SingleSelected() { super(SINGLE, SELECTED); }
    }

    public static class TopSelected extends LoxyCardDrawable {
        public TopSelected() { super(TOP, SELECTED); }
    }

    public static class CenterSelected extends LoxyCardDrawable {
        public CenterSelected() { super(CENTER, SELECTED); }
    }

    public static class BottomSelected extends LoxyCardDrawable {
        public BottomSelected() { super(BOTTOM, SELECTED); }
    }

    public static class SingleHighlighted extends LoxyCardDrawable {
        public SingleHighlighted() { super(SINGLE, HIGHLIGHTED); }
    }

    public static class TopHighlighted extends LoxyCardDrawable {
        public TopHighlighted() { super(TOP, HIGHLIGHTED); }
    }

    public static class CenterHighlighted extends LoxyCardDrawable {
        public CenterHighlighted() { super(CENTER, HIGHLIGHTED); }
    }

    public static class BottomHighlighted extends LoxyCardDrawable {
        public BottomHighlighted() { super(BOTTOM, HIGHLIGHTED); }
    }

    // ---------------------------------------------------------------- inflation
    @Override
    public void inflate(Resources r, XmlPullParser parser, AttributeSet attrs,
            Resources.Theme theme) {
        mDensity = r.getDisplayMetrics().density;
    }

    private float dp(float v) {
        return v * mDensity;
    }

    /** Horizontal padding = page margin + card padding (same as the stock 32 dp). */
    @Override
    public boolean getPadding(Rect padding) {
        int h = Math.round(dp(LoxyDesign.PAGE_MARGIN + LoxyDesign.CARD_PADDING));
        padding.set(h, 0, h, 0);
        return true;
    }

    // -------------------------------------------------------------------- state
    @Override
    public boolean isStateful() {
        return true;
    }

    @Override
    protected boolean onStateChange(int[] state) {
        boolean pressed = false;
        boolean iconSpace = false;
        for (int s : state) {
            if (s == android.R.attr.state_pressed) pressed = true;
            if (s == com.android.settingslib.widget.theme.R.attr.state_has_icon_space) {
                iconSpace = true;
            }
        }
        boolean changed = iconSpace != mHasIconSpace;
        mHasIconSpace = iconSpace;
        if (pressed != mPressed) {
            mPressed = pressed;
            if (mPressSpring == null) {
                mPressSpring = new LoxySpringValue(mPress, LoxyDesign.SPRING_PRESS,
                        (v, vel, done) -> {
                            mPress = Math.max(0f, Math.min(1f, v));
                            invalidateSelf();
                        });
            }
            mPressSpring.animateTo(pressed ? 1f : 0f);
            changed = true;
        }
        return changed;
    }

    @Override
    public void jumpToCurrentState() {
        if (mPressSpring != null) mPressSpring.snapTo(mPressed ? 1f : 0f);
        mPress = mPressed ? 1f : 0f;
    }

    // --------------------------------------------------------------------- draw
    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        if (b.isEmpty()) return;
        Colors c = Colors.get();
        float margin = dp(LoxyDesign.PAGE_MARGIN);
        mCard.set(b.left + margin, b.top, b.right - margin, b.bottom);
        float r = dp(LoxyDesign.RADIUS_M);

        int fill = mix(c.card, c.cardPressed, mPress);
        if (mVariant == SELECTED) fill = LoxyDesign.tint(fill, c.accent, 0.16f);
        if (mVariant == HIGHLIGHTED) fill = LoxyDesign.tint(fill, c.accent, 0.24f);
        mFill.setColor(fill);
        mFill.setAlpha(Math.round(c.fillAlpha * (mAlpha / 255f)));

        mPath.reset();
        RectF shape = new RectF(mCard);
        if (mPosition == TOP) shape.bottom += r * 2;
        if (mPosition == BOTTOM) shape.top -= r * 2;
        int save = canvas.save();
        canvas.clipRect(mCard);
        if (mPosition == CENTER) {
            mPath.addRect(mCard, Path.Direction.CW);
        } else {
            LoxySquircle.addRect(mPath, shape, r, LoxySquircle.N_CARD);
        }
        canvas.drawPath(mPath, mFill);

        // Seamless border divider: liquid glass has translucent white perimeter;
        // solid card has a delicate hairline outline to delineate the card seamlessly.
        if (c.glass) {
            mLine.setColor(0x2EFFFFFF);
            mLine.setStrokeWidth(Math.max(1f, dp(1f)));
            canvas.drawPath(mPath, mLine);
        } else {
            int outlineColor = (c.theme == LoxyDesign.THEME_LIGHT) ? 0x0A000000 : 0x12FFFFFF;
            mLine.setColor(outlineColor);
            mLine.setStrokeWidth(Math.max(1f, dp(0.75f)));
            canvas.drawPath(mPath, mLine);
        }
        canvas.restoreToCount(save);

        // Hairline separator above every row except the first one of the group.
        if (mPosition == CENTER || mPosition == BOTTOM) {
            float start = mCard.left + dp(LoxyDesign.CARD_PADDING)
                    + (mHasIconSpace ? dp(LoxyDesign.ICON_SIZE + LoxyDesign.ICON_GAP) : 0f);
            float y = mCard.top + Math.max(0.5f, dp(LoxyDesign.SEPARATOR_WIDTH)) / 2f;
            mLine.setColor(c.separator);
            mLine.setStrokeWidth(Math.max(1f, dp(LoxyDesign.SEPARATOR_WIDTH)));
            canvas.drawLine(start, y, mCard.right, y, mLine);
        }
    }

    private static int mix(int a, int b, float t) {
        if (t <= 0f) return a;
        if (t >= 1f) return b;
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        return 0xFF000000
                | (Math.round(ar + (br - ar) * t) << 16)
                | (Math.round(ag + (bg - ag) * t) << 8)
                | Math.round(ab + (bb - ab) * t);
    }

    @Override
    public void getOutline(Outline outline) {
        Rect b = getBounds();
        float margin = dp(LoxyDesign.PAGE_MARGIN);
        float r = dp(LoxyDesign.RADIUS_M);
        Rect card = new Rect(Math.round(b.left + margin), b.top, Math.round(b.right - margin),
                b.bottom);
        if (mPosition == SINGLE) {
            outline.setRoundRect(card, r);
        } else {
            outline.setRect(card);
        }
    }

    @Override
    public void setAlpha(int alpha) {
        mAlpha = alpha;
        invalidateSelf();
    }

    @Override
    public int getAlpha() {
        return mAlpha;
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        mFill.setColorFilter(colorFilter);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    @Override
    public ConstantState getConstantState() {
        return new State(mPosition, mVariant, mDensity);
    }

    private static final class State extends ConstantState {
        private final int mPos;
        private final int mVar;
        private final float mDen;

        State(int pos, int var, float den) {
            mPos = pos;
            mVar = var;
            mDen = den;
        }

        @Override
        public Drawable newDrawable() {
            LoxyCardDrawable d = new LoxyCardDrawable(mPos, mVar);
            d.mDensity = mDen;
            return d;
        }

        @Override
        public int getChangingConfigurations() {
            return 0;
        }
    }

    // ------------------------------------------------------------- colour cache
    /** Theme colours, re-read at most twice a second (they need a Settings.Secure lookup). */
    public static final class Colors {
        private static Colors sCache;
        private static long sTime;
        private static int sUiMode = -1;

        int card;
        int cardPressed;
        int separator;
        int accent;
        int switchOff;
        int theme;
        int fillAlpha = 255;
        boolean glass;

        public static void resetCache() {
            sCache = null;
        }

        static Colors get() {
            Context ctx = ActivityThread.currentApplication();
            long now = SystemClock.uptimeMillis();
            int uiMode = ctx != null ? ctx.getResources().getConfiguration().uiMode : 0;
            if (sCache != null && now - sTime < 500 && uiMode == sUiMode) return sCache;
            Colors c = new Colors();
            c.theme = ctx == null ? LoxyDesign.THEME_DARK : LoxyDesign.theme(ctx);
            if (ctx == null) {
                c.card = LoxyDesign.CARD[LoxyDesign.THEME_DARK];
                c.cardPressed = LoxyDesign.CARD_PRESSED[LoxyDesign.THEME_DARK];
                c.separator = LoxyDesign.SEPARATOR[LoxyDesign.THEME_DARK];
                c.accent = LoxyDesign.ACCENT_FALLBACK;
                c.switchOff = LoxyDesign.SWITCH_OFF[LoxyDesign.THEME_DARK];
            } else {
                c.card = LoxyDesign.card(ctx);
                c.cardPressed = LoxyDesign.cardPressed(ctx);
                c.separator = LoxyDesign.separator(ctx);
                c.accent = LoxyDesign.accent(ctx);
                c.switchOff = LoxyDesign.switchOff(ctx);
                int material;
                try {
                    material = LoxyMaterial.get(ctx.getContentResolver(), LoxyMaterial.CARD);
                } catch (RuntimeException e) {
                    material = LoxyMaterial.OPAQUE;
                }
                c.glass = material == LoxyMaterial.GLASS;
                c.fillAlpha = material == LoxyMaterial.TRANSLUCENT ? 190
                        : material == LoxyMaterial.TRANSPARENT ? 70
                        : material == LoxyMaterial.GLASS ? 150 : 255;
            }
            sCache = c;
            sTime = now;
            sUiMode = uiMode;
            return c;
        }
    }
}
