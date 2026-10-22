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
import android.text.InputType;
import android.text.TextUtils;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.RadioGroup;

import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.radiobutton.MaterialRadioButton;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyKeys;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * NotiStar keyword filters: loxy_notif_filters = [{"kw": "...", "action": "hide"|"highlight"}].
 * LoxyServices applies them to posted notifications (title and text, case-insensitive). This
 * page only edits the list: add, change, delete. Dialogs are Material 3 components.
 */
public class LoxyNotifFiltersFragment extends SettingsPreferenceFragment {
    private static final String TAG = "LoxyNotifFilters";
    static final String HIDE = "hide";
    static final String HIGHLIGHT = "highlight";
    private static final int MAX_KEYWORD = 60;

    private PreferenceCategory mList;

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.PAGE_UNKNOWN;
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        Context ctx = getPrefContext();
        PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(ctx);
        setPreferenceScreen(screen);
        LoxyPreviewPreference preview = new LoxyPreviewPreference(ctx, null);
        preview.setKey("loxy_preview");
        preview.setPage("loxy_page_notifications");
        screen.addPreference(preview);

        Preference add = new Preference(ctx);
        add.setKey("loxy_filter_add");
        add.setTitle(R.string.loxy_gl_filter_add);
        add.setSummary(R.string.loxy_gl_filter_add_summary);
        add.setIcon(R.drawable.ic_add_24dp);
        add.setOnPreferenceClickListener(p -> {
            edit(-1, null);
            return true;
        });
        screen.addPreference(add);

        mList = new PreferenceCategory(ctx);
        mList.setTitle(R.string.loxy_gl_filter_group);
        screen.addPreference(mList);
        rebuild();
    }

    private void rebuild() {
        Context ctx = getPrefContext();
        mList.removeAll();
        JSONArray arr = read(ctx.getContentResolver());
        if (arr.length() == 0) {
            Preference empty = new Preference(ctx);
            empty.setSelectable(false);
            empty.setTitle(R.string.loxy_gl_filter_empty);
            empty.setSummary(R.string.loxy_gl_filter_empty_summary);
            mList.addPreference(empty);
            return;
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            final int index = i;
            Preference p = new Preference(ctx);
            p.setKey("loxy_filter_" + i);
            p.setTitle(o.optString("kw"));
            p.setSummary(HIGHLIGHT.equals(o.optString("action"))
                    ? R.string.loxy_gl_filter_highlight : R.string.loxy_gl_filter_hide);
            p.setOnPreferenceClickListener(x -> {
                edit(index, o);
                return true;
            });
            mList.addPreference(p);
        }
    }

    /** Add (index -1) or change / delete one filter. */
    private void edit(int index, JSONObject current) {
        Context m3 = new ContextThemeWrapper(getPrefContext(),
                com.google.android.material.R.style.Theme_Material3_DynamicColors_DayNight);
        LinearLayout body = new LinearLayout(m3);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = LoxyDesign.dpi(m3, 24);
        body.setPadding(pad, LoxyDesign.dpi(m3, 8), pad, 0);
        TextInputLayout kwLayout = new TextInputLayout(m3);
        kwLayout.setHint(m3.getString(R.string.loxy_gl_filter_keyword));
        TextInputEditText kw = new TextInputEditText(kwLayout.getContext());
        kw.setInputType(InputType.TYPE_CLASS_TEXT);
        kw.setSingleLine(true);
        if (current != null) kw.setText(current.optString("kw"));
        kwLayout.addView(kw);
        body.addView(kwLayout, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        RadioGroup group = new RadioGroup(m3);
        MaterialRadioButton hide = new MaterialRadioButton(m3);
        hide.setId(android.R.id.button1);
        hide.setText(R.string.loxy_gl_filter_hide);
        MaterialRadioButton highlight = new MaterialRadioButton(m3);
        highlight.setId(android.R.id.button2);
        highlight.setText(R.string.loxy_gl_filter_highlight);
        group.addView(hide);
        group.addView(highlight);
        group.check(current != null && HIGHLIGHT.equals(current.optString("action"))
                ? android.R.id.button2 : android.R.id.button1);
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gp.topMargin = LoxyDesign.dpi(m3, 12);
        body.addView(group, gp);

        MaterialAlertDialogBuilder b = new MaterialAlertDialogBuilder(m3)
                .setTitle(index < 0 ? R.string.loxy_gl_filter_add : R.string.loxy_gl_filter_edit)
                .setView(body)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.loxy_gl_save, null);
        if (index >= 0) {
            b.setNeutralButton(R.string.loxy_gl_delete, (d, w) -> {
                remove(getPrefContext().getContentResolver(), index);
                rebuild();
            });
        }
        androidx.appcompat.app.AlertDialog dialog = b.create();
        dialog.setOnShowListener(d -> dialog.getButton(
                android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
                    String text = kw.getText() != null ? kw.getText().toString().trim() : "";
                    if (text.isEmpty()) {
                        kwLayout.setError(m3.getString(R.string.loxy_gl_filter_keyword_error));
                        return;
                    }
                    if (text.length() > MAX_KEYWORD) text = text.substring(0, MAX_KEYWORD);
                    String action = group.getCheckedRadioButtonId() == android.R.id.button2
                            ? HIGHLIGHT : HIDE;
                    put(getPrefContext().getContentResolver(), index, text, action);
                    rebuild();
                    dialog.dismiss();
                }));
        dialog.show();
    }

    static JSONArray read(ContentResolver cr) {
        String raw = Settings.Secure.getString(cr, LoxyKeys.NOTIF_FILTERS);
        try {
            return TextUtils.isEmpty(raw) ? new JSONArray() : new JSONArray(raw);
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    private static void put(ContentResolver cr, int index, String kw, String action) {
        JSONArray arr = read(cr);
        try {
            JSONObject o = new JSONObject().put("kw", kw).put("action", action);
            if (index >= 0 && index < arr.length()) arr.put(index, o); else arr.put(o);
        } catch (JSONException e) {
            Log.w(TAG, "filters json", e);
            return;
        }
        Settings.Secure.putString(cr, LoxyKeys.NOTIF_FILTERS, arr.toString());
    }

    private static void remove(ContentResolver cr, int index) {
        JSONArray arr = read(cr);
        if (index < 0 || index >= arr.length()) return;
        arr.remove(index);
        Settings.Secure.putString(cr, LoxyKeys.NOTIF_FILTERS,
                arr.length() == 0 ? null : arr.toString());
    }
}
