/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy.ltd;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.UserHandle;
import android.os.UserManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import com.android.settings.R;
import com.loxy.common.LoxyDesign;

/**
 * Settings homepage profile card (LOXY_TASARIM_DILI.md §8b): the user's photo and name with
 * "accounts, users and backup" below; opens the accounts page. Sits in the homepage's first
 * group, so the grouped-list adapter gives it the Loxy card.
 */
public class LoxyProfilePreference extends Preference {

    public LoxyProfilePreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        setLayoutResource(R.layout.loxy_profile_card);
        setSummary(R.string.loxy_profile_summary);
        setIntent(new Intent(Settings.ACTION_SYNC_SETTINGS));
    }

    public LoxyProfilePreference(Context context) {
        this(context, null);
    }

    @Override
    public void onBindViewHolder(PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        Context ctx = getContext();
        UserManager um = ctx.getSystemService(UserManager.class);
        String name = null;
        Bitmap photo = null;
        try {
            if (um != null) {
                name = um.getUserName();
                photo = um.getUserIcon(UserHandle.myUserId());
            }
        } catch (RuntimeException ignored) {
            // permission or user state issue: fall back to initials
        }
        if (TextUtils.isEmpty(name)) name = ctx.getString(R.string.loxy_profile_default_name);
        TextView title = (TextView) holder.findViewById(android.R.id.title);
        if (title != null) {
            title.setText(name);
            title.setVisibility(android.view.View.VISIBLE);
        }
        ImageView avatar = (ImageView) holder.findViewById(R.id.loxy_profile_avatar);
        if (avatar != null) {
            avatar.setImageDrawable(photo != null
                    ? new BitmapDrawable(ctx.getResources(), photo)
                    : initials(ctx, name));
            avatar.setClipToOutline(true);
        }
    }

    /** A circle in the accent colour with the first letter of the name. */
    private static Drawable initials(Context ctx, String name) {
        int size = LoxyDesign.dpi(ctx, 56);
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(LoxyDesign.accent(ctx));
        c.drawCircle(size / 2f, size / 2f, size / 2f, p);
        p.setColor(0xFFFFFFFF);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(size * 0.42f);
        p.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        String letter = name.substring(0, 1).toUpperCase();
        Paint.FontMetrics fm = p.getFontMetrics();
        c.drawText(letter, size / 2f, size / 2f - (fm.ascent + fm.descent) / 2f, p);
        return new BitmapDrawable(ctx.getResources(), b);
    }
}
