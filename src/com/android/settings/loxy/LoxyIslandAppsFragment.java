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
import android.util.Log;

import androidx.preference.ListPreference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;
import com.loxy.common.LoxyKeys;

import org.json.JSONException;
import org.json.JSONObject;

import java.text.Collator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * "Canlı kapsül > Uygulamalar" (LOXY_GOODLOCK_SIMGE_ADA_PLANI.md §2.4): every installed
 * launchable app with "adada göster / yalnızca kompakt / gösterme". Writes
 * loxy_island_apps = {"pkg": "show"|"compact"|"hide"}; a missing package means "show", so
 * only non-default choices are stored. SystemUI's capsule reads it.
 */
public class LoxyIslandAppsFragment extends SettingsPreferenceFragment {
    private static final String TAG = "LoxyIslandApps";
    static final String SHOW = "show";

    private LoxyPreviewPreference mPreview;

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.PAGE_UNKNOWN;
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        Context ctx = getPrefContext();
        PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(ctx);
        setPreferenceScreen(screen);
        mPreview = new LoxyPreviewPreference(ctx, null);
        mPreview.setKey("loxy_preview");
        mPreview.setPage(LoxyScenes.PAGE_ISLAND_APPS);
        screen.addPreference(mPreview);

        PreferenceCategory cat = new PreferenceCategory(ctx);
        cat.setTitle(R.string.loxy_gl_island_apps_group);
        screen.addPreference(cat);

        ContentResolver cr = ctx.getContentResolver();
        JSONObject modes = read(cr);
        PackageManager pm = ctx.getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> list = pm.queryIntentActivities(main, 0);
        final Collator col = Collator.getInstance(Locale.getDefault());
        List<Object[]> apps = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        for (ResolveInfo ri : list) {
            if (ri.activityInfo == null || seen.contains(ri.activityInfo.packageName)) continue;
            seen.add(ri.activityInfo.packageName);
            apps.add(new Object[] {ri.loadLabel(pm).toString(), ri});
        }
        apps.sort((a, b) -> col.compare((String) a[0], (String) b[0]));
        String[] entries = getResources().getStringArray(R.array.loxy_gl_island_mode_entries);
        String[] values = getResources().getStringArray(R.array.loxy_gl_island_mode_values);
        for (Object[] o : apps) {
            ResolveInfo ri = (ResolveInfo) o[1];
            final String pkg = ri.activityInfo.packageName;
            ListPreference p = new ListPreference(ctx);
            p.setPersistent(false);
            p.setKey("island_" + pkg);
            p.setTitle((String) o[0]);
            p.setDialogTitle((String) o[0]);
            p.setIcon(ri.loadIcon(pm));
            p.setEntries(entries);
            p.setEntryValues(values);
            p.setValue(modes.optString(pkg, SHOW));
            p.setSummaryProvider(ListPreference.SimpleSummaryProvider.getInstance());
            p.setOnPreferenceChangeListener((pref, value) -> {
                write(cr, pkg, String.valueOf(value));
                if (mPreview != null) mPreview.refresh();
                return true;
            });
            cat.addPreference(p);
        }
    }

    static JSONObject read(ContentResolver cr) {
        String raw = Settings.Secure.getString(cr, LoxyKeys.ISLAND_APPS);
        try {
            return TextUtils.isEmpty(raw) ? new JSONObject() : new JSONObject(raw);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    static void write(ContentResolver cr, String pkg, String mode) {
        JSONObject json = read(cr);
        try {
            if (SHOW.equals(mode)) json.remove(pkg); else json.put(pkg, mode);
        } catch (JSONException e) {
            Log.w(TAG, "island apps json", e);
            return;
        }
        Settings.Secure.putString(cr, LoxyKeys.ISLAND_APPS,
                json.length() == 0 ? null : json.toString());
    }
}
