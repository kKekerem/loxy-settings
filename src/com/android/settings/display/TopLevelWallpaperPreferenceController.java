/*
 * Copyright (C) 2020 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.settings.display;

import static android.os.UserManager.DISALLOW_SET_WALLPAPER;

import android.content.Context;

import androidx.preference.Preference;
import androidx.preference.PreferenceScreen;

import com.android.settings.R;
import com.android.settings.core.BasePreferenceController;
import com.android.settings.core.SubSettingLauncher;
import com.android.settings.loxy.LoxyWallpaperFragment;
import com.android.settingslib.RestrictedTopLevelPreference;

/**
 * This controller manages the wallpaper preference of the top level page.
 *
 * <p>Loxy: the row opens the Loxy wallpaper page (LoxyWallpaperFragment) inside Settings
 * instead of an external picker activity, so it is always available. The device-admin
 * restriction check is the AOSP one.
 */
public class TopLevelWallpaperPreferenceController extends BasePreferenceController {
    private static final String TAG = "TopLevelWallpaperPreferenceController";

    public TopLevelWallpaperPreferenceController(Context context, String key) {
        super(context, key);
    }

    @Override
    public void displayPreference(PreferenceScreen screen) {
        super.displayPreference(screen);
        Preference preference = screen.findPreference(getPreferenceKey());
        if (preference != null) {
            preference.setTitle(getTitle());
        }
    }

    public String getTitle() {
        return mContext.getString(R.string.lxs_page_loxy_page_wallpaper);
    }

    public String getComponentClassString() {
        return LoxyWallpaperFragment.class.getName();
    }

    @Override
    public int getAvailabilityStatus() {
        return AVAILABLE_UNSEARCHABLE;
    }

    @Override
    public void updateState(Preference preference) {
        if (preference instanceof RestrictedTopLevelPreference) {
            disablePreferenceIfManaged((RestrictedTopLevelPreference) preference);
        }
    }

    @Override
    public boolean handlePreferenceTreeClick(Preference preference) {
        if (getPreferenceKey().equals(preference.getKey())) {
            new SubSettingLauncher(preference.getContext())
                    .setDestination(LoxyWallpaperFragment.class.getName())
                    .setTitleRes(R.string.lxs_page_loxy_page_wallpaper)
                    .setSourceMetricsCategory(getMetricsCategory())
                    .launch();
            return true;
        }
        return super.handlePreferenceTreeClick(preference);
    }

    /** Styles live on the Loxy wallpaper page, so they are always available. */
    public boolean areStylesAvailable() {
        return true;
    }

    private void disablePreferenceIfManaged(RestrictedTopLevelPreference pref) {
        pref.checkRestrictionAndSetDisabled(DISALLOW_SET_WALLPAPER);
    }
}
