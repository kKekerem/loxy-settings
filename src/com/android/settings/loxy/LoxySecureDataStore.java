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
 */
public class LoxySecureDataStore extends PreferenceDataStore {
    private static final String TAG = "LoxyDataStore";

    public static final String V_FONT = "loxy_v_font";
    public static final String V_SHAPE = "loxy_v_shape";
    public static final String V_ACCENT = "loxy_v_accent";
    public static final String V_CLOCK_FACE = "loxy_v_clock_face";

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
        return !LoxyKeys.APPLY_MODE.equals(key)
                && "button".equals(LoxyKeys.getString(mResolver, LoxyKeys.APPLY_MODE, "instant"));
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
        if (stages(key)) mStaged.put(key, value); else writeString(key, value);
        changed(key);
    }

    private void writeBoolean(String key, boolean value) {
        Settings.Secure.putInt(mResolver, key, value ? 1 : 0);
    }

    private void writeInt(String key, int value) {
        Settings.Secure.putInt(mResolver, key, value);
    }

    private void writeString(String key, String value) {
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
                // The dimmed wallpaper is drawn by AOSP's AOD pipeline: it needs AOD on.
                if ("dim_wallpaper".equals(value)) {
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
        return Settings.Secure.getInt(mResolver, key, defValue ? 1 : 0) != 0;
    }

    @Override
    public int getInt(String key, int defValue) {
        if (mStaged.get(key) instanceof Integer) return (Integer) mStaged.get(key);
        return Settings.Secure.getInt(mResolver, key, defValue);
    }

    @Override
    public String getString(String key, String defValue) {
        if (mStaged.get(key) instanceof String) return (String) mStaged.get(key);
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

    private String getClockFace(String defValue) {
        String v = Settings.Secure.getString(mResolver, LoxyKeys.CLOCK_STYLE);
        return v == null ? defValue : v;
    }
}
