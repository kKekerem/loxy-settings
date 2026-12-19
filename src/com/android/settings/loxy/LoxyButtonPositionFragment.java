/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.settings.SettingsEnums;
import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.SystemProperties;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.android.settings.core.InstrumentedFragment;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxySquircle;

import java.util.Locale;

/**
 * Item 52: puts the key press effect on the phone's REAL keys. The page shows the real right edge of the screen with
 * one capsule per key (Ses +, Ses -, Güç) at the place the effect uses; the user drags each to line up with the key
 * under their finger. Pressing a volume key here changes the volume as usual, so SystemUI plays the real effect at the
 * saved place and the matching capsule lights up. Values: {@link LoxyKeys#BUTTON_POS_PREFIX} + id, a fraction of the
 * display height in the natural orientation (what SystemUI's LoxyButtonFx reads).
 */
public class LoxyButtonPositionFragment extends InstrumentedFragment {
    private static final String[] IDS = {"vol_up", "vol_down", "power"};
    private static final String[] LABELS = {"Ses +", "Ses −", "Güç"};
    // The Pixel layout SystemUI falls back to without a device default (power key above the volume rocker).
    private static final float[] PIXEL = {0.39f, 0.47f, 0.28f};

    private final float[] mPos = new float[3];
    private KeyEdgeView mEdge;

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.PAGE_UNKNOWN;
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle saved) {
        Context ctx = inflater.getContext();
        load(ctx);

        // No scrolling: the capsules must stay on the screen rows of the real keys.
        FrameLayout root = new FrameLayout(ctx);
        mEdge = new KeyEdgeView(ctx);
        root.addView(mEdge, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Text and the reset button on the left half, away from the keys.
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView hint = LoxyEditorUi.body(ctx,
                "Her kapsülü telefonun yanındaki tuşun hizasına sürükleyin. Ses tuşuna basınca efekt "
                        + "kaydedilen yerde çıkar. Güç tuşunun efekti ekranı açıp kapatırken görünür.");
        hint.setGravity(Gravity.START);
        col.addView(hint);
        LinearLayout actions = new LinearLayout(ctx);
        actions.setGravity(Gravity.START);
        int pad = LoxyEditorUi.dp(ctx, LoxyDesign.PAGE_MARGIN);
        actions.setPadding(pad, LoxyEditorUi.dp(ctx, 10), pad, LoxyEditorUi.dp(ctx, 10));
        actions.addView(LoxyEditorUi.button(ctx, "Varsayılana dön", false, v -> {
            ContentResolver cr = ctx.getContentResolver();
            for (String id : IDS) {
                Settings.Secure.putString(cr, LoxyKeys.BUTTON_POS_PREFIX + id, "");
            }
            load(ctx);
            mEdge.invalidate();
        }));
        col.addView(actions);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.START);
        lp.rightMargin = LoxyEditorUi.dp(ctx, 112);
        lp.bottomMargin = LoxyEditorUi.dp(ctx, 24);
        root.addView(col, lp);
        return root;
    }

    @Override
    public void onResume() {
        super.onResume();
        load(requireContext());
        if (mEdge != null) {
            mEdge.requestFocus();
            mEdge.invalidate();
        }
    }

    private void load(Context ctx) {
        ContentResolver cr = ctx.getContentResolver();
        String device = SystemProperties.get(LoxyKeys.KEY_POS_PROP, "");
        for (int i = 0; i < IDS.length; i++) {
            mPos[i] = LoxyKeys.keyPos(cr, IDS[i], device, PIXEL[i]);
        }
    }

    private void save(Context ctx, int i) {
        Settings.Secure.putString(ctx.getContentResolver(), LoxyKeys.BUTTON_POS_PREFIX + IDS[i],
                String.format(Locale.US, "%.4f", mPos[i]));
    }

    private final class KeyEdgeView extends View {
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path mPath = new Path();
        private final RectF mRect = new RectF();
        private final int[] mLoc = new int[2];
        private int mDrag = -1;
        private int mLit = -1;

        KeyEdgeView(Context c) {
            super(c);
            setFocusable(true);
            setFocusableInTouchMode(true);
            mPaint.setTextAlign(Paint.Align.RIGHT);
            mPaint.setTextSize(LoxyDesign.dp(c, 14));
            setOnKeyListener((v, code, e) -> {
                if (e.getAction() == KeyEvent.ACTION_DOWN) {
                    int lit = code == KeyEvent.KEYCODE_VOLUME_UP ? 0
                            : code == KeyEvent.KEYCODE_VOLUME_DOWN ? 1 : -1;
                    if (lit >= 0 && lit != mLit) {
                        mLit = lit;
                        invalidate();
                    }
                }
                // never consumed: the volume changes as usual and SystemUI plays the real effect
                return false;
            });
        }

        /** Natural-orientation display height; 0 when the phone is not upright (the keys are not on the right). */
        private int naturalHeight() {
            int rotation = getDisplay() != null ? getDisplay().getRotation() : Surface.ROTATION_0;
            if (rotation != Surface.ROTATION_0) return 0;
            return LoxyEditorUi.screenSize(getContext())[1];
        }

        private float viewY(int i, int naturalH) {
            getLocationOnScreen(mLoc);
            return mPos[i] * naturalH - mLoc[1];
        }

        @Override
        protected void onDraw(Canvas c) {
            Context ctx = getContext();
            int ink = LoxyDesign.textPrimary(ctx);
            int naturalH = naturalHeight();
            mPaint.setStyle(Paint.Style.FILL);
            if (naturalH <= 0) {
                mPaint.setColor(LoxyDesign.textSecondary(ctx));
                mPaint.setTextAlign(Paint.Align.CENTER);
                c.drawText("Telefonu dik tutun", getWidth() / 2f, getHeight() / 3f, mPaint);
                mPaint.setTextAlign(Paint.Align.RIGHT);
                return;
            }
            float edge = getWidth() - LoxyDesign.dp(ctx, 6);
            // the real right edge: a thin capsule track along the screen side
            float tw = LoxyDesign.dp(ctx, 3);
            mRect.set(edge - tw, LoxyDesign.dp(ctx, 8), edge, getHeight() - LoxyDesign.dp(ctx, 8));
            mPath.reset();
            LoxySquircle.addRect(mPath, mRect, tw / 2f, LoxySquircle.N_CARD);
            mPaint.setColor(LoxyDesign.withAlpha(ink, 0.18f));
            c.drawPath(mPath, mPaint);

            float kw = LoxyDesign.dp(ctx, 8);
            float kh = LoxyDesign.dp(ctx, 44);
            for (int i = 0; i < IDS.length; i++) {
                float y = viewY(i, naturalH);
                boolean visible = y > 0 && y < getHeight();
                float cy = LoxyEditorUi.clamp(y, kh / 2f, getHeight() - kh / 2f);
                boolean on = i == mDrag || i == mLit;
                // the key marker on the edge (capsule) and its label
                mRect.set(edge - kw, cy - kh / 2f, edge, cy + kh / 2f);
                mPath.reset();
                LoxySquircle.addRect(mPath, mRect, kw / 2f, LoxySquircle.N_CARD);
                mPaint.setColor(on ? LoxyDesign.accent(ctx)
                        : LoxyDesign.withAlpha(ink, visible ? 0.72f : 0.25f));
                c.drawPath(mPath, mPaint);
                mPaint.setColor(LoxyDesign.withAlpha(ink, visible ? 1f : 0.4f));
                float tx = edge - kw - LoxyDesign.dp(ctx, 12);
                c.drawText(visible ? LABELS[i] : LABELS[i] + (y <= 0 ? " ↑" : " ↓"), tx,
                        cy + mPaint.getTextSize() / 3f, mPaint);
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            int naturalH = naturalHeight();
            if (naturalH <= 0) return false;
            float grab = LoxyDesign.dp(getContext(), 36);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    // only the right half moves the markers (the text and the button stay usable)
                    if (e.getX() < getWidth() / 2f) return false;
                    int best = -1;
                    float bestD = grab;
                    for (int i = 0; i < IDS.length; i++) {
                        float d = Math.abs(LoxyEditorUi.clamp(viewY(i, naturalH), 0, getHeight()) - e.getY());
                        if (d < bestD) {
                            bestD = d;
                            best = i;
                        }
                    }
                    if (best < 0) return false;
                    mDrag = best;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    move(e.getY(), naturalH);
                    return true;
                }
                case MotionEvent.ACTION_MOVE:
                    if (mDrag < 0) return false;
                    move(e.getY(), naturalH);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (mDrag < 0) return false;
                    save(getContext(), mDrag);
                    mLit = mDrag;
                    mDrag = -1;
                    invalidate();
                    return true;
                default:
                    return super.onTouchEvent(e);
            }
        }

        private void move(float y, int naturalH) {
            getLocationOnScreen(mLoc);
            mPos[mDrag] = LoxyEditorUi.clamp((y + mLoc[1]) / naturalH, 0.05f, 0.95f);
            invalidate();
        }
    }
}
