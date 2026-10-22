/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.ContentResolver;
import android.provider.Settings;

import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxyMaterial;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/** Loxy defaults for "Loxy varsayılanlarına dön". There are no brand looks (LOXY_TASARIM_DILI.md 8b). */
final class LoxyPresets {
    private LoxyPresets() {}

    private static final String M = LoxyKeys.MATERIAL_PREFIX;
    private static final String GLASS = String.valueOf(LoxyMaterial.GLASS);
    private static final String OPAQUE = String.valueOf(LoxyMaterial.OPAQUE);

    private static final String[][] DEFAULTS = {
        {M + "shade", GLASS}, {M + "dock", GLASS}, {M + "drawer", GLASS},
        {M + "volume", GLASS}, {M + "power", GLASS}, {M + "notif_card", OPAQUE},
        {M + "folder", OPAQUE}, {M + "widget", OPAQUE},
        {LoxyKeys.NOTIF_CARD_STYLE, "ios"}, {LoxyKeys.HEADSUP_STYLE, "pill"},
        {LoxyKeys.SB_BATTERY_STYLE, "pill"}, {LoxyKeys.SB_CLOCK_POSITION, "left"},
        {LoxyKeys.ISLAND_MODE, "auto"}, {LoxyKeys.VOLUME_POSITION, "right"},
        {LoxyKeys.POWER_MENU_STYLE, "pills"}, {LoxyKeys.ICON_RECOLOR, "off"},
        {LoxyKeys.MOTION_APP_OPEN, "0"}, {LoxyKeys.MOTION_APP_CLOSE, "0"},
        {LoxyKeys.CHARGE_ANIM, "energy"}, {LoxyKeys.FP_ANIM, "pressure_ripple"},
        {LoxySecureDataStore.V_SHAPE, "com.loxy.overlay.shape.squircle"},
        {LoxySecureDataStore.V_CLOCK_FACE, "LOXY_GLASS"},
    };

    private static void apply(ContentResolver cr, String[][] preset) {
        LoxySecureDataStore store = new LoxySecureDataStore(cr);
        for (String[] kv : preset) {
            store.putString(kv[0], kv[1]);
        }
    }

    /** Clears every user-facing loxy_* key (factory look). */
    static void resetAll(ContentResolver cr) {
        for (Field f : LoxyKeys.class.getFields()) {
            if (!Modifier.isStatic(f.getModifiers()) || f.getType() != String.class) continue;
            try {
                String key = (String) f.get(null);
                if (key == null || !key.startsWith("loxy_") || key.endsWith("_")) continue;
                if (key.equals(LoxyKeys.FIRST_BOOT_DONE) || key.equals(LoxyKeys.SOLAR_LEVEL)
                        || key.equals(LoxyKeys.EXTRA_DARK_ACTIVE)
                        || key.equals(LoxyKeys.QUALITY_TIER)
                        || key.equals(LoxyKeys.ROOT_ENABLED)
                        // Runtime flag of LoxyServices, and the user's named themes (data).
                        || key.equals(LoxyKeys.ISLAND_VISIBLE)
                        || key.equals(LoxyKeys.SAVED_THEMES)) {
                    continue;
                }
                Settings.Secure.putString(cr, key, null);
            } catch (IllegalAccessException ignored) {
                // public field, not reachable
            }
        }
        for (String s : LoxyMaterial.SURFACES) {
            Settings.Secure.putString(cr, LoxyKeys.MATERIAL_PREFIX + s, null);
        }
        apply(cr, DEFAULTS);
    }
}
