/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.settings.SettingsEnums;
import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.util.Log;
import android.view.Choreographer;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.android.settings.core.InstrumentedFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxyLedAnimation;
import com.loxy.common.LoxySpringValue;
import com.loxy.common.LoxySquircle;
import com.loxy.common.LoxySquircleDrawable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * LED matrix AOD editor ("Çiz ve canlandır"). Tap or drag on the big matrix to light / clear
 * LEDs (the first LED of a stroke decides), build a frame-by-frame animation with a frame strip,
 * give every frame its own length, set the speed, and save / load named animations. Every edit is
 * the AOD's animation at once ({@link LoxyLedAnimation#write}); the preview at the top is drawn by
 * the same code as the AOD ({@link LoxyLedAnimation#draw}) with the same speed and flicker.
 *
 * <p>Saved animations live in Settings' own storage ({@value #LIBRARY_FILE}); only the animation
 * in use is in Settings.Secure, where LoxyClocks reads it.
 */
public class LoxyLedMatrixFragment extends InstrumentedFragment {
    private static final String TAG = "LoxyLedMatrix";
    private static final String LIBRARY_FILE = "loxy_led_library.json";
    private static final String AOD_LED = "led";
    /** Springy "yay" for selections and LEDs: slightly underdamped. */
    private static final float[] POP = {620f, 0.58f};

    private ContentResolver mCr;
    private Context mM3;
    private LoxyLedAnimation mAnim;
    private int mIndex;
    private boolean mOnion = true;

    private PreviewView mPreview;
    private EditorView mEditor;
    private LinearLayout mStrip;
    private HorizontalScrollView mStripScroll;
    private TextView mInfo;
    private TextView mFrameLabel;
    private TextView mHoldLabel;
    private Slider mFps;
    private MaterialButtonToggleGroup mSizeGroup;
    private int mSize5Id;
    private int mSize10Id;
    private LinearLayout mLibraryList;
    private View mAodHint;
    private final List<FrameThumb> mThumbs = new ArrayList<>();

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.PAGE_UNKNOWN;
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle saved) {
        Context ctx = inflater.getContext();
        mCr = ctx.getContentResolver();
        // Stock Material 3 components (user decision 23 Oct), in the system palette.
        mM3 = new ContextThemeWrapper(ctx,
                com.google.android.material.R.style.Theme_Material3_DynamicColors_DayNight);
        mAnim = LoxyLedAnimation.read(mCr);
        if (mAnim.frames.isEmpty()) {
            mAnim.frames.add(Presets.heart(mAnim.size, true));
            mAnim.holds.add(1);
            mAnim.write(mCr);
        }

        ScrollView scroll = new ScrollView(ctx);
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, LoxyEditorUi.dp(ctx, 8), 0, LoxyEditorUi.dp(ctx, 32));
        scroll.addView(col);

        // ---- Viewing area (top third): the animation exactly as the AOD plays it.
        int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
        int previewSide = Math.min(Math.round(screenW * 0.46f), LoxyEditorUi.dp(ctx, 190));
        mPreview = new PreviewView(ctx);
        mPreview.setContentDescription("AOD önizlemesi");
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(previewSide, previewSide);
        plp.gravity = Gravity.CENTER_HORIZONTAL;
        plp.topMargin = LoxyEditorUi.dp(ctx, 8);
        col.addView(mPreview, plp);
        mInfo = LoxyEditorUi.body(ctx, "");
        col.addView(mInfo);

        mAodHint = aodHint(ctx);
        col.addView(mAodHint);

        // ---- Drawing
        col.addView(LoxyEditorUi.header(ctx, "Çizim"));
        mEditor = new EditorView(ctx);
        int margin = LoxyEditorUi.dp(ctx, LoxyDesign.PAGE_MARGIN);
        int edge = Math.min(screenW - 2 * margin, LoxyEditorUi.dp(ctx, 360));
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(edge, edge);
        elp.gravity = Gravity.CENTER_HORIZONTAL;
        col.addView(mEditor, elp);
        col.addView(LoxyEditorUi.body(ctx,
                "Dokunarak LED yak ya da söndür; parmağını sürükleyerek çiz."));

        LinearLayout tools = buttonRow(ctx);
        tools.addView(button("Ters çevir", true, v -> edit(f -> {
            for (int i = 0; i < f.length; i++) f[i] = !f[i];
        })));
        tools.addView(button("Temizle", true, v -> edit(f -> {
            for (int i = 0; i < f.length; i++) f[i] = false;
        })));
        col.addView(tools);
        LinearLayout shift = buttonRow(ctx);
        TextView shiftLabel = LoxyEditorUi.text(ctx, "Kaydır", LoxyDesign.TYPE_ROW,
                LoxyDesign.WEIGHT_ROW, LoxyDesign.textPrimary(ctx));
        shift.addView(shiftLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        shift.addView(LoxyEditorUi.roundButton(ctx, "←", "Sola kaydır", v -> shiftFrame(-1, 0)));
        shift.addView(LoxyEditorUi.roundButton(ctx, "↑", "Yukarı kaydır", v -> shiftFrame(0, -1)));
        shift.addView(LoxyEditorUi.roundButton(ctx, "↓", "Aşağı kaydır", v -> shiftFrame(0, 1)));
        shift.addView(LoxyEditorUi.roundButton(ctx, "→", "Sağa kaydır", v -> shiftFrame(1, 0)));
        col.addView(shift);
        col.addView(switchRow(ctx, "Önceki kareyi soluk göster",
                "Bir sonraki kareyi çizerken hareketi hizalamak için", mOnion, on -> {
                    mOnion = on;
                    mEditor.invalidate();
                }));

        // ---- Frames
        col.addView(LoxyEditorUi.header(ctx, "Kareler"));
        mFrameLabel = LoxyEditorUi.body(ctx, "");
        col.addView(mFrameLabel);
        mStripScroll = new HorizontalScrollView(ctx);
        mStripScroll.setHorizontalScrollBarEnabled(false);
        mStripScroll.setClipToPadding(false);
        int h = LoxyEditorUi.dp(ctx, LoxyDesign.PAGE_MARGIN + 8);
        mStripScroll.setPadding(h, LoxyEditorUi.dp(ctx, 6), h, LoxyEditorUi.dp(ctx, 6));
        mStrip = new LinearLayout(ctx);
        mStrip.setOrientation(LinearLayout.HORIZONTAL);
        mStripScroll.addView(mStrip);
        col.addView(mStripScroll);

        LinearLayout frameOps = buttonRow(ctx);
        frameOps.addView(button("Kare ekle", false, v -> addFrame(true)));
        frameOps.addView(button("Boş kare", true, v -> addFrame(false)));
        frameOps.addView(button("Sil", true, v -> deleteFrame()));
        col.addView(frameOps);
        LinearLayout moveOps = buttonRow(ctx);
        TextView moveLabel = LoxyEditorUi.text(ctx, "Kareyi taşı", LoxyDesign.TYPE_ROW,
                LoxyDesign.WEIGHT_ROW, LoxyDesign.textPrimary(ctx));
        moveOps.addView(moveLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        moveOps.addView(LoxyEditorUi.roundButton(ctx, "◀", "Kareyi öne taşı", v -> moveFrame(-1)));
        moveOps.addView(LoxyEditorUi.roundButton(ctx, "▶", "Kareyi geriye taşı",
                v -> moveFrame(1)));
        col.addView(moveOps);

        LinearLayout holdRow = buttonRow(ctx);
        LinearLayout holdTexts = new LinearLayout(ctx);
        holdTexts.setOrientation(LinearLayout.VERTICAL);
        holdTexts.addView(LoxyEditorUi.text(ctx, "Bu karenin süresi", LoxyDesign.TYPE_ROW,
                LoxyDesign.WEIGHT_ROW, LoxyDesign.textPrimary(ctx)));
        mHoldLabel = LoxyEditorUi.text(ctx, "", LoxyDesign.TYPE_ROW_SUMMARY,
                LoxyDesign.WEIGHT_BODY, LoxyDesign.textSecondary(ctx));
        holdTexts.addView(mHoldLabel);
        holdRow.addView(holdTexts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        holdRow.addView(LoxyEditorUi.roundButton(ctx, "−", "Kısalt", v -> changeHold(-1)));
        holdRow.addView(LoxyEditorUi.roundButton(ctx, "+", "Uzat", v -> changeHold(1)));
        col.addView(holdRow);

        // ---- Speed and matrix
        col.addView(LoxyEditorUi.header(ctx, "Hız ve matris"));
        mFps = new Slider(mM3);
        mFps.setValueFrom(1f);
        mFps.setValueTo(12f);
        mFps.setStepSize(1f);
        mFps.setValue(fps());
        mFps.setContentDescription("Hız (adım/sn)");
        mFps.addOnChangeListener((s, value, fromUser) -> {
            if (!fromUser) return;
            Settings.Secure.putInt(mCr, LoxyKeys.LED_MATRIX_FPS, Math.round(value));
            mPreview.restart();
            updateLabels();
        });
        LinearLayout fpsRow = buttonRow(ctx);
        fpsRow.addView(LoxyEditorUi.text(ctx, "Hız", LoxyDesign.TYPE_ROW, LoxyDesign.WEIGHT_ROW,
                LoxyDesign.textPrimary(ctx)));
        fpsRow.addView(mFps, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(fpsRow);

        mSizeGroup = new MaterialButtonToggleGroup(mM3);
        mSizeGroup.setSingleSelection(true);
        mSizeGroup.setSelectionRequired(true);
        MaterialButton b5 = toggle("5 × 5");
        MaterialButton b10 = toggle("10 × 10");
        mSize5Id = b5.getId();
        mSize10Id = b10.getId();
        mSizeGroup.addView(b5);
        mSizeGroup.addView(b10);
        mSizeGroup.check(mAnim.size == 5 ? mSize5Id : mSize10Id);
        mSizeGroup.addOnButtonCheckedListener((g, id, checked) -> {
            if (!checked) return;
            int size = id == mSize5Id ? 5 : 10;
            if (size == mAnim.size) return;
            // Same drawing on the new matrix (nearest LED), so nothing is lost by switching.
            replace(mAnim.resized(size), mIndex);
        });
        LinearLayout sizeRow = buttonRow(ctx);
        sizeRow.addView(LoxyEditorUi.text(ctx, "Matris", LoxyDesign.TYPE_ROW,
                LoxyDesign.WEIGHT_ROW, LoxyDesign.textPrimary(ctx)), new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        sizeRow.addView(mSizeGroup);
        col.addView(sizeRow);

        // ---- Library
        col.addView(LoxyEditorUi.header(ctx, "Kaydedilen animasyonlar"));
        LinearLayout saveRow = buttonRow(ctx);
        saveRow.addView(button("Farklı kaydet", false, v -> askSave(ctx)));
        saveRow.addView(button("Ekranı kapat ve dene", true,
                v -> LoxyRealTests.screenOff(ctx)));
        col.addView(saveRow);
        mLibraryList = new LinearLayout(ctx);
        mLibraryList.setOrientation(LinearLayout.VERTICAL);
        col.addView(mLibraryList);

        col.addView(LoxyEditorUi.header(ctx, "Hazır animasyonlar"));
        LinearLayout presets = new LinearLayout(ctx);
        presets.setOrientation(LinearLayout.VERTICAL);
        String[] names = Presets.NAMES;
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            LoxyLedAnimation p = Presets.build(idx, mAnim.size);
            LinearLayout row = LoxyEditorUi.row(ctx, null, names[i],
                    p.frames.size() + " kare", thumbFor(ctx, p));
            LoxyEditorUi.card(row, LoxyEditorUi.position(i, names.length));
            row.setOnClickListener(v -> confirmLoad(ctx, names[idx],
                    () -> replace(Presets.build(idx, mAnim.size), 0)));
            presets.addView(row, cardParams(ctx));
        }
        col.addView(presets);

        rebuildStrip();
        rebuildLibrary(ctx);
        select(Math.min(mIndex, mAnim.frames.size() - 1));
        return scroll;
    }

    @Override
    public void onResume() {
        super.onResume();
        // The AOD style or the flicker may have changed on the AOD page.
        if (mAodHint != null) {
            mAodHint.setVisibility(AOD_LED.equals(LoxyKeys.getString(mCr, LoxyKeys.AOD_STYLE,
                    "")) ? View.GONE : View.VISIBLE);
        }
        mPreview.start();
    }

    @Override
    public void onPause() {
        super.onPause();
        mPreview.stop();
    }

    // ------------------------------------------------------------------ model edits
    interface FrameEdit {
        void apply(boolean[] frame);
    }

    private boolean[] frame() {
        return mAnim.frames.get(mIndex);
    }

    private void edit(FrameEdit e) {
        boolean[] before = frame().clone();
        e.apply(frame());
        mEditor.popChanged(before, frame());
        changed();
    }

    private void shiftFrame(int dx, int dy) {
        int n = mAnim.size;
        boolean[] src = frame().clone();
        edit(f -> {
            for (int y = 0; y < n; y++) {
                for (int x = 0; x < n; x++) {
                    // Wraps around, so a marquee can be built by shifting frame after frame.
                    int sx = ((x - dx) % n + n) % n;
                    int sy = ((y - dy) % n + n) % n;
                    f[y * n + x] = src[sy * n + sx];
                }
            }
        });
    }

    private void addFrame(boolean duplicate) {
        if (mAnim.frames.size() >= LoxyLedAnimation.MAX_FRAMES) {
            toast("En fazla " + LoxyLedAnimation.MAX_FRAMES + " kare");
            return;
        }
        boolean[] f = duplicate ? frame().clone() : new boolean[mAnim.size * mAnim.size];
        mAnim.frames.add(mIndex + 1, f);
        mAnim.holds.add(mIndex + 1, mAnim.holds.get(mIndex));
        rebuildStrip();
        select(mIndex + 1);
        changed();
    }

    private void deleteFrame() {
        if (mAnim.frames.size() <= 1) {
            toast("Son kare silinemez; Temizle ile boşaltabilirsin");
            return;
        }
        mAnim.frames.remove(mIndex);
        mAnim.holds.remove(mIndex);
        rebuildStrip();
        select(Math.min(mIndex, mAnim.frames.size() - 1));
        changed();
    }

    private void moveFrame(int dir) {
        int to = mIndex + dir;
        if (to < 0 || to >= mAnim.frames.size()) return;
        boolean[] f = mAnim.frames.remove(mIndex);
        int hold = mAnim.holds.remove(mIndex);
        mAnim.frames.add(to, f);
        mAnim.holds.add(to, hold);
        rebuildStrip();
        select(to);
        changed();
    }

    private void changeHold(int delta) {
        int h = LoxyLedAnimation.clampHold(mAnim.holds.get(mIndex) + delta);
        if (h == mAnim.holds.get(mIndex)) return;
        mAnim.holds.set(mIndex, h);
        changed();
    }

    /** Replaces the whole animation (size switch, a saved or ready one). */
    private void replace(LoxyLedAnimation anim, int index) {
        if (anim.frames.isEmpty()) {
            anim.frames.add(new boolean[anim.size * anim.size]);
            anim.holds.add(1);
        }
        mAnim = anim;
        mSizeGroup.check(mAnim.size == 5 ? mSize5Id : mSize10Id);
        mEditor.resetPops();
        rebuildStrip();
        select(Math.min(index, mAnim.frames.size() - 1));
        changed();
    }

    /** Every edit is the AOD's animation at once. */
    private void changed() {
        try {
            mAnim.write(mCr);
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not store the LED animation", e);
        }
        for (FrameThumb t : mThumbs) t.invalidate();
        mEditor.invalidate();
        mPreview.restart();
        updateLabels();
    }

    private int fps() {
        return Math.max(1, Math.min(12, LoxyKeys.getInt(mCr, LoxyKeys.LED_MATRIX_FPS, 4)));
    }

    private void updateLabels() {
        int fps = fps();
        int n = mAnim.frames.size();
        float loop = mAnim.totalSteps() / (float) fps;
        mInfo.setText(n == 1 ? "Tek kare · " + mAnim.size + " × " + mAnim.size
                : String.format(Locale.getDefault(), "%d kare · %.1f sn döngü · %d adım/sn", n,
                        loop, fps));
        mFrameLabel.setText("Kare " + (mIndex + 1) + " / " + n);
        int hold = mAnim.holds.get(mIndex);
        mHoldLabel.setText(String.format(Locale.getDefault(), "%d adım · %.2f sn", hold,
                hold / (float) fps));
    }

    private void select(int index) {
        mIndex = Math.max(0, Math.min(mAnim.frames.size() - 1, index));
        for (int i = 0; i < mThumbs.size(); i++) mThumbs.get(i).setSelected(i == mIndex);
        FrameThumb t = mIndex < mThumbs.size() ? mThumbs.get(mIndex) : null;
        if (t != null) {
            t.pop();
            mStripScroll.post(() -> mStripScroll.smoothScrollTo(
                    Math.max(0, t.getLeft() - mStripScroll.getWidth() / 3), 0));
        }
        mEditor.invalidate();
        updateLabels();
    }

    // ------------------------------------------------------------------ frame strip
    private void rebuildStrip() {
        Context ctx = mStrip.getContext();
        mStrip.removeAllViews();
        mThumbs.clear();
        int s = LoxyEditorUi.dp(ctx, 60);
        for (int i = 0; i < mAnim.frames.size(); i++) {
            FrameThumb t = new FrameThumb(ctx, i);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(s, s);
            lp.setMarginEnd(LoxyEditorUi.dp(ctx, 8));
            mStrip.addView(t, lp);
            mThumbs.add(t);
        }
    }

    // ------------------------------------------------------------------ library
    private File libraryFile(Context ctx) {
        return new File(ctx.createDeviceProtectedStorageContext().getFilesDir(), LIBRARY_FILE);
    }

    private JSONArray readLibrary(Context ctx) {
        File f = libraryFile(ctx);
        if (!f.canRead()) return new JSONArray();
        try {
            return new JSONArray(new String(Files.readAllBytes(f.toPath()),
                    StandardCharsets.UTF_8));
        } catch (Exception e) {
            Log.w(TAG, "Unreadable LED library", e);
            return new JSONArray();
        }
    }

    private void writeLibrary(Context ctx, JSONArray lib) {
        File f = libraryFile(ctx);
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(lib.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            Log.w(TAG, "Could not save the LED library", e);
            toast("Kaydedilemedi");
            return;
        }
        if (!tmp.renameTo(f)) toast("Kaydedilemedi");
    }

    private void askSave(Context ctx) {
        EditText name = new EditText(mM3);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        name.setSingleLine();
        name.setHint("Animasyon adı");
        FrameLayout box = new FrameLayout(mM3);
        int pad = LoxyEditorUi.dp(ctx, 24);
        box.setPadding(pad, LoxyEditorUi.dp(ctx, 8), pad, 0);
        box.addView(name);
        new MaterialAlertDialogBuilder(mM3)
                .setTitle("Animasyonu kaydet")
                .setView(box)
                .setNegativeButton("Vazgeç", null)
                .setPositiveButton("Kaydet", (d, w) -> {
                    String n = name.getText().toString().trim();
                    if (TextUtils.isEmpty(n)) {
                        toast("Bir ad yaz");
                        return;
                    }
                    save(ctx, n);
                })
                .show();
    }

    private void save(Context ctx, String name) {
        JSONArray lib = readLibrary(ctx);
        JSONArray out = new JSONArray();
        try {
            // Same name: the new version replaces the old one, at the top.
            out.put(mAnim.toJson(name));
            for (int i = 0; i < lib.length(); i++) {
                JSONObject o = lib.optJSONObject(i);
                if (o != null && !name.equals(o.optString("name"))) out.put(o);
            }
        } catch (JSONException e) {
            toast("Kaydedilemedi");
            return;
        }
        writeLibrary(ctx, out);
        rebuildLibrary(ctx);
        toast("“" + name + "” kaydedildi");
    }

    private void delete(Context ctx, String name) {
        JSONArray lib = readLibrary(ctx);
        JSONArray out = new JSONArray();
        for (int i = 0; i < lib.length(); i++) {
            JSONObject o = lib.optJSONObject(i);
            if (o != null && !name.equals(o.optString("name"))) out.put(o);
        }
        writeLibrary(ctx, out);
        rebuildLibrary(ctx);
    }

    private void rebuildLibrary(Context ctx) {
        mLibraryList.removeAllViews();
        JSONArray lib = readLibrary(ctx);
        if (lib.length() == 0) {
            mLibraryList.addView(LoxyEditorUi.body(ctx,
                    "Henüz kayıt yok. Çizdiğin animasyonu “Farklı kaydet” ile sakla."));
            return;
        }
        for (int i = 0; i < lib.length(); i++) {
            JSONObject o = lib.optJSONObject(i);
            if (o == null) continue;
            String name = o.optString("name");
            LoxyLedAnimation a = LoxyLedAnimation.fromJson(o);
            if (a.frames.isEmpty()) continue;
            MaterialButton del = new MaterialButton(mM3, null,
                    com.google.android.material.R.attr.materialButtonOutlinedStyle);
            del.setText("Sil");
            del.setOnClickListener(v -> new MaterialAlertDialogBuilder(mM3)
                    .setTitle("“" + name + "” silinsin mi?")
                    .setNegativeButton("Vazgeç", null)
                    .setPositiveButton("Sil", (d, w) -> delete(ctx, name))
                    .show());
            LinearLayout trailing = new LinearLayout(ctx);
            trailing.setGravity(Gravity.CENTER_VERTICAL);
            View thumb = thumbFor(ctx, a);
            trailing.addView(thumb);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.setMarginStart(LoxyEditorUi.dp(ctx, 8));
            trailing.addView(del, dlp);
            LinearLayout row = LoxyEditorUi.row(ctx, null, name,
                    a.frames.size() + " kare · " + a.size + " × " + a.size, trailing);
            LoxyEditorUi.card(row, LoxyEditorUi.position(i, lib.length()));
            row.setOnClickListener(v -> confirmLoad(ctx, name,
                    () -> replace(LoxyLedAnimation.fromJson(o), 0)));
            mLibraryList.addView(row, cardParams(ctx));
        }
    }

    private void confirmLoad(Context ctx, String name, Runnable load) {
        new MaterialAlertDialogBuilder(mM3)
                .setTitle("“" + name + "” yüklensin mi?")
                .setMessage("Şu anki çizimin yerini alır ve AOD'da hemen oynar. Saklamak "
                        + "istersen önce “Farklı kaydet”.")
                .setNegativeButton("Vazgeç", null)
                .setPositiveButton("Yükle", (d, w) -> load.run())
                .show();
    }

    // ------------------------------------------------------------------ small views
    private View aodHint(Context ctx) {
        LinearLayout row = LoxyEditorUi.row(ctx, null, "AOD'da LED matris kapalı",
                "Her zaman açık ekran stili şu an başka bir stil", null);
        MaterialButton on = new MaterialButton(mM3, null,
                com.google.android.material.R.attr.materialButtonTonalStyle);
        on.setText("LED'i seç");
        on.setOnClickListener(v -> {
            Settings.Secure.putString(mCr, LoxyKeys.AOD_STYLE, AOD_LED);
            row.setVisibility(View.GONE);
        });
        row.addView(on);
        LoxyEditorUi.card(row, LoxyEditorUi.position(0, 1));
        row.setLayoutParams(cardParams(ctx));
        return row;
    }

    private LinearLayout.LayoutParams cardParams(Context ctx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        int m = LoxyEditorUi.dp(ctx, LoxyDesign.PAGE_MARGIN);
        lp.setMargins(m, 0, m, LoxyEditorUi.dp(ctx, 2));
        return lp;
    }

    private LinearLayout buttonRow(Context ctx) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int h = LoxyEditorUi.dp(ctx, LoxyDesign.PAGE_MARGIN + LoxyDesign.CARD_PADDING);
        row.setPadding(h, LoxyEditorUi.dp(ctx, 4), h, LoxyEditorUi.dp(ctx, 4));
        return row;
    }

    private MaterialButton button(CharSequence label, boolean tonal, View.OnClickListener l) {
        MaterialButton b = new MaterialButton(mM3, null, tonal
                ? com.google.android.material.R.attr.materialButtonTonalStyle
                : com.google.android.material.R.attr.materialButtonStyle);
        b.setText(label);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMarginEnd(LoxyEditorUi.dp(mM3, 8));
        b.setLayoutParams(lp);
        return b;
    }

    private MaterialButton toggle(CharSequence label) {
        MaterialButton b = new MaterialButton(mM3, null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle);
        b.setId(View.generateViewId());
        b.setText(label);
        b.setCheckable(true);
        return b;
    }

    interface BoolListener {
        void onChanged(boolean value);
    }

    private View switchRow(Context ctx, CharSequence title, CharSequence summary, boolean value,
            BoolListener l) {
        MaterialSwitch sw = new MaterialSwitch(mM3);
        sw.setChecked(value);
        sw.setOnCheckedChangeListener((b, on) -> l.onChanged(on));
        LinearLayout row = LoxyEditorUi.row(ctx, null, title, summary, sw);
        row.setOnClickListener(v -> sw.toggle());
        LoxyEditorUi.card(row, LoxyEditorUi.position(0, 1));
        row.setLayoutParams(cardParams(ctx));
        return row;
    }

    private View thumbFor(Context ctx, LoxyLedAnimation a) {
        View v = new View(ctx) {
            private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override
            protected void onDraw(Canvas c) {
                int pad = getWidth() / 10;
                LoxyLedAnimation.drawFrame(c, mPaint, a.size, a.frames.get(0), pad, pad,
                        getWidth() - 2 * pad, getHeight() - 2 * pad, 0, false);
            }
        };
        v.setBackground(new LoxySquircleDrawable(0xFF000000, LoxyEditorUi.dp(ctx, 10))
                .setExponent(LoxySquircle.N_ICON));
        int s = LoxyEditorUi.dp(ctx, 40);
        v.setLayoutParams(new LinearLayout.LayoutParams(s, s));
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return v;
    }

    private void toast(CharSequence s) {
        android.widget.Toast.makeText(mStrip.getContext(), s, android.widget.Toast.LENGTH_SHORT)
                .show();
    }

    // ------------------------------------------------------------------ preview
    /** The animation as the AOD plays it: same drawing, speed, holds and flicker. */
    private final class PreviewView extends View implements Choreographer.FrameCallback {
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private long mStart;
        private long mStep = -1;
        private boolean mRunning;
        private boolean mFlicker;

        PreviewView(Context ctx) {
            super(ctx);
            setBackground(new LoxySquircleDrawable(0xFF000000, LoxyEditorUi.dp(ctx, 28))
                    .setExponent(LoxySquircle.N_ICON));
        }

        void start() {
            mFlicker = LoxyKeys.getBool(mCr, LoxyKeys.LED_MATRIX_FLICKER, true);
            if (mRunning) return;
            mRunning = true;
            restart();
        }

        void stop() {
            mRunning = false;
            Choreographer.getInstance().removeFrameCallback(this);
        }

        void restart() {
            mStart = 0;
            mStep = -1;
            if (!mRunning) {
                invalidate();
                return;
            }
            Choreographer.getInstance().removeFrameCallback(this);
            Choreographer.getInstance().postFrameCallback(this);
        }

        @Override
        public void doFrame(long now) {
            if (!mRunning) return;
            if (mStart == 0) mStart = now;
            long step = (now - mStart) / (1_000_000_000L / fps());
            if (step != mStep) {
                mStep = step;
                invalidate();
            }
            Choreographer.getInstance().postFrameCallback(this);
        }

        @Override
        protected void onDraw(Canvas c) {
            float pad = getWidth() * 0.09f;
            mAnim.draw(c, mPaint, pad, pad, getWidth() - 2 * pad, getHeight() - 2 * pad,
                    Math.max(0, mStep), mFlicker);
        }
    }

    // ------------------------------------------------------------------ frame thumbnail
    private final class FrameThumb extends View {
        private final int mPos;
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mRing = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path mPath = new Path();
        private final RectF mRect = new RectF();
        private final LoxySpringValue mScale;

        FrameThumb(Context ctx, int pos) {
            super(ctx);
            mPos = pos;
            setBackground(new LoxySquircleDrawable(0xFF000000, LoxyEditorUi.dp(ctx, 14))
                    .setExponent(LoxySquircle.N_ICON));
            mRing.setStyle(Paint.Style.STROKE);
            mRing.setStrokeWidth(LoxyEditorUi.dp(ctx, 2.5f));
            mRing.setColor(LoxyDesign.accent(ctx));
            mScale = new LoxySpringValue(1f, POP, (v, vel, done) -> {
                setScaleX(v);
                setScaleY(v);
            });
            setContentDescription("Kare " + (pos + 1));
            setOnClickListener(v -> select(mPos));
        }

        void pop() {
            mScale.snapTo(0.86f);
            mScale.animateTo(1f);
        }

        @Override
        protected void onDraw(Canvas c) {
            if (mPos >= mAnim.frames.size()) return;
            float pad = getWidth() * 0.12f;
            LoxyLedAnimation.drawFrame(c, mPaint, mAnim.size, mAnim.frames.get(mPos), pad, pad,
                    getWidth() - 2 * pad, getHeight() - 2 * pad, 0, false);
            if (isSelected()) {
                float half = mRing.getStrokeWidth() / 2f;
                mRect.set(half, half, getWidth() - half, getHeight() - half);
                mPath.reset();
                LoxySquircle.addRect(mPath, mRect, LoxyEditorUi.dp(getContext(), 14) - half,
                        LoxySquircle.N_ICON);
                c.drawPath(mPath, mRing);
            }
        }
    }

    // ------------------------------------------------------------------ editor
    /**
     * The big matrix. A stroke lights or clears LEDs (the first LED decides); each changed LED
     * pops with its own spring (stepped together on one frame callback, no per-frame
     * allocation). With onion skin the previous frame shows faintly in the accent colour.
     */
    private final class EditorView extends View implements Choreographer.FrameCallback {
        private final Paint mOn = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mOff = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mGhost = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float[] mPop = new float[100];
        private final float[] mPopV = new float[100];
        private boolean mAnimating;
        private long mLast;
        private Boolean mPaintValue;
        private boolean mStrokeChanged;
        private int mLastCell = -1;

        EditorView(Context ctx) {
            super(ctx);
            setBackground(new LoxySquircleDrawable(0xFF000000, LoxyEditorUi.dp(ctx, 28))
                    .setExponent(LoxySquircle.N_ICON));
            int rgb = LoxyLedAnimation.LED_RGB;
            mOn.setColor((LoxyLedAnimation.ALPHA_ON << 24) | rgb);
            mOff.setColor((LoxyLedAnimation.ALPHA_OFF << 24) | rgb);
            mGhost.setColor(LoxyDesign.withAlpha(LoxyDesign.accent(ctx), 0.45f));
            mGhost.setStyle(Paint.Style.STROKE);
            mGhost.setStrokeWidth(LoxyEditorUi.dp(ctx, 1.5f));
            resetPops();
            setContentDescription("LED çizim alanı");
        }

        void resetPops() {
            java.util.Arrays.fill(mPop, 1f);
            java.util.Arrays.fill(mPopV, 0f);
        }

        /** Pops every LED that differs between {@code before} and {@code after}. */
        void popChanged(boolean[] before, boolean[] after) {
            for (int i = 0; i < after.length && i < mPop.length; i++) {
                if (before[i] != after[i]) kick(i, after[i]);
            }
        }

        private void kick(int i, boolean on) {
            mPop[i] = on ? 0.35f : 1.35f;
            mPopV[i] = 0f;
            if (!mAnimating) {
                mAnimating = true;
                mLast = 0;
                Choreographer.getInstance().postFrameCallback(this);
            }
        }

        @Override
        public void doFrame(long now) {
            float dt = mLast == 0 ? 1f / 60f : Math.min(1f / 30f, (now - mLast) / 1e9f);
            mLast = now;
            float k = POP[0];
            float c = 2f * POP[1] * (float) Math.sqrt(k);
            float h = dt / 4f;
            boolean moving = false;
            for (int i = 0; i < mPop.length; i++) {
                if (mPop[i] == 1f && mPopV[i] == 0f) continue;
                for (int s = 0; s < 4; s++) {
                    mPopV[i] += (-k * (mPop[i] - 1f) - c * mPopV[i]) * h;
                    mPop[i] += mPopV[i] * h;
                }
                if (Math.abs(mPop[i] - 1f) < 0.002f && Math.abs(mPopV[i]) < 0.02f) {
                    mPop[i] = 1f;
                    mPopV[i] = 0f;
                } else {
                    moving = true;
                }
            }
            invalidate();
            mAnimating = moving;
            if (moving) Choreographer.getInstance().postFrameCallback(this);
        }

        @Override
        protected void onDetachedFromWindow() {
            Choreographer.getInstance().removeFrameCallback(this);
            mAnimating = false;
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int n = mAnim.size;
            float pad = getWidth() * 0.05f;
            float cell = (Math.min(getWidth(), getHeight()) - 2 * pad) / n;
            float r = cell * LoxyLedAnimation.RADIUS;
            boolean[] f = frame();
            boolean[] prev = mOnion && mIndex > 0 ? mAnim.frames.get(mIndex - 1) : null;
            for (int i = 0; i < n * n; i++) {
                float cx = pad + (i % n) * cell + cell / 2f;
                float cy = pad + (i / n) * cell + cell / 2f;
                if (f[i]) {
                    canvas.drawCircle(cx, cy, r * mPop[i], mOn);
                } else {
                    canvas.drawCircle(cx, cy, r * Math.min(1f, mPop[i]), mOff);
                    if (prev != null && prev[i]) canvas.drawCircle(cx, cy, r * 0.82f, mGhost);
                }
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            int n = mAnim.size;
            float pad = getWidth() * 0.05f;
            float cell = (Math.min(getWidth(), getHeight()) - 2 * pad) / n;
            int x = (int) Math.floor((e.getX() - pad) / cell);
            int y = (int) Math.floor((e.getY() - pad) / cell);
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                getParent().requestDisallowInterceptTouchEvent(true);
                mPaintValue = null;
                mStrokeChanged = false;
                mLastCell = -1;
            }
            boolean inside = x >= 0 && y >= 0 && x < n && y < n;
            if (inside && (action == MotionEvent.ACTION_DOWN
                    || action == MotionEvent.ACTION_MOVE)) {
                int i = y * n + x;
                boolean[] f = frame();
                if (mPaintValue == null) mPaintValue = !f[i];
                if (i != mLastCell && f[i] != mPaintValue) {
                    f[i] = mPaintValue;
                    mStrokeChanged = true;
                    kick(i, f[i]);
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    invalidate();
                }
                mLastCell = i;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                getParent().requestDisallowInterceptTouchEvent(false);
                mPaintValue = null;
                if (mStrokeChanged) changed();
                mStrokeChanged = false;
                if (action == MotionEvent.ACTION_UP) performClick();
            }
            return true;
        }

        @Override
        public boolean performClick() {
            return super.performClick();
        }
    }

    // ------------------------------------------------------------------ ready-made animations
    /** Ready animations, drawn for the current matrix size. */
    private static final class Presets {
        static final String[] NAMES = {"Kalp atışı", "Dönen ışık", "Yağmur", "Dalga"};

        static LoxyLedAnimation build(int which, int size) {
            LoxyLedAnimation a = new LoxyLedAnimation(size);
            int n = a.size;
            switch (which) {
                case 0: // heart beat: small, big, small, rest
                    add(a, heart(n, false), 2);
                    add(a, heart(n, true), 1);
                    add(a, heart(n, false), 1);
                    add(a, heart(n, true), 3);
                    break;
                case 1: { // a comet running around a ring
                    int steps = n == 5 ? 8 : 12;
                    for (int s = 0; s < steps; s++) {
                        boolean[] f = new boolean[n * n];
                        for (int t = 0; t < 3; t++) {
                            double ang = 2 * Math.PI * (s - t) / steps;
                            float rad = n == 5 ? 1.7f : 3.6f;
                            int x = Math.round((n - 1) / 2f + rad * (float) Math.cos(ang));
                            int y = Math.round((n - 1) / 2f + rad * (float) Math.sin(ang));
                            f[clamp(y, n) * n + clamp(x, n)] = true;
                        }
                        add(a, f, 1);
                    }
                    break;
                }
                case 2: { // rain: drops with a short tail
                    int[] cols = n == 5 ? new int[] {0, 2, 4} : new int[] {1, 3, 4, 6, 8};
                    int[] phase = n == 5 ? new int[] {0, 3, 1} : new int[] {0, 5, 2, 7, 3};
                    for (int s = 0; s < n; s++) {
                        boolean[] f = new boolean[n * n];
                        for (int c = 0; c < cols.length; c++) {
                            int y = (s + phase[c]) % n;
                            f[y * n + cols[c]] = true;
                            if (y > 0 && n == 10) f[(y - 1) * n + cols[c]] = true;
                        }
                        add(a, f, 1);
                    }
                    break;
                }
                default: { // sine wave travelling to the right
                    int steps = 8;
                    for (int s = 0; s < steps; s++) {
                        boolean[] f = new boolean[n * n];
                        for (int x = 0; x < n; x++) {
                            double v = Math.sin(2 * Math.PI * (x / (double) n - s / (double) steps));
                            int y = Math.round((n - 1) / 2f - (float) v * (n - 1) / 2.6f);
                            f[clamp(y, n) * n + x] = true;
                        }
                        add(a, f, 1);
                    }
                }
            }
            return a;
        }

        private static void add(LoxyLedAnimation a, boolean[] f, int hold) {
            a.frames.add(f);
            a.holds.add(hold);
        }

        private static int clamp(int v, int n) {
            return Math.max(0, Math.min(n - 1, v));
        }

        static boolean[] heart(int n, boolean big) {
            String[] rows;
            if (n == 5) {
                rows = big ? new String[] {".X.X.", "XXXXX", "XXXXX", ".XXX.", "..X.."}
                        : new String[] {".....", ".X.X.", ".XXX.", "..X..", "....."};
            } else {
                rows = big ? new String[] {
                        "..........", ".XX....XX.", "XXXX..XXXX", "XXXXXXXXXX", "XXXXXXXXXX",
                        ".XXXXXXXX.", "..XXXXXX..", "...XXXX...", "....XX....", ".........."}
                        : new String[] {
                        "..........", "..........", "..XX..XX..", ".XXXXXXXX.", ".XXXXXXXX.",
                        "..XXXXXX..", "...XXXX...", "....XX....", "..........", ".........."};
            }
            boolean[] f = new boolean[n * n];
            for (int y = 0; y < n; y++) {
                for (int x = 0; x < n; x++) f[y * n + x] = rows[y].charAt(x) == 'X';
            }
            return f;
        }
    }
}
