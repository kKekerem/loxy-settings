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
 * {@link LoxyKeys#LOCK_APP_2}).
 */
public class LoxyLockShortcutsFragment extends InstrumentedFragment {
    private ShortcutPreview mPreview;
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

        mPreview = new ShortcutPreview(ctx);
        col.addView(mPreview, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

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
                    mPreview.invalidate();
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

    private final class ShortcutPreview extends View {
        private final LoxyEditorUi.PhoneMock mPhone;
        private final int[] mReal;

        ShortcutPreview(Context c) {
            super(c);
            mPhone = new LoxyEditorUi.PhoneMock(c);
            mReal = LoxyEditorUi.screenSize(c);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int w = MeasureSpec.getSize(widthSpec);
            float pw = LoxyEditorUi.phoneWidth(getContext(), w, mReal, 0.44f);
            int h = Math.round(LoxyEditorUi.PhoneMock.heightFor(pw, mReal))
                    + LoxyEditorUi.dp(getContext(), 16);
            setMeasuredDimension(w, h);
        }

        @Override
        protected void onDraw(Canvas c) {
            float pw = LoxyEditorUi.phoneWidth(getContext(), getWidth(), mReal, 0.44f);
            float left = (getWidth() - pw) / 2f;
            mPhone.layout(left, LoxyEditorUi.dp(getContext(), 8), pw, mReal);
            mPhone.drawBackground(c);
            mPhone.drawClock(c);
            ContentResolver cr = getContext().getContentResolver();
            Drawable d1 = loadIcon(getContext(), LoxyKeys.getString(cr, LoxyKeys.LOCK_APP_1, ""));
            Drawable d2 = loadIcon(getContext(), LoxyKeys.getString(cr, LoxyKeys.LOCK_APP_2, ""));
            mPhone.drawShortcuts(c, d1, d2, 1f, 1f);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_UP && !mPhone.screen.isEmpty()) {
                if (e.getY() > mPhone.screen.bottom - mPhone.dp(90)) {
                    boolean leftSide = e.getX() < mPhone.screen.centerX();
                    pickApp(getContext(), leftSide ? LoxyKeys.LOCK_APP_1 : LoxyKeys.LOCK_APP_2);
                    return true;
                }
            }
            return true;
        }
    }
}
