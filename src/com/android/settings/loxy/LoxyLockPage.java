/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.ContentResolver;
import android.provider.Settings;

import androidx.preference.Preference;
import androidx.preference.PreferenceDataStore;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.TwoStatePreference;

import com.android.settings.R;
import com.android.settings.loxy.ltd.LoxySliderPreference;
import com.loxy.common.LoxyKeys;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Keeps the lock screen and AOD pages honest: a control that the selected clock face cannot
 * draw is disabled (and says why) instead of doing nothing, and the weight slider offers exactly
 * the weights the face's font has (LoxyClocks LoxyClockView.weightRange).
 */
final class LoxyLockPage {
    static final String PAGE_LOCK = "loxy_page_lockscreen";
    static final String PAGE_AOD = "loxy_page_aod";

    private static final String GLASS = "LOXY_GLASS";
    private static final String SERIF = "LOXY_SERIF";
    private static final String SANS = "LOXY_SANS";
    private static final String CYBER = "LOXY_CYBER";
    private static final String HAIRLINE = "LOXY_HAIRLINE";
    private static final String CURSIVE = "LOXY_CURSIVE";
    private static final String DOTS = "LOXY_DOTS";
    private static final String DEFAULT_CLOCK = "DEFAULT";

    /** Summaries from the page XML, restored when a control is enabled again. */
    private static final Map<Preference, CharSequence> sSummaries = new WeakHashMap<>();

    private LoxyLockPage() {}

    /** True when [key] changes what these pages enable. */
    static boolean affects(String key) {
        return LoxySecureDataStore.V_CLOCK_FACE.equals(key) || LoxyKeys.CLOCK_GLASS.equals(key)
                || LoxyKeys.AOD_STYLE.equals(key) || LoxyKeys.APPLY_MODE.equals(key)
                || LoxyKeys.EDGE_LIGHT.equals(key) || LoxyKeys.CHARGE_ANIM.equals(key)
                || LoxyKeys.SB_BATTERY_STYLE.equals(key);
    }

    /** Natural weight of each face; Settings writes it when the face changes. */
    static int defaultWeight(String face) {
        if (HAIRLINE.equals(face)) return 100;
        if (SERIF.equals(face)) return 400;
        if (SANS.equals(face)) return 700;
        if (GLASS.equals(face) || CURSIVE.equals(face)) return 500;
        return 0; // one weight only (monospace, dots, Android clock)
    }

    /** The clock SystemUI shows: lock_screen_custom_clock_face, as ClockRegistry reads it. */
    static String currentClock(ContentResolver cr) {
        String json = Settings.Secure.getString(cr, "lock_screen_custom_clock_face");
        if (json != null && !json.isEmpty()) {
            try {
                String id = new JSONObject(json).optString("clockId", "");
                if (!id.isEmpty()) return id;
            } catch (JSONException e) {
                // unreadable: ClockRegistry falls back to its default clock as well
            }
        }
        return DEFAULT_CLOCK;
    }

    static void update(PreferenceFragmentCompat f, String page) {
        PreferenceDataStore store = f.getPreferenceManager().getPreferenceDataStore();
        if (store == null || f.getContext() == null) return;
        // Biometric effects only where the hardware exists (user decision 23 Oct).
        android.content.pm.PackageManager pm = f.getContext().getPackageManager();
        Preference faceAnim = f.findPreference(LoxyKeys.FACE_ANIM);
        if (faceAnim != null) {
            faceAnim.setVisible(pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_FACE));
        }
        Preference fp = f.findPreference(LoxyKeys.FP_ANIM);
        if (fp != null) {
            fp.setVisible(pm.hasSystemFeature(
                    android.content.pm.PackageManager.FEATURE_FINGERPRINT));
        }
        // Notifications: the edge light options belong to the edge light.
        boolean edge = store.getBoolean(LoxyKeys.EDGE_LIGHT, false);
        set(f, LoxyKeys.EDGE_LIGHT_STYLE, edge, 0);
        set(f, LoxyKeys.EDGE_LIGHT_WIDTH, edge, R.string.loxy_edge_needs_on);
        set(f, LoxyKeys.EDGE_LIGHT_DURATION, edge, R.string.loxy_edge_needs_on);
        // Motion: the height belongs to "Loxy Enerji".
        set(f, LoxyKeys.CHARGE_ENERGY_HEIGHT,
                "energy".equals(store.getString(LoxyKeys.CHARGE_ANIM, "energy")),
                R.string.loxy_charge_only_energy);
        // Status bar: the text style always shows the percentage.
        set(f, LoxyKeys.SB_BATTERY_PERCENT,
                !"text".equals(store.getString(LoxyKeys.SB_BATTERY_STYLE, "pill")),
                R.string.loxy_battery_pct_text);
        if (!PAGE_LOCK.equals(page) && !PAGE_AOD.equals(page)) return;
        String face = store.getString(LoxySecureDataStore.V_CLOCK_FACE,
                currentClock(f.getContext().getContentResolver()));
        boolean loxy = face != null && face.startsWith("LOXY_");
        boolean glassFace = GLASS.equals(face);
        boolean glassOn = store.getBoolean(LoxyKeys.CLOCK_GLASS, true);

        // ---- clock editor (lock screen page)
        set(f, LoxyKeys.CLOCK_GLASS, glassFace, R.string.loxy_lock_only_glass);
        set(f, LoxyKeys.CLOCK_DEPTH, glassFace && glassOn,
                glassFace ? R.string.loxy_lock_depth_needs_glass : R.string.loxy_lock_only_glass);
        set(f, LoxyKeys.CLOCK_ALPHA, loxy, R.string.loxy_lock_only_loxy);
        set(f, LoxyKeys.CLOCK_COLOR, loxy, 0);
        set(f, LoxyKeys.CLOCK_SIZE, loxy, R.string.loxy_lock_only_loxy);
        set(f, LoxyKeys.CLOCK_POSITION, loxy, 0);
        weight(f, store, face, loxy);

        // ---- AOD page: the Loxy faces draw the AOD styles; the LED settings belong to "led".
        set(f, LoxyKeys.AOD_STYLE, loxy, 0);
        boolean led = loxy && "led".equals(store.getString(LoxyKeys.AOD_STYLE, "lock"));
        set(f, LoxyKeys.LED_MATRIX_SIZE, led, 0);
        set(f, LoxyKeys.LED_MATRIX_FLICKER, led, R.string.loxy_aod_only_led);
        set(f, LoxyKeys.LED_MATRIX_FPS, led, R.string.loxy_aod_only_led);
        set(f, "lx_led_editor", led, R.string.loxy_aod_only_led);
    }

    /** Weights the face's font really has (see LoxyClockView.weightRange). */
    private static void weight(PreferenceFragmentCompat f, PreferenceDataStore store,
            String face, boolean loxy) {
        Preference p = f.findPreference(LoxyKeys.CLOCK_WEIGHT);
        if (!(p instanceof LoxySliderPreference)) return;
        LoxySliderPreference s = (LoxySliderPreference) p;
        int min;
        int max;
        int step;
        if (GLASS.equals(face) || SANS.equals(face) || HAIRLINE.equals(face)) {
            min = 100;
            max = 900;
            step = 50;
        } else if (CURSIVE.equals(face)) {
            min = 400;
            max = 700;
            step = 50;
        } else if (SERIF.equals(face)) {
            // Noto Serif: regular and bold only.
            min = 400;
            max = 700;
            step = 300;
        } else {
            // Monospace (Siber), dot matrix and the Android clock: one weight.
            set(f, LoxyKeys.CLOCK_WEIGHT, false,
                    loxy ? R.string.loxy_lock_weight_fixed : R.string.loxy_lock_only_loxy);
            return;
        }
        set(f, LoxyKeys.CLOCK_WEIGHT, true, 0);
        if (min < s.getMin()) {
            s.setMin(min);
            s.setMax(max);
        } else {
            s.setMax(max);
            s.setMin(min);
        }
        s.setSliderIncrement(step);
        int v = store.getInt(LoxyKeys.CLOCK_WEIGHT, s.getValue());
        int snapped = min + Math.round((Math.max(min, Math.min(max, v)) - min) / (float) step) * step;
        snapped = Math.max(min, Math.min(max, snapped));
        if (snapped != s.getValue() || snapped != v) s.setValue(snapped);
    }

    /** Enables [key]; a disabled control says why (lists keep their value summary). */
    private static void set(PreferenceFragmentCompat f, String key, boolean enabled, int why) {
        Preference p = f.findPreference(key);
        if (p == null) return;
        p.setEnabled(enabled);
        if (p.getSummaryProvider() != null) return;
        if (enabled) {
            if (!sSummaries.containsKey(p)) return;
            if (p instanceof TwoStatePreference) {
                ((TwoStatePreference) p).setSummaryOn(null);
                ((TwoStatePreference) p).setSummaryOff(null);
            }
            p.setSummary(sSummaries.remove(p));
            return;
        }
        if (why == 0) return;
        if (!sSummaries.containsKey(p)) sSummaries.put(p, p.getSummary());
        CharSequence text = f.getText(why);
        if (p instanceof TwoStatePreference) {
            ((TwoStatePreference) p).setSummaryOn(text);
            ((TwoStatePreference) p).setSummaryOff(text);
        }
        p.setSummary(text);
    }
}
