/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.settings.SettingsEnums;
import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;
import com.android.settings.loxy.ltd.LoxyCardDrawable;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyKeys;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * Theme Park "Temalarım": saves the current look (every stored loxy_* look key plus the
 * system theme overlay JSON, i.e. font, icon shape, accent palette) under a name in
 * loxy_saved_themes = [{"name": "...", "keys": {"loxy_x": "value", ...}}], and applies or
 * deletes saved themes. Behaviour and data keys (filters, layout, gestures, log, per-app
 * choices, runtime flags) are not part of a theme.
 */
public class LoxySavedThemesFragment extends SettingsPreferenceFragment {
    private static final String TAG = "LoxySavedThemes";
    private static final int MAX_THEMES = 20;
    private static final int MAX_NAME = 40;
    /** The overlay JSON is stored inside "keys" under its own Settings name. */
    static final String OVERLAY = Settings.Secure.THEME_CUSTOMIZATION_OVERLAY_PACKAGES;

    /** loxy_* keys that are data, behaviour or runtime state, not a look. */
    private static final Set<String> NOT_LOOK = new HashSet<>();
    static {
        String[] keys = {
            LoxyKeys.SAVED_THEMES, LoxyKeys.FIRST_BOOT_DONE, LoxyKeys.SOLAR_LEVEL,
            LoxyKeys.EXTRA_DARK_ACTIVE, LoxyKeys.SOLAR_MANUAL_LOCATION, LoxyKeys.QUALITY_TIER,
            LoxyKeys.ISLAND_VISIBLE, LoxyKeys.ROOT_ENABLED, LoxyKeys.ROOT_AUTOGRANT,
            LoxyKeys.APPLY_MODE, LoxyKeys.HIDDEN_APPS, LoxyKeys.HOME_LOCK, LoxyKeys.LOCK_APP_1,
            LoxyKeys.LOCK_APP_2, LoxyKeys.NOTIF_FILTERS, LoxyKeys.ACTIVITY_LOG,
            LoxyKeys.EDGE_GESTURES, LoxyKeys.SETTINGS_LAYOUT, LoxyKeys.ISLAND_APPS,
            LoxyKeys.BOOT_FLOW, LoxyKeys.BOOTANIM_CHOICE, LoxyKeys.RESOLUTION,
            // Display density / resolution are device setup, not a theme.
            LoxyKeys.UI_SCALE,
        };
        for (String k : keys) NOT_LOOK.add(k);
    }

    private PreferenceCategory mList;

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.PAGE_UNKNOWN;
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        Context ctx = getPrefContext();
        PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(ctx);
        setPreferenceScreen(screen);
        LoxyPreviewPreference preview = new LoxyPreviewPreference(ctx, null);
        preview.setKey("loxy_preview");
        preview.setPage("loxy_cat_look");
        screen.addPreference(preview);

        Preference save = new Preference(ctx);
        save.setKey("loxy_theme_save");
        save.setTitle(R.string.loxy_gl_theme_save);
        save.setSummary(R.string.loxy_gl_theme_save_summary);
        save.setIcon(R.drawable.ic_add_24dp);
        save.setOnPreferenceClickListener(p -> {
            askName();
            return true;
        });
        screen.addPreference(save);

        mList = new PreferenceCategory(ctx);
        mList.setTitle(R.string.loxy_gl_theme_group);
        screen.addPreference(mList);
        rebuild();
    }

    private void rebuild() {
        Context ctx = getPrefContext();
        mList.removeAll();
        JSONArray themes = read(ctx.getContentResolver());
        if (themes.length() == 0) {
            Preference empty = new Preference(ctx);
            empty.setSelectable(false);
            empty.setTitle(R.string.loxy_gl_theme_empty);
            empty.setSummary(R.string.loxy_gl_theme_empty_summary);
            mList.addPreference(empty);
            return;
        }
        for (int i = 0; i < themes.length(); i++) {
            JSONObject t = themes.optJSONObject(i);
            if (t == null) continue;
            final int index = i;
            final String name = t.optString("name");
            JSONObject keys = t.optJSONObject("keys");
            Preference p = new Preference(ctx);
            p.setKey("loxy_theme_" + i);
            p.setTitle(name);
            p.setSummary(getString(R.string.loxy_gl_theme_count,
                    keys != null ? keys.length() : 0));
            p.setOnPreferenceClickListener(x -> {
                themeActions(index, name);
                return true;
            });
            mList.addPreference(p);
        }
    }

    private void askName() {
        Context m3 = m3();
        TextInputLayout layout = new TextInputLayout(m3);
        layout.setHint(m3.getString(R.string.loxy_gl_theme_name));
        TextInputEditText name = new TextInputEditText(layout.getContext());
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        name.setSingleLine(true);
        layout.addView(name);
        FrameLayout box = new FrameLayout(m3);
        int pad = LoxyDesign.dpi(m3, 24);
        box.setPadding(pad, LoxyDesign.dpi(m3, 8), pad, 0);
        box.addView(layout, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(m3)
                .setTitle(R.string.loxy_gl_theme_save)
                .setView(box)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.loxy_gl_save, null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(
                android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
                    String n = name.getText() != null ? name.getText().toString().trim() : "";
                    if (n.isEmpty()) {
                        layout.setError(m3.getString(R.string.loxy_gl_theme_name_error));
                        return;
                    }
                    if (n.length() > MAX_NAME) n = n.substring(0, MAX_NAME);
                    if (saveCurrent(getPrefContext().getContentResolver(), n)) {
                        Toast.makeText(getPrefContext(), R.string.loxy_gl_theme_saved,
                                Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(getPrefContext(), R.string.loxy_gl_theme_full,
                                Toast.LENGTH_SHORT).show();
                    }
                    rebuild();
                    dialog.dismiss();
                }));
        dialog.show();
    }

    private void themeActions(int index, String name) {
        CharSequence[] items = {getString(R.string.loxy_gl_theme_apply),
                getString(R.string.loxy_gl_theme_overwrite), getString(R.string.loxy_gl_delete)};
        new MaterialAlertDialogBuilder(m3())
                .setTitle(name)
                .setItems(items, (d, which) -> {
                    ContentResolver cr = getPrefContext().getContentResolver();
                    if (which == 0) {
                        apply(cr, index);
                        LoxyCardDrawable.resetColorCache();
                        Toast.makeText(getPrefContext(), R.string.loxy_preset_applied,
                                Toast.LENGTH_SHORT).show();
                        // Component variants and colours are activity theme overlays.
                        if (getActivity() != null) getActivity().recreate();
                    } else if (which == 1) {
                        overwrite(cr, index);
                        rebuild();
                    } else {
                        delete(cr, index);
                        rebuild();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private Context m3() {
        return new ContextThemeWrapper(getPrefContext(),
                com.google.android.material.R.style.Theme_Material3_DynamicColors_DayNight);
    }

    // ------------------------------------------------------------------ data
    static JSONArray read(ContentResolver cr) {
        String raw = Settings.Secure.getString(cr, LoxyKeys.SAVED_THEMES);
        try {
            return TextUtils.isEmpty(raw) ? new JSONArray() : new JSONArray(raw);
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    private static void write(ContentResolver cr, JSONArray arr) {
        Settings.Secure.putString(cr, LoxyKeys.SAVED_THEMES,
                arr.length() == 0 ? null : arr.toString());
    }

    /** Every stored look key (Settings.Secure, name starts with "loxy_") and its value. */
    static Map<String, String> currentLook(ContentResolver cr) {
        Map<String, String> out = new HashMap<>();
        try (Cursor c = cr.query(Settings.Secure.CONTENT_URI,
                new String[] {Settings.NameValueTable.NAME, Settings.NameValueTable.VALUE},
                null, null, null)) {
            if (c != null) {
                while (c.moveToNext()) {
                    String k = c.getString(0);
                    String v = c.getString(1);
                    if (k == null || !k.startsWith("loxy_") || v == null) continue;
                    if (NOT_LOOK.contains(k)) continue;
                    out.put(k, v);
                }
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "read secure settings", e);
        }
        String overlay = Settings.Secure.getString(cr, OVERLAY);
        if (!TextUtils.isEmpty(overlay)) out.put(OVERLAY, overlay);
        return out;
    }

    private static JSONObject toJson(Map<String, String> look) {
        JSONObject keys = new JSONObject();
        for (Map.Entry<String, String> e : look.entrySet()) {
            try {
                keys.put(e.getKey(), e.getValue());
            } catch (JSONException ignored) {
                // a null key cannot happen here
            }
        }
        return keys;
    }

    static boolean saveCurrent(ContentResolver cr, String name) {
        JSONArray arr = read(cr);
        // Same name: replace it.
        for (int i = 0; i < arr.length(); i++) {
            JSONObject t = arr.optJSONObject(i);
            if (t != null && name.equals(t.optString("name"))) {
                try {
                    t.put("keys", toJson(currentLook(cr)));
                } catch (JSONException e) {
                    return false;
                }
                write(cr, arr);
                return true;
            }
        }
        if (arr.length() >= MAX_THEMES) return false;
        try {
            arr.put(new JSONObject().put("name", name).put("keys", toJson(currentLook(cr))));
        } catch (JSONException e) {
            return false;
        }
        write(cr, arr);
        return true;
    }

    private static void overwrite(ContentResolver cr, int index) {
        JSONArray arr = read(cr);
        JSONObject t = arr.optJSONObject(index);
        if (t == null) return;
        try {
            t.put("keys", toJson(currentLook(cr)));
        } catch (JSONException e) {
            return;
        }
        write(cr, arr);
    }

    private static void delete(ContentResolver cr, int index) {
        JSONArray arr = read(cr);
        if (index < 0 || index >= arr.length()) return;
        arr.remove(index);
        write(cr, arr);
    }

    /**
     * Writes the theme's keys and clears look keys the theme did not have (they were at their
     * defaults when it was saved). The overlay JSON gets a fresh timestamp so SystemUI's
     * ThemeOverlayController re-applies font, shape and palette.
     */
    static void apply(ContentResolver cr, int index) {
        JSONObject t = read(cr).optJSONObject(index);
        if (t == null) return;
        JSONObject keys = t.optJSONObject("keys");
        if (keys == null) return;
        for (String k : currentLook(cr).keySet()) {
            if (!keys.has(k) && !OVERLAY.equals(k)) Settings.Secure.putString(cr, k, null);
        }
        Iterator<String> it = keys.keys();
        while (it.hasNext()) {
            String k = it.next();
            if (OVERLAY.equals(k)) continue;
            if (!k.startsWith("loxy_") || NOT_LOOK.contains(k)) continue;
            Settings.Secure.putString(cr, k, keys.optString(k));
        }
        String overlay = keys.optString(OVERLAY, "");
        try {
            JSONObject o = TextUtils.isEmpty(overlay) ? new JSONObject() : new JSONObject(overlay);
            o.put("_applied_timestamp", System.currentTimeMillis());
            Settings.Secure.putString(cr, OVERLAY, o.toString());
        } catch (JSONException e) {
            Log.w(TAG, "overlay json", e);
        }
    }
}
