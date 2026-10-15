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
import android.text.TextUtils;

import androidx.preference.PreferenceScreen;
import androidx.preference.SwitchPreferenceCompat;

import com.android.settings.SettingsPreferenceFragment;
import com.loxy.common.LoxyKeys;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Hide apps from the app drawer (Launcher3 reads loxy_hidden_apps). */
public class LoxyHiddenAppsFragment extends SettingsPreferenceFragment {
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
        Set<String> hidden = read(cr);
        PackageManager pm = ctx.getPackageManager();
        List<ResolveInfo> apps = pm.queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
        Collator c = Collator.getInstance();
        apps.sort((a, b) -> c.compare(String.valueOf(a.loadLabel(pm)), String.valueOf(b.loadLabel(pm))));
        Set<String> seen = new LinkedHashSet<>();
        for (ResolveInfo ri : apps) {
            String pkg = ri.activityInfo.packageName;
            if (!seen.add(pkg) || pkg.equals(ctx.getPackageName())) continue;
            SwitchPreferenceCompat p = new SwitchPreferenceCompat(ctx);
            p.setPersistent(false);
            p.setKey("hide_" + pkg);
            p.setTitle(ri.loadLabel(pm));
            p.setIcon(ri.loadIcon(pm));
            p.setChecked(hidden.contains(pkg));
            p.setOnPreferenceChangeListener((pref, value) -> {
                Set<String> now = read(cr);
                if ((Boolean) value) now.add(pkg); else now.remove(pkg);
                Settings.Secure.putString(cr, LoxyKeys.HIDDEN_APPS, TextUtils.join(",", now));
                return true;
            });
            screen.addPreference(p);
        }
    }

    private static Set<String> read(ContentResolver cr) {
        String raw = LoxyKeys.getString(cr, LoxyKeys.HIDDEN_APPS, "");
        Set<String> out = new LinkedHashSet<>();
        if (!raw.isEmpty()) out.addAll(Arrays.asList(raw.split(",")));
        out.remove("");
        return out;
    }
}
