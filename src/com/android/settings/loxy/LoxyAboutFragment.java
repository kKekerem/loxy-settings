/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.ActivityManager;
import android.app.settings.SettingsEnums;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Display;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.android.settings.R;
import com.android.settings.core.InstrumentedFragment;
import com.android.settings.core.SubSettingLauncher;
import com.android.settings.deviceinfo.aboutphone.MyDeviceInfoFragment;
import com.loxy.common.LoxySpringValue;
import com.loxy.common.LoxySprings;
import com.loxy.common.LoxySquircle;
import com.loxy.common.LoxySquircleDrawable;

import java.io.BufferedReader;
import java.io.FileReader;
import java.util.Locale;

/**
 * Settings > About phone, Loxy edition (HyperOS-style showcase): the 3D crystal
 * (tap to spin, tap a lot for the Android easter egg), the only place where
 * the "Loxy OS" version badge appears, and live hardware / system cards.
 */
public class LoxyAboutFragment extends InstrumentedFragment {
    private static final int EGG_TAPS = 7;
    private static final long EGG_WINDOW_MS = 3000;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private TextView mRamValue;
    private LoxySpringValue mSpin;
    private int mTaps;
    private long mFirstTap;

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
        int pad = dp(ctx, 16);
        col.setPadding(pad, dp(ctx, 8), pad, dp(ctx, 24));
        scroll.addView(col);

        // ---------------- header: crystal + badge (top third, view only)
        FrameLayout header = new FrameLayout(ctx);
        ImageView crystal = new ImageView(ctx);
        crystal.setImageResource(R.drawable.loxy_crystal);
        crystal.setScaleType(ImageView.ScaleType.FIT_CENTER);
        crystal.setCameraDistance(dp(ctx, 900));
        crystal.setContentDescription(getString(R.string.loxy_about_logo_desc));
        header.addView(crystal, new FrameLayout.LayoutParams(dp(ctx, 120), dp(ctx, 200),
                Gravity.CENTER));
        col.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                dp(ctx, 230)));
        mSpin = new LoxySpringValue(0f, new float[] {120f, 0.55f},
                (v, vel, done) -> crystal.setRotationY(v));
        crystal.setOnClickListener(v -> onCrystalTap(ctx));

        TextView title = text(ctx, "Loxy OS", 30, true, 0);
        title.setGravity(Gravity.CENTER);
        col.addView(title);
        String version = SystemProperties.get("ro.loxy.version", "1.0");
        String code = SystemProperties.get("ro.loxy.codename", "Genesis");
        TextView badge = text(ctx, version + " · " + code, 14, false, 0);
        badge.setGravity(Gravity.CENTER);
        badge.setAlpha(0.7f);
        col.addView(badge);

        // ---------------- live hardware cards
        col.addView(spacer(ctx, 18));
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        Display display = ctx.getDisplay();
        float hz = display != null ? display.getRefreshRate() : 60f;
        LinearLayout row1 = row(ctx);
        row1.addView(card(ctx, getString(R.string.loxy_about_cpu), cpuName(),
                Runtime.getRuntime().availableProcessors() + " " + getString(R.string.loxy_about_cores)
                        + maxFreq()), weight());
        LinearLayout ramCard = card(ctx, getString(R.string.loxy_about_ram), ramText(ctx), zramText());
        mRamValue = (TextView) ramCard.getChildAt(1);
        row1.addView(ramCard, weight());
        col.addView(row1);
        LinearLayout row2 = row(ctx);
        row2.addView(card(ctx, getString(R.string.loxy_about_storage), storageText(),
                getString(R.string.loxy_about_storage_sub)), weight());
        row2.addView(card(ctx, getString(R.string.loxy_about_display),
                dm.widthPixels + " × " + dm.heightPixels,
                Math.round(hz) + " Hz · " + dm.densityDpi + " dpi"), weight());
        col.addView(row2);
        LinearLayout row3 = row(ctx);
        row3.addView(card(ctx, getString(R.string.loxy_about_battery), batteryText(ctx),
                getString(R.string.loxy_about_battery_sub)), weight());
        row3.addView(card(ctx, getString(R.string.loxy_about_android),
                Build.VERSION.RELEASE_OR_CODENAME, getString(R.string.loxy_about_patch)
                        + " " + Build.VERSION.SECURITY_PATCH), weight());
        col.addView(row3);
        LinearLayout row4 = row(ctx);
        row4.addView(card(ctx, getString(R.string.loxy_about_kernel),
                shortKernel(), selinuxText()), weight());
        row4.addView(card(ctx, getString(R.string.loxy_about_build), Build.DISPLAY,
                Build.TYPE), weight());
        col.addView(row4);

        // ---------------- release notes + full device info
        col.addView(spacer(ctx, 10));
        LinearLayout notes = card(ctx, getString(R.string.loxy_about_notes_title),
                getString(R.string.loxy_about_notes_head), getString(R.string.loxy_about_notes_body));
        col.addView(notes);
        col.addView(spacer(ctx, 10));
        TextView all = text(ctx, getString(R.string.loxy_about_all_info), 16, true, 0);
        all.setPadding(dp(ctx, 18), dp(ctx, 16), dp(ctx, 18), dp(ctx, 16));
        all.setBackground(new LoxySquircleDrawable(surfaceColor(ctx), dp(ctx, 22)));
        all.setOnClickListener(v -> new SubSettingLauncher(ctx)
                .setDestination(MyDeviceInfoFragment.class.getName())
                .setSourceMetricsCategory(getMetricsCategory())
                .setTitleRes(R.string.about_settings)
                .launch());
        col.addView(all);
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
    }

    private void onCrystalTap(Context ctx) {
        long now = SystemClock.uptimeMillis();
        if (now - mFirstTap > EGG_WINDOW_MS) {
            mFirstTap = now;
            mTaps = 0;
        }
        mTaps++;
        // Spin one full turn around the vertical axis, interruptible (v0 kept).
        float target = (Math.round(mSpin.value() / 360f) + 1) * 360f;
        mSpin.kick(900f);
        mSpin.animateTo(target);
        if (mTaps >= EGG_TAPS) {
            mTaps = 0;
            try {
                startActivity(new Intent(Intent.ACTION_MAIN)
                        .setClassName("android", "com.android.internal.app.PlatLogoActivity")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException ignored) {
                // easter egg unavailable
            }
        }
    }

    // ------------------------------------------------------------------ data
    private static String cpuName() {
        String soc = Build.SOC_MODEL;
        if (soc != null && !soc.isEmpty() && !Build.UNKNOWN.equals(soc)) return soc;
        return Build.HARDWARE;
    }

    private static String maxFreq() {
        String khz = readLine("/sys/devices/system/cpu/cpu0/cpufreq/cpuinfo_max_freq");
        if (khz == null) return "";
        try {
            return String.format(Locale.ROOT, " · %.2f GHz", Long.parseLong(khz.trim()) / 1e6);
        } catch (NumberFormatException e) {
            return "";
        }
    }

    private static String ramText(Context ctx) {
        ActivityManager am = ctx.getSystemService(ActivityManager.class);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        double total = mi.totalMem / 1073741824.0;
        double used = (mi.totalMem - mi.availMem) / 1073741824.0;
        return String.format(Locale.ROOT, "%.1f / %.0f GB", used, Math.ceil(total));
    }

    private String zramText() {
        String bytes = readLine("/sys/block/zram0/disksize");
        try {
            long b = bytes == null ? 0 : Long.parseLong(bytes.trim());
            return b > 0 ? String.format(Locale.ROOT, "+ %.1f GB ZRAM", b / 1073741824.0)
                    : getString(R.string.loxy_about_ram_sub);
        } catch (NumberFormatException e) {
            return getString(R.string.loxy_about_ram_sub);
        }
    }

    private static String storageText() {
        StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
        double total = fs.getTotalBytes() / 1e9;
        double used = (fs.getTotalBytes() - fs.getAvailableBytes()) / 1e9;
        return String.format(Locale.ROOT, "%.0f / %.0f GB", used, total);
    }

    private String batteryText(Context ctx) {
        Intent b = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b == null) return "—";
        int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, 0);
        int scale = Math.max(1, b.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
        int health = b.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN);
        String h = health == BatteryManager.BATTERY_HEALTH_GOOD
                ? getString(R.string.loxy_about_battery_good)
                : getString(R.string.loxy_about_battery_check);
        return (level * 100 / scale) + "% · " + h;
    }

    private static String shortKernel() {
        String v = System.getProperty("os.version", "");
        int dash = v.indexOf('-', v.indexOf('.') + 1);
        return dash > 0 ? v.substring(0, dash) : v;
    }

    private String selinuxText() {
        boolean enforced = android.os.SELinux.isSELinuxEnabled()
                && android.os.SELinux.isSELinuxEnforced();
        return "SELinux " + getString(enforced ? R.string.loxy_about_enforcing
                : R.string.loxy_about_permissive);
    }

    private static String readLine(String path) {
        try (BufferedReader r = new BufferedReader(new FileReader(path))) {
            return r.readLine();
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ views
    private static int surfaceColor(Context ctx) {
        TypedValue tv = new TypedValue();
        if (ctx.getTheme().resolveAttribute(com.android.internal.R.attr.materialColorSurfaceContainerHigh,
                tv, true) && tv.type >= TypedValue.TYPE_FIRST_COLOR_INT
                && tv.type <= TypedValue.TYPE_LAST_COLOR_INT) {
            return tv.data;
        }
        return 0xFF1C1C1E;
    }

    private static LinearLayout row(Context ctx) {
        LinearLayout r = new LinearLayout(ctx);
        r.setOrientation(LinearLayout.HORIZONTAL);
        return r;
    }

    private static LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(6, 6, 6, 6);
        return lp;
    }

    private LinearLayout card(Context ctx, String label, String value, String sub) {
        LinearLayout c = new LinearLayout(ctx);
        c.setOrientation(LinearLayout.VERTICAL);
        int p = dp(ctx, 14);
        c.setPadding(p, p, p, p);
        c.setBackground(new LoxySquircleDrawable(surfaceColor(ctx), dp(ctx, 22))
                .setExponent(LoxySquircle.N_CARD));
        TextView l = text(ctx, label, 12, false, 0);
        l.setAlpha(0.65f);
        c.addView(l);
        TextView v = text(ctx, value, 18, true, 0);
        c.addView(v);
        if (sub != null && !sub.isEmpty()) {
            TextView s = text(ctx, sub, 12, false, 0);
            s.setAlpha(0.65f);
            c.addView(s);
        }
        return c;
    }

    private static TextView text(Context ctx, String s, int sp, boolean bold, int color) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) t.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        if (color != 0) t.setTextColor(color);
        return t;
    }

    private static View spacer(Context ctx, int dpv) {
        View v = new View(ctx);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(ctx, dpv)));
        return v;
    }

    private static int dp(Context ctx, int v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }
}
