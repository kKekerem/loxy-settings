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
 * (ADW / Nova / Lawnchair / Apex appfilter.xml packs). Launcher3 applies it.
 */
public class LoxyIconPackFragment extends SettingsPreferenceFragment {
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
        ContentResolver cr = ctx.getContentResolver();
        String current = LoxyKeys.getString(cr, LoxyKeys.ICON_PACK, "");
        PackageManager pm = ctx.getPackageManager();
        Map<String, CharSequence> packs = new LinkedHashMap<>();
        packs.put("", getString(R.string.loxy_icon_pack_none));
        // Built-in Loxy line icons for the core apps (Launcher3 LoxySystemIcons).
        packs.put("loxy", getString(R.string.loxy_icon_pack_loxy));
        for (String action : PACK_ACTIONS) {
            for (ResolveInfo ri : pm.queryIntentActivities(new Intent(action), 0)) {
                packs.putIfAbsent(ri.activityInfo.packageName, ri.loadLabel(pm));
            }
        }
        for (Map.Entry<String, CharSequence> e : packs.entrySet()) {
            SelectorWithWidgetPreference p = new SelectorWithWidgetPreference(ctx);
            p.setPersistent(false);
            p.setKey("pack_" + e.getKey());
            p.setTitle(e.getValue());
            p.setChecked(e.getKey().equals(current));
            p.setOnClickListener(pref -> {
                Settings.Secure.putString(cr, LoxyKeys.ICON_PACK, e.getKey());
                for (SelectorWithWidgetPreference other : mItems) other.setChecked(other == pref);
            });
            mItems.add(p);
            screen.addPreference(p);
        }
    }
}
