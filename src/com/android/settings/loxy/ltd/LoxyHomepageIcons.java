/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy.ltd;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableWrapper;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.ShapeDrawable;

import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyKeys;

/**
 * Loxy Tasarım Dili Settings icons (loxy_settings_icon_tint). Default (user decision 10 Nov):
 * no background at all, only the coloured glyph. The choices strip the coloured backgrounds
 * (LayerDrawable, AdaptiveIconDrawable, InsetDrawable) and tint the bare glyph: one colour per
 * settings category ("category"), the accent (default), black / white ("mono") or grey; "aosp"
 * keeps the stock icons with their backgrounds.
 */
public final class LoxyHomepageIcons {
    private static final int BLUE = 0xFF387AFF;
    private static final int GREEN = 0xFF10B981;
    private static final int PURPLE = 0xFF8B5CF6;
    private static final int AMBER = 0xFFF59E0B;
    private static final int ROSE = 0xFFEC4899;
    private static final int CYAN = 0xFF06B6D4;
    private static final int RED = 0xFFEF4444;
    private static final int SLATE = 0xFF64748B;

    private LoxyHomepageIcons() {}

    /** The colour of a homepage entry's category ("Kategori tonu"). */
    public static int categoryColor(String key) {
        if (key == null) return SLATE;
        switch (key) {
            case "top_level_network":
            case "top_level_connected_devices":
                return BLUE;
            case "top_level_apps":
            case "top_level_storage":
                return CYAN;
            case "top_level_notifications":
            case "top_level_priority_modes":
            case "top_level_sound":
                return ROSE;
            case "top_level_battery":
                return GREEN;
            case "top_level_display":
            case "top_level_wallpaper":
            case "top_level_loxy":
            case "top_level_communal":
                return AMBER;
            case "top_level_accessibility":
            case "top_level_supervision":
                return PURPLE;
            case "top_level_security":
            case "top_level_privacy":
            case "top_level_safety_center":
            case "top_level_location":
                return GREEN;
            case "top_level_emergency":
                return RED;
            default:
                return SLATE; // accounts, system, about, support
        }
    }

    /** Default of loxy_settings_icon_tint. */
    /** Default (user decision 10 Nov): the accent glyph alone, no background (three colours). */
    public static final String DEFAULT_MODE = "accent";

    /** Current choice; the homepage re-binds its icons when it changes. */
    public static String mode(Context context) {
        try {
            return LoxyKeys.getString(context.getContentResolver(),
                    LoxyKeys.SETTINGS_ICON_TINT, DEFAULT_MODE);
        } catch (RuntimeException e) {
            return DEFAULT_MODE;
        }
    }

    public static Drawable restyle(Context context, Drawable icon) {
        return restyle(context, icon, null);
    }

    public static Drawable restyle(Context context, Drawable icon, String key) {
        if (icon == null || context == null) return icon;
        try {
            String mode = mode(context);
            if ("aosp".equals(mode)) return icon;
            Drawable glyph = extractForegroundGlyph(icon);
            if (glyph == null) glyph = icon;

            Drawable.ConstantState cs = glyph.getConstantState();
            Drawable clean = (cs != null
                    ? cs.newDrawable(context.getResources()) : glyph).mutate();

            int tint;
            switch (mode) {
                case "gray":
                    tint = LoxyDesign.icon(context);
                    break;
                case "accent":
                    tint = LoxyDesign.accent(context);
                    break;
                case "mono":
                    tint = LoxyDesign.textPrimary(context);
                    break;
                default:
                    tint = categoryColor(key);
                    break;
            }
            clean.setTintList(ColorStateList.valueOf(tint));
            return clean;
        } catch (RuntimeException e) {
            return icon;
        }
    }

    private static Drawable extractForegroundGlyph(Drawable d) {
        int guard = 0;
        Drawable cur = d;
        while (cur != null && guard++ < 8) {
            if (cur instanceof AdaptiveIconDrawable) {
                Drawable fg = ((AdaptiveIconDrawable) cur).getForeground();
                if (fg != null) {
                    cur = fg;
                    continue;
                }
                break;
            }
            if (cur instanceof LayerDrawable) {
                LayerDrawable ld = (LayerDrawable) cur;
                int n = ld.getNumberOfLayers();
                if (n == 1 && ld.getDrawable(0) != null) {
                    cur = ld.getDrawable(0);
                    continue;
                }
                if (n >= 2) {
                    Drawable last = ld.getDrawable(n - 1);
                    if (last != null) {
                        cur = last;
                        continue;
                    }
                }
                break;
            }
            if (cur instanceof InsetDrawable) {
                Drawable inner = ((InsetDrawable) cur).getDrawable();
                if (inner != null) {
                    cur = inner;
                    continue;
                }
                break;
            }
            if (cur instanceof DrawableWrapper) {
                Drawable inner = ((DrawableWrapper) cur).getDrawable();
                if (inner != null) {
                    cur = inner;
                    continue;
                }
                break;
            }
            break;
        }
        return cur;
    }
}
