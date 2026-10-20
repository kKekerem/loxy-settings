/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy.ltd;

import android.content.Context;
import android.graphics.Color;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import com.android.settings.R;
import com.google.android.material.slider.Slider;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxySquircleDrawable;

/**
 * Official Material 3 SliderPreference for Loxy OS.
 * Uses official Material 3 continuous rounded tracks, vertical pill thumb/handle,
 * live squircle value pill badge, and step snapping.
 */
@androidx.annotation.Keep
public class LoxySeekBarPreference extends Preference {
    private static final String NS_ANDROID = "http://schemas.android.com/apk/res/android";
    private static final String NS_APP = "http://schemas.android.com/apk/res-auto";

    private int mMin = 0;
    private int mMax = 100;
    private int mStep = 1;
    private int mDefault = 50;
    private int mValue = 50;
    private boolean mShowValue = true;

    public LoxySeekBarPreference(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
        initAttrs(context, attrs);
    }

    public LoxySeekBarPreference(Context context, AttributeSet attrs, int defStyleAttr) {
        this(context, attrs, defStyleAttr, 0);
    }

    public LoxySeekBarPreference(Context context, AttributeSet attrs) {
        this(context, attrs, 0, 0);
    }

    public LoxySeekBarPreference(Context context) {
        this(context, null, 0, 0);
    }

    private void initAttrs(Context context, AttributeSet attrs) {
        if (attrs != null) {
            mMin = attrs.getAttributeIntValue(NS_APP, "min",
                    attrs.getAttributeIntValue(NS_ANDROID, "min", 0));
            mMax = attrs.getAttributeIntValue(NS_ANDROID, "max",
                    attrs.getAttributeIntValue(NS_APP, "max", 100));
            mStep = Math.max(1, attrs.getAttributeIntValue(NS_APP, "seekBarIncrement", 1));
            mShowValue = attrs.getAttributeBooleanValue(NS_APP, "showSeekBarValue", true);
            mDefault = attrs.getAttributeIntValue(NS_ANDROID, "defaultValue", mMin);
        }
        if (mMax <= mMin) mMax = mMin + 100;
        mValue = clampAndSnap(mDefault);
        setLayoutResource(R.layout.loxy_preference_seekbar);
        setSelectable(false);
    }

    private int clampAndSnap(int v) {
        int clamped = Math.max(mMin, Math.min(mMax, v));
        if (mStep > 1) {
            clamped = mMin + Math.round((clamped - mMin) / (float) mStep) * mStep;
            clamped = Math.max(mMin, Math.min(mMax, clamped));
        }
        return clamped;
    }

    @Override
    protected void onSetInitialValue(Object defaultValue) {
        int def = defaultValue instanceof Integer ? (Integer) defaultValue : mDefault;
        mValue = clampAndSnap(getPersistedInt(def));
    }

    @Override
    public void onBindViewHolder(PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        final Context ctx = getContext();
        mValue = clampAndSnap(getPersistedInt(mDefault));

        TextView titleView = (TextView) holder.findViewById(android.R.id.title);
        if (titleView != null) {
            titleView.setText(getTitle());
            titleView.setTextColor(LoxyDesign.textPrimary(ctx));
        }

        final TextView valView = (TextView) holder.findViewById(R.id.loxy_seekbar_value);
        if (valView != null) {
            valView.setVisibility(mShowValue ? View.VISIBLE : View.GONE);
            valView.setText(String.valueOf(mValue));
            int accent = LoxyDesign.accent(ctx);
            valView.setTextColor(accent);
            float d = ctx.getResources().getDisplayMetrics().density;
            int bg = Color.argb(36, Color.red(accent), Color.green(accent), Color.blue(accent));
            valView.setBackground(new LoxySquircleDrawable(bg, 12f * d));
        }

        // 1. Official Material 3 Slider Component
        View sliderView = holder.findViewById(R.id.loxy_slider);
        if (sliderView instanceof Slider) {
            Slider slider = (Slider) sliderView;
            slider.clearOnChangeListeners();
            slider.clearOnSliderTouchListeners();

            float safeMin = (float) mMin;
            float safeMax = (float) Math.max(mMin + 1, mMax);
            slider.setValueFrom(Math.min(slider.getValueFrom(), safeMin));
            slider.setValueTo(Math.max(slider.getValueTo(), safeMax));
            slider.setValueFrom(safeMin);
            slider.setValueTo(safeMax);

            if (mStep > 0 && Math.round(safeMax - safeMin) % mStep == 0) {
                slider.setStepSize((float) mStep);
            } else {
                slider.setStepSize(0f);
            }
            slider.setTickVisible(false);

            float safeVal = Math.max(safeMin, Math.min(safeMax, (float) mValue));
            slider.setValue(safeVal);

            LoxySeekBarHelper.styleSlider(ctx, slider);

            slider.addOnChangeListener(new Slider.OnChangeListener() {
                private int mLastSnapped = mValue;

                @Override
                public void onValueChange(Slider s, float value, boolean fromUser) {
                    if (!fromUser) return;
                    int candidate = clampAndSnap(Math.round(value));
                    if (candidate != mLastSnapped) {
                        mLastSnapped = candidate;
                        s.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    }
                    if (valView != null) {
                        valView.setText(String.valueOf(candidate));
                    }
                    mValue = candidate;
                }
            });

            slider.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
                @Override
                public void onStartTrackingTouch(Slider s) {
                }

                @Override
                public void onStopTrackingTouch(Slider s) {
                    int finalVal = clampAndSnap(Math.round(s.getValue()));
                    s.setValue((float) finalVal);
                    mValue = finalVal;
                    if (valView != null) {
                        valView.setText(String.valueOf(finalVal));
                    }
                    if (callChangeListener(finalVal)) {
                        persistInt(finalVal);
                    }
                }
            });
            return;
        }

        // 2. Fallback to standard AOSP SeekBar if present
        SeekBar seekBar = (SeekBar) holder.findViewById(R.id.loxy_seekbar);
        if (seekBar != null) {
            seekBar.setOnSeekBarChangeListener(null);
            int range = Math.max(1, mMax - mMin);
            seekBar.setMax(range);
            LoxySeekBarHelper.styleSeekBar(ctx, seekBar);
            seekBar.setProgress(mValue - mMin);

            seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                private int mLastSnapped = mValue;

                @Override
                public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                    if (!fromUser) return;
                    int candidate = clampAndSnap(mMin + progress);
                    if (candidate != mLastSnapped) {
                        mLastSnapped = candidate;
                        sb.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    }
                    if (valView != null) {
                        valView.setText(String.valueOf(candidate));
                    }
                    mValue = candidate;
                }

                @Override
                public void onStartTrackingTouch(SeekBar sb) {
                    mLastSnapped = mValue;
                }

                @Override
                public void onStopTrackingTouch(SeekBar sb) {
                    int finalVal = clampAndSnap(mMin + sb.getProgress());
                    sb.setProgress(finalVal - mMin);
                    mValue = finalVal;
                    if (valView != null) {
                        valView.setText(String.valueOf(finalVal));
                    }
                    if (callChangeListener(finalVal)) {
                        persistInt(finalVal);
                    }
                }
            });
        }
    }
}
