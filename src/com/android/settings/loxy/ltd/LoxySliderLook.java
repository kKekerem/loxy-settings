/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy.ltd;

import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.view.View;

import com.android.internal.loxy.LoxySeekBar;
import com.google.android.material.slider.Slider;

import java.util.WeakHashMap;

/**
 * Settings' sliders as the system slider (item 273): SettingsLib's SliderPreference uses Material's {@link Slider};
 * with the "loxy" slider style (the default) its own track and thumb are made transparent and the approved Stüdyo
 * slider (kaydırıcı v3, the framework's {@link LoxySeekBar} drawing: 6 dp capsule track, white 38 × 24 dp oval thumb
 * turning into the glass lens while touched, the thumb on a spring, haptic ticks) is drawn over it in the view's
 * overlay. Touch, keys, accessibility and the value stay Material's; only the drawing is ours. Called for every
 * SliderPreference bind (SliderPreference.sLoxyBindHook, set in SettingsApplication) and by LoxySliderPreference.
 */
public final class LoxySliderLook {

    private static final WeakHashMap<Slider, Look> sLooks = new WeakHashMap<>();

    private LoxySliderLook() {}

    /** After every bind of [slider] (SliderPreference has just set its range, value and listeners). */
    public static void bind(Slider slider) {
        if (slider == null) return;
        String style = LoxyComponentStyle.sliderStyle(slider.getContext().getContentResolver());
        Look look = sLooks.get(slider);
        if (!LoxyComponentStyle.SLIDER_STYLE_LOXY.equals(style)) {
            if (look != null) look.detach();
            return;
        }
        if (look == null) {
            LoxySeekBar bar = LoxySeekBar.create(slider);
            if (bar == null) return;
            look = new Look(slider, bar);
            sLooks.put(slider, look);
        }
        look.attach();
    }

    private static final class Look extends Drawable implements Slider.OnChangeListener,
            Slider.OnSliderTouchListener, View.OnLayoutChangeListener {
        private final Slider mSlider;
        private final LoxySeekBar mBar;
        private boolean mAttached;
        private boolean mTracking;
        private ColorStateList mActive;
        private ColorStateList mInactive;
        private ColorStateList mThumb;
        private ColorStateList mTickActive;
        private ColorStateList mTickInactive;
        private float mElevation;
        private int mHalo;

        Look(Slider slider, LoxySeekBar bar) {
            mSlider = slider;
            mBar = bar;
        }

        void attach() {
            Slider s = mSlider;
            if (!mAttached) {
                mActive = s.getTrackActiveTintList();
                mInactive = s.getTrackInactiveTintList();
                mThumb = s.getThumbTintList();
                mTickActive = s.getTickActiveTintList();
                mTickInactive = s.getTickInactiveTintList();
                mElevation = s.getThumbElevation();
                mHalo = s.getHaloRadius();
                s.getOverlay().add(this);
                s.addOnLayoutChangeListener(this);
                mAttached = true;
            }
            ColorStateList clear = ColorStateList.valueOf(0);
            s.setTrackActiveTintList(clear);
            s.setTrackInactiveTintList(clear);
            s.setThumbTintList(clear);
            s.setTickActiveTintList(clear);
            s.setTickInactiveTintList(clear);
            s.setThumbStrokeWidth(0f);
            s.setThumbElevation(0f);
            s.setHaloRadius(0);
            s.setTrackStopIndicatorSize(0);
            // SliderPreference clears the listeners on every bind: hear the value and the touches again
            s.removeOnChangeListener(this);
            s.addOnChangeListener(this);
            s.removeOnSliderTouchListener(this);
            s.addOnSliderTouchListener(this);
            setBounds(0, 0, s.getWidth(), s.getHeight());
            // a (re)bind shows the preference's value at once: a recycled slider must not glide from the value of the
            // preference it showed before, and a page must not open with its thumbs flying in
            mBar.snap(scale(s.getValue()));
            s.invalidate();
        }

        void detach() {
            if (!mAttached) return;
            Slider s = mSlider;
            s.getOverlay().remove(this);
            s.removeOnLayoutChangeListener(this);
            s.removeOnChangeListener(this);
            s.removeOnSliderTouchListener(this);
            if (mActive != null) s.setTrackActiveTintList(mActive);
            if (mInactive != null) s.setTrackInactiveTintList(mInactive);
            if (mThumb != null) s.setThumbTintList(mThumb);
            if (mTickActive != null) s.setTickActiveTintList(mTickActive);
            if (mTickInactive != null) s.setTickInactiveTintList(mTickInactive);
            s.setThumbElevation(mElevation);
            s.setHaloRadius(mHalo);
            mAttached = false;
            s.invalidate();
        }

        private float scale(float value) {
            float from = mSlider.getValueFrom();
            float to = mSlider.getValueTo();
            return to > from ? Math.max(0f, Math.min(1f, (value - from) / (to - from))) : 0f;
        }

        private int steps() {
            float step = mSlider.getStepSize();
            if (step <= 0f) return 0;
            int n = Math.round((mSlider.getValueTo() - mSlider.getValueFrom()) / step);
            return n > 0 ? n : 0;
        }

        private int index(float value) {
            int n = steps();
            return Math.round(scale(value) * (n > 0 ? n : 100));
        }

        // ---------------------------------------------------------------- listeners

        @Override
        public void onValueChange(Slider slider, float value, boolean fromUser) {
            mBar.setTarget(scale(value), fromUser && mTracking);
            if (fromUser) {
                int n = steps();
                mBar.userProgress(index(value), 0, n > 0 ? n : 100, n > 0 && n <= 20);
            }
        }

        @Override
        public void onStartTrackingTouch(Slider slider) {
            mTracking = true;
            mBar.userStart(index(slider.getValue()));
            mBar.touchDown();
        }

        @Override
        public void onStopTrackingTouch(Slider slider) {
            mTracking = false;
            mBar.touchUp();
            mBar.userDone();
        }

        @Override
        public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
            setBounds(0, 0, r - l, b - t);
            if (r - l != or - ol || b - t != ob - ot) mBar.snap(scale(mSlider.getValue()));
        }

        // ---------------------------------------------------------------- drawing

        @Override
        public void draw(Canvas c) {
            Slider s = mSlider;
            int pad = s.getTrackSidePadding();
            int n = steps();
            boolean ticks = n > 1 && n <= 100 && s.isTickVisible();
            mBar.draw(c, s.getWidth(), s.getHeight(), pad, 0, pad, 0,
                    s.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL, s.isEnabled(),
                    s.isFocused() && !s.isInTouchMode(), -1f, 0, ticks ? n : 0);
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
