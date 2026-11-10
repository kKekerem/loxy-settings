/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.Preference;

import com.android.settings.R;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyIconColors;
import com.loxy.common.LoxyKeys;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Colour role picker for the duo / trio icon modes (loxy_icon_color_bg / _glyph / _detail).
 * The value is a Monet role ("accent1_600": palette accent1/2/3 or neutral1/2, tone 10..900), a
 * wallpaper colour ("wallpaper1".."wallpaper3", LoxyIconColors) or a free "#RRGGBB"; empty means
 * the renderer's own default. The dialog is built from Material 3
 * components only: Chips (one per tone, filled with the real system colour), a TextInputLayout
 * for HEX, MaterialAlertDialogBuilder.
 */
public class LoxyColorRolePreference extends Preference {
    static final String[] PALETTES = {"accent1", "accent2", "accent3", "neutral1", "neutral2"};
    static final int[] TONES = {10, 50, 100, 200, 300, 400, 500, 600, 700, 800, 900};

    private String mValue = "";

    public LoxyColorRolePreference(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onSetInitialValue(@Nullable Object defaultValue) {
        mValue = getPersistedString(defaultValue instanceof String ? (String) defaultValue : "");
        updateLook();
    }

    @Override
    public CharSequence getSummary() {
        return describe(getContext(), mValue);
    }

    /** "Vurgu 1 · 600", "#38BDF8" or "Otomatik". */
    static String describe(Context ctx, String value) {
        if (TextUtils.isEmpty(value)) return ctx.getString(R.string.loxy_gl_color_auto);
        if (value.startsWith("#")) return value.toUpperCase(Locale.ROOT);
        if (LoxyIconColors.isWallpaperRole(value)) {
            return ctx.getString(R.string.loxy_gl_color_wallpaper_n,
                    value.charAt(value.length() - 1) - '0');
        }
        int us = value.indexOf('_');
        if (us < 0) return value;
        String pal = value.substring(0, us), tone = value.substring(us + 1);
        return paletteName(ctx, pal) + " · " + tone;
    }

    static String paletteName(Context ctx, String palette) {
        String[] names = ctx.getResources().getStringArray(R.array.loxy_gl_palette_names);
        for (int i = 0; i < PALETTES.length && i < names.length; i++) {
            if (PALETTES[i].equals(palette)) return names[i];
        }
        return palette;
    }

    /** The colour {@code value} paints with this key (wallpaper roles: plate tone for bg). */
    private int colorOf(Context ctx, String value) {
        if (LoxyIconColors.isWallpaperRole(value)) {
            return LoxyIconColors.wallpaper(ctx, value, LoxyKeys.ICON_COLOR_BG.equals(getKey()));
        }
        return LoxyIconRenderer.parseRole(ctx, value);
    }

    private void updateLook() {
        int color = colorOf(getContext(), mValue);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        int px = LoxyDesign.dpi(getContext(), 24);
        dot.setSize(px, px);
        if (color != 0) {
            dot.setColor(color);
        } else {
            dot.setColor(Color.TRANSPARENT);
        }
        dot.setStroke(LoxyDesign.dpi(getContext(), 1), LoxyDesign.withAlpha(
                LoxyDesign.textPrimary(getContext()), 0.25f));
        setIcon(dot);
        notifyChanged();
    }

    private void setValue(String value) {
        if (value == null) value = "";
        if (!callChangeListener(value)) return;
        mValue = value;
        persistString(value);
        updateLook();
    }

    @Override
    protected void onClick() {
        Context m3 = new ContextThemeWrapper(getContext(),
                com.google.android.material.R.style.Theme_Material3_DynamicColors_DayNight);
        final String[] pick = {mValue};
        final List<Chip> chips = new ArrayList<>();
        LinearLayout body = new LinearLayout(m3);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = LoxyDesign.dpi(m3, 20);
        body.setPadding(pad, LoxyDesign.dpi(m3, 8), pad, 0);

        // "Otomatik" = the renderer's default role.
        ChipGroup autoGroup = new ChipGroup(m3);
        Chip auto = chip(m3, m3.getString(R.string.loxy_gl_color_auto), 0, "");
        autoGroup.addView(auto);
        chips.add(auto);
        body.addView(autoGroup);

        // The wallpaper's own colours (not the system palette, which follows the accent).
        TextView wpTitle = new TextView(m3);
        wpTitle.setText(m3.getString(R.string.loxy_gl_color_wallpaper));
        wpTitle.setTextAppearance(com.google.android.material.R.style
                .TextAppearance_Material3_LabelLarge);
        wpTitle.setPadding(0, LoxyDesign.dpi(m3, 12), 0, LoxyDesign.dpi(m3, 4));
        body.addView(wpTitle);
        ChipGroup wpGroup = new ChipGroup(m3);
        for (String role : new String[] {LoxyIconColors.WALLPAPER_1, LoxyIconColors.WALLPAPER_2,
                LoxyIconColors.WALLPAPER_3}) {
            Chip c = chip(m3, describe(m3, role), colorOf(m3, role), role);
            wpGroup.addView(c);
            chips.add(c);
        }
        body.addView(wpGroup);

        for (String pal : PALETTES) {
            TextView title = new TextView(m3);
            title.setText(paletteName(m3, pal));
            title.setTextAppearance(com.google.android.material.R.style
                    .TextAppearance_Material3_LabelLarge);
            title.setPadding(0, LoxyDesign.dpi(m3, 12), 0, LoxyDesign.dpi(m3, 4));
            body.addView(title);
            HorizontalScrollView hs = new HorizontalScrollView(m3);
            hs.setHorizontalScrollBarEnabled(false);
            ChipGroup g = new ChipGroup(m3);
            g.setSingleLine(true);
            for (int tone : TONES) {
                String role = pal + "_" + tone;
                int color = LoxyIconRenderer.parseRole(m3, role);
                if (color == 0) continue;
                Chip c = chip(m3, String.valueOf(tone), color, role);
                g.addView(c);
                chips.add(c);
            }
            hs.addView(g);
            body.addView(hs);
        }

        TextInputLayout hexLayout = new TextInputLayout(m3);
        hexLayout.setHint(m3.getString(R.string.loxy_gl_color_hex_hint));
        TextInputEditText hex = new TextInputEditText(hexLayout.getContext());
        hex.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        hex.setFilters(new InputFilter[] {new InputFilter.LengthFilter(7)});
        if (mValue.startsWith("#")) hex.setText(mValue);
        hexLayout.addView(hex);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hp.topMargin = LoxyDesign.dpi(m3, 16);
        body.addView(hexLayout, hp);

        for (Chip c : chips) {
            String role = (String) c.getTag();
            c.setChecked(role.equals(mValue));
            c.setOnClickListener(v -> {
                pick[0] = role;
                for (Chip o : chips) o.setChecked(o == c);
                hex.setText(null);
                hexLayout.setError(null);
            });
        }

        ScrollView scroll = new ScrollView(m3);
        scroll.addView(body);
        androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(m3)
                .setTitle(getTitle())
                .setView(scroll)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(
                android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
                    String typed = hex.getText() != null ? hex.getText().toString().trim() : "";
                    if (!typed.isEmpty()) {
                        if (!typed.startsWith("#")) typed = "#" + typed;
                        if (!typed.matches("#[0-9a-fA-F]{6}")) {
                            hexLayout.setError(m3.getString(R.string.loxy_gl_color_hex_error));
                            return;
                        }
                        setValue(typed.toUpperCase(Locale.ROOT));
                    } else {
                        setValue(pick[0]);
                    }
                    dialog.dismiss();
                }));
        dialog.show();
    }

    private static Chip chip(Context m3, String text, int color, String role) {
        // The stock Material 3 filter chip (style in res/layout/loxy_filter_chip.xml).
        Chip c = (Chip) android.view.LayoutInflater.from(m3).inflate(R.layout.loxy_filter_chip,
                null, false);
        c.setText(text);
        c.setTag(role);
        c.setCheckable(true);
        c.setCheckedIconVisible(true);
        if (color != 0) {
            c.setChipBackgroundColor(ColorStateList.valueOf(color));
            int on = LoxyIconRenderer.luminance(color) > 0.55f ? 0xFF1B1B1F : Color.WHITE;
            c.setTextColor(on);
            c.setCheckedIconTint(ColorStateList.valueOf(on));
        }
        c.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        return c;
    }
}
