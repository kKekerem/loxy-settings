/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.util.Log;

import com.android.settings.R;
import com.loxy.common.LoxyKeys;

import java.io.File;

/**
 * "Test" buttons of the Loxy UI pages (LOXY_TASARIM_DILI.md §8b): small, safe things happen for
 * real (a notification arrives, a sound plays); screen-off and boot effects only play in the
 * page preview.
 */
final class LoxyTests {
    private static final String TAG = "LoxyTests";
    private static final String CHANNEL = "loxy_test";
    private static final int NOTIFICATION_ID = 0x10C5;

    private LoxyTests() {}

    /** Posts a heads-up notification so the arrival animation, card style and edge light show. */
    static void postTestNotification(Context ctx) {
        try {
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            if (nm == null) return;
            NotificationChannel ch = new NotificationChannel(CHANNEL,
                    ctx.getString(R.string.loxy_test_channel), NotificationManager.IMPORTANCE_HIGH);
            nm.createNotificationChannel(ch);
            Notification n = new Notification.Builder(ctx, CHANNEL)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle(ctx.getString(R.string.loxy_test_notif_title))
                    .setContentText(ctx.getString(R.string.loxy_test_notif_text))
                    .setAutoCancel(true)
                    .build();
            nm.notify(NOTIFICATION_ID, n);
        } catch (RuntimeException e) {
            Log.w(TAG, "test notification failed", e);
        }
    }

    /** Plays the notification sound of the selected Loxy sound theme. */
    static void playSoundTheme(Context ctx) {
        String theme = LoxyKeys.getString(ctx.getContentResolver(), LoxyKeys.SOUND_THEME, "none");
        File f;
        if ("kristal".equals(theme) || "klasik".equals(theme) || "minimal".equals(theme)
                || "retro".equals(theme)) {
            String label = Character.toUpperCase(theme.charAt(0)) + theme.substring(1);
            f = new File("/product/media/audio/notifications/Loxy-" + label + ".wav");
        } else {
            // "Android varsayılanı": the product's own notification sound.
            String name = android.os.SystemProperties.get("ro.config.notification_sound", "");
            if (name.isEmpty()) return;
            f = new File("/product/media/audio/notifications/" + name);
        }
        if (!f.canRead()) return;
        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build());
            mp.setDataSource(f.getPath());
            mp.setOnCompletionListener(MediaPlayer::release);
            mp.prepare();
            mp.start();
        } catch (Exception e) {
            Log.w(TAG, "sound preview failed", e);
        }
    }
}
