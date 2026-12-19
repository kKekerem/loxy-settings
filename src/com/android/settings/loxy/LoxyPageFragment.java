/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.Activity;
import android.app.settings.SettingsEnums;
import android.content.ContentResolver;
import android.content.Context;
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
 *
 * <p>Structure (LOXY_TASARIM_DILI.md §8b): loxy_ui_main lists 6 categories
 * (loxy_cat_*), each category lists its pages (loxy_page_*). Every page has a
 * page-specific preview on top and a "Test" action; with loxy_apply_mode =
 * button, changes wait for the page's "Uygula" action.
 */
public class LoxyPageFragment extends SettingsPreferenceFragment
        implements LoxySecureDataStore.Listener {
    public static final String ARG_PAGE = "loxy_page";

    private static final int REQ_BOOTANIM = 4101;
    private static final String SERVICES_PKG = "com.loxy.services";
    private static final String ACTION_IMPORT = "com.loxy.services.action.IMPORT_BOOTANIM";
    private static final String ACTION_RESET = "com.loxy.services.action.RESET_BOOTANIM";

    private static final String KEY_PREVIEW = "loxy_preview";
    private static final String KEY_APPLY_CAT = "lxcat_apply";
    private static final String KEY_APPLY = "loxy_action_apply";

    private static final Map<String, Integer> PAGES = new HashMap<>();
    static {
        PAGES.put("loxy_ui_main", R.xml.loxy_ui_main);
        // Categories
        PAGES.put("loxy_cat_look", R.xml.loxy_cat_look);
        PAGES.put("loxy_cat_screens", R.xml.loxy_cat_screens);
        PAGES.put("loxy_cat_panels", R.xml.loxy_cat_panels);
        PAGES.put("loxy_cat_motion", R.xml.loxy_cat_motion);
        PAGES.put("loxy_cat_system", R.xml.loxy_cat_system);
        // Pages
        PAGES.put("loxy_page_appearance", R.xml.loxy_page_appearance);
        PAGES.put("loxy_page_materials", R.xml.loxy_page_materials);
        PAGES.put("loxy_page_display", R.xml.loxy_page_display);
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
        PAGES.put("loxy_page_keyboard", R.xml.loxy_page_keyboard);
        PAGES.put("loxy_page_performance", R.xml.loxy_page_performance);
        PAGES.put("loxy_page_motion_tune", R.xml.loxy_page_motion_tune);
        PAGES.put("loxy_page_navigation", R.xml.loxy_page_navigation);
        PAGES.put("loxy_page_back_tap", R.xml.loxy_page_back_tap);
        PAGES.put("loxy_page_multiwindow", R.xml.loxy_page_multiwindow);
        PAGES.put("loxy_page_log", R.xml.loxy_page_log);
        PAGES.put("loxy_page_cove", R.xml.loxy_page_cove); // item 222
    }

    /** Places of the system glass (com.android.internal.loxy.LoxyMaterial.PLACES). */
    private static final String[] CAM_PLACES = {
            "kilit_saat",
            "kilit_dugme",
            "medya_kontrol",
            "tutamak",
            "dock",
            "klasor",
            "sekme_cubugu",
            "arama",
            "dugme",
            "ses_paneli",
            "denetim_merkezi",
            "widget",
            "bildirim",
            "menu",
            "popover",
            "alt_sayfa",
            "uyari",
            "klavye",
    };

    /** §1.3 glass detail keys ("Cam ayrıntılarını sıfırla" clears them). */
    private static final String[] ICON_GLASS_KEYS = {
        LoxyKeys.ICON_GLASS, LoxyKeys.ICON_SPECULAR, LoxyKeys.ICON_HL_TOP,
        LoxyKeys.ICON_HL_BOTTOM, LoxyKeys.ICON_EDGE_DEF, LoxyKeys.ICON_REFRACTION,
        LoxyKeys.ICON_REFR_HEIGHT, LoxyKeys.ICON_DISPERSION, LoxyKeys.ICON_TRANSLUCENCY,
        LoxyKeys.ICON_FROST, LoxyKeys.ICON_SHADOW, LoxyKeys.ICON_SHADOW_AMT,
        LoxyKeys.ICON_DEPTH, LoxyKeys.ICON_LIGHT_ANGLE, LoxyKeys.ICON_TILT,
    };

    /** §2.2 tuning keys ("İnce ayarı sıfırla" clears them). */
    private static final String[] MOTION_TUNE_KEYS = {
        LoxyKeys.MOTION_SPEED, LoxyKeys.MOTION_BOUNCE, LoxyKeys.MOTION_MOVE_DAMPING,
        LoxyKeys.MOTION_MOVE_STIFFNESS, LoxyKeys.MOTION_SCALE_DAMPING,
        LoxyKeys.MOTION_SCALE_STIFFNESS, LoxyKeys.MOTION_WALL_SCALE, LoxyKeys.MOTION_HOME_SCALE,
        LoxyKeys.MOTION_CORNER, LoxyKeys.MOTION_ICON_BLUR, LoxyKeys.MOTION_WALL_BLUR,
        LoxyKeys.MOTION_BLUR_LEVEL,
    };

    private LoxySecureDataStore mStore;

    protected String defaultPage() {
        return "loxy_ui_main";
    }

    private String currentPage() {
        Bundle args = getArguments();
        String page = args != null ? args.getString(ARG_PAGE) : null;
        if (page == null && getActivity() != null && getActivity().getIntent() != null) {
            page = getActivity().getIntent().getStringExtra(ARG_PAGE);
        }
        return page != null && PAGES.containsKey(page) ? page : defaultPage();
    }

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.PAGE_UNKNOWN;
    }

    @Override
    protected int getPreferenceScreenResId() {
        Integer id = PAGES.get(currentPage());
        return id != null ? id : R.xml.loxy_ui_main;
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        mStore = new LoxySecureDataStore(getContext().getContentResolver());
        mStore.setListener(this);
        getPreferenceManager().setPreferenceDataStore(mStore);
        super.onCreatePreferences(savedInstanceState, rootKey);
        onScreenInflated();
    }

    /** Wires the page preview and the "Uygula" row after (re)inflating the XML. */
    private void onScreenInflated() {
        Preference preview = findPreference(KEY_PREVIEW);
        if (preview instanceof LoxyPreviewPreference) {
            ((LoxyPreviewPreference) preview).setPage(currentPage());
            ((LoxyPreviewPreference) preview).setStaged(mStore.stagedValues());
        }
        updateApplyRow();
        updateRelevance();
        LoxyLockPage.update(this, currentPage());
    }

    @Override
    public void onLoxyValueChanged(String key) {
        Preference preview = findPreference(KEY_PREVIEW);
        if (preview instanceof LoxyPreviewPreference) {
            ((LoxyPreviewPreference) preview).refresh();
        }
        updateApplyRow();
        updateRelevance();
        applyComponentVariant(key);
        if (LoxyLockPage.affects(key)) LoxyLockPage.update(this, currentPage());
    }

    /**
     * Options that only change something in some states are greyed out in the others, so no
     * control on a page is a dead switch (user decision 27 Oct).
     */
    private void updateRelevance() {
        if (mStore == null) return;
        // Icon colour roles: Pixel, tinted, duo and trio paint with them; detail is trio only.
        String mode = mStore.getString(LoxyKeys.ICON_MODE, "duo");
        boolean roles = "pixel".equals(mode) || "tinted".equals(mode) || "duo".equals(mode)
                || "trio".equals(mode);
        enable(LoxyKeys.ICON_COLOR_BG, roles);
        enable(LoxyKeys.ICON_COLOR_GLYPH, roles);
        enable(LoxyKeys.ICON_COLOR_DETAIL, "trio".equals(mode));
        // The dock material only shows when the dock has a background.
        enable(LoxyKeys.MATERIAL_PREFIX + com.loxy.common.LoxyMaterial.DOCK,
                !"none".equals(mStore.getString(LoxyKeys.DOCK_STYLE, "none")));
        filterResolutions();
    }

    /**
     * Resolution presets at or above the panel's own width would do nothing (LoxyServices'
     * ScaleController never renders above the panel): only the real choices are offered.
     */
    private void filterResolutions() {
        Preference p = findPreference(LoxyKeys.RESOLUTION);
        if (!(p instanceof androidx.preference.ListPreference) || getContext() == null) return;
        android.view.Display d = getContext().getDisplay();
        if (d == null) return;
        android.view.Display.Mode m = d.getMode();
        int panel = Math.min(m.getPhysicalWidth(), m.getPhysicalHeight());
        androidx.preference.ListPreference list = (androidx.preference.ListPreference) p;
        CharSequence[] names = list.getEntries();
        CharSequence[] values = list.getEntryValues();
        if (names == null || values == null) return;
        java.util.List<CharSequence> keptNames = new java.util.ArrayList<>();
        java.util.List<CharSequence> keptValues = new java.util.ArrayList<>();
        for (int i = 0; i < values.length; i++) {
            int width = resolutionWidth(String.valueOf(values[i]));
            if (width == 0 || width < panel) {
                keptNames.add(names[i]);
                keptValues.add(values[i]);
            }
        }
        list.setEntries(keptNames.toArray(new CharSequence[0]));
        list.setEntryValues(keptValues.toArray(new CharSequence[0]));
        p.setVisible(keptValues.size() > 1);
    }

    private static int resolutionWidth(String value) {
        switch (value) {
            case "qhd": return 1440;
            case "fhd": return 1080;
            case "hd": return 720;
            default: return 0; // native
        }
    }

    private void enable(String key, boolean enabled) {
        Preference p = findPreference(key);
        if (p != null) p.setEnabled(enabled);
    }

    /**
     * Component variants reach the rest of Settings right away: sliders re-bind with the new
     * style; the switch style is a theme overlay, so the activity is recreated (only once the
     * value is really stored, not while it waits for "Uygula").
     */
    private void applyComponentVariant(String key) {
        if (getActivity() == null || mStore == null) return;
        boolean commit = LoxyKeys.APPLY_MODE.equals(key);
        boolean staged = mStore.stagedValues().containsKey(key);
        if (LoxyKeys.SLIDER_STYLE.equals(key) || commit) {
            if (getListView() != null && getListView().getAdapter() != null) {
                getListView().getAdapter().notifyDataSetChanged();
            }
        }
        if ((LoxyKeys.SWITCH_STYLE.equals(key) && !staged) || commit) {
            String now = LoxyKeys.getString(getContext().getContentResolver(),
                    LoxyKeys.SWITCH_STYLE, com.loxy.common.LoxyDesign.SWITCH_STYLE_M3);
            if (!now.equals(mAppliedSwitchStyle)) {
                mAppliedSwitchStyle = now;
                getActivity().recreate();
            }
        }
    }

    private String mAppliedSwitchStyle;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mAppliedSwitchStyle = LoxyKeys.getString(getContext().getContentResolver(),
                LoxyKeys.SWITCH_STYLE, com.loxy.common.LoxyDesign.SWITCH_STYLE_M3);
    }

    /** "Uygula" only exists in button mode and is enabled while something waits. */
    private void updateApplyRow() {
        Preference cat = findPreference(KEY_APPLY_CAT);
        if (cat == null || getContext() == null) return;
        // Item 21 (11 Nov): every setting applies at once; a phone left in the old button mode
        // must not keep showing an "Uygula" row that does nothing.
        if ("button".equals(LoxyKeys.getString(getContext().getContentResolver(),
                LoxyKeys.APPLY_MODE, "instant"))) {
            android.provider.Settings.Secure.putString(getContext().getContentResolver(),
                    LoxyKeys.APPLY_MODE, "instant");
        }
        cat.setVisible(false);
        Preference apply = findPreference(KEY_APPLY);
        if (apply != null) apply.setEnabled(mStore != null && mStore.hasStaged());
    }

    @Override
    public void onDestroy() {
        // Staged values live only in this page's store; say so when they are dropped.
        if (mStore != null && mStore.hasStaged() && getActivity() != null
                && !getActivity().isChangingConfigurations()) {
            Context app = getContext().getApplicationContext();
            Toast.makeText(app, R.string.loxy_apply_discarded, Toast.LENGTH_SHORT).show();
            mStore.discardStaged();
        }
        super.onDestroy();
    }

    @Override
    public boolean onPreferenceTreeClick(Preference preference) {
        String key = preference.getKey();
        if (key != null && key.startsWith("loxy_action_")) {
            runAction(key);
            return true;
        }
        try {
            return super.onPreferenceTreeClick(preference);
        } catch (RuntimeException e) {
            return true;
        }
    }

    private void runAction(String key) {
        final ContentResolver cr = getContext().getContentResolver();
        switch (key) {
            // ---- Test buttons: small things happen for real, big ones in the preview
            case "loxy_action_test_notification":
                LoxyTests.postTestNotification(getContext());
                return;
            case "loxy_action_test_sound":
                LoxyTests.playSoundTheme(getContext());
                return;
            // The system itself shows the real thing (LoxyRealTests).
            case "loxy_action_screen_off":
                LoxyRealTests.screenOff(getContext());
                return;
            case "loxy_action_show_volume":
                LoxyRealTests.showVolumePanel(getContext());
                return;
            case "loxy_action_show_power":
                LoxyRealTests.showPowerMenu();
                return;
            case "loxy_action_show_qs":
                LoxyRealTests.expandQuickSettings(getContext());
                return;
            case "loxy_action_test_preview": {
                Preference preview = findPreference(KEY_PREVIEW);
                if (preview instanceof LoxyPreviewPreference) {
                    ((LoxyPreviewPreference) preview).playTest();
                }
                return;
            }
            // ---- Apply mode = button
            case KEY_APPLY:
                if (mStore.commitStaged() > 0) {
                    toast(R.string.loxy_preset_applied);
                } else {
                    toast(R.string.loxy_apply_nothing);
                }
                updateApplyRow();
                return;
            // ---- Boot animation
            case "loxy_action_bootanim_import": {
                Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("*/*")
                        .putExtra(Intent.EXTRA_MIME_TYPES,
                                new String[] {"application/zip", "video/*"});
                startActivityForResult(pick, REQ_BOOTANIM);
                return;
            }
            case "loxy_action_bootanim_reset":
                sendToServices(new Intent(ACTION_RESET));
                toast(R.string.loxy_bootanim_reset_done);
                return;
            case "loxy_action_bootanim_preview":
                LoxyBootAnimPreviewDialog.show(getContext());
                return;
            // ---- Bulk changes: write at once, then re-inflate so controls show them
            case "loxy_action_reset_all":
                mStore.discardStaged();
                LoxyPresets.resetAll(cr);
                break;
            case "loxy_action_materials_all_glass":
                // every place back to its own kind (an unset key = the place's default kind), the panel
                // backgrounds glass
                for (String p : CAM_PLACES) Settings.Secure.putString(cr, "loxy_cam_yer_" + p, null);
                Settings.Secure.putInt(cr, LoxyKeys.MATERIAL_PREFIX + LoxyMaterial.SHADE, LoxyMaterial.GLASS);
                Settings.Secure.putInt(cr, LoxyKeys.MATERIAL_PREFIX + LoxyMaterial.DRAWER, LoxyMaterial.GLASS);
                break;
            case "loxy_action_materials_all_opaque":
                for (String p : CAM_PLACES) Settings.Secure.putInt(cr, "loxy_cam_yer_" + p, 0);
                Settings.Secure.putInt(cr, LoxyKeys.MATERIAL_PREFIX + LoxyMaterial.SHADE, LoxyMaterial.OPAQUE);
                Settings.Secure.putInt(cr, LoxyKeys.MATERIAL_PREFIX + LoxyMaterial.DRAWER, LoxyMaterial.OPAQUE);
                break;
            // ---- Section resets: unset keys = the documented defaults (renderers' own)
            case "loxy_action_icon_glass_reset":
                mStore.discardStaged(ICON_GLASS_KEYS);
                for (String k : ICON_GLASS_KEYS) Settings.Secure.putString(cr, k, null);
                break;
            case "loxy_action_cam_reset": {
                // the system glass back to its defaults (LoxyMaterial: an unset key = the default)
                String[] cam = {
                        "loxy_cam_bulaniklik_seffaf",
                        "loxy_cam_ton_seffaf",
                        "loxy_cam_bulaniklik_hafif",
                        "loxy_cam_ton_hafif",
                        "loxy_cam_bulaniklik_yogun",
                        "loxy_cam_ton_yogun",
                        "loxy_cam_yer_kilit_saat",
                        "loxy_cam_yer_kilit_dugme",
                        "loxy_cam_yer_medya_kontrol",
                        "loxy_cam_yer_tutamak",
                        "loxy_cam_yer_dock",
                        "loxy_cam_yer_klasor",
                        "loxy_cam_yer_sekme_cubugu",
                        "loxy_cam_yer_arama",
                        "loxy_cam_yer_dugme",
                        "loxy_cam_yer_ses_paneli",
                        "loxy_cam_yer_denetim_merkezi",
                        "loxy_cam_yer_widget",
                        "loxy_cam_yer_bildirim",
                        "loxy_cam_yer_menu",
                        "loxy_cam_yer_popover",
                        "loxy_cam_yer_alt_sayfa",
                        "loxy_cam_yer_uyari",
                        "loxy_cam_yer_klavye",
                        "loxy_cam_serit_ton",
                        "loxy_cam_serit",
                        "loxy_cam_serit_karsi",
                        "loxy_cam_serit_eni",
                        "loxy_cam_isik",
                        "loxy_cam_kalinlik",
                        "loxy_cam_kirilma",
                        "loxy_cam_ayrisma",
                        "loxy_cam_doygunluk",
                        "loxy_cam_buyutme",
                        "loxy_cam_aydinlik"};
                mStore.discardStaged(cam);
                for (String k : cam) Settings.Secure.putString(cr, k, null);
                break;
            }
            case "loxy_action_motion_tune_reset":
                mStore.discardStaged(MOTION_TUNE_KEYS);
                for (String k : MOTION_TUNE_KEYS) Settings.Secure.putString(cr, k, null);
                break;
            default:
                return;
        }
        toast(R.string.loxy_preset_applied);
        getPreferenceScreen().removeAll();
        addPreferencesFromResource(getPreferenceScreenResId());
        onScreenInflated();
        onLoxyValueChanged(key);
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
