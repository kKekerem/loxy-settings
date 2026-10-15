/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy.ltd;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.ShapeDrawable;

import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyKeys;

/**
 * Loxy Tasarım Dili homepage icons: AOSP 17 draws every top-level icon as a coloured shape with a
 * glyph on top. LTD uses bare line glyphs whose colour follows
 * {@link LoxyKeys#SETTINGS_ICON_TINT}: {@code category} (the glyph takes the colour the shape
 * had, default), {@code gray} or {@code accent} (wallpaper colour). Size and inset are kept, so
 * rows stay aligned.
 */
public final class LoxyHomepageIcons {
    private LoxyHomepageIcons() {}

    public static Drawable restyle(Context context, Drawable icon) {
        if (!(icon instanceof LayerDrawable)) return icon;
        LayerDrawable src = (LayerDrawable) icon;
        if (src.getNumberOfLayers() < 2) return icon;
        Drawable shape = src.getDrawable(0);
        Drawable glyph = src.getDrawable(1);
        if (!(shape instanceof ShapeDrawable) || glyph == null) return icon;
        try {
            int category = ((ShapeDrawable) shape).getPaint().getColor();
            String mode = LoxyKeys.getString(context.getContentResolver(),
                    LoxyKeys.SETTINGS_ICON_TINT, "category");
            int tint = "gray".equals(mode) ? LoxyDesign.icon(context)
                    : "accent".equals(mode) ? LoxyDesign.accent(context)
                    : category;
            Drawable.ConstantState cs = glyph.getConstantState();
            Drawable line = (cs != null ? cs.newDrawable(context.getResources()) : glyph).mutate();
            line.setTintList(ColorStateList.valueOf(tint));

            ColorDrawable spacer = new ColorDrawable(Color.TRANSPARENT);
            LayerDrawable out = new LayerDrawable(new Drawable[] {spacer, line});
            copyGeometry(src, 0, out, 0);
            copyGeometry(src, 1, out, 1);
            return out;
        } catch (RuntimeException e) {
            return icon;
        }
    }

    private static void copyGeometry(LayerDrawable from, int i, LayerDrawable to, int j) {
        int w = from.getLayerWidth(i);
        int h = from.getLayerHeight(i);
        if (w <= 0) w = from.getDrawable(i).getIntrinsicWidth();
        if (h <= 0) h = from.getDrawable(i).getIntrinsicHeight();
        if (w > 0 && h > 0) to.setLayerSize(j, w, h);
        to.setLayerInsetRelative(j, from.getLayerInsetStart(i), from.getLayerInsetTop(i),
                from.getLayerInsetEnd(i), from.getLayerInsetBottom(i));
        to.setLayerGravity(j, from.getLayerGravity(i));
    }
}
