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

    public LoxySecureDataStore(ContentResolver resolver) {
        mResolver = resolver;
    }

    public void setListener(Listener l) {
        mListener = l;
    }

    // ---------------------------------------------------------------- writes
    @Override
    public void putBoolean(String key, boolean value) {
        Settings.Secure.putInt(mResolver, key, value ? 1 : 0);
        changed(key);
    }

    @Override
    public void putInt(String key, int value) {
        Settings.Secure.putInt(mResolver, key, value);
        changed(key);
    }

    @Override
    public void putString(String key, String value) {
        switch (key) {
            case V_FONT:
                putOverlayCategory(CAT_FONT, value);
                break;
            case V_SHAPE:
                putOverlayCategory(CAT_SHAPE, value);
                break;
            case V_ACCENT:
                Settings.Secure.putInt(mResolver, LoxyKeys.ACCENT_COLOR, parseColor(value));
                break;
            case V_CLOCK_FACE:
                putClockFace(value);
                break;
            default:
                Settings.Secure.putString(mResolver, key, value);
        }
        changed(key);
    }

    // ---------------------------------------------------------------- reads
    @Override
    public boolean getBoolean(String key, boolean defValue) {
        return Settings.Secure.getInt(mResolver, key, defValue ? 1 : 0) != 0;
    }

    @Override
    public int getInt(String key, int defValue) {
        return Settings.Secure.getInt(mResolver, key, defValue);
    }

    @Override
    public String getString(String key, String defValue) {
        switch (key) {
            case V_FONT:
                return getOverlayCategory(CAT_FONT, defValue);
            case V_SHAPE:
                return getOverlayCategory(CAT_SHAPE, defValue);
            case V_ACCENT: {
                int c = Settings.Secure.getInt(mResolver, LoxyKeys.ACCENT_COLOR, 0);
                return c == 0 ? defValue : String.format("#%06X", c & 0xFFFFFF);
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
        } catch (JSONException e) {
            Log.w(TAG, "overlay json", e);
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
