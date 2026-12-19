/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy.ltd;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.Log;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.widget.AbsSeekBar;
import android.widget.ActionMenuView;
import android.widget.CompoundButton;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toolbar;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.slider.Slider;
import com.loxy.common.LoxySpringValue;

import java.util.WeakHashMap;

/**
 * Item 250 (16 Dec, "ayarlarda cam kullanman gereken yerlerde kullanmıyorsun"): the FUNCTION layer of Settings in
 * the system glass, exactly where Apple uses Liquid Glass (LOXY_SIVI_CAM_YERLERI.md):
 * <ul>
 *   <li>B1 #3 navigation bar: the back button and the toolbar's icon buttons are glass circles (the expressive back
 *       button's own solid circle is cleared, the glyph stays), text buttons glass capsules;</li>
 *   <li>B1 #5 search field: the homepage search bar is a glass capsule (its solid card is cleared);</li>
 *   <li>B1 #12 / D2 switches, sliders, seek bars: the knob turns into glass while a finger is on it (the value
 *       under it shows through the glass), springs bigger, follows the knob, and turns solid again when it settles.</li>
 * </ul>
 * Rows, cards and lists are the CONTENT layer and never get glass (D3). Every look follows Loxy UI (the kind of the
 * places "dugme", "arama", "tutamak"; "Kapalı" there = no glass, the knob then stays solid). Nothing here may break a
 * page: every step is guarded.
 */
public final class LoxySettingsGlass {
    private static final String TAG = "LoxySettingsGlass";
    private static final String BUTTON = "dugme";
    private static final String SEARCH = "arama";
    private static final String KNOB = "tutamak";
    private static final String BAR = "sekme_cubugu";
    /** SettingsLib's expressive floating toolbar (Material): Apple's toolbar, B1 #4. Matched by name (no link). */
    private static final String FLOATING_TOOLBAR =
            "com.google.android.material.floatingtoolbar.FloatingToolbarLayout";
    /** The glass circle of a navigation button (Apple: 44 pt; the expressive back button's own circle is 40 dp). */
    private static final float BUTTON_DP = 40f;
    private static final float TEXT_BUTTON_H_DP = 36f;
    /** Knob lens: a bit bouncy, as Apple's knob morph. */
    private static final float[] LENS_SPRING = {700f, 0.72f};

    private static final WeakHashMap<Object, Boolean> sDone = new WeakHashMap<>();
    private static final WeakHashMap<View, Lens> sLens = new WeakHashMap<>();

    private LoxySettingsGlass() {}

    /** Scans the activity's window on every layout (rows are bound and toolbar icons set late). */
    public static void install(Activity activity) {
        try {
            final View decor = activity.getWindow().getDecorView();
            if (sDone.containsKey(decor)) return;
            sDone.put(decor, Boolean.TRUE);
            decor.getViewTreeObserver().addOnGlobalLayoutListener(() -> scan(decor));
        } catch (Throwable t) {
            Log.w(TAG, "install", t);
        }
    }

    private static void scan(View v) {
        try {
            if (v instanceof Toolbar) {
                toolbar((Toolbar) v);
            } else if (v instanceof Slider || v instanceof AbsSeekBar
                    || (v instanceof CompoundButton && isSwitch(v))) {
                knob(v);
            } else if (v.getId() == com.android.settings.R.id.search_action_bar) {
                search(v);
            } else if (FLOATING_TOOLBAR.equals(v.getClass().getName())) {
                bar(v);
            }
            if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) scan(g.getChildAt(i));
            }
        } catch (Throwable t) {
            Log.w(TAG, "scan", t);
        }
    }

    private static boolean isSwitch(View v) {
        return v instanceof android.widget.Switch || v instanceof androidx.appcompat.widget.SwitchCompat;
    }

    // ------------------------------------------------------------------ navigation bar buttons

    private static void toolbar(Toolbar toolbar) {
        View nav = toolbar.getNavigationView();
        if (nav instanceof ImageButton && nav.isClickable()) {
            circle(nav);
            if (nav.isLoxyGlass()) clearFill(((ImageButton) nav).getDrawable());
        }
        for (int i = 0; i < toolbar.getChildCount(); i++) {
            View c = toolbar.getChildAt(i);
            if (!(c instanceof ActionMenuView)) continue;
            ActionMenuView m = (ActionMenuView) c;
            for (int j = 0; j < m.getChildCount(); j++) {
                View item = m.getChildAt(j);
                if (item instanceof TextView && ((TextView) item).getText().length() > 0) {
                    capsule(item);
                } else {
                    circle(item);
                }
            }
        }
    }

    /** The expressive back button draws its own solid circle (layer 0): cleared, the glass is the circle now. */
    private static void clearFill(Drawable d) {
        if (!(d instanceof LayerDrawable) || sDone.containsKey(d)) return;
        sDone.put(d, Boolean.TRUE);
        LayerDrawable ld = (LayerDrawable) d.mutate();
        if (ld.getNumberOfLayers() > 1 && ld.getDrawable(0) instanceof GradientDrawable) {
            ((GradientDrawable) ld.getDrawable(0)).setColor(Color.TRANSPARENT);
        }
    }

    private static void circle(View v) {
        if (v == null || sDone.containsKey(v)) return;
        sDone.put(v, Boolean.TRUE);
        final float max = BUTTON_DP * v.getResources().getDisplayMetrics().density;
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline o) {
                float s = Math.min(max, Math.min(view.getWidth(), view.getHeight()));
                if (s < 1f) {
                    o.setRoundRect(0, 0, 1, 1, 0.5f);
                    o.setAlpha(0f);
                    return;
                }
                int l = Math.round((view.getWidth() - s) / 2f);
                int t = Math.round((view.getHeight() - s) / 2f);
                o.setRoundRect(l, t, l + Math.round(s), t + Math.round(s), s / 2f);
            }
        });
        v.setLoxyGlassPlace(BUTTON);
        if (!v.isLoxyGlass()) v.setLoxyGlassPlace(null);
    }

    private static void capsule(View v) {
        if (v == null || sDone.containsKey(v)) return;
        sDone.put(v, Boolean.TRUE);
        final float hMax = TEXT_BUTTON_H_DP * v.getResources().getDisplayMetrics().density;
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline o) {
                float h = Math.min(hMax, view.getHeight());
                if (h < 1f || view.getWidth() < 1) {
                    o.setRoundRect(0, 0, 1, 1, 0.5f);
                    o.setAlpha(0f);
                    return;
                }
                int t = Math.round((view.getHeight() - h) / 2f);
                o.setRoundRect(0, t, view.getWidth(), t + Math.round(h), h / 2f);
            }
        });
        v.setLoxyGlassPlace(BUTTON);
        if (!v.isLoxyGlass()) v.setLoxyGlassPlace(null);
    }

    // ------------------------------------------------------------------ search field

    private static void search(View bar) {
        if (sDone.containsKey(bar)) return;
        sDone.put(bar, Boolean.TRUE);
        // the place "Kapalı" in Loxy UI: the stock search card stays
        bar.setLoxyGlassPlace(SEARCH);
        if (!bar.isLoxyGlass()) {
            bar.setLoxyGlassPlace(null);
            return;
        }
        if (bar.getParent() instanceof MaterialCardView) {
            MaterialCardView card = (MaterialCardView) bar.getParent();
            card.setCardBackgroundColor(Color.TRANSPARENT);
            card.setStrokeWidth(0);
            card.setCardElevation(0f);
        }
        TypedValue tv = new TypedValue();
        ColorStateList ripple = ColorStateList.valueOf(0x1FFFFFFF);
        if (bar.getContext().getTheme().resolveAttribute(android.R.attr.colorControlHighlight, tv, true)) {
            ripple = tv.resourceId != 0 ? bar.getContext().getColorStateList(tv.resourceId)
                    : ColorStateList.valueOf(tv.data);
        }
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        bar.setBackground(new RippleDrawable(ripple, null, mask));
        bar.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline o) {
                int w = view.getWidth();
                int h = view.getHeight();
                if (w < 1 || h < 1) {
                    o.setRoundRect(0, 0, 1, 1, 0.5f);
                    o.setAlpha(0f);
                    return;
                }
                o.setRoundRect(0, 0, w, h, h / 2f);
            }
        });
        bar.setClipToOutline(true);
    }

    /** The floating toolbar: its own fill off, the bar itself is the glass (only when the place is glass). */
    private static void bar(View v) {
        if (sDone.containsKey(v)) return;
        sDone.put(v, Boolean.TRUE);
        v.setLoxyGlassPlace(BAR);
        if (!v.isLoxyGlass()) {
            v.setLoxyGlassPlace(null);
            return;
        }
        Drawable bg = v.getBackground();
        if (bg != null) {
            bg.mutate();
            bg.setAlpha(0);
        }
    }

    // ------------------------------------------------------------------ knobs (switch, slider, seek bar)

    private static void knob(View v) {
        if (sDone.containsKey(v)) return;
        sDone.put(v, Boolean.TRUE);
        if (!(v instanceof Slider) && !(v instanceof AbsSeekBar) && !v.isClickable()) {
            // a switch the row toggles (it never gets the finger's UP): the glass shows on the row's tap and rides
            // the knob while it slides
            row(v);
            return;
        }
        // A touch listener that never consumes: the widget's own touch handling runs as before.
        v.setOnTouchListener((view, e) -> {
            try {
                Lens lens = lens(view);
                if (lens != null) {
                    int a = e.getActionMasked();
                    if (a == MotionEvent.ACTION_DOWN) {
                        lens.down(view);
                    } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                        lens.up(view);
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "knob", t);
            }
            return false;
        });
    }

    private static void row(View sw) {
        View row = null;
        for (android.view.ViewParent p = sw.getParent(); p instanceof View; p = p.getParent()) {
            if (((View) p).isClickable()) {
                row = (View) p;
                break;
            }
        }
        if (row == null || sDone.containsKey(row)) return;
        sDone.put(row, Boolean.TRUE);
        row.setOnTouchListener((r, e) -> {
            try {
                if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                    // rows are recycled: the switch is looked up at the tap
                    View s = findSwitch(r);
                    Lens lens = s != null ? lens(s) : null;
                    if (lens != null) {
                        lens.down(s);
                        lens.up(s);
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "row", t);
            }
            return false;
        });
    }

    private static View findSwitch(View v) {
        if (v instanceof CompoundButton && isSwitch(v) && v.isShown()) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View f = findSwitch(g.getChildAt(i));
                if (f != null) return f;
            }
        }
        return null;
    }

    private static Lens lens(View target) {
        View root = target.getRootView();
        if (!(root instanceof ViewGroup)) return null;
        Lens l = sLens.get(root);
        if (l == null) {
            l = new Lens((ViewGroup) root);
            sLens.put(root, l);
        }
        return l;
    }

    /** The knob's rectangle in the widget's own coordinates, or false when it cannot be told. */
    static boolean thumbRect(View v, RectF out) {
        if (v instanceof Slider) {
            Slider s = (Slider) v;
            float span = s.getValueTo() - s.getValueFrom();
            float f = span > 0f ? (s.getValue() - s.getValueFrom()) / span : 0f;
            if (v.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) f = 1f - f;
            float pad = s.getTrackSidePadding();
            float track = Math.max(0f, v.getWidth() - 2f * pad);
            float cx = pad + f * track;
            float cy = v.getHeight() / 2f;
            float tw = Math.max(1f, s.getThumbWidth());
            float th = Math.max(1f, s.getThumbHeight());
            out.set(cx - tw / 2f, cy - th / 2f, cx + tw / 2f, cy + th / 2f);
            return true;
        }
        Drawable thumb = null;
        float dx = 0f;
        float dy = 0f;
        if (v instanceof AbsSeekBar) {
            AbsSeekBar b = (AbsSeekBar) v;
            thumb = b.getThumb();
            dx = b.getPaddingLeft() - b.getThumbOffset();
            dy = b.getPaddingTop();
        } else if (v instanceof android.widget.Switch) {
            thumb = ((android.widget.Switch) v).getThumbDrawable();
        } else if (v instanceof androidx.appcompat.widget.SwitchCompat) {
            thumb = ((androidx.appcompat.widget.SwitchCompat) v).getThumbDrawable();
        }
        if (thumb == null) return false;
        Rect b = thumb.getBounds();
        if (b.isEmpty()) return false;
        out.set(b.left + dx, b.top + dy, b.right + dx, b.bottom + dy);
        return true;
    }

    /**
     * One glass lens per window, in the window's overlay (only one knob is under a finger at a time). It grows from
     * the knob's own size (spring), follows the knob every frame (also while a switch's knob slides after the tap),
     * and shrinks back into it once the knob stands still. The solid knob fades out under it while it is glass.
     */
    private static final class Lens implements ViewTreeObserver.OnPreDrawListener {
        private final ViewGroup mRoot;
        private final View mGlass;
        private final LoxySpringValue mShow;
        private View mTarget;
        private boolean mAdded;
        private boolean mDown;
        private int mStill;
        private int mAfterUp;
        private final RectF mKnob = new RectF();
        private final RectF mLast = new RectF();
        private final int[] mA = new int[2];
        private final int[] mB = new int[2];
        // the knob's own look, taken back when the lens goes
        private Drawable mThumb;
        private ColorStateList mSliderTint;
        private float mSliderElevation;
        private boolean mHidden;

        Lens(ViewGroup root) {
            mRoot = root;
            mGlass = new View(root.getContext());
            mGlass.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline o) {
                    int w = view.getWidth();
                    int h = view.getHeight();
                    if (w < 1 || h < 1) {
                        o.setRoundRect(0, 0, 1, 1, 0.5f);
                        o.setAlpha(0f);
                        return;
                    }
                    o.setRoundRect(0, 0, w, h, Math.min(w, h) / 2f);
                }
            });
            mShow = new LoxySpringValue(0f, LENS_SPRING, (v, vel, settled) -> {
                place();
                if (settled && v < 0.01f) remove();
            });
        }

        void down(View target) {
            if (mTarget != null && mTarget != target) restoreThumb();
            mTarget = target;
            mDown = true;
            mStill = 0;
            mAfterUp = 0;
            if (!mAdded) {
                mRoot.getOverlay().add(mGlass);
                mRoot.getViewTreeObserver().addOnPreDrawListener(this);
                mAdded = true;
            }
            mGlass.setLoxyGlassPlace(KNOB);
            mShow.animateTo(1f);
        }

        void up(View target) {
            if (target != mTarget) return;
            mDown = false;
            mStill = 0;
            mAfterUp = 0;
        }

        @Override
        public boolean onPreDraw() {
            if (mTarget == null || !mTarget.isAttachedToWindow()) {
                mDown = false;
                mShow.animateTo(0f);
                return true;
            }
            place();
            if (!mDown) {
                // a switch's knob slides after the tap: shrink back once it has stood still for a few frames
                if (mKnob.equals(mLast)) mStill++; else mStill = 0;
                mAfterUp++;
                // (the click that slides a switch's knob comes a frame or two after the finger's UP)
                if ((mStill >= 3 && mAfterUp >= 8) || mAfterUp > 45) mShow.animateTo(0f);
            }
            mLast.set(mKnob);
            return true;
        }

        private void place() {
            if (mTarget == null) return;
            if (!thumbRect(mTarget, mKnob)) {
                mGlass.layout(0, 0, 0, 0);
                return;
            }
            mTarget.getLocationInWindow(mA);
            mRoot.getLocationInWindow(mB);
            float s = Math.max(0f, mShow.value());
            float cx = mKnob.centerX() + mA[0] - mB[0];
            float cy = mKnob.centerY() + mA[1] - mB[1];
            float kw = mKnob.width();
            float kh = mKnob.height();
            // the knob grows into a wider pill of glass (Apple: about 1.5 x 1.25)
            float w = kw * (1f + 0.5f * s);
            float h = kh * (1f + 0.25f * s);
            if (s < 0.02f) {
                w = 0f;
                h = 0f;
            }
            mGlass.layout(Math.round(cx - w / 2f), Math.round(cy - h / 2f),
                    Math.round(cx + w / 2f), Math.round(cy + h / 2f));
            // the solid knob fades out under the glass (only when the place really is glass)
            float hide = mGlass.isLoxyGlass() ? Math.min(1f, s * 1.6f) : 0f;
            thumbAlpha(1f - hide);
        }

        private void thumbAlpha(float a) {
            View t = mTarget;
            if (t instanceof Slider) {
                Slider s = (Slider) t;
                if (!mHidden) {
                    if (a > 0.99f) return;
                    mSliderTint = s.getThumbTintList();
                    mSliderElevation = s.getThumbElevation();
                    mHidden = true;
                }
                int base = mSliderTint != null ? mSliderTint.getDefaultColor() : Color.WHITE;
                int alpha = Math.round(Color.alpha(base) * a);
                s.setThumbTintList(ColorStateList.valueOf((base & 0x00FFFFFF) | (alpha << 24)));
                s.setThumbElevation(mSliderElevation * a);
                if (a > 0.99f) restoreThumb();
                return;
            }
            Drawable d = null;
            if (t instanceof AbsSeekBar) d = ((AbsSeekBar) t).getThumb();
            else if (t instanceof android.widget.Switch) d = ((android.widget.Switch) t).getThumbDrawable();
            else if (t instanceof androidx.appcompat.widget.SwitchCompat) {
                d = ((androidx.appcompat.widget.SwitchCompat) t).getThumbDrawable();
            }
            if (d == null) return;
            if (!mHidden) {
                if (a > 0.99f) return;
                mThumb = d.mutate();
                mHidden = true;
            }
            mThumb.setAlpha(Math.round(255 * Math.max(0f, Math.min(1f, a))));
            t.invalidate();
            if (a > 0.99f) restoreThumb();
        }

        private void restoreThumb() {
            if (!mHidden) return;
            mHidden = false;
            View t = mTarget;
            if (t instanceof Slider) {
                ((Slider) t).setThumbTintList(mSliderTint);
                ((Slider) t).setThumbElevation(mSliderElevation);
            } else if (mThumb != null) {
                mThumb.setAlpha(255);
            }
            mThumb = null;
            mSliderTint = null;
            if (t != null) t.invalidate();
        }

        private void remove() {
            restoreThumb();
            if (mAdded) {
                mRoot.getViewTreeObserver().removeOnPreDrawListener(this);
                mRoot.getOverlay().remove(mGlass);
                mAdded = false;
            }
            mTarget = null;
        }
    }
}
