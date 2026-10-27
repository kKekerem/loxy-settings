/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.Context;
import android.util.AttributeSet;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import com.android.settings.R;
import com.loxy.common.LoxyDesign;

/**
 * Header of "Kilit ekranı ve saat": the REAL lock screen ({@link LoxyLockPreviewView}, rendered
 * by SystemUI) instead of a drawn phone. What changes here is what the lock screen shows.
 */
public class LoxyLockPreviewPreference extends Preference {
    private FrameLayout mFrame;

    public LoxyLockPreviewPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        setLayoutResource(R.layout.loxy_lock_preview);
        setSelectable(false);
        setPersistent(false);
    }

    @Override
    public void onBindViewHolder(PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        holder.setDividerAllowedAbove(false);
        holder.setDividerAllowedBelow(false);
        FrameLayout frame = (FrameLayout) holder.findViewById(R.id.loxy_lock_preview_frame);
        if (frame == null || frame == mFrame) return;
        mFrame = frame;
        Context ctx = getContext();
        int h = Math.round(Math.min(LoxyDesign.dp(ctx, 420),
                ctx.getResources().getDisplayMetrics().heightPixels * 0.46f));
        LoxyLockPreviewView preview = new LoxyLockPreviewView(ctx, h);
        frame.removeAllViews();
        ViewGroup.LayoutParams lp = frame.getLayoutParams();
        lp.width = preview.previewWidth();
        lp.height = preview.previewHeight();
        frame.setLayoutParams(lp);
        frame.addView(preview, new FrameLayout.LayoutParams(preview.previewWidth(),
                preview.previewHeight()));
    }
}
