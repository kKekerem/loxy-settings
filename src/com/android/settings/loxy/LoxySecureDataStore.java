/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.ContentResolver;
import android.graphics.Color;
import android.provider.Settings;
import android.util.Log;

import androidx.preference.PreferenceDataStore;

import com.loxy.common.LoxyKeys;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Every Loxy UI preference persists straight into Settings.Secure, which is the
 * contract read by SystemUI, Launcher3 and LoxyServices (see LoxyKeys). A few
 * "virtual" keys map onto existing AOSP mechanisms instead:
 *  - loxy_v_font / loxy_v_shape -> THEME_CUSTOMIZATION_OVERLAY_PACKAGES json
 *  - loxy_v_accent              -> loxy_accent_color (hex string <-> int)
 *  - loxy_v_clock_face          -> lock_screen_custom_clock_face json
 *  - loxy_v_back_left / _right  -> Secure back_gesture_inset_scale_left/right (AOSP floats,
 *                                  slider index into config_backGestureInsetScales)
 *  - loxy_v_force_resizable     -> Global force_resizable_activities
 *  - loxy_v_freeform            -> Global enable_freeform_support
 *  - loxy_v_edge_{left,right}_{up,down} -> one slot of the loxy_edge_gestures JSON
 * Float keys (loxy_motion_*_damping, *_stiffness, *_scale) are stored as strings ("0.93")
 * while their sliders work on ints (hundredths, see {@link #floatScale}).
 */
public class LoxySecureDataStore extends PreferenceDataStore {
    private static final String TAG = "LoxyDataStore";

    public static final String V_FONT = "loxy_v_font";
    public static final String V_SHAPE = "loxy_v_shape";
    public static final String V_ACCENT = "loxy_v_accent";
    public static final String V_CLOCK_FACE = "loxy_v_clock_face";
    public static final String V_BACK_LEFT = "loxy_v_back_left";
    public static final String V_BACK_RIGHT = "loxy_v_back_right";
    public static final String V_FORCE_RESIZABLE = "loxy_v_force_resizable";
    public static final String V_FREEFORM = "loxy_v_freeform";
    public static final String V_EDGE_PREFIX = "loxy_v_edge_";
    /** Item 53: loxy_v_backtap_{double,triple} -> one slot of the loxy_back_tap JSON (LoxyServices BackTapController). */
    public static final String V_BACKTAP_PREFIX = "loxy_v_backtap_";
    /** Slots of loxy_edge_gestures (LoxyKeys.EDGE_GESTURES contract). */
    public static final String[] EDGE_SLOTS = {"left_up", "left_down", "right_up", "right_down"};
    public static final String EDGE_NONE = "none";

    /** AOSP default when config_backGestureInsetScales cannot be read. */
    private static final float[] BACK_SCALES_DEFAULT = {0.60f, 1.00f, 1.33f};

    /**
     * Float keys and the factor between the stored float and the slider's int
     * (damping 0.93 = slider 93, stiffness 224 = slider 224).
     */
    public static float floatScale(String key) {
        switch (key) {
            case LoxyKeys.MOTION_MOVE_DAMPING:
            case LoxyKeys.MOTION_SCALE_DAMPING:
            case LoxyKeys.MOTION_WALL_SCALE:
            case LoxyKeys.MOTION_HOME_SCALE:
                return 100f;
            case LoxyKeys.MOTION_MOVE_STIFFNESS:
            case LoxyKeys.MOTION_SCALE_STIFFNESS:
                return 1f;
            default:
                return 0f;
        }
    }

    /** Back gesture inset scales offered by the platform (AOSP's own slider uses them too). */
    public static float[] backScales() {
        try {
            android.content.res.TypedArray a = android.content.res.Resources.getSystem()
                    .obtainTypedArray(com.android.internal.R.array.config_backGestureInsetScales);
            float[] out = new float[a.length()];
            for (int i = 0; i < out.length; i++) out[i] = a.getFloat(i, 1f);
            a.recycle();
            if (out.length > 0) return out;
        } catch (RuntimeException e) {
            Log.w(TAG, "config_backGestureInsetScales", e);
        }
        return BACK_SCALES_DEFAULT;
    }

    private static String backKey(String key) {
        return V_BACK_LEFT.equals(key) ? Settings.Secure.BACK_GESTURE_INSET_SCALE_LEFT
                : Settings.Secure.BACK_GESTURE_INSET_SCALE_RIGHT;
    }

    private static String globalKey(String key) {
        return V_FORCE_RESIZABLE.equals(key)
                ? Settings.Global.DEVELOPMENT_FORCE_RESIZABLE_ACTIVITIES
                : Settings.Global.DEVELOPMENT_ENABLE_FREEFORM_WINDOWS_SUPPORT;
    }

    /** Formats a float for Settings.Secure; always '.' (Turkish locale writes ','). */
    public static String formatFloat(float v, float scale) {
        return scale >= 100f ? String.format(java.util.Locale.ROOT, "%.2f", v)
                : String.format(java.util.Locale.ROOT, "%.0f", v);
    }

    private static final String CAT_FONT = "android.theme.customization.font";
    private static final String CAT_SHAPE = "android.theme.customization.adaptive_icon_shape";
    private static final String CLOCK_FACE_KEY = "lock_screen_custom_clock_face";

    /** Notified after every write so live previews can refresh. */
    public interface Listener {
        void onLoxyValueChanged(String key);
    }

    private final ContentResolver mResolver;
    private Listener mListener;
    /** Values waiting for the "Uygula" button when loxy_apply_mode = button. */
    private final java.util.LinkedHashMap<String, Object> mStaged = new java.util.LinkedHashMap<>();

    public LoxySecureDataStore(ContentResolver resolver) {
        mResolver = resolver;
    }

    public void setListener(Listener l) {
        mListener = l;
    }

    // ---------------------------------------------------------------- staging
    /** True when changes wait for "Uygula" (the mode key itself always applies at once). */
    private boolean stages(String key) {
        // User, 11 Nov: every setting applies at once; the "Uygula" mode is gone (a phone left
        // in button mode kept every lock screen / AOD change waiting).
        return false;
    }

    public boolean hasStaged() {
        return !mStaged.isEmpty();
    }

    /** Writes every staged value; returns how many were applied. */
    public int commitStaged() {
        int n = 0;
        for (java.util.Map.Entry<String, Object> e : mStaged.entrySet()) {
            Object v = e.getValue();
            if (v instanceof Boolean) writeBoolean(e.getKey(), (Boolean) v);
            else if (v instanceof Integer) writeInt(e.getKey(), (Integer) v);
            else writeString(e.getKey(), (String) v);
            n++;
        }
        mStaged.clear();
        changed(LoxyKeys.APPLY_MODE);
        return n;
    }

    public void discardStaged() {
        mStaged.clear();
    }

    /** Drops waiting values of the given keys only (section resets). */
    public void discardStaged(String[] keys) {
        for (String k : keys) mStaged.remove(k);
    }

    /** Read-only view of the waiting values (the page preview draws them). */
    public java.util.Map<String, Object> stagedValues() {
        return java.util.Collections.unmodifiableMap(mStaged);
    }

    // ---------------------------------------------------------------- writes
    @Override
    public void putBoolean(String key, boolean value) {
        if (stages(key)) mStaged.put(key, value); else writeBoolean(key, value);
        changed(key);
    }

    @Override
    public void putInt(String key, int value) {
        if (stages(key)) mStaged.put(key, value); else writeInt(key, value);
        changed(key);
    }

    @Override
    public void putString(String key, String value) {
        // A new clock face starts at the weight it was drawn for (Hairline thin, Sans bold...),
        // so the weight slider always shows what the lock screen draws.
        if (V_CLOCK_FACE.equals(key) && value != null
                && !value.equals(getString(V_CLOCK_FACE, null))) {
            int w = LoxyLockPage.defaultWeight(value);
            if (w > 0) {
                if (stages(LoxyKeys.CLOCK_WEIGHT)) mStaged.put(LoxyKeys.CLOCK_WEIGHT, w);
                else writeInt(LoxyKeys.CLOCK_WEIGHT, w);
            }
        }
        if (stages(key)) mStaged.put(key, value); else writeString(key, value);
        changed(key);
    }

    private void writeBoolean(String key, boolean value) {
        if (V_FORCE_RESIZABLE.equals(key) || V_FREEFORM.equals(key)) {
            Settings.Global.putInt(mResolver, globalKey(key), value ? 1 : 0);
            return;
        }
        Settings.Secure.putInt(mResolver, key, value ? 1 : 0);
        if (LoxyKeys.SB_BATTERY_PERCENT.equals(key)) {
            // The "Simge (AOSP)" battery reads the AOSP setting: one switch for every style.
            Settings.System.putInt(mResolver, Settings.System.SHOW_BATTERY_PERCENT,
                    value ? 1 : 0);
        }
    }

    private void writeInt(String key, int value) {
        if (V_BACK_LEFT.equals(key) || V_BACK_RIGHT.equals(key)) {
            float[] scales = backScales();
            int i = Math.max(0, Math.min(scales.length - 1, value));
            Settings.Secure.putFloat(mResolver, backKey(key), scales[i]);
            return;
        }
        float scale = floatScale(key);
        if (scale > 0f) {
            Settings.Secure.putString(mResolver, key, formatFloat(value / scale, scale));
            return;
        }
        Settings.Secure.putInt(mResolver, key, value);
    }

    private void writeString(String key, String value) {
        if (key.startsWith(V_EDGE_PREFIX)) {
            putEdgeGesture(key.substring(V_EDGE_PREFIX.length()), value);
            return;
        }
        if (key.startsWith(V_BACKTAP_PREFIX)) {
            putBackTap(key.substring(V_BACKTAP_PREFIX.length()), value);
            return;
        }
        switch (key) {
            case V_FONT:
                putOverlayCategory(CAT_FONT, value);
                break;
            case V_SHAPE:
                putOverlayCategory(CAT_SHAPE, value);
                break;
            case V_ACCENT:
            case "loxy_v_accent_hex": {
                int c = parseColor(value);
                if (c == 0 || "auto".equals(value) || value == null || value.isEmpty()) {
                    Settings.Secure.putString(mResolver, LoxyKeys.ACCENT_COLOR, "auto");
                    try {
                        JSONObject json = overlayJson();
                        json.remove("android.theme.customization.system_palette");
                        json.remove("android.theme.customization.accent_color");
                        json.remove("android.theme.customization.color_source");
                        json.remove("android.theme.customization.seed_color_list");
                        json.put("_applied_timestamp", System.currentTimeMillis());
                        Settings.Secure.putString(mResolver,
                                Settings.Secure.THEME_CUSTOMIZATION_OVERLAY_PACKAGES, json.toString());
                    } catch (JSONException e) {
                        Log.w(TAG, "clear accent overlay json", e);
                    }
                } else {
                    String hex = String.format("%06X", c & 0xFFFFFF);
                    Settings.Secure.putString(mResolver, LoxyKeys.ACCENT_COLOR, "#" + hex);
                    try {
                        JSONObject json = overlayJson();
                        json.put("android.theme.customization.system_palette", hex);
                        json.put("android.theme.customization.accent_color", hex);
                        json.put("android.theme.customization.color_source", "preset");
                        json.put("_applied_timestamp", System.currentTimeMillis());
                        Settings.Secure.putString(mResolver,
                                Settings.Secure.THEME_CUSTOMIZATION_OVERLAY_PACKAGES, json.toString());
                    } catch (JSONException e) {
                        Log.w(TAG, "put accent overlay json", e);
                    }
                }
                com.android.settings.loxy.ltd.LoxyCardDrawable.resetColorCache();
                break;
            }
            case V_CLOCK_FACE:
                putClockFace(value);
                break;
            case LoxyKeys.AOD_STYLE:
                Settings.Secure.putString(mResolver, key, value);
                // The dimmed wallpaper is drawn by AOSP's AOD pipeline: it needs AOD on (also the full-screen
                // AOD's first seconds, item 267b).
                if ("dim_wallpaper".equals(value) || "tam_ekran".equals(value)) {
                    Settings.Secure.putInt(mResolver, Settings.Secure.DOZE_ALWAYS_ON, 1);
                }
                break;
            default:
                Settings.Secure.putString(mResolver, key, value);
        }
    }

    // ---------------------------------------------------------------- reads
    @Override
    public boolean getBoolean(String key, boolean defValue) {
        if (mStaged.get(key) instanceof Boolean) return (Boolean) mStaged.get(key);
        if (V_FORCE_RESIZABLE.equals(key) || V_FREEFORM.equals(key)) {
            return Settings.Global.getInt(mResolver, globalKey(key), defValue ? 1 : 0) != 0;
        }
        return Settings.Secure.getInt(mResolver, key, defValue ? 1 : 0) != 0;
    }

    @Override
    public int getInt(String key, int defValue) {
        if (mStaged.get(key) instanceof Integer) return (Integer) mStaged.get(key);
        if (V_BACK_LEFT.equals(key) || V_BACK_RIGHT.equals(key)) {
            float now = Settings.Secure.getFloat(mResolver, backKey(key), 1.0f);
            float[] scales = backScales();
            int best = Math.max(0, Math.min(scales.length - 1, defValue));
            float bestD = Float.MAX_VALUE;
            for (int i = 0; i < scales.length; i++) {
                float d = Math.abs(scales[i] - now);
                if (d < bestD) {
                    bestD = d;
                    best = i;
                }
            }
            return best;
        }
        float scale = floatScale(key);
        if (scale > 0f) {
            String raw = Settings.Secure.getString(mResolver, key);
            if (raw == null || raw.isEmpty()) return defValue;
            try {
                return Math.round(Float.parseFloat(raw.trim().replace(',', '.')) * scale);
            } catch (NumberFormatException e) {
                return defValue;
            }
        }
        return Settings.Secure.getInt(mResolver, key, defValue);
    }

    @Override
    public String getString(String key, String defValue) {
        if (mStaged.get(key) instanceof String) return (String) mStaged.get(key);
        if (key.startsWith(V_EDGE_PREFIX)) {
            return edgeGestures(mResolver).optString(key.substring(V_EDGE_PREFIX.length()),
                    defValue != null ? defValue : EDGE_NONE);
        }
        if (key.startsWith(V_BACKTAP_PREFIX)) {
            return jsonSetting(mResolver, LoxyKeys.BACK_TAP).optString(key.substring(V_BACKTAP_PREFIX.length()),
                    defValue != null ? defValue : EDGE_NONE);
        }
        switch (key) {
            case V_FONT:
                return getOverlayCategory(CAT_FONT, defValue);
            case V_SHAPE:
                return getOverlayCategory(CAT_SHAPE, defValue);
            case V_ACCENT:
            case "loxy_v_accent_hex": {
                String val = Settings.Secure.getString(mResolver, LoxyKeys.ACCENT_COLOR);
                if (val == null || val.isEmpty() || "auto".equals(val)) {
                    if (V_ACCENT.equals(key)) return "auto";
                    String pal = overlayJson().optString("android.theme.customization.system_palette", "");
                    if (!pal.isEmpty()) return pal.startsWith("#") ? pal : "#" + pal;
                    return defValue;
                }
                if (val.startsWith("#")) return val;
                try {
                    int c = Integer.parseInt(val);
                    return String.format("#%06X", c & 0xFFFFFF);
                } catch (NumberFormatException e) {
                    return val;
                }
            }
            case V_CLOCK_FACE:
                return getClockFace(defValue);
            default: {
                String v = Settings.Secure.getString(mResolver, key);
                return v == null ? defValue : v;
            }
        }
    }

    // ---------------------------------------------------------------- helpers
    private void changed(String key) {
        if (mListener != null) mListener.onLoxyValueChanged(key);
    }

    static int parseColor(String value) {
        if (value == null || value.isEmpty() || "auto".equals(value)) return 0;
        try {
            return Color.parseColor(value.startsWith("#") ? value : "#" + value) | 0xFF000000;
        } catch (IllegalArgumentException e) {
            return 0;
        }
    }

    private JSONObject overlayJson() {
        String raw = Settings.Secure.getString(mResolver,
                Settings.Secure.THEME_CUSTOMIZATION_OVERLAY_PACKAGES);
        try {
            return (raw == null || raw.isEmpty()) ? new JSONObject() : new JSONObject(raw);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    private void putOverlayCategory(String category, String pkg) {
        try {
            JSONObject json = overlayJson();
            if (pkg == null || pkg.isEmpty() || "default".equals(pkg)) {
                json.remove(category);
            } else {
                json.put(category, pkg);
            }
            // ThemeOverlayController only re-applies when the timestamp changes.
            json.put("_applied_timestamp", System.currentTimeMillis());
            Settings.Secure.putString(mResolver,
                    Settings.Secure.THEME_CUSTOMIZATION_OVERLAY_PACKAGES, json.toString());
            applyOverlayDirect(category, pkg);
        } catch (JSONException e) {
            Log.w(TAG, "overlay json", e);
        }
    }


    private static void applyOverlayDirect(String category, String pkg) {
        try {
            android.content.om.IOverlayManager om = android.content.om.IOverlayManager.Stub
                    .asInterface(android.os.ServiceManager.getService(
                            android.content.Context.OVERLAY_SERVICE));
            if (om == null) return;
            if (pkg != null && !pkg.isEmpty() && !"default".equals(pkg)) {
                om.setEnabledExclusiveInCategory(pkg, android.os.UserHandle.USER_SYSTEM);
            } else {
                java.util.List<android.content.om.OverlayInfo> list =
                        om.getOverlayInfosForTarget("android", android.os.UserHandle.USER_SYSTEM);
                if (list != null) {
                    for (android.content.om.OverlayInfo info : list) {
                        if (category.equals(info.category) && info.isEnabled()) {
                            om.setEnabled(info.packageName, false,
                                    android.os.UserHandle.USER_SYSTEM);
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "applyOverlayDirect failed", e);
        }
    }

    private String getOverlayCategory(String category, String defValue) {
        return overlayJson().optString(category, defValue);
    }

    private void putClockFace(String clockId) {
        Settings.Secure.putString(mResolver, LoxyKeys.CLOCK_STYLE, clockId);
        try {
            JSONObject json = new JSONObject();
            json.put("clockId", clockId);
            json.put("_applied_timestamp", System.currentTimeMillis());
            Settings.Secure.putString(mResolver, CLOCK_FACE_KEY, json.toString());
        } catch (JSONException e) {
            Log.w(TAG, "clock json", e);
        }
    }

    /** The clock SystemUI really shows (lock_screen_custom_clock_face, as ClockRegistry reads it). */
    private String getClockFace(String defValue) {
        String json = Settings.Secure.getString(mResolver, CLOCK_FACE_KEY);
        if (json == null || json.isEmpty()) {
            // No choice stored: ClockRegistry shows the AOSP clock.
            return "DEFAULT";
        }
        try {
            String id = new JSONObject(json).optString("clockId", "");
            return id.isEmpty() ? "DEFAULT" : id;
        } catch (JSONException e) {
            return "DEFAULT";
        }
    }

    // ---------------------------------------------------------------- edge gestures
    /** The loxy_edge_gestures JSON ({slot: action}); a missing slot means off. */
    public static JSONObject edgeGestures(ContentResolver cr) {
        String raw = Settings.Secure.getString(cr, LoxyKeys.EDGE_GESTURES);
        try {
            return (raw == null || raw.isEmpty()) ? new JSONObject() : new JSONObject(raw);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    private void putEdgeGesture(String slot, String action) {
        JSONObject json = edgeGestures(mResolver);
        try {
            if (action == null || action.isEmpty() || EDGE_NONE.equals(action)) {
                json.remove(slot);
            } else {
                json.put(slot, action);
            }
        } catch (JSONException e) {
            Log.w(TAG, "edge gestures json", e);
            return;
        }
        // Empty object = every edge off; LoxyServices treats a missing value the same way.
        Settings.Secure.putString(mResolver, LoxyKeys.EDGE_GESTURES,
                json.length() == 0 ? null : json.toString());
    }

    // ---------------------------------------------------------------- back tap (item 53)
    /** A JSON object setting ({slot: action}); empty when unset or broken. */
    public static JSONObject jsonSetting(ContentResolver cr, String key) {
        String raw = Settings.Secure.getString(cr, key);
        try {
            return (raw == null || raw.isEmpty()) ? new JSONObject() : new JSONObject(raw);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    private void putBackTap(String slot, String action) {
        JSONObject json = jsonSetting(mResolver, LoxyKeys.BACK_TAP);
        try {
            if (action == null || action.isEmpty() || EDGE_NONE.equals(action)) {
                json.remove(slot);
            } else {
                json.put(slot, action);
            }
        } catch (JSONException e) {
            Log.w(TAG, "back tap json", e);
            return;
        }
        // No action left = LoxyServices stops listening to the sensors (no battery cost).
        Settings.Secure.putString(mResolver, LoxyKeys.BACK_TAP, json.length() == 0 ? null : json.toString());
    }
}
