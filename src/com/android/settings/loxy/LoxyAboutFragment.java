/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.ActivityManager;
import android.app.Dialog;
import android.app.settings.SettingsEnums;
import android.app.usage.StorageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.os.storage.StorageManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.text.format.Formatter;
import android.util.TypedValue;
import android.view.Display;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.android.settings.R;
import com.android.settings.core.InstrumentedFragment;
import com.android.settings.core.SubSettingLauncher;
import com.android.settings.deviceinfo.aboutphone.MyDeviceInfoFragment;
import com.android.settings.loxy.ltd.LoxyCardDrawable;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxySquircle;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Settings > About phone, Loxy edition (user decision 27 Oct): the real Loxy logo (it leans
 * with the phone), the only place where the "Loxy OS" version appears, and cards with live,
 * real device data. A value the device does not report is left out, never shown as a
 * placeholder. Colours are the system palette (extra dark: black, white and the accent).
 */
public class LoxyAboutFragment extends InstrumentedFragment {
    private static final int EGG_TAPS = 7;
    private static final long EGG_WINDOW_MS = 3000;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private TextView mRamValue;
    private LoxyLogoView mLogo;
    private int mTaps;
    private long mFirstTap;

    // A quiet easter egg on the processor card (user, 13 Nov): eight quick taps show a picture.
    // No counter, no hint, no sound; taps further apart than CPU_EGG_GAP_MS start over.
    private static final int CPU_EGG_TAPS = 8;
    private static final long CPU_EGG_GAP_MS = 700L;
    private int mCpuTaps;
    private long mCpuLastTap;
    private Dialog mCpuEgg;

    private final Runnable mLiveRam = new Runnable() {
        @Override
        public void run() {
            if (mRamValue != null && getContext() != null) {
                mRamValue.setText(ramText(getContext()));
                mHandler.postDelayed(this, 2000);
            }
        }
    };

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.DEVICEINFO;
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle saved) {
        Context ctx = inflater.getContext();
        ScrollView scroll = new ScrollView(ctx);
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        int margin = dp(ctx, LoxyDesign.PAGE_MARGIN);
        col.setPadding(margin, dp(ctx, 8), margin, dp(ctx, 28));
        scroll.addView(col);

        // ---------------- header (top third, viewing area): the logo and the version
        mLogo = new LoxyLogoView(ctx);
        mLogo.setContentDescription(getString(R.string.loxy_about_logo_desc));
        mLogo.setOnClickListener(v -> onLogoTap());
        col.addView(mLogo, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                dp(ctx, 260)));

        TextView title = text(ctx, "Loxy OS", 32, Typeface.create(Typeface.DEFAULT, 600, false),
                LoxyDesign.textPrimary(ctx));
        title.setGravity(Gravity.CENTER);
        col.addView(title);
        String version = SystemProperties.get("ro.loxy.version", "");
        String code = SystemProperties.get("ro.loxy.codename", "");
        String badge = TextUtils.isEmpty(code) ? version
                : TextUtils.isEmpty(version) ? code : version + " · " + code;
        if (!badge.isEmpty()) {
            TextView v = text(ctx, badge, 15, Typeface.DEFAULT, LoxyDesign.textSecondary(ctx));
            v.setGravity(Gravity.CENTER);
            col.addView(v);
        }
        col.addView(spacer(ctx, 22));

        // ---------------- the device
        String deviceName = Settings.Global.getString(ctx.getContentResolver(),
                Settings.Global.DEVICE_NAME);
        String model = model();
        if (!TextUtils.isEmpty(deviceName)) {
            col.addView(card(ctx, getString(R.string.loxy_about_device), deviceName,
                    TextUtils.equals(deviceName, model) ? null : model), fullWidth(ctx));
        } else if (!TextUtils.isEmpty(model)) {
            col.addView(card(ctx, getString(R.string.loxy_about_model), model, null),
                    fullWidth(ctx));
        }

        // ---------------- hardware and software, only what the device really reports
        List<View> cards = new ArrayList<>();
        String cpu = cpuName();
        if (!cpu.isEmpty()) {
            View cpuCard = card(ctx, getString(R.string.loxy_about_cpu), cpu, cpuDetail());
            // Only touches: not clickable, so no ripple, no click sound, no button announcement.
            cpuCard.setOnTouchListener(this::onCpuTouch);
            cards.add(cpuCard);
        }
        View ram = card(ctx, getString(R.string.loxy_about_ram), ramText(ctx),
                getString(R.string.loxy_about_ram_sub));
        mRamValue = (TextView) ((ViewGroup) ram).getChildAt(1);
        cards.add(ram);
        String storage = storageText(ctx);
        if (storage != null) {
            cards.add(card(ctx, getString(R.string.loxy_about_storage), storage,
                    getString(R.string.loxy_about_storage_sub)));
        }
        View display = displayCard(ctx);
        if (display != null) cards.add(display);
        View battery = batteryCard(ctx);
        if (battery != null) cards.add(battery);
        cards.add(card(ctx, getString(R.string.loxy_about_android),
                Build.VERSION.RELEASE_OR_PREVIEW_DISPLAY,
                TextUtils.isEmpty(Build.VERSION.SECURITY_PATCH) ? null
                        : getString(R.string.loxy_about_patch) + " "
                                + Build.VERSION.SECURITY_PATCH));
        String kernel = shortKernel();
        if (!kernel.isEmpty()) {
            cards.add(card(ctx, getString(R.string.loxy_about_kernel), kernel, selinuxText()));
        }
        cards.add(card(ctx, getString(R.string.loxy_about_build), Build.DISPLAY, Build.TYPE));
        addGrid(ctx, col, cards);

        // ---------------- AOSP's full device information
        col.addView(spacer(ctx, 14));
        LinearLayout all = LoxyEditorUi.row(ctx, null, getString(R.string.loxy_about_all_info),
                null, null);
        LoxyEditorUi.card(all, LoxyCardDrawable.SINGLE);
        all.setOnClickListener(v -> new SubSettingLauncher(ctx)
                .setDestination(MyDeviceInfoFragment.class.getName())
                .setSourceMetricsCategory(getMetricsCategory())
                .setTitleRes(R.string.about_settings)
                .launch());
        // The list card brings the page margin itself (the column has it too): line its
        // edges up with the cards above.
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart(-margin + dp(ctx, 5));
        lp.setMarginEnd(-margin + dp(ctx, 5));
        col.addView(all, lp);
        return scroll;
    }

    @Override
    public void onResume() {
        super.onResume();
        mHandler.post(mLiveRam);
    }

    @Override
    public void onPause() {
        super.onPause();
        mHandler.removeCallbacks(mLiveRam);
        if (mCpuEgg != null) {
            mCpuEgg.dismiss();
            mCpuEgg = null;
        }
    }

    private boolean onCpuTouch(View v, MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_UP
                && e.getEventTime() - e.getDownTime() < ViewConfiguration.getLongPressTimeout()) {
            long now = e.getEventTime();
            mCpuTaps = now - mCpuLastTap <= CPU_EGG_GAP_MS ? mCpuTaps + 1 : 1;
            mCpuLastTap = now;
            if (mCpuTaps >= CPU_EGG_TAPS) {
                mCpuTaps = 0;
                showCpuEgg();
            }
        }
        return true; // a drag still goes to the scroll view, which takes it over
    }

    private void showCpuEgg() {
        Context ctx = getContext();
        if (ctx == null || (mCpuEgg != null && mCpuEgg.isShowing())) return;
        Dialog d = new Dialog(ctx, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        ImageView img = new ImageView(ctx);
        img.setImageResource(R.drawable.loxy_about_logo);
        img.setScaleType(ImageView.ScaleType.FIT_CENTER);
        img.setBackgroundColor(Color.BLACK);
        img.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        img.setOnClickListener(x -> d.dismiss());
        img.setSoundEffectsEnabled(false);
        d.setContentView(img);
        if (d.getWindow() != null) d.getWindow().setWindowAnimations(0); // at once
        d.setOnDismissListener(x -> {
            if (mCpuEgg == d) mCpuEgg = null;
        });
        mCpuEgg = d;
        d.show();
    }

    private void onLogoTap() {
        long now = SystemClock.uptimeMillis();
        if (now - mFirstTap > EGG_WINDOW_MS) {
            mFirstTap = now;
            mTaps = 0;
        }
        mTaps++;
        if (mLogo != null) mLogo.nudge();
        if (mTaps >= EGG_TAPS) {
            mTaps = 0;
            try {
                startActivity(new Intent(Intent.ACTION_MAIN)
                        .setClassName("android", "com.android.internal.app.PlatLogoActivity")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException ignored) {
                // the Android easter egg is not on this build
            }
        }
    }

    // ------------------------------------------------------------------ data
    private static boolean known(String s) {
        return !TextUtils.isEmpty(s) && !Build.UNKNOWN.equalsIgnoreCase(s);
    }

    private static String model() {
        String model = known(Build.MODEL) ? Build.MODEL : "";
        if (known(Build.MANUFACTURER) && !model.toLowerCase(Locale.ROOT)
                .startsWith(Build.MANUFACTURER.toLowerCase(Locale.ROOT))) {
            model = Build.MANUFACTURER + " " + model;
        }
        return model.trim();
    }

    private static String cpuName() {
        String soc = known(Build.SOC_MODEL) ? Build.SOC_MODEL : "";
        if (!soc.isEmpty() && known(Build.SOC_MANUFACTURER)
                && !soc.toLowerCase(Locale.ROOT).contains(
                        Build.SOC_MANUFACTURER.toLowerCase(Locale.ROOT))) {
            soc = Build.SOC_MANUFACTURER + " " + soc;
        }
        if (soc.isEmpty() && known(Build.HARDWARE)) soc = Build.HARDWARE;
        return soc;
    }

    /** "8 çekirdek · 2,05 GHz": the highest maximum clock of all cores, when cpufreq says. */
    private String cpuDetail() {
        int cores = Runtime.getRuntime().availableProcessors();
        long maxKhz = 0;
        File[] cpus = new File("/sys/devices/system/cpu").listFiles(
                f -> f.getName().matches("cpu[0-9]+"));
        if (cpus != null) {
            for (File cpu : cpus) {
                String v = readLine(cpu.getPath() + "/cpufreq/cpuinfo_max_freq");
                try {
                    if (v != null) maxKhz = Math.max(maxKhz, Long.parseLong(v.trim()));
                } catch (NumberFormatException ignored) {
                    // not a number: this core does not report its clock
                }
            }
        }
        String detail = cores + " " + getString(R.string.loxy_about_cores);
        if (maxKhz > 0) {
            detail += String.format(Locale.getDefault(), " · %.2f GHz", maxKhz / 1e6);
        }
        return detail;
    }

    private static String ramText(Context ctx) {
        ActivityManager am = ctx.getSystemService(ActivityManager.class);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        return Formatter.formatShortFileSize(ctx, mi.totalMem - mi.availMem) + " / "
                + Formatter.formatShortFileSize(ctx, mi.totalMem);
    }

    /** Used / total of the internal storage, the total as the device is sold (64 GB, …). */
    private static String storageText(Context ctx) {
        try {
            StorageStatsManager ssm = ctx.getSystemService(StorageStatsManager.class);
            long total = ssm.getTotalBytes(StorageManager.UUID_DEFAULT);
            long free = ssm.getFreeBytes(StorageManager.UUID_DEFAULT);
            if (total <= 0) return null;
            return Formatter.formatShortFileSize(ctx, total - free) + " / "
                    + Formatter.formatShortFileSize(ctx, total);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private View displayCard(Context ctx) {
        Display display = ctx.getDisplay();
        if (display == null) return null;
        Display.Mode mode = display.getMode();
        int w = Math.min(mode.getPhysicalWidth(), mode.getPhysicalHeight());
        int h = Math.max(mode.getPhysicalWidth(), mode.getPhysicalHeight());
        float maxHz = 0;
        for (Display.Mode m : display.getSupportedModes()) {
            if (m.getPhysicalWidth() == mode.getPhysicalWidth()
                    && m.getPhysicalHeight() == mode.getPhysicalHeight()) {
                maxHz = Math.max(maxHz, m.getRefreshRate());
            }
        }
        String sub = Math.round(maxHz) + " Hz";
        float xdpi = ctx.getResources().getDisplayMetrics().xdpi;
        if (xdpi > 0) sub += " · " + Math.round(xdpi) + " " + getString(R.string.loxy_about_ppi);
        return card(ctx, getString(R.string.loxy_about_display), w + " × " + h, sub);
    }

    private View batteryCard(Context ctx) {
        Intent b = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b == null || !b.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true)) return null;
        int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        if (level < 0 || scale <= 0) return null;
        int health = b.getIntExtra(BatteryManager.EXTRA_HEALTH,
                BatteryManager.BATTERY_HEALTH_UNKNOWN);
        String sub = health == BatteryManager.BATTERY_HEALTH_GOOD
                ? getString(R.string.loxy_about_battery_good)
                : health == BatteryManager.BATTERY_HEALTH_UNKNOWN ? null
                        : getString(R.string.loxy_about_battery_check);
        return card(ctx, getString(R.string.loxy_about_battery), (level * 100 / scale) + "%",
                sub);
    }

    private static String shortKernel() {
        String v = System.getProperty("os.version", "");
        int dash = v.indexOf('-', v.indexOf('.') + 1);
        return dash > 0 ? v.substring(0, dash) : v;
    }

    private String selinuxText() {
        if (!android.os.SELinux.isSELinuxEnabled()) return null;
        return "SELinux " + getString(android.os.SELinux.isSELinuxEnforced()
                ? R.string.loxy_about_enforcing : R.string.loxy_about_permissive);
    }

    private static String readLine(String path) {
        try (BufferedReader r = new BufferedReader(new FileReader(path))) {
            return r.readLine();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ views
    /** Two cards per row; an odd last card takes the whole row. */
    private static void addGrid(Context ctx, LinearLayout col, List<View> cards) {
        for (int i = 0; i < cards.size(); i += 2) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.addView(cards.get(i), cell(ctx));
            if (i + 1 < cards.size()) row.addView(cards.get(i + 1), cell(ctx));
            col.addView(row);
        }
    }

    private static LinearLayout.LayoutParams cell(Context ctx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        int g = dp(ctx, 5);
        lp.setMargins(g, g, g, g);
        return lp;
    }

    private static LinearLayout.LayoutParams fullWidth(Context ctx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        int g = dp(ctx, 5);
        lp.setMargins(g, g, g, g);
        return lp;
    }

    private static View card(Context ctx, String label, String value, String sub) {
        LinearLayout c = new LinearLayout(ctx);
        c.setOrientation(LinearLayout.VERTICAL);
        int p = dp(ctx, LoxyDesign.CARD_PADDING);
        c.setPadding(p, dp(ctx, 14), p, dp(ctx, 14));
        c.setBackground(new CardBackground(ctx));
        c.addView(text(ctx, label, 13, Typeface.DEFAULT, LoxyDesign.textSecondary(ctx)));
        c.addView(text(ctx, value, 18, Typeface.create(Typeface.DEFAULT, 600, false),
                LoxyDesign.textPrimary(ctx)));
        if (!TextUtils.isEmpty(sub)) {
            c.addView(text(ctx, sub, 13, Typeface.DEFAULT, LoxyDesign.textSecondary(ctx)));
        }
        return c;
    }

    private static TextView text(Context ctx, CharSequence s, int sp, Typeface face, int color) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTypeface(face);
        t.setTextColor(color);
        return t;
    }

    private static View spacer(Context ctx, int dpv) {
        View v = new View(ctx);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(ctx, dpv)));
        return v;
    }

    private static int dp(Context ctx, float v) {
        return LoxyDesign.dpi(ctx, v);
    }

    /**
     * The same card as the Settings lists (LoxyCardDrawable): the palette's card colour in a
     * G2 squircle with the same faint outline, so About matches every other page.
     */
    private static final class CardBackground extends Drawable {
        private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mLine = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path mPath = new Path();
        private final float mRadius;
        private final float mStroke;

        CardBackground(Context ctx) {
            mFill.setColor(LoxyDesign.card(ctx));
            mLine.setStyle(Paint.Style.STROKE);
            mLine.setColor(LoxyDesign.theme(ctx) == LoxyDesign.THEME_LIGHT
                    ? 0x0A000000 : 0x12FFFFFF);
            mStroke = Math.max(1f, LoxyDesign.dp(ctx, 0.75f));
            mLine.setStrokeWidth(mStroke);
            mRadius = LoxyDesign.dp(ctx, LoxyDesign.RADIUS_M);
        }

        @Override
        protected void onBoundsChange(Rect b) {
            mPath.reset();
            RectF r = new RectF(b);
            r.inset(mStroke / 2f, mStroke / 2f);
            LoxySquircle.addRect(mPath, r, mRadius, LoxySquircle.N_CARD);
        }

        @Override
        public void draw(Canvas canvas) {
            canvas.drawPath(mPath, mFill);
            canvas.drawPath(mPath, mLine);
        }

        @Override
        public void getOutline(Outline outline) {
            outline.setRoundRect(getBounds(), mRadius);
        }

        @Override
        public void setAlpha(int alpha) {
            mFill.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
            mFill.setColorFilter(cf);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
