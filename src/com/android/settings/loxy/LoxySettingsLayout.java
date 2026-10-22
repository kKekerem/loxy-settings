/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.ContentResolver;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;

import androidx.preference.Preference;
import androidx.preference.PreferenceGroup;

import com.loxy.common.LoxyKeys;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * RegiStar "Ayarlar düzeni": loxy_settings_layout = {"hidden": [keys], "order": [keys]}.
 * Settings applies it itself when it builds the homepage (TopLevelSettings): hidden keys are
 * made invisible; keys in "order" come first inside their own group, in that order.
 */
public final class LoxySettingsLayout {
    private static final String TAG = "LoxySettingsLayout";
    /** Never hidden: the way back to this editor. */
    public static final String KEY_LOXY = "top_level_loxy";
    private static final int ORDER_BASE = -1000;

    private LoxySettingsLayout() {}

    public static final class Layout {
        public final List<String> hidden = new ArrayList<>();
        public final List<String> order = new ArrayList<>();
    }

    public static Layout read(ContentResolver cr) {
        Layout l = new Layout();
        String raw = Settings.Secure.getString(cr, LoxyKeys.SETTINGS_LAYOUT);
        if (TextUtils.isEmpty(raw)) return l;
        try {
            JSONObject o = new JSONObject(raw);
            JSONArray h = o.optJSONArray("hidden");
            JSONArray r = o.optJSONArray("order");
            for (int i = 0; h != null && i < h.length(); i++) l.hidden.add(h.optString(i));
            for (int i = 0; r != null && i < r.length(); i++) l.order.add(r.optString(i));
        } catch (JSONException e) {
            Log.w(TAG, "bad layout json", e);
        }
        l.hidden.remove(KEY_LOXY);
        return l;
    }

    public static void write(ContentResolver cr, Layout l) {
        try {
            JSONObject o = new JSONObject();
            o.put("hidden", new JSONArray(l.hidden));
            o.put("order", new JSONArray(l.order));
            boolean empty = l.hidden.isEmpty() && l.order.isEmpty();
            Settings.Secure.putString(cr, LoxyKeys.SETTINGS_LAYOUT, empty ? null : o.toString());
        } catch (JSONException e) {
            Log.w(TAG, "layout json", e);
        }
    }

    /**
     * Applies the stored layout to the homepage. {@code applied} remembers which keys this
     * call hid, so a key that is shown again becomes visible without re-creating the page.
     */
    public static void apply(PreferenceGroup screen, ContentResolver cr, Set<String> applied) {
        if (screen == null) return;
        Layout l = read(cr);
        Set<String> hide = new HashSet<>(l.hidden);
        if (applied != null) {
            for (String k : new ArrayList<>(applied)) {
                if (hide.contains(k)) continue;
                Preference p = screen.findPreference(k);
                if (p != null) p.setVisible(true);
                applied.remove(k);
            }
        }
        for (String k : hide) {
            Preference p = screen.findPreference(k);
            if (p == null) continue;
            p.setVisible(false);
            if (applied != null) applied.add(k);
        }
        for (int i = 0; i < l.order.size(); i++) {
            Preference p = screen.findPreference(l.order.get(i));
            if (p != null) p.setOrder(ORDER_BASE + i);
        }
    }
}
