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

import android.content.Context;
import android.text.TextUtils;

import androidx.preference.Preference;
import androidx.preference.PreferenceScreen;

import com.android.settings.R;
import com.android.settings.core.BasePreferenceController;
import com.android.settings.core.SubSettingLauncher;
import com.android.settings.loxy.LoxyWallpaperFragment;
import com.android.settingslib.RestrictedTopLevelPreference;

/** This controller manages the wallpaper preference of the top level page. */
public class TopLevelWallpaperPreferenceController extends BasePreferenceController {
    private static final String TAG = "TopLevelWallpaperPreferenceController";

    public TopLevelWallpaperPreferenceController(Context context, String key) {
        super(context, key);
    }

    @Override
    public void displayPreference(PreferenceScreen screen) {
        super.displayPreference(screen);
        Preference preference = screen.findPreference(getPreferenceKey());
        updateTitle(preference);
    }

    private void updateTitle(Preference preference) {
        if (preference == null) return;
        preference.setTitle(getTitle());
    }

    public String getTitle() {
        return mContext.getString(R.string.lxs_page_loxy_page_wallpaper);
    }

    public String getComponentClassString() {
        return LoxyWallpaperFragment.class.getName();
    }

    @Override
    public int getAvailabilityStatus() {
        return AVAILABLE;
    }

    @Override
    public void updateState(Preference preference) {
        if (preference instanceof RestrictedTopLevelPreference) {
            ((RestrictedTopLevelPreference) preference).checkRestrictionAndSetDisabled(
                    android.os.UserManager.DISALLOW_SET_WALLPAPER);
        }
    }

    @Override
    public boolean handlePreferenceTreeClick(Preference preference) {
        if ( getPreferenceKey().equals(preference.getKey())) {
            new SubSettingLauncher(preference.getContext())
                    .setDestination(LoxyWallpaperFragment.class.getName())
                    .setTitleRes(R.string.lxs_page_loxy_page_wallpaper)
                    .setSourceMetricsCategory(getMetricsCategory())
                    .launch();
            return true;
        }
        return super.handlePreferenceTreeClick(preference);
    }

    public boolean areStylesAvailable() {
        return true;
    }
}
