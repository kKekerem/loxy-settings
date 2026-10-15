/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.RuntimeShader;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;

import com.android.settings.R;
import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxySpringValue;

/**
 * The Loxy crystal as a real 3D glass object (About phone header).
 *
 * <p>A convex quartz-like polyhedron (hexagonal prism + long top point + short
 * bottom point, leaning like the logo) is ray traced per pixel in AGSL: fresnel
 * reflection of a spectral studio, refraction with dispersion (three indices),
 * one internal bounce on total internal reflection, Beer absorption tinted with
 * the crystal colour, and bright facet edges. The reference implementation is
 * D:/Loxy-HQ/tools/crystal3d/crystal_proto.py.
 *
 * <p>It spins around its own long axis (one turn per 14 s) and its colours make
 * one slow revolution every 40 s. Taps and drags add spin that a spring brings
 * back to the base speed (Madde 24: no durations). It only animates while it is
 * visible. Without RuntimeShader support it falls back to the 2D logo whose hue
 * still rotates.
 */
public class LoxyCrystalView extends View implements Choreographer.FrameCallback {
    private static final String TAG = "LoxyCrystalView";

    private static final float BASE_SPEED = (float) (2 * Math.PI / 14.0);   // rad/s
    private static final float HUE_SPEED = 360f / 40f;                      // deg/s
    private static final float TILT = (float) Math.toRadians(-24);
    private static final float[] BOOST_SPRING = {6f, 1.0f};                 // slow, no overshoot

    // Geometry, identical to crystal_proto.py.
    private static final float R_APO = 0.36f;
    private static final float HALF_H = 0.42f;
    private static final float TOP_TIP = 1.05f;
    private static final float BOT_TIP = -0.72f;

    private static final String AGSL = ""
            + "uniform float2 iResolution;\n"
            + "uniform float uSpin;\n"
            + "uniform float uHue;\n"
            + "uniform float uTilt;\n"
            + "uniform float uSamples;\n"
            + "uniform float4 uPlanes[18];\n"
            + "const float BRAND_HUE = 195.0;\n"
            + "float3 hsv(float h) {\n"
            + "  float3 k = mod(float3(5.0, 3.0, 1.0) + h / 60.0, 6.0);\n"
            + "  return 1.0 - clamp(min(k, 4.0 - k), 0.0, 1.0);\n"
            + "}\n"
            + "float3 rotY(float3 v, float a) { float c = cos(a); float s = sin(a);\n"
            + "  return float3(c * v.x + s * v.z, v.y, -s * v.x + c * v.z); }\n"
            + "float3 rotZ(float3 v, float a) { float c = cos(a); float s = sin(a);\n"
            + "  return float3(c * v.x - s * v.y, s * v.x + c * v.y, v.z); }\n"
            + "float3 toObj(float3 v) { return rotY(rotZ(v, -uTilt), -uSpin); }\n"
            + "float3 toWorld(float3 v) { return rotZ(rotY(v, uSpin), uTilt); }\n"
            + "float3 light(float3 d, float3 l, float hoff, float k, float sharp) {\n"
            + "  float lobe = exp(sharp * (dot(d, normalize(l)) - 1.0));\n"
            + "  return k * lobe * (0.30 + 0.70 * hsv(BRAND_HUE + uHue + hoff));\n"
            + "}\n"
            + "float3 env(float3 d) {\n"
            + "  float3 col = float3(0.06) + 0.10 * (d.y * 0.5 + 0.5);\n"
            + "  col += light(d, float3(-0.6, 0.7, -0.4), 0.0, 2.2, 7.0);\n"
            + "  col += light(d, float3(0.8, 0.3, -0.5), 38.0, 1.6, 6.0);\n"
            + "  col += light(d, float3(0.1, -0.8, -0.6), -40.0, 1.4, 5.0);\n"
            + "  col += light(d, float3(0.0, 0.2, 1.0), 15.0, 1.1, 3.0);\n"
            + "  return col;\n"
            + "}\n"
            // Leave the convex body from inside: exit distance, exit normal, edge gap.
            + "float exitInside(float3 p, float3 d, out float3 nOut, out float gap) {\n"
            + "  float best = 1e9; float second = 1e9; nOut = float3(0.0, 1.0, 0.0);\n"
            + "  for (int i = 0; i < 18; i++) {\n"
            + "    float4 pl = uPlanes[i];\n"
            + "    float nd = dot(pl.xyz, d);\n"
            + "    if (nd > 1e-6) {\n"
            + "      float t = (pl.w - dot(pl.xyz, p)) / nd;\n"
            + "      if (t < best) { second = best; best = t; nOut = pl.xyz; }\n"
            + "      else if (t < second) { second = t; }\n"
            + "    }\n"
            + "  }\n"
            + "  gap = second - best;\n"
            + "  return best;\n"
            + "}\n"
            + "float4 shade(float2 px) {\n"
            + "  float sx = px.x / iResolution.x * 2.0 - 1.0;\n"
            + "  float sy = 1.0 - px.y / iResolution.y * 2.0;\n"
            + "  float aspect = iResolution.y / iResolution.x;\n"
            + "  float3 o = toObj(float3(0.0, 0.05, -4.2));\n"
            + "  float3 d = toObj(normalize(float3(sx * 0.22, sy * 0.22 * aspect, 1.0)));\n"
            + "  float tIn = -1e9; float tSecond = -1e9; float tOut = 1e9;\n"
            + "  float3 n = float3(0.0, 0.0, -1.0);\n"
            + "  for (int i = 0; i < 18; i++) {\n"
            + "    float4 pl = uPlanes[i];\n"
            + "    float nd = dot(pl.xyz, d);\n"
            + "    float dist = pl.w - dot(pl.xyz, o);\n"
            + "    if (abs(nd) < 1e-6) { if (dist < 0.0) return float4(0.0); }\n"
            + "    else {\n"
            + "      float t = dist / nd;\n"
            + "      if (nd < 0.0) {\n"
            + "        if (t > tIn) { tSecond = tIn; tIn = t; n = pl.xyz; }\n"
            + "        else if (t > tSecond) { tSecond = t; }\n"
            + "      } else { tOut = min(tOut, t); }\n"
            + "    }\n"
            + "  }\n"
            + "  if (tIn >= tOut || tOut <= 0.0) return float4(0.0);\n"
            + "  float3 p = o + d * tIn;\n"
            + "  float cosi = clamp(-dot(d, n), 0.0, 1.0);\n"
            + "  float fres = 0.05 + 0.95 * pow(1.0 - cosi, 5.0);\n"
            + "  float3 refl = env(toWorld(reflect(d, n)));\n"
            + "  float3 tint = 0.35 + 0.65 * hsv(BRAND_HUE + uHue);\n"
            + "  float3 trans = float3(0.0);\n"
            + "  float innerEdge = 0.0;\n"
            + "  for (int ch = 0; ch < 3; ch++) {\n"
            + "    float ior = ch == 0 ? 1.50 : (ch == 1 ? 1.53 : 1.57);\n"
            + "    float3 mask = ch == 0 ? float3(1.0, 0.0, 0.0)\n"
            + "        : (ch == 1 ? float3(0.0, 1.0, 0.0) : float3(0.0, 0.0, 1.0));\n"
            + "    float3 t1 = normalize(refract(d, n, 1.0 / ior));\n"
            + "    float3 n2; float gap;\n"
            + "    float tx = exitInside(p + t1 * 1e-4, t1, n2, gap);\n"
            + "    float3 q = p + t1 * tx;\n"
            + "    float3 t2 = refract(t1, -n2, ior);\n"
            + "    float path = tx;\n"
            + "    if (dot(t2, t2) < 1e-8) {\n"          // total internal reflection
            + "      float3 b = reflect(t1, n2);\n"
            + "      float3 n3; float gap2;\n"
            + "      float tx2 = exitInside(q + b * 1e-4, b, n3, gap2);\n"
            + "      t2 = refract(b, -n3, ior);\n"
            + "      if (dot(t2, t2) < 1e-8) { t2 = b; }\n"
            + "      path += tx2;\n"
            + "    }\n"
            + "    float3 e = env(toWorld(normalize(t2)));\n"
            + "    trans += mask * e * exp(-1.3 * path * (1.0 - tint));\n"
            + "    if (ch == 1) { innerEdge = exp(-gap * 160.0); }\n"
            + "  }\n"
            + "  float edge = exp(-(tIn - tSecond) * 220.0);\n"
            + "  float3 col = fres * refl + (1.0 - fres) * trans;\n"
            + "  col += 0.10 * tint * (1.0 - fres) + edge * (0.7 + 0.5 * tint)\n"
            + "      + 0.25 * innerEdge * tint;\n"
            + "  col = col / (1.0 + col * 0.35);\n"
            + "  return float4(clamp(col, 0.0, 1.0), 1.0);\n"
            + "}\n"
            + "half4 main(float2 fc) {\n"
            + "  float4 acc = float4(0.0);\n"
            + "  if (uSamples < 2.0) { acc = shade(fc); }\n"
            + "  else {\n"
            + "    acc += shade(fc + float2(-0.25, -0.25));\n"
            + "    acc += shade(fc + float2(0.25, -0.25));\n"
            + "    acc += shade(fc + float2(-0.25, 0.25));\n"
            + "    acc += shade(fc + float2(0.25, 0.25));\n"
            + "    acc *= 0.25;\n"
            + "  }\n"
            + "  return half4(acc.rgb * acc.a, acc.a);\n"       // premultiplied
            + "}\n";

    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private RuntimeShader mShader;
    private Drawable mFallback;
    private final ColorMatrix mHueMatrix = new ColorMatrix();
    private final LoxySpringValue mBoost;
    private final int mTouchSlop;
    private VelocityTracker mVelocity;
    private float mDownX;
    private float mLastX;
    private boolean mDragging;
    private float mSpin;
    private float mHue;
    private long mLastFrameNanos;
    private boolean mRunning;
    private boolean mVisible;
    private boolean mLowTier;

    public LoxyCrystalView(Context context) {
        super(context);
        mTouchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        mBoost = new LoxySpringValue(0f, BOOST_SPRING, (v, vel, settled) -> { });
        try {
            mLowTier = LoxyKeys.getInt(context.getContentResolver(), LoxyKeys.QUALITY_TIER, 0) >= 2;
        } catch (RuntimeException e) {
            mLowTier = false;
        }
        try {
            mShader = new RuntimeShader(AGSL);
            mShader.setFloatUniform("uPlanes", planes());
            mShader.setFloatUniform("uTilt", TILT);
            mShader.setFloatUniform("uSamples", mLowTier ? 1f : 2f);
            mPaint.setShader(mShader);
        } catch (RuntimeException e) {
            Log.w(TAG, "3D crystal shader unavailable, using the 2D logo", e);
            mShader = null;
            mFallback = context.getDrawable(R.drawable.loxy_crystal);
        }
        setClickable(true);
    }

    /** The 18 face planes (outward normal xyz, offset w) of the crystal. */
    private static float[] planes() {
        float[] out = new float[18 * 4];
        int j = 0;
        for (int i = 0; i < 6; i++) {
            double phi = Math.toRadians(60 * i);
            float cx = (float) Math.cos(phi);
            float cz = (float) Math.sin(phi);
            j = put(out, j, cx, 0f, cz, R_APO);                                    // side
            j = putNormalized(out, j, cx * (TOP_TIP - HALF_H), R_APO, cz * (TOP_TIP - HALF_H),
                    R_APO * TOP_TIP);                                              // top cap
            j = putNormalized(out, j, cx * (-BOT_TIP - HALF_H), -R_APO, cz * (-BOT_TIP - HALF_H),
                    R_APO * -BOT_TIP);                                             // bottom cap
        }
        return out;
    }

    private static int putNormalized(float[] out, int j, float x, float y, float z, float c) {
        float len = (float) Math.sqrt(x * x + y * y + z * z);
        return put(out, j, x / len, y / len, z / len, c / len);
    }

    private static int put(float[] out, int j, float x, float y, float z, float w) {
        out[j] = x;
        out[j + 1] = y;
        out[j + 2] = z;
        out[j + 3] = w;
        return j + 4;
    }

    /** A tap: a spring-driven burst of spin that settles back to the base speed. */
    public void boost() {
        mBoost.kick(40f);
        mBoost.animateTo(0f);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w == 0 || h == 0) return;
        if (mShader != null) {
            mShader.setFloatUniform("iResolution", w, h);
            mShader.setFloatUniform("uSpin", mSpin);
            mShader.setFloatUniform("uHue", mHue);
            canvas.drawRect(0, 0, w, h, mPaint);
        } else if (mFallback != null) {
            setHueRotation(mHueMatrix, mHue);
            mFallback.setColorFilter(new ColorMatrixColorFilter(mHueMatrix));
            int dw = mFallback.getIntrinsicWidth();
            int dh = mFallback.getIntrinsicHeight();
            float s = Math.min(w / (float) dw, h / (float) dh);
            int l = Math.round((w - dw * s) / 2);
            int t = Math.round((h - dh * s) / 2);
            mFallback.setBounds(l, t, l + Math.round(dw * s), t + Math.round(dh * s));
            mFallback.draw(canvas);
        }
    }

    /** Luminance preserving hue rotation (SVG feColorMatrix "hueRotate"). */
    private static void setHueRotation(ColorMatrix cm, float degrees) {
        double r = Math.toRadians(degrees);
        float c = (float) Math.cos(r);
        float s = (float) Math.sin(r);
        float lr = 0.213f;
        float lg = 0.715f;
        float lb = 0.072f;
        cm.set(new float[] {
            lr + c * (1 - lr) - s * lr, lg - c * lg - s * lg, lb - c * lb + s * (1 - lb), 0, 0,
            lr - c * lr + s * 0.143f, lg + c * (1 - lg) + s * 0.140f, lb - c * lb - s * 0.283f, 0, 0,
            lr - c * lr - s * (1 - lr), lg - c * lg + s * lg, lb + c * (1 - lb) + s * lb, 0, 0,
            0, 0, 0, 1, 0,
        });
    }

    // ---------------------------------------------------------------- frame loop
    @Override
    public void doFrame(long frameTimeNanos) {
        if (!mRunning) return;
        float dt = mLastFrameNanos == 0 ? 1f / 60f
                : Math.min(0.1f, (frameTimeNanos - mLastFrameNanos) / 1e9f);
        if (mLowTier && mLastFrameNanos != 0 && dt < 1f / 31f) {
            Choreographer.getInstance().postFrameCallback(this);   // 30 FPS on weak GPUs
            return;
        }
        mLastFrameNanos = frameTimeNanos;
        if (!mDragging) {
            mSpin = (float) ((mSpin + (BASE_SPEED + mBoost.value()) * dt) % (2 * Math.PI));
        }
        mHue = (mHue + HUE_SPEED * dt) % 360f;
        invalidate();
        Choreographer.getInstance().postFrameCallback(this);
    }

    private void updateRunning() {
        boolean run = mVisible && isAttachedToWindow();
        if (run == mRunning) return;
        mRunning = run;
        mLastFrameNanos = 0;
        if (run) {
            Choreographer.getInstance().postFrameCallback(this);
        } else {
            Choreographer.getInstance().removeFrameCallback(this);
            mBoost.stop();
        }
    }

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        mVisible = isVisible;
        updateRunning();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updateRunning();
    }

    @Override
    protected void onDetachedFromWindow() {
        mVisible = false;
        updateRunning();
        super.onDetachedFromWindow();
    }

    // -------------------------------------------------------------------- touch
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (mVelocity == null) mVelocity = VelocityTracker.obtain();
        mVelocity.addMovement(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mDownX = mLastX = e.getX();
                mDragging = false;
                break;
            case MotionEvent.ACTION_MOVE:
                if (!mDragging && Math.abs(e.getX() - mDownX) > mTouchSlop) {
                    mDragging = true;
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                if (mDragging) {
                    // A full width drag turns the crystal half way round.
                    mSpin += (float) (Math.PI * (e.getX() - mLastX) / Math.max(1, getWidth()));
                }
                mLastX = e.getX();
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (mDragging) {
                    mVelocity.computeCurrentVelocity(1000);
                    float flingRad = (float) (Math.PI * mVelocity.getXVelocity()
                            / Math.max(1, getWidth()));
                    // Keep the finger's speed, then spring back to the base speed.
                    mBoost.snapTo(flingRad - BASE_SPEED);
                    mBoost.animateTo(0f);
                    mDragging = false;
                } else if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                    performClick();
                }
                mVelocity.recycle();
                mVelocity = null;
                break;
            default:
                break;
        }
        return true;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
