/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.opengl.Matrix;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.Log;
import android.view.MotionEvent;
import android.view.TextureView;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * True 3D Interactive Loxy Crystal View for About Phone (Sistem Ozellikleri):
 * - Hardware-accelerated OpenGL ES 2.0 / 3.0 renderer on a TextureView.
 * - Real 3D polyhedral vertex geometry (24 triangular facets, 72 vertices) with CCW outward normals.
 * - Continuous ambient 3D rotation with iconic -24 deg Loxy tilt.
 * - Screen-space 3-axis interactive orbit rotation (pitch, yaw, and roll) free of gimbal lock.
 *   * Single-finger center drag: yaw and pitch rotation.
 *   * Single-finger edge / perimeter drag: roll rotation around view axis.
 *   * Two-finger gesture: twist for roll, pinch to scale/zoom.
 *   * Tap / click: boost impulse on ambient rotation.
 * - Volumetric two-pass glass shader:
 *   * Pass 1: Back facets with internal refraction & Beer-Lambert chromatic absorption.
 *   * Pass 2: Front facets with Fresnel reflection, chromatic dispersion (R/G/B indices), and diamond specular glints.
 *   * Pass 3: Specular facet wireframe boundaries for faceted brilliance.
 */
public class LoxyCrystalView extends TextureView implements TextureView.SurfaceTextureListener {
    private static final String TAG = "LoxyCrystalView";

    private static final float[] POSITIONS = {
        0.000000f, 1.050000f, 0.000000f, 0.207846f, 0.420000f, 0.360000f,
        0.415692f, 0.420000f, 0.000000f, 0.000000f, 1.050000f, 0.000000f,
        -0.207846f, 0.420000f, 0.360000f, 0.207846f, 0.420000f, 0.360000f,
        0.000000f, 1.050000f, 0.000000f, -0.415692f, 0.420000f, 0.000000f,
        -0.207846f, 0.420000f, 0.360000f, 0.000000f, 1.050000f, 0.000000f,
        -0.207846f, 0.420000f, -0.360000f, -0.415692f, 0.420000f, 0.000000f,
        0.000000f, 1.050000f, 0.000000f, 0.207846f, 0.420000f, -0.360000f,
        -0.207846f, 0.420000f, -0.360000f, 0.000000f, 1.050000f, 0.000000f,
        0.415692f, 0.420000f, 0.000000f, 0.207846f, 0.420000f, -0.360000f,
        0.415692f, 0.420000f, 0.000000f, 0.207846f, -0.420000f, 0.360000f,
        0.415692f, -0.420000f, 0.000000f, 0.415692f, 0.420000f, 0.000000f,
        0.207846f, 0.420000f, 0.360000f, 0.207846f, -0.420000f, 0.360000f,
        0.207846f, 0.420000f, 0.360000f, -0.207846f, -0.420000f, 0.360000f,
        0.207846f, -0.420000f, 0.360000f, 0.207846f, 0.420000f, 0.360000f,
        -0.207846f, 0.420000f, 0.360000f, -0.207846f, -0.420000f, 0.360000f,
        -0.207846f, 0.420000f, 0.360000f, -0.415692f, -0.420000f, 0.000000f,
        -0.207846f, -0.420000f, 0.360000f, -0.207846f, 0.420000f, 0.360000f,
        -0.415692f, 0.420000f, 0.000000f, -0.415692f, -0.420000f, 0.000000f,
        -0.415692f, 0.420000f, 0.000000f, -0.207846f, -0.420000f, -0.360000f,
        -0.415692f, -0.420000f, 0.000000f, -0.415692f, 0.420000f, 0.000000f,
        -0.207846f, 0.420000f, -0.360000f, -0.207846f, -0.420000f, -0.360000f,
        -0.207846f, 0.420000f, -0.360000f, 0.207846f, -0.420000f, -0.360000f,
        -0.207846f, -0.420000f, -0.360000f, -0.207846f, 0.420000f, -0.360000f,
        0.207846f, 0.420000f, -0.360000f, 0.207846f, -0.420000f, -0.360000f,
        0.207846f, 0.420000f, -0.360000f, 0.415692f, -0.420000f, 0.000000f,
        0.207846f, -0.420000f, -0.360000f, 0.207846f, 0.420000f, -0.360000f,
        0.415692f, 0.420000f, 0.000000f, 0.415692f, -0.420000f, 0.000000f,
        0.000000f, -0.720000f, 0.000000f, 0.415692f, -0.420000f, 0.000000f,
        0.207846f, -0.420000f, 0.360000f, 0.000000f, -0.720000f, 0.000000f,
        0.207846f, -0.420000f, 0.360000f, -0.207846f, -0.420000f, 0.360000f,
        0.000000f, -0.720000f, 0.000000f, -0.207846f, -0.420000f, 0.360000f,
        -0.415692f, -0.420000f, 0.000000f, 0.000000f, -0.720000f, 0.000000f,
        -0.415692f, -0.420000f, 0.000000f, -0.207846f, -0.420000f, -0.360000f,
        0.000000f, -0.720000f, 0.000000f, -0.207846f, -0.420000f, -0.360000f,
        0.207846f, -0.420000f, -0.360000f, 0.000000f, -0.720000f, 0.000000f,
        0.207846f, -0.420000f, -0.360000f, 0.415692f, -0.420000f, 0.000000f,
    };

    private static final float[] NORMALS = {
        0.751921f, 0.496139f, 0.434121f, 0.751921f, 0.496139f, 0.434121f,
        0.751921f, 0.496139f, 0.434121f, 0.000000f, 0.496139f, 0.868243f,
        0.000000f, 0.496139f, 0.868243f, 0.000000f, 0.496139f, 0.868243f,
        -0.751921f, 0.496139f, 0.434121f, -0.751921f, 0.496139f, 0.434121f,
        -0.751921f, 0.496139f, 0.434121f, -0.751921f, 0.496139f, -0.434121f,
        -0.751921f, 0.496139f, -0.434121f, -0.751921f, 0.496139f, -0.434121f,
        0.000000f, 0.496139f, -0.868243f, 0.000000f, 0.496139f, -0.868243f,
        0.000000f, 0.496139f, -0.868243f, 0.751921f, 0.496139f, -0.434121f,
        0.751921f, 0.496139f, -0.434121f, 0.751921f, 0.496139f, -0.434121f,
        0.866026f, 0.000000f, 0.500000f, 0.866026f, 0.000000f, 0.500000f,
        0.866026f, 0.000000f, 0.500000f, 0.866026f, 0.000000f, 0.500000f,
        0.866026f, 0.000000f, 0.500000f, 0.866026f, 0.000000f, 0.500000f,
        0.000000f, 0.000000f, 1.000000f, 0.000000f, 0.000000f, 1.000000f,
        0.000000f, 0.000000f, 1.000000f, 0.000000f, 0.000000f, 1.000000f,
        0.000000f, 0.000000f, 1.000000f, 0.000000f, 0.000000f, 1.000000f,
        -0.866026f, 0.000000f, 0.500000f, -0.866026f, 0.000000f, 0.500000f,
        -0.866026f, 0.000000f, 0.500000f, -0.866026f, 0.000000f, 0.500000f,
        -0.866026f, 0.000000f, 0.500000f, -0.866026f, 0.000000f, 0.500000f,
        -0.866026f, -0.000000f, -0.500000f, -0.866026f, -0.000000f, -0.500000f,
        -0.866026f, -0.000000f, -0.500000f, -0.866026f, 0.000000f, -0.500000f,
        -0.866026f, 0.000000f, -0.500000f, -0.866026f, 0.000000f, -0.500000f,
        0.000000f, 0.000000f, -1.000000f, 0.000000f, 0.000000f, -1.000000f,
        0.000000f, 0.000000f, -1.000000f, 0.000000f, 0.000000f, -1.000000f,
        0.000000f, 0.000000f, -1.000000f, 0.000000f, 0.000000f, -1.000000f,
        0.866026f, 0.000000f, -0.500000f, 0.866026f, 0.000000f, -0.500000f,
        0.866026f, 0.000000f, -0.500000f, 0.866026f, 0.000000f, -0.500000f,
        0.866026f, 0.000000f, -0.500000f, 0.866026f, 0.000000f, -0.500000f,
        0.554416f, -0.768221f, 0.320092f, 0.554416f, -0.768221f, 0.320092f,
        0.554416f, -0.768221f, 0.320092f, 0.000000f, -0.768221f, 0.640184f,
        0.000000f, -0.768221f, 0.640184f, 0.000000f, -0.768221f, 0.640184f,
        -0.554416f, -0.768221f, 0.320092f, -0.554416f, -0.768221f, 0.320092f,
        -0.554416f, -0.768221f, 0.320092f, -0.554416f, -0.768221f, -0.320092f,
        -0.554416f, -0.768221f, -0.320092f, -0.554416f, -0.768221f, -0.320092f,
        0.000000f, -0.768221f, -0.640184f, 0.000000f, -0.768221f, -0.640184f,
        0.000000f, -0.768221f, -0.640184f, 0.554416f, -0.768221f, -0.320092f,
        0.554416f, -0.768221f, -0.320092f, 0.554416f, -0.768221f, -0.320092f,
    };

    private static final float[] EDGES = {
        0.000000f, 1.050000f, 0.000000f, 0.415692f, 0.420000f, 0.000000f,
        0.000000f, 1.050000f, 0.000000f, 0.207846f, 0.420000f, 0.360000f,
        0.000000f, 1.050000f, 0.000000f, -0.207846f, 0.420000f, 0.360000f,
        0.000000f, 1.050000f, 0.000000f, -0.415692f, 0.420000f, 0.000000f,
        0.000000f, 1.050000f, 0.000000f, -0.207846f, 0.420000f, -0.360000f,
        0.000000f, 1.050000f, 0.000000f, 0.207846f, 0.420000f, -0.360000f,
        0.415692f, 0.420000f, 0.000000f, 0.207846f, 0.420000f, 0.360000f,
        0.415692f, 0.420000f, 0.000000f, 0.207846f, 0.420000f, -0.360000f,
        0.415692f, 0.420000f, 0.000000f, 0.415692f, -0.420000f, 0.000000f,
        0.415692f, 0.420000f, 0.000000f, 0.207846f, -0.420000f, 0.360000f,
        0.207846f, 0.420000f, 0.360000f, -0.207846f, 0.420000f, 0.360000f,
        0.207846f, 0.420000f, 0.360000f, 0.207846f, -0.420000f, 0.360000f,
        0.207846f, 0.420000f, 0.360000f, -0.207846f, -0.420000f, 0.360000f,
        -0.207846f, 0.420000f, 0.360000f, -0.415692f, 0.420000f, 0.000000f,
        -0.207846f, 0.420000f, 0.360000f, -0.207846f, -0.420000f, 0.360000f,
        -0.207846f, 0.420000f, 0.360000f, -0.415692f, -0.420000f, 0.000000f,
        -0.415692f, 0.420000f, 0.000000f, -0.207846f, 0.420000f, -0.360000f,
        -0.415692f, 0.420000f, 0.000000f, -0.415692f, -0.420000f, 0.000000f,
        -0.415692f, 0.420000f, 0.000000f, -0.207846f, -0.420000f, -0.360000f,
        -0.207846f, 0.420000f, -0.360000f, 0.207846f, 0.420000f, -0.360000f,
        -0.207846f, 0.420000f, -0.360000f, -0.207846f, -0.420000f, -0.360000f,
        -0.207846f, 0.420000f, -0.360000f, 0.207846f, -0.420000f, -0.360000f,
        0.207846f, 0.420000f, -0.360000f, 0.415692f, -0.420000f, 0.000000f,
        0.207846f, 0.420000f, -0.360000f, 0.207846f, -0.420000f, -0.360000f,
        0.415692f, -0.420000f, 0.000000f, 0.207846f, -0.420000f, 0.360000f,
        0.415692f, -0.420000f, 0.000000f, 0.207846f, -0.420000f, -0.360000f,
        0.415692f, -0.420000f, 0.000000f, 0.000000f, -0.720000f, 0.000000f,
        0.207846f, -0.420000f, 0.360000f, -0.207846f, -0.420000f, 0.360000f,
        0.207846f, -0.420000f, 0.360000f, 0.000000f, -0.720000f, 0.000000f,
        -0.207846f, -0.420000f, 0.360000f, -0.415692f, -0.420000f, 0.000000f,
        -0.207846f, -0.420000f, 0.360000f, 0.000000f, -0.720000f, 0.000000f,
        -0.415692f, -0.420000f, 0.000000f, -0.207846f, -0.420000f, -0.360000f,
        -0.415692f, -0.420000f, 0.000000f, 0.000000f, -0.720000f, 0.000000f,
        -0.207846f, -0.420000f, -0.360000f, 0.207846f, -0.420000f, -0.360000f,
        -0.207846f, -0.420000f, -0.360000f, 0.000000f, -0.720000f, 0.000000f,
        0.207846f, -0.420000f, -0.360000f, 0.000000f, -0.720000f, 0.000000f,
    };

    private static final String VERTEX_SHADER =
            "uniform mat4 uMVPMatrix;\n" +
            "uniform mat4 uModelMatrix;\n" +
            "uniform mat3 uNormalMatrix;\n" +
            "attribute vec3 aPosition;\n" +
            "attribute vec3 aNormal;\n" +
            "varying vec3 vWorldPos;\n" +
            "varying vec3 vNormal;\n" +
            "varying vec3 vLocalPos;\n" +
            "void main() {\n" +
            "    vLocalPos = aPosition;\n" +
            "    vWorldPos = vec3(uModelMatrix * vec4(aPosition, 1.0));\n" +
            "    vNormal = normalize(uNormalMatrix * aNormal);\n" +
            "    gl_Position = uMVPMatrix * vec4(aPosition, 1.0);\n" +
            "}\n";

    private static final String FRAGMENT_SHADER =
            "precision mediump float;\n" +
            "uniform vec3 uEyePos;\n" +
            "uniform float uHue;\n" +
            "uniform float uIsBack;\n" +
            "varying vec3 vWorldPos;\n" +
            "varying vec3 vNormal;\n" +
            "varying vec3 vLocalPos;\n" +
            "vec3 hsv2rgb(vec3 c) {\n" +
            "    vec4 K = vec4(1.0, 2.0 / 3.0, 1.0 / 3.0, 3.0);\n" +
            "    vec3 p = abs(fract(c.xxx + K.xyz) * 6.0 - K.www);\n" +
            "    return c.z * mix(K.xxx, clamp(p - K.xxx, 0.0, 1.0), c.y);\n" +
            "}\n" +
            "vec3 studioEnv(vec3 d, float hue) {\n" +
            "    // Subtle luxury background gradient\n" +
            "    vec3 col = mix(vec3(0.04, 0.06, 0.09), vec3(0.12, 0.16, 0.22), d.y * 0.5 + 0.5);\n" +
            "    // Key Light (Top-Left-Front)\n" +
            "    vec3 L1 = normalize(vec3(-0.6, 0.8, 0.7));\n" +
            "    float lobe1 = exp(7.0 * (dot(d, L1) - 1.0));\n" +
            "    vec3 col1 = hsv2rgb(vec3(mod(195.0 + hue, 360.0) / 360.0, 0.75, 1.0));\n" +
            "    col += 2.2 * lobe1 * (0.35 + 0.65 * col1);\n" +
            "    // Fill Light (Right-Front)\n" +
            "    vec3 L2 = normalize(vec3(0.7, 0.2, 0.8));\n" +
            "    float lobe2 = exp(6.0 * (dot(d, L2) - 1.0));\n" +
            "    vec3 col2 = hsv2rgb(vec3(mod(195.0 + hue + 38.0, 360.0) / 360.0, 0.70, 1.0));\n" +
            "    col += 1.6 * lobe2 * (0.35 + 0.65 * col2);\n" +
            "    // Rim Light (Top-Right-Back)\n" +
            "    vec3 L3 = normalize(vec3(0.5, 0.7, -0.6));\n" +
            "    float lobe3 = exp(5.0 * (dot(d, L3) - 1.0));\n" +
            "    vec3 col3 = hsv2rgb(vec3(mod(195.0 + hue - 40.0, 360.0) / 360.0, 0.65, 1.0));\n" +
            "    col += 1.4 * lobe3 * (0.35 + 0.65 * col3);\n" +
            "    // Bottom Bounce\n" +
            "    vec3 L4 = normalize(vec3(-0.2, -0.7, 0.5));\n" +
            "    float lobe4 = exp(4.0 * (dot(d, L4) - 1.0));\n" +
            "    col += 1.2 * lobe4 * vec3(0.90, 0.96, 1.0);\n" +
            "    return col;\n" +
            "}\n" +
            "void main() {\n" +
            "    vec3 N = normalize(vNormal);\n" +
            "    vec3 V = normalize(uEyePos - vWorldPos);\n" +
            "    float baseHue = mod(195.0 + uHue, 360.0) / 360.0;\n" +
            "    vec3 brandCol = hsv2rgb(vec3(baseHue, 0.72, 0.98));\n" +
            "    vec3 deepCol  = hsv2rgb(vec3(mod(baseHue + 0.10, 1.0), 0.85, 0.45));\n" +
            "    if (uIsBack > 0.5) {\n" +
            "        // Inside the crystal looking at back facets: normal points inside\n" +
            "        vec3 inN = -N;\n" +
            "        vec3 inR = reflect(-V, inN);\n" +
            "        vec3 envCol = studioEnv(inR, uHue);\n" +
            "        float depth = clamp(length(vLocalPos) * 1.8, 0.3, 2.2);\n" +
            "        vec3 beerAbsorption = exp(-depth * vec3(0.35, 0.20, 0.12));\n" +
            "        vec3 internalCol = mix(deepCol, brandCol * envCol, 0.65) * beerAbsorption;\n" +
            "        vec3 LBack = normalize(vec3(0.5, 0.7, -0.6));\n" +
            "        vec3 H = normalize(LBack + V);\n" +
            "        float spec = pow(max(dot(inN, H), 0.0), 24.0) * 0.75;\n" +
            "        internalCol += vec3(1.0, 1.0, 1.0) * spec;\n" +
            "        gl_FragColor = vec4(internalCol, 0.65);\n" +
            "    } else {\n" +
            "        float NdotV = clamp(dot(N, V), 0.0, 1.0);\n" +
            "        float f0 = 0.08;\n" +
            "        float fresnel = f0 + (1.0 - f0) * pow(1.0 - NdotV, 3.2);\n" +
            "        vec3 R = reflect(-V, N);\n" +
            "        vec3 reflCol = studioEnv(R, uHue);\n" +
            "        // Chromatic dispersion through glass (different indices for R, G, B)\n" +
            "        vec3 Tr = refract(-V, N, 1.0 / 1.50);\n" +
            "        vec3 Tg = refract(-V, N, 1.0 / 1.53);\n" +
            "        vec3 Tb = refract(-V, N, 1.0 / 1.57);\n" +
            "        vec3 envR = studioEnv(Tr, uHue);\n" +
            "        vec3 envG = studioEnv(Tg, uHue);\n" +
            "        vec3 envB = studioEnv(Tb, uHue);\n" +
            "        vec3 refractCol = vec3(envR.r, envG.g, envB.b) * (0.35 + 0.65 * brandCol);\n" +
            "        // Blinn-Phong specular glints from front Key and Fill lights\n" +
            "        vec3 L1 = normalize(vec3(-0.55, 0.75, 0.85));\n" +
            "        vec3 L2 = normalize(vec3(0.75, 0.35, 0.70));\n" +
            "        vec3 H1 = normalize(L1 + V);\n" +
            "        vec3 H2 = normalize(L2 + V);\n" +
            "        float spec1 = pow(max(dot(N, H1), 0.0), 64.0);\n" +
            "        float spec2 = pow(max(dot(N, H2), 0.0), 32.0);\n" +
            "        vec3 specGlint = vec3(1.0, 1.0, 1.0) * (spec1 * 1.4 + spec2 * 0.6);\n" +
            "        vec3 finalCol = mix(refractCol, reflCol, fresnel) + specGlint;\n" +
            "        float alpha = clamp(0.72 + fresnel * 0.28 + spec1 * 0.35, 0.0, 1.0);\n" +
            "        gl_FragColor = vec4(finalCol, alpha);\n" +
            "    }\n" +
            "}\n";

    private static final String EDGE_VERTEX_SHADER =
            "uniform mat4 uMVPMatrix;\n" +
            "attribute vec3 aPosition;\n" +
            "void main() {\n" +
            "    gl_Position = uMVPMatrix * vec4(aPosition, 1.0);\n" +
            "}\n";

    private static final String EDGE_FRAGMENT_SHADER =
            "precision mediump float;\n" +
            "uniform vec4 uColor;\n" +
            "void main() {\n" +
            "    gl_FragColor = uColor;\n" +
            "}\n";

    private RenderThread mRenderThread;
    private final int mTouchSlop;
    private VelocityTracker mVelocity;
    private float mDownX;
    private float mDownY;
    private float mLastX;
    private float mLastY;
    private boolean mDragging;
    private boolean mIsTwoFinger = false;
    private float mLastAngle = 0f;
    private float mLastSpan = 0f;

    public LoxyCrystalView(Context context) {
        this(context, null);
    }

    public LoxyCrystalView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public LoxyCrystalView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        mTouchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setOpaque(false);
        setSurfaceTextureListener(this);
    }

    /** A tap triggers a rapid spin boost that returns smoothly to base speed. */
    public void boost() {
        if (mRenderThread != null) {
            mRenderThread.boost();
        }
    }

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
        if (mRenderThread != null) {
            mRenderThread.terminate();
        }
        mRenderThread = new RenderThread(surface, width, height);
        mRenderThread.start();
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {
        if (mRenderThread != null) {
            mRenderThread.setSize(width, height);
        }
    }

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
        if (mRenderThread != null) {
            mRenderThread.terminate();
            mRenderThread = null;
        }
        return true;
    }

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture surface) {}

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        if (mRenderThread != null) {
            mRenderThread.setPaused(!isVisible);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (mRenderThread != null) {
            mRenderThread.setPaused(false);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (mRenderThread != null) {
            mRenderThread.setPaused(true);
        }
        super.onDetachedFromWindow();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (mVelocity == null) mVelocity = VelocityTracker.obtain();
        mVelocity.addMovement(e);

        int pointerCount = e.getPointerCount();
        int actionMasked = e.getActionMasked();

        if (actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
        } else if (actionMasked == MotionEvent.ACTION_POINTER_UP) {
            mIsTwoFinger = false;
        }

        if (pointerCount >= 2 && actionMasked != MotionEvent.ACTION_POINTER_UP) {
            // Multi-touch: two-finger twist (Roll) and pinch (Zoom)
            float p0x = e.getX(0), p0y = e.getY(0);
            float p1x = e.getX(1), p1y = e.getY(1);
            float curAngle = (float) Math.toDegrees(Math.atan2(p1y - p0y, p1x - p0x));
            float curSpan = (float) Math.hypot(p1x - p0x, p1y - p0y);
            float midX = (p0x + p1x) * 0.5f;
            float midY = (p0y + p1y) * 0.5f;

            if (!mIsTwoFinger) {
                mIsTwoFinger = true;
                mLastAngle = curAngle;
                mLastSpan = curSpan;
                mLastX = midX;
                mLastY = midY;
                if (mRenderThread != null) mRenderThread.stopInertia();
            } else {
                float dAngle = curAngle - mLastAngle;
                if (dAngle > 180f) dAngle -= 360f;
                if (dAngle < -180f) dAngle += 360f;

                float dMidX = midX - mLastX;
                float dMidY = midY - mLastY;
                float ratio = mLastSpan > 10f ? curSpan / mLastSpan : 1.0f;

                if (mRenderThread != null) {
                    mRenderThread.addOrbit(dMidX * 0.55f, dMidY * 0.45f, dAngle * 1.1f);
                    mRenderThread.adjustScale(ratio);
                }
                mLastAngle = curAngle;
                mLastSpan = curSpan;
                mLastX = midX;
                mLastY = midY;
            }
            mDragging = true;
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            return true;
        }

        // Single-touch handling
        switch (actionMasked) {
            case MotionEvent.ACTION_DOWN:
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                mDownX = e.getX();
                mDownY = e.getY();
                mLastX = mDownX;
                mLastY = mDownY;
                mDragging = false;
                mIsTwoFinger = false;
                if (mRenderThread != null) {
                    mRenderThread.stopInertia();
                }
                break;

            case MotionEvent.ACTION_MOVE:
                if (mIsTwoFinger) {
                    mIsTwoFinger = false;
                    mLastX = e.getX();
                    mLastY = e.getY();
                    break;
                }
                float dx = e.getX() - mLastX;
                float dy = e.getY() - mLastY;

                if (!mDragging && (Math.abs(e.getX() - mDownX) > mTouchSlop
                        || Math.abs(e.getY() - mDownY) > mTouchSlop)) {
                    mDragging = true;
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(true);
                    }
                }

                if (mDragging && mRenderThread != null) {
                    float cx = getWidth() * 0.5f;
                    float cy = getHeight() * 0.5f;
                    float vx = e.getX() - cx;
                    float vy = e.getY() - cy;
                    float radius = Math.min(cx, cy);
                    float distFromCenter = radius > 0 ? (float) Math.hypot(vx, vy) / radius : 0f;

                    if (distFromCenter > 0.55f) {
                        // Outer rim drag: spin Roll (Z) and Pitch/Yaw
                        double aCurr = Math.atan2(vy, vx);
                        double aLast = Math.atan2(mLastY - cy, mLastX - cx);
                        double dTheta = Math.toDegrees(aCurr - aLast);
                        if (dTheta > 180.0) dTheta -= 360.0;
                        if (dTheta < -180.0) dTheta += 360.0;
                        float dRoll = (float) dTheta * 1.2f;
                        mRenderThread.addOrbit(dx * 0.35f, dy * 0.30f, dRoll);
                    } else {
                        // Center drag: full 3D Pitch (X) and Yaw (Y) in screen space
                        mRenderThread.addOrbit(dx * 0.55f, dy * 0.45f, 0f);
                    }
                }
                mLastX = e.getX();
                mLastY = e.getY();
                break;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }
                if (mDragging && mRenderThread != null && !mIsTwoFinger) {
                    mVelocity.computeCurrentVelocity(1000);
                    float cx = getWidth() * 0.5f;
                    float cy = getHeight() * 0.5f;
                    float vx = mLastX - cx;
                    float vy = mLastY - cy;
                    float radius = Math.min(cx, cy);
                    float dist = radius > 0 ? (float) Math.hypot(vx, vy) / radius : 0f;
                    float vRoll = 0f;
                    if (dist > 0.55f) {
                        // Tangential velocity provides Roll inertia
                        float crossVal = (vx * mVelocity.getYVelocity() - vy * mVelocity.getXVelocity()) / (radius * radius + 1f);
                        vRoll = crossVal * 12.0f;
                    }
                    mRenderThread.setOrbitVelocity(
                            mVelocity.getXVelocity() * 0.08f,
                            mVelocity.getYVelocity() * 0.06f,
                            vRoll);
                } else if (actionMasked == MotionEvent.ACTION_UP && !mDragging) {
                    if (!performClick()) {
                        boost();
                    }
                }
                mDragging = false;
                mIsTwoFinger = false;
                if (mVelocity != null) {
                    mVelocity.recycle();
                    mVelocity = null;
                }
                break;
        }
        return true;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    private static class RenderThread extends Thread {
        private final SurfaceTexture mSurfaceTexture;
        private int mWidth;
        private int mHeight;
        private volatile boolean mRunning = true;
        private volatile boolean mPaused = false;

        private final float[] mOrbitMatrix = new float[16];
        private float mOrbitPitchVelocity = 0f; // angular velocity around screen X
        private float mOrbitYawVelocity = 0f;   // angular velocity around screen Y
        private float mOrbitRollVelocity = 0f;  // angular velocity around screen Z
        private float mScale = 1.0f;
        private float mSpinAngle = 0f;
        private float mBoostSpeed = 0f;
        private float mHue = 0f;
        private float mTime = 0f;

        private EGLDisplay mEglDisplay;
        private EGLConfig mEglConfig;
        private EGLContext mEglContext;
        private EGLSurface mEglSurface;

        private int mProgram;
        private int mEdgeProgram;
        private int muMVPMatrixHandle;
        private int muModelMatrixHandle;
        private int muNormalMatrixHandle;
        private int muEyePosHandle;
        private int muHueHandle;
        private int muIsBackHandle;
        private int maPositionHandle;
        private int maNormalHandle;

        private int mEdgeMVPHandle;
        private int mEdgeColorHandle;
        private int mEdgePosHandle;

        private FloatBuffer mVertexBuffer;
        private FloatBuffer mNormalBuffer;
        private FloatBuffer mEdgeBuffer;

        private final float[] mMVPMatrix = new float[16];
        private final float[] mProjMatrix = new float[16];
        private final float[] mViewMatrix = new float[16];
        private final float[] mModelMatrix = new float[16];
        private final float[] mViewProjMatrix = new float[16];
        private final float[] mNormalMatrix = new float[9];
        private final float[] mTempMatrix = new float[16];
        private final float[] mDeltaMatrix = new float[16];

        RenderThread(SurfaceTexture surfaceTexture, int width, int height) {
            mSurfaceTexture = surfaceTexture;
            mWidth = Math.max(1, width);
            mHeight = Math.max(1, height);
            Matrix.setIdentityM(mOrbitMatrix, 0);
        }

        synchronized void setSize(int width, int height) {
            mWidth = Math.max(1, width);
            mHeight = Math.max(1, height);
        }

        synchronized void setPaused(boolean paused) {
            mPaused = paused;
            notifyAll();
        }

        void terminate() {
            mRunning = false;
            synchronized (this) {
                notifyAll();
            }
            interrupt();
            try {
                join(1000);
            } catch (InterruptedException ignored) {}
        }

        synchronized void boost() {
            mBoostSpeed += 450f;
            mOrbitYawVelocity += 60f;
        }

        synchronized void stopInertia() {
            mOrbitPitchVelocity = 0f;
            mOrbitYawVelocity = 0f;
            mOrbitRollVelocity = 0f;
        }

        /**
         * Incremental screen-space rotation:
         * Delta is multiplied on the left of mOrbitMatrix to prevent gimbal lock.
         */
        synchronized void addOrbit(float dyaw, float dpitch, float droll) {
            Matrix.setIdentityM(mDeltaMatrix, 0);
            if (droll != 0f) Matrix.rotateM(mDeltaMatrix, 0, droll, 0f, 0f, 1f);
            if (dpitch != 0f) Matrix.rotateM(mDeltaMatrix, 0, dpitch, 1f, 0f, 0f);
            if (dyaw != 0f) Matrix.rotateM(mDeltaMatrix, 0, dyaw, 0f, 1f, 0f);
            Matrix.multiplyMM(mTempMatrix, 0, mDeltaMatrix, 0, mOrbitMatrix, 0);
            System.arraycopy(mTempMatrix, 0, mOrbitMatrix, 0, 16);
        }

        synchronized void setOrbitVelocity(float vYaw, float vPitch, float vRoll) {
            mOrbitYawVelocity = vYaw;
            mOrbitPitchVelocity = vPitch;
            mOrbitRollVelocity = vRoll;
        }

        synchronized void adjustScale(float ratio) {
            mScale = Math.max(0.65f, Math.min(1.85f, mScale * ratio));
        }

        @Override
        public void run() {
            if (!initGL()) {
                Log.e(TAG, "Failed to initialize EGL/GL");
                return;
            }
            try {
                initBuffers();
                initShaders();

                long lastTime = SystemClock.elapsedRealtimeNanos();

                while (mRunning) {
                    synchronized (this) {
                        while (mPaused && mRunning) {
                            try {
                                wait();
                            } catch (InterruptedException e) {
                                return;
                            }
                            lastTime = SystemClock.elapsedRealtimeNanos();
                        }
                    }
                    if (!mRunning) break;

                    long now = SystemClock.elapsedRealtimeNanos();
                    float dt = Math.min(0.06f, (now - lastTime) * 1e-9f);
                    lastTime = now;

                    update(dt);
                    draw();

                    if (!EGL14.eglSwapBuffers(mEglDisplay, mEglSurface)) {
                        break;
                    }

                    long elapsed = (SystemClock.elapsedRealtimeNanos() - now) / 1000000L;
                    long sleepMs = Math.max(1L, 16L - elapsed);
                    try {
                        Thread.sleep(sleepMs);
                    } catch (InterruptedException ignored) {
                        break;
                    }
                }
            } finally {
                releaseGL();
            }
        }

        private synchronized void update(float dt) {
            mTime += dt;
            // Continuous spin around crystal long axis
            mSpinAngle = (mSpinAngle + (32f + mBoostSpeed) * dt) % 360f;
            mBoostSpeed *= Math.max(0f, 1f - 2.8f * dt);

            // Screen-space orbit momentum decay
            if (Math.abs(mOrbitPitchVelocity) > 0.01f || Math.abs(mOrbitYawVelocity) > 0.01f
                    || Math.abs(mOrbitRollVelocity) > 0.01f) {
                addOrbit(mOrbitYawVelocity * dt, mOrbitPitchVelocity * dt, mOrbitRollVelocity * dt);
                float decay = Math.max(0f, 1f - 2.6f * dt);
                mOrbitPitchVelocity *= decay;
                mOrbitYawVelocity *= decay;
                mOrbitRollVelocity *= decay;
            }

            // Dynamic 40s spectral hue revolution
            mHue = (mHue + (360f / 40f) * dt) % 360f;
        }

        private void draw() {
            GLES20.glViewport(0, 0, mWidth, mHeight);
            GLES20.glClearColor(0.0f, 0.0f, 0.0f, 0.0f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);

            GLES20.glEnable(GLES20.GL_DEPTH_TEST);
            GLES20.glDepthFunc(GLES20.GL_LEQUAL);
            GLES20.glEnable(GLES20.GL_BLEND);
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
            GLES20.glEnable(GLES20.GL_CULL_FACE);

            float aspect = (float) mWidth / (float) mHeight;
            Matrix.perspectiveM(mProjMatrix, 0, 36f, aspect, 0.5f, 20f);

            // Camera looking at crystal from eye (0, 0, 3.4)
            Matrix.setLookAtM(mViewMatrix, 0, 0f, 0f, 3.4f, 0f, 0f, 0f, 0f, 1f, 0f);
            Matrix.multiplyMM(mViewProjMatrix, 0, mProjMatrix, 0, mViewMatrix, 0);

            // Model Transform
            Matrix.setIdentityM(mModelMatrix, 0);

            // Floating levitation
            float floatY = (float) Math.sin(mTime * 1.6f) * 0.035f;
            Matrix.translateM(mModelMatrix, 0, 0f, floatY, 0f);

            // Scale (pinch zoom)
            Matrix.scaleM(mModelMatrix, 0, mScale, mScale, mScale);

            // View-space user orbit rotation (gimbal-lock free)
            Matrix.multiplyMM(mModelMatrix, 0, mModelMatrix, 0, mOrbitMatrix, 0);

            // Iconic Loxy tilt (-24 deg lean around Z)
            Matrix.rotateM(mModelMatrix, 0, -24f, 0f, 0f, 1f);

            // Continuous ambient spin around crystal long axis
            Matrix.rotateM(mModelMatrix, 0, mSpinAngle, 0f, 1f, 0f);

            Matrix.multiplyMM(mMVPMatrix, 0, mViewProjMatrix, 0, mModelMatrix, 0);

            // Normal matrix (upper-left 3x3 of orthogonal model matrix)
            mNormalMatrix[0] = mModelMatrix[0];
            mNormalMatrix[1] = mModelMatrix[1];
            mNormalMatrix[2] = mModelMatrix[2];
            mNormalMatrix[3] = mModelMatrix[4];
            mNormalMatrix[4] = mModelMatrix[5];
            mNormalMatrix[5] = mModelMatrix[6];
            mNormalMatrix[6] = mModelMatrix[8];
            mNormalMatrix[7] = mModelMatrix[9];
            mNormalMatrix[8] = mModelMatrix[10];

            // Setup crystal program
            GLES20.glUseProgram(mProgram);
            GLES20.glUniformMatrix4fv(muMVPMatrixHandle, 1, false, mMVPMatrix, 0);
            GLES20.glUniformMatrix4fv(muModelMatrixHandle, 1, false, mModelMatrix, 0);
            GLES20.glUniformMatrix3fv(muNormalMatrixHandle, 1, false, mNormalMatrix, 0);
            GLES20.glUniform3f(muEyePosHandle, 0f, 0f, 3.4f);
            GLES20.glUniform1f(muHueHandle, mHue);

            mVertexBuffer.position(0);
            GLES20.glEnableVertexAttribArray(maPositionHandle);
            GLES20.glVertexAttribPointer(maPositionHandle, 3, GLES20.GL_FLOAT, false, 0, mVertexBuffer);

            mNormalBuffer.position(0);
            GLES20.glEnableVertexAttribArray(maNormalHandle);
            GLES20.glVertexAttribPointer(maNormalHandle, 3, GLES20.GL_FLOAT, false, 0, mNormalBuffer);

            // PASS 1: BACK FACETS (Internal glass transmission & Beer-Lambert absorption)
            GLES20.glCullFace(GLES20.GL_FRONT);
            GLES20.glDepthMask(false);
            GLES20.glUniform1f(muIsBackHandle, 1.0f);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, POSITIONS.length / 3);

            // PASS 2: FRONT FACETS (Glass surface refraction, chromatic dispersion & Fresnel specular)
            GLES20.glCullFace(GLES20.GL_BACK);
            GLES20.glDepthMask(true);
            GLES20.glEnable(GLES20.GL_POLYGON_OFFSET_FILL);
            GLES20.glPolygonOffset(1.0f, 1.0f);
            GLES20.glUniform1f(muIsBackHandle, 0.0f);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, POSITIONS.length / 3);
            GLES20.glDisable(GLES20.GL_POLYGON_OFFSET_FILL);

            GLES20.glDisableVertexAttribArray(maPositionHandle);
            GLES20.glDisableVertexAttribArray(maNormalHandle);

            // PASS 3: FACET WIREFRAME EDGES (Glinting facet boundaries)
            GLES20.glDisable(GLES20.GL_CULL_FACE);
            GLES20.glDepthMask(false);
            GLES20.glUseProgram(mEdgeProgram);
            GLES20.glUniformMatrix4fv(mEdgeMVPHandle, 1, false, mMVPMatrix, 0);
            GLES20.glUniform4f(mEdgeColorHandle, 0.92f, 0.97f, 1.0f, 0.85f);
            GLES20.glLineWidth(2.4f);

            mEdgeBuffer.position(0);
            GLES20.glEnableVertexAttribArray(mEdgePosHandle);
            GLES20.glVertexAttribPointer(mEdgePosHandle, 3, GLES20.GL_FLOAT, false, 0, mEdgeBuffer);

            GLES20.glDrawArrays(GLES20.GL_LINES, 0, EDGES.length / 3);

            GLES20.glDisableVertexAttribArray(mEdgePosHandle);
            GLES20.glDepthMask(true);
        }

        private void initBuffers() {
            ByteBuffer pb = ByteBuffer.allocateDirect(POSITIONS.length * 4);
            pb.order(ByteOrder.nativeOrder());
            mVertexBuffer = pb.asFloatBuffer();
            mVertexBuffer.put(POSITIONS);
            mVertexBuffer.position(0);

            ByteBuffer nb = ByteBuffer.allocateDirect(NORMALS.length * 4);
            nb.order(ByteOrder.nativeOrder());
            mNormalBuffer = nb.asFloatBuffer();
            mNormalBuffer.put(NORMALS);
            mNormalBuffer.position(0);

            ByteBuffer eb = ByteBuffer.allocateDirect(EDGES.length * 4);
            eb.order(ByteOrder.nativeOrder());
            mEdgeBuffer = eb.asFloatBuffer();
            mEdgeBuffer.put(EDGES);
            mEdgeBuffer.position(0);
        }

        private void initShaders() {
            mProgram = createProgram(VERTEX_SHADER, FRAGMENT_SHADER);
            muMVPMatrixHandle = GLES20.glGetUniformLocation(mProgram, "uMVPMatrix");
            muModelMatrixHandle = GLES20.glGetUniformLocation(mProgram, "uModelMatrix");
            muNormalMatrixHandle = GLES20.glGetUniformLocation(mProgram, "uNormalMatrix");
            muEyePosHandle = GLES20.glGetUniformLocation(mProgram, "uEyePos");
            muHueHandle = GLES20.glGetUniformLocation(mProgram, "uHue");
            muIsBackHandle = GLES20.glGetUniformLocation(mProgram, "uIsBack");
            maPositionHandle = GLES20.glGetAttribLocation(mProgram, "aPosition");
            maNormalHandle = GLES20.glGetAttribLocation(mProgram, "aNormal");

            mEdgeProgram = createProgram(EDGE_VERTEX_SHADER, EDGE_FRAGMENT_SHADER);
            mEdgeMVPHandle = GLES20.glGetUniformLocation(mEdgeProgram, "uMVPMatrix");
            mEdgeColorHandle = GLES20.glGetUniformLocation(mEdgeProgram, "uColor");
            mEdgePosHandle = GLES20.glGetAttribLocation(mEdgeProgram, "aPosition");
        }

        private static int loadShader(int type, String shaderCode) {
            int shader = GLES20.glCreateShader(type);
            GLES20.glShaderSource(shader, shaderCode);
            GLES20.glCompileShader(shader);
            int[] compiled = new int[1];
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0);
            if (compiled[0] == 0) {
                Log.e(TAG, "Could not compile shader " + type + ": " + GLES20.glGetShaderInfoLog(shader));
                GLES20.glDeleteShader(shader);
                shader = 0;
            }
            return shader;
        }

        private static int createProgram(String vertexSource, String fragmentSource) {
            int vertexShader = loadShader(GLES20.GL_VERTEX_SHADER, vertexSource);
            if (vertexShader == 0) return 0;
            int pixelShader = loadShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource);
            if (pixelShader == 0) return 0;

            int program = GLES20.glCreateProgram();
            if (program != 0) {
                GLES20.glAttachShader(program, vertexShader);
                GLES20.glAttachShader(program, pixelShader);
                GLES20.glLinkProgram(program);
                int[] linkStatus = new int[1];
                GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linkStatus, 0);
                if (linkStatus[0] != GLES20.GL_TRUE) {
                    Log.e(TAG, "Could not link program: " + GLES20.glGetProgramInfoLog(program));
                    GLES20.glDeleteProgram(program);
                    program = 0;
                }
            }
            return program;
        }

        private boolean initGL() {
            mEglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            if (mEglDisplay == EGL14.EGL_NO_DISPLAY) return false;

            int[] version = new int[2];
            if (!EGL14.eglInitialize(mEglDisplay, version, 0, version, 1)) return false;

            int[] attribList = {
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                    EGL14.EGL_RED_SIZE, 8,
                    EGL14.EGL_GREEN_SIZE, 8,
                    EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_DEPTH_SIZE, 16,
                    EGL14.EGL_NONE
            };

            EGLConfig[] configs = new EGLConfig[1];
            int[] numConfig = new int[1];
            if (!EGL14.eglChooseConfig(mEglDisplay, attribList, 0, configs, 0, configs.length, numConfig, 0)
                    || numConfig[0] == 0) {
                return false;
            }
            mEglConfig = configs[0];

            int[] ctxAttribs = {
                    EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
                    EGL14.EGL_NONE
            };
            mEglContext = EGL14.eglCreateContext(mEglDisplay, mEglConfig, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0);
            if (mEglContext == EGL14.EGL_NO_CONTEXT) return false;

            int[] surfaceAttribs = { EGL14.EGL_NONE };
            mEglSurface = EGL14.eglCreateWindowSurface(mEglDisplay, mEglConfig, mSurfaceTexture, surfaceAttribs, 0);
            if (mEglSurface == EGL14.EGL_NO_SURFACE) return false;

            return EGL14.eglMakeCurrent(mEglDisplay, mEglSurface, mEglSurface, mEglContext);
        }

        private void releaseGL() {
            if (mProgram != 0) {
                GLES20.glDeleteProgram(mProgram);
                mProgram = 0;
            }
            if (mEdgeProgram != 0) {
                GLES20.glDeleteProgram(mEdgeProgram);
                mEdgeProgram = 0;
            }
            if (mEglDisplay != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(mEglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                if (mEglSurface != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglDestroySurface(mEglDisplay, mEglSurface);
                }
                if (mEglContext != EGL14.EGL_NO_CONTEXT) {
                    EGL14.eglDestroyContext(mEglDisplay, mEglContext);
                }
                EGL14.eglTerminate(mEglDisplay);
            }
            mEglDisplay = EGL14.EGL_NO_DISPLAY;
            mEglContext = EGL14.EGL_NO_CONTEXT;
            mEglSurface = EGL14.EGL_NO_SURFACE;
        }
    }
}
