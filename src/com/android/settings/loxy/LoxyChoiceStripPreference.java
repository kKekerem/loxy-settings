/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import com.android.settings.R;
import com.google.android.material.card.MaterialCardView;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyKeys;

/**
 * Visual picker (LOXY_TASARIM_DILI.md §8b "Seçimler görsel önizlemelidir"): a horizontal strip
 * of checkable Material 3 cards, one per value, each with a small live preview drawn from real
 * data and the value's name. Used for the icon mode (each card renders real app icons in that
 * mode) and the app open / close variants (each card plays its spring). Reads android:entries /
 * android:entryValues like a ListPreference and persists the string value through the page's
 * data store (so "Uygula" mode stages it).
 */
public class LoxyChoiceStripPreference extends Preference {
    private CharSequence[] mEntries = new CharSequence[0];
    private CharSequence[] mValues = new CharSequence[0];
    private String mValue;
    private LinearLayout mRow;
    private final LoxyScenes mScenes;
    private final LoxyIconAssets.Listener mAssets = this::invalidateCells;

    public LoxyChoiceStripPreference(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        setLayoutResource(R.layout.loxy_choice_strip);
        setSelectable(false);
        // Sorted ascending by id, as obtainStyledAttributes requires.
        TypedArray a = context.obtainStyledAttributes(attrs,
                new int[] {android.R.attr.entries, android.R.attr.entryValues});
        CharSequence[] e = a.getTextArray(0);
        CharSequence[] v = a.getTextArray(1);
        a.recycle();
        if (e != null) mEntries = e;
        if (v != null) mValues = v;
        mScenes = new LoxyScenes(context);
    }

    @Override
    protected Object onGetDefaultValue(@NonNull TypedArray a, int index) {
        return a.getString(index);
    }

    @Override
    protected void onSetInitialValue(@Nullable Object defaultValue) {
        // Read only: the default is not written back (that would wake every observer).
        mValue = getPersistedString(defaultValue instanceof String ? (String) defaultValue
                : (mValues.length > 0 ? mValues[0].toString() : ""));
    }

    public String getValue() {
        return mValue;
    }

    public void setValue(String value) {
        if (value == null || value.equals(mValue)) return;
        mValue = value;
        persistString(value);
        notifyChanged();
    }

    @Override
    public void onBindViewHolder(@NonNull PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        holder.setDividerAllowedAbove(false);
        holder.setDividerAllowedBelow(false);
        Context ctx = getContext();
        mScenes.refresh(null, LoxyDesign.accent(ctx), LoxyDesign.card(ctx),
                LoxyDesign.textPrimary(ctx), LoxyDesign.theme(ctx));
        LoxyIconAssets.ensure(ctx, mAssets);
        mRow = (LinearLayout) holder.findViewById(R.id.loxy_strip_row);
        if (mRow == null) return;
        mRow.removeAllViews();
        Context m3 = new ContextThemeWrapper(ctx,
                com.google.android.material.R.style.Theme_Material3_DynamicColors_DayNight);
        boolean motion = isMotion();
        int cellW = LoxyDesign.dpi(ctx, motion ? 82 : 96);
        int cellH = LoxyDesign.dpi(ctx, motion ? 148 : 96);
        int selected = -1;
        for (int i = 0; i < mValues.length; i++) {
            final String value = mValues[i].toString();
            boolean checked = value.equals(mValue);
            if (checked) selected = i;
            MaterialCardView card = new MaterialCardView(m3);
            card.setCheckable(true);
            card.setChecked(checked);
            card.setRadius(LoxyDesign.dp(ctx, 20));
            card.setCardElevation(0f);
            card.setCardBackgroundColor(LoxyDesign.card(ctx));
            card.setStrokeColor(ColorStateList.valueOf(LoxyDesign.accent(ctx)));
            card.setStrokeWidth(checked ? LoxyDesign.dpi(ctx, 2) : 0);
            card.setContentDescription(mEntries.length > i ? mEntries[i] : value);
            LinearLayout col = new LinearLayout(ctx);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            int pad = LoxyDesign.dpi(ctx, 6);
            col.setPadding(pad, pad, pad, pad);
            CellView cell = new CellView(ctx, mScenes, getKey(), value);
            col.addView(cell, new LinearLayout.LayoutParams(cellW, cellH));
            TextView label = new TextView(ctx);
            label.setText(mEntries.length > i ? mEntries[i] : value);
            label.setTextColor(checked ? LoxyDesign.accent(ctx) : LoxyDesign.textPrimary(ctx));
            label.setTextSize(12f);
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(2);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(cellW,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = LoxyDesign.dpi(ctx, 6);
            col.addView(label, lp);
            card.addView(col);
            card.setOnClickListener(v -> {
                if (callChangeListener(value)) setValue(value);
            });
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cp.setMarginEnd(LoxyDesign.dpi(ctx, 8));
            mRow.addView(card, cp);
        }
        // Bring the selected card into view.
        final int sel = selected;
        View scroll = holder.findViewById(R.id.loxy_strip_scroll);
        if (sel > 0 && scroll instanceof HorizontalScrollView) {
            scroll.post(() -> {
                View child = mRow != null && sel < mRow.getChildCount() ? mRow.getChildAt(sel) : null;
                if (child != null) {
                    ((HorizontalScrollView) scroll).smoothScrollTo(
                            Math.max(0, child.getLeft() - LoxyDesign.dpi(getContext(), 24)), 0);
                }
            });
        }
    }

    @Override
    public void onDetached() {
        LoxyIconAssets.remove(mAssets);
        super.onDetached();
    }

    private boolean isMotion() {
        return LoxyKeys.MOTION_APP_OPEN.equals(getKey()) || LoxyKeys.MOTION_APP_CLOSE.equals(getKey());
    }

    private void invalidateCells() {
        if (mRow == null) return;
        for (int i = 0; i < mRow.getChildCount(); i++) invalidateTree(mRow.getChildAt(i));
    }

    private static void invalidateTree(View v) {
        v.invalidate();
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) invalidateTree(g.getChildAt(i));
        }
    }

    /** One cell's live preview. */
    static final class CellView extends View {
        private final LoxyScenes mScenes;
        private final String mKey;
        private final String mValue;
        private final RectF mR = new RectF();

        CellView(Context context, LoxyScenes scenes, String key, String value) {
            super(context);
            mScenes = scenes;
            mKey = key;
            mValue = value;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override
        protected void onDraw(Canvas c) {
            mR.set(0, 0, getWidth(), getHeight());
            if (LoxyKeys.ICON_MODE.equals(mKey)) {
                mScenes.drawModeCell(c, mR, mValue);
                return;
            }
            int variant;
            try {
                variant = Integer.parseInt(mValue);
            } catch (NumberFormatException e) {
                variant = 0;
            }
            mScenes.drawVariantCell(c, mR, variant, LoxyKeys.MOTION_APP_OPEN.equals(mKey));
            if (isShown()) postInvalidateOnAnimation();
        }
    }
}
