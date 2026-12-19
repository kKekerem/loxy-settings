/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy.ltd;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Context;
import android.content.res.ColorStateList;

import com.android.settings.R;
import com.google.android.material.slider.Slider;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxySpringValue;

/**
 * Loxy component variants applied to the STOCK Material components (LOXY_TASARIM_DILI.md §6).
 * Switches are the system switch (android.widget.Switch drawn by LoxySwitch, item 273); its style is chosen
 * here and mirrored into properties ({@link #syncSwitchProps}). Sliders stay Material
 * {@link Slider} (inside SettingsLib's SliderPreference); only their style, sizes and colours
 * change, and the slider's touch reaction is a spring (Madde 24).
 */
public final class LoxyComponentStyle {
    private LoxyComponentStyle() {}

    /** The approved Stüdyo slider (kaydırıcı v3) drawn over Material's Slider (LoxySliderLook); the default. */
    public static final String SLIDER_STYLE_LOXY = "loxy";

    // ---------------------------------------------------------------- activity theme
    /**
     * Applies the runtime theme overlays before any view is inflated: the switch variant
     * ("Hap" repoints ?attr/expressiveSwitchStyle). Extra dark needs nothing here: the system
     * colour palette itself is black / white / accent then (ThemeOverlayHelper).
     */
    public static void applyTheme(Activity activity) {
        // Switches: nothing to theme any more (the system switch reads its style from properties).
    }

    /**
     * The Loxy UI switch choice (Secure) into the properties every process' switch reads; LoxyServices does the
     * same when the setting changes elsewhere. Settings writes them at once so its preview is right immediately.
     */
    public static void syncSwitchProps(ContentResolver cr) {
        try {
            String style = switchStyle(cr);
            String prop = "etiketli".equals(style) || "cerceveli".equals(style) || "aosp".equals(style) ? style : "";
            String color = "vurgu".equals(LoxyKeys.getString(cr, LoxyKeys.SWITCH_COLOR, "yesil")) ? "vurgu" : "";
            if (!prop.equals(android.os.SystemProperties.get("persist.loxy.anahtar", ""))) {
                android.os.SystemProperties.set("persist.loxy.anahtar", prop);
            }
            if (!color.equals(android.os.SystemProperties.get("persist.loxy.anahtar_renk", ""))) {
                android.os.SystemProperties.set("persist.loxy.anahtar_renk", color);
            }
        } catch (RuntimeException e) {
            // properties not writable: the switches keep their style
        }
    }

    public static String switchStyle(ContentResolver cr) {
        return LoxyKeys.getString(cr, LoxyKeys.SWITCH_STYLE, "standart");
    }

    public static String sliderStyle(ContentResolver cr) {
        return LoxyKeys.getString(cr, LoxyKeys.SLIDER_STYLE, SLIDER_STYLE_LOXY);
    }

    // ---------------------------------------------------------------- slider
    /**
     * The expressive Material 3 sizes SettingsLib's SliderPreference applies to its Slider,
     * for a Slider that is not inside a SliderPreference (the Loxy UI preview).
     */
    public static void applyExpressive(Context ctx, Slider slider) {
        android.content.res.Resources res = ctx.getResources();
        // The dimens belong to SettingsLibSliderPreference: Settings' own R does not carry
        // library resources (resource processor), so use the library's R class.
        slider.setTrackHeight(res.getDimensionPixelSize(
                com.android.settingslib.widget.preference.slider.R.dimen.settingslib_expressive_slider_track_height));
        slider.setTrackInsideCornerSize(res.getDimensionPixelSize(
                com.android.settingslib.widget.preference.slider.R.dimen.settingslib_expressive_slider_track_inside_corner_size));
        slider.setTrackStopIndicatorSize(res.getDimensionPixelSize(
                com.android.settingslib.widget.preference.slider.R.dimen.settingslib_expressive_slider_track_stop_indicator_size));
        slider.setThumbWidth(res.getDimensionPixelSize(
                com.android.settingslib.widget.preference.slider.R.dimen.settingslib_expressive_slider_thumb_width));
        slider.setThumbHeight(res.getDimensionPixelSize(
                com.android.settingslib.widget.preference.slider.R.dimen.settingslib_expressive_slider_thumb_height));
        slider.setThumbElevation(res.getDimensionPixelSize(
                com.android.settingslib.widget.preference.slider.R.dimen.settingslib_expressive_slider_thumb_elevation));
        slider.setThumbStrokeWidth(res.getDimensionPixelSize(
                com.android.settingslib.widget.preference.slider.R.dimen.settingslib_expressive_slider_thumb_stroke_width));
        slider.setThumbTrackGapSize(res.getDimensionPixelSize(
                com.android.settingslib.widget.preference.slider.R.dimen.settingslib_expressive_slider_thumb_track_gap_size));
        slider.setLabelBehavior(com.google.android.material.slider.LabelFormatter.LABEL_GONE);
    }

    /**
     * Styles a Material {@link Slider} for the given variant at rest ({@code press} = 0) or
     * fully pressed ({@code press} = 1). "m3" keeps SettingsLib's expressive values, which
     * SliderPreference has already applied when this is called.
     */
    public static void styleSlider(Context ctx, Slider slider, String style, float press) {
        if (slider == null) return;
        // the Loxy slider draws itself over a transparent Material slider (bound once per bind, press 0)
        if (press == 0f) LoxySliderLook.bind(slider);
        if (SLIDER_STYLE_LOXY.equals(style)) return;
        if (LoxyDesign.SLIDER_STYLE_M3.equals(style)) return;
        float d = ctx.getResources().getDisplayMetrics().density;
        boolean thin = LoxyDesign.SLIDER_STYLE_THIN.equals(style);
        float track = thin ? LoxyDesign.SLIDER_TRACK_THIN
                : lerp(LoxyDesign.SLIDER_TRACK, LoxyDesign.SLIDER_TRACK_PRESSED, press);
        float thumb = thin ? lerp(20f, 24f, press)
                : lerp(LoxyDesign.SLIDER_KNOB, LoxyDesign.SLIDER_KNOB_PRESSED, press);
        int trackPx = Math.max(1, Math.round(track * d));
        int thumbPx = Math.max(1, Math.round(thumb * d));
        slider.setTrackHeight(trackPx);
        slider.setTrackCornerSize(trackPx / 2);
        slider.setTrackInsideCornerSize(trackPx / 2);
        slider.setThumbTrackGapSize(0);
        slider.setTrackStopIndicatorSize(0);
        slider.setThumbWidth(thumbPx);
        slider.setThumbHeight(thumbPx);
        slider.setHaloRadius(0);
        slider.setTrackInactiveTintList(ColorStateList.valueOf(LoxyDesign.sliderInactive(ctx)));
        if (thin) {
            // Classic thin slider: thumb in the accent (the active track's colour role).
            slider.setThumbTintList(slider.getTrackActiveTintList());
            slider.setThumbElevation(0f);
            slider.setThumbStrokeWidth(0f);
        } else {
            // Thick slider: white thumb lifted off the track.
            boolean light = LoxyDesign.theme(ctx) == LoxyDesign.THEME_LIGHT;
            slider.setThumbTintList(ColorStateList.valueOf(0xFFFFFFFF));
            slider.setThumbElevation(2f * d);
            slider.setThumbStrokeWidth(Math.max(1f, d));
            slider.setThumbStrokeColor(ColorStateList.valueOf(light ? 0x1F000000 : 0x33000000));
        }
    }

    /**
     * Spring-driven touch reaction for the thick slider: the track and thumb grow while the
     * finger is down and settle back after release. Interruptible (velocity is kept).
     */
    public static final class SliderTouchSpring implements Slider.OnSliderTouchListener {
        private final Context mContext;
        private Slider mSlider;
        private String mStyle = LoxyDesign.SLIDER_STYLE_M3;
        private final LoxySpringValue mPress;

        public SliderTouchSpring(Context context) {
            mContext = context;
            mPress = new LoxySpringValue(0f, LoxyDesign.SPRING_SLIDER, (v, vel, done) -> {
                if (mSlider != null) {
                    styleSlider(mContext, mSlider, mStyle, Math.max(0f, Math.min(1.15f, v)));
                }
            });
        }

        /** Called on every bind: the RecyclerView may hand over a different Slider. */
        public void attach(Slider slider, String style) {
            mSlider = slider;
            mStyle = style;
            mPress.snapTo(0f);
        }

        @Override
        public void onStartTrackingTouch(Slider slider) {
            mSlider = slider;
            if (!LoxyDesign.SLIDER_STYLE_M3.equals(mStyle) && !SLIDER_STYLE_LOXY.equals(mStyle)) {
                mPress.animateTo(1f);
            }
        }

        @Override
        public void onStopTrackingTouch(Slider slider) {
            mSlider = slider;
            if (!LoxyDesign.SLIDER_STYLE_M3.equals(mStyle) && !SLIDER_STYLE_LOXY.equals(mStyle)) {
                mPress.animateTo(0f);
            }
        }
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
