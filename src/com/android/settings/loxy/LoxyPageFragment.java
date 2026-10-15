/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.Activity;
import android.app.settings.SettingsEnums;
import android.content.ContentResolver;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Toast;

import androidx.preference.Preference;

import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;
import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxyMaterial;

import java.util.HashMap;
import java.util.Map;

/**
 * Generic Loxy UI page. The page XML is chosen with the "loxy_page" argument
 * (set from <extra> in the parent XML). All preferences persist through
 * {@link LoxySecureDataStore}; "loxy_action_*" preferences run actions.
 */
public class LoxyPageFragment extends SettingsPreferenceFragment
        implements LoxySecureDataStore.Listener {
    public static final String ARG_PAGE = "loxy_page";

    private static final int REQ_BOOTANIM = 4101;
    private static final String SERVICES_PKG = "com.loxy.services";
    private static final String ACTION_IMPORT = "com.loxy.services.action.IMPORT_BOOTANIM";
    private static final String ACTION_RESET = "com.loxy.services.action.RESET_BOOTANIM";

    private static final Map<String, Integer> PAGES = new HashMap<>();
    static {
        PAGES.put("loxy_ui_main", R.xml.loxy_ui_main);
        PAGES.put("loxy_page_appearance", R.xml.loxy_page_appearance);
        PAGES.put("loxy_page_materials", R.xml.loxy_page_materials);
        PAGES.put("loxy_page_display", R.xml.loxy_page_display);
        PAGES.put("loxy_page_lockscreen", R.xml.loxy_page_lockscreen);
        PAGES.put("loxy_page_aod", R.xml.loxy_page_aod);
        PAGES.put("loxy_page_home", R.xml.loxy_page_home);
        PAGES.put("loxy_page_icons", R.xml.loxy_page_icons);
        PAGES.put("loxy_page_notifications", R.xml.loxy_page_notifications);
        PAGES.put("loxy_page_statusbar", R.xml.loxy_page_statusbar);
        PAGES.put("loxy_page_island", R.xml.loxy_page_island);
        PAGES.put("loxy_page_volume_power", R.xml.loxy_page_volume_power);
        PAGES.put("loxy_page_motion", R.xml.loxy_page_motion);
        PAGES.put("loxy_page_boot", R.xml.loxy_page_boot);
        PAGES.put("loxy_page_wallpaper", R.xml.loxy_page_wallpaper);
        PAGES.put("loxy_page_sound", R.xml.loxy_page_sound);
        PAGES.put("loxy_page_performance", R.xml.loxy_page_performance);
    }

    private LoxySecureDataStore mStore;

    protected String defaultPage() {
        return "loxy_ui_main";
    }

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.PAGE_UNKNOWN;
    }

    @Override
    protected int getPreferenceScreenResId() {
        Bundle args = getArguments();
        String page = args != null ? args.getString(ARG_PAGE) : null;
        Integer id = PAGES.get(page != null ? page : defaultPage());
        return id != null ? id : R.xml.loxy_ui_main;
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        mStore = new LoxySecureDataStore(getContext().getContentResolver());
        mStore.setListener(this);
        getPreferenceManager().setPreferenceDataStore(mStore);
        super.onCreatePreferences(savedInstanceState, rootKey);
    }

    @Override
    public void onLoxyValueChanged(String key) {
        Preference preview = findPreference("loxy_preview");
        if (preview instanceof LoxyPreviewPreference) {
            ((LoxyPreviewPreference) preview).refresh();
        }
    }

    @Override
    public boolean onPreferenceTreeClick(Preference preference) {
        String key = preference.getKey();
        if (key != null && key.startsWith("loxy_action_")) {
            runAction(key);
            return true;
        }
        return super.onPreferenceTreeClick(preference);
    }

    private void runAction(String key) {
        final ContentResolver cr = getContext().getContentResolver();
        switch (key) {
            case "loxy_action_bootanim_import": {
                Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("*/*")
                        .putExtra(Intent.EXTRA_MIME_TYPES,
                                new String[] {"application/zip", "video/*"});
                startActivityForResult(pick, REQ_BOOTANIM);
                break;
            }
            case "loxy_action_bootanim_reset":
                sendToServices(new Intent(ACTION_RESET));
                toast(R.string.loxy_bootanim_reset_done);
                break;
            case "loxy_action_bootanim_preview":
                LoxyBootAnimPreviewDialog.show(getContext());
                break;
            case "loxy_action_preset_loxy":
                LoxyPresets.apply(cr, LoxyPresets.LOXY);
                break;
            case "loxy_action_preset_ios":
                LoxyPresets.apply(cr, LoxyPresets.IOS);
                break;
            case "loxy_action_preset_oneui":
                LoxyPresets.apply(cr, LoxyPresets.ONEUI);
                break;
            case "loxy_action_preset_pixel":
                LoxyPresets.apply(cr, LoxyPresets.PIXEL);
                break;
            case "loxy_action_preset_nothing":
                LoxyPresets.apply(cr, LoxyPresets.NOTHING);
                break;
            case "loxy_action_reset_all":
                LoxyPresets.resetAll(cr);
                break;
            case "loxy_action_materials_all_glass":
                for (String s : LoxyMaterial.SURFACES) {
                    Settings.Secure.putInt(cr, LoxyKeys.MATERIAL_PREFIX + s, LoxyMaterial.GLASS);
                }
                break;
            case "loxy_action_materials_all_opaque":
                for (String s : LoxyMaterial.SURFACES) {
                    Settings.Secure.putInt(cr, LoxyKeys.MATERIAL_PREFIX + s, LoxyMaterial.OPAQUE);
                }
                break;
            default:
                return;
        }
        if (key.startsWith("loxy_action_preset_") || key.startsWith("loxy_action_materials_")
                || key.equals("loxy_action_reset_all")) {
            toast(R.string.loxy_preset_applied);
            // Re-inflate so every control shows the new values.
            getPreferenceScreen().removeAll();
            addPreferencesFromResource(getPreferenceScreenResId());
            onLoxyValueChanged(key);
        }
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_BOOTANIM && resultCode == Activity.RESULT_OK && data != null
                && data.getData() != null) {
            Uri uri = data.getData();
            sendToServices(new Intent(ACTION_IMPORT).setData(uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            toast(R.string.loxy_bootanim_import_started);
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    private void sendToServices(Intent intent) {
        intent.setPackage(SERVICES_PKG);
        getContext().sendBroadcast(intent);
    }

    private void toast(int res) {
        Toast.makeText(getContext(), res, Toast.LENGTH_SHORT).show();
    }
}
