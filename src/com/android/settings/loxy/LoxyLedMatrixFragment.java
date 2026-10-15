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
import android.os.Bundle;
import android.provider.Settings;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.android.settings.R;
import com.android.settings.core.InstrumentedFragment;
import com.loxy.common.LoxyKeys;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.List;

/**
 * LED matrix AOD editor (Nothing-style). Draw on a 5x5 or 10x10 grid of big
 * LEDs, add frames for a frame-by-frame animation. Frames are stored as a JSON
 * array of '0'/'1' strings in loxy_led_frames and played on the AOD by the
 * Loxy clock plugin at loxy_led_fps.
 */
public class LoxyLedMatrixFragment extends InstrumentedFragment {
    private final List<boolean[]> mFrames = new ArrayList<>();
    private int mSize = 10;
    private int mIndex;
    private LedView mEditor;
    private LedView mPlayer;
    private TextView mLabel;
    private long mPlayStart;

    private final Choreographer.FrameCallback mPlayback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long now) {
            if (mPlayer == null || !isResumed()) return;
            if (mPlayStart == 0) mPlayStart = now;
            int fps = Math.max(1, LoxyKeys.getInt(getContext().getContentResolver(),
                    LoxyKeys.LED_MATRIX_FPS, 4));
            int idx = (int) (((now - mPlayStart) / (1_000_000_000L / fps)) % mFrames.size());
            mPlayer.setFrame(mFrames.get(idx));
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.PAGE_UNKNOWN;
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle saved) {
        Context ctx = inflater.getContext();
        ContentResolver cr = ctx.getContentResolver();
        mSize = LoxyKeys.getInt(cr, LoxyKeys.LED_MATRIX_SIZE, 10) == 5 ? 5 : 10;
        load(cr);

        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = dp(ctx, 16);
        col.setPadding(pad, pad, pad, pad);

        // Top third: live playback preview (view only).
        mPlayer = new LedView(ctx, false);
        col.addView(mPlayer, new LinearLayout.LayoutParams(dp(ctx, 140), dp(ctx, 140)));
        mLabel = new TextView(ctx);
        mLabel.setGravity(Gravity.CENTER);
        mLabel.setPadding(0, dp(ctx, 8), 0, dp(ctx, 8));
        col.addView(mLabel);

        // Bottom two thirds: the editor and controls (thumb zone).
        mEditor = new LedView(ctx, true);
        int edge = Math.min(ctx.getResources().getDisplayMetrics().widthPixels - 2 * pad, dp(ctx, 360));
        col.addView(mEditor, new LinearLayout.LayoutParams(edge, edge));

        LinearLayout row = new LinearLayout(ctx);
        row.setGravity(Gravity.CENTER);
        row.addView(button(ctx, "◀", v -> select(mIndex - 1)));
        row.addView(button(ctx, getString(R.string.loxy_led_add_frame), v -> {
            mFrames.add(mIndex + 1, mFrames.get(mIndex).clone());
            select(mIndex + 1);
            save(cr);
        }));
        row.addView(button(ctx, getString(R.string.loxy_led_delete_frame), v -> {
            if (mFrames.size() > 1) {
                mFrames.remove(mIndex);
                select(Math.min(mIndex, mFrames.size() - 1));
                save(cr);
            }
        }));
        row.addView(button(ctx, getString(R.string.loxy_led_clear), v -> {
            mFrames.set(mIndex, new boolean[mSize * mSize]);
            select(mIndex);
            save(cr);
        }));
        row.addView(button(ctx, "▶", v -> select(mIndex + 1)));
        col.addView(row);

        mEditor.setOnCellChanged(() -> save(cr));
        select(0);
        return col;
    }

    @Override
    public void onResume() {
        super.onResume();
        mPlayStart = 0;
        Choreographer.getInstance().postFrameCallback(mPlayback);
    }

    @Override
    public void onPause() {
        super.onPause();
        Choreographer.getInstance().removeFrameCallback(mPlayback);
    }

    private void select(int index) {
        mIndex = Math.max(0, Math.min(mFrames.size() - 1, index));
        mEditor.setFrame(mFrames.get(mIndex));
        mLabel.setText(getString(R.string.loxy_led_frame, mIndex + 1, mFrames.size()));
    }

    private void load(ContentResolver cr) {
        mFrames.clear();
        String raw = Settings.Secure.getString(cr, LoxyKeys.LED_MATRIX_FRAMES);
        try {
            JSONArray arr = new JSONArray(raw == null ? "[]" : raw);
            for (int i = 0; i < arr.length(); i++) {
                String bits = arr.getString(i);
                if (bits.length() != mSize * mSize) continue;
                boolean[] f = new boolean[bits.length()];
                for (int k = 0; k < bits.length(); k++) f[k] = bits.charAt(k) == '1';
                mFrames.add(f);
            }
        } catch (JSONException ignored) {
            // start fresh
        }
        if (mFrames.isEmpty()) mFrames.add(smiley(mSize));
    }

    private void save(ContentResolver cr) {
        JSONArray arr = new JSONArray();
        for (boolean[] f : mFrames) {
            StringBuilder sb = new StringBuilder(f.length);
            for (boolean b : f) sb.append(b ? '1' : '0');
            arr.put(sb.toString());
        }
        Settings.Secure.putString(cr, LoxyKeys.LED_MATRIX_FRAMES, arr.toString());
        mLabel.setText(getString(R.string.loxy_led_frame, mIndex + 1, mFrames.size()));
    }

    /** Default frame: a smiley face. */
    private static boolean[] smiley(int n) {
        boolean[] f = new boolean[n * n];
        if (n == 5) {
            int[] on = {6, 8, 15, 19, 21, 22, 23};
            for (int i : on) f[i] = true;
        } else {
            int[][] pts = {{3, 2}, {3, 3}, {6, 2}, {6, 3}, {2, 6}, {7, 6}, {3, 7}, {4, 7}, {5, 7}, {6, 7}};
            for (int[] p : pts) f[p[1] * n + p[0]] = true;
        }
        return f;
    }

    private static Button button(Context ctx, String text, View.OnClickListener l) {
        Button b = new Button(ctx);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }

    private static int dp(Context ctx, int v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }

    /** Grid of round LEDs; editable when {@code editable}. */
    private class LedView extends View {
        private final boolean mEditable;
        private final Paint mOn = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mOff = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean[] mFrame;
        private Boolean mPaintValue;
        private Runnable mChanged;

        LedView(Context ctx, boolean editable) {
            super(ctx);
            mEditable = editable;
            mOn.setColor(0xFFF2F2F7);
            mOff.setColor(0xFF1C1C1E);
            setBackgroundColor(0xFF000000);
        }

        void setFrame(boolean[] frame) {
            mFrame = frame;
            invalidate();
        }

        void setOnCellChanged(Runnable r) {
            mChanged = r;
        }

        @Override
        protected void onDraw(Canvas c) {
            if (mFrame == null) return;
            float cell = Math.min(getWidth(), getHeight()) / (float) mSize;
            float r = cell * 0.38f;
            for (int y = 0; y < mSize; y++) {
                for (int x = 0; x < mSize; x++) {
                    c.drawCircle(x * cell + cell / 2, y * cell + cell / 2, r,
                            mFrame[y * mSize + x] ? mOn : mOff);
                }
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (!mEditable || mFrame == null) return false;
            float cell = Math.min(getWidth(), getHeight()) / (float) mSize;
            int x = (int) (e.getX() / cell), y = (int) (e.getY() / cell);
            if (x < 0 || y < 0 || x >= mSize || y >= mSize) return true;
            int i = y * mSize + x;
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                mPaintValue = !mFrame[i];
            }
            if (mPaintValue != null && mFrame[i] != mPaintValue) {
                mFrame[i] = mPaintValue;
                performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                invalidate();
            }
            if (e.getActionMasked() == MotionEvent.ACTION_UP && mChanged != null) {
                mPaintValue = null;
                mChanged.run();
            }
            return true;
        }
    }
}
