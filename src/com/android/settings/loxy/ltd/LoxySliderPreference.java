/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy.ltd;

import android.content.Context;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.PreferenceViewHolder;

import com.android.settingslib.widget.SliderPreference;
import com.google.android.material.slider.Slider;

/**
 * SettingsLib's {@link SliderPreference} (the stock Material 3 {@link Slider}) with the Loxy
 * slider variant (loxy_slider_style) and its spring touch reaction applied after each bind.
 * Layout, persistence, accessibility and value label all stay SettingsLib's.
 */
public class LoxySliderPreference extends SliderPreference {
    private final LoxyComponentStyle.SliderTouchSpring mSpring;

    public LoxySliderPreference(@NonNull Context context, @Nullable AttributeSet attrs,
            int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        mSpring = new LoxyComponentStyle.SliderTouchSpring(context);
        setExtraTouchListener(mSpring);
        // Float keys run on hundredths: show "0,93" instead of "93" in the value label.
        String key = getKey();
        if (key != null && com.android.settings.loxy.LoxySecureDataStore.floatScale(key) >= 100f) {
            setLabelFormater(v -> String.format(java.util.Locale.getDefault(), "%.2f", v / 100f));
        }
    }

    public LoxySliderPreference(@NonNull Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public LoxySliderPreference(@NonNull Context context) {
        this(context, null);
    }

    private boolean mInitializing;

    /**
     * Loads the stored value without writing it back (SliderPreference would persist the
     * default on first bind, which would wake every Settings.Secure observer and stage a
     * change in "Uygula" mode), and snaps values written elsewhere onto the step grid so the
     * Material Slider never sees an off-grid value.
     */
    @Override
    protected void onSetInitialValue(@Nullable Object defaultValue) {
        mInitializing = true;
        try {
            super.onSetInitialValue(defaultValue);
            int step = Math.max(1, getSliderIncrement());
            int v = getValue();
            int snapped = getMin() + Math.round((v - getMin()) / (float) step) * step;
            snapped = Math.max(getMin(), Math.min(getMax(), snapped));
            if (snapped != v) setValue(snapped);
        } finally {
            mInitializing = false;
        }
    }

    @Override
    protected boolean persistInt(int value) {
        return !mInitializing && super.persistInt(value);
    }

    @Override
    public void onBindViewHolder(@NonNull PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        Slider slider = getSlider();
        if (slider == null) return;
        String style = LoxyComponentStyle.sliderStyle(getContext().getContentResolver());
        LoxyComponentStyle.styleSlider(getContext(), slider, style, 0f);
        mSpring.attach(slider, style);
    }
}
