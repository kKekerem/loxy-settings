/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RuntimeShader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.Log;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;

import com.loxy.common.LoxySpringValue;

/**
 * The Loxy crystal on the About page: a real 3D glass object, ray traced per pixel in an AGSL
 * {@link RuntimeShader} (port of D:/Loxy-HQ/tools/crystal3d/crystal_proto.py).
 *
 * <ul>
 *   <li>Geometry: a convex quartz-like polyhedron (hexagonal prism, long top point, short bottom
 *       point) given as 18 half-spaces; every pixel shoots a perspective camera ray at it.</li>
 *   <li>Glass: Fresnel reflection of a spectral studio environment on the entry facet, refraction
 *       with dispersion (separate indices of refraction for R, G and B), one internal bounce on
 *       total internal reflection, Beer-Lambert absorption tinted by the crystal colour, bright
 *       facet edges, and a key light that lights every facet differently.</li>
 *   <li>Motion: the crystal spins around its own long axis, precesses slowly so its caps turn
 *       towards and away from the camera, and the user can turn it in 3D by dragging (yaw and
 *       pitch, fling keeps spinning; pitch springs back). A tap gives a spring-damped spin boost.
 *       Every animated quantity is either physics (constant angular velocity / friction) or a
 *       {@link LoxySpringValue} (Madde 24); there are no duration-based animators.</li>
 * </ul>
 */
public class LoxyCrystalView extends View {
    private static final String TAG = "LoxyCrystalView";

    /** Lean of the logo (around the view axis). */
    private static final float TILT = (float) Math.toRadians(-24);
    /** Base spin around the long axis, rad/s. */
    private static final float SPIN_SPEED = 0.62f;
    /** Slow precession that tips the caps towards / away from the camera. */
    private static final float PRECESS_AMP = 0.34f;
    private static final float PRECESS_SPEED = 0.47f;
    /** Full colour cycle, seconds. */
    private static final float HUE_PERIOD = 40f;
    private static final float CAM_DIST = 3.2f;
    private static final float FOV = 0.33f; // tan(half field of view) over the shorter side

    private static final float[] SPRING_PITCH = {70f, 0.62f};
    private static final float[] SPRING_BOOST = {38f, 0.92f};

    // Spectral studio lights: direction (world), hue offset from the brand hue, strength.
    // The camera looks along +z, so the +z light sits behind the crystal (seen through it).
    private static final float[][] LIGHT_DIR = {
            {-0.6f, 0.7f, -0.4f}, {0.8f, 0.3f, -0.5f}, {0.1f, -0.8f, -0.6f}, {0.0f, 0.2f, 1.0f}};
    private static final float[] LIGHT_HUE = {0f, 38f, -40f, 15f};
    private static final float[] LIGHT_STRENGTH = {2.2f, 1.6f, 1.4f, 1.1f};
    private static final String[] LIGHT_DIR_U = {"uL0", "uL1", "uL2", "uL3"};
    private static final String[] LIGHT_COL_U = {"uK0", "uK1", "uK2", "uK3"};
    private static final float BRAND_HUE = 195f;

    private static final String SHADER =
            "uniform float2 uSize;\n"
            + "uniform float3 uC0;\n"   // object -> world rotation, columns
            + "uniform float3 uC1;\n"
            + "uniform float3 uC2;\n"
            + "uniform float3 uL0;\n"   // light directions (world, normalised)
            + "uniform float3 uL1;\n"
            + "uniform float3 uL2;\n"
            + "uniform float3 uL3;\n"
            + "uniform float3 uK0;\n"   // light colours (strength included)
            + "uniform float3 uK1;\n"
            + "uniform float3 uK2;\n"
            + "uniform float3 uK3;\n"
            + "uniform float3 uTint;\n" // crystal body colour
            + "uniform float uBase;\n"  // environment base brightness (theme)
            + "uniform float uCam;\n"
            + "uniform float uFov;\n"
            + "\n"
            + "const float R_APO = 0.36;\n"
            + "const float A_TOP = 0.63;\n"
            + "const float INV_L_TOP = 1.378164;\n"
            + "const float C_TOP = 0.520946;\n"
            + "const float A_BOT = 0.30;\n"
            + "const float INV_L_BOT = 2.133948;\n"
            + "const float C_BOT = 0.553119;\n"
            + "const float CENTER_Y = 0.165;\n"
            + "\n"
            + "float3 toWorld(float3 v) { return v.x * uC0 + v.y * uC1 + v.z * uC2; }\n"
            + "float3 toObj(float3 w) { return float3(dot(w, uC0), dot(w, uC1), dot(w, uC2)); }\n"
            + "\n"
            + "float3 env(float3 d) {\n"
            + "    float3 col = float3(uBase) + 0.10 * (d.y * 0.5 + 0.5);\n"
            + "    col += exp(7.0 * (dot(d, uL0) - 1.0)) * uK0;\n"
            + "    col += exp(6.0 * (dot(d, uL1) - 1.0)) * uK1;\n"
            + "    col += exp(5.0 * (dot(d, uL2) - 1.0)) * uK2;\n"
            + "    col += exp(3.0 * (dot(d, uL3) - 1.0)) * uK3;\n"
            + "    return col;\n"
            + "}\n"
            + "\n"
            // Plane j (0 side, 1 top cap, 2 bottom cap) of sector (cx, cz): normal + offset.
            + "float4 plane(int j, float cx, float cz) {\n"
            + "    if (j == 0) { return float4(cx, 0.0, cz, R_APO); }\n"
            + "    if (j == 1) { return float4(float3(cx * A_TOP, R_APO, cz * A_TOP) * INV_L_TOP,"
            + " C_TOP); }\n"
            + "    return float4(float3(cx * A_BOT, -R_APO, cz * A_BOT) * INV_L_BOT, C_BOT);\n"
            + "}\n"
            + "\n"
            // Leaving the convex body from inside: distance, exit normal, gap to the 2nd plane.
            + "float exitT(float3 p, float3 d, out float3 nOut, out float gap) {\n"
            + "    float t1 = 1e9; float t2 = 1e9; nOut = float3(0.0, 1.0, 0.0);\n"
            + "    float cx = 1.0; float cz = 0.0;\n"
            + "    for (int k = 0; k < 6; k++) {\n"
            + "        for (int j = 0; j < 3; j++) {\n"
            + "            float4 pl = plane(j, cx, cz);\n"
            + "            float nd = dot(d, pl.xyz);\n"
            + "            if (nd > 1e-5) {\n"
            + "                float t = (pl.w - dot(p, pl.xyz)) / nd;\n"
            + "                if (t < t1) { t2 = t1; t1 = t; nOut = pl.xyz; }\n"
            + "                else if (t < t2) { t2 = t; }\n"
            + "            }\n"
            + "        }\n"
            + "        float ncx = cx * 0.5 - cz * 0.8660254;\n"
            + "        cz = cz * 0.5 + cx * 0.8660254;\n"
            + "        cx = ncx;\n"
            + "    }\n"
            + "    gap = t2 - t1;\n"
            + "    return max(t1, 0.0);\n"
            + "}\n"
            + "\n"
            // One wavelength through the glass: returns (environment colour, path length).
            + "float4 through(float3 p, float3 d, float3 n, float ior) {\n"
            + "    float3 t1 = normalize(refract(d, n, 1.0 / ior));\n"
            + "    float3 n2; float g;\n"
            + "    float tx = exitT(p + t1 * 1e-4, t1, n2, g);\n"
            + "    float3 q = p + t1 * tx;\n"
            + "    float3 t2 = refract(t1, -n2, ior);\n"
            + "    float path = tx;\n"
            + "    if (dot(t2, t2) < 1e-6) {\n"           // total internal reflection
            + "        float3 b = reflect(t1, n2);\n"
            + "        float3 n3; float g3;\n"
            + "        float tx2 = exitT(q + b * 1e-4, b, n3, g3);\n"
            + "        t2 = refract(b, -n3, ior);\n"
            + "        if (dot(t2, t2) < 1e-6) { t2 = reflect(b, n3); }\n"
            + "        path += tx2;\n"
            + "    }\n"
            + "    return float4(env(toWorld(normalize(t2))), path);\n"
            + "}\n"
            + "\n"
            + "half4 main(float2 fragCoord) {\n"
            + "    float s = 0.5 * min(uSize.x, uSize.y);\n"
            + "    float2 uv = (fragCoord - 0.5 * uSize) / s;\n"
            + "    float3 camW = float3(0.0, 0.0, -uCam);\n"
            + "    float3 dW = normalize(float3(uv.x * uFov, -uv.y * uFov, 1.0));\n"
            // Quick reject: bounding sphere (radius 0.9 around the body centre).
            + "    float bb = dot(camW, dW);\n"
            + "    float cc = dot(camW, camW) - 0.81;\n"
            + "    if (bb * bb - cc < -0.02) { return half4(0.0); }\n"
            + "    float3 o = toObj(camW) + float3(0.0, CENTER_Y, 0.0);\n"
            + "    float3 d = toObj(dW);\n"
            // Convex slab test from outside.
            + "    float tIn = -1e9; float tIn2 = -1e9; float tOut = 1e9;\n"
            + "    float3 n = float3(0.0, 1.0, 0.0);\n"
            + "    float cx = 1.0; float cz = 0.0;\n"
            + "    for (int k = 0; k < 6; k++) {\n"
            + "        for (int j = 0; j < 3; j++) {\n"
            + "            float4 pl = plane(j, cx, cz);\n"
            + "            float nd = dot(d, pl.xyz);\n"
            + "            float dist = pl.w - dot(o, pl.xyz);\n"
            + "            if (nd < -1e-6) {\n"
            + "                float t = dist / nd;\n"
            + "                if (t > tIn) { tIn2 = tIn; tIn = t; n = pl.xyz; }\n"
            + "                else if (t > tIn2) { tIn2 = t; }\n"
            + "            } else if (nd > 1e-6) {\n"
            + "                tOut = min(tOut, dist / nd);\n"
            + "            }\n"
            + "        }\n"
            + "        float ncx = cx * 0.5 - cz * 0.8660254;\n"
            + "        cz = cz * 0.5 + cx * 0.8660254;\n"
            + "        cx = ncx;\n"
            + "    }\n"
            // Analytic anti-aliasing of the silhouette: chord length in pixels.
            + "    float px = uFov * uCam / s;\n"
            + "    float cov = clamp(0.5 + (tOut - tIn) / (1.6 * px), 0.0, 1.0);\n"
            + "    if (cov <= 0.0 || tOut < 0.0) { return half4(0.0); }\n"
            + "    float3 p = o + d * tIn;\n"
            + "    float cosi = clamp(-dot(d, n), 0.0, 1.0);\n"
            + "    float fres = 0.05 + 0.95 * pow(1.0 - cosi, 5.0);\n"
            + "    float3 refl = env(toWorld(reflect(d, n)));\n"
            // Dispersion: one refracted path per colour channel.
            + "    float4 cr = through(p, d, n, 1.50);\n"
            + "    float4 cg = through(p, d, n, 1.53);\n"
            + "    float4 cb = through(p, d, n, 1.57);\n"
            + "    float3 trans = float3(cr.r * exp(-1.3 * cr.a * (1.0 - uTint.r)),\n"
            + "                          cg.g * exp(-1.3 * cg.a * (1.0 - uTint.g)),\n"
            + "                          cb.b * exp(-1.3 * cb.a * (1.0 - uTint.b)));\n"
            // Inner (back) edges seen through the glass, along the green path.
            + "    float3 tg = normalize(refract(d, n, 1.0 / 1.53));\n"
            + "    float3 nb; float gapIn;\n"
            + "    float unused = exitT(p + tg * 1e-4, tg, nb, gapIn);\n"
            + "    float edge = exp(-(tIn - tIn2) / (1.1 * px));\n"
            + "    float innerEdge = exp(-gapIn / (1.6 * px));\n"
            // Lit facets: diffuse + sharp highlight from the key light.
            + "    float3 nW = toWorld(n);\n"
            + "    float lam = max(dot(nW, uL0), 0.0);\n"
            + "    float3 h = normalize(uL0 - dW);\n"
            + "    float spec = pow(max(dot(nW, h), 0.0), 90.0);\n"
            + "    float3 col = fres * refl + (1.0 - fres) * trans;\n"
            + "    col += (0.10 + 0.16 * lam) * uTint * (1.0 - fres);\n"
            + "    col += spec * 1.3;\n"
            + "    col += edge * (0.7 + 0.5 * uTint) + 0.25 * innerEdge * uTint;\n"
            + "    col = col / (1.0 + col * 0.35);\n"
            + "    col = clamp(col, 0.0, 1.0);\n"
            + "    return half4(half3(col * cov), half(cov));\n"
            + "}\n";

    private final Paint mPaint = new Paint();
    private RuntimeShader mShader;

    private final int mTouchSlop;
    private VelocityTracker mVelocity;
    private float mDownX, mDownY, mLastX, mLastY;
    private boolean mDragging;

    // Orientation state.
    private float mSpin;          // around the crystal's long axis
    private float mYaw;           // user, around the world vertical
    private float mYawVelocity;   // fling, rad/s (friction)
    private float mPitch;         // user, around the world horizontal (springs back)
    private float mTime;
    private long mLastFrame;
    private final LoxySpringValue mPitchSpring;
    private final LoxySpringValue mBoost;

    private final float[] mM = new float[9];   // row-major object -> world
    private final float[] mTmp = new float[9];
    private final float[] mR = new float[9];
    private final float[] mHue = new float[3];

    public LoxyCrystalView(Context context) {
        this(context, null);
    }

    public LoxyCrystalView(Context context, AttributeSet attrs) {
        super(context, attrs);
        mTouchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        mPitchSpring = new LoxySpringValue(0f, SPRING_PITCH, (v, vel, done) -> {
            if (!mDragging) mPitch = v;
        });
        mBoost = new LoxySpringValue(0f, SPRING_BOOST, (v, vel, done) -> { });
        try {
            mShader = new RuntimeShader(SHADER);
        } catch (RuntimeException e) {
            mShader = null;
            Log.e(TAG, "crystal shader failed to compile", e);
        }
        setClickable(true);
    }

    /** A tap: spring-damped burst of spin that settles back to the base speed. */
    public void boost() {
        mBoost.snapTo(Math.min(14f, mBoost.value() + 7f));
        mBoost.animateTo(0f);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (mShader == null || getWidth() == 0 || getHeight() == 0) return;
        long now = SystemClock.uptimeMillis();
        float dt = mLastFrame == 0 ? 0f : Math.min(0.05f, (now - mLastFrame) / 1000f);
        mLastFrame = now;
        step(dt);
        updateUniforms();
        mPaint.setShader(mShader);
        canvas.drawRect(0, 0, getWidth(), getHeight(), mPaint);
        if (isShown()) postInvalidateOnAnimation();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        mLastFrame = 0;
        if (visibility == VISIBLE) invalidate();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        mLastFrame = 0;
        invalidate();
    }

    private void step(float dt) {
        mTime += dt;
        mSpin += (SPIN_SPEED + mBoost.value()) * dt;
        if (!mDragging) {
            mYaw += mYawVelocity * dt;
            mYawVelocity *= (float) Math.exp(-1.6f * dt); // rotational friction
        }
    }

    private void updateUniforms() {
        // object -> world: Rx(pitch + precession) * Ry(yaw) * Rz(tilt) * Ry(spin)
        float precess = PRECESS_AMP * (float) Math.sin(mTime * PRECESS_SPEED);
        float roll = 0.10f * (float) Math.sin(mTime * PRECESS_SPEED * 0.61f + 1.3f);
        rotY(mM, mSpin);
        rotZ(mR, TILT + roll);
        mul(mR, mM, mTmp);
        rotY(mR, mYaw);
        mul(mR, mTmp, mM);
        rotX(mR, mPitch + precess);
        mul(mR, mM, mTmp);
        System.arraycopy(mTmp, 0, mM, 0, 9);

        RuntimeShader s = mShader;
        s.setFloatUniform("uSize", getWidth(), getHeight());
        s.setFloatUniform("uC0", mM[0], mM[3], mM[6]);
        s.setFloatUniform("uC1", mM[1], mM[4], mM[7]);
        s.setFloatUniform("uC2", mM[2], mM[5], mM[8]);

        float hue = (mTime / HUE_PERIOD) * 360f;
        boolean night = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        for (int i = 0; i < 4; i++) {
            float[] l = LIGHT_DIR[i];
            float len = (float) Math.sqrt(l[0] * l[0] + l[1] * l[1] + l[2] * l[2]);
            s.setFloatUniform(LIGHT_DIR_U[i], l[0] / len, l[1] / len, l[2] / len);
            hsv(BRAND_HUE + hue + LIGHT_HUE[i], mHue);
            float k = LIGHT_STRENGTH[i];
            s.setFloatUniform(LIGHT_COL_U[i], k * (0.30f + 0.70f * mHue[0]),
                    k * (0.30f + 0.70f * mHue[1]), k * (0.30f + 0.70f * mHue[2]));
        }
        hsv(BRAND_HUE + hue, mHue);
        s.setFloatUniform("uTint", 0.35f + 0.65f * mHue[0], 0.35f + 0.65f * mHue[1],
                0.35f + 0.65f * mHue[2]);
        // On a light page the studio is brighter so the glass does not read as a dark stone.
        s.setFloatUniform("uBase", night ? 0.06f : 0.20f);
        s.setFloatUniform("uCam", CAM_DIST);
        s.setFloatUniform("uFov", FOV);
    }

    // ---------------------------------------------------------------- touch
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (mVelocity == null) mVelocity = VelocityTracker.obtain();
        mVelocity.addMovement(e);
        float k = 3.2f / Math.max(1f, Math.min(getWidth(), getHeight())); // rad per px
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mDownX = mLastX = e.getX();
                mDownY = mLastY = e.getY();
                mDragging = false;
                mYawVelocity = 0f;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (!mDragging && (Math.abs(e.getX() - mDownX) > mTouchSlop
                        || Math.abs(e.getY() - mDownY) > mTouchSlop)) {
                    mDragging = true;
                    mPitchSpring.stop();
                }
                if (mDragging) {
                    mYaw += (e.getX() - mLastX) * k;
                    mPitch = clamp(mPitch + (e.getY() - mLastY) * k, -1.25f, 1.25f);
                }
                mLastX = e.getX();
                mLastY = e.getY();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                if (mDragging) {
                    mVelocity.computeCurrentVelocity(1000);
                    mYawVelocity = clamp(mVelocity.getXVelocity() * k, -12f, 12f);
                    float vPitch = clamp(mVelocity.getYVelocity() * k, -8f, 8f);
                    mDragging = false;
                    // The tip springs back upright, carrying the fling's velocity.
                    mPitchSpring.snapTo(mPitch);
                    mPitchSpring.kick(vPitch);
                    mPitchSpring.animateTo(0f);
                } else if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                    performClick();
                }
                mVelocity.recycle();
                mVelocity = null;
                return true;
            }
            default:
                return true;
        }
    }

    @Override
    public boolean performClick() {
        if (!super.performClick()) boost();
        return true;
    }

    // ---------------------------------------------------------------- maths
    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static void rotX(float[] m, float a) {
        float c = (float) Math.cos(a), s = (float) Math.sin(a);
        set(m, 1, 0, 0, 0, c, -s, 0, s, c);
    }

    private static void rotY(float[] m, float a) {
        float c = (float) Math.cos(a), s = (float) Math.sin(a);
        set(m, c, 0, s, 0, 1, 0, -s, 0, c);
    }

    private static void rotZ(float[] m, float a) {
        float c = (float) Math.cos(a), s = (float) Math.sin(a);
        set(m, c, -s, 0, s, c, 0, 0, 0, 1);
    }

    private static void set(float[] m, float a, float b, float c, float d, float e, float f,
            float g, float h, float i) {
        m[0] = a; m[1] = b; m[2] = c;
        m[3] = d; m[4] = e; m[5] = f;
        m[6] = g; m[7] = h; m[8] = i;
    }

    /** out = a * b (row-major 3x3). */
    private static void mul(float[] a, float[] b, float[] out) {
        for (int r = 0; r < 3; r++) {
            for (int col = 0; col < 3; col++) {
                out[r * 3 + col] = a[r * 3] * b[col] + a[r * 3 + 1] * b[3 + col]
                        + a[r * 3 + 2] * b[6 + col];
            }
        }
    }

    /** Fully saturated colour of hue {@code deg} into {@code out} (0..1). */
    private static void hsv(float deg, float[] out) {
        float h = ((deg % 360f) + 360f) % 360f / 60f;
        float x = 1f - Math.abs(h % 2f - 1f);
        float r, g, b;
        if (h < 1) { r = 1; g = x; b = 0; }
        else if (h < 2) { r = x; g = 1; b = 0; }
        else if (h < 3) { r = 0; g = 1; b = x; }
        else if (h < 4) { r = 0; g = x; b = 1; }
        else if (h < 5) { r = x; g = 0; b = 1; }
        else { r = 1; g = 0; b = x; }
        out[0] = r; out[1] = g; out[2] = b;
    }
}
