/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.settings.SettingsEnums;
import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import com.android.settings.core.InstrumentedFragment;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxySquircle;

import java.util.Locale;

/**
 * Interactive drag editor for the volume panel position ({@link LoxyKeys#VOLUME_X} and
 * {@link LoxyKeys#VOLUME_Y}). The editor is the screen's outline with the panel handle (no drawn
 * lock screen); letting go shows SystemUI's real volume panel at the new place.
 */
public class LoxyVolumePositionFragment extends InstrumentedFragment {
    private float mFx = 0.94f;
    private float mFy = 0.45f;
    private VolumePreview mPreview;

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

        mPreview = new VolumePreview(ctx);
        col.addView(mPreview, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        col.addView(LoxyEditorUi.body(ctx,
                "Ses panelini telefon ekranında istediğiniz yüksekliğe ve kenara sürükleyin."));

        LinearLayout actions = new LinearLayout(ctx);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);
        int pad = LoxyEditorUi.dp(ctx, LoxyDesign.PAGE_MARGIN);
        actions.setPadding(pad, LoxyEditorUi.dp(ctx, 10), pad, LoxyEditorUi.dp(ctx, 10));

        actions.addView(LoxyEditorUi.button(ctx, "Varsayılana dön", false, v -> {
            mFx = 0.94f;
            mFy = 0.45f;
            ContentResolver cr = ctx.getContentResolver();
            Settings.Secure.putString(cr, LoxyKeys.VOLUME_X, "");
            Settings.Secure.putString(cr, LoxyKeys.VOLUME_Y, "");
            Settings.Secure.putString(cr, LoxyKeys.VOLUME_POSITION, "right");
            mPreview.invalidate();
        }));
        col.addView(actions);
        return scroll;
    }

    private void load(Context ctx) {
        ContentResolver cr = ctx.getContentResolver();
        boolean left = "left".equals(LoxyKeys.getString(cr, LoxyKeys.VOLUME_POSITION, "right"));
        mFx = parseFloat(LoxyKeys.getString(cr, LoxyKeys.VOLUME_X, ""), left ? 0.06f : 0.94f);
        mFy = parseFloat(LoxyKeys.getString(cr, LoxyKeys.VOLUME_Y, ""), 0.45f);
    }

    private static float parseFloat(String s, float def) {
        if (s == null || s.isEmpty()) return def;
        try {
            return LoxyEditorUi.clamp(Float.parseFloat(s), 0f, 1f);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private void save(Context ctx) {
        ContentResolver cr = ctx.getContentResolver();
        Settings.Secure.putString(cr, LoxyKeys.VOLUME_X,
                String.format(Locale.US, "%.3f", mFx));
        Settings.Secure.putString(cr, LoxyKeys.VOLUME_Y,
                String.format(Locale.US, "%.3f", mFy));
        Settings.Secure.putString(cr, LoxyKeys.VOLUME_POSITION, mFx < 0.5f ? "left" : "right");
    }

    private final class VolumePreview extends View {
        private final LoxyEditorUi.PhoneMock mPhone;
        private final int[] mReal;
        private final RectF mPill = new RectF();
        private final RectF mFill = new RectF();
        private final Path mPath = new Path();
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        VolumePreview(Context c) {
            super(c);
            mPhone = new LoxyEditorUi.PhoneMock(c);
            mReal = LoxyEditorUi.screenSize(c);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int w = MeasureSpec.getSize(widthSpec);
            float pw = LoxyEditorUi.phoneWidth(getContext(), w, mReal, 0.48f);
            int h = Math.round(LoxyEditorUi.PhoneMock.heightFor(pw, mReal))
                    + LoxyEditorUi.dp(getContext(), 16);
            setMeasuredDimension(w, h);
        }

        @Override
        protected void onDraw(Canvas c) {
            float pw = LoxyEditorUi.phoneWidth(getContext(), getWidth(), mReal, 0.48f);
            float left = (getWidth() - pw) / 2f;
            mPhone.layout(left, LoxyEditorUi.dp(getContext(), 8), pw, mReal);
            // The screen area only: a card of the page palette (black in extra dark).
            mPaint.setStyle(Paint.Style.FILL);
            mPaint.setColor(LoxyDesign.card(getContext()));
            c.drawPath(mPhone.screenPath, mPaint);
            int ink = LoxyDesign.textPrimary(getContext());

            float pillW = mPhone.dp(46);
            float pillH = mPhone.dp(190);
            float minX = mPhone.screen.left + mPhone.dp(10) + pillW / 2f;
            float maxX = mPhone.screen.right - mPhone.dp(10) - pillW / 2f;
            float minY = mPhone.screen.top + mPhone.dp(48) + pillH / 2f;
            float maxY = mPhone.screen.bottom - mPhone.dp(48) - pillH / 2f;
            float cx = minX + (maxX - minX) * mFx;
            float cy = minY + (maxY - minY) * LoxyEditorUi.clamp(mFy, 0.12f, 0.88f);

            mPill.set(cx - pillW / 2f, cy - pillH / 2f, cx + pillW / 2f, cy + pillH / 2f);
            mPath.reset();
            LoxySquircle.addRect(mPath, mPill, pillW / 2f, LoxySquircle.N_CARD);
            mPaint.setStyle(Paint.Style.FILL);
            mPaint.setColor(LoxyDesign.withAlpha(ink, 0.16f));
            c.drawPath(mPath, mPaint);

            int accent = LoxyDesign.accent(getContext());
            float inset = mPhone.dp(6);
            float fillTop = mPill.top + mPill.height() * 0.35f;
            mFill.set(mPill.left + inset, fillTop, mPill.right - inset, mPill.bottom - inset);
            mPath.reset();
            LoxySquircle.addRect(mPath, mFill, mFill.width() / 2f, LoxySquircle.N_CARD);
            mPaint.setColor(accent);
            c.drawPath(mPath, mPaint);

            mPaint.setStyle(Paint.Style.STROKE);
            mPaint.setStrokeWidth(mPhone.dp(1.5f));
            mPaint.setColor(LoxyDesign.withAlpha(ink, 0.6f));
            mPath.reset();
            LoxySquircle.addRect(mPath, mPill, pillW / 2f, LoxySquircle.N_CARD);
            c.drawPath(mPath, mPaint);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (mPhone.screen.isEmpty()) return false;
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
                getParent().requestDisallowInterceptTouchEvent(true);
                mFx = LoxyEditorUi.clamp(
                        (e.getX() - mPhone.screen.left) / mPhone.screen.width(), 0.04f, 0.96f);
                mFy = LoxyEditorUi.clamp(
                        (e.getY() - mPhone.screen.top) / mPhone.screen.height(), 0.12f, 0.88f);
                invalidate();
                return true;
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                save(getContext());
                invalidate();
                // The real panel at its new place.
                if (action == MotionEvent.ACTION_UP) LoxyRealTests.showVolumePanel(getContext());
                return true;
            }
            return super.onTouchEvent(e);
        }
    }
}
