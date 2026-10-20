/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy.ltd;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;

import androidx.preference.internal.PreferenceImageView;

/**
 * PreferenceImageView that strips colored background shapes and tints glyphs
 * on every Settings row automatically.
 */
@androidx.annotation.Keep
public class LoxyPreferenceImageView extends PreferenceImageView {
    public LoxyPreferenceImageView(Context context) {
        super(context);
    }

    public LoxyPreferenceImageView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public LoxyPreferenceImageView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    public void setImageDrawable(Drawable drawable) {
        super.setImageDrawable(drawable != null
                ? LoxyHomepageIcons.restyle(getContext(), drawable) : null);
    }
}
