/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.android.settings.loxy.ltd.LoxyCardDrawable;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxySpringValue;
import com.loxy.common.LoxySquircle;
import com.loxy.common.LoxySquircleDrawable;

import java.util.Date;
import java.util.Locale;

/**
 * Building blocks shared by the Loxy UI editors (lock-screen widgets, lock-screen shortcuts,
 * volume panel position): LTD text styles, pill buttons with a spring press, grouped cards drawn
 * by {@link LoxyCardDrawable} and the phone-shaped lock-screen mock.
 */
final class LoxyEditorUi {
    private LoxyEditorUi() {}

    static int dp(Context c, float v) {
        return LoxyDesign.dpi(c, v);
    }

    static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    /** Full display size in px, portrait order: {width, height} with width <= height. */
    static int[] screenSize(Context c) {
        int w = 0;
        int h = 0;
        try {
            WindowManager wm = c.getSystemService(WindowManager.class);
            if (wm != null) {
                Rect b = wm.getMaximumWindowMetrics().getBounds();
                w = b.width();
                h = b.height();
            }
        } catch (RuntimeException ignored) {
            // fall back to the display metrics below
        }
        if (w <= 0 || h <= 0) {
            DisplayMetrics m = c.getResources().getDisplayMetrics();
            w = m.widthPixels;
            h = m.heightPixels;
        }
        return new int[] {Math.max(1, Math.min(w, h)), Math.max(1, Math.max(w, h))};
    }

    /**
     * Width of a phone mock that fits {@code availWidth} and keeps the whole phone within
     * {@code maxHeightFraction} of the display height.
     */
    static float phoneWidth(Context c, int availWidth, int[] real, float maxHeightFraction) {
        float aspect = real[1] / (float) real[0];
        float w = Math.min(availWidth - 2 * LoxyDesign.dp(c, 24), LoxyDesign.dp(c, 280));
        float maxH = c.getResources().getDisplayMetrics().heightPixels * maxHeightFraction;
        return Math.max(LoxyDesign.dp(c, 150), Math.min(w, maxH / aspect));
    }

    // ------------------------------------------------------------------- text
    static TextView text(Context c, CharSequence s, float sp, int weight, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTypeface(Typeface.create(Typeface.DEFAULT, weight, false));
        t.setTextColor(color);
        return t;
    }

    /** Group header above a card (LTD 12 sp / 600, secondary colour). */
    static TextView header(Context c, CharSequence s) {
        TextView t = text(c, s, LoxyDesign.TYPE_GROUP_HEADER, LoxyDesign.WEIGHT_TITLE,
                LoxyDesign.textSecondary(c));
        int h = dp(c, LoxyDesign.PAGE_MARGIN + LoxyDesign.CARD_PADDING);
        t.setPadding(h, dp(c, LoxyDesign.GROUP_GAP), h, dp(c, LoxyDesign.GROUP_HEADER_GAP));
        return t;
    }

    /** Short explanatory line inside the page margins. */
    static TextView body(Context c, CharSequence s) {
        TextView t = text(c, s, LoxyDesign.TYPE_ROW_SUMMARY, LoxyDesign.WEIGHT_BODY,
                LoxyDesign.textSecondary(c));
        int h = dp(c, LoxyDesign.PAGE_MARGIN + LoxyDesign.CARD_PADDING);
        t.setPadding(h, dp(c, 6), h, dp(c, 6));
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        return t;
    }

    // ---------------------------------------------------------------- buttons
    /** LTD pill button (44 dp tall); {@code primary} = accent fill, otherwise accent tint. */
    static TextView button(Context c, CharSequence label, boolean primary, View.OnClickListener l) {
        int accent = LoxyDesign.accent(c);
        TextView b = text(c, label, LoxyDesign.TYPE_BUTTON, LoxyDesign.WEIGHT_TITLE,
                primary ? Color.WHITE : accent);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(c, LoxyDesign.BUTTON_HEIGHT));
        int pad = dp(c, 20);
        b.setPadding(pad, 0, pad, 0);
        b.setBackground(new LoxySquircleDrawable(
                primary ? accent : LoxyDesign.withAlpha(accent, 0.14f),
                LoxyDesign.dp(c, LoxyDesign.BUTTON_HEIGHT / 2f)));
        b.setFocusable(true);
        b.setOnClickListener(l);
        pressFeedback(b);
        return b;
    }

    /** Round 36 dp button for steppers and arrows; {@code description} is read by TalkBack. */
    static TextView roundButton(Context c, CharSequence glyph, CharSequence description,
            View.OnClickListener l) {
        int accent = LoxyDesign.accent(c);
        TextView b = text(c, glyph, 17f, LoxyDesign.WEIGHT_TITLE, accent);
        b.setGravity(Gravity.CENTER);
        int size = dp(c, 36);
        b.setBackground(new LoxySquircleDrawable(LoxyDesign.withAlpha(accent, 0.14f), size / 2f));
        b.setContentDescription(description);
        b.setFocusable(true);
        b.setOnClickListener(l);
        pressFeedback(b);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.setMarginStart(dp(c, 6));
        b.setLayoutParams(lp);
        return b;
    }

    static void setEnabled(View v, boolean enabled) {
        v.setEnabled(enabled);
        v.setAlpha(enabled ? 1f : 0.38f);
    }

    /** Spring press scale (LTD PRESS_SCALE) instead of a ripple. */
    static void pressFeedback(View v) {
        LoxySpringValue spring = new LoxySpringValue(1f, LoxyDesign.SPRING_PRESS,
                (val, vel, done) -> {
                    v.setScaleX(val);
                    v.setScaleY(val);
                });
        v.setOnTouchListener((view, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN && view.isEnabled()) {
                spring.animateTo(LoxyDesign.PRESS_SCALE);
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                spring.animateTo(1f);
            }
            return false;
        });
    }

    // ------------------------------------------------------------------ cards
    /** Card position of row {@code index} in a group of {@code count} rows. */
    static int position(int index, int count) {
        if (count <= 1) return LoxyCardDrawable.SINGLE;
        if (index == 0) return LoxyCardDrawable.TOP;
        if (index == count - 1) return LoxyCardDrawable.BOTTOM;
        return LoxyCardDrawable.CENTER;
    }

    /**
     * Gives {@code row} the stock SettingsLib grouped-card background for {@code position}
     * (the same drawables AOSP Settings uses, user decision 23 Oct) and the row padding.
     */
    static void card(View row, int position) {
        Context c = row.getContext();
        final int res;
        switch (position) {
            case LoxyCardDrawable.TOP:
                res = com.android.settingslib.widget.theme.R.drawable
                        .settingslib_round_background_top;
                break;
            case LoxyCardDrawable.CENTER:
                res = com.android.settingslib.widget.theme.R.drawable
                        .settingslib_round_background_center;
                break;
            case LoxyCardDrawable.BOTTOM:
                res = com.android.settingslib.widget.theme.R.drawable
                        .settingslib_round_background_bottom;
                break;
            default:
                res = com.android.settingslib.widget.theme.R.drawable.settingslib_round_background;
        }
        row.setBackground(c.getDrawable(res));
        int h = dp(c, LoxyDesign.PAGE_MARGIN + LoxyDesign.CARD_PADDING);
        int v = dp(c, 10);
        row.setPadding(h, v, h, v);
        row.setMinimumHeight(dp(c, LoxyDesign.ROW_ONE_LINE));
    }

    /** Card row: optional icon, title, optional summary and an optional trailing view. */
    static LinearLayout row(Context c, Drawable icon, CharSequence title, CharSequence summary,
            View trailing) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        if (icon != null) {
            ImageView iv = new ImageView(c);
            iv.setImageDrawable(icon);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            int s = dp(c, 32);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(s, s);
            lp.setMarginEnd(dp(c, LoxyDesign.ICON_GAP));
            row.addView(iv, lp);
        }
        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = text(c, title, LoxyDesign.TYPE_ROW, LoxyDesign.WEIGHT_ROW,
                LoxyDesign.textPrimary(c));
        t.setSingleLine();
        t.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(t);
        if (!TextUtils.isEmpty(summary)) {
            TextView s = text(c, summary, LoxyDesign.TYPE_ROW_SUMMARY, LoxyDesign.WEIGHT_BODY,
                    LoxyDesign.textSecondary(c));
            s.setSingleLine();
            s.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(s);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (trailing != null) row.addView(trailing);
        return row;
    }

    /** Draws {@code d} centred in {@code box}, scaled to fit (aspect kept). */
    static void drawFit(Canvas c, Drawable d, RectF box) {
        int iw = d.getIntrinsicWidth();
        int ih = d.getIntrinsicHeight();
        float w = box.width();
        float h = box.height();
        if (iw > 0 && ih > 0) {
            float s = Math.min(box.width() / iw, box.height() / ih);
            w = iw * s;
            h = ih * s;
        }
        int l = Math.round(box.centerX() - w / 2f);
        int t = Math.round(box.centerY() - h / 2f);
        d.setBounds(l, t, l + Math.round(w), t + Math.round(h));
        d.draw(c);
    }

    // ------------------------------------------------------------- phone mock
    /**
     * Phone-shaped lock-screen mock: squircle body, wallpaper gradient, camera, clock and the two
     * bottom shortcut slots. Real device dp map to mock px through {@link #dp(float)} so positions
     * and sizes follow the real lock screen.
     */
    static final class PhoneMock {
        final RectF body = new RectF();
        final RectF screen = new RectF();
        final Path screenPath = new Path();
        private final Path mBodyPath = new Path();
        private final Path mPath = new Path();
        private final RectF mRect = new RectF();
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mWall = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mText = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Context mContext;
        private final float mDensity;
        private final Typeface mClockFace;
        private final Typeface mDateFace;
        /** Real px -> mock px. */
        private float mScale = 1f;

        PhoneMock(Context c) {
            mContext = c;
            mDensity = c.getResources().getDisplayMetrics().density;
            mText.setTextAlign(Paint.Align.CENTER);
            mClockFace = Typeface.create(Typeface.DEFAULT, 500, false);
            mDateFace = Typeface.create(Typeface.DEFAULT, LoxyDesign.WEIGHT_ROW, false);
        }

        private static float bezel(float width) {
            return Math.max(2f, width * 0.014f);
        }

        /** Total mock height for a phone {@code width} px wide. */
        static float heightFor(float width, int[] real) {
            float b = bezel(width);
            return (width - 2 * b) * real[1] / (float) real[0] + 2 * b;
        }

        void layout(float left, float top, float width, int[] real) {
            float b = bezel(width);
            float screenW = width - 2 * b;
            float screenH = screenW * real[1] / (float) real[0];
            body.set(left, top, left + width, top + screenH + 2 * b);
            screen.set(left + b, top + b, left + width - b, top + b + screenH);
            mScale = screenW / real[0];
            float r = width * 0.12f;
            mBodyPath.reset();
            LoxySquircle.addRect(mBodyPath, body, r, LoxySquircle.N_ICON);
            screenPath.reset();
            LoxySquircle.addRect(screenPath, screen, r - b, LoxySquircle.N_ICON);
            int accent = LoxyDesign.accent(mContext);
            mWall.setShader(new LinearGradient(screen.left, screen.top, screen.right,
                    screen.bottom, LoxyDesign.tint(0xFF1A1C24, accent, 0.5f), 0xFF0B0B10,
                    Shader.TileMode.CLAMP));
        }

        /** Device dp -> mock px. */
        float dp(float v) {
            return v * mDensity * mScale;
        }

        void drawBackground(Canvas c) {
            mPaint.setColor(0xFF2C2C2E);
            c.drawPath(mBodyPath, mPaint);
            c.drawPath(screenPath, mWall);
            mPaint.setColor(Color.BLACK);
            c.drawCircle(screen.centerX(), screen.top + dp(16), Math.max(2f, dp(6)), mPaint);
        }

        /** Date line and the large clock in the top part of the lock screen. */
        void drawClock(Canvas c) {
            Date now = new Date();
            String time = DateFormat.format(
                    DateFormat.is24HourFormat(mContext) ? "HH:mm" : "h:mm", now).toString();
            String date = DateFormat.format(DateFormat.getBestDateTimePattern(
                    Locale.getDefault(), "EEEEdMMMM"), now).toString();
            float cx = screen.centerX();
            mText.setColor(0xD9FFFFFF);
            mText.setTypeface(mDateFace);
            mText.setTextSize(screen.width() * 0.045f);
            c.drawText(date, cx, screen.top + screen.height() * 0.085f, mText);
            mText.setColor(Color.WHITE);
            mText.setTypeface(mClockFace);
            mText.setTextSize(screen.width() * 0.21f);
            c.drawText(time, cx, screen.top + screen.height() * 0.19f, mText);
        }

        /** Bottom shortcut slots (stock 52 dp buttons, 24 dp from the edges); null = empty. */
        void drawShortcuts(Canvas c, Drawable start, Drawable end, float startScale,
                float endScale) {
            float r = dp(26);
            float cy = screen.bottom - dp(24) - r;
            drawShortcut(c, start, screen.left + dp(24) + r, cy, r, startScale);
            drawShortcut(c, end, screen.right - dp(24) - r, cy, r, endScale);
            // Home indicator.
            mPaint.setColor(0x99FFFFFF);
            mRect.set(screen.centerX() - dp(54), screen.bottom - dp(12),
                    screen.centerX() + dp(54), screen.bottom - dp(8));
            mPath.reset();
            LoxySquircle.addRect(mPath, mRect, mRect.height() / 2f, LoxySquircle.N_CARD);
            c.drawPath(mPath, mPaint);
        }

        private void drawShortcut(Canvas c, Drawable icon, float cx, float cy, float r,
                float scale) {
            if (icon == null) return;
            int save = c.save();
            c.scale(scale, scale, cx, cy);
            mPaint.setColor(0x33FFFFFF);
            c.drawCircle(cx, cy, r, mPaint);
            float s = r * 1.15f;
            mRect.set(cx - s / 2f, cy - s / 2f, cx + s / 2f, cy + s / 2f);
            drawFit(c, icon, mRect);
            c.restoreToCount(save);
        }
    }
}
