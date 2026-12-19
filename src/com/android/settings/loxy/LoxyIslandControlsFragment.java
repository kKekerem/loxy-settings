/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.AlertDialog;
import android.app.settings.SettingsEnums;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ShortcutInfo;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Process;
import android.provider.Settings;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.android.settings.core.InstrumentedFragment;
import com.google.android.material.button.MaterialButton;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyIslandControls;
import com.loxy.common.LoxySpringValue;
import com.loxy.common.LoxySprings;
import com.loxy.common.LoxySquircle;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.Collator;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * "Canlı kapsül > Ada kontrolleri" (user decision 23 Oct): the controls of the half and the
 * full island arranged like the home screen. Long press and drag moves a control, a tap offers
 * change / move / remove, "Kontrol ekle" adds a system control, an app or an app's own action
 * (app shortcut). Writes {@link LoxyIslandControls#KEY}; LoxyServices' IslandPanel builds the
 * capsules from it.
 */
public class LoxyIslandControlsFragment extends InstrumentedFragment {
    private static final String TAG = "LoxyIslandControls";
    private static final String SERVICES = "com.loxy.services";

    private final List<Item> mHalf = new ArrayList<>();
    private final List<Item> mFull = new ArrayList<>();
    private StageEditor mHalfEditor;
    private StageEditor mFullEditor;
    private com.android.internal.loxy.LoxyButton mHalfAdd;
    private com.android.internal.loxy.LoxyButton mFullAdd;
    private TextView mHalfCount;
    private TextView mFullCount;
    private Resolver mResolver;

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.PAGE_UNKNOWN;
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle saved) {
        Context ctx = inflater.getContext();
        // Stock Material 3 buttons (user decision 23 Oct: AOSP / M3 components only).
        Context m3 = new ContextThemeWrapper(ctx,
                com.google.android.material.R.style.Theme_Material3_DynamicColors_DayNight);
        mResolver = new Resolver(ctx);
        load(ctx);

        ScrollView scroll = new ScrollView(ctx);
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, LoxyEditorUi.dp(ctx, 8), 0, LoxyEditorUi.dp(ctx, 28));
        scroll.addView(col);

        col.addView(LoxyEditorUi.body(ctx, "Adadaki kontrolleri ana ekrandaki gibi düzenleyin: "
                + "basılı tutup sürükleyerek yerini değiştirin, dokunarak değiştirin, taşıyın ya "
                + "da kaldırın."));

        col.addView(LoxyEditorUi.header(ctx, "Yarım açık ada"));
        mHalfEditor = new StageEditor(ctx, false, mHalf);
        col.addView(mHalfEditor, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        mHalfCount = LoxyEditorUi.text(ctx, "", LoxyDesign.TYPE_ROW_SUMMARY,
                LoxyDesign.WEIGHT_BODY, LoxyDesign.textSecondary(ctx));
        mHalfAdd = button(m3, true, "Kontrol ekle", v -> pickNew(ctx, mHalf, -1));
        col.addView(actionRow(ctx, mHalfCount, mHalfAdd));

        col.addView(LoxyEditorUi.header(ctx, "Tam açık ada"));
        mFullEditor = new StageEditor(ctx, true, mFull);
        col.addView(mFullEditor, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        mFullCount = LoxyEditorUi.text(ctx, "", LoxyDesign.TYPE_ROW_SUMMARY,
                LoxyDesign.WEIGHT_BODY, LoxyDesign.textSecondary(ctx));
        mFullAdd = button(m3, true, "Kontrol ekle", v -> pickNew(ctx, mFull, -1));
        col.addView(actionRow(ctx, mFullCount, mFullAdd));

        com.android.internal.loxy.LoxyButton reset = button(m3, false, "Varsayılana dön", v -> {
            Settings.Secure.putString(ctx.getContentResolver(), LoxyIslandControls.KEY, null);
            load(ctx);
            changed();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.topMargin = LoxyEditorUi.dp(ctx, LoxyDesign.GROUP_GAP);
        col.addView(reset, lp);

        refreshButtons();
        return scroll;
    }

    /** Item 263: THE system button (glass capsule; the prominent one carries the accent inside the glass). */
    private static com.android.internal.loxy.LoxyButton button(Context m3, boolean tonal, CharSequence label,
            View.OnClickListener l) {
        com.android.internal.loxy.LoxyButton b = new com.android.internal.loxy.LoxyButton(m3).setKind(tonal ? com.android.internal.loxy.LoxyButton.KIND_PRIMARY : com.android.internal.loxy.LoxyButton.KIND_GLASS);
        b.setText(label);
        b.setOnClickListener(l);
        return b;
    }

    private static LinearLayout actionRow(Context ctx, TextView count, View button) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int h = LoxyEditorUi.dp(ctx, LoxyDesign.PAGE_MARGIN + LoxyDesign.CARD_PADDING);
        row.setPadding(h, 0, h, 0);
        row.addView(count, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(button);
        return row;
    }

    // ------------------------------------------------------------------ model

    /** One control of the island ({@link LoxyIslandControls} item). */
    private static final class Item {
        final String type;
        final String id;        // tile id or shortcut id
        final String pkg;       // action package
        final ComponentName component; // app
        CharSequence label;
        Drawable icon;

        Item(String type, String id, String pkg, ComponentName component) {
            this.type = type;
            this.id = id;
            this.pkg = pkg;
            this.component = component;
        }

        static Item tile(String id) {
            return new Item(LoxyIslandControls.TYPE_TILE, id, null, null);
        }

        static Item fromJson(JSONObject o) {
            String t = o.optString("t");
            if (LoxyIslandControls.TYPE_TILE.equals(t)
                    && LoxyIslandControls.isTile(o.optString("id"))) {
                return tile(o.optString("id"));
            }
            if (LoxyIslandControls.TYPE_APP.equals(t)) {
                ComponentName cn = ComponentName.unflattenFromString(o.optString("c"));
                return cn == null ? null
                        : new Item(LoxyIslandControls.TYPE_APP, null, cn.getPackageName(), cn);
            }
            if (LoxyIslandControls.TYPE_ACTION.equals(t) && !o.optString("p").isEmpty()
                    && !o.optString("id").isEmpty()) {
                return new Item(LoxyIslandControls.TYPE_ACTION, o.optString("id"),
                        o.optString("p"), null);
            }
            return null;
        }

        JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject().put("t", type);
            if (LoxyIslandControls.TYPE_TILE.equals(type)) {
                o.put("id", id);
            } else if (LoxyIslandControls.TYPE_APP.equals(type)) {
                o.put("c", component.flattenToShortString());
            } else {
                o.put("p", pkg).put("id", id);
            }
            return o;
        }

        boolean same(Item other) {
            return type.equals(other.type) && TextUtils.equals(id, other.id)
                    && TextUtils.equals(pkg, other.pkg)
                    && (component == null ? other.component == null
                            : component.equals(other.component));
        }
    }

    private void load(Context ctx) {
        load(ctx, mHalf, mFull);
    }

    private static void load(Context ctx, List<Item> half, List<Item> full) {
        half.clear();
        full.clear();
        JSONObject root = null;
        String raw = Settings.Secure.getString(ctx.getContentResolver(), LoxyIslandControls.KEY);
        if (!TextUtils.isEmpty(raw)) {
            try {
                root = new JSONObject(raw);
            } catch (JSONException e) {
                Log.w(TAG, "Bad " + LoxyIslandControls.KEY, e);
            }
        }
        fill(half, root == null ? null : root.optJSONArray(LoxyIslandControls.HALF),
                LoxyIslandControls.DEFAULT_HALF, LoxyIslandControls.MAX_HALF);
        fill(full, root == null ? null : root.optJSONArray(LoxyIslandControls.FULL),
                LoxyIslandControls.DEFAULT_FULL, LoxyIslandControls.MAX_FULL);
    }

    /**
     * The user's controls of a stage for the "Canlı kapsül" preview: the icon (white tile
     * glyph or the app's icon) and whether the island would show it switched on.
     */
    static List<android.util.Pair<Drawable, Boolean>> previewIcons(Context ctx, boolean full) {
        List<Item> half = new ArrayList<>();
        List<Item> fullItems = new ArrayList<>();
        load(ctx, half, fullItems);
        Resolver r = new Resolver(ctx);
        List<android.util.Pair<Drawable, Boolean>> out = new ArrayList<>();
        for (Item it : full ? fullItems : half) {
            r.resolve(it);
            if (it.icon == null) continue;
            boolean tile = LoxyIslandControls.TYPE_TILE.equals(it.type);
            // Wi-Fi and Bluetooth are usually on; the preview shows them in the accent.
            out.add(new android.util.Pair<>(it.icon,
                    tile && ("wifi".equals(it.id) || "bluetooth".equals(it.id))));
        }
        return out;
    }

    private static void fill(List<Item> out, JSONArray arr, String[] defaults, int max) {
        if (arr == null) {
            for (String id : defaults) out.add(Item.tile(id));
            return;
        }
        for (int i = 0; i < arr.length() && out.size() < max; i++) {
            JSONObject o = arr.optJSONObject(i);
            Item it = o == null ? null : Item.fromJson(o);
            if (it != null) out.add(it);
        }
    }

    private void save(Context ctx) {
        try {
            JSONObject root = new JSONObject()
                    .put(LoxyIslandControls.HALF, toArray(mHalf))
                    .put(LoxyIslandControls.FULL, toArray(mFull));
            Settings.Secure.putString(ctx.getContentResolver(), LoxyIslandControls.KEY,
                    root.toString());
        } catch (JSONException e) {
            Log.w(TAG, "Unable to save the island controls", e);
        }
        changed();
    }

    private static JSONArray toArray(List<Item> items) throws JSONException {
        JSONArray arr = new JSONArray();
        for (Item it : items) arr.put(it.toJson());
        return arr;
    }

    private void changed() {
        if (mHalfEditor != null) mHalfEditor.changed();
        if (mFullEditor != null) mFullEditor.changed();
        refreshButtons();
    }

    private void refreshButtons() {
        if (mHalfAdd == null) return;
        mHalfAdd.setEnabled(mHalf.size() < LoxyIslandControls.MAX_HALF);
        mFullAdd.setEnabled(mFull.size() < LoxyIslandControls.MAX_FULL);
        mHalfCount.setText(mHalf.size() + " / " + LoxyIslandControls.MAX_HALF
                + " · kameranın iki yanında");
        mFullCount.setText(mFull.size() + " / " + LoxyIslandControls.MAX_FULL
                + " · beşli sıralar");
    }

    private int max(List<Item> stage) {
        return stage == mHalf ? LoxyIslandControls.MAX_HALF : LoxyIslandControls.MAX_FULL;
    }

    // ---------------------------------------------------------- icons, labels

    private void resolve(Context ctx, Item it) {
        mResolver.resolve(it);
    }

    /** Labels and icons of controls; the tile glyphs are the island's own (LoxyServices). */
    private static final class Resolver {
        private final Context mCtx;
        private Context mServices;

        Resolver(Context ctx) {
            mCtx = ctx;
        }

        void resolve(Item it) {
            if (it.label != null) return;
            Context ctx = mCtx;
            PackageManager pm = ctx.getPackageManager();
            switch (it.type) {
                case LoxyIslandControls.TYPE_TILE:
                    it.label = LoxyIslandControls.tileLabel(it.id);
                    it.icon = tileGlyph(ctx, it.id);
                    return;
                case LoxyIslandControls.TYPE_APP:
                    try {
                        ActivityInfo ai = pm.getActivityInfo(it.component, 0);
                        it.label = ai.loadLabel(pm);
                        it.icon = ai.loadIcon(pm);
                    } catch (PackageManager.NameNotFoundException e) {
                        it.label = "Uygulama bulunamadı";
                        it.icon = pm.getDefaultActivityIcon();
                    }
                    return;
                default:
                    ShortcutInfo si = shortcut(ctx, it.pkg, it.id);
                    if (si != null) {
                        it.label = si.getShortLabel() != null ? si.getShortLabel() : it.id;
                        try {
                            LauncherApps la = ctx.getSystemService(LauncherApps.class);
                            it.icon = la.getShortcutIconDrawable(si,
                                    ctx.getResources().getDisplayMetrics().densityDpi);
                        } catch (RuntimeException e) {
                            Log.w(TAG, "No icon for " + it.pkg + "/" + it.id, e);
                        }
                    } else {
                        it.label = "Eylem bulunamadı";
                    }
                    if (it.icon == null) {
                        try {
                            it.icon = pm.getApplicationIcon(it.pkg);
                        } catch (PackageManager.NameNotFoundException e) {
                            it.icon = pm.getDefaultActivityIcon();
                        }
                    }
            }
        }

        /** The island's own glyph of a tile, from LoxyServices. */
        private Drawable tileGlyph(Context ctx, String id) {
            try {
                if (mServices == null) mServices = ctx.createPackageContext(SERVICES, 0);
                Resources r = mServices.getResources();
                int res = r.getIdentifier(LoxyIslandControls.tileIconName(id), "drawable",
                        SERVICES);
                if (res == 0) return null;
                Drawable d = r.getDrawable(res, null).mutate();
                d.setTint(Color.WHITE);
                return d;
            } catch (PackageManager.NameNotFoundException | Resources.NotFoundException e) {
                Log.w(TAG, "No glyph for " + id, e);
                return null;
            }
        }
    }

    private static ShortcutInfo shortcut(Context ctx, String pkg, String id) {
        List<ShortcutInfo> list = shortcuts(ctx, pkg, id);
        return list.isEmpty() ? null : list.get(0);
    }

    /** The apps' own actions (manifest and dynamic shortcuts); {@code pkg} null = all apps. */
    private static List<ShortcutInfo> shortcuts(Context ctx, String pkg, String id) {
        try {
            LauncherApps la = ctx.getSystemService(LauncherApps.class);
            LauncherApps.ShortcutQuery q = new LauncherApps.ShortcutQuery()
                    .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC
                            | LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST
                            | LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED);
            if (pkg != null) q.setPackage(pkg);
            if (id != null) q.setShortcutIds(java.util.Collections.singletonList(id));
            List<ShortcutInfo> list = la.getShortcuts(q, Process.myUserHandle());
            if (list != null) return list;
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to read app shortcuts", e);
        }
        return new ArrayList<>();
    }

    // ---------------------------------------------------------------- dialogs

    /** Tap on a control: change, move or remove it. */
    private void itemMenu(Context ctx, List<Item> stage, Item it) {
        int index = stage.indexOf(it);
        if (index < 0) return;
        List<Item> other = stage == mHalf ? mFull : mHalf;
        List<CharSequence> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        labels.add("Değiştir");
        actions.add(() -> pickNew(ctx, stage, index));
        if (index > 0) {
            labels.add("Başa doğru taşı");
            actions.add(() -> {
                stage.add(index - 1, stage.remove(index));
                save(ctx);
            });
        }
        if (index < stage.size() - 1) {
            labels.add("Sona doğru taşı");
            actions.add(() -> {
                stage.add(index + 1, stage.remove(index));
                save(ctx);
            });
        }
        if (other.size() < max(other) && !contains(other, it)) {
            labels.add(stage == mHalf ? "Tam açık adaya taşı" : "Yarım açık adaya taşı");
            actions.add(() -> {
                stage.remove(it);
                other.add(it);
                save(ctx);
            });
        }
        labels.add("Kaldır");
        actions.add(() -> {
            stage.remove(it);
            save(ctx);
        });
        resolve(ctx, it);
        new AlertDialog.Builder(ctx)
                .setTitle(it.label)
                .setItems(labels.toArray(new CharSequence[0]),
                        (d, which) -> actions.get(which).run())
                .show();
    }

    private static boolean contains(List<Item> stage, Item it) {
        for (Item o : stage) if (o.same(it)) return true;
        return false;
    }

    /** Adds a control ({@code replace} < 0) or replaces the one at {@code replace}. */
    private void pickNew(Context ctx, List<Item> stage, int replace) {
        CharSequence[] kinds = {"Sistem kontrolü", "Uygulama", "Uygulama eylemi"};
        new AlertDialog.Builder(ctx)
                .setTitle(replace < 0 ? "Kontrol ekle" : "Kontrolü değiştir")
                .setItems(kinds, (d, which) -> {
                    if (which == 0) pickTile(ctx, stage, replace);
                    else if (which == 1) pickApp(ctx, stage, replace);
                    else pickAction(ctx, stage, replace);
                })
                .show();
    }

    private void put(Context ctx, List<Item> stage, int replace, Item it) {
        if (replace >= 0 && replace < stage.size()) {
            stage.set(replace, it);
        } else if (stage.size() < max(stage)) {
            stage.add(it);
        }
        save(ctx);
    }

    private void pickTile(Context ctx, List<Item> stage, int replace) {
        List<Item> choices = new ArrayList<>();
        for (String id : LoxyIslandControls.TILES) {
            Item t = Item.tile(id);
            if (!contains(stage, t)) choices.add(t);
        }
        if (choices.isEmpty()) {
            new AlertDialog.Builder(ctx)
                    .setMessage("Tüm sistem kontrolleri bu adada zaten var.")
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            return;
        }
        for (Item t : choices) resolve(ctx, t);
        List<Drawable> icons = new ArrayList<>();
        List<CharSequence> labels = new ArrayList<>();
        for (Item t : choices) {
            icons.add(t.icon == null ? null : tinted(ctx, t.icon));
            labels.add(t.label);
        }
        showList(ctx, "Sistem kontrolü", icons, labels,
                which -> put(ctx, stage, replace, choices.get(which)));
    }

    /** Tile glyphs are white for the black island; in a dialog they follow the text colour. */
    private static Drawable tinted(Context ctx, Drawable d) {
        Drawable c = d.getConstantState() != null
                ? d.getConstantState().newDrawable().mutate() : d.mutate();
        c.setTint(LoxyDesign.textPrimary(ctx));
        return c;
    }

    private void pickApp(Context ctx, List<Item> stage, int replace) {
        PackageManager pm = ctx.getPackageManager();
        List<ResolveInfo> apps = pm.queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
        Collator collator = Collator.getInstance();
        List<CharSequence> labels = new ArrayList<>();
        List<ResolveInfo> sorted = new ArrayList<>(apps);
        sorted.sort((a, b) -> collator.compare(
                String.valueOf(a.loadLabel(pm)), String.valueOf(b.loadLabel(pm))));
        List<Drawable> icons = new ArrayList<>();
        for (ResolveInfo ri : sorted) {
            labels.add(ri.loadLabel(pm));
            icons.add(null); // loaded by the list as rows appear
        }
        showList(ctx, "Uygulama", icons, labels, which -> {
            ActivityInfo ai = sorted.get(which).activityInfo;
            put(ctx, stage, replace, new Item(LoxyIslandControls.TYPE_APP, null, ai.packageName,
                    new ComponentName(ai.packageName, ai.name)));
        }, i -> sorted.get(i).loadIcon(pm));
    }

    private void pickAction(Context ctx, List<Item> stage, int replace) {
        PackageManager pm = ctx.getPackageManager();
        // Apps that offer actions, by name.
        Map<String, List<ShortcutInfo>> byApp = new LinkedHashMap<>();
        for (ShortcutInfo si : shortcuts(ctx, null, null)) {
            if (!si.isEnabled()) continue;
            byApp.computeIfAbsent(si.getPackage(), k -> new ArrayList<>()).add(si);
        }
        if (byApp.isEmpty()) {
            new AlertDialog.Builder(ctx)
                    .setMessage("Eylem sunan uygulama bulunamadı.")
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            return;
        }
        List<String> pkgs = new ArrayList<>(byApp.keySet());
        Collator collator = Collator.getInstance();
        pkgs.sort((a, b) -> collator.compare(appLabel(pm, a).toString(),
                appLabel(pm, b).toString()));
        List<CharSequence> labels = new ArrayList<>();
        List<Drawable> icons = new ArrayList<>();
        for (String p : pkgs) {
            labels.add(appLabel(pm, p) + " (" + byApp.get(p).size() + ")");
            icons.add(null);
        }
        showList(ctx, "Uygulama eylemi", icons, labels, which -> {
            String pkg = pkgs.get(which);
            List<ShortcutInfo> list = byApp.get(pkg);
            list.sort((a, b) -> Integer.compare(a.getRank(), b.getRank()));
            LauncherApps la = ctx.getSystemService(LauncherApps.class);
            int dpi = ctx.getResources().getDisplayMetrics().densityDpi;
            List<CharSequence> names = new ArrayList<>();
            List<Drawable> glyphs = new ArrayList<>();
            for (ShortcutInfo si : list) {
                names.add(si.getShortLabel() != null ? si.getShortLabel() : si.getId());
                glyphs.add(null);
            }
            showList(ctx, appLabel(pm, pkg), glyphs, names,
                    w -> put(ctx, stage, replace, new Item(LoxyIslandControls.TYPE_ACTION,
                            list.get(w).getId(), pkg, null)),
                    i -> {
                        try {
                            return la.getShortcutIconDrawable(list.get(i), dpi);
                        } catch (RuntimeException e) {
                            return null;
                        }
                    });
        }, i -> {
            try {
                return pm.getApplicationIcon(pkgs.get(i));
            } catch (PackageManager.NameNotFoundException e) {
                return null;
            }
        });
    }

    private static CharSequence appLabel(PackageManager pm, String pkg) {
        try {
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0));
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    private interface Chosen {
        void onChosen(int which);
    }

    private interface IconLoader {
        Drawable load(int index);
    }

    private static void showList(Context ctx, CharSequence title, List<Drawable> icons,
            List<CharSequence> labels, Chosen chosen) {
        showList(ctx, title, icons, labels, chosen, null);
    }

    /** AOSP list dialog whose rows carry the icon of the control, like a launcher picker. */
    private static void showList(Context ctx, CharSequence title, List<Drawable> icons,
            List<CharSequence> labels, Chosen chosen, IconLoader loader) {
        BaseAdapter adapter = new BaseAdapter() {
            @Override
            public int getCount() {
                return labels.size();
            }

            @Override
            public Object getItem(int position) {
                return labels.get(position);
            }

            @Override
            public long getItemId(int position) {
                return position;
            }

            @Override
            public View getView(int position, View convert, ViewGroup parent) {
                LinearLayout row = convert instanceof LinearLayout ? (LinearLayout) convert
                        : iconRow(ctx);
                if (icons.get(position) == null && loader != null) {
                    icons.set(position, loader.load(position));
                }
                ((ImageView) row.getChildAt(0)).setImageDrawable(icons.get(position));
                ((TextView) row.getChildAt(1)).setText(labels.get(position));
                return row;
            }
        };
        new AlertDialog.Builder(ctx)
                .setTitle(title)
                .setAdapter(adapter, (d, which) -> chosen.onChosen(which))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static LinearLayout iconRow(Context ctx) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int h = LoxyEditorUi.dp(ctx, 24);
        row.setPadding(h, 0, h, 0);
        row.setMinimumHeight(LoxyEditorUi.dp(ctx, LoxyDesign.ROW_ONE_LINE));
        ImageView iv = new ImageView(ctx);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int s = LoxyEditorUi.dp(ctx, 32);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(s, s);
        lp.setMarginEnd(LoxyEditorUi.dp(ctx, LoxyDesign.ICON_GAP));
        row.addView(iv, lp);
        TextView t = LoxyEditorUi.text(ctx, "", LoxyDesign.TYPE_ROW, LoxyDesign.WEIGHT_ROW,
                LoxyDesign.textPrimary(ctx));
        t.setSingleLine();
        t.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    // ----------------------------------------------------------------- editor

    /**
     * The island capsule as it looks on screen (always black, white glyphs) with the user's
     * controls in place. Long press lifts a control, dragging moves it between the slots (the
     * others make room on springs), a tap opens its menu.
     */
    private final class StageEditor extends View {
        private final boolean mFullStage;
        private final List<Item> mItems;
        private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint mText = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF mShape = new RectF();
        private final RectF mBox = new RectF();
        private final Path mPath = new Path();
        private final List<PointF> mSlots = new ArrayList<>();
        private final Map<Item, Pos> mPos = new IdentityHashMap<>();
        private final int mSlop;
        private final LoxySpringValue mLift;
        private float mLiftValue = 1f;
        private Item mLifted;   // drawn on top while lifted or settling
        private Item mDragged;  // follows the finger
        private Item mDownItem;
        private float mDownX;
        private float mDownY;
        private float mGrabX;
        private float mGrabY;
        private float mDragX;
        private float mDragY;
        private final Runnable mLongPress = this::startDrag;

        /** Spring driven position of one control. */
        private final class Pos {
            final LoxySpringValue x;
            final LoxySpringValue y;

            Pos(float px, float py) {
                x = new LoxySpringValue(px, LoxySprings.BASELINE, (v, vel, done) -> invalidate());
                y = new LoxySpringValue(py, LoxySprings.BASELINE, (v, vel, done) -> invalidate());
            }
        }

        StageEditor(Context c, boolean full, List<Item> items) {
            super(c);
            mFullStage = full;
            mItems = items;
            mSlop = ViewConfiguration.get(c).getScaledTouchSlop();
            mStroke.setStyle(Paint.Style.STROKE);
            mText.setColor(Color.WHITE);
            mText.setTextAlign(Paint.Align.CENTER);
            mLift = new LoxySpringValue(1f, LoxySprings.PRESS, (v, vel, done) -> {
                mLiftValue = v;
                if (done && mDragged == null) mLifted = null;
                invalidate();
            });
            setFocusable(true);
            // TalkBack: a double tap lists the controls, each opens the same menu as a tap.
            setOnClickListener(v -> {
                List<CharSequence> labels = new ArrayList<>();
                for (Item it : mItems) {
                    resolve(getContext(), it);
                    labels.add(it.label);
                }
                if (labels.isEmpty()) return;
                new AlertDialog.Builder(getContext())
                        .setTitle(mFullStage ? "Tam açık ada" : "Yarım açık ada")
                        .setItems(labels.toArray(new CharSequence[0]), (d, which) ->
                                itemMenu(getContext(), mItems, mItems.get(which)))
                        .show();
            });
        }

        private float dp(float v) {
            return LoxyDesign.dp(getContext(), v);
        }

        private float button() {
            return dp(mFullStage ? 56 : 40);
        }

        private int rows() {
            return Math.max(1, (mItems.size() + LoxyIslandControls.FULL_COLUMNS - 1)
                    / LoxyIslandControls.FULL_COLUMNS);
        }

        private float cellHeight() {
            return button() + dp(6 + 16 + 10);
        }

        /** Height of the capsule itself. */
        private float shapeHeight() {
            if (!mFullStage) return dp(60);
            return dp(18) + rows() * cellHeight() + dp(8) + 2 * dp(40) + dp(12) + dp(18);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            setMeasuredDimension(MeasureSpec.getSize(widthSpec),
                    Math.round(shapeHeight() + dp(16)));
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            layoutSlots(true);
        }

        /** The list changed (add, remove, move, reset): re-measure and spring into place. */
        void changed() {
            requestLayout();
            layoutSlots(false);
            invalidate();
        }

        private void layoutSlots(boolean snap) {
            int w = getWidth();
            if (w == 0) return;
            float shapeW = Math.min(w - 2 * dp(LoxyDesign.PAGE_MARGIN + 8),
                    dp(mFullStage ? 400 : 380));
            float left = (w - shapeW) / 2f;
            mShape.set(left, dp(8), left + shapeW, dp(8) + shapeHeight());
            mSlots.clear();
            int n = mItems.size();
            float b = button();
            if (mFullStage) {
                float pad = dp(14);
                float cellW = (shapeW - 2 * pad) / LoxyIslandControls.FULL_COLUMNS;
                for (int i = 0; i < n; i++) {
                    int c = i % LoxyIslandControls.FULL_COLUMNS;
                    int r = i / LoxyIslandControls.FULL_COLUMNS;
                    mSlots.add(new PointF(left + pad + (c + 0.5f) * cellW,
                            mShape.top + dp(18) + r * cellHeight() + b / 2f));
                }
            } else {
                // Like IslandPanel: the first half left of the camera, the rest right of it.
                int split = (n + 1) / 2;
                float cx = mShape.centerX();
                float cy = mShape.centerY();
                float step = b + dp(8);
                float startL = mShape.left + dp(14);
                float endL = cx - dp(26);
                float startR = cx + dp(26);
                float endR = mShape.right - dp(14);
                float midL = (startL + endL) / 2f;
                float midR = (startR + endR) / 2f;
                for (int i = 0; i < split; i++) {
                    mSlots.add(new PointF(midL + (i - (split - 1) / 2f) * step, cy));
                }
                int right = n - split;
                for (int i = 0; i < right; i++) {
                    mSlots.add(new PointF(midR + (i - (right - 1) / 2f) * step, cy));
                }
            }
            for (Item it : new ArrayList<>(mPos.keySet())) {
                if (!mItems.contains(it)) mPos.remove(it);
            }
            for (int i = 0; i < n; i++) {
                Item it = mItems.get(i);
                PointF s = mSlots.get(i);
                Pos p = mPos.get(it);
                if (p == null || snap) {
                    if (p == null) {
                        p = new Pos(s.x, s.y);
                        mPos.put(it, p);
                    }
                    p.x.snapTo(s.x);
                    p.y.snapTo(s.y);
                } else if (it != mDragged) {
                    p.x.animateTo(s.x);
                    p.y.animateTo(s.y);
                }
            }
            StringBuilder desc = new StringBuilder(mFullStage ? "Tam açık ada" : "Yarım açık ada");
            for (Item it : mItems) {
                resolve(getContext(), it);
                desc.append(", ").append(it.label);
            }
            setContentDescription(desc);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (mShape.isEmpty()) return;
            // The island is black in both modes; a hairline keeps it visible on true black.
            mFill.setColor(Color.BLACK);
            mStroke.setColor(0x33FFFFFF);
            mStroke.setStrokeWidth(dp(1));
            mPath.reset();
            if (mFullStage) {
                LoxySquircle.addRect(mPath, mShape, dp(36), LoxySquircle.N_CARD);
            } else {
                mPath.addRoundRect(mShape, mShape.height() / 2f, mShape.height() / 2f,
                        Path.Direction.CW);
            }
            canvas.drawPath(mPath, mFill);
            canvas.drawPath(mPath, mStroke);

            if (!mFullStage) {
                // The camera the controls sit around.
                mFill.setColor(0xFF1C1C1E);
                canvas.drawCircle(mShape.centerX(), mShape.centerY(), dp(7), mFill);
            } else {
                drawSliders(canvas);
            }

            if (mItems.isEmpty()) {
                mText.setTextSize(dp(13));
                mText.setColor(0x99FFFFFF);
                float y = mFullStage ? mShape.top + dp(18) + cellHeight() / 2f
                        : mShape.centerY() + dp(18);
                canvas.drawText("Kontrol yok", mShape.centerX(), y, mText);
                mText.setColor(Color.WHITE);
            }
            for (Item it : mItems) {
                if (it != mLifted) drawItem(canvas, it);
            }
            if (mLifted != null && mItems.contains(mLifted)) drawItem(canvas, mLifted);
        }

        private void drawSliders(Canvas canvas) {
            float pad = dp(14);
            float top = mShape.top + dp(18) + rows() * cellHeight() + dp(8);
            float[] level = {0.6f, 0.4f};
            for (int i = 0; i < 2; i++) {
                float t = top + i * (dp(40) + dp(12));
                mBox.set(mShape.left + pad, t, mShape.right - pad, t + dp(40));
                mFill.setColor(0xFF2C2C2E);
                canvas.drawRoundRect(mBox, dp(20), dp(20), mFill);
                mBox.right = mBox.left + mBox.width() * level[i];
                mFill.setColor(0xFF5A5A5E);
                canvas.drawRoundRect(mBox, dp(20), dp(20), mFill);
            }
        }

        private void drawItem(Canvas canvas, Item it) {
            Pos p = mPos.get(it);
            if (p == null) return;
            resolve(getContext(), it);
            float x = it == mDragged ? mDragX : p.x.value();
            float y = it == mDragged ? mDragY : p.y.value();
            float scale = it == mLifted ? mLiftValue : 1f;
            float r = button() / 2f * scale;
            mFill.setColor(0xFF2C2C2E);
            canvas.drawCircle(x, y, r, mFill);
            if (it == mLifted) {
                mStroke.setColor(LoxyDesign.accent(getContext()));
                mStroke.setStrokeWidth(dp(2));
                canvas.drawCircle(x, y, r + dp(1), mStroke);
            }
            boolean tile = LoxyIslandControls.TYPE_TILE.equals(it.type);
            float half = dp(tile ? 12 : 14) * scale;
            if (it.icon != null) {
                mBox.set(x - half, y - half, x + half, y + half);
                LoxyEditorUi.drawFit(canvas, it.icon, mBox);
            } else {
                mText.setTextSize(dp(16) * scale);
                String s = String.valueOf(it.label).isEmpty() ? "?"
                        : String.valueOf(it.label).substring(0, 1);
                canvas.drawText(s, x, y + dp(6) * scale, mText);
            }
            if (mFullStage && it != mDragged) {
                mText.setTextSize(dp(12));
                float cellW = (mShape.width() - dp(28)) / LoxyIslandControls.FULL_COLUMNS;
                CharSequence label = TextUtils.ellipsize(it.label, mText, cellW - dp(6),
                        TextUtils.TruncateAt.END);
                canvas.drawText(label, 0, label.length(), x, y + button() / 2f + dp(6 + 13),
                        mText);
            }
        }

        private Item hit(float x, float y) {
            float r = button() / 2f + dp(6);
            for (int i = mItems.size() - 1; i >= 0; i--) {
                Pos p = mPos.get(mItems.get(i));
                if (p == null) continue;
                float dx = x - p.x.value();
                float dy = y - p.y.value();
                if (dx * dx + dy * dy <= r * r) return mItems.get(i);
            }
            return null;
        }

        private int nearestSlot(float x, float y) {
            int best = -1;
            float bestD = Float.MAX_VALUE;
            for (int i = 0; i < mSlots.size(); i++) {
                float dx = x - mSlots.get(i).x;
                float dy = y - mSlots.get(i).y;
                float d = dx * dx + dy * dy;
                if (d < bestD) {
                    bestD = d;
                    best = i;
                }
            }
            return best;
        }

        private void startDrag() {
            if (mDownItem == null) return;
            Pos p = mPos.get(mDownItem);
            if (p == null) return;
            mDragged = mDownItem;
            mLifted = mDownItem;
            mDragX = p.x.value();
            mDragY = p.y.value();
            mGrabX = mDownX - mDragX;
            mGrabY = mDownY - mDragY;
            mLift.animateTo(1.18f);
            getParent().requestDisallowInterceptTouchEvent(true);
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            invalidate();
        }

        private void endDrag() {
            Item it = mDragged;
            mDragged = null;
            Pos p = mPos.get(it);
            int i = mItems.indexOf(it);
            if (p != null && i >= 0 && i < mSlots.size()) {
                p.x.snapTo(mDragX);
                p.y.snapTo(mDragY);
                p.x.animateTo(mSlots.get(i).x);
                p.y.animateTo(mSlots.get(i).y);
            }
            mLift.animateTo(1f);
            save(getContext());
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    mDownX = e.getX();
                    mDownY = e.getY();
                    mDownItem = hit(mDownX, mDownY);
                    if (mDownItem == null) return false;
                    postDelayed(mLongPress, ViewConfiguration.getLongPressTimeout());
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (mDragged != null) {
                        mDragX = e.getX() - mGrabX;
                        mDragY = e.getY() - mGrabY;
                        int target = nearestSlot(mDragX, mDragY);
                        int from = mItems.indexOf(mDragged);
                        if (target >= 0 && from >= 0 && target != from) {
                            mItems.add(target, mItems.remove(from));
                            layoutSlots(false);
                            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                        }
                        invalidate();
                    } else if (mDownItem != null && Math.hypot(e.getX() - mDownX,
                            e.getY() - mDownY) > mSlop) {
                        removeCallbacks(mLongPress);
                        mDownItem = null;
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    removeCallbacks(mLongPress);
                    if (mDragged != null) {
                        endDrag();
                    } else if (mDownItem != null) {
                        playSoundEffect(android.view.SoundEffectConstants.CLICK);
                        itemMenu(getContext(), mItems, mDownItem);
                    }
                    mDownItem = null;
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    removeCallbacks(mLongPress);
                    if (mDragged != null) endDrag();
                    mDownItem = null;
                    return true;
                default:
                    return true;
            }
        }
    }
}
