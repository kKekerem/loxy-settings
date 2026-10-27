/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.BlendMode;
import android.graphics.Camera;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.view.MotionEvent;
import android.view.View;

import com.android.settings.R;
import com.loxy.common.LoxySpringValue;
import com.loxy.common.LoxySprings;

/**
 * The Loxy logo (04_GORSEL_TASARIM_VE_VARLIKLAR/LOGO/loxy_flagship_crystal_logo.png) for
 * Settings > About (user decision 27 Oct: the crystal must be the real logo). The glass shard
 * leans with the phone (game rotation vector) and with a drag, on springs; the rainbow light on
 * its edges slides with the lean, like light moving over real glass. No time-based animation:
 * it only moves when the phone or the finger does.
 */
public class LoxyLogoView extends View implements SensorEventListener {
    /** Largest lean in degrees. */
    private static final float MAX_TILT = 12f;

    private static final String SHEEN = ""
            + "uniform shader logo;\n"
            + "uniform float2 size;\n"
            + "uniform float2 tilt;\n"
            + "half4 main(float2 p) {\n"
            + "    half4 c = logo.eval(p);\n"
            + "    if (c.a < 0.01) return half4(0.0);\n"
            + "    float2 uv = p / size - 0.5;\n"
            + "    float2 dir = normalize(float2(0.78, -0.62) + tilt * 0.5);\n"
            + "    float d = dot(uv, dir);\n"
            + "    float pos = (tilt.x - tilt.y) * 0.45;\n"
            + "    float t = (d - pos) * 5.0;\n"
            + "    float band = exp(-t * t);\n"
            + "    float3 hue = 0.5 + 0.5 * cos(6.2831 * (d * 1.4 + pos"
            + " + float3(0.0, 0.33, 0.67)));\n"
            + "    float lum = dot(float3(c.rgb), float3(0.299, 0.587, 0.114)) / max(float(c.a), 0.01);\n"
            + "    float k = band * (0.2 + 0.8 * smoothstep(0.3, 0.85, lum)) * float(c.a) * 0.5;\n"
            + "    return half4(half3(hue * k), 0.0);\n"
            + "}\n";

    private final Bitmap mLogo;
    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint mSheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RuntimeShader mSheen = new RuntimeShader(SHEEN);
    private final BitmapShader mLogoShader;
    private final Matrix mShaderMatrix = new Matrix();
    private final Matrix mTiltMatrix = new Matrix();
    private final Camera mCamera = new Camera();
    private final RectF mDst = new RectF();
    private final SensorManager mSensors;
    private final Sensor mRotation;
    private final LoxySpringValue mTiltX;
    private final LoxySpringValue mTiltY;
    private final float[] mRotationMatrix = new float[9];
    private final float[] mOrientation = new float[3];
    private float mBasePitch = Float.NaN;
    private float mBaseRoll;
    private float mSensorX;
    private float mSensorY;
    private boolean mDragging;
    private float mDownX;
    private float mDownY;

    public LoxyLogoView(Context context) {
        super(context);
        mLogo = BitmapFactory.decodeResource(getResources(), R.drawable.loxy_about_logo);
        mLogoShader = new BitmapShader(mLogo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        mSheenPaint.setShader(mSheen);
        mSheenPaint.setBlendMode(BlendMode.PLUS);
        mSensors = context.getSystemService(SensorManager.class);
        mRotation = mSensors == null ? null
                : mSensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        mTiltX = new LoxySpringValue(0f, LoxySprings.BASELINE, (v, vel, done) -> invalidate());
        mTiltY = new LoxySpringValue(0f, LoxySprings.BASELINE, (v, vel, done) -> invalidate());
        setClickable(true);
    }

    // ------------------------------------------------------------------ sensor
    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (mRotation != null) {
            mSensors.registerListener(this, mRotation, SensorManager.SENSOR_DELAY_UI);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (mRotation != null) mSensors.unregisterListener(this);
        mBasePitch = Float.NaN;
        super.onDetachedFromWindow();
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        SensorManager.getRotationMatrixFromVector(mRotationMatrix, e.values);
        SensorManager.getOrientation(mRotationMatrix, mOrientation);
        float pitch = (float) Math.toDegrees(mOrientation[1]);
        float roll = (float) Math.toDegrees(mOrientation[2]);
        if (Float.isNaN(mBasePitch)) {
            mBasePitch = pitch;
            mBaseRoll = roll;
        }
        // The way the phone is held slowly becomes the new rest position.
        mBasePitch += (pitch - mBasePitch) * 0.02f;
        mBaseRoll += (roll - mBaseRoll) * 0.02f;
        mSensorX = clamp(pitch - mBasePitch);
        mSensorY = clamp(roll - mBaseRoll);
        if (!mDragging) {
            mTiltX.animateTo(mSensorX);
            mTiltY.animateTo(mSensorY);
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    private static float clamp(float v) {
        return Math.max(-MAX_TILT, Math.min(MAX_TILT, v));
    }

    // ------------------------------------------------------------------- touch
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mDragging = true;
                mDownX = e.getX();
                mDownY = e.getY();
                break;
            case MotionEvent.ACTION_MOVE: {
                float w = Math.max(1, getWidth());
                float h = Math.max(1, getHeight());
                mTiltY.animateTo(clamp((e.getX() - mDownX) / w * 2f * MAX_TILT));
                mTiltX.animateTo(clamp(-(e.getY() - mDownY) / h * 2f * MAX_TILT));
                if (Math.hypot(e.getX() - mDownX, e.getY() - mDownY) > 8 * getResources()
                        .getDisplayMetrics().density) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                mDragging = false;
                mTiltX.animateTo(mSensorX);
                mTiltY.animateTo(mSensorY);
                break;
            default:
                break;
        }
        return super.onTouchEvent(e);
    }

    /** A tap: a short spring push, the crystal rocks back to rest. */
    public void nudge() {
        mTiltY.kick(-120f);
    }

    // -------------------------------------------------------------------- draw
    @Override
    protected void onDraw(Canvas canvas) {
        if (mLogo == null) return;
        float pad = getHeight() * 0.04f;
        float availW = getWidth() - 2 * pad;
        float availH = getHeight() - 2 * pad;
        float scale = Math.min(availW / mLogo.getWidth(), availH / mLogo.getHeight());
        float w = mLogo.getWidth() * scale;
        float h = mLogo.getHeight() * scale;
        mDst.set((getWidth() - w) / 2f, (getHeight() - h) / 2f, (getWidth() + w) / 2f,
                (getHeight() + h) / 2f);

        float tx = mTiltX.value();
        float ty = mTiltY.value();
        mCamera.save();
        mCamera.rotateX(tx);
        mCamera.rotateY(ty);
        mCamera.getMatrix(mTiltMatrix);
        mCamera.restore();
        mTiltMatrix.preTranslate(-mDst.centerX(), -mDst.centerY());
        mTiltMatrix.postTranslate(mDst.centerX(), mDst.centerY());

        int save = canvas.save();
        canvas.concat(mTiltMatrix);
        canvas.drawBitmap(mLogo, null, mDst, mPaint);
        // Rainbow light on the glass edges, sliding with the lean.
        mShaderMatrix.setScale(scale, scale);
        mShaderMatrix.postTranslate(mDst.left, mDst.top);
        mLogoShader.setLocalMatrix(mShaderMatrix);
        mSheen.setInputShader("logo", mLogoShader);
        mSheen.setFloatUniform("size", getWidth(), getHeight());
        mSheen.setFloatUniform("tilt", tx / MAX_TILT, ty / MAX_TILT);
        canvas.drawRect(mDst, mSheenPaint);
        canvas.restoreToCount(save);
    }
}
