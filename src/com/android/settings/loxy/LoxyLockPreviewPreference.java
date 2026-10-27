/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.WallpaperInfo;
import android.app.WallpaperManager;
import android.content.Context;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.RemoteException;
import android.provider.Settings;
import android.util.AttributeSet;
import android.util.Log;
import android.view.Display;
import android.view.Gravity;
import android.view.SurfaceControlViewHost;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import com.android.settings.R;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxySquircle;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The REAL lock screen as the preview of "Kilit ekranı ve saat": SystemUI renders its own
 * lock screen (the Loxy clock plugin with every editor value, the lock icon and the lock screen
 * shortcuts) into this preference through the same remote preview the wallpaper picker uses
 * (content://com.android.systemui.customization, KeyguardRemotePreviewManager). The current lock
 * wallpaper (with the dark theme dim LoxyServices applies) is drawn under it. Nothing is
 * imitated: what changes here is what the lock screen shows.
 */
public class LoxyLockPreviewPreference extends Preference {
    private static final String TAG = "LoxyLockPreview";

    private static final Uri PROVIDER = Uri.parse("content://com.android.systemui.customization");
    // KeyguardPreviewConstants (SystemUI customization library).
    private static final String KEY_HOST_TOKEN = "host_token";
    private static final String KEY_VIEW_WIDTH = "width";
    private static final String KEY_VIEW_HEIGHT = "height";
    private static final String KEY_DISPLAY_ID = "display_id";
    private static final String KEY_SURFACE_PACKAGE = "surface_package";
    private static final String KEY_CALLBACK = "callback";
    /** Any message id SystemUI does not handle ends the preview (PreviewLifecycleObserver). */
    private static final int MSG_DESTROY = 0x10C5;
    /** Dim LoxyServices applies to the wallpaper in the dark theme (LoxyGlassBackdrop too). */
    private static final String KEY_WALL_DIM = "loxy_wall_dim";

    private static final ExecutorService sExecutor = Executors.newSingleThreadExecutor();

    private final Handler mMain = new Handler(Looper.getMainLooper());
    private FrameLayout mFrame;
    private SurfaceView mSurface;
    private TextView mError;
    private Message mCallback;
    private SurfaceControlViewHost.SurfacePackage mPackage;
    private int mRequest;
    private boolean mObserving;

    private final ContentObserver mWallObserver = new ContentObserver(mMain) {
        @Override
        public void onChange(boolean selfChange) {
            drawWallpaper();
        }
    };
    private final WallpaperManager.OnColorsChangedListener mColors = (colors, which) ->
            mMain.post(this::drawWallpaper);

    public LoxyLockPreviewPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        setLayoutResource(R.layout.loxy_lock_preview);
        setSelectable(false);
        setPersistent(false);
    }

    @Override
    public void onBindViewHolder(PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        holder.setDividerAllowedAbove(false);
        holder.setDividerAllowedBelow(false);
        FrameLayout frame = (FrameLayout) holder.findViewById(R.id.loxy_lock_preview_frame);
        if (frame == null || frame == mFrame) return;
        mFrame = frame;
        build(frame);
    }

    @Override
    public void onDetached() {
        release();
        stopObserving();
        super.onDetached();
    }

    // ------------------------------------------------------------------ views
    private void build(FrameLayout frame) {
        Context ctx = getContext();
        frame.removeAllViews();
        Rect screen = ctx.getSystemService(android.view.WindowManager.class)
                .getMaximumWindowMetrics().getBounds();
        int h = Math.round(Math.min(LoxyDesign.dp(ctx, 420),
                ctx.getResources().getDisplayMetrics().heightPixels * 0.46f));
        int w = Math.round(h * screen.width() / (float) Math.max(1, screen.height()));
        ViewGroup.LayoutParams lp = frame.getLayoutParams();
        lp.width = w;
        lp.height = h;
        frame.setLayoutParams(lp);

        mSurface = new SurfaceView(ctx);
        mSurface.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override
            public void surfaceCreated(SurfaceHolder holder) {
                startObserving();
                drawWallpaper();
                requestPreview();
            }

            @Override
            public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
                drawWallpaper();
            }

            @Override
            public void surfaceDestroyed(SurfaceHolder holder) {
                release();
            }
        });
        frame.addView(mSurface, new FrameLayout.LayoutParams(w, h));

        // G2 squircle corners: the page background covers everything outside the squircle
        // (a SurfaceView itself can only be clipped with circular corners).
        frame.addView(new CornerMask(ctx), new FrameLayout.LayoutParams(w, h));

        mError = new TextView(ctx);
        mError.setText(R.string.loxy_lock_preview_unavailable);
        mError.setTextColor(Color.WHITE);
        mError.setGravity(Gravity.CENTER);
        int pad = LoxyDesign.dpi(ctx, 16);
        mError.setPadding(pad, pad, pad, pad);
        mError.setVisibility(View.GONE);
        frame.addView(mError, new FrameLayout.LayoutParams(w, h));
        frame.setContentDescription(ctx.getString(R.string.loxy_lock_preview_desc));
    }

    /** Fills the page background outside the squircle of the preview. */
    private static final class CornerMask extends View {
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path mPath = new Path();

        CornerMask(Context ctx) {
            super(ctx);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            mPaint.setColor(LoxyDesign.bg(getContext()));
            mPath.reset();
            RectF r = new RectF(0, 0, getWidth(), getHeight());
            LoxySquircle.addRect(mPath, r, LoxyDesign.dp(getContext(), 28), LoxySquircle.N_CARD);
            mPath.setFillType(Path.FillType.INVERSE_EVEN_ODD);
            canvas.drawPath(mPath, mPaint);
        }
    }

    // ------------------------------------------------------------------ wallpaper
    private void startObserving() {
        if (mObserving) return;
        mObserving = true;
        getContext().getContentResolver().registerContentObserver(
                Settings.Secure.getUriFor(KEY_WALL_DIM), false, mWallObserver);
        try {
            WallpaperManager.getInstance(getContext()).addOnColorsChangedListener(mColors, mMain);
        } catch (RuntimeException e) {
            Log.w(TAG, "no wallpaper change events", e);
        }
    }

    private void stopObserving() {
        if (!mObserving) return;
        mObserving = false;
        getContext().getContentResolver().unregisterContentObserver(mWallObserver);
        try {
            WallpaperManager.getInstance(getContext()).removeOnColorsChangedListener(mColors);
        } catch (RuntimeException e) {
            // not registered
        }
    }

    /**
     * Draws the lock screen wallpaper into the SurfaceView's own buffer; SystemUI's lock screen
     * (the child surface) is composed on top of it. A live wallpaper is shown by its own
     * thumbnail, the picture its package publishes.
     */
    private void drawWallpaper() {
        SurfaceView sv = mSurface;
        if (sv == null || !sv.getHolder().getSurface().isValid()) return;
        Context ctx = getContext();
        final int w = sv.getWidth();
        final int h = sv.getHeight();
        if (w <= 0 || h <= 0) return;
        sExecutor.execute(() -> {
            Drawable d = null;
            try {
                WallpaperManager wm = WallpaperManager.getInstance(ctx);
                int which = wm.getWallpaperId(WallpaperManager.FLAG_LOCK) > 0
                        ? WallpaperManager.FLAG_LOCK : WallpaperManager.FLAG_SYSTEM;
                WallpaperInfo live = wm.getWallpaperInfo(which);
                if (live != null) {
                    d = live.loadThumbnail(ctx.getPackageManager());
                } else {
                    d = wm.getDrawable(which);
                }
            } catch (RuntimeException e) {
                Log.w(TAG, "lock wallpaper unavailable", e);
            }
            float dim = Settings.Secure.getFloat(ctx.getContentResolver(), KEY_WALL_DIM, 0f);
            final Drawable pic = d;
            final float dimF = Math.max(0f, Math.min(1f, dim));
            mMain.post(() -> paint(sv, pic, dimF, w, h));
        });
    }

    private void paint(SurfaceView sv, Drawable pic, float dim, int w, int h) {
        if (sv != mSurface || !sv.getHolder().getSurface().isValid()) return;
        Canvas c = null;
        try {
            c = sv.getHolder().lockHardwareCanvas();
            if (c == null) return;
            c.drawColor(Color.BLACK);
            if (pic != null) {
                int iw = Math.max(1, pic.getIntrinsicWidth());
                int ih = Math.max(1, pic.getIntrinsicHeight());
                if (pic instanceof BitmapDrawable) {
                    Bitmap b = ((BitmapDrawable) pic).getBitmap();
                    if (b != null) {
                        iw = b.getWidth();
                        ih = b.getHeight();
                    }
                }
                // Centre crop, as the wallpaper is shown on the lock screen.
                float s = Math.max(w / (float) iw, h / (float) ih);
                int dw = Math.round(iw * s);
                int dh = Math.round(ih * s);
                int left = (w - dw) / 2;
                int top = (h - dh) / 2;
                pic.setBounds(left, top, left + dw, top + dh);
                pic.draw(c);
            }
            if (dim > 0f) c.drawColor(Color.argb(Math.round(255 * dim), 0, 0, 0));
        } catch (RuntimeException e) {
            Log.w(TAG, "drawing the wallpaper failed", e);
        } finally {
            if (c != null) {
                try {
                    sv.getHolder().unlockCanvasAndPost(c);
                } catch (RuntimeException e) {
                    // surface gone
                }
            }
        }
    }

    // ------------------------------------------------------------------ SystemUI preview
    private void requestPreview() {
        SurfaceView sv = mSurface;
        if (sv == null) return;
        Display display = sv.getDisplay();
        Bundle request = new Bundle();
        request.putBinder(KEY_HOST_TOKEN, sv.getHostToken());
        request.putInt(KEY_VIEW_WIDTH, sv.getWidth());
        request.putInt(KEY_VIEW_HEIGHT, sv.getHeight());
        request.putInt(KEY_DISPLAY_ID, display != null ? display.getDisplayId()
                : Display.DEFAULT_DISPLAY);
        final int id = ++mRequest;
        final Context ctx = getContext();
        sExecutor.execute(() -> {
            Bundle result = null;
            try {
                result = ctx.getContentResolver().call(PROVIDER, "preview", null, request);
            } catch (RuntimeException e) {
                Log.w(TAG, "SystemUI lock screen preview failed", e);
            }
            final Bundle r = result;
            mMain.post(() -> onPreview(id, sv, r));
        });
    }

    private void onPreview(int id, SurfaceView sv, Bundle result) {
        SurfaceControlViewHost.SurfacePackage pkg = result == null ? null
                : result.getParcelable(KEY_SURFACE_PACKAGE,
                        SurfaceControlViewHost.SurfacePackage.class);
        Message callback = result == null ? null
                : result.getParcelable(KEY_CALLBACK, Message.class);
        if (id != mRequest || sv != mSurface || !sv.getHolder().getSurface().isValid()) {
            // Outdated: tell SystemUI to drop it.
            destroy(callback, pkg);
            return;
        }
        if (pkg == null) {
            if (mError != null) mError.setVisibility(View.VISIBLE);
            return;
        }
        if (mError != null) mError.setVisibility(View.GONE);
        release();
        mPackage = pkg;
        mCallback = callback;
        sv.setChildSurfacePackage(pkg);
    }

    private void release() {
        mRequest++;
        destroy(mCallback, mPackage);
        mCallback = null;
        mPackage = null;
    }

    private static void destroy(Message callback, SurfaceControlViewHost.SurfacePackage pkg) {
        if (callback != null && callback.replyTo != null) {
            Message m = Message.obtain();
            m.what = MSG_DESTROY;
            try {
                callback.replyTo.send(m);
            } catch (RemoteException e) {
                // SystemUI is gone; nothing to end
            }
        }
        if (pkg != null) pkg.release();
    }
}
