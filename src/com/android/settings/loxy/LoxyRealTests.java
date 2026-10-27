/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.StatusBarManager;
import android.content.Context;
import android.media.AudioManager;
import android.os.PowerManager;
import android.os.RemoteException;
import android.os.SystemClock;
import android.util.Log;
import android.view.WindowManagerGlobal;

/**
 * "Dene" actions of the lock screen, AOD, motion, panel and volume / power pages: each one
 * makes the system itself show the real thing with the current settings, nothing is drawn by
 * Settings (Settings runs as the system uid, which holds every permission used here).
 */
final class LoxyRealTests {
    private static final String TAG = "LoxyRealTests";

    private LoxyRealTests() {}

    /**
     * Turns the screen off as the power key does: the screen-off animation plays, then the AOD
     * (or a dark screen); waking shows the lock screen with its clock, the screen-on animation,
     * and unlocking plays the unlock, fingerprint and face effects.
     */
    static void screenOff(Context ctx) {
        try {
            ctx.getSystemService(PowerManager.class).goToSleep(SystemClock.uptimeMillis());
        } catch (RuntimeException e) {
            Log.w(TAG, "goToSleep failed", e);
        }
    }

    /** Shows SystemUI's volume panel (position, mixer, material) without changing a level. */
    static void showVolumePanel(Context ctx) {
        AudioManager am = ctx.getSystemService(AudioManager.class);
        if (am == null) return;
        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_SAME,
                AudioManager.FLAG_SHOW_UI);
    }

    /** Opens the power menu, the same as a long press on the power key. */
    static void showPowerMenu() {
        try {
            WindowManagerGlobal.getWindowManagerService().showGlobalActions();
        } catch (RemoteException | RuntimeException e) {
            Log.w(TAG, "showGlobalActions failed", e);
        }
    }

    /** Pulls down the notification shade with the quick settings. */
    static void expandQuickSettings(Context ctx) {
        StatusBarManager sbm = ctx.getSystemService(StatusBarManager.class);
        if (sbm != null) sbm.expandSettingsPanel();
    }
}
