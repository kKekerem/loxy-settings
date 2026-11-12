/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.WallpaperManager;
import android.app.settings.SettingsEnums;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.android.settings.R;
import com.android.settings.core.InstrumentedFragment;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxySquircle;
import com.loxy.common.LoxySquircleDrawable;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Embedded One UI 7 + Material 3 Wallpaper & Weather Effects Studio inside Settings.
 * Eliminates the standalone GalleryActivity window.
 */
@androidx.annotation.Keep
public class LoxyWallpaperFragment extends InstrumentedFragment {
    private static final String DIR = "/product/media/wallpaper/loxy/";
    private static final ExecutorService sExecutor = Executors.newFixedThreadPool(4);
    private static final LruCache<String, Bitmap> sThumbCache = new LruCache<>(32);
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private static final String WALL_PKG = "com.loxy.wallpapers";
    private static final String[] PAIRS = {
        "pair00_pearl_wave", "pair01_loxy_genesis", "pair02_fluid_void",
        "pair03_prismatic_caustics", "pair04_geometric_obsidian", "pair05_spectral_aurora",
        "pair06_matrix"
    };
    private static final String[] PAIR_TITLES = {
        "İnci Dalga", "Loxy Genesis", "Sıvı Boşluk", "Prizmatik Kırılma",
        "Geometrik Obsidyen", "Spektral Aurora", "Loxy Matris"
    };
    /** A Loxy picture on the lock screen: LoxyServices DepthMaskController finds its layer. */
    private static final String LOCK_WALL_ID = "loxy_wall_lock_id";
    private static final String LOCK_WALL_NAME = "loxy_wall_lock_name";
    private static final String[] EXTRAS = {
        "extra_spatial_ribbon_dark", "extra_fluid_crystal_dark", "extra_prism_crystal_light"
    };
    private static final int[][] CLASSICS = {
        {0xFF0F172A, 0xFF1E3A8A}, {0xFF111111, 0xFF3A3A3C}, {0xFFE7D9C4, 0xFFB89F7E},
        {0xFF003B46, 0xFF07575B}, {0xFF2E1065, 0xFF7C3AED}, {0xFFF2F2F7, 0xFFD1D1D6},
    };
    private static final String[][] EFFECTS = {
        {"rain", "Yağmur"},
        {"snow", "Kar"},
        {"fog", "Sis"},
        {"none", "Kapalı"}
    };
    private static final int REQ_PHOTO_WALL = 201;

    private float mDensity;
    private LinearLayout mEffectContainer;

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.DISPLAY;
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        Context ctx = inflater.getContext();
        mDensity = ctx.getResources().getDisplayMetrics().density;

        ScrollView scroll = new ScrollView(ctx);
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        col.setPadding(pad, dp(12), pad, dp(32));
        scroll.addView(col);

        // 1. One UI Header Card: Active Theme Pair + Weather Effect Chips
        LinearLayout heroCard = new LinearLayout(ctx);
        heroCard.setOrientation(LinearLayout.VERTICAL);
        heroCard.setPadding(dp(18), dp(18), dp(18), dp(18));
        heroCard.setBackground(new LoxySquircleDrawable(LoxyDesign.card(ctx), dp(24))
                .setExponent(LoxySquircle.N_CARD));

        TextView heroTitle = text(ctx, "Kilit ve ana ekranda hava efekti", 17, true);
        heroCard.addView(heroTitle);
        TextView heroSub = text(ctx, "Yağmur ve kar resimdeki nesnelerin üstüne düşer, sis üstte süzülür. "
                + "Sabit duvar kağıtlarında çalışır.", 13, false);
        heroSub.setAlpha(0.7f);
        heroCard.addView(heroSub);

        mEffectContainer = new LinearLayout(ctx);
        mEffectContainer.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        eLp.topMargin = dp(12);
        heroCard.addView(mEffectContainer, eLp);
        refreshEffectChips(ctx);
        col.addView(heroCard);

        // 2. Loxy Auto Dark/Light Pairs
        col.addView(sectionHeader(ctx, "Loxy Temaya Duyarlı Çiftler (Açık / Koyu Otomatik)"));
        GridLayout pairGrid = grid(ctx);
        for (int i = 0; i < PAIRS.length; i++) {
            final String pair = PAIRS[i];
            final String label = PAIR_TITLES[i];
            String variant = pair + (isDark(ctx) ? "_dark" : "_light");
            if (!resolveFile(variant).canRead()) continue;
            pairGrid.addView(tile(ctx, variant, i, label, v -> choosePair(ctx, pair)));
        }
        col.addView(pairGrid);

        // 3. Loxy Extras
        col.addView(sectionHeader(ctx, "Özel Kristal Koleksiyonu"));
        GridLayout extraGrid = grid(ctx);
        int extraIdx = 0;
        for (String name : EXTRAS) {
            if (!resolveFile(name).canRead()) continue;
            extraGrid.addView(tile(ctx, name, extraIdx++, null, v -> chooseSingle(ctx, name)));
        }
        col.addView(extraGrid);

        // 4. Procedural One UI Gradients
        col.addView(sectionHeader(ctx, "Minimalist Gradyanlar"));
        GridLayout classicGrid = grid(ctx);
        for (int i = 0; i < CLASSICS.length; i++) {
            final int idx = i;
            classicGrid.addView(tile(ctx, null, idx, null, v -> chooseClassic(ctx, idx)));
        }
        col.addView(classicGrid);

        // 5. Live & Custom Photo Wallpapers
        col.addView(sectionHeader(ctx, "Canlı Sahne ve Galeri"));
        LinearLayout actionsCard = new LinearLayout(ctx);
        actionsCard.setOrientation(LinearLayout.VERTICAL);
        actionsCard.setBackground(new LoxySquircleDrawable(LoxyDesign.card(ctx), dp(24))
                .setExponent(LoxySquircle.N_CARD));
        actionsCard.addView(actionRow(ctx, "Canlı Loxy Kristal Duvar Kağıdı",
                "Gerçek zamanlı kırılma ve renk döngüsü",
                v -> launchLiveService(ctx, "com.loxy.wallpapers.ShaderWallpaperService")));
        actionsCard.addView(actionRow(ctx, "Canlı Hava Efektli Duvar Kağıdı",
                "Seçili yağmur/kar efektini canlı sahne olarak uygula",
                v -> launchLiveService(ctx, "com.loxy.wallpapers.WeatherWallpaperService")));
        // Parallax: the picture is chosen in Loxy Duvar Kağıtları (ParallaxWallpaperService reads
        // it from there); picking one opens the live preview with the real effect.
        actionsCard.addView(actionRow(ctx, "Paralaks Duvar Kağıdı",
                "Telefonu eğince resim derinlik kazanır; Loxy resimlerinde nesne ayrı kayar",
                v -> {
                    try {
                        startActivity(new Intent().setComponent(new ComponentName(WALL_PKG,
                                "com.loxy.wallpapers.ParallaxPickActivity"))
                                .putExtra("preview_after_pick", true));
                    } catch (RuntimeException e) {
                        Toast.makeText(ctx, "Loxy Duvar Kağıtları açılamadı",
                                Toast.LENGTH_SHORT).show();
                    }
                }));
        // The video wallpaper keeps its video in Loxy Duvar Kağıtları (VideoWallpaperService
        // reads it from there), so the video is chosen in that app.
        actionsCard.addView(actionRow(ctx, "Video Duvar Kağıdı",
                "Loxy Duvar Kağıtları'nda bir video seç; sessiz ve döngüde oynar",
                v -> {
                    try {
                        startActivity(new Intent().setComponent(new ComponentName(WALL_PKG,
                                "com.loxy.wallpapers.GalleryActivity")));
                    } catch (RuntimeException e) {
                        Toast.makeText(ctx, "Loxy Duvar Kağıtları açılamadı",
                                Toast.LENGTH_SHORT).show();
                    }
                }));
        actionsCard.addView(actionRow(ctx, "Galeriden Fotoğraf Seç",
                "Kendi fotoğrafını ana ekran veya kilit ekranına uygula",
                v -> {
                    Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                            .addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("image/*");
                    startActivityForResult(pick, REQ_PHOTO_WALL);
                }));
        col.addView(actionsCard);

        return scroll;
    }

    private void refreshEffectChips(Context ctx) {
        if (mEffectContainer == null) return;
        mEffectContainer.removeAllViews();
        String current = LoxyKeys.getString(ctx.getContentResolver(), LoxyKeys.WALL_EFFECT, "none");
        // Stock Material 3 segmented buttons (user decision 23 Oct: AOSP / M3 components only).
        // Material views need a Material theme: the Settings theme is not one and the page
        // crashed on open ("specify a valid TextAppearance attribute", 11 Nov).
        Context m3 = new android.view.ContextThemeWrapper(ctx,
                com.google.android.material.R.style.Theme_Material3_DynamicColors_DayNight);
        com.google.android.material.button.MaterialButtonToggleGroup group =
                new com.google.android.material.button.MaterialButtonToggleGroup(m3);
        group.setSingleSelection(true);
        group.setSelectionRequired(true);
        for (String[] ef : EFFECTS) {
            com.google.android.material.button.MaterialButton b =
                    new com.google.android.material.button.MaterialButton(m3, null,
                            com.google.android.material.R.attr.materialButtonOutlinedStyle);
            b.setId(View.generateViewId());
            b.setText(ef[1].split(" ")[0]);
            b.setTag(ef[0]);
            group.addView(b, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (ef[0].equals(current)) group.check(b.getId());
        }
        group.addOnButtonCheckedListener((g, id, checked) -> {
            if (!checked) return;
            View v = g.findViewById(id);
            if (v != null && v.getTag() instanceof String code) {
                Settings.Secure.putString(ctx.getContentResolver(), LoxyKeys.WALL_EFFECT, code);
            }
        });
        mEffectContainer.addView(group, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private boolean isDark(Context ctx) {
        return (ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    static File resolveFile(String name) {
        if (name == null || name.isEmpty()) return new File(DIR);
        String cleanName = name;
        if (cleanName.startsWith("loxy_wall_")) cleanName = cleanName.substring("loxy_wall_".length());
        if (cleanName.endsWith(".jpg")) cleanName = cleanName.substring(0, cleanName.length() - 4);

        String[] candidates = {
            DIR + "loxy_wall_" + cleanName,
            DIR + "loxy_wall_" + cleanName + ".jpg",
            DIR + cleanName,
            DIR + cleanName + ".jpg",
            "/product/media/wallpaper/" + cleanName,
            "/product/media/wallpaper/" + cleanName + ".jpg",
            DIR + name,
            DIR + name + ".jpg"
        };
        for (String c : candidates) {
            File f = new File(c);
            if (f.canRead() && f.isFile()) return f;
        }
        return new File(DIR + "loxy_wall_" + cleanName);
    }

    private void choosePair(Context ctx, String pair) {
        askTarget(ctx, which -> {
            String variant = pair + (isDark(ctx) ? "_dark" : "_light");
            File f = resolveFile(variant);
            try (InputStream in = new FileInputStream(f)) {
                int id = WallpaperManager.getInstance(ctx).setStream(in, null, true, which);
                if ((which & WallpaperManager.FLAG_SYSTEM) != 0) {
                    Settings.Secure.putInt(ctx.getContentResolver(), "loxy_wall_id", id);
                }
                rememberLock(ctx, which, id, variant);
                Settings.Secure.putString(ctx.getContentResolver(), "loxy_wall_applied", variant);
                Settings.Secure.putString(ctx.getContentResolver(), "loxy_wall_pair", pair);
                Toast.makeText(ctx, "Loxy duvar kağıdı çifti uygulandı", Toast.LENGTH_SHORT).show();
            } catch (IOException | SecurityException e) {
                Toast.makeText(ctx, e.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void chooseSingle(Context ctx, String name) {
        askTarget(ctx, which -> {
            File f = resolveFile(name);
            try (InputStream in = new FileInputStream(f)) {
                int id = WallpaperManager.getInstance(ctx).setStream(in, null, true, which);
                rememberLock(ctx, which, id, name);
                Settings.Secure.putString(ctx.getContentResolver(), "loxy_wall_pair", "");
                Toast.makeText(ctx, "Duvar kağıdı uygulandı", Toast.LENGTH_SHORT).show();
            } catch (IOException | SecurityException e) {
                Toast.makeText(ctx, e.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void chooseClassic(Context ctx, int idx) {
        askTarget(ctx, which -> {
            try {
                Bitmap b = classicBitmap(idx, ctx.getResources().getDisplayMetrics().widthPixels,
                        ctx.getResources().getDisplayMetrics().heightPixels);
                WallpaperManager.getInstance(ctx).setBitmap(b, null, true, which);
                rememberLock(ctx, which, -1, null);
                Settings.Secure.putString(ctx.getContentResolver(), "loxy_wall_pair", "");
                Toast.makeText(ctx, "Duvar kağıdı uygulandı", Toast.LENGTH_SHORT).show();
            } catch (IOException e) {
                Toast.makeText(ctx, e.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    /**
     * Which Loxy picture the lock screen shows (null: not a Loxy picture), so the glass clock's
     * depth effect uses that picture's prepared layer.
     */
    private static void rememberLock(Context ctx, int which, int id, String name) {
        if ((which & WallpaperManager.FLAG_LOCK) == 0) return;
        if (name == null || id <= 0) {
            Settings.Secure.putString(ctx.getContentResolver(), LOCK_WALL_NAME, null);
            Settings.Secure.putString(ctx.getContentResolver(), LOCK_WALL_ID, null);
            return;
        }
        Settings.Secure.putInt(ctx.getContentResolver(), LOCK_WALL_ID, id);
        Settings.Secure.putString(ctx.getContentResolver(), LOCK_WALL_NAME, name);
    }

    private interface Target {
        void apply(int which);
    }

    private void askTarget(Context ctx, Target t) {
        String[] items = {"Ana ekran ve kilit ekranı", "Sadece ana ekran", "Sadece kilit ekranı"};
        new AlertDialog.Builder(ctx)
                .setTitle("Duvar kağıdını uygula")
                .setItems(items, (d, i) -> t.apply(i == 0
                        ? WallpaperManager.FLAG_SYSTEM | WallpaperManager.FLAG_LOCK
                        : i == 1 ? WallpaperManager.FLAG_SYSTEM : WallpaperManager.FLAG_LOCK))
                .show();
    }

    private void launchLiveService(Context ctx, String cls) {
        Intent i = new Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                        new ComponentName(WALL_PKG, cls));
        try {
            startActivity(i);
        } catch (RuntimeException e) {
            Toast.makeText(ctx, "Canlı duvar kağıdı seçici açılamadı", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PHOTO_WALL && resultCode == Activity.RESULT_OK
                && data != null && data.getData() != null && getContext() != null) {
            final Uri uri = data.getData();
            final Context ctx = getContext();
            int[] size = imageSize(ctx, uri);
            android.util.DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
            int screenShort = Math.min(dm.widthPixels, dm.heightPixels);
            if (size != null && Math.min(size[0], size[1]) < screenShort * 0.6f) {
                // User, 12 Nov: "the quality drops a lot when I set a wallpaper". The picture
                // was a 323 x 619 preview saved by the Google app; nothing here shrinks it, the
                // screen just has to stretch it 3.6 times. Say so before applying.
                new android.app.AlertDialog.Builder(ctx)
                        .setTitle("Fotoğraf küçük")
                        .setMessage("Bu fotoğraf " + size[0] + " × " + size[1] + " piksel, ekran "
                                + dm.widthPixels + " × " + dm.heightPixels + ". Duvar kağıdı "
                                + "olunca büyütülür ve bulanık görünür. Daha net bir sonuç için "
                                + "fotoğrafın tam boyutunu indirip onu seç.")
                        .setPositiveButton("Yine de uygula",
                                (dialog, b) -> applyPhoto(ctx, uri))
                        .setNegativeButton("Vazgeç", null)
                        .show();
                return;
            }
            applyPhoto(ctx, uri);
        }
    }

    /** Width and height of the picture at {@code uri}, or null when it cannot be read. */
    private static int[] imageSize(Context ctx, Uri uri) {
        try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
            if (in == null) return null;
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeStream(in, null, o);
            return o.outWidth > 0 && o.outHeight > 0 ? new int[] {o.outWidth, o.outHeight} : null;
        } catch (Exception e) {
            return null;
        }
    }

    private void applyPhoto(Context ctx, Uri uri) {
        {
            askTarget(ctx, which -> {
                try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
                    if (in != null) {
                        WallpaperManager.getInstance(ctx).setStream(in, null, true, which);
                        rememberLock(ctx, which, -1, null);
                        Settings.Secure.putString(ctx.getContentResolver(), "loxy_wall_pair", "");
                        Toast.makeText(ctx, "Fotoğraf duvar kağıdı olarak uygulandı",
                                Toast.LENGTH_SHORT).show();
                    }
                } catch (Exception e) {
                    Toast.makeText(ctx, e.getMessage(), Toast.LENGTH_LONG).show();
                }
            });
        }
    }

    private static Bitmap classicBitmap(int idx, int w, int h) {
        Bitmap b = Bitmap.createBitmap(Math.max(1, w), Math.max(1, h), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint();
        p.setShader(new LinearGradient(0, 0, w * 0.4f, h, CLASSICS[idx][0], CLASSICS[idx][1],
                Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        return b;
    }

    private GridLayout grid(Context ctx) {
        GridLayout g = new GridLayout(ctx);
        g.setColumnCount(3);
        return g;
    }

    private View tile(Context ctx, String wallpaperName, int placeholderIdx, String label, View.OnClickListener l) {
        FrameLayout wrap = new FrameLayout(ctx);
        int w = (ctx.getResources().getDisplayMetrics().widthPixels - dp(32) - dp(24)) / 3;
        int h = Math.round(w * 1.95f);
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = w;
        lp.height = h;
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        wrap.setLayoutParams(lp);
        wrap.setBackground(new LoxySquircleDrawable(LoxyDesign.card(ctx), dp(18)));
        wrap.setClipToOutline(true);

        ImageView iv = new ImageView(ctx);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        wrap.addView(iv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (wallpaperName != null) {
            Bitmap cached = sThumbCache.get(wallpaperName);
            if (cached != null && !cached.isRecycled()) {
                iv.setImageBitmap(cached);
            } else {
                // Empty until the real picture is decoded.
                iv.setTag(wallpaperName);
                sExecutor.execute(() -> {
                    File f = resolveFile(wallpaperName);
                    if (f != null && f.canRead()) {
                        BitmapFactory.Options o = new BitmapFactory.Options();
                        o.inSampleSize = 2; // High-res, crisp thumbnail
                        o.inPreferredConfig = Bitmap.Config.RGB_565;
                        Bitmap b = BitmapFactory.decodeFile(f.getPath(), o);
                        if (b != null) {
                            sThumbCache.put(wallpaperName, b);
                            mMainHandler.post(() -> {
                                if (wallpaperName.equals(iv.getTag())) {
                                    iv.setImageBitmap(b);
                                }
                            });
                        }
                    }
                });
            }
        } else {
            iv.setImageBitmap(classicBitmap(placeholderIdx % CLASSICS.length, 240, 520));
        }

        if (label != null) {
            TextView tv = text(ctx, label, 11, true);
            tv.setTextColor(0xFFFFFFFF);
            tv.setPadding(dp(8), dp(4), dp(8), dp(4));
            tv.setBackground(new LoxySquircleDrawable(0x99000000, dp(10)));
            FrameLayout.LayoutParams tLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            tLp.bottomMargin = dp(8);
            wrap.addView(tv, tLp);
        }
        wrap.setOnClickListener(l);
        return wrap;
    }

    private View tile(Context ctx, Bitmap b, String label, View.OnClickListener l) {
        return tile(ctx, null, 0, label, l);
    }

    private View actionRow(Context ctx, String title, String summary, View.OnClickListener l) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(18), dp(15), dp(18), dp(15));
        TextView t = text(ctx, title, 16, true);
        row.addView(t);
        TextView s = text(ctx, summary, 13, false);
        s.setAlpha(0.68f);
        row.addView(s);
        row.setOnClickListener(l);
        return row;
    }

    private TextView sectionHeader(Context ctx, String title) {
        TextView t = text(ctx, title, 13, true);
        t.setTextColor(LoxyDesign.accent(ctx));
        t.setPadding(dp(8), dp(20), dp(8), dp(8));
        return t;
    }

    private TextView text(Context ctx, String s, int sp, boolean bold) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(LoxyDesign.textPrimary(ctx));
        if (bold) {
            t.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        }
        return t;
    }

    private int dp(int v) {
        return Math.round(v * mDensity);
    }
}
