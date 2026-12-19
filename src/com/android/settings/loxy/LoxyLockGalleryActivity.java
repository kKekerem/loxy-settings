/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.loxy.common.LoxySpringValue;
import com.loxy.common.LoxySquircle;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Item 142 / 188 (16 Dec): the lock screen gallery, "C · Deste" as the user chose it in Stüdyo (decision 64,
 * KilitGaleriRound): the saved lock screens lie on each other, the ones waiting behind show at the top and along the
 * right side, the ones passed slide off to the left. It opens from the lock screen worn now (full screen) shrinking
 * into the deck; swipe through the cards, tap the front one to wear it (it grows back to full screen), "Özelleştir"
 * edits the front one in the lock screen editor, "+" adds a copy of the worn one, a long press removes a card.
 * Springs only (Madde 24). Opened by a long press on the lock screen (SystemUI, after unlocking) and from Loxy UI.
 */
public final class LoxyLockGalleryActivity extends Activity {
    private static final String TAG = "LoxyLockGallery";
    private static final float[] OPEN = {380f, 0.9f};
    private static final float[] PAGE = {520f, 1f};
    private static final float[] PRESS = {1400f, 0.7f};

    private final ExecutorService mIo = Executors.newSingleThreadExecutor();
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final List<LoxyLockGallery.Entry> mEntries = new ArrayList<>();
    private final List<Bitmap> mPictures = new ArrayList<>();
    private Deste mDeste;
    private LinearLayout mButtons;
    private boolean mBusy;
    private boolean mEditing;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Window w = getWindow();
        w.setDecorFitsSystemWindows(false);
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        w.getAttributes().layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        Kok kok = new Kok(this);
        kok.setBackgroundColor(Color.BLACK);
        mDeste = new Deste(this);
        kok.addView(mDeste, new FrameLayout.LayoutParams(-1, -1));
        mButtons = new LinearLayout(this);
        mButtons.setOrientation(LinearLayout.HORIZONTAL);
        mButtons.setGravity(Gravity.CENTER_VERTICAL);
        TextView ozel = dugme("Özelleştir", 128, 18);
        ozel.setOnClickListener(v -> customise());
        TextView arti = dugme("+", 36, 24);
        arti.setContentDescription("Yeni kilit ekranı");
        arti.setOnClickListener(v -> add());
        mButtons.addView(ozel);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(36), dp(36));
        lp.setMarginStart(dp(18));
        mButtons.addView(arti, lp);
        mButtons.setAlpha(0f);
        kok.addView(mButtons, new FrameLayout.LayoutParams(-2, -2));
        setContentView(kok);
        load();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mEditing) {
            // back from the editor: the worn card keeps the edits
            mEditing = false;
            refreshWorn();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mIo.shutdown();
    }

    @Override
    public void onBackPressed() {
        if (mDeste.closing) return;
        // back to the lock screen worn now, without wearing another
        mDeste.close(indexOf(LoxyLockGallery.worn(this)), this::finishQuietly);
    }

    private void finishQuietly() {
        finish();
        overridePendingTransition(0, 0);
    }

    // ------------------------------------------------------------------ data

    private void load() {
        Rect screen = screen();
        mIo.execute(() -> {
            List<LoxyLockGallery.Entry> list = LoxyLockGallery.load(this);
            String worn = LoxyLockGallery.worn(this);
            // the worn card first takes what was edited since it was stored
            for (LoxyLockGallery.Entry e : list) {
                if (e.id.equals(worn)) LoxyLockGallery.snapshot(this, e);
            }
            LoxyLockGallery.save(this, list);
            List<Bitmap> pics = new ArrayList<>();
            for (LoxyLockGallery.Entry e : list) pics.add(picture(e, screen));
            mMain.post(() -> {
                if (isDestroyed()) return;
                mEntries.clear();
                mEntries.addAll(list);
                mPictures.clear();
                mPictures.addAll(pics);
                int i = Math.max(0, indexOf(worn));
                mDeste.start(i);
            });
        });
    }

    private Bitmap picture(LoxyLockGallery.Entry e, Rect screen) {
        // half size is plenty for a card at 64 % of the screen
        int w = Math.max(1, screen.width() / 2);
        int h = Math.max(1, screen.height() / 2);
        return LoxyLockGallery.picture(this, e, w, h, screen.width(), screen.height());
    }

    private Rect screen() {
        return getSystemService(WindowManager.class).getCurrentWindowMetrics().getBounds();
    }

    private int indexOf(String id) {
        for (int i = 0; i < mEntries.size(); i++) {
            if (mEntries.get(i).id.equals(id)) return i;
        }
        return 0;
    }

    private void refreshWorn() {
        Rect screen = screen();
        String worn = LoxyLockGallery.worn(this);
        int i = indexOf(worn);
        if (i >= mEntries.size()) return;
        LoxyLockGallery.Entry e = mEntries.get(i);
        mIo.execute(() -> {
            LoxyLockGallery.snapshot(this, e);
            LoxyLockGallery.save(this, mEntriesCopy());
            Bitmap b = picture(e, screen);
            mMain.post(() -> {
                if (i < mPictures.size()) mPictures.set(i, b);
                mDeste.invalidate();
            });
        });
    }

    private List<LoxyLockGallery.Entry> mEntriesCopy() {
        synchronized (mEntries) {
            return new ArrayList<>(mEntries);
        }
    }

    // ------------------------------------------------------------------ actions

    /** Wears card [i] (the worn one keeps its edits first) and grows it back to the whole screen. */
    private void wear(int i) {
        if (mBusy || i < 0 || i >= mEntries.size()) return;
        mBusy = true;
        LoxyLockGallery.Entry target = mEntries.get(i);
        String worn = LoxyLockGallery.worn(this);
        int w = indexOf(worn);
        LoxyLockGallery.Entry now = w < mEntries.size() ? mEntries.get(w) : null;
        List<LoxyLockGallery.Entry> list = mEntriesCopy();
        mIo.execute(() -> {
            if (now != null && !now.id.equals(target.id)) LoxyLockGallery.snapshot(this, now);
            boolean ok = LoxyLockGallery.wear(this, target);
            LoxyLockGallery.save(this, list);
            mMain.post(() -> {
                mBusy = false;
                if (!ok) Log.w(TAG, "Lock screen not worn");
                mDeste.close(i, this::finishQuietly);
            });
        });
    }

    private void customise() {
        if (mBusy || mEntries.isEmpty()) return;
        int i = Math.round(mDeste.page.value());
        LoxyLockGallery.Entry e = mEntries.get(Math.max(0, Math.min(mEntries.size() - 1, i)));
        // item 262 (user, 16 Dec): "Özelleştir" opens this screen's own section in Settings (Kilit ekranı ve AOD: the
        // editor, the gallery, AOD and the animations), not the editor alone
        Runnable edit = () -> {
            mEditing = true;
            Bundle section = new Bundle();
            section.putString(LoxyPageFragment.ARG_PAGE, "loxy_page_aod");
            startActivity(new Intent()
                    .setClassName("com.android.settings", "com.android.settings.Settings$LoxyDashboardActivity")
                    .putExtra(":settings:show_fragment_args", section));
        };
        if (e.id.equals(LoxyLockGallery.worn(this))) {
            edit.run();
            return;
        }
        // the editor edits the worn lock screen: the front card is worn first
        mBusy = true;
        String worn = LoxyLockGallery.worn(this);
        int w = indexOf(worn);
        LoxyLockGallery.Entry now = w < mEntries.size() ? mEntries.get(w) : null;
        List<LoxyLockGallery.Entry> list = mEntriesCopy();
        mIo.execute(() -> {
            if (now != null) LoxyLockGallery.snapshot(this, now);
            LoxyLockGallery.wear(this, e);
            LoxyLockGallery.save(this, list);
            mMain.post(() -> {
                mBusy = false;
                edit.run();
            });
        });
    }

    /** "+": a copy of the lock screen worn now, as the last card, and the deck goes to it. */
    private void add() {
        if (mBusy || mEntries.size() >= LoxyLockGallery.MAX) return;
        mBusy = true;
        Rect screen = screen();
        int n = mEntries.size() + 1;
        mIo.execute(() -> {
            LoxyLockGallery.Entry e = LoxyLockGallery.snapshot(this, null);
            e.name = LoxyLockGallery.name(this, n);
            Bitmap b = picture(e, screen);
            mMain.post(() -> {
                mBusy = false;
                mEntries.add(e);
                mPictures.add(b);
                List<LoxyLockGallery.Entry> list = mEntriesCopy();
                mIo.execute(() -> LoxyLockGallery.save(this, list));
                mDeste.page.animateTo(mEntries.size() - 1);
            });
        });
    }

    private void askDelete(int i) {
        if (mBusy || mEntries.size() <= 1 || i < 0 || i >= mEntries.size()) return;
        LoxyLockGallery.Entry e = mEntries.get(i);
        new AlertDialog.Builder(this)
                .setTitle(e.name)
                .setMessage("Bu kilit ekranı galeriden kaldırılsın mı?")
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton("Kaldır", (d, which) -> delete(i))
                .show();
    }

    private void delete(int i) {
        LoxyLockGallery.Entry e = mEntries.remove(i);
        Bitmap b = mPictures.remove(i);
        if (b != null) b.recycle();
        boolean wasWorn = e.id.equals(LoxyLockGallery.worn(this));
        List<LoxyLockGallery.Entry> list = mEntriesCopy();
        LoxyLockGallery.Entry next = list.get(Math.min(i, list.size() - 1));
        mIo.execute(() -> {
            LoxyLockGallery.delete(this, e);
            if (wasWorn) LoxyLockGallery.wear(this, next);
            LoxyLockGallery.save(this, list);
        });
        mDeste.page.animateTo(Math.min(i, mEntries.size() - 1));
        mDeste.invalidate();
    }

    // ------------------------------------------------------------------ views

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics()));
    }

    /** A capsule button of THE system glass ("dugme" place), white text. */
    private TextView dugme(String text, int widthDp, int sizeSp) {
        // item 263 (16 Dec): THE system button (glass capsule, spring press), not a drawn TextView; white label over
        // the wallpaper; no fake fallback fill
        com.android.internal.loxy.LoxyButton t = new com.android.internal.loxy.LoxyButton(this);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp == 18 ? 16 : sizeSp);
        t.setPadding(0, 0, 0, 0);
        t.setLayoutParams(new LinearLayout.LayoutParams(dp(widthDp), dp(36)));
        return t;
    }

    /** Puts the button row under the open deck. */
    private final class Kok extends FrameLayout {
        Kok(Context c) {
            super(c);
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            super.onLayout(changed, l, t, r, b);
            if (mDeste == null || mButtons == null) return;
            float u = getWidth() / 393f;
            float bottom = mDeste.cardBottom(1f);
            int x = (getWidth() - mButtons.getMeasuredWidth()) / 2;
            int y = Math.round(bottom + 34 * u - mButtons.getMeasuredHeight() / 2f);
            mButtons.layout(x, y, x + mButtons.getMeasuredWidth(), y + mButtons.getMeasuredHeight());
        }
    }

    /** The deck itself (KilitGaleriRound.GaleriOnizleme, DESTE). */
    private final class Deste extends View {
        final LoxySpringValue open;
        final LoxySpringValue page;
        final LoxySpringValue press;
        boolean closing;
        private final Paint mPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        private final Paint mText = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path mClip = new Path();
        private final RectF mCard = new RectF();
        private final Matrix mM = new Matrix();
        private final int mSlop;
        private VelocityTracker mVel;
        private float mDownX;
        private float mDownY;
        private float mDownPage;
        private boolean mDragging;
        private boolean mLong;
        private boolean mStarted;
        private Runnable mAfterClose;
        private final Runnable mLongPress = () -> {
            mLong = true;
            askDelete(Math.round(Deste.this.page.value()));
        };

        Deste(Context c) {
            super(c);
            mSlop = ViewConfiguration.get(c).getScaledTouchSlop();
            open = new LoxySpringValue(0f, OPEN, (v, vel, settled) -> {
                mButtons.setAlpha(Math.max(0f, Math.min(1f, v * 1.4f)));
                mButtons.setTranslationY((1f - Math.max(0f, Math.min(1f, v))) * 30 * u());
                invalidate();
                if (settled && closing && mAfterClose != null) {
                    Runnable r = mAfterClose;
                    mAfterClose = null;
                    r.run();
                }
            });
            page = new LoxySpringValue(0f, PAGE, (v, vel, settled) -> invalidate());
            press = new LoxySpringValue(0f, PRESS, (v, vel, settled) -> invalidate());
            mText.setColor(Color.WHITE);
            mText.setTextAlign(Paint.Align.CENTER);
            mText.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
            setContentDescription("Kilit ekranı galerisi");
        }

        void start(int i) {
            page.snapTo(i);
            mStarted = true;
            open.animateTo(1f);
            invalidate();
        }

        void close(int i, Runnable after) {
            closing = true;
            mAfterClose = after;
            page.animateTo(Math.max(0, Math.min(mEntries.size() - 1, i)));
            open.animateTo(0f);
            if (!mStarted) after.run();
        }

        private float u() {
            return getWidth() / 393f;
        }

        private float scale(float t) {
            return 1f - (1f - 0.64f) * t;
        }

        float cardBottom(float t) {
            float s = scale(t);
            return getHeight() / 2f - 36 * u() * t + getHeight() * s / 2f;
        }

        /** Card [i]'s rect at openness [t] and page [p]; false when it is not drawn. */
        private boolean place(int i, float t, float p, RectF out) {
            float u = u();
            float s = scale(t);
            float w = getWidth() * s;
            float h = getHeight() * s;
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f - 36 * u * t;
            float d = i - p;
            if (d < 0) {
                cx += d * (w + 18 * u);
            } else {
                // the cards waiting behind show at the top AND along the right side (note 51)
                float k = (float) Math.pow(0.92f, d * t);
                w *= k;
                h *= k;
                cy -= d * 11 * u * t;
                cx += d * 24 * u * t;
                if (d > 3.2f) return false;
            }
            out.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f);
            return out.right > -4 && out.left < getWidth() + 4;
        }

        @Override
        protected void onDraw(Canvas c) {
            c.drawColor(Color.BLACK);
            if (!mStarted || mPictures.isEmpty()) return;
            float t = Math.max(0f, open.value());
            float p = page.value();
            int front = Math.max(0, Math.min(mPictures.size() - 1, Math.round(p)));
            // the chosen card's own lock screen, dimmed, behind the deck
            Bitmap bg = mPictures.get(front);
            if (bg != null && t > 0.002f) {
                mPaint.setAlpha(Math.round(255 * Math.min(1f, t) * 0.35f));
                fill(c, bg, 0, 0, getWidth(), getHeight());
                mPaint.setAlpha(255);
            }
            for (int i = mPictures.size() - 1; i >= 0; i--) card(c, i, t, p);
            if (t > 0.01f && front < mEntries.size()) {
                float u = u();
                mText.setTextSize(15 * u);
                mText.setAlpha(Math.round(255 * Math.min(1f, t) * (1f - Math.min(1f, Math.abs(p - front) * 2f))));
                float top = getHeight() / 2f - 36 * u - getHeight() * scale(1f) / 2f;
                c.drawText(mEntries.get(front).name, getWidth() / 2f, top - 14 * u, mText);
                mText.setAlpha(255);
            }
        }

        private void card(Canvas c, int i, float t, float p) {
            if (!place(i, t, p, mCard)) return;
            Bitmap b = mPictures.get(i);
            if (b == null) return;
            if (Math.round(p) == i) {
                float k = 1f - 0.04f * Math.max(0f, press.value());
                float cx = mCard.centerX();
                float cy = mCard.centerY();
                mCard.set(cx - mCard.width() / 2f * k, cy - mCard.height() / 2f * k, cx + mCard.width() / 2f * k,
                        cy + mCard.height() / 2f * k);
            }
            float s = mCard.width() / getWidth();
            c.save();
            mClip.reset();
            float corner = 44 * getResources().getDisplayMetrics().density * Math.max(s, 0.35f);
            LoxySquircle.addRect(mClip, mCard, corner, LoxySquircle.N_CARD);
            c.clipPath(mClip);
            fill(c, b, mCard.left, mCard.top, mCard.right, mCard.bottom);
            if (i > p) {
                // cards waiting behind are a little darker
                float light = 1f - Math.min(0.55f, (i - p) * 0.22f * t);
                c.drawColor(Math.round(255 * (1f - light)) << 24);
            }
            c.restore();
        }

        private void fill(Canvas c, Bitmap b, float l, float t, float r, float bt) {
            float k = Math.max((r - l) / b.getWidth(), (bt - t) / b.getHeight());
            mM.setScale(k, k);
            mM.postTranslate(l + ((r - l) - b.getWidth() * k) / 2f, t + ((bt - t) - b.getHeight() * k) / 2f);
            c.drawBitmap(b, mM, mPaint);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (!mStarted || closing || mEntries.isEmpty()) return true;
            if (mVel == null) mVel = VelocityTracker.obtain();
            mVel.addMovement(e);
            float u = u();
            float spacing = getWidth() * scale(1f) + 18 * u;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    mDownX = e.getX();
                    mDownY = e.getY();
                    mDownPage = page.value();
                    mDragging = false;
                    mLong = false;
                    page.stop();
                    if (place(Math.round(mDownPage), 1f, mDownPage, mCard) && mCard.contains(mDownX, mDownY)) {
                        press.animateTo(1f);
                        postDelayed(mLongPress, ViewConfiguration.getLongPressTimeout());
                    }
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = e.getX() - mDownX;
                    if (!mDragging && Math.abs(dx) > mSlop) {
                        mDragging = true;
                        removeCallbacks(mLongPress);
                        press.animateTo(0f);
                    }
                    if (mDragging) {
                        float v = mDownPage - dx / spacing;
                        float max = mEntries.size() - 1;
                        // rubber band past the ends
                        if (v < 0) v = v / (1f - v * 2f);
                        if (v > max) v = max + (v - max) / (1f + (v - max) * 2f);
                        page.snapTo(v);
                        invalidate();
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    removeCallbacks(mLongPress);
                    press.animateTo(0f);
                    if (mDragging) {
                        mVel.computeCurrentVelocity(1000);
                        float fling = -mVel.getXVelocity() / spacing * 0.18f;
                        int target = Math.round(page.value() + fling);
                        page.animateTo(Math.max(0, Math.min(mEntries.size() - 1, target)));
                    } else if (!mLong && e.getActionMasked() == MotionEvent.ACTION_UP) {
                        int i = Math.round(page.value());
                        if (place(i, 1f, page.value(), mCard) && mCard.contains(e.getX(), e.getY())) {
                            wear(i);
                        }
                    }
                    mVel.recycle();
                    mVel = null;
                    return true;
                }
                default:
                    return true;
            }
        }
    }
}
