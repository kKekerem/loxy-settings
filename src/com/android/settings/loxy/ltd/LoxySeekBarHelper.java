/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy.ltd;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.widget.SeekBar;

import com.google.android.material.slider.LabelFormatter;
import com.google.android.material.slider.Slider;
import com.loxy.common.LoxyDesign;

/**
 * Official Material 3 (M3) Slider & AOSP SeekBar Architecture for Loxy OS.
 * Strictly adheres to Google Material Design 3 and clean AOSP specifications:
 * - Uses official com.google.android.material.slider.Slider components
 * - Continuous rounded track (16dp track height, 8dp corner radius)
 * - Seamless track fill without split gaps (thumbTrackGapSize = 0)
 * - Official vertical pill handle (4dp width, 44dp height)
 * - Drop shadow elevation and subtle outline ensuring contrast on all cards
 * - Standard AOSP SeekBar fallback with splitTrack=false and platform tint lists
 */
public final class LoxySeekBarHelper {
    private LoxySeekBarHelper() {}

    /**
     * Styles an official Material 3 {@link Slider} component according to M3 specifications.
     */
    public static void styleSlider(Context ctx, Slider slider) {
        if (slider == null || ctx == null) return;

        final float d = ctx.getResources().getDisplayMetrics().density;
        final int accent = LoxyDesign.accent(ctx);
        final int trackOff = LoxyDesign.switchOff(ctx);
        final boolean isLight = (LoxyDesign.theme(ctx) == LoxyDesign.THEME_LIGHT);
        final int strokeColor = isLight ? 0x4D000000 : 0x2A000000;
        final int haloColor = Color.argb(32, Color.red(accent), Color.green(accent), Color.blue(accent));

        // 1. Continuous Rounded Track (16dp height, round ends, NO split gap, no tick dots)
        slider.setTrackHeight(Math.round(16f * d));
        slider.setTrackCornerSize(Math.round(8f * d));
        slider.setThumbTrackGapSize(0);
        slider.setTrackInsideCornerSize(0);
        slider.setTrackStopIndicatorSize(0);
        slider.setTickVisible(false);

        // 2. Official Material 3 Vertical Pill Thumb Handle (4dp width, 44dp height)
        slider.setThumbWidth(Math.round(4f * d));
        slider.setThumbHeight(Math.round(44f * d));
        slider.setThumbElevation(2f * d);
        slider.setThumbStrokeWidth(Math.max(1f, 1f * d));
        slider.setThumbStrokeColor(ColorStateList.valueOf(strokeColor));
        slider.setThumbTintList(ColorStateList.valueOf(0xFFFFFFFF));

        // 3. Official Colors
        slider.setTrackActiveTintList(ColorStateList.valueOf(accent));
        slider.setTrackInactiveTintList(ColorStateList.valueOf(trackOff));
        slider.setHaloTintList(ColorStateList.valueOf(haloColor));
        slider.setLabelBehavior(LabelFormatter.LABEL_GONE);
    }

    /**
     * Styles a standard AOSP {@link SeekBar} using platform APIs.
     * Enforces continuous track (splitTrack=false) and system tint lists without custom Drawables.
     */
    public static void styleSeekBar(Context ctx, SeekBar sb) {
        if (sb == null || ctx == null) return;

        final int accent = LoxyDesign.accent(ctx);
        final int trackOff = LoxyDesign.switchOff(ctx);

        sb.setSplitTrack(false);
        sb.setProgressTintList(ColorStateList.valueOf(accent));
        sb.setProgressBackgroundTintList(ColorStateList.valueOf(trackOff));
        sb.setThumbTintList(ColorStateList.valueOf(0xFFFFFFFF));
    }
}
