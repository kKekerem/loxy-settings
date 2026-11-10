/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.WallpaperManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.graphics.drawable.Drawable;
import android.hardware.biometrics.SensorLocationInternal;
import android.hardware.fingerprint.FingerprintManager;
import android.hardware.fingerprint.FingerprintSensorPropertiesInternal;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Choreographer;
import android.view.DisplayCutout;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;

import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyFxSources;
import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxySprings;
import com.loxy.common.LoxySquircle;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Live preview of the lock screen's unlock animations (Loxy UI > Güvenlik): the user's real lock
 * and home wallpapers, scaled from the real screen, with the SAME AGSL shaders, springs and
 * scripts SystemUI plays ({@link LoxyFxSources}, LoxyBiometricFx / LoxyUnlockFx) and the home
 * screen's zoom / slide of Launcher3 (LoxyUnlockEffects). Nothing is imitated by hand: a fingerprint
 * run is placed at the real sensor, a face run at the real front camera.
 */
final class LoxyUnlockPreview extends FrameLayout implements Choreographer.FrameCallback {
    private static final String TAG = "LoxyUnlockPreview";
    static final int MODE_SWIPE = 0;
    static final int MODE_FINGERPRINT = 1;
    static final int MODE_FACE = 2;

    // SystemUI LoxyBiometricFx variant colours.
    private static final int GREEN = 0xFF34C759;
    private static final int CYAN = 0xFF38BDF8;
    private static final int VIOLET = 0xFF8B5CF6;
    private static final int TEAL = 0xFF2DD4BF;
    private static final int PINK = 0xFFC084FC;
    /** Launcher3 LoxyUnlockEffects. */
    private static final float ZOOM_START_SCALE = 1.05f;
    private static final float SLIDE_START_DP = 28f;

    private final ImageView mHome;
    private final ImageView mLock;
    private final FxLayer mFx;
    private final ContentResolver mCr;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Map<String, RuntimeShader> mShaders = new HashMap<>();
    private final int[] mReal;
    private final float mDensity;

    private int mMode = MODE_SWIPE;
    private Run mRun;
    private RuntimeShader mUnlockShader;
    private String mUnlockId = "none";
    private final Spring mUnlock = new Spring(0f, 160f, 1f);
    private final Spring mHomeMotion = new Spring(0f, LoxySprings.BASELINE);
    private boolean mSlide;
    private boolean mUnlocking;
    private boolean mRelocking;
    private boolean mTicking;
    private long mLast;

    LoxyUnlockPreview(Context ctx) {
        super(ctx);
        mCr = ctx.getContentResolver();
        mDensity = ctx.getResources().getDisplayMetrics().density;
        mReal = LoxyEditorUi.screenSize(ctx);
        mHome = new ImageView(ctx);
        mHome.setScaleType(ImageView.ScaleType.CENTER_CROP);
        mLock = new ImageView(ctx);
        mLock.setScaleType(ImageView.ScaleType.CENTER_CROP);
        mFx = new FxLayer(ctx);
        addView(mHome, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        addView(mLock, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        addView(mFx, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        setBackgroundColor(Color.BLACK);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                // Loxy squircle (Madde 19); path outlines clip since API 33.
                o.setPath(LoxySquircle.rect(new RectF(0, 0, v.getWidth(), v.getHeight()),
                        LoxyDesign.dp(ctx, LoxyDesign.RADIUS_CARD), LoxySquircle.N_CARD));
            }
        });
        setClipToOutline(true);
        setContentDescription("Kilit açma önizlemesi");
        setOnClickListener(v -> play(mMode));
        loadWallpapers();
    }

    /** Aspect of the real screen (height / width). */
    float aspect() {
        return mReal[1] / (float) mReal[0];
    }

    /** Real px -> preview px. */
    private float scale() {
        return getWidth() > 0 ? getWidth() / (float) mReal[0] : 1f;
    }

    private void loadWallpapers() {
        WallpaperManager wm = WallpaperManager.getInstance(getContext());
        new Thread(() -> {
            Drawable home = null;
            Drawable lock = null;
            try {
                home = wm.getDrawable(WallpaperManager.FLAG_SYSTEM);
                lock = wm.getWallpaperId(WallpaperManager.FLAG_LOCK) > 0
                        ? wm.getDrawable(WallpaperManager.FLAG_LOCK) : home;
            } catch (RuntimeException e) {
                Log.w(TAG, "Wallpaper not readable (live wallpaper?)", e);
            }
            final Drawable h = home;
            final Drawable l = lock;
            mHandler.post(() -> {
                if (h != null) mHome.setImageDrawable(h);
                if (l != null) mLock.setImageDrawable(l);
                // A live wallpaper has no picture: black, as SystemUI shows nothing else either.
            });
        }, "LoxyUnlockPreviewWall").start();
    }

    // ------------------------------------------------------------------ public
    /** Plays the unlock as the lock screen would with the current settings. */
    void play(int mode) {
        mMode = mode;
        stopRun();
        resetUnlock();
        if (mode == MODE_FINGERPRINT) {
            mRun = fingerprintRun();
        } else if (mode == MODE_FACE) {
            mRun = faceRun();
        }
        if (mRun == null) beginUnlock();
        tick();
    }

    void stop() {
        mTicking = false;
        Choreographer.getInstance().removeFrameCallback(this);
        mHandler.removeCallbacksAndMessages(null);
    }

    // ------------------------------------------------------------------ unlock
    private void resetUnlock() {
        mHandler.removeCallbacksAndMessages(null);
        mUnlocking = false;
        mRelocking = false;
        mUnlock.snap(0f);
        mHomeMotion.snap(0f);
        mLock.setRenderEffect(null);
        mLock.setAlpha(1f);
        mHome.setScaleX(1f);
        mHome.setScaleY(1f);
        mHome.setTranslationY(0f);
    }

    /** Keyguard -> gone: SystemUI's unlock effect on the lock layer, Launcher3's home motion. */
    private void beginUnlock() {
        mUnlocking = true;
        mUnlockId = LoxyKeys.getString(mCr, LoxyKeys.UNLOCK_EFFECT, "none");
        mUnlockShader = null;
        String src = LoxyFxSources.unlockSource(mUnlockId);
        if (src != null && LoxyKeys.getInt(mCr, LoxyKeys.QUALITY_TIER, 0) < 3) {
            RuntimeShader s = shader(src);
            if (s != null && setUnlockUniforms(s)) mUnlockShader = s;
        }
        mSlide = "slide".equals(LoxyKeys.getString(mCr, LoxyKeys.UNLOCK_ANIM, "zoom"));
        float[] spring = LoxySprings.tuned(mCr, LoxySprings.BASELINE);
        mHomeMotion.stiffness = spring[0];
        mHomeMotion.damping = spring[1];
        mHomeMotion.snap(1f);
        mHomeMotion.target = 0f;
        mUnlock.snap(0f);
        mUnlock.target = 1f;
        applyUnlock();
    }

    private boolean setUnlockUniforms(RuntimeShader s) {
        float w = Math.max(1, mLock.getWidth());
        float h = Math.max(1, mLock.getHeight());
        int accent = LoxyDesign.accent(getContext());
        try {
            s.setFloatUniform("uRes", w, h);
            s.setFloatUniform("uOrigin", w / 2f, "ripple".equals(mUnlockId) ? h * 0.86f : h / 2f);
            s.setFloatUniform("uDp", mDensity * scale());
            s.setFloatUniform("uAccent", Color.red(accent) / 255f, Color.green(accent) / 255f,
                    Color.blue(accent) / 255f);
            return true;
        } catch (IllegalArgumentException e) {
            Log.w(TAG, "unlock effect " + mUnlockId + ": bad uniform", e);
            return false;
        }
    }

    private void applyUnlock() {
        float p = Math.max(0f, Math.min(1f, mUnlock.value));
        if (mUnlockShader != null) {
            try {
                mUnlockShader.setFloatUniform("uP", p);
                mLock.setRenderEffect(RenderEffect.createRuntimeShaderEffect(mUnlockShader,
                        "uContent"));
            } catch (RuntimeException e) {
                mUnlockShader = null;
                mLock.setRenderEffect(null);
            }
        } else {
            // "Yok": the lock screen simply goes away with the keyguard.
            mLock.setRenderEffect(null);
            mLock.setAlpha(1f - p);
        }
        float m = mHomeMotion.value;
        if (mSlide) {
            mHome.setTranslationY(m * SLIDE_START_DP * mDensity * scale());
        } else {
            float s = 1f + (ZOOM_START_SCALE - 1f) * m;
            mHome.setScaleX(s);
            mHome.setScaleY(s);
        }
    }

    // ------------------------------------------------------------------ frame clock
    private void tick() {
        if (mTicking) return;
        mTicking = true;
        mLast = 0;
        Choreographer.getInstance().postFrameCallback(this);
    }

    @Override
    public void doFrame(long now) {
        if (!mTicking) return;
        float dt = mLast == 0 ? 1f / 60f : Math.min(1f / 30f, (now - mLast) / 1e9f);
        mLast = now;
        boolean busy = false;
        if (mRun != null) {
            boolean done = mRun.step(dt);
            // The keyguard goes away once the biometric is accepted (SystemUI starts the
            // transition right after the success callback; the effect keeps playing over it).
            if (!mUnlocking && mRun.unlockReady()) beginUnlock();
            if (done) {
                mRun = null;
                mFx.invalidate();
            } else {
                busy = true;
                mFx.invalidate();
            }
        }
        if (mUnlocking) {
            mUnlock.step(dt);
            mHomeMotion.step(dt);
            applyUnlock();
            boolean settled = mUnlock.settled(0.002f) && mHomeMotion.settled(0.002f);
            if (!settled) busy = true;
        }
        if (busy) {
            Choreographer.getInstance().postFrameCallback(this);
            return;
        }
        mTicking = false;
        if (mRelocking) {
            mRelocking = false;
            resetUnlock();
        } else if (mUnlocking) {
            // Shown unlocked for a moment, then the lock screen comes back for the next try.
            mHandler.postDelayed(this::relock, 900);
        }
    }

    /** The lock screen returns through the same effect run backwards. */
    private void relock() {
        mRelocking = true;
        mUnlock.target = 0f;
        tick();
    }

    // ------------------------------------------------------------------ biometric runs
    private RuntimeShader shader(String src) {
        RuntimeShader s = mShaders.get(src);
        if (s == null) {
            try {
                s = new RuntimeShader(src);
            } catch (RuntimeException e) {
                Log.w(TAG, "Shader does not compile", e);
                return null;
            }
            mShaders.put(src, s);
        }
        return s;
    }

    /** Where SystemUI plays the fingerprint effect, in real px; [2] = reference size. */
    private float[] sensor() {
        FingerprintManager fpm = getContext().getSystemService(FingerprintManager.class);
        try {
            List<FingerprintSensorPropertiesInternal> props =
                    fpm != null ? fpm.getSensorPropertiesInternal() : null;
            if (props != null && !props.isEmpty()) {
                FingerprintSensorPropertiesInternal p = props.get(0);
                if (p.isAnyUdfpsType() || p.isAnySidefpsType()) {
                    SensorLocationInternal l = p.getLocation();
                    float r = p.isAnyUdfpsType() && l.sensorRadius > 0 ? l.sensorRadius
                            : 30f * mDensity;
                    return new float[] {l.sensorLocationX, l.sensorLocationY, r, 0f};
                }
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "No sensor properties", e);
        }
        // Rear sensor: SystemUI's own normalised point in front of it.
        float nx = 0.5f;
        float ny = 0.5f;
        try {
            Resources r = getContext().createPackageContext("com.android.systemui", 0)
                    .getResources();
            int ix = r.getIdentifier("loxy_rear_fingerprint_location_normalized_x", "dimen",
                    "com.android.systemui");
            int iy = r.getIdentifier("loxy_rear_fingerprint_location_normalized_y", "dimen",
                    "com.android.systemui");
            if (ix != 0) nx = r.getFloat(ix);
            if (iy != 0) ny = r.getFloat(iy);
        } catch (Exception ignored) {
            // SystemUI default (centre)
        }
        return new float[] {mReal[0] * nx, mReal[1] * ny, 36f * mDensity, 1f};
    }

    private Run fingerprintRun() {
        String variant = LoxyKeys.getString(mCr, LoxyKeys.FP_ANIM, "pressure_ripple");
        if ("off".equals(variant) || "minimal".equals(variant)) return null;
        float[] at = sensor();
        boolean rear = at[3] > 0f;
        String shown = rear && "pressure_ripple".equals(variant) ? "rear" : variant;
        int accent = LoxyDesign.accent(getContext());
        String src;
        float extent;
        int color2;
        float k;
        float z;
        Script script;
        float auxK = 40f;
        float auxZ = 1f;
        switch (shown) {
            case "rear": src = LoxyFxSources.FP_REAR; extent = 0f; color2 = accent; k = 90f;
                z = 1f; script = drift(BURST); auxK = 25f; break;
            case "prism": src = LoxyFxSources.FP_PRISM; extent = 0f; color2 = accent; k = 150f;
                z = 0.95f; script = drift(BURST); break;
            case "cyber": src = LoxyFxSources.FP_CYBER; extent = 9f; color2 = CYAN; k = 220f;
                z = 0.8f; script = drift(BURST); break;
            case "quantum": src = LoxyFxSources.FP_QUANTUM; extent = 0f; color2 = VIOLET;
                k = 140f; z = 0.9f; script = drift(BURST); break;
            case "ring": src = LoxyFxSources.FP_RING; extent = 4.5f; color2 = GREEN; k = 170f;
                z = 1f; script = chained(0.97f); auxK = 160f; auxZ = 0.95f; break;
            case "dotscan": src = LoxyFxSources.FP_DOTSCAN; extent = 6.5f; color2 = accent;
                k = 110f; z = 1f; script = chained(0.96f); break;
            case "aurora": src = LoxyFxSources.FP_AURORA; extent = 0f; color2 = TEAL; k = 90f;
                z = 1f; script = drift(BURST); auxK = 18f; break;
            case "glass": src = LoxyFxSources.FP_GLASS; extent = 6f; color2 = accent; k = 260f;
                z = 0.62f; script = chained(0.9f); auxK = 220f; break;
            case "bloom": src = LoxyFxSources.FP_BLOOM; extent = 5f; color2 = PINK; k = 200f;
                z = 0.7f; script = drift(BURST); auxK = 30f; break;
            case "pulse": src = LoxyFxSources.FP_PULSE; extent = 7.5f; color2 = accent; k = 120f;
                z = 1f; script = chained(0.3f); auxK = 120f; break;
            default: src = LoxyFxSources.FP_PRESSURE; extent = 3f; color2 = accent; k = 380f;
                z = 0.62f; script = drift(BURST); break;
        }
        RuntimeShader s = shader(src);
        if (s == null) return null;
        float sc = scale();
        float ox = at[0] * sc;
        float oy = at[1] * sc;
        float size = at[2] * sc;
        RectF bounds = new RectF(0, 0, getWidth(), getHeight());
        if (extent > 0f) {
            float e = extent * size;
            bounds.set(Math.max(0, ox - e), Math.max(0, oy - e), Math.min(getWidth(), ox + e),
                    Math.min(getHeight(), oy + e));
        }
        Run r = new Run(s, bounds, ox, oy, size, accent, color2, script, false);
        r.p.stiffness = k;
        r.p.damping = z;
        r.tune(mCr);
        r.aux.stiffness = auxK;
        r.aux.damping = auxZ;
        return r;
    }

    private Run faceRun() {
        String variant = LoxyKeys.getString(mCr, LoxyKeys.FACE_ANIM, "ring_sweep");
        if ("off".equals(variant) || "aosp".equals(variant)) return null;
        String src;
        switch (variant) {
            case "scan_line": src = LoxyFxSources.FACE_SCAN_LINE; break;
            case "glow_pulse": src = LoxyFxSources.FACE_GLOW_PULSE; break;
            case "particles": src = LoxyFxSources.FACE_PARTICLES; break;
            case "lock_morph": src = LoxyFxSources.FACE_LOCK_MORPH; break;
            case "iris": src = LoxyFxSources.FACE_IRIS; break;
            case "island_check": src = LoxyFxSources.FACE_ISLAND_CHECK; break;
            default: src = LoxyFxSources.FACE_RING_SWEEP; break;
        }
        RuntimeShader s = shader(src);
        if (s == null) return null;
        float sc = scale();
        // The front camera: the display cutout (as SystemUI without a face sensor location).
        float ox = mReal[0] / 2f;
        float oy = 18f * mDensity;
        float size = 11f * mDensity;
        DisplayCutout cut = getContext().getDisplay() != null
                ? getContext().getDisplay().getCutout() : null;
        if (cut != null && !cut.getBoundingRects().isEmpty()) {
            Rect b = cut.getBoundingRects().get(0);
            ox = b.exactCenterX();
            oy = b.exactCenterY();
            float half = Math.min(b.width(), b.height()) / 2f;
            if (half > 0f) size = half;
        }
        float bottomDp;
        switch (variant) {
            case "glow_pulse": bottomDp = 420f; break;
            case "particles": bottomDp = 340f; break;
            case "scan_line": bottomDp = 200f; break;
            default: bottomDp = 160f; break;
        }
        float bottom = (oy + bottomDp * mDensity) * sc;
        RectF bounds = new RectF(0, 0, getWidth(), Math.min(getHeight(), Math.max(bottom, 0f)));
        Run r = new Run(s, bounds, ox * sc, oy * sc, size * sc, LoxyDesign.accent(getContext()),
                GREEN, FACE_SCRIPT, true);
        r.p.stiffness = 240f;
        r.p.damping = 0.78f;
        r.tune(mCr);
        r.aux.stiffness = 1.2f;
        r.aux.damping = 1f;
        r.scanning = true;
        return r;
    }

    private void stopRun() {
        mRun = null;
        mFx.invalidate();
    }

    /** Draws the running biometric effect over the preview. */
    private final class FxLayer extends View {
        FxLayer(Context c) {
            super(c);
        }

        @Override
        protected void onDraw(Canvas c) {
            Run r = mRun;
            if (r == null) return;
            r.applyUniforms(getWidth(), getHeight(), mDensity * scale());
            c.drawRect(r.bounds, r.paint);
        }
    }

    // ------------------------------------------------------------------ SystemUI FxSpring / FxRun
    /** SystemUI FxSpring: x'' = -k (x - target) - 2 zeta sqrt(k) x', six sub-steps. */
    private static final class Spring {
        float value;
        float velocity;
        float target;
        float stiffness;
        float damping;

        Spring(float initial, float k, float z) {
            value = initial;
            target = initial;
            stiffness = k;
            damping = z;
        }

        Spring(float initial, float[] preset) {
            this(initial, preset[0], preset[1]);
        }

        void snap(float v) {
            value = v;
            target = v;
            velocity = 0f;
        }

        void step(float dt) {
            float c = 2f * damping * (float) Math.sqrt(stiffness);
            float h = dt / 6f;
            for (int i = 0; i < 6; i++) {
                float a = -stiffness * (value - target) - c * velocity;
                velocity += a * h;
                value += velocity * h;
            }
        }

        boolean settled(float eps) {
            return Math.abs(value - target) < eps && Math.abs(velocity) < eps * 12f;
        }
    }

    interface Script {
        /** Moves the spring targets; true when the effect is finished. */
        boolean step(Run r);
    }

    private static final class Run {
        final Paint paint = new Paint();
        final RuntimeShader shader;
        final RectF bounds;
        final float originX;
        final float originY;
        final float size;
        final int color1;
        final int color2;
        final Script script;
        final boolean face;
        final Spring p = new Spring(0f, 420f, 0.74f);
        final Spring fade = new Spring(0f, 900f, 0.85f);
        final Spring aux = new Spring(0f, 260f, 0.9f);
        final Spring scan = new Spring(0f, 220f, 1f);
        int phase;
        boolean scanning;
        boolean success;
        private final java.util.HashSet<String> mMissing = new java.util.HashSet<>();

        Run(RuntimeShader shader, RectF bounds, float ox, float oy, float size, int c1, int c2,
                Script script, boolean face) {
            this.shader = shader;
            this.bounds = bounds;
            this.originX = ox;
            this.originY = oy;
            this.size = size;
            this.color1 = c1;
            this.color2 = c2;
            this.script = script;
            this.face = face;
            paint.setShader(shader);
        }

        /** Loxy UI > Hareket speed / bounce, as FxRun.tune. */
        void tune(ContentResolver cr) {
            float speed = LoxyKeys.getInt(cr, LoxyKeys.MOTION_SPEED, 115) / 100f;
            int bounce = LoxyKeys.getInt(cr, LoxyKeys.MOTION_BOUNCE, 50);
            for (Spring s : new Spring[] {p, fade, aux, scan}) {
                s.stiffness *= speed * speed;
                s.damping = Math.max(0.35f, Math.min(1.2f, s.damping - (bounce - 50) / 250f));
            }
        }

        boolean step(float dt) {
            // Face: the camera "recognises" after about a scan and a half, then succeeds.
            if (face && scanning && !success && aux.value > 1.5f) {
                success = true;
                scanning = false;
            }
            boolean done = script.step(this);
            p.step(dt);
            fade.step(dt);
            aux.step(dt);
            scan.step(dt);
            return done;
        }

        /** SystemUI starts the keyguard exit when the biometric is accepted. */
        boolean unlockReady() {
            return face ? phase >= 10 && p.value > 0.6f : p.value > 0.5f;
        }

        void applyUniforms(int w, int h, float dp) {
            set("uRes", w, h);
            set("uOrigin", originX, originY);
            set("uP", p.value);
            set("uFade", Math.max(0f, Math.min(1f, fade.value)));
            set("uAux", aux.value);
            set("uScan", Math.max(0f, Math.min(1f, scan.value)));
            set("uSize", size);
            set("uDp", dp);
            set("uDir", 0f, 0f);
            set("uC1", Color.red(color1) / 255f, Color.green(color1) / 255f,
                    Color.blue(color1) / 255f, Color.alpha(color1) / 255f);
            set("uC2", Color.red(color2) / 255f, Color.green(color2) / 255f,
                    Color.blue(color2) / 255f, Color.alpha(color2) / 255f);
        }

        private void set(String name, float... v) {
            if (mMissing.contains(name)) return;
            try {
                shader.setFloatUniform(name, v);
            } catch (IllegalArgumentException e) {
                mMissing.add(name); // optimised away by the compiler
            }
        }
    }

    /** FxRun.BURST: p 0 -> 1, then fade out. */
    private static final Script BURST = r -> {
        if (r.phase == 0) {
            r.fade.target = 1f;
            r.p.target = 1f;
            r.phase = 1;
        } else if (r.phase == 1 && r.p.value > 0.92f) {
            r.fade.stiffness = Math.min(r.fade.stiffness, 160f);
            r.fade.damping = 1f;
            r.fade.target = 0f;
            r.phase = 2;
        }
        return r.phase == 2 && r.fade.value < 0.01f;
    };

    /** FxRun.chained: like BURST, aux follows once p passed {@code auxAt}. */
    private static Script chained(float auxAt) {
        return r -> {
            if (r.phase == 0) {
                r.fade.target = 1f;
                r.p.target = 1f;
                r.phase = 1;
            } else if (r.phase == 1 && r.p.value > auxAt) {
                r.aux.target = 1f;
                r.phase = 2;
            } else if (r.phase == 2 && r.aux.value > 0.9f) {
                r.fade.stiffness = Math.min(r.fade.stiffness, 160f);
                r.fade.damping = 1f;
                r.fade.target = 0f;
                r.phase = 3;
            }
            return r.phase == 3 && r.fade.value < 0.01f;
        };
    }

    /** LoxyBiometricFx.withDrift: aux drifts towards 1 meanwhile. */
    private static Script drift(Script base) {
        return r -> {
            r.aux.target = 1f;
            return base.step(r);
        };
    }

    /** LoxyBiometricFx.FACE_SCRIPT. */
    private static final Script FACE_SCRIPT = r -> {
        if (r.scanning && !r.success) {
            r.scan.target = 1f;
            r.fade.target = 1f;
            if (r.aux.value > r.aux.target - 0.5f) r.aux.target += 1f;
            if (r.phase == 20) r.phase = 0;
        } else {
            r.scan.target = 0f;
        }
        if (r.success && r.phase != 10 && r.phase != 11) {
            r.phase = 10;
            r.fade.target = 1f;
            r.p.target = 1f;
        }
        if (r.phase == 10 && r.p.value > 0.95f) {
            r.fade.stiffness = 150f;
            r.fade.damping = 1f;
            r.fade.target = 0f;
            r.phase = 11;
        }
        if (!r.success && !r.scanning && r.phase < 10) {
            r.fade.stiffness = 180f;
            r.fade.damping = 1f;
            r.fade.target = 0f;
            r.phase = 20;
        }
        return (r.phase == 11 || r.phase == 20) && r.fade.value < 0.01f && r.fade.target == 0f;
    };

    @Override
    protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }
}
