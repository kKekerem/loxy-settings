/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.settings.SettingsEnums;
import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.android.settings.core.InstrumentedFragment;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxySpringValue;
import com.loxy.common.LoxySprings;
import com.loxy.common.LoxySquircle;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The keyboard key editor ({@link LoxyKeys#KB_KEYMAP}, read by LatinIME's LoxyKeyOverrides):
 * tap a key, then choose what it types, how wide it is and where it sits in its row. Every change
 * is saved at once; the keyboard picks it up the next time it opens (the try field below).
 *
 * <p>Stored JSON: {@code {"keys":{"a":{"out":"x","w":1.2}},"order":{"turkish_q:0":[...]}}}.
 * Letters are lowercase; an order is per layout and letter row, so Q and F keep their own.
 */
public class LoxyKeyboardEditorFragment extends InstrumentedFragment {
    /** Layout set names and letter rows, as in LatinIME rows_turkish_q / rows_turkish_f. */
    private static final String[] LAYOUT_NAMES = {"turkish_q", "turkish_f"};
    private static final String[] LAYOUT_TITLES = {"Türkçe Q", "Türkçe F"};
    private static final String[][] LAYOUT_ROWS = {
        {"qwertyuıopğü", "asdfghjklşi", "zxcvbnmöç"},
        {"fgğıodrnhpqw", "uieaütkmlyşx", "jövcçzsb"},
    };
    /** Subtype id of Türkçe F in LatinIME method.xml (the selected subtype picks the layout). */
    private static final int SUBTYPE_TURKISH_F = 0x4c6f7846;
    private static final int KEYS_PER_ROW = 12;
    private static final float MIN_WIDTH = 0.5f;
    private static final float MAX_WIDTH = 2.5f;
    private static final float WIDTH_STEP = 0.1f;
    private static final int MAX_OUTPUT = 16;
    private static final Locale TR = Locale.forLanguageTag("tr");

    private int mLayout;
    private final List<List<String>> mRows = new ArrayList<>();
    private final Map<String, String> mOut = new HashMap<>();
    private final Map<String, Float> mWidth = new HashMap<>();
    /** Orders of the other layouts, kept as they are when this one is saved. */
    private final Map<String, JSONArray> mOtherOrders = new HashMap<>();
    private String mSelected;

    private KeysView mKeys;
    private TextView mSelectedTitle;
    private EditText mOutput;
    private TextView mWidthLabel;
    private final List<View> mKeyControls = new ArrayList<>();
    private final List<TextView> mLayoutButtons = new ArrayList<>();
    private boolean mBinding;

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.PAGE_UNKNOWN;
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle saved) {
        Context ctx = inflater.getContext();
        mLayout = Settings.Secure.getInt(ctx.getContentResolver(),
                Settings.Secure.SELECTED_INPUT_METHOD_SUBTYPE, 0) == SUBTYPE_TURKISH_F ? 1 : 0;
        load(ctx);

        ScrollView scroll = new ScrollView(ctx);
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, LoxyEditorUi.dp(ctx, 8), 0, LoxyEditorUi.dp(ctx, 28));
        scroll.addView(col);
        int pad = LoxyEditorUi.dp(ctx, LoxyDesign.PAGE_MARGIN);

        // Layout being edited.
        LinearLayout layouts = new LinearLayout(ctx);
        layouts.setGravity(Gravity.CENTER);
        layouts.setPadding(pad, LoxyEditorUi.dp(ctx, 6), pad, LoxyEditorUi.dp(ctx, 6));
        for (int i = 0; i < LAYOUT_NAMES.length; i++) {
            final int index = i;
            TextView b = LoxyEditorUi.button(ctx, LAYOUT_TITLES[i], i == mLayout, v -> {
                if (index == mLayout) return;
                save(ctx);
                mLayout = index;
                mSelected = null;
                load(ctx);
                ((ViewGroup) scroll.getParent()).post(() -> rebuildLayoutButtons(ctx));
                bind();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.setMarginStart(LoxyEditorUi.dp(ctx, 8));
            layouts.addView(b, lp);
            mLayoutButtons.add(b);
        }
        col.addView(layouts);

        mKeys = new KeysView(ctx);
        LinearLayout.LayoutParams keysLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        keysLp.setMargins(pad, LoxyEditorUi.dp(ctx, 8), pad, LoxyEditorUi.dp(ctx, 4));
        col.addView(mKeys, keysLp);
        col.addView(LoxyEditorUi.body(ctx, "Değiştirmek istediğiniz tuşa dokunun."));

        // Selected key.
        mSelectedTitle = LoxyEditorUi.header(ctx, "");
        col.addView(mSelectedTitle);

        mOutput = new EditText(ctx);
        mOutput.setSingleLine();
        mOutput.setFilters(new InputFilter[] {new InputFilter.LengthFilter(MAX_OUTPUT)});
        mOutput.setTextColor(LoxyDesign.textPrimary(ctx));
        mOutput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                if (mBinding || mSelected == null) return;
                String out = s.toString();
                if (out.isEmpty() || out.equals(mSelected)) {
                    mOut.remove(mSelected);
                } else {
                    mOut.put(mSelected, out);
                }
                save(ctx);
                mKeys.invalidate();
            }
        });
        LinearLayout outRow = LoxyEditorUi.row(ctx, null, "Ne yazsın",
                "Harf, işaret ya da kısa bir metin", null);
        LoxyEditorUi.card(outRow, LoxyEditorUi.position(0, 3));
        col.addView(outRow);
        LinearLayout outField = new LinearLayout(ctx);
        LoxyEditorUi.card(outField, LoxyEditorUi.position(1, 3));
        outField.addView(mOutput, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(outField);
        mKeyControls.add(mOutput);

        mWidthLabel = LoxyEditorUi.text(ctx, "", LoxyDesign.TYPE_ROW, LoxyDesign.WEIGHT_TITLE,
                LoxyDesign.textPrimary(ctx));
        mWidthLabel.setGravity(Gravity.CENTER);
        mWidthLabel.setMinWidth(LoxyEditorUi.dp(ctx, 56));
        LinearLayout widthCtl = new LinearLayout(ctx);
        widthCtl.setGravity(Gravity.CENTER_VERTICAL);
        TextView narrower = LoxyEditorUi.roundButton(ctx, "−", "Daralt", v -> stepWidth(ctx, -1));
        TextView wider = LoxyEditorUi.roundButton(ctx, "+", "Genişlet", v -> stepWidth(ctx, 1));
        widthCtl.addView(narrower);
        widthCtl.addView(mWidthLabel);
        widthCtl.addView(wider);
        mKeyControls.add(narrower);
        mKeyControls.add(wider);
        LinearLayout widthRow = LoxyEditorUi.row(ctx, null, "Genişlik",
                "Sıra toplam genişliğini korur", widthCtl);
        LoxyEditorUi.card(widthRow, LoxyEditorUi.position(1, 3));
        col.addView(widthRow);

        LinearLayout moveCtl = new LinearLayout(ctx);
        moveCtl.setGravity(Gravity.CENTER_VERTICAL);
        TextView left = LoxyEditorUi.roundButton(ctx, "‹", "Sola taşı", v -> move(ctx, -1));
        TextView right = LoxyEditorUi.roundButton(ctx, "›", "Sağa taşı", v -> move(ctx, 1));
        moveCtl.addView(left);
        moveCtl.addView(right);
        mKeyControls.add(left);
        mKeyControls.add(right);
        LinearLayout moveRow = LoxyEditorUi.row(ctx, null, "Yeri", "Sırasında sola ya da sağa",
                moveCtl);
        LoxyEditorUi.card(moveRow, LoxyEditorUi.position(2, 3));
        col.addView(moveRow);

        LinearLayout actions = new LinearLayout(ctx);
        actions.setGravity(Gravity.CENTER);
        actions.setPadding(pad, LoxyEditorUi.dp(ctx, 14), pad, LoxyEditorUi.dp(ctx, 6));
        TextView resetKey = LoxyEditorUi.button(ctx, "Bu tuşu sıfırla", false, v -> {
            if (mSelected == null) return;
            mOut.remove(mSelected);
            mWidth.remove(mSelected);
            save(ctx);
            bind();
        });
        mKeyControls.add(resetKey);
        actions.addView(resetKey);
        TextView resetAll = LoxyEditorUi.button(ctx, "Tümünü sıfırla", false, v -> {
            Settings.Secure.putString(ctx.getContentResolver(), LoxyKeys.KB_KEYMAP, "");
            mSelected = null;
            load(ctx);
            bind();
        });
        LinearLayout.LayoutParams resetLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        resetLp.setMarginStart(LoxyEditorUi.dp(ctx, 8));
        actions.addView(resetAll, resetLp);
        col.addView(actions);

        // The real keyboard: opens with the saved key map.
        col.addView(LoxyEditorUi.header(ctx, "Dene"));
        EditText tryField = new EditText(ctx);
        tryField.setHint("Buraya yazarak klavyeyi deneyin");
        tryField.setTextColor(LoxyDesign.textPrimary(ctx));
        LinearLayout tryRow = new LinearLayout(ctx);
        LoxyEditorUi.card(tryRow, LoxyEditorUi.position(0, 1));
        tryRow.addView(tryField, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(tryRow);

        bind();
        return scroll;
    }

    private void rebuildLayoutButtons(Context ctx) {
        int accent = LoxyDesign.accent(ctx);
        for (int i = 0; i < mLayoutButtons.size(); i++) {
            boolean on = i == mLayout;
            TextView b = mLayoutButtons.get(i);
            b.setTextColor(on ? Color.WHITE : accent);
            b.setBackground(new com.loxy.common.LoxySquircleDrawable(
                    on ? accent : LoxyDesign.withAlpha(accent, 0.14f),
                    LoxyDesign.dp(ctx, LoxyDesign.BUTTON_HEIGHT / 2f)));
        }
    }

    /** Shows the selected key in the controls. */
    private void bind() {
        mBinding = true;
        boolean has = mSelected != null;
        mSelectedTitle.setText(has
                ? "Seçili tuş: " + mSelected.toUpperCase(TR)
                : "Tuş seçilmedi");
        mOutput.setText(has ? mOut.getOrDefault(mSelected, "") : "");
        mOutput.setHint(has ? mSelected + " (kendisi)" : "");
        mWidthLabel.setText(String.format(Locale.ROOT, "%%%d",
                Math.round(100 * (has ? mWidth.getOrDefault(mSelected, 1f) : 1f))));
        for (View v : mKeyControls) LoxyEditorUi.setEnabled(v, has);
        mBinding = false;
        mKeys.invalidate();
    }

    private void stepWidth(Context ctx, int dir) {
        if (mSelected == null) return;
        float w = mWidth.getOrDefault(mSelected, 1f) + dir * WIDTH_STEP;
        w = Math.round(LoxyEditorUi.clamp(w, MIN_WIDTH, MAX_WIDTH) * 10f) / 10f;
        if (Math.abs(w - 1f) < 0.01f) {
            mWidth.remove(mSelected);
        } else {
            mWidth.put(mSelected, w);
        }
        save(ctx);
        bind();
    }

    private void move(Context ctx, int dir) {
        if (mSelected == null) return;
        for (List<String> row : mRows) {
            int i = row.indexOf(mSelected);
            if (i < 0) continue;
            int j = i + dir;
            if (j < 0 || j >= row.size()) return;
            row.set(i, row.get(j));
            row.set(j, mSelected);
            save(ctx);
            mKeys.invalidate();
            return;
        }
    }

    // ------------------------------------------------------------- storage
    private void load(Context ctx) {
        mRows.clear();
        mOut.clear();
        mWidth.clear();
        mOtherOrders.clear();
        String[] rows = LAYOUT_ROWS[mLayout];
        for (String r : rows) mRows.add(letters(r));
        String raw = Settings.Secure.getString(ctx.getContentResolver(), LoxyKeys.KB_KEYMAP);
        if (TextUtils.isEmpty(raw)) return;
        try {
            JSONObject o = new JSONObject(raw);
            JSONObject keys = o.optJSONObject("keys");
            if (keys != null) {
                for (Iterator<String> it = keys.keys(); it.hasNext(); ) {
                    String letter = it.next();
                    JSONObject k = keys.optJSONObject(letter);
                    if (k == null) continue;
                    String out = k.optString("out", "");
                    if (!out.isEmpty()) mOut.put(letter, out);
                    double w = k.optDouble("w", 1.0);
                    if (Math.abs(w - 1.0) > 0.01) mWidth.put(letter, (float) w);
                }
            }
            JSONObject order = o.optJSONObject("order");
            if (order != null) {
                String prefix = LAYOUT_NAMES[mLayout] + ":";
                for (Iterator<String> it = order.keys(); it.hasNext(); ) {
                    String key = it.next();
                    JSONArray a = order.optJSONArray(key);
                    if (a == null) continue;
                    if (!key.startsWith(prefix)) {
                        mOtherOrders.put(key, a);
                        continue;
                    }
                    int r = Integer.parseInt(key.substring(prefix.length()));
                    if (r < 0 || r >= mRows.size()) continue;
                    List<String> ordered = new ArrayList<>();
                    List<String> row = mRows.get(r);
                    for (int i = 0; i < a.length(); i++) {
                        String l = a.optString(i, "");
                        if (row.contains(l) && !ordered.contains(l)) ordered.add(l);
                    }
                    for (String l : row) if (!ordered.contains(l)) ordered.add(l);
                    mRows.set(r, ordered);
                }
            }
        } catch (JSONException | NumberFormatException e) {
            // a broken value: start from the stock layout
        }
    }

    private void save(Context ctx) {
        try {
            JSONObject keys = new JSONObject();
            for (Map.Entry<String, String> e : mOut.entrySet()) {
                keys.put(e.getKey(), new JSONObject().put("out", e.getValue()));
            }
            for (Map.Entry<String, Float> e : mWidth.entrySet()) {
                JSONObject k = keys.optJSONObject(e.getKey());
                if (k == null) {
                    k = new JSONObject();
                    keys.put(e.getKey(), k);
                }
                k.put("w", (double) e.getValue());
            }
            JSONObject order = new JSONObject();
            for (Map.Entry<String, JSONArray> e : mOtherOrders.entrySet()) {
                order.put(e.getKey(), e.getValue());
            }
            String[] stock = LAYOUT_ROWS[mLayout];
            for (int r = 0; r < mRows.size(); r++) {
                if (mRows.get(r).equals(letters(stock[r]))) continue;
                order.put(LAYOUT_NAMES[mLayout] + ":" + r, new JSONArray(mRows.get(r)));
            }
            JSONObject o = new JSONObject();
            if (keys.length() > 0) o.put("keys", keys);
            if (order.length() > 0) o.put("order", order);
            ContentResolver cr = ctx.getContentResolver();
            Settings.Secure.putString(cr, LoxyKeys.KB_KEYMAP, o.length() > 0 ? o.toString() : "");
        } catch (JSONException e) {
            // JSONObject.put only throws for NaN / infinite numbers, which widths never are
        }
    }

    private static List<String> letters(String row) {
        List<String> out = new ArrayList<>();
        row.codePoints().forEach(cp -> out.add(new String(Character.toChars(cp))));
        return out;
    }

    // ---------------------------------------------------------------- view
    /** The letter rows at their real proportions; tap selects a key. */
    private final class KeysView extends View {
        private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mText = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mHint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF mRect = new RectF();
        private final List<RectF> mHitRects = new ArrayList<>();
        private final List<String> mHitLetters = new ArrayList<>();
        private float mPop = 1f;
        private final LoxySpringValue mPopSpring;

        KeysView(Context c) {
            super(c);
            mText.setTextAlign(Paint.Align.CENTER);
            mText.setTypeface(Typeface.create(Typeface.DEFAULT, LoxyDesign.WEIGHT_TITLE, false));
            mHint.setTextAlign(Paint.Align.RIGHT);
            mPopSpring = new LoxySpringValue(1f, LoxySprings.BOUNCY, (val, vel, done) -> {
                mPop = val;
                invalidate();
            });
            setContentDescription("Klavye tuşları");
        }

        private float rowHeight() {
            return LoxyDesign.dp(getContext(), 48);
        }

        private float gap() {
            return LoxyDesign.dp(getContext(), 5);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int w = MeasureSpec.getSize(widthSpec);
            int h = Math.round(mRows.size() * rowHeight() + (mRows.size() - 1) * gap());
            setMeasuredDimension(w, h);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            Context c = getContext();
            int accent = LoxyDesign.accent(c);
            int keyFill = LoxyDesign.card(c);
            int functional = LoxyDesign.cardPressed(c);
            int ink = LoxyDesign.textPrimary(c);
            float unit = getWidth() / (float) KEYS_PER_ROW;
            float gap = gap();
            float rh = rowHeight();
            float radius = LoxyDesign.dp(c, 9);
            mText.setTextSize(LoxyDesign.dp(c, 19));
            mHint.setTextSize(LoxyDesign.dp(c, 10));
            mHint.setColor(LoxyDesign.textSecondary(c));
            mHitRects.clear();
            mHitLetters.clear();

            for (int r = 0; r < mRows.size(); r++) {
                List<String> row = mRows.get(r);
                boolean last = r == mRows.size() - 1;
                // Shift and delete share what the letters leave of the last row; the middle
                // row is centred (LatinIME's spacer).
                float side = last ? (KEYS_PER_ROW - row.size()) * unit / 2f : 0f;
                float offset = last ? 0f : (KEYS_PER_ROW - row.size()) * unit / 2f;
                float span = KEYS_PER_ROW * unit - 2 * side - 2 * offset;
                float scaled = 0f;
                for (String l : row) scaled += mWidth.getOrDefault(l, 1f);
                float slotUnit = span / Math.max(0.01f, scaled);
                float top = r * (rh + gap);
                float x = offset;
                if (last) {
                    drawKey(canvas, x, top, side, rh, gap, radius, functional, ink, "⇧", null);
                    x += side;
                }
                for (String l : row) {
                    float w = mWidth.getOrDefault(l, 1f) * slotUnit;
                    boolean sel = l.equals(mSelected);
                    String out = mOut.get(l);
                    String label = out != null ? out : l;
                    if (sel && mPop != 1f) {
                        canvas.save();
                        canvas.scale(mPop, mPop, x + w / 2f, top + rh / 2f);
                    }
                    drawKey(canvas, x, top, w, rh, gap, radius, sel ? accent : keyFill,
                            sel ? Color.WHITE : ink, label, out != null ? l : null);
                    if (sel && mPop != 1f) canvas.restore();
                    mHitRects.add(new RectF(x, top, x + w, top + rh));
                    mHitLetters.add(l);
                    x += w;
                }
                if (last) {
                    drawKey(canvas, x, top, side, rh, gap, radius, functional, ink, "⌫", null);
                }
            }
        }

        private void drawKey(Canvas canvas, float x, float top, float w, float h, float gap,
                float radius, int fill, int ink, String label, String original) {
            mRect.set(x + gap / 2f, top, x + w - gap / 2f, top + h);
            if (mRect.width() <= 0) return;
            mFill.setColor(fill);
            canvas.drawPath(LoxySquircle.rect(mRect, radius, LoxySquircle.N_TILE), mFill);
            mText.setColor(ink);
            String shown = label;
            float max = mRect.width() - LoxyDesign.dp(getContext(), 6);
            while (shown.length() > 1 && mText.measureText(shown) > max) {
                shown = shown.substring(0, shown.length() - 1);
            }
            float baseline = mRect.centerY() - (mText.descent() + mText.ascent()) / 2f;
            canvas.drawText(shown, mRect.centerX(), baseline, mText);
            if (original != null) {
                // The letter the key replaces, small in the corner.
                canvas.drawText(original, mRect.right - LoxyDesign.dp(getContext(), 4),
                        mRect.top - mHint.ascent() + LoxyDesign.dp(getContext(), 2), mHint);
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) return true;
            if (e.getActionMasked() != MotionEvent.ACTION_UP) return super.onTouchEvent(e);
            for (int i = 0; i < mHitRects.size(); i++) {
                if (mHitRects.get(i).contains(e.getX(), e.getY())) {
                    mSelected = mHitLetters.get(i);
                    mPopSpring.snapTo(0.86f);
                    mPopSpring.animateTo(1f);
                    performClick();
                    bind();
                    return true;
                }
            }
            return true;
        }

        @Override
        public boolean performClick() {
            return super.performClick();
        }
    }
}
