/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.Context;
import android.util.AttributeSet;

import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import com.android.settings.R;

/** Non-interactive live preview header shown at the top of Loxy UI pages. */
public class LoxyPreviewPreference extends Preference {
    private LoxyPreviewView mView;
    private String mPage;
    private java.util.Map<String, Object> mStaged;

    public LoxyPreviewPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        setLayoutResource(R.layout.loxy_preview_preference);
        setSelectable(false);
        setPersistent(false);
    }

    @Override
    public void onBindViewHolder(PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        holder.setDividerAllowedAbove(false);
        holder.setDividerAllowedBelow(false);
        mView = (LoxyPreviewView) holder.findViewById(R.id.loxy_preview);
        if (mView != null) {
            mView.setPage(mPage);
            mView.setStaged(mStaged);
            mView.refresh();
        }
    }

    public void refresh() {
        if (mView != null) mView.refresh();
    }

    /** Which Loxy UI page hosts this preview (the preview content depends on it). */
    public void setPage(String page) {
        mPage = page;
        if (mView != null) mView.setPage(page);
    }

    /** Values waiting for "Uygula"; shown in the preview before they are stored. */
    public void setStaged(java.util.Map<String, Object> staged) {
        mStaged = staged;
        if (mView != null) mView.setStaged(staged);
    }

    public void playTest() {
        if (mView != null) mView.playTest();
    }
}
