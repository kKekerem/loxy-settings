/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.settings.SettingsEnums;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.text.format.DateUtils;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;
import androidx.preference.PreferenceViewHolder;

import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyKeys;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Nice Catch / RegiStar history viewer. Reads the LoxyServices activity log provider
 * (content://com.loxy.services.log/events, permission com.loxy.permission.READ_ACTIVITY_LOG;
 * columns _id, time, type, pkg, title, detail; 7 days, at most 5000 rows), newest first,
 * grouped by day, with Material filter chips for the type and a proper empty state.
 * Argument "loxy_log_type" = "setting" opens it as the settings change history.
 */
public class LoxyActivityLogFragment extends SettingsPreferenceFragment {
    private static final String TAG = "LoxyActivityLog";
    public static final String ARG_TYPE = "loxy_log_type";
    static final Uri EVENTS = Uri.parse("content://com.loxy.services.log/events");
    static final String TYPE_POSTED = "notif_posted";
    static final String TYPE_REMOVED = "notif_removed";
    static final String TYPE_SETTING = "setting";
    /** Filter values of the chips: all, notifications (posted + removed), settings. */
    private static final String FILTER_ALL = "all";
    private static final String FILTER_NOTIF = "notif";
    private static final int MAX_ROWS = 500;

    private static final class Row {
        long id;
        long time;
        String type;
        String pkg;
        String title;
        String detail;
    }

    private String mFilter = FILTER_ALL;
    private boolean mSettingsOnly;
    private PreferenceCategory mHost;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final Map<String, CharSequence> mLabels = new HashMap<>();
    private final Map<String, Drawable> mIcons = new HashMap<>();

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.PAGE_UNKNOWN;
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        Bundle args = getArguments();
        mSettingsOnly = args != null && TYPE_SETTING.equals(args.getString(ARG_TYPE));
        if (mSettingsOnly) mFilter = TYPE_SETTING;
        Context ctx = getPrefContext();
        PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(ctx);
        setPreferenceScreen(screen);
        if (!mSettingsOnly) screen.addPreference(new ChipsPreference(ctx));
        mHost = new PreferenceCategory(ctx);
        mHost.setKey("loxy_log_rows");
        screen.addPreference(mHost);
    }

    @Override
    public void onResume() {
        super.onResume();
        load();
    }

    private void load() {
        final Context app = getPrefContext().getApplicationContext();
        final String filter = mFilter;
        new Thread(() -> {
            List<Row> rows = null;
            boolean failed = false;
            try {
                rows = query(app, filter);
            } catch (RuntimeException e) {
                // provider missing, permission or a bad cursor: show the empty state
                Log.w(TAG, "activity log query", e);
                failed = true;
            }
            final List<Row> result = rows;
            final boolean broken = failed || rows == null;
            mMain.post(() -> {
                if (getActivity() == null || mHost == null) return;
                show(result, broken);
            });
        }, "LoxyActivityLog").start();
    }

    private static List<Row> query(Context ctx, String filter) {
        // No selection: the contract only fixes the columns, so filter on this side.
        List<Row> out = new ArrayList<>();
        try (Cursor c = ctx.getContentResolver().query(EVENTS,
                new String[] {"_id", "time", "type", "pkg", "title", "detail"}, null, null,
                "time DESC")) {
            if (c == null) return null;
            while (c.moveToNext() && out.size() < MAX_ROWS) {
                Row r = new Row();
                r.id = c.getLong(0);
                r.time = c.getLong(1);
                r.type = c.getString(2);
                r.pkg = c.getString(3);
                r.title = c.getString(4);
                r.detail = c.getString(5);
                // The provider may not filter: do it here as well.
                if (TYPE_SETTING.equals(filter) && !TYPE_SETTING.equals(r.type)) continue;
                if (FILTER_NOTIF.equals(filter) && TYPE_SETTING.equals(r.type)) continue;
                out.add(r);
            }
        }
        out.sort((a, b) -> Long.compare(b.time, a.time));
        return out;
    }

    private void show(List<Row> rows, boolean broken) {
        Context ctx = getPrefContext();
        mHost.removeAll();
        PreferenceScreen screen = getPreferenceScreen();
        // Old day groups go away; the host category stays as the anchor.
        for (int i = screen.getPreferenceCount() - 1; i >= 0; i--) {
            Preference p = screen.getPreference(i);
            if (p.getKey() != null && p.getKey().startsWith("loxy_log_day_")) {
                screen.removePreference(p);
            }
        }
        if (broken || rows.isEmpty()) {
            boolean on = LoxyKeys.getBool(ctx.getContentResolver(), LoxyKeys.ACTIVITY_LOG, false);
            Preference empty = new Preference(ctx);
            empty.setSelectable(false);
            empty.setIcon(R.drawable.ic_history);
            empty.setTitle(broken ? R.string.loxy_gl_log_unavailable : R.string.loxy_gl_log_empty);
            empty.setSummary(broken ? R.string.loxy_gl_log_unavailable_summary
                    : on ? R.string.loxy_gl_log_empty_on : R.string.loxy_gl_log_empty_off);
            mHost.setTitle(null);
            mHost.addPreference(empty);
            return;
        }
        PreferenceCategory day = null;
        long dayStart = Long.MAX_VALUE;
        int order = 0;
        for (Row r : rows) {
            long start = startOfDay(r.time);
            if (day == null || start != dayStart) {
                dayStart = start;
                if (day == null) {
                    day = mHost;
                } else {
                    day = new PreferenceCategory(ctx);
                    day.setKey("loxy_log_day_" + start);
                    day.setOrder(1000 + order++);
                    screen.addPreference(day);
                }
                day.setTitle(dayTitle(ctx, start));
            }
            day.addPreference(row(ctx, r));
        }
    }

    private Preference row(Context ctx, Row r) {
        Preference p = new Preference(ctx);
        p.setKey("loxy_log_" + r.id);
        p.setSelectable(false);
        p.setIconSpaceReserved(true);
        String time = DateFormat.getTimeFormat(ctx).format(new java.util.Date(r.time));
        if (TYPE_SETTING.equals(r.type)) {
            p.setIcon(R.drawable.ic_settings_display);
            p.setTitle(TextUtils.isEmpty(r.title) ? ctx.getString(R.string.loxy_gl_log_setting)
                    : r.title);
            p.setSummary(time + (TextUtils.isEmpty(r.detail) ? "" : " · " + r.detail));
        } else {
            CharSequence label = label(ctx, r.pkg);
            Drawable icon = icon(ctx, r.pkg);
            if (icon != null) p.setIcon(icon); else p.setIcon(R.drawable.ic_notifications);
            String what = ctx.getString(TYPE_REMOVED.equals(r.type)
                    ? R.string.loxy_gl_log_removed : R.string.loxy_gl_log_posted);
            p.setTitle(TextUtils.isEmpty(r.title) ? label : r.title);
            StringBuilder sb = new StringBuilder(time).append(" · ").append(what);
            if (!TextUtils.isEmpty(r.title)) sb.append(" · ").append(label);
            if (!TextUtils.isEmpty(r.detail)) sb.append('\n').append(r.detail);
            p.setSummary(sb.toString());
        }
        return p;
    }

    private CharSequence label(Context ctx, String pkg) {
        if (TextUtils.isEmpty(pkg)) return "";
        CharSequence l = mLabels.get(pkg);
        if (l != null) return l;
        try {
            PackageManager pm = ctx.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            l = ai.loadLabel(pm);
        } catch (PackageManager.NameNotFoundException e) {
            l = pkg;
        }
        mLabels.put(pkg, l);
        return l;
    }

    private Drawable icon(Context ctx, String pkg) {
        if (TextUtils.isEmpty(pkg)) return null;
        if (mIcons.containsKey(pkg)) return mIcons.get(pkg);
        Drawable d;
        try {
            d = ctx.getPackageManager().getApplicationIcon(pkg);
        } catch (PackageManager.NameNotFoundException e) {
            d = null;
        }
        mIcons.put(pkg, d);
        return d;
    }

    private static long startOfDay(long t) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(t);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    private static CharSequence dayTitle(Context ctx, long start) {
        long today = startOfDay(System.currentTimeMillis());
        if (start == today) return ctx.getString(R.string.loxy_gl_log_today);
        if (start == today - DateUtils.DAY_IN_MILLIS) {
            return ctx.getString(R.string.loxy_gl_log_yesterday);
        }
        return DateUtils.formatDateTime(ctx, start,
                DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_WEEKDAY);
    }

    /** Material 3 filter chips: Tümü / Bildirimler / Ayarlar. */
    private final class ChipsPreference extends Preference {
        ChipsPreference(Context context) {
            super(context);
            setKey("loxy_log_chips");
            setLayoutResource(R.layout.loxy_choice_strip);
            setSelectable(false);
            setTitle(R.string.loxy_gl_log_filter);
        }

        @Override
        public void onBindViewHolder(@NonNull PreferenceViewHolder holder) {
            super.onBindViewHolder(holder);
            holder.setDividerAllowedAbove(false);
            holder.setDividerAllowedBelow(false);
            LinearLayout row = (LinearLayout) holder.findViewById(R.id.loxy_strip_row);
            if (row == null) return;
            row.removeAllViews();
            Context m3 = new ContextThemeWrapper(getContext(),
                    com.google.android.material.R.style.Theme_Material3_DynamicColors_DayNight);
            ChipGroup group = new ChipGroup(m3);
            group.setSingleSelection(true);
            group.setSelectionRequired(true);
            group.setSingleLine(true);
            String[] values = {FILTER_ALL, FILTER_NOTIF, TYPE_SETTING};
            int[] names = {R.string.loxy_gl_log_chip_all, R.string.loxy_gl_log_chip_notif,
                    R.string.loxy_gl_log_chip_settings};
            for (int i = 0; i < values.length; i++) {
                final String v = values[i];
                Chip c = (Chip) android.view.LayoutInflater.from(m3).inflate(
                        R.layout.loxy_filter_chip, group, false);
                c.setId(View.generateViewId());
                c.setText(names[i]);
                c.setCheckable(true);
                c.setChecked(v.equals(mFilter));
                c.setOnClickListener(x -> {
                    if (v.equals(mFilter)) return;
                    mFilter = v;
                    load();
                });
                group.addView(c);
            }
            row.addView(group);
            row.setPadding(LoxyDesign.dpi(getContext(), 4), 0, 0, 0);
        }
    }
}
