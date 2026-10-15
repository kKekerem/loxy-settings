/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy.ltd;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;

import com.google.android.material.materialswitch.MaterialSwitch;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxySpringValue;

/**
 * Loxy Tasarım Dili switch: iOS-style pill (46×28 dp track, 24 dp white knob) whose knob slides
 * with a spring (Madde 24). Extends MaterialSwitch so every SettingsLib / Settings cast
 * (CompoundButton, SwitchCompat, MaterialSwitch) keeps working; only measuring and drawing
 * change. Taps toggle through CompoundButton as before.
 */
public class LoxySwitch extends MaterialSwitch {
    private final Paint mTrack = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mKnob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mRect = new RectF();
    private float mProgress;
    private LoxySpringValue mSpring;

    public LoxySwitch(Context context) {
        this(context, null);
    }

    public LoxySwitch(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public LoxySwitch(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        mProgress = isChecked() ? 1f : 0f;
        mKnob.setColor(Color.WHITE);
        float d = getResources().getDisplayMetrics().density;
        mKnob.setShadowLayer(1.5f * d, 0f, 0.75f * d, 0x33000000);
        mSpring = new LoxySpringValue(mProgress, LoxyDesign.SPRING, (v, vel, done) -> {
            mProgress = Math.max(0f, Math.min(1f, v));
            invalidate();
        });
        setShowText(false);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = Math.round(dp(LoxyDesign.SWITCH_WIDTH)) + getPaddingLeft() + getPaddingRight();
        int h = Math.round(dp(LoxyDesign.SWITCH_HEIGHT)) + getPaddingTop() + getPaddingBottom();
        setMeasuredDimension(resolveSize(w, widthMeasureSpec), resolveSize(h, heightMeasureSpec));
    }

    @Override
    public void setChecked(boolean checked) {
        boolean changed = checked != isChecked();
        super.setChecked(checked);
        // Called from the super constructor before our fields exist.
        if (mSpring == null) return;
        if (changed && isAttachedToWindow() && isLaidOut()) {
            mSpring.animateTo(checked ? 1f : 0f);
        } else {
            mSpring.snapTo(checked ? 1f : 0f);
        }
    }

    @Override
    public void jumpDrawablesToCurrentState() {
        super.jumpDrawablesToCurrentState();
        if (mSpring != null) mSpring.snapTo(isChecked() ? 1f : 0f);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = dp(LoxyDesign.SWITCH_WIDTH);
        float h = dp(LoxyDesign.SWITCH_HEIGHT);
        float left = getPaddingLeft() + (getWidth() - getPaddingLeft() - getPaddingRight() - w) / 2f;
        float top = getPaddingTop() + (getHeight() - getPaddingTop() - getPaddingBottom() - h) / 2f;
        LoxyCardDrawable.Colors c = LoxyCardDrawable.Colors.get();
        mTrack.setColor(mix(c.switchOff, c.accent, mProgress));
        int alpha = isEnabled() ? 255 : 102;
        mTrack.setAlpha(alpha);
        mKnob.setAlpha(alpha);
        mRect.set(left, top, left + w, top + h);
        canvas.drawRoundRect(mRect, h / 2f, h / 2f, mTrack);
        float inset = (h - dp(LoxyDesign.SWITCH_KNOB)) / 2f;
        float r = dp(LoxyDesign.SWITCH_KNOB) / 2f;
        float cx = left + inset + r + (w - 2 * inset - 2 * r) * mProgress;
        canvas.drawCircle(cx, top + h / 2f, r, mKnob);
    }

    private static int mix(int a, int b, float t) {
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        return 0xFF000000
                | (Math.round(ar + (br - ar) * t) << 16)
                | (Math.round(ag + (bg - ag) * t) << 8)
                | Math.round(ab + (bb - ab) * t);
    }
}
