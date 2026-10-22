/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.AlertDialog;
import android.app.settings.SettingsEnums;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.provider.Settings;

import androidx.preference.Preference;
import androidx.preference.PreferenceScreen;

import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;
import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxySquircleDrawable;

import org.json.JSONException;
import org.json.JSONObject;

import java.text.Collator;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Per-app notification style: accent colour, edge-lighting colour and arrival
 * animation ("anim": a loxy_notif_anim value; empty follows the global choice), stored
 * in loxy_app_styles JSON (read by SystemUI LoxyAppStyles / LoxyNotchDetach).
 * Per-app sound/vibration uses the app's own notification channel settings.
 */
public class LoxyAppStylesFragment extends SettingsPreferenceFragment {
    static final int[] COLORS = {
        0, 0xFF38BDF8, 0xFF2563EB, 0xFF8B5CF6, 0xFFEC4899, 0xFFEF4444,
        0xFFF97316, 0xFFFACC15, 0xFF10B981, 0xFF22C55E, 0xFF14B8A6, 0xFFFFFFFF
    };

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.PAGE_UNKNOWN;
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        Context ctx = getPrefContext();
        PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(ctx);
        setPreferenceScreen(screen);
        PackageManager pm = ctx.getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps = pm.queryIntentActivities(launcher, 0);
        Set<String> seen = new HashSet<>();
        List<ApplicationInfo> list = new ArrayList<>();
        for (ResolveInfo ri : apps) {
            if (seen.add(ri.activityInfo.packageName)) list.add(ri.activityInfo.applicationInfo);
        }
        Collator collator = Collator.getInstance();
        list.sort((a, b) -> collator.compare(String.valueOf(a.loadLabel(pm)),
                String.valueOf(b.loadLabel(pm))));
        JSONObject styles = load(ctx.getContentResolver());
        for (ApplicationInfo ai : list) {
            Preference p = new Preference(ctx);
            p.setKey("app_" + ai.packageName);
            p.setTitle(ai.loadLabel(pm));
            p.setIcon(ai.loadIcon(pm));
            p.setSummary(summary(styles.optJSONObject(ai.packageName)));
            p.setOnPreferenceClickListener(pref -> {
                showEditor(ai.packageName, String.valueOf(pref.getTitle()), pref);
                return true;
            });
            screen.addPreference(p);
        }
    }

    private String summary(JSONObject s) {
        if (s == null) return getString(R.string.loxy_app_style_default);
        StringBuilder sb = new StringBuilder();
        if (s.optInt("color", 0) != 0) sb.append(getString(R.string.loxy_app_style_has_color));
        if (s.optInt("edge", 0) != 0) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(getString(R.string.loxy_app_style_has_edge));
        }
        if (!s.optString("anim", "").isEmpty()) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(getString(R.string.loxy_app_style_has_anim));
        }
        return sb.length() == 0 ? getString(R.string.loxy_app_style_default) : sb.toString();
    }

    private void showEditor(String pkg, String label, Preference pref) {
        final Context ctx = getContext();
        final String[] items = {
            getString(R.string.loxy_app_style_color),
            getString(R.string.loxy_app_style_edge),
            getString(R.string.loxy_app_style_anim),
            getString(R.string.loxy_app_style_sound),
            getString(R.string.loxy_app_style_reset),
        };
        new AlertDialog.Builder(ctx)
                .setTitle(label)
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0: pickColor(pkg, "color", pref); break;
                        case 1: pickColor(pkg, "edge", pref); break;
                        case 2: pickAnim(pkg, pref); break;
                        case 3:
                            startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, pkg));
                            break;
                        default: update(pkg, null, null, pref); break;
                    }
                })
                .show();
    }

    /** Arrival animation for this app; the first choice follows the global setting. */
    private void pickAnim(String pkg, Preference pref) {
        String[] names = getResources().getStringArray(R.array.loxy_notif_anim_entries);
        String[] values = getResources().getStringArray(R.array.loxy_notif_anim_values);
        String[] items = new String[names.length + 1];
        items[0] = getString(R.string.loxy_app_style_anim_global);
        System.arraycopy(names, 0, items, 1, names.length);
        new AlertDialog.Builder(getContext())
                .setTitle(R.string.loxy_app_style_anim)
                .setItems(items, (d, which) ->
                        update(pkg, "anim", which == 0 ? "" : values[which - 1], pref))
                .show();
    }

    private void pickColor(String pkg, String field, Preference pref) {
        Context ctx = getContext();
        String[] names = getResources().getStringArray(R.array.loxy_app_color_names);
        new AlertDialog.Builder(ctx)
                .setTitle(field.equals("edge") ? R.string.loxy_app_style_edge
                        : R.string.loxy_app_style_color)
                .setAdapter(new android.widget.ArrayAdapter<String>(ctx,
                        android.R.layout.simple_list_item_1, names) {
                    @Override
                    public android.view.View getView(int pos, android.view.View cv,
                            android.view.ViewGroup parent) {
                        android.widget.TextView tv =
                                (android.widget.TextView) super.getView(pos, cv, parent);
                        int c = COLORS[Math.min(pos, COLORS.length - 1)];
                        int size = Math.round(20 * getResources().getDisplayMetrics().density);
                        LoxySquircleDrawable dot = new LoxySquircleDrawable(
                                c == 0 ? 0x33888888 : c, size / 2f);
                        dot.setBounds(0, 0, size, size);
                        tv.setCompoundDrawablesRelative(dot, null, null, null);
                        tv.setCompoundDrawablePadding(size / 2);
                        return tv;
                    }
                }, (d, which) -> update(pkg, field, COLORS[Math.min(which, COLORS.length - 1)], pref))
                .show();
    }

    /** field == null clears the whole entry. */
    private void update(String pkg, String field, Object value, Preference pref) {
        ContentResolver cr = getContext().getContentResolver();
        JSONObject all = load(cr);
        try {
            if (field == null) {
                all.remove(pkg);
            } else {
                JSONObject s = all.optJSONObject(pkg);
                if (s == null) s = new JSONObject();
                if (value instanceof Integer && (Integer) value == 0
                        || value instanceof String && ((String) value).isEmpty()) {
                    s.remove(field);
                } else {
                    s.put(field, value);
                }
                if (s.length() == 0) all.remove(pkg); else all.put(pkg, s);
            }
            Settings.Secure.putString(cr, LoxyKeys.APP_STYLES, all.toString());
        } catch (JSONException ignored) {
            // keep previous value
        }
        pref.setSummary(summary(all.optJSONObject(pkg)));
    }

    static JSONObject load(ContentResolver cr) {
        String raw = Settings.Secure.getString(cr, LoxyKeys.APP_STYLES);
        try {
            return raw == null || raw.isEmpty() ? new JSONObject() : new JSONObject(raw);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }
}
