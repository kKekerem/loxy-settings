/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.AlertDialog;
import android.app.settings.SettingsEnums;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.android.settings.core.InstrumentedFragment;
import com.android.settings.loxy.ltd.LoxyCardDrawable;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxySquircle;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Lock-screen 5x5 widget grid editor (up to 4 widgets).
 * Writes JSON array to {@link LoxyKeys#LOCK_WIDGETS}; SystemUI shows the widgets under the
 * lock screen clock. The editor is the grid itself (cells and the placed widgets' icons): it does
 * not imitate the lock screen (no drawn phone, wallpaper or clock).
 */
public class LoxyLockWidgetsFragment extends InstrumentedFragment {
    private static final int GRID = 5;
    private static final int MAX_WIDGETS = 4;

    static final class Item {
        ComponentName provider;
        int x;
        int y;
        int w;
        int h;
        CharSequence label;
        Drawable icon;
    }

    private final List<Item> mItems = new ArrayList<>();
    private int mSelected = -1;
    private GridPreview mPreview;
    private LinearLayout mListContainer;
    private View mAddButton;

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.PAGE_UNKNOWN;
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle saved) {
        Context ctx = inflater.getContext();
        load(ctx);

        ScrollView scroll = new ScrollView(ctx);
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, LoxyEditorUi.dp(ctx, 8), 0, LoxyEditorUi.dp(ctx, 28));
        scroll.addView(col);

        mPreview = new GridPreview(ctx);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        col.addView(mPreview, plp);

        col.addView(LoxyEditorUi.body(ctx,
                "5×5 ızgarada en fazla 4 widget yerleştirin. Taşımak için önizlemede sürükleyin."));

        LinearLayout actions = new LinearLayout(ctx);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);
        int pad = LoxyEditorUi.dp(ctx, LoxyDesign.PAGE_MARGIN);
        actions.setPadding(pad, LoxyEditorUi.dp(ctx, 8), pad, LoxyEditorUi.dp(ctx, 8));

        mAddButton = LoxyEditorUi.button(ctx, "+ Widget ekle", true, v -> showPicker(ctx));
        actions.addView(mAddButton);
        View clearBtn = LoxyEditorUi.button(ctx, "Temizle", false, v -> {
            mItems.clear();
            mSelected = -1;
            save(ctx);
            rebuildList(ctx);
            mPreview.invalidate();
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMarginStart(LoxyEditorUi.dp(ctx, 10));
        actions.addView(clearBtn, clp);
        col.addView(actions);

        col.addView(LoxyEditorUi.header(ctx, "Eklenen widget'lar"));
        mListContainer = new LinearLayout(ctx);
        mListContainer.setOrientation(LinearLayout.VERTICAL);
        col.addView(mListContainer);

        rebuildList(ctx);
        return scroll;
    }

    private void load(Context ctx) {
        mItems.clear();
        String raw = LoxyKeys.getString(ctx.getContentResolver(), LoxyKeys.LOCK_WIDGETS, "");
        if (raw.isEmpty()) return;
        PackageManager pm = ctx.getPackageManager();
        try {
            JSONArray arr = raw.trim().startsWith("{")
                    ? new JSONObject(raw).optJSONArray("widgets")
                    : new JSONArray(raw);
            if (arr == null) return;
            for (int i = 0; i < arr.length() && mItems.size() < MAX_WIDGETS; i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                ComponentName cn = ComponentName.unflattenFromString(o.optString("provider", ""));
                if (cn == null) continue;
                Item item = new Item();
                item.provider = cn;
                item.w = LoxyEditorUi.clamp(o.optInt("w", 2), 1, GRID);
                item.h = LoxyEditorUi.clamp(o.optInt("h", 2), 1, GRID);
                item.x = LoxyEditorUi.clamp(o.optInt("x", 0), 0, GRID - item.w);
                item.y = LoxyEditorUi.clamp(o.optInt("y", 0), 0, GRID - item.h);
                resolveMeta(ctx, pm, item);
                mItems.add(item);
            }
            if (!mItems.isEmpty()) mSelected = 0;
        } catch (JSONException ignored) {
        }
    }

    private void resolveMeta(Context ctx, PackageManager pm, Item item) {
        item.label = item.provider.getShortClassName();
        try {
            item.icon = pm.getApplicationIcon(item.provider.getPackageName());
            item.label = pm.getApplicationLabel(
                    pm.getApplicationInfo(item.provider.getPackageName(), 0));
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        AppWidgetManager awm = AppWidgetManager.getInstance(ctx);
        if (awm != null) {
            for (AppWidgetProviderInfo info : awm.getInstalledProviders()) {
                if (item.provider.equals(info.provider)) {
                    CharSequence l = info.loadLabel(pm);
                    if (l != null) item.label = l;
                    Drawable d = info.loadIcon(ctx,
                            ctx.getResources().getDisplayMetrics().densityDpi);
                    if (d != null) item.icon = d;
                    break;
                }
            }
        }
    }

    private void save(Context ctx) {
        JSONArray arr = new JSONArray();
        for (Item item : mItems) {
            try {
                JSONObject o = new JSONObject();
                o.put("provider", item.provider.flattenToShortString());
                o.put("x", item.x);
                o.put("y", item.y);
                o.put("w", item.w);
                o.put("h", item.h);
                arr.put(o);
            } catch (JSONException ignored) {
            }
        }
        ContentResolver cr = ctx.getContentResolver();
        Settings.Secure.putString(cr, LoxyKeys.LOCK_WIDGETS,
                mItems.isEmpty() ? "" : arr.toString());
    }

    private void showPicker(Context ctx) {
        if (mItems.size() >= MAX_WIDGETS) return;
        AppWidgetManager awm = AppWidgetManager.getInstance(ctx);
        if (awm == null) return;
        List<AppWidgetProviderInfo> providers = awm.getInstalledProviders();
        if (providers.isEmpty()) return;
        PackageManager pm = ctx.getPackageManager();
        CharSequence[] labels = new CharSequence[providers.size()];
        for (int i = 0; i < providers.size(); i++) {
            CharSequence l = providers.get(i).loadLabel(pm);
            labels[i] = l != null ? l : providers.get(i).provider.flattenToShortString();
        }
        new AlertDialog.Builder(ctx)
                .setTitle("Widget seçin")
                .setItems(labels, (d, which) -> {
                    AppWidgetProviderInfo info = providers.get(which);
                    Item item = new Item();
                    item.provider = info.provider;
                    item.w = 2;
                    item.h = 2;
                    item.x = (mItems.size() * 2) % (GRID - 1);
                    item.y = (mItems.size() >= 2) ? 2 : 0;
                    resolveMeta(ctx, pm, item);
                    mItems.add(item);
                    mSelected = mItems.size() - 1;
                    save(ctx);
                    rebuildList(ctx);
                    mPreview.invalidate();
                })
                .show();
    }

    private void rebuildList(Context ctx) {
        mListContainer.removeAllViews();
        LoxyEditorUi.setEnabled(mAddButton, mItems.size() < MAX_WIDGETS);
        if (mItems.isEmpty()) {
            TextView empty = LoxyEditorUi.body(ctx, "Henüz widget eklenmedi.");
            LoxyEditorUi.card(empty, LoxyCardDrawable.SINGLE);
            mListContainer.addView(empty);
            return;
        }
        for (int i = 0; i < mItems.size(); i++) {
            final int idx = i;
            Item item = mItems.get(i);
            LinearLayout controls = new LinearLayout(ctx);
            controls.setOrientation(LinearLayout.HORIZONTAL);
            controls.setGravity(Gravity.CENTER_VERTICAL);
            controls.addView(LoxyEditorUi.roundButton(ctx, "↔", "Genişlik", v -> {
                item.w = (item.w % GRID) + 1;
                item.x = LoxyEditorUi.clamp(item.x, 0, GRID - item.w);
                save(ctx);
                rebuildList(ctx);
                mPreview.invalidate();
            }));
            controls.addView(LoxyEditorUi.roundButton(ctx, "↕", "Yükseklik", v -> {
                item.h = (item.h % GRID) + 1;
                item.y = LoxyEditorUi.clamp(item.y, 0, GRID - item.h);
                save(ctx);
                rebuildList(ctx);
                mPreview.invalidate();
            }));
            controls.addView(LoxyEditorUi.roundButton(ctx, "✕", "Sil", v -> {
                mItems.remove(idx);
                if (mSelected >= mItems.size()) mSelected = mItems.size() - 1;
                save(ctx);
                rebuildList(ctx);
                mPreview.invalidate();
            }));
            String sub = item.w + "×" + item.h + " hücre · Konum (" + (item.x + 1) + "," + (item.y + 1) + ")";
            LinearLayout row = LoxyEditorUi.row(ctx, item.icon, item.label, sub, controls);
            LoxyEditorUi.card(row, LoxyEditorUi.position(i, mItems.size()));
            row.setOnClickListener(v -> {
                mSelected = idx;
                mPreview.invalidate();
            });
            mListContainer.addView(row);
        }
    }

    private final class GridPreview extends View {
        private final RectF mGrid = new RectF();
        private final RectF mCell = new RectF();
        private final Path mPath = new Path();
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float mDensity;
        private int mDragIdx = -1;

        GridPreview(Context c) {
            super(c);
            mDensity = c.getResources().getDisplayMetrics().density;
        }

        private float dp(float v) {
            return v * mDensity;
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int w = MeasureSpec.getSize(widthSpec);
            // A square grid, at most 320 dp wide, with the page margin around it.
            float side = Math.min(w - 2 * dp(LoxyDesign.PAGE_MARGIN), dp(320));
            setMeasuredDimension(w, Math.round(side + dp(16)));
        }

        @Override
        protected void onDraw(Canvas c) {
            float side = Math.min(getWidth() - 2 * dp(LoxyDesign.PAGE_MARGIN), dp(320));
            float left = (getWidth() - side) / 2f;
            mGrid.set(left, dp(8), left + side, dp(8) + side);
            float cell = side / GRID;

            // The grid sits on a card of the page palette (black in extra dark).
            mPath.reset();
            LoxySquircle.addRect(mPath, mGrid, dp(24), LoxySquircle.N_CARD);
            mPaint.setStyle(Paint.Style.FILL);
            mPaint.setColor(LoxyDesign.card(getContext()));
            c.drawPath(mPath, mPaint);

            int line = LoxyDesign.withAlpha(LoxyDesign.textPrimary(getContext()), 0.19f);
            mPaint.setStyle(Paint.Style.STROKE);
            mPaint.setStrokeWidth(Math.max(1f, dp(1)));
            mPaint.setColor(line);
            for (int gx = 0; gx < GRID; gx++) {
                for (int gy = 0; gy < GRID; gy++) {
                    float cl = mGrid.left + gx * cell + dp(4);
                    float ct = mGrid.top + gy * cell + dp(4);
                    mCell.set(cl, ct, cl + cell - dp(8), ct + cell - dp(8));
                    mPath.reset();
                    LoxySquircle.addRect(mPath, mCell, dp(10), LoxySquircle.N_TILE);
                    c.drawPath(mPath, mPaint);
                }
            }

            int accent = LoxyDesign.accent(getContext());
            for (int i = 0; i < mItems.size(); i++) {
                Item it = mItems.get(i);
                float l = mGrid.left + it.x * cell + dp(3);
                float t = mGrid.top + it.y * cell + dp(3);
                float r = mGrid.left + (it.x + it.w) * cell - dp(3);
                float b = mGrid.top + (it.y + it.h) * cell - dp(3);
                mCell.set(l, t, r, b);
                mPath.reset();
                LoxySquircle.addRect(mPath, mCell, dp(14), LoxySquircle.N_CARD);
                int ink = LoxyDesign.textPrimary(getContext());
                mPaint.setStyle(Paint.Style.FILL);
                mPaint.setColor(i == mSelected
                        ? LoxyDesign.withAlpha(accent, 0.42f) : LoxyDesign.withAlpha(ink, 0.16f));
                c.drawPath(mPath, mPaint);
                mPaint.setStyle(Paint.Style.STROKE);
                mPaint.setStrokeWidth(dp(i == mSelected ? 2.2f : 1f));
                mPaint.setColor(i == mSelected ? accent : LoxyDesign.withAlpha(ink, 0.5f));
                c.drawPath(mPath, mPaint);
                if (it.icon != null) {
                    float is = Math.min(mCell.width(), mCell.height()) * 0.48f;
                    RectF ib = new RectF(mCell.centerX() - is / 2f, mCell.centerY() - is / 2f,
                            mCell.centerX() + is / 2f, mCell.centerY() + is / 2f);
                    LoxyEditorUi.drawFit(c, it.icon, ib);
                }
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (mGrid.isEmpty()) return false;
            float cell = mGrid.width() / GRID;
            int gx = LoxyEditorUi.clamp((int) ((e.getX() - mGrid.left) / cell), 0, GRID - 1);
            int gy = LoxyEditorUi.clamp((int) ((e.getY() - mGrid.top) / cell), 0, GRID - 1);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    mDragIdx = -1;
                    for (int i = mItems.size() - 1; i >= 0; i--) {
                        Item it = mItems.get(i);
                        if (gx >= it.x && gx < it.x + it.w && gy >= it.y && gy < it.y + it.h) {
                            mDragIdx = i;
                            mSelected = i;
                            getParent().requestDisallowInterceptTouchEvent(true);
                            invalidate();
                            return true;
                        }
                    }
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (mDragIdx >= 0 && mDragIdx < mItems.size()) {
                        Item it = mItems.get(mDragIdx);
                        int nx = LoxyEditorUi.clamp(gx - it.w / 2, 0, GRID - it.w);
                        int ny = LoxyEditorUi.clamp(gy - it.h / 2, 0, GRID - it.h);
                        if (nx != it.x || ny != it.y) {
                            it.x = nx;
                            it.y = ny;
                            invalidate();
                        }
                        return true;
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (mDragIdx >= 0) {
                        mDragIdx = -1;
                        save(getContext());
                        rebuildList(getContext());
                        invalidate();
                        return true;
                    }
                    break;
            }
            return super.onTouchEvent(e);
        }
    }
}
