/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.settings.SettingsEnums;
import android.content.ContentResolver;
import android.content.Context;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Log;
import android.view.ContextThemeWrapper;

import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceScreen;

import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;
import com.android.settingslib.widget.SettingsThemeHelper;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;

/**
 * RegiStar "Ayarlar düzeni" editor: hide entries of the Settings homepage and change their
 * order inside each group. Reads the homepage's own XML for keys, titles and icons, writes
 * loxy_settings_layout (see {@link LoxySettingsLayout}); TopLevelSettings applies it.
 */
public class LoxySettingsLayoutFragment extends SettingsPreferenceFragment {
    private static final String TAG = "LoxySettingsLayout";

    /** One homepage group: its title and entries in the current order. */
    private static final class Group {
        CharSequence title;
        final List<Preference> items = new ArrayList<>();
    }

    private final List<Group> mGroups = new ArrayList<>();

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.PAGE_UNKNOWN;
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        Context ctx = getPrefContext();
        PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(ctx);
        setPreferenceScreen(screen);
        loadHomepage(ctx);
        rebuild();
    }

    /** Inflates the homepage XML (no controllers) to learn its groups and entries. */
    private void loadHomepage(Context ctx) {
        mGroups.clear();
        int res = SettingsThemeHelper.isExpressiveTheme(ctx)
                ? R.xml.top_level_settings_expressive : R.xml.top_level_settings;
        PreferenceScreen home;
        try {
            home = getPreferenceManager().inflateFromResource(ctx, res, null);
        } catch (RuntimeException e) {
            Log.w(TAG, "homepage xml", e);
            return;
        }
        LoxySettingsLayout.Layout layout = LoxySettingsLayout.read(ctx.getContentResolver());
        for (int i = 0; i < home.getPreferenceCount(); i++) {
            Preference p = home.getPreference(i);
            if (!(p instanceof PreferenceGroup)) continue;
            PreferenceGroup g = (PreferenceGroup) p;
            Group group = new Group();
            group.title = g.getTitle();
            List<Preference> children = new ArrayList<>();
            for (int j = 0; j < g.getPreferenceCount(); j++) {
                Preference c = g.getPreference(j);
                if (TextUtils.isEmpty(c.getKey())) continue;
                children.add(c);
            }
            // Stored order first (in that order), then the rest in XML order.
            for (String k : layout.order) {
                for (Preference c : children) {
                    if (k.equals(c.getKey()) && !group.items.contains(c)) group.items.add(c);
                }
            }
            children.sort((a, b) -> Integer.compare(a.getOrder(), b.getOrder()));
            for (Preference c : children) {
                if (!group.items.contains(c)) group.items.add(c);
            }
            if (!group.items.isEmpty()) mGroups.add(group);
        }
    }

    private void rebuild() {
        Context ctx = getPrefContext();
        PreferenceScreen screen = getPreferenceScreen();
        screen.removeAll();
        LoxySettingsLayout.Layout layout = LoxySettingsLayout.read(ctx.getContentResolver());
        Preference hint = new Preference(ctx);
        hint.setSelectable(false);
        hint.setSummary(R.string.loxy_gl_layout_hint);
        screen.addPreference(hint);
        int n = 0;
        for (Group g : mGroups) {
            PreferenceCategory cat = new PreferenceCategory(ctx);
            cat.setTitle(TextUtils.isEmpty(g.title) ? null : g.title);
            cat.setKey("loxy_layout_group_" + n++);
            screen.addPreference(cat);
            for (int i = 0; i < g.items.size(); i++) {
                Preference src = g.items.get(i);
                final String key = src.getKey();
                final Group group = g;
                final int index = i;
                Preference p = new Preference(ctx);
                p.setKey("loxy_layout_" + key);
                p.setTitle(TextUtils.isEmpty(src.getTitle()) ? key : src.getTitle());
                if (src.getIcon() != null) p.setIcon(src.getIcon());
                boolean hidden = layout.hidden.contains(key);
                p.setSummary(LoxySettingsLayout.KEY_LOXY.equals(key)
                        ? R.string.loxy_gl_layout_always
                        : hidden ? R.string.loxy_gl_layout_hidden : R.string.loxy_gl_layout_shown);
                p.setOnPreferenceClickListener(x -> {
                    actions(group, index, key);
                    return true;
                });
                cat.addPreference(p);
            }
        }
        PreferenceCategory reset = new PreferenceCategory(ctx);
        reset.setKey("loxy_layout_reset_cat");
        screen.addPreference(reset);
        Preference r = new Preference(ctx);
        r.setKey("loxy_layout_reset");
        r.setTitle(R.string.loxy_gl_layout_reset);
        r.setSummary(R.string.loxy_gl_layout_reset_summary);
        r.setOnPreferenceClickListener(x -> {
            LoxySettingsLayout.write(ctx.getContentResolver(), new LoxySettingsLayout.Layout());
            loadHomepage(ctx);
            rebuild();
            return true;
        });
        reset.addPreference(r);
    }

    /** Show / hide and move one entry (AOSP-style list dialog, Material 3 builder). */
    private void actions(Group g, int index, String key) {
        Context ctx = getPrefContext();
        ContentResolver cr = ctx.getContentResolver();
        LoxySettingsLayout.Layout layout = LoxySettingsLayout.read(cr);
        boolean hidden = layout.hidden.contains(key);
        List<Integer> ids = new ArrayList<>();
        List<CharSequence> labels = new ArrayList<>();
        if (!LoxySettingsLayout.KEY_LOXY.equals(key)) {
            ids.add(0);
            labels.add(getString(hidden ? R.string.loxy_gl_layout_show
                    : R.string.loxy_gl_layout_hide));
        }
        if (index > 0) {
            ids.add(1);
            labels.add(getString(R.string.loxy_gl_layout_up));
            ids.add(3);
            labels.add(getString(R.string.loxy_gl_layout_top));
        }
        if (index < g.items.size() - 1) {
            ids.add(2);
            labels.add(getString(R.string.loxy_gl_layout_down));
        }
        if (ids.isEmpty()) return;
        Context m3 = new ContextThemeWrapper(ctx,
                com.google.android.material.R.style.Theme_Material3_DynamicColors_DayNight);
        Preference src = g.items.get(index);
        new MaterialAlertDialogBuilder(m3)
                .setTitle(TextUtils.isEmpty(src.getTitle()) ? key : src.getTitle())
                .setItems(labels.toArray(new CharSequence[0]), (d, which) -> {
                    int id = ids.get(which);
                    if (id == 0) {
                        if (hidden) layout.hidden.remove(key); else layout.hidden.add(key);
                    } else {
                        Preference item = g.items.remove(index);
                        int to = id == 1 ? index - 1 : id == 2 ? index + 1 : 0;
                        g.items.add(Math.max(0, Math.min(g.items.size(), to)), item);
                        layout.order.clear();
                        for (Group gg : mGroups) {
                            for (Preference p : gg.items) layout.order.add(p.getKey());
                        }
                    }
                    LoxySettingsLayout.write(cr, layout);
                    rebuild();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
