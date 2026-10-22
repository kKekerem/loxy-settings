/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.settings.SettingsEnums;
import android.content.ContentResolver;
import android.content.Context;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;

import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;
import androidx.preference.SwitchPreferenceCompat;

import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * QuickStar equivalent: hide status bar icons one by one through AOSP's own hide list,
 * Settings.Secure "icon_blacklist" (SystemUI StatusBarIconController.ICON_HIDE_LIST, read by
 * StatusBarIconControllerImpl, ConnectivityRepository, BatteryMeterViewController and Clock).
 * Slot names are the framework's config_statusBarIcons strings (frameworks/base core/res
 * config.xml status_bar_*), plus "clock".
 */
public class LoxyStatusIconsFragment extends SettingsPreferenceFragment {
    /** SystemUI StatusBarIconController.ICON_HIDE_LIST. */
    static final String ICON_HIDE_LIST = "icon_blacklist";
    /** SystemUI config_statusBarIconsToExclude: the list used while the key is unset. */
    static final String DEFAULT_HIDDEN = "rotate,headset";

    /** {slot, label string, icon drawable}; groups: connectivity, then state. */
    private static final Object[][] CONNECTIVITY = {
        {"wifi", R.string.loxy_gl_slot_wifi, R.drawable.ic_wifi_signal_4},
        {"mobile", R.string.loxy_gl_slot_mobile, R.drawable.ic_settings_cellular},
        {"airplane", R.string.loxy_gl_slot_airplane, R.drawable.ic_airplanemode_active},
        {"bluetooth", R.string.loxy_gl_slot_bluetooth, R.drawable.ic_settings_bluetooth},
        {"ethernet", R.string.loxy_gl_slot_ethernet, R.drawable.ic_settings_ethernet},
        {"vpn", R.string.loxy_gl_slot_vpn, R.drawable.ic_vpn_key},
        {"hotspot", R.string.loxy_gl_slot_hotspot, R.drawable.ic_hotspot},
        {"nfc", R.string.loxy_gl_slot_nfc, R.drawable.ic_nfc},
        {"cast", R.string.loxy_gl_slot_cast, R.drawable.ic_cast_24dp},
        {"data_saver", R.string.loxy_gl_slot_data_saver, R.drawable.ic_data_saver},
        {"satellite", R.string.loxy_gl_slot_satellite, R.drawable.ic_satellite_alt_24px},
        {"call_strength", R.string.loxy_gl_slot_call_strength, R.drawable.ic_phone},
        {"no_calling", R.string.loxy_gl_slot_no_calling, R.drawable.ic_phone},
    };
    private static final Object[][] STATE = {
        {"clock", R.string.loxy_gl_slot_clock, R.drawable.ic_settings_date_time},
        {"battery", R.string.loxy_gl_slot_battery, R.drawable.ic_battery_full},
        {"alarm_clock", R.string.loxy_gl_slot_alarm_clock, R.drawable.ic_audio_calls_and_alarms},
        {"zen", R.string.loxy_gl_slot_zen, R.drawable.ic_suggestion_dnd},
        {"volume", R.string.loxy_gl_slot_volume, R.drawable.ic_volume_ringer_vibrate},
        {"mute", R.string.loxy_gl_slot_mute, R.drawable.ic_ring_volume_off},
        {"location", R.string.loxy_gl_slot_location, R.drawable.ic_settings_location},
        {"rotate", R.string.loxy_gl_slot_rotate, R.drawable.ic_screen_rotation},
        {"headset", R.string.loxy_gl_slot_headset, R.drawable.ic_devices_other},
        {"speakerphone", R.string.loxy_gl_slot_speakerphone, R.drawable.ic_volume_up_24dp},
        {"screen_record", R.string.loxy_gl_slot_screen_record, R.drawable.ic_settings_display},
        {"connected_display", R.string.loxy_gl_slot_connected_display, R.drawable.ic_settings_display},
        {"managed_profile", R.string.loxy_gl_slot_managed_profile, R.drawable.ic_signal_workmode_enable},
        {"sync_active", R.string.loxy_gl_slot_sync_active, R.drawable.ic_sync},
        {"sync_failing", R.string.loxy_gl_slot_sync_failing, R.drawable.ic_sync_problem_24dp},
        {"ime", R.string.loxy_gl_slot_ime, R.drawable.ic_settings_keyboards},
        {"camera", R.string.loxy_gl_slot_camera, R.drawable.ic_settings_camera},
        {"microphone", R.string.loxy_gl_slot_microphone, R.drawable.ic_settings_mic},
        {"sensors_off", R.string.loxy_gl_slot_sensors_off, R.drawable.ic_location_blocked},
    };

    /** Slots drawn in the preview's status bar, right to left. */
    static final String[] PREVIEW_ORDER = {
        "battery", "wifi", "mobile", "airplane", "ethernet", "vpn", "bluetooth", "hotspot",
        "data_saver", "location", "zen", "volume", "mute", "alarm_clock", "cast", "nfc",
        "rotate", "headset",
    };

    static int iconFor(String slot) {
        for (Object[][] group : new Object[][][] {CONNECTIVITY, STATE}) {
            for (Object[] row : group) {
                if (row[0].equals(slot)) return (Integer) row[2];
            }
        }
        return 0;
    }

    private LoxyPreviewPreference mPreview;

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.PAGE_UNKNOWN;
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        Context ctx = getPrefContext();
        PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(ctx);
        setPreferenceScreen(screen);
        mPreview = new LoxyPreviewPreference(ctx, null);
        mPreview.setKey("loxy_preview");
        mPreview.setPage(LoxyScenes.PAGE_STATUS_ICONS);
        screen.addPreference(mPreview);
        addGroup(screen, ctx, R.string.loxy_gl_sb_group_connectivity, CONNECTIVITY);
        addGroup(screen, ctx, R.string.loxy_gl_sb_group_state, STATE);
    }

    private void addGroup(PreferenceScreen screen, Context ctx, int title, Object[][] rows) {
        PreferenceCategory cat = new PreferenceCategory(ctx);
        cat.setTitle(title);
        screen.addPreference(cat);
        Set<String> hidden = hidden(ctx.getContentResolver());
        for (Object[] row : rows) {
            final String slot = (String) row[0];
            SwitchPreferenceCompat p = new SwitchPreferenceCompat(ctx);
            p.setPersistent(false);
            p.setKey("loxy_sb_slot_" + slot);
            p.setTitle((Integer) row[1]);
            p.setIcon((Integer) row[2]);
            p.setChecked(!hidden.contains(slot));
            p.setOnPreferenceChangeListener((pref, value) -> {
                setHidden(ctx.getContentResolver(), slot, !((Boolean) value));
                if (mPreview != null) mPreview.refresh();
                return true;
            });
            cat.addPreference(p);
        }
    }

    static Set<String> hidden(ContentResolver cr) {
        String raw = Settings.Secure.getString(cr, ICON_HIDE_LIST);
        Set<String> out = new LinkedHashSet<>();
        for (String s : (raw != null ? raw : DEFAULT_HIDDEN).split(",")) {
            if (!TextUtils.isEmpty(s.trim())) out.add(s.trim());
        }
        return out;
    }

    static void setHidden(ContentResolver cr, String slot, boolean hide) {
        Set<String> set = hidden(cr);
        if (hide) set.add(slot); else set.remove(slot);
        List<String> list = new ArrayList<>(set);
        // An empty string (not null) keeps SystemUI from falling back to its default list.
        Settings.Secure.putString(cr, ICON_HIDE_LIST, TextUtils.join(",", list));
    }
}
