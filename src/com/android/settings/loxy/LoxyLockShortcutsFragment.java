/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.AlertDialog;
import android.app.settings.SettingsEnums;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import com.android.settings.core.InstrumentedFragment;
import com.android.settings.loxy.ltd.LoxyCardDrawable;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyKeys;

import java.text.Collator;
import java.util.ArrayList;
import java.util.List;

/**
 * Lock-screen bottom corner app shortcuts editor ({@link LoxyKeys#LOCK_APP_1} and
 * {@link LoxyKeys#LOCK_APP_2}). The preview on top is the REAL lock screen rendered by SystemUI
 * ({@link LoxyLockPreviewView}), whose corner buttons are SystemUI's own shortcuts.
 */
public class LoxyLockShortcutsFragment extends InstrumentedFragment {
    private LinearLayout mRowsContainer;

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.PAGE_UNKNOWN;
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle saved) {
        Context ctx = inflater.getContext();
        ScrollView scroll = new ScrollView(ctx);
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, LoxyEditorUi.dp(ctx, 8), 0, LoxyEditorUi.dp(ctx, 28));
        scroll.addView(col);

        int h = Math.round(Math.min(LoxyDesign.dp(ctx, 360),
                ctx.getResources().getDisplayMetrics().heightPixels * 0.42f));
        LoxyLockPreviewView preview = new LoxyLockPreviewView(ctx, h);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                preview.previewWidth(), preview.previewHeight());
        plp.gravity = android.view.Gravity.CENTER_HORIZONTAL;
        plp.bottomMargin = LoxyEditorUi.dp(ctx, 12);
        col.addView(preview, plp);

        col.addView(LoxyEditorUi.body(ctx,
                "Kilit ekranının sol ve sağ alt köşelerindeki hızlı uygulama kısayollarını seçin."));
        col.addView(LoxyEditorUi.header(ctx, "Köşe kısayolları"));

        mRowsContainer = new LinearLayout(ctx);
        mRowsContainer.setOrientation(LinearLayout.VERTICAL);
        col.addView(mRowsContainer);

        rebuildRows(ctx);
        return scroll;
    }

    private void rebuildRows(Context ctx) {
        mRowsContainer.removeAllViews();
        ContentResolver cr = ctx.getContentResolver();
        String raw1 = LoxyKeys.getString(cr, LoxyKeys.LOCK_APP_1, "");
        String raw2 = LoxyKeys.getString(cr, LoxyKeys.LOCK_APP_2, "");

        LinearLayout row1 = LoxyEditorUi.row(ctx, loadIcon(ctx, raw1),
                "Sol alt kısayol", loadLabel(ctx, raw1), null);
        LoxyEditorUi.card(row1, LoxyCardDrawable.TOP);
        row1.setOnClickListener(v -> pickApp(ctx, LoxyKeys.LOCK_APP_1));
        mRowsContainer.addView(row1);

        LinearLayout row2 = LoxyEditorUi.row(ctx, loadIcon(ctx, raw2),
                "Sağ alt kısayol", loadLabel(ctx, raw2), null);
        LoxyEditorUi.card(row2, LoxyCardDrawable.BOTTOM);
        row2.setOnClickListener(v -> pickApp(ctx, LoxyKeys.LOCK_APP_2));
        mRowsContainer.addView(row2);
    }

    private void pickApp(Context ctx, String key) {
        PackageManager pm = ctx.getPackageManager();
        List<ResolveInfo> apps = pm.queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
        Collator collator = Collator.getInstance();
        apps.sort((a, b) -> collator.compare(
                String.valueOf(a.loadLabel(pm)), String.valueOf(b.loadLabel(pm))));
        List<CharSequence> labels = new ArrayList<>();
        List<String> values = new ArrayList<>();
        labels.add("Yok (Gizle)");
        values.add("");
        for (ResolveInfo ri : apps) {
            ActivityInfo ai = ri.activityInfo;
            if (ai == null) continue;
            labels.add(ri.loadLabel(pm));
            values.add(new ComponentName(ai.packageName, ai.name).flattenToShortString());
        }
        new AlertDialog.Builder(ctx)
                .setTitle("Uygulama seçin")
                .setItems(labels.toArray(new CharSequence[0]), (d, which) -> {
                    Settings.Secure.putString(ctx.getContentResolver(), key, values.get(which));
                    rebuildRows(ctx);
                })
                .show();
    }

    private static Drawable loadIcon(Context ctx, String raw) {
        if (raw == null || raw.isEmpty()) return null;
        PackageManager pm = ctx.getPackageManager();
        try {
            ComponentName cn = ComponentName.unflattenFromString(raw);
            if (cn != null) return pm.getActivityIcon(cn);
            return pm.getApplicationIcon(raw);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    private static CharSequence loadLabel(Context ctx, String raw) {
        if (raw == null || raw.isEmpty()) return "Yok";
        PackageManager pm = ctx.getPackageManager();
        try {
            ComponentName cn = ComponentName.unflattenFromString(raw);
            if (cn != null) {
                ActivityInfo ai = pm.getActivityInfo(cn, 0);
                return ai.loadLabel(pm);
            }
            return pm.getApplicationLabel(pm.getApplicationInfo(raw, 0));
        } catch (PackageManager.NameNotFoundException e) {
            return raw;
        }
    }
}
