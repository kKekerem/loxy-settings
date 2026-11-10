/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.Activity;
import android.app.settings.SettingsEnums;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.hardware.face.FaceManager;
import android.hardware.fingerprint.FingerprintManager;
import android.os.Bundle;
import android.os.UserHandle;
import android.provider.Settings;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.android.internal.widget.LockPatternUtils;
import com.android.settings.R;
import com.android.settings.Utils;
import com.android.settings.biometrics.BiometricNavigationUtils;
import com.android.settings.biometrics.face.FaceStatusUtils;
import com.android.settings.biometrics.fingerprint.FingerprintSettings;
import com.android.settings.biometrics.fingerprint.FingerprintStatusUtils;
import com.android.settings.core.InstrumentedFragment;
import com.android.settings.security.ScreenLockPreferenceDetailsUtils;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyKeys;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Loxy UI > Güvenlik: how the phone unlocks and how unlocking looks.
 * <ul>
 *   <li>Screen lock (PIN / pattern / password): the AOSP chooser.</li>
 *   <li>Fingerprint: only with fingerprint hardware; the AOSP enrollment and settings.</li>
 *   <li>Face: with a face HAL the AOSP face settings; without one the Loxy 2D camera face unlock
 *       (LoxyServices trust agent), behind a clear risk warning.</li>
 *   <li>Unlock animations: exactly the options SystemUI (LoxyUnlockFx, LoxyBiometricFx) and
 *       Launcher3 (LoxyUnlockEffects) render, with a live preview using their own shaders and
 *       springs ({@link LoxyUnlockPreview}). Face animations only with a face HAL: SystemUI plays
 *       them for biometric face unlocks, not for the 2D trust agent.</li>
 * </ul>
 */
public class LoxySecurityFragment extends InstrumentedFragment {
    private static final String SERVICES = "com.loxy.services";
    private static final ComponentName FACE_AGENT = new ComponentName(SERVICES,
            "com.loxy.services.face.LoxyFaceTrustAgent");
    private static final ComponentName FACE_ENROLL = new ComponentName(SERVICES,
            "com.loxy.services.face.FaceEnrollActivity");
    private static final String FACE_DELETE = "com.loxy.services.face.action.DELETE";
    // LoxyServices FaceStore keys.
    private static final String KEY_FACE_ENABLED = "loxy_face2d_enabled";
    private static final String KEY_FACE_ENROLLED = "loxy_face2d_enrolled";
    private static final String KEY_FACE_BYPASS = "loxy_face2d_bypass";
    private static final String KEY_FACE_THRESHOLD = "loxy_face2d_threshold";
    /** Set when this page turned the system's Active Unlock requests on (so it turns them off). */
    private static final String KEY_FACE_ACTIVE_UNLOCK = "loxy_face2d_active_unlock";
    private static final int THRESHOLD_NORMAL = 68;
    private static final int THRESHOLD_STRICT = 76;
    private static final String[] FACE_MODELS = {
        "/product/etc/loxy/face_detector.tflite", "/product/etc/loxy/mobilefacenet.tflite"};
    private static final int REQ_ENROLL = 41;

    private Context mM3;
    private ContentResolver mCr;
    private int mUserId;
    private LockPatternUtils mLockUtils;
    private LoxyUnlockPreview mPreview;
    private LinearLayout mMethods;
    private LinearLayout mAnims;

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.PAGE_UNKNOWN;
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle saved) {
        Context ctx = inflater.getContext();
        mCr = ctx.getContentResolver();
        mUserId = UserHandle.myUserId();
        mLockUtils = new LockPatternUtils(ctx);
        mM3 = new ContextThemeWrapper(ctx,
                com.google.android.material.R.style.Theme_Material3_DynamicColors_DayNight);

        ScrollView scroll = new ScrollView(ctx);
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, LoxyEditorUi.dp(ctx, 8), 0, LoxyEditorUi.dp(ctx, 32));
        scroll.addView(col);

        // Viewing area: the live unlock preview (top third, no controls inside).
        mPreview = new LoxyUnlockPreview(ctx);
        int maxH = Math.round(ctx.getResources().getDisplayMetrics().heightPixels * 0.34f);
        int w = Math.round(maxH / mPreview.aspect());
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(w, maxH);
        plp.gravity = Gravity.CENTER_HORIZONTAL;
        plp.topMargin = LoxyEditorUi.dp(ctx, 8);
        col.addView(mPreview, plp);
        col.addView(LoxyEditorUi.body(ctx, "Önizleme senin duvar kağıtlarınla, kilit ekranının "
                + "kendi efektleriyle oynar. Dokununca tekrar oynar."));
        col.addView(previewModes(ctx));

        col.addView(LoxyEditorUi.header(ctx, "Kilit açma yöntemleri"));
        mMethods = new LinearLayout(ctx);
        mMethods.setOrientation(LinearLayout.VERTICAL);
        col.addView(mMethods);

        col.addView(LoxyEditorUi.header(ctx, "Kilit açma animasyonları"));
        mAnims = new LinearLayout(ctx);
        mAnims.setOrientation(LinearLayout.VERTICAL);
        col.addView(mAnims);

        LinearLayout tryRow = new LinearLayout(ctx);
        tryRow.setGravity(Gravity.CENTER);
        tryRow.setPadding(0, LoxyEditorUi.dp(ctx, LoxyDesign.GROUP_GAP), 0, 0);
        MaterialButton tryIt = new MaterialButton(mM3, null,
                com.google.android.material.R.attr.materialButtonTonalStyle);
        tryIt.setText("Ekranı kapat ve gerçekten dene");
        tryIt.setOnClickListener(v -> LoxyRealTests.screenOff(ctx));
        tryRow.addView(tryIt);
        col.addView(tryRow);
        return scroll;
    }

    @Override
    public void onResume() {
        super.onResume();
        Context ctx = getContext();
        if (ctx == null) return;
        buildMethods(ctx);
        buildAnimations(ctx);
    }

    @Override
    public void onPause() {
        super.onPause();
        mPreview.stop();
    }

    // ------------------------------------------------------------------ hardware
    private boolean hasFingerprint(Context ctx) {
        return Utils.hasFingerprintHardware(ctx);
    }

    private boolean hasFaceHal(Context ctx) {
        return Utils.hasFaceHardware(ctx);
    }

    /** The 2D face unlock exists only without a face HAL, with a front camera and its models. */
    private boolean hasCameraFace(Context ctx) {
        if (hasFaceHal(ctx)) return false;
        if (!ctx.getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_FRONT)) {
            return false;
        }
        for (String m : FACE_MODELS) if (!new File(m).canRead()) return false;
        try {
            ctx.getPackageManager().getServiceInfo(FACE_AGENT, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ preview modes
    private View previewModes(Context ctx) {
        MaterialButtonToggleGroup g = new MaterialButtonToggleGroup(mM3);
        g.setSingleSelection(true);
        g.setSelectionRequired(true);
        List<int[]> modes = new ArrayList<>();
        modes.add(new int[] {LoxyUnlockPreview.MODE_SWIPE});
        List<String> labels = new ArrayList<>();
        labels.add("Kaydırarak");
        if (hasFingerprint(ctx)) {
            modes.add(new int[] {LoxyUnlockPreview.MODE_FINGERPRINT});
            labels.add("Parmak izi");
        }
        if (hasFaceHal(ctx)) {
            modes.add(new int[] {LoxyUnlockPreview.MODE_FACE});
            labels.add("Yüz");
        }
        int first = 0;
        for (int i = 0; i < modes.size(); i++) {
            MaterialButton b = new MaterialButton(mM3, null,
                    com.google.android.material.R.attr.materialButtonOutlinedStyle);
            b.setId(View.generateViewId());
            b.setText(labels.get(i));
            b.setCheckable(true);
            final int mode = modes.get(i)[0];
            b.setTag(mode);
            g.addView(b);
            if (i == 0) first = b.getId();
        }
        g.check(first);
        g.addOnButtonCheckedListener((group, id, checked) -> {
            if (!checked) return;
            View b = group.findViewById(id);
            if (b != null && b.getTag() instanceof Integer) mPreview.play((Integer) b.getTag());
        });
        LinearLayout row = new LinearLayout(ctx);
        row.setGravity(Gravity.CENTER);
        row.addView(g);
        return row;
    }

    // ------------------------------------------------------------------ methods
    private void buildMethods(Context ctx) {
        mMethods.removeAllViews();
        List<View> rows = new ArrayList<>();

        ScreenLockPreferenceDetailsUtils lock = new ScreenLockPreferenceDetailsUtils(ctx);
        String lockSummary = lock.getSummary(mUserId);
        rows.add(row(ctx, R.drawable.ic_lock, "Ekran kilidi",
                lockSummary != null ? lockSummary : "PIN, desen ya da şifre",
                v -> lock.openChooseLockGenericFragment(getMetricsCategory())));

        if (hasFingerprint(ctx)) {
            FingerprintManager fpm = Utils.getFingerprintManagerOrNull(ctx);
            String s = fpm != null ? new FingerprintStatusUtils(ctx, fpm, mUserId).getSummary()
                    : null;
            rows.add(row(ctx, R.drawable.ic_fingerprint_header, "Parmak izi",
                    s != null ? s : "Parmak izi ekle ve yönet",
                    v -> new BiometricNavigationUtils(mUserId).launchBiometricSettings(ctx,
                            FingerprintSettings.class.getName(), new Bundle(), null)));
        }
        if (hasFaceHal(ctx)) {
            FaceManager fm = Utils.getFaceManagerOrNull(ctx);
            String s = fm != null ? new FaceStatusUtils(ctx, fm, mUserId).getSummary() : null;
            rows.add(row(ctx, R.drawable.ic_face_header, "Yüz tanıma",
                    s != null ? s : "Yüzünü ekle ve yönet",
                    v -> new BiometricNavigationUtils(mUserId).launchBiometricSettings(ctx,
                            com.android.settings.Settings.FaceSettingsInternalActivity.class
                                    .getName(), new Bundle(), null)));
        } else if (hasCameraFace(ctx)) {
            rows.addAll(cameraFaceRows(ctx));
        }
        for (int i = 0; i < rows.size(); i++) {
            View r = rows.get(i);
            LoxyEditorUi.card(r, LoxyEditorUi.position(i, rows.size()));
            mMethods.addView(r, cardParams(ctx));
        }
    }

    private List<View> cameraFaceRows(Context ctx) {
        List<View> rows = new ArrayList<>();
        int enrolled = Settings.Secure.getInt(mCr, KEY_FACE_ENROLLED, 0);
        boolean on = enrolled > 0 && Settings.Secure.getInt(mCr, KEY_FACE_ENABLED, 0) == 1;
        if (enrolled <= 0) {
            rows.add(row(ctx, R.drawable.ic_face_header, "Yüz tanıma (kamera)",
                    "Ön kamerayla yüzünü tanıyınca kilidi açar · kurulmadı",
                    v -> warnThen(ctx, () -> enroll(ctx))));
            return rows;
        }
        MaterialSwitch sw = new MaterialSwitch(mM3);
        sw.setChecked(on);
        sw.setOnCheckedChangeListener((b, checked) -> {
            if (checked == faceEnabled()) return;
            if (checked) {
                b.setChecked(false); // only after the warning is accepted
                warnThen(ctx, () -> {
                    setFaceEnabled(ctx, true);
                    buildMethods(ctx);
                });
            } else {
                setFaceEnabled(ctx, false);
                buildMethods(ctx);
            }
        });
        LinearLayout main = LoxyEditorUi.row(ctx, icon(ctx, R.drawable.ic_face_header),
                "Yüz tanıma (kamera)", on ? "Açık · fotoğrafla da açılabilir"
                        : "Kapalı · yüz kayıtlı", sw);
        main.setOnClickListener(v -> sw.toggle());
        rows.add(main);
        if (!on) {
            rows.add(row(ctx, 0, "Yüzü sil", "Kayıtlı yüz verisi silinir",
                    v -> confirmDelete(ctx)));
            return rows;
        }

        MaterialSwitch bypass = new MaterialSwitch(mM3);
        bypass.setChecked(Settings.Secure.getInt(mCr, KEY_FACE_BYPASS, 1) == 1);
        bypass.setOnCheckedChangeListener((b, checked) ->
                Settings.Secure.putInt(mCr, KEY_FACE_BYPASS, checked ? 1 : 0));
        LinearLayout bypassRow = LoxyEditorUi.row(ctx, null, "Doğrudan ana ekrana geç",
                "Kapalıysa kilit ekranı açılır, yukarı kaydırınca girersin", bypass);
        bypassRow.setOnClickListener(v -> bypass.toggle());
        rows.add(bypassRow);

        MaterialButtonToggleGroup strict = new MaterialButtonToggleGroup(mM3);
        strict.setSingleSelection(true);
        strict.setSelectionRequired(true);
        MaterialButton normal = toggle("Normal");
        MaterialButton tight = toggle("Sıkı");
        strict.addView(normal);
        strict.addView(tight);
        int t = Settings.Secure.getInt(mCr, KEY_FACE_THRESHOLD, THRESHOLD_NORMAL);
        strict.check(t >= THRESHOLD_STRICT ? tight.getId() : normal.getId());
        strict.addOnButtonCheckedListener((g, id, checked) -> {
            if (checked) {
                Settings.Secure.putInt(mCr, KEY_FACE_THRESHOLD,
                        id == tight.getId() ? THRESHOLD_STRICT : THRESHOLD_NORMAL);
            }
        });
        rows.add(LoxyEditorUi.row(ctx, null, "Eşleşme",
                "Sıkı: benzer yüzleri daha zor kabul eder, ışık kötüyse geç açar", strict));

        rows.add(row(ctx, 0, "Yüzü yeniden tanıt", "Yeni bir kayıt eskisinin yerini alır",
                v -> enroll(ctx)));
        rows.add(row(ctx, 0, "Yüzü sil", "Yüz tanıma kapanır, kayıtlı yüz verisi silinir",
                v -> confirmDelete(ctx)));
        return rows;
    }

    private boolean faceEnabled() {
        return Settings.Secure.getInt(mCr, KEY_FACE_ENABLED, 0) == 1
                && Settings.Secure.getInt(mCr, KEY_FACE_ENROLLED, 0) > 0;
    }

    /** The risk of a 2D face unlock, before it is set up or turned on. */
    private void warnThen(Context ctx, Runnable accepted) {
        new MaterialAlertDialogBuilder(mM3)
                .setTitle("Kamera ile yüz tanıma güvenli değildir")
                .setMessage("Bu telefonda derinlik ölçen bir yüz tanıma donanımı yok. Loxy yüz "
                        + "tanıması yalnızca ön kameranın düz görüntüsünü kullanır:\n\n"
                        + "• Yüzünün bir fotoğrafı ya da videosu telefonu açabilir.\n"
                        + "• Sana çok benzeyen biri (ör. ikizin) açabilir.\n"
                        + "• PIN, desen, şifre ve parmak izinden daha az güvenlidir; banka "
                        + "uygulamaları ve ödemeler için kullanılmaz.\n\n"
                        + "Telefon yeniden başlatıldığında, 8 saat boyunca kilidi açılmadığında "
                        + "ve en geç 24 saatte bir PIN, desen ya da şifre yine istenir.")
                .setNegativeButton("Vazgeç", null)
                .setPositiveButton("Riski anladım", (d, w) -> {
                    if (!mLockUtils.isSecure(mUserId)) {
                        needLock(ctx);
                        return;
                    }
                    accepted.run();
                })
                .show();
    }

    private void needLock(Context ctx) {
        new MaterialAlertDialogBuilder(mM3)
                .setTitle("Önce ekran kilidi gerekli")
                .setMessage("Yüz tanıma, yedek olarak PIN, desen ya da şifre ister.")
                .setNegativeButton("Vazgeç", null)
                .setPositiveButton("Ekran kilidi ayarla", (d, w) ->
                        new ScreenLockPreferenceDetailsUtils(ctx)
                                .openChooseLockGenericFragment(getMetricsCategory()))
                .show();
    }

    private void enroll(Context ctx) {
        try {
            startActivityForResult(new Intent().setComponent(FACE_ENROLL), REQ_ENROLL);
        } catch (RuntimeException e) {
            android.widget.Toast.makeText(ctx, "Yüz kaydı açılamadı",
                    android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        Context ctx = getContext();
        if (requestCode == REQ_ENROLL && resultCode == Activity.RESULT_OK && ctx != null) {
            // The risk was accepted before the enrollment: turn it on now.
            setFaceEnabled(ctx, true);
        }
    }

    private void confirmDelete(Context ctx) {
        new MaterialAlertDialogBuilder(mM3)
                .setTitle("Yüz silinsin mi?")
                .setMessage("Kayıtlı yüz verisi silinir ve kamera ile yüz tanıma kapanır.")
                .setNegativeButton("Vazgeç", null)
                .setPositiveButton("Sil", (d, w) -> {
                    setFaceEnabled(ctx, false);
                    ctx.sendBroadcast(new Intent(FACE_DELETE).setPackage(SERVICES));
                    Settings.Secure.putInt(mCr, KEY_FACE_ENROLLED, 0);
                    buildMethods(ctx);
                })
                .show();
    }

    /**
     * Turns the 2D face unlock on / off: the trust agent in the enabled list, its own switch and
     * the system's Active Unlock requests (wake, swipe up) that start a look on the lock screen.
     */
    private void setFaceEnabled(Context ctx, boolean on) {
        List<ComponentName> agents = mLockUtils.getEnabledTrustAgents(mUserId);
        List<ComponentName> list = agents != null ? new ArrayList<>(agents) : new ArrayList<>();
        list.remove(FACE_AGENT);
        if (on) list.add(FACE_AGENT);
        mLockUtils.setEnabledTrustAgents(list, mUserId);
        Settings.Secure.putInt(mCr, KEY_FACE_ENABLED, on ? 1 : 0);
        if (on) {
            if (Settings.Secure.getInt(mCr, Settings.Secure.ACTIVE_UNLOCK_ON_WAKE, 0) == 0
                    || Settings.Secure.getInt(mCr, Settings.Secure.ACTIVE_UNLOCK_ON_UNLOCK_INTENT,
                    0) == 0) {
                Settings.Secure.putInt(mCr, Settings.Secure.ACTIVE_UNLOCK_ON_WAKE, 1);
                Settings.Secure.putInt(mCr, Settings.Secure.ACTIVE_UNLOCK_ON_UNLOCK_INTENT, 1);
                Settings.Secure.putInt(mCr, KEY_FACE_ACTIVE_UNLOCK, 1);
            }
        } else if (Settings.Secure.getInt(mCr, KEY_FACE_ACTIVE_UNLOCK, 0) == 1) {
            Settings.Secure.putInt(mCr, Settings.Secure.ACTIVE_UNLOCK_ON_WAKE, 0);
            Settings.Secure.putInt(mCr, Settings.Secure.ACTIVE_UNLOCK_ON_UNLOCK_INTENT, 0);
            Settings.Secure.putInt(mCr, KEY_FACE_ACTIVE_UNLOCK, 0);
        }
    }

    // ------------------------------------------------------------------ animations
    private void buildAnimations(Context ctx) {
        mAnims.removeAllViews();
        List<View> rows = new ArrayList<>();
        rows.add(choice(ctx, LoxyKeys.UNLOCK_EFFECT, "Kilit ekranı açılma efekti", "none",
                R.array.loxy_unlock_effect_entries, R.array.loxy_unlock_effect_values,
                LoxyUnlockPreview.MODE_SWIPE));
        rows.add(choice(ctx, LoxyKeys.UNLOCK_ANIM, "Ana ekrana geçiş", "zoom",
                R.array.loxy_unlock_anim_entries, R.array.loxy_unlock_anim_values,
                LoxyUnlockPreview.MODE_SWIPE));
        if (hasFingerprint(ctx)) {
            rows.add(choice(ctx, LoxyKeys.FP_ANIM, "Parmak izi animasyonu", "pressure_ripple",
                    R.array.loxy_fp_anim_entries, R.array.loxy_fp_anim_values,
                    LoxyUnlockPreview.MODE_FINGERPRINT));
        }
        if (hasFaceHal(ctx)) {
            rows.add(choice(ctx, LoxyKeys.FACE_ANIM, "Yüz tanıma animasyonu", "ring_sweep",
                    R.array.loxy_face_anim_entries, R.array.loxy_face_anim_values,
                    LoxyUnlockPreview.MODE_FACE));
        }
        for (int i = 0; i < rows.size(); i++) {
            View r = rows.get(i);
            LoxyEditorUi.card(r, LoxyEditorUi.position(i, rows.size()));
            mAnims.addView(r, cardParams(ctx));
        }
    }

    private View choice(Context ctx, String key, String title, String def, int entriesRes,
            int valuesRes, int mode) {
        String[] entries = ctx.getResources().getStringArray(entriesRes);
        String[] values = ctx.getResources().getStringArray(valuesRes);
        String cur = LoxyKeys.getString(mCr, key, def);
        int idx = 0;
        for (int i = 0; i < values.length; i++) if (values[i].equals(cur)) idx = i;
        final int checked = idx;
        return row(ctx, 0, title, entries[idx], v -> new MaterialAlertDialogBuilder(mM3)
                .setTitle(title)
                .setSingleChoiceItems(entries, checked, (d, which) -> {
                    Settings.Secure.putString(mCr, key, values[which]);
                    d.dismiss();
                    buildAnimations(ctx);
                    mPreview.play(mode);
                })
                .setNegativeButton("Kapat", null)
                .show());
    }

    // ------------------------------------------------------------------ rows
    private LinearLayout row(Context ctx, int iconRes, CharSequence title, CharSequence summary,
            View.OnClickListener l) {
        LinearLayout r = LoxyEditorUi.row(ctx, iconRes != 0 ? icon(ctx, iconRes) : null, title,
                summary, null);
        r.setOnClickListener(l);
        return r;
    }

    private Drawable icon(Context ctx, int res) {
        Drawable d = ctx.getDrawable(res);
        if (d != null) {
            d = d.mutate();
            d.setTint(LoxyDesign.accent(ctx));
        }
        return d;
    }

    private MaterialButton toggle(CharSequence label) {
        MaterialButton b = new MaterialButton(mM3, null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle);
        b.setId(View.generateViewId());
        b.setText(label);
        b.setCheckable(true);
        return b;
    }

    private LinearLayout.LayoutParams cardParams(Context ctx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        int m = LoxyEditorUi.dp(ctx, LoxyDesign.PAGE_MARGIN);
        lp.setMargins(m, 0, m, LoxyEditorUi.dp(ctx, 2));
        return lp;
    }
}
