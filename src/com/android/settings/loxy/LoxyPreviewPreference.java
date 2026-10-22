/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.Context;
import android.util.AttributeSet;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import com.android.settings.R;
import com.android.settings.loxy.ltd.LoxyComponentStyle;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.shape.MaterialShapeDrawable;
import com.google.android.material.shape.ShapeAppearanceModel;
import com.google.android.material.slider.Slider;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyKeys;

import java.util.Map;

/**
 * Live preview header at the top of Loxy UI pages. Most pages draw a scene
 * ({@link LoxyPreviewView}); the "Tema ve renk" page also shows the REAL components in the
 * selected variants: SettingsLib's MaterialSwitch (Material 3 or "Hap") and SettingsLib's
 * Material Slider (thick / Material 3 / thin, with the spring touch reaction). They can be
 * tried here; they only preview and never change a setting.
 */
public class LoxyPreviewPreference extends Preference {
    private static final String PAGE_COMPONENTS = "loxy_page_appearance";

    private LoxyPreviewView mView;
    private LinearLayout mComponents;
    private String mPage;
    private Map<String, Object> mStaged;
    private String mBuiltSwitch;
    private String mBuiltSlider;

    public LoxyPreviewPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        setLayoutResource(R.layout.loxy_preview_preference);
        setSelectable(false);
        setPersistent(false);
    }

    @Override
    public void onBindViewHolder(PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        holder.setDividerAllowedAbove(false);
        holder.setDividerAllowedBelow(false);
        mView = (LoxyPreviewView) holder.findViewById(R.id.loxy_preview);
        LinearLayout components = (LinearLayout) holder.findViewById(R.id.loxy_preview_components);
        if (components != mComponents) {
            mComponents = components;
            mBuiltSwitch = null;
            mBuiltSlider = null;
        }
        if (mView != null) {
            mView.setPage(mPage);
            mView.setStaged(mStaged);
            mView.refresh();
        }
        bindComponents();
    }

    public void refresh() {
        if (mView != null) mView.refresh();
        bindComponents();
    }

    /** Which Loxy UI page hosts this preview (the scene depends on it). */
    public void setPage(String page) {
        mPage = page;
        if (mView != null) mView.setPage(page);
        bindComponents();
    }

    /** Values waiting for "Uygula"; shown in the preview before they are stored. */
    public void setStaged(Map<String, Object> staged) {
        mStaged = staged;
        if (mView != null) mView.setStaged(staged);
    }

    public void playTest() {
        if (mView != null) mView.playTest();
    }

    private String value(String key, String def) {
        Object v = mStaged != null ? mStaged.get(key) : null;
        if (v != null) return String.valueOf(v);
        return LoxyKeys.getString(getContext().getContentResolver(), key, def);
    }

    // ------------------------------------------------------------------ components
    private void bindComponents() {
        if (mComponents == null) return;
        boolean show = PAGE_COMPONENTS.equals(mPage);
        mComponents.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) return;
        String sw = value(LoxyKeys.SWITCH_STYLE, LoxyDesign.SWITCH_STYLE_M3);
        String sl = value(LoxyKeys.SLIDER_STYLE, LoxyDesign.SLIDER_STYLE_THICK);
        if (sw.equals(mBuiltSwitch) && sl.equals(mBuiltSlider)
                && mComponents.getChildCount() > 0) {
            return;
        }
        mBuiltSwitch = sw;
        mBuiltSlider = sl;
        mComponents.removeAllViews();
        Context ctx = getContext();
        int pad = LoxyDesign.dpi(ctx, 4);
        mComponents.setPadding(pad, pad, pad, pad);
        MaterialShapeDrawable bg = new MaterialShapeDrawable(ShapeAppearanceModel.builder()
                .setAllCornerSizes(LoxyDesign.dp(ctx, LoxyDesign.RADIUS_CARD)).build());
        bg.setFillColor(android.content.res.ColorStateList.valueOf(LoxyDesign.card(ctx)));
        mComponents.setBackground(bg);

        // Two SettingsLib switches (one on, one off) in the selected variant.
        Context swCtx = new ContextThemeWrapper(ctx,
                LoxyDesign.SWITCH_STYLE_PILL.equals(sw) ? R.style.ThemeOverlay_Loxy_SwitchPill
                        : R.style.ThemeOverlay_Loxy_SwitchM3);
        LayoutInflater inflater = LayoutInflater.from(swCtx);
        for (int i = 0; i < 2; i++) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(LoxyDesign.dpi(ctx, LoxyDesign.ROW_ONE_LINE));
            int h = LoxyDesign.dpi(ctx, 16);
            row.setPadding(h, 0, h, 0);
            TextView label = new TextView(ctx);
            label.setTextAppearance(R.style.TextAppearance_SettingsLib_TitleMedium);
            label.setTextColor(LoxyDesign.textPrimary(ctx));
            // SettingsLib's own switch widget layout (library R: Settings' R has no copy).
            View v = inflater.inflate(com.android.settingslib.widget.theme.R.layout
                    .settingslib_expressive_preference_switch, row, false);
            row.addView(label, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(v);
            if (v instanceof MaterialSwitch) {
                MaterialSwitch s = (MaterialSwitch) v;
                s.setChecked(i == 0);
                label.setText(i == 0 ? R.string.switch_on_text : R.string.switch_off_text);
                s.setOnCheckedChangeListener((b, checked) -> label.setText(
                        checked ? R.string.switch_on_text : R.string.switch_off_text));
                row.setOnClickListener(x -> s.toggle());
            }
            mComponents.addView(row);
        }

        // SettingsLib's Material Slider in the selected variant (+ spring touch reaction).
        View sliderRoot = LayoutInflater.from(ctx).inflate(
                com.android.settingslib.widget.preference.slider.R.layout
                        .settingslib_expressive_layout_slider, mComponents, false);
        Slider slider = sliderRoot.findViewById(
                com.android.settingslib.widget.preference.slider.R.id.slider);
        if (slider != null) {
            slider.setValueFrom(0f);
            slider.setValueTo(100f);
            slider.setValue(60f);
            slider.setContentDescription(ctx.getString(R.string.loxy_preview_slider));
            LoxyComponentStyle.applyExpressive(ctx, slider);
            LoxyComponentStyle.styleSlider(ctx, slider, sl, 0f);
            LoxyComponentStyle.SliderTouchSpring spring =
                    new LoxyComponentStyle.SliderTouchSpring(ctx);
            spring.attach(slider, sl);
            slider.addOnSliderTouchListener(spring);
        }
        int h = LoxyDesign.dpi(ctx, 8);
        sliderRoot.setPadding(h, 0, h, LoxyDesign.dpi(ctx, 8));
        mComponents.addView(sliderRoot);
    }
}
