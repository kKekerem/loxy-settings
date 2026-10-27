/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.view.Choreographer;
import android.widget.FrameLayout;
import android.widget.ImageView;

import com.android.settings.R;
import com.loxy.common.LoxySquircleDrawable;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Plays the active boot animation inside a phone-shaped frame. Frames are
 * decoded from the zip and shown at the fps declared in desc.txt (the loop
 * part twice, then the remaining parts once), mirroring BootAnimation.
 */
final class LoxyBootAnimPreviewDialog {
    private LoxyBootAnimPreviewDialog() {}

    static void show(Context context) {
        File custom = new File("/data/misc/bootanim/loxy/bootanimation.zip");
        File zipFile = custom.canRead() ? custom : new File("/product/media/bootanimation.zip");

        ImageView image = new ImageView(context);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setBackgroundColor(Color.BLACK);
        FrameLayout frame = new FrameLayout(context);
        int pad = Math.round(10 * context.getResources().getDisplayMetrics().density);
        frame.setPadding(pad, pad, pad, pad);
        // The boot animation plays on black, so the frame is black too (no grey bezel).
        LoxySquircleDrawable bezel = new LoxySquircleDrawable(Color.BLACK, 36 * pad / 10f);
        frame.setBackground(bezel);
        int h = Math.round(420 * context.getResources().getDisplayMetrics().density);
        frame.addView(image, new FrameLayout.LayoutParams(Math.round(h * 0.46f), h));

        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(R.string.loxy_bootanim_preview_title)
                .setView(frame)
                .setPositiveButton(android.R.string.ok, null)
                .create();

        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            final List<Bitmap> frames = new ArrayList<>();
            int fps = 60;
            try (ZipFile zip = new ZipFile(zipFile)) {
                ZipEntry descEntry = zip.getEntry("desc.txt");
                String desc = new String(zip.getInputStream(descEntry).readAllBytes());
                String[] lines = desc.trim().split("\n");
                String[] header = lines[0].trim().split("\\s+");
                fps = Integer.parseInt(header[2]);
                for (int i = 1; i < lines.length; i++) {
                    String[] p = lines[i].trim().split("\\s+");
                    if (p.length < 4) continue;
                    int repeats = "0".equals(p[1]) ? 2 : Integer.parseInt(p[1]);
                    int pause = Integer.parseInt(p[2]);
                    List<String> names = new ArrayList<>();
                    zip.stream().filter(e -> e.getName().startsWith(p[3] + "/")
                            && !e.isDirectory()).forEach(e -> names.add(e.getName()));
                    Collections.sort(names);
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inSampleSize = 2;
                    for (int r = 0; r < repeats; r++) {
                        for (String n : names) {
                            frames.add(BitmapFactory.decodeStream(zip.getInputStream(
                                    zip.getEntry(n)), null, o));
                        }
                    }
                    for (int k = 0; k < pause && !frames.isEmpty(); k++) {
                        frames.add(frames.get(frames.size() - 1));
                    }
                    if (frames.size() > 900) break; // memory guard
                }
            } catch (IOException | RuntimeException e) {
                frames.clear();
            }
            final long frameNanos = 1_000_000_000L / Math.max(1, fps);
            main.post(() -> play(image, frames, frameNanos, dialog));
        }).start();
        dialog.show();
    }

    private static void play(ImageView image, List<Bitmap> frames, long frameNanos,
            AlertDialog dialog) {
        if (frames.isEmpty()) {
            // The zip could not be read: say so instead of showing an empty frame.
            android.widget.TextView err = new android.widget.TextView(image.getContext());
            err.setText(R.string.loxy_bootanim_preview_unreadable);
            err.setTextColor(Color.WHITE);
            err.setGravity(android.view.Gravity.CENTER);
            if (image.getParent() instanceof FrameLayout) {
                ((FrameLayout) image.getParent()).addView(err, new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT));
            }
            return;
        }
        final long[] start = {0};
        Choreographer.getInstance().postFrameCallback(new Choreographer.FrameCallback() {
            @Override
            public void doFrame(long now) {
                if (!dialog.isShowing()) return;
                if (start[0] == 0) start[0] = now;
                int idx = (int) ((now - start[0]) / frameNanos);
                if (idx >= frames.size()) {
                    start[0] = now; // replay
                    idx = 0;
                }
                Bitmap b = frames.get(idx);
                if (b != null) image.setImageBitmap(b);
                Choreographer.getInstance().postFrameCallback(this);
            }
        });
    }
}
