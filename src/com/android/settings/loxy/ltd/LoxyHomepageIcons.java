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
 * Loxy Tasarım Dili Settings icons: strips ALL colored square/circle icon backgrounds
 * (LayerDrawable, AdaptiveIcon, AdaptiveIconDrawable, InsetDrawable) so every Settings
 * icon is a clean bare glyph tinted consistently without any background shape.
 */
public final class LoxyHomepageIcons {
    private static final int[] PALETTE = {
        0xFF387AFF, // One UI Cobalt Blue
        0xFF10B981, // Emerald
        0xFF8B5CF6, // Amethyst
        0xFFF59E0B, // Amber
        0xFFEC4899, // Rose
        0xFF06B6D4, // Cyan
        0xFF6366F1, // Indigo
    };

    private LoxyHomepageIcons() {}

    public static Drawable restyle(Context context, Drawable icon) {
        if (icon == null || context == null) return icon;
        try {
            String mode = LoxyKeys.getString(context.getContentResolver(),
                    LoxyKeys.SETTINGS_ICON_TINT, "aosp");
            // User decision 23 Oct: stock AOSP icons unless a Loxy tint is chosen.
            if ("aosp".equals(mode)) return icon;
            Drawable glyph = extractForegroundGlyph(icon);
            if (glyph == null) glyph = icon;

            Drawable.ConstantState cs = glyph.getConstantState();
            Drawable clean = (cs != null
                    ? cs.newDrawable(context.getResources()) : glyph).mutate();

            int tint;
            if ("gray".equals(mode)) {
                tint = LoxyDesign.icon(context);
            } else if ("accent".equals(mode)) {
                tint = LoxyDesign.accent(context);
            } else {
                // Deterministic vibrant One UI category color based on glyph state hash
                int hash = Math.abs((cs != null ? cs.hashCode() : glyph.hashCode()));
                tint = PALETTE[hash % PALETTE.length];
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
