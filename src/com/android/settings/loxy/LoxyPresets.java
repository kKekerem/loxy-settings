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

/** One-tap looks: Loxy, iOS 26, One UI, Pixel, Nothing. Only style keys change. */
final class LoxyPresets {
    private LoxyPresets() {}

    private static final String M = LoxyKeys.MATERIAL_PREFIX;
    private static final String GLASS = String.valueOf(LoxyMaterial.GLASS);
    private static final String TRANSLUCENT = String.valueOf(LoxyMaterial.TRANSLUCENT);
    private static final String TRANSPARENT = String.valueOf(LoxyMaterial.TRANSPARENT);
    private static final String OPAQUE = String.valueOf(LoxyMaterial.OPAQUE);

    static final String[][] LOXY = {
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
    static final String[][] IOS = {
        {M + "shade", GLASS}, {M + "dock", GLASS}, {M + "drawer", GLASS},
        {M + "volume", GLASS}, {M + "power", GLASS}, {M + "notif_card", GLASS},
        {M + "folder", GLASS}, {M + "widget", GLASS}, {M + "island", OPAQUE},
        {LoxyKeys.NOTIF_CARD_STYLE, "ios"}, {LoxyKeys.HEADSUP_STYLE, "pill"},
        {LoxyKeys.SB_BATTERY_STYLE, "pill"}, {LoxyKeys.SB_CLOCK_POSITION, "left"},
        {LoxyKeys.ISLAND_MODE, "island"}, {LoxyKeys.VOLUME_POSITION, "left"},
        {LoxyKeys.POWER_MENU_STYLE, "slide"}, {LoxyKeys.ICON_RECOLOR, "glass"},
        {LoxyKeys.MOTION_APP_OPEN, "0"}, {LoxyKeys.UNLOCK_ANIM, "zoom"},
        {LoxyKeys.LOCK_NOTIF_MODE, "stack"}, {LoxyKeys.CLOCK_GLASS, "1"},
        {LoxySecureDataStore.V_SHAPE, "com.loxy.overlay.shape.squircle"},
        {LoxySecureDataStore.V_CLOCK_FACE, "LOXY_GLASS"},
    };
    static final String[][] ONEUI = {
        {M + "shade", TRANSLUCENT}, {M + "dock", TRANSPARENT}, {M + "drawer", TRANSLUCENT},
        {M + "volume", TRANSLUCENT}, {M + "power", TRANSLUCENT}, {M + "notif_card", OPAQUE},
        {M + "folder", TRANSLUCENT},
        {LoxyKeys.NOTIF_CARD_STYLE, "oneui"}, {LoxyKeys.HEADSUP_STYLE, "card"},
        {LoxyKeys.SB_BATTERY_STYLE, "icon"}, {LoxyKeys.SB_CLOCK_POSITION, "left"},
        {LoxyKeys.ISLAND_MODE, "nowbar"}, {LoxyKeys.VOLUME_POSITION, "right"},
        {LoxyKeys.POWER_MENU_STYLE, "pills"}, {LoxyKeys.ICON_RECOLOR, "off"},
        {LoxyKeys.MOTION_APP_OPEN, "9"}, {LoxyKeys.MOTION_APP_CLOSE, "9"},
        {LoxyKeys.CHARGE_ANIM, "capsule"}, {LoxyKeys.LOCK_NOTIF_MODE, "compact"},
        {LoxySecureDataStore.V_SHAPE, "com.loxy.overlay.shape.squircle"},
        {LoxySecureDataStore.V_CLOCK_FACE, "LOXY_SANS"},
    };
    static final String[][] PIXEL = {
        {M + "shade", OPAQUE}, {M + "dock", TRANSPARENT}, {M + "drawer", OPAQUE},
        {M + "volume", OPAQUE}, {M + "power", OPAQUE}, {M + "notif_card", OPAQUE},
        {M + "folder", OPAQUE},
        {LoxyKeys.NOTIF_CARD_STYLE, "pixel"}, {LoxyKeys.HEADSUP_STYLE, "card"},
        {LoxyKeys.SB_BATTERY_STYLE, "icon"}, {LoxyKeys.SB_CLOCK_POSITION, "left"},
        {LoxyKeys.ISLAND_MODE, "off"}, {LoxyKeys.VOLUME_POSITION, "right"},
        {LoxyKeys.POWER_MENU_STYLE, "pills"}, {LoxyKeys.ICON_RECOLOR, "mono"},
        {LoxyKeys.MOTION_APP_OPEN, "8"}, {LoxyKeys.MOTION_APP_CLOSE, "8"},
        {LoxyKeys.CHARGE_ANIM, "crystal"}, {LoxyKeys.LOCK_NOTIF_MODE, "compact"},
        {LoxySecureDataStore.V_SHAPE, "com.loxy.overlay.shape.circle"},
        {LoxySecureDataStore.V_CLOCK_FACE, "DEFAULT"},
    };
    static final String[][] NOTHING = {
        {M + "shade", OPAQUE}, {M + "dock", TRANSPARENT}, {M + "drawer", OPAQUE},
        {M + "volume", OPAQUE}, {M + "power", OPAQUE}, {M + "notif_card", OPAQUE},
        {M + "folder", OPAQUE},
        {LoxyKeys.NOTIF_CARD_STYLE, "minimal"}, {LoxyKeys.HEADSUP_STYLE, "card"},
        {LoxyKeys.SB_BATTERY_STYLE, "dots"}, {LoxyKeys.SB_CLOCK_POSITION, "left"},
        {LoxyKeys.ISLAND_MODE, "pill"}, {LoxyKeys.VOLUME_POSITION, "right"},
        {LoxyKeys.POWER_MENU_STYLE, "side"}, {LoxyKeys.ICON_RECOLOR, "mono"},
        {LoxyKeys.AOD_STYLE, "dots"}, {LoxyKeys.CHARGE_ANIM, "energy"},
        {LoxyKeys.FP_ANIM, "dotscan"}, {LoxyKeys.LOCK_NOTIF_MODE, "count"},
        {LoxySecureDataStore.V_SHAPE, "com.loxy.overlay.shape.rounded"},
        {LoxySecureDataStore.V_CLOCK_FACE, "LOXY_DOTS"},
    };

    static void apply(ContentResolver cr, String[][] preset) {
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
                        || key.equals(LoxyKeys.ROOT_ENABLED)) {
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
        apply(cr, LOXY);
    }
}
