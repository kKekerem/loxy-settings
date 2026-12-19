/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.RemoteException;
import android.util.Log;
import android.view.Display;
import android.view.SurfaceControlViewHost;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;

import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxySquircle;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The REAL lock screen, drawn by SystemUI, inside the Loxy UI lock / AOD page (item 21, 15 Dec): Android's own
 * remote keyguard preview (the one the wallpaper picker uses: content://com.android.systemui.customization,
 * KeyguardRemotePreviewManager). The clock is the selected ClockRegistry clock with the user's settings, so the
 * preview and the phone are one renderer; a changed setting asks SystemUI for a fresh preview.
 */
public final class LoxyLockLivePreview extends FrameLayout implements SurfaceHolder.Callback {
    private static final String TAG = "LoxyLockLivePreview";
    private static final Uri PROVIDER = Uri.parse("content://com.android.systemui.customization");
    // KeyguardPreviewConstants / KeyguardRemotePreviewManager keys
    private static final String KEY_HOST_TOKEN = "host_token";
    private static final String KEY_VIEW_WIDTH = "width";
    private static final String KEY_VIEW_HEIGHT = "height";
    private static final String KEY_DISPLAY_ID = "display_id";
    private static final String KEY_SURFACE_PACKAGE = "surface_package";
    private static final String KEY_CALLBACK = "callback";
    /** Any id the manager does not know destroys the renderer. */
    private static final int MESSAGE_DESTROY = 0;
    private static final long REFRESH_DELAY_MS = 350;
    private static final ExecutorService sWorker = Executors.newSingleThreadExecutor();

    private final SurfaceView mSurface;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final Runnable mRequest = this::request;
    private SurfaceControlViewHost.SurfacePackage mPackage;
    private Message mCallback;
    private boolean mSurfaceReady;
    private int mGeneration;

    public LoxyLockLivePreview(Context context) {
        super(context);
        mSurface = new SurfaceView(context);
        // below the window: the corner mask (drawn by this view) covers what lies outside the shape
        mSurface.setZOrderOnTop(false);
        mSurface.getHolder().addCallback(this);
        addView(mSurface, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        addView(new CornerMask(context), new LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT));
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }

    /** Width that keeps the phone's own aspect ratio for [height] px. */
    public static int widthFor(Context context, int height) {
        Display d = context.getDisplay();
        if (d == null) return Math.round(height * 0.46f);
        android.graphics.Point p = new android.graphics.Point();
        d.getRealSize(p);
        int shortSide = Math.min(p.x, p.y), longSide = Math.max(p.x, p.y);
        return longSide > 0 ? Math.round(height * shortSide / (float) longSide) : Math.round(height * 0.46f);
    }

    /** A setting changed: ask SystemUI again (debounced). */
    public void refresh() {
        mMain.removeCallbacks(mRequest);
        if (mSurfaceReady) mMain.postDelayed(mRequest, REFRESH_DELAY_MS);
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        mSurfaceReady = true;
        mMain.removeCallbacks(mRequest);
        mMain.post(mRequest);
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        mSurfaceReady = false;
        mMain.removeCallbacks(mRequest);
    }

    @Override
    protected void onDetachedFromWindow() {
        mMain.removeCallbacks(mRequest);
        mGeneration++;
        release();
        super.onDetachedFromWindow();
    }

    private void request() {
        if (!mSurfaceReady || !isAttachedToWindow()) return;
        final IBinder host = mSurface.getHostToken();
        final int w = mSurface.getWidth(), h = mSurface.getHeight();
        final Display display = getDisplay();
        if (host == null || w <= 0 || h <= 0 || display == null) return;
        final Bundle b = new Bundle();
        b.putBinder(KEY_HOST_TOKEN, host);
        b.putInt(KEY_VIEW_WIDTH, w);
        b.putInt(KEY_VIEW_HEIGHT, h);
        b.putInt(KEY_DISPLAY_ID, display.getDisplayId());
        final int generation = ++mGeneration;
        final Context app = getContext().getApplicationContext();
        // SystemUI builds the preview on its main thread; never wait for it on ours
        sWorker.execute(() -> {
            Bundle r = null;
            try {
                r = app.getContentResolver().call(PROVIDER, "", null, b);
            } catch (RuntimeException e) {
                Log.w(TAG, "SystemUI lock screen preview unavailable: " + e.getMessage());
            }
            final Bundle result = r;
            mMain.post(() -> show(generation, result));
        });
    }

    private void show(int generation, Bundle result) {
        SurfaceControlViewHost.SurfacePackage pkg = result == null ? null
                : result.getParcelable(KEY_SURFACE_PACKAGE, SurfaceControlViewHost.SurfacePackage.class);
        Message callback = result == null ? null : result.getParcelable(KEY_CALLBACK, Message.class);
        if (generation != mGeneration || !mSurfaceReady || pkg == null) {
            // a newer request or a gone surface: this preview is not shown
            destroy(callback);
            if (pkg != null) pkg.release();
            return;
        }
        // SystemUI already dropped the renderer it had for this host; only the local handle goes
        if (mPackage != null) mPackage.release();
        mPackage = pkg;
        mCallback = callback;
        mSurface.setChildSurfacePackage(pkg);
    }

    private void release() {
        destroy(mCallback);
        mCallback = null;
        if (mPackage != null) {
            mPackage.release();
            mPackage = null;
        }
    }

    private static void destroy(Message callback) {
        if (callback == null || callback.replyTo == null) return;
        Message m = Message.obtain();
        m.what = MESSAGE_DESTROY;
        try {
            callback.replyTo.send(m);
        } catch (RemoteException e) {
            // SystemUI is gone: so is the renderer
        }
    }

    /** Paints the page colour outside a continuous-corner (G2) phone outline: no square edge, no circular arc. */
    private static final class CornerMask extends View {
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path mPath = new Path();
        private final RectF mRect = new RectF();

        CornerMask(Context c) {
            super(c);
            mPath.setFillType(Path.FillType.EVEN_ODD);
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            mPath.reset();
            mPath.setFillType(Path.FillType.EVEN_ODD);
            mPath.addRect(0, 0, w, h, Path.Direction.CW);
            mRect.set(0, 0, w, h);
            // a phone's display corner, scaled to the preview
            float r = Math.min(w, h) * 0.13f;
            LoxySquircle.addRect(mPath, mRect, r, LoxySquircle.N_CARD);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            mPaint.setColor(LoxyDesign.bg(getContext()));
            canvas.drawPath(mPath, mPaint);
        }
    }
}
