/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.settings.SettingsEnums;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.provider.Settings;

import androidx.preference.PreferenceScreen;
import com.android.settingslib.widget.SelectorWithWidgetPreference;

import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;
import com.loxy.common.LoxyKeys;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Icon pack picker. Lists packages exposing the common launcher theme intents
 * (ADW / Nova / Lawnchair / Apex appfilter.xml packs). Launcher3 applies it. Lawnicons
 * (app.lawnchair.lawnicons, Apache-2.0) ships with Loxy and is listed right after the
 * built-in Loxy system icons.
 */
public class LoxyIconPackFragment extends SettingsPreferenceFragment {
    static final String LAWNICONS = "app.lawnchair.lawnicons";
    private static final String[] PACK_ACTIONS = {
        "org.adw.launcher.THEMES", "com.novalauncher.THEME", "com.anddoes.launcher.THEME",
        "app.lawnchair.icons.THEMED_ICON", "com.gau.go.launcherex.theme",
    };

    private final List<SelectorWithWidgetPreference> mItems = new ArrayList<>();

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
        preview.setPage(LoxyScenes.PAGE_ICONS);
        screen.addPreference(preview);
        ContentResolver cr = ctx.getContentResolver();
        String current = LoxyKeys.getString(cr, LoxyKeys.ICON_PACK, "");
        PackageManager pm = ctx.getPackageManager();
        Map<String, CharSequence> packs = new LinkedHashMap<>();
        Map<String, Drawable> icons = new LinkedHashMap<>();
        packs.put("", getString(R.string.loxy_icon_pack_none));
        // Built-in Loxy line icons for the core apps (Launcher3 LoxySystemIcons).
        packs.put("loxy", getString(R.string.loxy_icon_pack_loxy));
        // The bundled pack first among the real ones (only when it is really installed).
        try {
            packs.put(LAWNICONS, pm.getApplicationInfo(LAWNICONS, 0).loadLabel(pm));
            icons.put(LAWNICONS, pm.getApplicationIcon(LAWNICONS));
        } catch (PackageManager.NameNotFoundException e) {
            // not in this build
        }
        for (String action : PACK_ACTIONS) {
            for (ResolveInfo ri : pm.queryIntentActivities(new Intent(action), 0)) {
                String pkg = ri.activityInfo.packageName;
                if (packs.putIfAbsent(pkg, ri.loadLabel(pm)) == null) {
                    icons.put(pkg, ri.loadIcon(pm));
                }
            }
        }
        for (Map.Entry<String, CharSequence> e : packs.entrySet()) {
            SelectorWithWidgetPreference p = new SelectorWithWidgetPreference(ctx);
            p.setPersistent(false);
            p.setKey("pack_" + e.getKey());
            p.setTitle(e.getValue());
            Drawable icon = icons.get(e.getKey());
            if (icon != null) p.setIcon(icon);
            if (LAWNICONS.equals(e.getKey())) {
                p.setSummary(R.string.loxy_gl_pack_bundled);
            } else if (icon != null) {
                p.setSummary(R.string.loxy_gl_pack_installed);
            }
            p.setChecked(e.getKey().equals(current));
            p.setOnClickListener(pref -> {
                Settings.Secure.putString(cr, LoxyKeys.ICON_PACK, e.getKey());
                for (SelectorWithWidgetPreference other : mItems) other.setChecked(other == pref);
                preview.refresh();
            });
            mItems.add(p);
            screen.addPreference(p);
        }
    }
}
