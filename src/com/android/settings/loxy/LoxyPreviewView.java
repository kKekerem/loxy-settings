/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.WallpaperColors;
import android.app.WallpaperManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.media.AudioManager;
import android.net.TrafficStats;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.util.AttributeSet;
import android.view.Display;
import android.view.DisplayCutout;
import android.view.View;

import com.android.settings.R;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyIslandControls;
import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxyMaterial;
import com.loxy.common.LoxySpringValue;
import com.loxy.common.LoxySquircle;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Live preview at the top of every Loxy UI page (LOXY_TASARIM_DILI.md §8b / §8d).
 *
 * <p>Each page draws its own scene from the real values of its keys (staged values in "Uygula"
 * mode win) and from real device data: the current time and date, the battery level, the
 * installed apps' icons and names, the current wallpaper, the music volume and the network
 * traffic. Nothing is invented: where there is no real content (a notification body, a song)
 * the scene shows neutral placeholder bars instead of made-up text. Every animated scene is
 * physics: spring step responses or constant-rate loops, never duration-based animators.
 */
public class LoxyPreviewView extends View {
    // ------------------------------------------------------------ shared caches (process)
    private static final Object LOCK = new Object();
    private static volatile List<AppIcon> sIcons;
    private static volatile Bitmap sWall;
    private static volatile Bitmap sLockWall;
    private static volatile int[] sWallColors;
    private static volatile Bitmap sBootFrame;
    private static boolean sLoading;
    private static final List<LoxyPreviewView> sWaiting = new ArrayList<>();

    private static final class AppIcon {
        Bitmap full;   // full-bleed square (adaptive layers) or legacy icon on a plate
        Bitmap mono;   // monochrome layer, may be null
        String label;
    }

    // ------------------------------------------------------------------ paint state
    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint mStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mPath = new Path();
    private final RectF mR = new RectF();
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final LoxySpringValue mAppear;
    // Not final: its own listener re-targets it (a final field is not definitely assigned
    // inside a lambda created in the constructor).
    private LoxySpringValue mTestSpring;
    private float mTest;
    private float mD;

    private String mPage = "";
    /** The lock screen itself is shown live by SystemUI next to this view (LoxyLockLivePreview). */
    private boolean mLockLive;
    private Map<String, Object> mStaged = Collections.emptyMap();

    // ------------------------------------------------------------------ settings values
    private int mThemeIdx;
    private int mBg, mCard, mOnSurface, mAccent, mSep;
    private String mShape = "squircle";
    private String mIconRecolor = "off";
    private String mFontFamily = null;
    private int mUiScale = LoxyKeys.UI_SCALE_DEFAULT;
    private String mResolution = "native";
    private String mIconTint = com.android.settings.loxy.ltd.LoxyHomepageIcons.DEFAULT_MODE;
    private int mMatShade, mMatDock, mMatFolder, mMatDrawer, mMatVolume, mMatPower, mMatNotif,
            mMatIsland;
    private int mGlassBlur = 28, mGlassTint = 45, mTranslucent = 72;
    private String mClockFace = "LOXY_GLASS";
    private boolean mClockGlass = true;
    private int mClockAlpha = 70, mClockWeight = 500, mClockColor = 0, mClockSize = 100;
    private String mClockPos = "top";
    private String mLockNotif = "list";
    private String mUnlockAnim = "zoom";
    private String mAodStyle = "lock";
    private int mLedSize = 10;
    private String mLedFrame = null;
    private String mHomeGrid = "";
    private int mIconSize = 100;
    private String mIconLabels = "show";
    private String mFolderStyle = "normal";
    private boolean mHomeSearch = true;
    private String mDockStyle = "float";
    private boolean mDrawerButton = true;
    private String mNotifCard = "pixel";
    private boolean mEdgeLight;
    private String mEdgeStyle = "line";
    private int mEdgeWidth = 4;
    private String mBatteryStyle = "icon";
    private boolean mBatteryPct = true;
    private String mSbClockPos = "left";
    private boolean mClockSeconds;
    private boolean mNetSpeed;
    private String mQsLayout = "unified";
    private String mTileShape = "squircle";
    private String mQsSliderStyle = "vertical";
    private String mQsSliderPos = "top";
    private boolean mQsConnectivity = true;
    private String mQsMedia = "large";
    private int mQsColumns = 4;
    private String mIsland = "auto";
    private String mVolumePos = "right";
    private boolean mVolumeMixer;
    private String mPowerStyle = "pills";
    private String mMotionOpen = "0", mMotionClose = "0";
    private int mMotionSpeed = 115, mMotionBounce = 50;
    private String mScreenOff = "fade";
    private int mPbaMs = 500;
    private String mPowerAnim = "crystal";
    private String mWallEffect = "rain";
    private String mSoundTheme = "kristal";
    private String mHaptic = "soft";
    private String mKbTheme = "auto";
    private String mKbAnim = "particles";
    private boolean mKbTrail;
    private String mQuality = "auto";
    private int mQualityTier = 1;

    // live data
    private int mBattery = -1;
    private boolean mCharging;
    private float mMusicVolume = 0.5f;
    private long mLastRx = -1, mLastTx = -1, mLastNetAt;
    private long mRxRate, mTxRate;
    private final long mStart = SystemClock.uptimeMillis();

    private final Runnable mTick = new Runnable() {
        @Override
        public void run() {
            sampleNetwork();
            invalidate();
            mHandler.postDelayed(this, 1000);
        }
    };

    public LoxyPreviewView(Context context) {
        this(context, null);
    }

    public LoxyPreviewView(Context context, AttributeSet attrs) {
        super(context, attrs);
        mD = getResources().getDisplayMetrics().density;
        mText.setTextAlign(Paint.Align.CENTER);
        mStroke.setStyle(Paint.Style.STROKE);
        mAppear = new LoxySpringValue(1f, LoxyDesign.SPRING, (v, vel, done) -> {
            setScaleX(v);
            setScaleY(v);
        });
        mTestSpring = new LoxySpringValue(0f, new float[] {140f, 0.9f}, (v, vel, done) -> {
            mTest = Math.max(0f, Math.min(1f, v));
            invalidate();
            if (done && v > 0.99f) mTestSpring.animateTo(0f);
        });
        mScenes = new LoxyScenes(context);
        refresh();
    }

    /** Scenes of the newer pages (icons, motion tuning, navigation, multi-window...). */
    private final LoxyScenes mScenes;
    private final LoxyIconAssets.Listener mAssetsListener = this::invalidate;
    private int mLiquid = 70;

    // ================================================================== public API
    /** The Loxy UI page this preview belongs to (changes the scene). */
    /** Item 21: the lock screen half of the lock / AOD page is the real one; this view draws AOD + LED only. */
    public void setLockLive(boolean live) {
        if (mLockLive != live) {
            mLockLive = live;
            invalidate();
        }
    }

    public void setPage(String page) {
        mPage = page != null ? page : "";
        invalidate();
    }

    /** Staged (not yet applied) values; they win over the stored ones. */
    public void setStaged(Map<String, Object> staged) {
        mStaged = staged != null ? staged : Collections.emptyMap();
    }

    /** Plays the page's test inside the preview (never on the real screen). */
    public void playTest() {
        mTestSpring.snapTo(0f);
        mTestSpring.animateTo(1f);
    }

    /** The user's island controls (LoxyIslandControlsFragment): icon, shown as switched on. */
    private java.util.List<android.util.Pair<Drawable, Boolean>> mIslandHalf =
            new java.util.ArrayList<>();
    private java.util.List<android.util.Pair<Drawable, Boolean>> mIslandFull =
            new java.util.ArrayList<>();

    /** Re-reads every key and the live data, redraws with a small spring "pop". */
    public void refresh() {
        ContentResolver cr = getContext().getContentResolver();
        mIslandHalf = LoxyIslandControlsFragment.previewIcons(getContext(), false);
        mIslandFull = LoxyIslandControlsFragment.previewIcons(getContext(), true);
        String mode = str(cr, LoxyKeys.THEME_MODE, LoxyKeys.THEME_MODE_DEFAULT);
        if ("solar".equals(mode)) {
            // Follow what the solar engine applies right now.
            mThemeIdx = LoxyDesign.theme(getContext());
        } else {
            mThemeIdx = "light".equals(mode) ? LoxyDesign.THEME_LIGHT
                    : "extra_dark".equals(mode) ? LoxyDesign.THEME_EXTRA_DARK
                    : LoxyDesign.THEME_DARK;
        }
        // The colours the real UI uses for that theme (system palette; extra dark = black,
        // white and the accent).
        mBg = LoxyDesign.bg(getContext(), mThemeIdx);
        mCard = LoxyDesign.card(getContext(), mThemeIdx);
        mOnSurface = LoxyDesign.textPrimary(getContext(), mThemeIdx);
        mSep = LoxyDesign.SEPARATOR[mThemeIdx];
        mAccent = readAccent(cr);

        JSONObject overlays = overlayJson(cr);
        String shapePkg = str(cr, LoxySecureDataStore.V_SHAPE,
                overlays.optString("android.theme.customization.adaptive_icon_shape", ""));
        mShape = "squircle";
        if (LoxyIconRenderer.cacheMask(getContext(), shapePkg)) {
            mShape = shapePkg; // 246b: the overlay's own mask
        } else {
            for (String s : new String[] {"circle", "rounded", "teardrop", "hexagon", "pebble"}) {
                if (shapePkg.endsWith("." + s)) mShape = s;
            }
        }
        String fontPkg = str(cr, LoxySecureDataStore.V_FONT,
                overlays.optString("android.theme.customization.font", "default"));
        mFontFamily = fontFamilyOf(fontPkg);
        mIconRecolor = str(cr, LoxyKeys.ICON_RECOLOR, "off");
        mUiScale = num(cr, LoxyKeys.UI_SCALE, LoxyKeys.UI_SCALE_DEFAULT);
        mResolution = str(cr, LoxyKeys.RESOLUTION, "native");
        mIconTint = str(cr, LoxyKeys.SETTINGS_ICON_TINT,
                com.android.settings.loxy.ltd.LoxyHomepageIcons.DEFAULT_MODE);

        mMatShade = material(cr, LoxyMaterial.SHADE);
        mMatDock = material(cr, LoxyMaterial.DOCK);
        mMatFolder = material(cr, LoxyMaterial.FOLDER);
        mMatDrawer = material(cr, LoxyMaterial.DRAWER);
        mMatVolume = material(cr, LoxyMaterial.VOLUME);
        mMatPower = material(cr, LoxyMaterial.POWER);
        mMatNotif = material(cr, LoxyMaterial.NOTIF_CARD);
        mMatIsland = material(cr, LoxyMaterial.ISLAND);
        mGlassBlur = num(cr, LoxyKeys.GLASS_BLUR_RADIUS, 28);
        mGlassTint = num(cr, LoxyKeys.GLASS_TINT_ALPHA, 45);
        mTranslucent = num(cr, LoxyKeys.TRANSLUCENT_ALPHA, 72);

        mClockFace = str(cr, LoxySecureDataStore.V_CLOCK_FACE,
                LoxyKeys.getString(cr, LoxyKeys.CLOCK_STYLE, "LOXY_GLASS"));
        mClockGlass = bool(cr, LoxyKeys.CLOCK_GLASS, true);
        mClockAlpha = num(cr, LoxyKeys.CLOCK_ALPHA, 70);
        mClockWeight = num(cr, LoxyKeys.CLOCK_WEIGHT, 500);
        mClockColor = num(cr, LoxyKeys.CLOCK_COLOR, 0);
        mClockSize = num(cr, LoxyKeys.CLOCK_SIZE, 100);
        mClockPos = str(cr, LoxyKeys.CLOCK_POSITION, "top");
        mLockNotif = str(cr, LoxyKeys.LOCK_NOTIF_MODE, "list");
        mUnlockAnim = str(cr, LoxyKeys.UNLOCK_ANIM, "zoom");
        mAodStyle = str(cr, LoxyKeys.AOD_STYLE, "lock");
        mLedSize = num(cr, LoxyKeys.LED_MATRIX_SIZE, 10) == 5 ? 5 : 10;
        mLedFrame = firstLedFrame(LoxyKeys.getString(cr, LoxyKeys.LED_MATRIX_FRAMES, "[]"));

        mHomeGrid = str(cr, LoxyKeys.HOME_GRID, "");
        mIconSize = num(cr, LoxyKeys.ICON_SIZE, 112);
        mIconLabels = str(cr, LoxyKeys.ICON_LABELS, "show");
        mFolderStyle = str(cr, LoxyKeys.FOLDER_STYLE, "normal");
        mHomeSearch = bool(cr, LoxyKeys.HOME_SEARCH, true);
        mDockStyle = str(cr, LoxyKeys.DOCK_STYLE, "float");
        mDrawerButton = bool(cr, LoxyKeys.DRAWER_BUTTON, true);

        mNotifCard = str(cr, LoxyKeys.NOTIF_CARD_STYLE, "pixel");
        mEdgeLight = bool(cr, LoxyKeys.EDGE_LIGHT, false);
        mEdgeStyle = str(cr, LoxyKeys.EDGE_LIGHT_STYLE, "line");
        mEdgeWidth = num(cr, LoxyKeys.EDGE_LIGHT_WIDTH, 4);

        mBatteryStyle = str(cr, LoxyKeys.SB_BATTERY_STYLE, "icon");
        mBatteryPct = bool(cr, LoxyKeys.SB_BATTERY_PERCENT, true);
        mSbClockPos = str(cr, LoxyKeys.SB_CLOCK_POSITION, "left");
        mClockSeconds = bool(cr, "clock_seconds", false);
        mNetSpeed = bool(cr, LoxyKeys.SB_NET_SPEED, false);
        mQsLayout = str(cr, LoxyKeys.QS_LAYOUT, "unified");
        mTileShape = str(cr, LoxyKeys.QS_TILE_SHAPE, "squircle");
        mQsSliderStyle = str(cr, LoxyKeys.QS_SLIDER_STYLE, "vertical");
        mQsSliderPos = str(cr, LoxyKeys.QS_SLIDER_POSITION, "top");
        mQsConnectivity = bool(cr, LoxyKeys.QS_CONNECTIVITY, true);
        mQsMedia = str(cr, LoxyKeys.QS_MEDIA_SIZE, "large");
        mQsColumns = Math.max(2, Math.min(6, num(cr, LoxyKeys.QS_COLUMNS, 4)));
        mIsland = str(cr, LoxyKeys.ISLAND_MODE, "auto");
        mVolumePos = str(cr, LoxyKeys.VOLUME_POSITION, "right");
        mVolumeMixer = bool(cr, LoxyKeys.VOLUME_MIXER, false);
        mPowerStyle = str(cr, LoxyKeys.POWER_MENU_STYLE, "pills");

        mMotionOpen = str(cr, LoxyKeys.MOTION_APP_OPEN, "0");
        mMotionClose = str(cr, LoxyKeys.MOTION_APP_CLOSE, "0");
        mMotionSpeed = num(cr, LoxyKeys.MOTION_SPEED, com.loxy.common.LoxySprings.MOTION_SPEED_DEFAULT);
        mMotionBounce = num(cr, LoxyKeys.MOTION_BOUNCE, 50);
        mScreenOff = str(cr, LoxyKeys.SCREEN_OFF_ANIM, "fade");
        mPbaMs = num(cr, LoxyKeys.PBA_MS, 500);
        mPowerAnim = str(cr, "loxy_power_anim", "crystal");
        mWallEffect = str(cr, LoxyKeys.WALL_EFFECT, "rain");
        mSoundTheme = str(cr, LoxyKeys.SOUND_THEME, "kristal");
        mHaptic = str(cr, LoxyKeys.HAPTIC_PROFILE, "soft");
        mKbTheme = str(cr, LoxyKeys.KB_THEME, "auto");
        mKbAnim = str(cr, LoxyKeys.KB_ANIM, "particles");
        mKbTrail = bool(cr, LoxyKeys.KB_TRAIL, false);
        mQuality = str(cr, LoxyKeys.QUALITY_MODE, "auto");
        mQualityTier = LoxyKeys.getInt(cr, LoxyKeys.QUALITY_TIER, 1);

        mLiquid = num(cr, LoxyKeys.GLASS_LIQUID, 70);
        if (mScenes != null && LoxyScenes.handles(mPage)) {
            mScenes.refresh(mStaged, mAccent, mCard, mOnSurface, mThemeIdx);
            LoxyIconAssets.ensure(getContext(), mAssetsListener);
        }

        readLiveData();
        ensureAssets();
        mAppear.snapTo(0.97f);
        mAppear.animateTo(1f);
        invalidate();
    }

    // ================================================================== lifecycle
    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        mHandler.post(mTick);
    }

    @Override
    protected void onDetachedFromWindow() {
        mHandler.removeCallbacks(mTick);
        synchronized (LOCK) {
            sWaiting.remove(this);
        }
        LoxyIconAssets.remove(mAssetsListener);
        super.onDetachedFromWindow();
    }

    /** Pages whose scene moves all the time (otherwise the 1 s tick is enough). */
    private boolean animatedPage() {
        switch (mPage) {
            case "loxy_page_motion":
            case "loxy_cat_motion":
            case "loxy_page_wallpaper":
            case "loxy_page_keyboard":
            case "loxy_cat_sound":
            case "loxy_page_sound":
                return true;
            case "loxy_page_notifications":
            case "loxy_cat_panels":
                return mEdgeLight;
            default:
                return false;
        }
    }

    // ================================================================== drawing
    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (LoxyScenes.handles(mPage)) {
            mScenes.draw(mPage, c, w, h);
            if (mScenes.animating(mPage)) postInvalidateOnAnimation();
            return;
        }
        switch (mPage) {
            case "loxy_page_appearance":
                drawSettingsPhone(c, w / 2f, h);
                break;
            case "loxy_page_log":
                drawNotifPhone(c, w * 0.30f, h);
                drawSettingsPhone(c, w * 0.70f, h);
                break;
            case "loxy_cat_look":
                drawSettingsPhone(c, w * 0.30f, h);
                drawHomePhone(c, w * 0.70f, h, false);
                break;
            case "loxy_page_display":
                drawDisplay(c, w, h);
                break;
            case "loxy_page_materials":
                drawMaterials(c, w, h);
                break;
            case "loxy_page_lockscreen":
                drawLockPhone(c, w * 0.30f, h, true);
                drawAodPhone(c, w * 0.70f, h);
                break;
            case "loxy_page_aod":
                if (mLockLive) {
                    drawAodPhone(c, w * 0.28f, h);
                    drawLedPanel(c, w * 0.76f, h);
                } else {
                    drawAodPhone(c, w * 0.30f, h);
                    drawLedPanel(c, w * 0.70f, h);
                }
                break;
            case "loxy_page_home":
                drawHomePhone(c, w * 0.30f, h, true);
                drawDrawerPhone(c, w * 0.70f, h);
                break;
            case "loxy_page_icons":
                drawIconShowcase(c, w, h);
                break;
            case "loxy_page_notifications":
            case "loxy_cat_panels":
                drawNotifPhone(c, w * 0.30f, h);
                drawIslandPhone(c, w * 0.70f, h);
                break;
            case "loxy_page_statusbar":
                drawStatusbarPage(c, w, h);
                break;
            case "loxy_page_island":
                drawIslandStages(c, w, h);
                break;
            case "loxy_page_volume_power":
            case "loxy_cat_system":
                drawVolumePhone(c, w * 0.30f, h);
                drawPowerPhone(c, w * 0.70f, h);
                break;
            case "loxy_page_motion":
            case "loxy_cat_motion":
                drawMotionPhone(c, w * 0.30f, h);
                drawBootPhone(c, w * 0.70f, h);
                break;
            case "loxy_page_boot":
                drawBootPhone(c, w * 0.30f, h);
                drawBootTimeline(c, w * 0.70f, h);
                break;
            case "loxy_page_wallpaper":
                drawWeatherPhone(c, w * 0.30f, h, true);
                drawWeatherPhone(c, w * 0.70f, h, false);
                break;
            case "loxy_page_sound":
            case "loxy_cat_sound":
                drawSound(c, w, h);
                break;
            case "loxy_page_keyboard":
                drawKeyboard(c, w, h);
                break;
            case "loxy_page_performance":
                drawPerformance(c, w, h);
                break;
            case "loxy_cat_screens":
                drawLockPhone(c, w * 0.30f, h, false);
                drawHomePhone(c, w * 0.70f, h, false);
                break;
            default: // loxy_ui_main
                drawLockPhone(c, w * 0.17f, h, false);
                drawHomePhone(c, w * 0.50f, h, false);
                drawSettingsPhone(c, w * 0.83f, h);
        }
        if (animatedPage() || mTest > 0.001f) postInvalidateOnAnimation();
    }

    // ------------------------------------------------------------------ phone frame
    /** Draws a phone body centred at {@code cx}; returns its screen rect (not clipped). */
    private RectF phone(Canvas c, float cx, float h) {
        float ph = h - 12 * mD;
        float pw = ph * 0.47f;
        RectF body = new RectF(cx - pw / 2f, 6 * mD, cx + pw / 2f, 6 * mD + ph);
        mPaint.setShader(null);
        mPaint.setColor(LoxyDesign.TEXT_PRIMARY[LoxyDesign.THEME_LIGHT]);
        squircle(c, body, pw * 0.16f, mPaint);
        mStroke.setStrokeWidth(mD);
        mStroke.setShader(null);
        mStroke.setColor(LoxyDesign.SEPARATOR[LoxyDesign.theme(getContext())]);
        mPath.reset();
        LoxySquircle.addRect(mPath, body, pw * 0.16f, LoxySquircle.N_ICON);
        c.drawPath(mPath, mStroke);
        RectF screen = new RectF(body);
        screen.inset(3 * mD, 3 * mD);
        return screen;
    }

    private int clip(Canvas c, RectF screen) {
        int save = c.save();
        mPath.reset();
        LoxySquircle.addRect(mPath, screen, screen.width() * 0.14f, LoxySquircle.N_ICON);
        c.clipPath(mPath);
        return save;
    }

    private void wallpaper(Canvas c, RectF screen, boolean lock) {
        Bitmap b = lock && sLockWall != null ? sLockWall : sWall;
        if (b != null) {
            drawCover(c, b, screen, 255);
            return;
        }
        int[] wc = sWallColors;
        int c1 = wc != null ? wc[0] : LoxyDesign.tint(mBg, mAccent, 0.55f);
        int c2 = wc != null ? wc[1] : LoxyDesign.tint(mBg, mAccent, 0.15f);
        mPaint.setShader(new LinearGradient(screen.left, screen.top, screen.right, screen.bottom,
                c1, c2, Shader.TileMode.CLAMP));
        c.drawRect(screen, mPaint);
        mPaint.setShader(null);
    }

    private void drawCover(Canvas c, Bitmap b, RectF dst, int alpha) {
        float scale = Math.max(dst.width() / b.getWidth(), dst.height() / b.getHeight());
        float bw = b.getWidth() * scale, bh = b.getHeight() * scale;
        RectF r = new RectF(dst.centerX() - bw / 2f, dst.centerY() - bh / 2f,
                dst.centerX() + bw / 2f, dst.centerY() + bh / 2f);
        mPaint.setAlpha(alpha);
        c.drawBitmap(b, null, r, mPaint);
        mPaint.setAlpha(255);
    }

    /** Blurred wallpaper region (glass): a strongly down-sampled copy drawn back up. */
    private void glass(Canvas c, RectF screen, RectF area, float radius, int material,
            boolean lock) {
        Path p = new Path();
        LoxySquircle.addRect(p, area, radius, LoxySquircle.N_CARD);
        int save = c.save();
        c.clipPath(p);
        switch (material) {
            case LoxyMaterial.GLASS: {
                // "Cam yoğunluğu" (loxy_glass_liquid, default 70) scales blur and tint together.
                float liquid = Math.max(0f, Math.min(100f, mLiquid)) / 70f;
                Bitmap b = lock && sLockWall != null ? sLockWall : sWall;
                if (b != null) {
                    Bitmap blur = blurred(b, Math.max(2, Math.round(mGlassBlur * liquid)));
                    drawCover(c, blur, screen, 255);
                }
                mPaint.setColor(LoxyDesign.withAlpha(mCard,
                        Math.min(0.95f, (0.25f + 0.6f * mGlassTint / 100f) * liquid)));
                c.drawRect(area, mPaint);
                mStroke.setShader(null);
                mStroke.setStrokeWidth(Math.max(1f, mD * 0.6f));
                mStroke.setColor(LoxyDesign.withAlpha(Color.WHITE, 0.45f));
                c.drawPath(p, mStroke);
                break;
            }
            case LoxyMaterial.TRANSLUCENT:
                mPaint.setColor(LoxyDesign.withAlpha(mCard, mTranslucent / 100f));
                c.drawRect(area, mPaint);
                break;
            case LoxyMaterial.TRANSPARENT:
                mStroke.setShader(null);
                mStroke.setStrokeWidth(Math.max(1f, mD * 0.6f));
                mStroke.setColor(LoxyDesign.withAlpha(Color.WHITE, 0.25f));
                c.drawPath(p, mStroke);
                break;
            default:
                mPaint.setColor(mCard);
                c.drawRect(area, mPaint);
        }
        c.restoreToCount(save);
    }

    private static Bitmap sBlurSrc;
    private static Bitmap sBlur;
    private static int sBlurRadius;

    private static Bitmap blurred(Bitmap src, int radiusDp) {
        if (sBlur != null && sBlurSrc == src && sBlurRadius == radiusDp) return sBlur;
        int f = Math.max(4, Math.min(40, radiusDp / 2));
        int w = Math.max(2, src.getWidth() / f), h = Math.max(2, src.getHeight() / f);
        Bitmap small = Bitmap.createScaledBitmap(src, w, h, true);
        Bitmap smaller = Bitmap.createScaledBitmap(small, Math.max(2, w / 2), Math.max(2, h / 2),
                true);
        sBlur = Bitmap.createScaledBitmap(smaller, w * 2, h * 2, true);
        sBlurSrc = src;
        sBlurRadius = radiusDp;
        return sBlur;
    }

    // ------------------------------------------------------------------ status bar
    private void statusBar(Canvas c, RectF s, int color) {
        float y = s.top + s.height() * 0.045f;
        float fs = s.height() * 0.032f;
        mText.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        mText.setTextSize(fs);
        mText.setColor(color);
        String t = time(mClockSeconds);
        float pad = s.width() * 0.09f;
        float tx;
        Paint.Align align;
        switch (mSbClockPos) {
            case "center": tx = s.centerX(); align = Paint.Align.CENTER; break;
            case "right": tx = s.right - pad - s.width() * 0.22f; align = Paint.Align.RIGHT; break;
            default: tx = s.left + pad; align = Paint.Align.LEFT;
        }
        mText.setTextAlign(align);
        c.drawText(t, tx, y + fs * 0.35f, mText);
        mText.setTextAlign(Paint.Align.CENTER);
        battery(c, s.right - pad, y, fs, color, Paint.Align.RIGHT);
    }

    /** Battery in the selected style, real level; anchored at its right edge. */
    private float battery(Canvas c, float right, float cy, float fs, int color, Paint.Align a) {
        int level = Math.max(0, mBattery);
        float h = fs * 0.75f;
        float w = h * 1.9f;
        float x = right - w;
        String pct = level + "%";
        mText.setTextSize(fs * 0.85f);
        mText.setColor(color);
        mText.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        switch (mBatteryStyle) {
            case "text": {
                mText.setTextAlign(Paint.Align.RIGHT);
                c.drawText(pct, right, cy + fs * 0.3f, mText);
                mText.setTextAlign(Paint.Align.CENTER);
                return mText.measureText(pct);
            }
            case "circle": {
                float r = h * 0.62f;
                float ccx = right - r;
                mStroke.setShader(null);
                mStroke.setStrokeWidth(r * 0.32f);
                mStroke.setColor(LoxyDesign.withAlpha(color, 0.3f));
                c.drawCircle(ccx, cy, r, mStroke);
                mStroke.setColor(color);
                mR.set(ccx - r, cy - r, ccx + r, cy + r);
                c.drawArc(mR, -90, 360f * level / 100f, false, mStroke);
                x = ccx - r;
                break;
            }
            case "bar": {
                mPaint.setColor(LoxyDesign.withAlpha(color, 0.3f));
                mR.set(right - w * 1.3f, cy - h * 0.18f, right, cy + h * 0.18f);
                c.drawRoundRect(mR, h, h, mPaint);
                mPaint.setColor(color);
                mR.right = mR.left + mR.width() * level / 100f;
                c.drawRoundRect(mR, h, h, mPaint);
                x = right - w * 1.3f;
                break;
            }
            case "dots": {
                float dr = h * 0.14f;
                for (int i = 0; i < 5; i++) {
                    mPaint.setColor(i < Math.round(level / 20f) ? color
                            : LoxyDesign.withAlpha(color, 0.25f));
                    c.drawCircle(right - dr - i * dr * 3f, cy, dr, mPaint);
                }
                x = right - 15 * dr;
                break;
            }
            case "pill": {
                float pw = mText.measureText(pct) + h * 1.2f;
                mPaint.setColor(mCharging ? mAccent : color);
                mR.set(right - pw, cy - h * 0.62f, right, cy + h * 0.62f);
                c.drawRoundRect(mR, h, h, mPaint);
                mText.setColor(mCharging ? Color.WHITE : (luminance(color) > 0.5f
                        ? LoxyDesign.TEXT_PRIMARY[LoxyDesign.THEME_LIGHT] : Color.WHITE));
                c.drawText(pct, mR.centerX(), cy + fs * 0.3f, mText);
                return pw;
            }
            default: { // AOSP icon
                mStroke.setShader(null);
                mStroke.setStrokeWidth(Math.max(1f, h * 0.12f));
                mStroke.setColor(LoxyDesign.withAlpha(color, 0.6f));
                mR.set(x, cy - h / 2f, right - h * 0.12f, cy + h / 2f);
                c.drawRoundRect(mR, h * 0.25f, h * 0.25f, mStroke);
                mPaint.setColor(color);
                c.drawRect(right - h * 0.12f, cy - h * 0.2f, right, cy + h * 0.2f, mPaint);
                RectF fill = new RectF(mR);
                fill.inset(h * 0.18f, h * 0.18f);
                fill.right = fill.left + fill.width() * level / 100f;
                c.drawRoundRect(fill, h * 0.12f, h * 0.12f, mPaint);
            }
        }
        if (mBatteryPct) {
            mText.setTextAlign(Paint.Align.RIGHT);
            c.drawText(pct, x - fs * 0.3f, cy + fs * 0.3f, mText);
            mText.setTextAlign(Paint.Align.CENTER);
            return right - x + mText.measureText(pct) + fs * 0.3f;
        }
        return right - x;
    }

    // ------------------------------------------------------------------ scenes
    /** One UI Settings screen in the previewed theme / accent / icon tint. */
    private void drawSettingsPhone(Canvas c, float cx, float h) {
        RectF s = phone(c, cx, h);
        int save = clip(c, s);
        mPaint.setColor(mBg);
        c.drawRect(s, mPaint);
        statusBar(c, s, mOnSurface);
        // Large title area (One UI viewing area): title bar + accent.
        float scale = mUiScale / (float) LoxyKeys.UI_SCALE_DEFAULT;
        float y = s.top + s.height() * 0.17f;
        mPaint.setColor(mOnSurface);
        bar(c, s.left + s.width() * 0.10f, y, s.width() * 0.46f * scale, s.height() * 0.028f);
        y += s.height() * 0.11f;
        // Search pill.
        mPaint.setColor(mCard);
        mR.set(s.left + s.width() * 0.06f, y, s.right - s.width() * 0.06f,
                y + s.height() * 0.055f);
        squircle(c, mR, mR.height() / 2f, mPaint);
        y += s.height() * 0.085f;
        // Two grouped cards with rows.
        int[] rows = {3, 3};
        int idx = 0;
        for (int g = 0; g < rows.length; g++) {
            float rowH = s.height() * 0.07f * scale;
            RectF card = new RectF(s.left + s.width() * 0.05f, y, s.right - s.width() * 0.05f,
                    y + rowH * rows[g]);
            mPaint.setColor(mCard);
            squircle(c, card, s.width() * 0.09f, mPaint);
            for (int r = 0; r < rows[g]; r++) {
                float ry = card.top + rowH * (r + 0.5f);
                mPaint.setColor(iconTint(idx++));
                c.drawCircle(card.left + card.width() * 0.13f, ry, rowH * 0.2f, mPaint);
                mPaint.setColor(LoxyDesign.withAlpha(mOnSurface, 0.85f));
                bar(c, card.left + card.width() * 0.26f, ry - rowH * 0.08f,
                        card.width() * (0.38f + 0.12f * ((idx * 7) % 3)), rowH * 0.13f);
                mPaint.setColor(LoxyDesign.withAlpha(mOnSurface,
                        LoxyDesign.TEXT_SECONDARY_ALPHA[mThemeIdx]));
                bar(c, card.left + card.width() * 0.26f, ry + rowH * 0.14f,
                        card.width() * 0.3f, rowH * 0.09f);
                if (r < rows[g] - 1) {
                    mPaint.setColor(mSep);
                    c.drawRect(card.left + card.width() * 0.26f, card.top + rowH * (r + 1)
                            - mD * 0.3f, card.right - card.width() * 0.06f,
                            card.top + rowH * (r + 1) + mD * 0.3f, mPaint);
                }
            }
            y = card.bottom + s.height() * 0.035f;
        }
        // Accent sample: a filled pill button at the bottom.
        mPaint.setColor(mAccent);
        mR.set(s.left + s.width() * 0.2f, s.bottom - s.height() * 0.1f,
                s.right - s.width() * 0.2f, s.bottom - s.height() * 0.05f);
        squircle(c, mR, mR.height() / 2f, mPaint);
        c.restoreToCount(save);
    }

    /** The first homepage entries, so "Kategori tonu" shows their real category colours. */
    private static final String[] HOME_KEYS = {"top_level_network",
            "top_level_connected_devices", "top_level_apps", "top_level_notifications",
            "top_level_battery", "top_level_display"};

    private int iconTint(int i) {
        switch (mIconTint) {
            case "gray":
                return LoxyDesign.textSecondary(getContext(), mThemeIdx);
            case "mono":
                return LoxyDesign.textPrimary(getContext(), mThemeIdx);
            case "accent":
            case "aosp": // the stock icons: accent glyph (their plate is not drawn here)
                return mAccent;
            default: // "category"
                return com.android.settings.loxy.ltd.LoxyHomepageIcons.categoryColor(
                        HOME_KEYS[i % HOME_KEYS.length]);
        }
    }

    /** Home screen: wallpaper, status bar, real app icons in the grid, folder, dock, search. */
    private void drawHomePhone(Canvas c, float cx, float h, boolean details) {
        RectF s = phone(c, cx, h);
        int save = clip(c, s);
        wallpaper(c, s, false);
        statusBar(c, s, Color.WHITE);
        int cols = 4, rows = 5;
        if (mHomeGrid != null && mHomeGrid.contains("x")) {
            try {
                String[] p = mHomeGrid.split("x");
                cols = Integer.parseInt(p[0].trim());
                rows = Integer.parseInt(p[1].trim());
            } catch (NumberFormatException ignored) {
                // keep 4 x 5
            }
        }
        float gridTop = s.top + s.height() * 0.09f;
        float dockH = s.height() * 0.12f;
        float searchH = mHomeSearch ? s.height() * 0.06f : 0f;
        float gridBottom = s.bottom - dockH - searchH - s.height() * 0.05f;
        float cellW = s.width() * 0.9f / cols;
        float cellH = (gridBottom - gridTop) / rows;
        float icon = Math.min(cellW, cellH) * 0.62f * (mIconSize / 100f);
        List<AppIcon> icons = sIcons;
        int n = 0;
        int cells = cols * rows;
        int filled = Math.min(cells - cols, icons != null ? icons.size() : 0);
        for (int i = 0; i < cells && n < filled; i++) {
            int col = i % cols, row = i / cols;
            if (row < rows - 2 && row > 0) continue; // a clear middle row band
            float x = s.left + s.width() * 0.05f + cellW * (col + 0.5f);
            float y = gridTop + cellH * (row + 0.42f);
            mR.set(x - icon / 2f, y - icon / 2f, x + icon / 2f, y + icon / 2f);
            if (i == 0 && details) {
                drawFolder(c, s, new RectF(mR), cellW, cellH, icons, n);
                n += 4;
                continue;
            }
            drawIcon(c, new RectF(mR), icons.get(n % icons.size()));
            if (!"hide".equals(mIconLabels)) {
                mText.setTypeface(typeface(400));
                mText.setTextSize(Math.max(5f * mD, cellW * 0.13f));
                mText.setColor(Color.WHITE);
                String label = ellipsize(icons.get(n % icons.size()).label, cellW * 0.92f);
                c.drawText(label, x, mR.bottom + mText.getTextSize() * 1.15f, mText);
            }
            n++;
        }
        // Search bar above the dock.
        if (mHomeSearch) {
            RectF sb = new RectF(s.left + s.width() * 0.08f, s.bottom - dockH - searchH
                    - s.height() * 0.015f, s.right - s.width() * 0.08f,
                    s.bottom - dockH - s.height() * 0.015f);
            glass(c, s, sb, sb.height() / 2f, LoxyMaterial.GLASS, false);
        }
        // Dock.
        RectF dock;
        switch (mDockStyle) {
            case "edge":
                dock = new RectF(s.left, s.bottom - dockH, s.right, s.bottom);
                glass(c, s, dock, 0, mMatDock, false);
                break;
            case "none":
                dock = new RectF(s.left + s.width() * 0.05f, s.bottom - dockH,
                        s.right - s.width() * 0.05f, s.bottom - s.height() * 0.015f);
                break;
            default:
                dock = new RectF(s.left + s.width() * 0.05f, s.bottom - dockH,
                        s.right - s.width() * 0.05f, s.bottom - s.height() * 0.02f);
                glass(c, s, dock, dock.height() * 0.45f, mMatDock, false);
        }
        int dockIcons = mDrawerButton ? 4 : 4;
        float di = Math.min(dock.height() * 0.62f, dock.width() / 5.2f) * (mIconSize / 100f);
        for (int i = 0; i < dockIcons; i++) {
            float x = dock.left + dock.width() * (i + 0.5f) / dockIcons;
            mR.set(x - di / 2f, dock.centerY() - di / 2f, x + di / 2f, dock.centerY() + di / 2f);
            if (mDrawerButton && i == dockIcons - 1) {
                drawerGlyph(c, new RectF(mR));
            } else if (icons != null && !icons.isEmpty()) {
                drawIcon(c, new RectF(mR), icons.get((cells + i) % icons.size()));
            }
        }
        c.restoreToCount(save);
    }

    private void drawFolder(Canvas c, RectF s, RectF icon, float cellW, float cellH,
            List<AppIcon> icons, int from) {
        RectF f = new RectF(icon);
        int inner = 2;
        if ("large2".equals(mFolderStyle) || "large3".equals(mFolderStyle)) {
            f.right = f.left + cellW * 2f - (cellW - icon.width());
            f.bottom = f.top + cellH * 2f - (cellH - icon.height());
            inner = "large3".equals(mFolderStyle) ? 3 : 2;
        }
        glass(c, s, f, f.width() * 0.26f, mMatFolder, false);
        float pad = f.width() * 0.14f;
        float cell = (f.width() - 2 * pad) / inner;
        for (int i = 0; i < inner * inner; i++) {
            float x = f.left + pad + cell * (i % inner + 0.5f);
            float y = f.top + pad + cell * (i / inner + 0.5f);
            RectF r = new RectF(x - cell * 0.38f, y - cell * 0.38f, x + cell * 0.38f,
                    y + cell * 0.38f);
            if (icons != null && !icons.isEmpty()) drawIcon(c, r, icons.get((from + i) % icons.size()));
        }
    }

    private void drawerGlyph(Canvas c, RectF r) {
        mPaint.setColor(LoxyDesign.withAlpha(Color.WHITE, 0.9f));
        float d = r.width() * 0.09f;
        for (int i = 0; i < 9; i++) {
            c.drawCircle(r.left + r.width() * (0.25f + 0.25f * (i % 3)),
                    r.top + r.height() * (0.25f + 0.25f * (i / 3)), d, mPaint);
        }
    }

    /** App drawer in its layout (vertical / paged / alphabetical) with the drawer material. */
    private void drawDrawerPhone(Canvas c, float cx, float h) {
        RectF s = phone(c, cx, h);
        int save = clip(c, s);
        wallpaper(c, s, false);
        RectF panel = new RectF(s.left, s.top + s.height() * 0.07f, s.right, s.bottom);
        glass(c, s, panel, s.width() * 0.12f, mMatDrawer, false);
        statusBar(c, s, Color.WHITE);
        // search pill
        RectF sb = new RectF(s.left + s.width() * 0.08f, panel.top + s.height() * 0.04f,
                s.right - s.width() * 0.08f, panel.top + s.height() * 0.09f);
        mPaint.setColor(LoxyDesign.withAlpha(Color.WHITE, 0.22f));
        squircle(c, sb, sb.height() / 2f, mPaint);
        List<AppIcon> icons = sIcons;
        if (icons == null || icons.isEmpty()) {
            c.restoreToCount(save);
            return;
        }
        String layout = str(getContext().getContentResolver(), LoxyKeys.DRAWER_LAYOUT,
                "vertical");
        float top = sb.bottom + s.height() * 0.04f;
        float cellW = s.width() * 0.9f / 4f;
        float icon = cellW * 0.6f;
        float rowH = cellW * 1.25f;
        int n = 0;
        char lastLetter = 0;
        for (int row = 0; row < 7 && n < icons.size(); row++) {
            float y = top + rowH * row;
            if ("alpha".equals(layout)) {
                char letter = Character.toUpperCase(icons.get(n).label.isEmpty() ? '#'
                        : icons.get(n).label.charAt(0));
                if (letter != lastLetter) {
                    mText.setTypeface(typeface(700));
                    mText.setTextSize(cellW * 0.22f);
                    mText.setColor(mAccent);
                    mText.setTextAlign(Paint.Align.LEFT);
                    c.drawText(String.valueOf(letter), s.left + s.width() * 0.06f,
                            y + cellW * 0.18f, mText);
                    mText.setTextAlign(Paint.Align.CENTER);
                    lastLetter = letter;
                    top += cellW * 0.3f;
                    y += cellW * 0.3f;
                }
            }
            for (int col = 0; col < 4 && n < icons.size(); col++, n++) {
                if ("alpha".equals(layout) && col > 0 && n < icons.size()
                        && !icons.get(n).label.isEmpty() && Character.toUpperCase(
                        icons.get(n).label.charAt(0)) != lastLetter) {
                    break;
                }
                float x = s.left + s.width() * 0.05f + cellW * (col + 0.5f);
                RectF r = new RectF(x - icon / 2f, y, x + icon / 2f, y + icon);
                drawIcon(c, r, icons.get(n));
                if (!"hide".equals(mIconLabels)) {
                    mText.setTypeface(typeface(400));
                    mText.setTextSize(cellW * 0.13f);
                    mText.setColor(Color.WHITE);
                    c.drawText(ellipsize(icons.get(n).label, cellW * 0.95f), x,
                            r.bottom + mText.getTextSize() * 1.2f, mText);
                }
            }
        }
        if ("paged".equals(layout)) {
            for (int i = 0; i < 3; i++) {
                mPaint.setColor(LoxyDesign.withAlpha(Color.WHITE, i == 0 ? 0.95f : 0.4f));
                c.drawCircle(s.centerX() + (i - 1) * 7 * mD, s.bottom - s.height() * 0.04f,
                        2 * mD, mPaint);
            }
        }
        c.restoreToCount(save);
    }

    /** Lock screen: real time / date in the clock style, notifications, shortcuts. */
    private void drawLockPhone(Canvas c, float cx, float h, boolean test) {
        RectF s = phone(c, cx, h);
        int save = clip(c, s);
        float t = test ? mTest : 0f;
        if (t > 0.001f) {
            // Unlock test: the home screen comes in (zoom or slide) while the lock leaves.
            int hs = c.save();
            if ("slide".equals(mUnlockAnim)) {
                c.translate(0, s.height() * (1f - t) * 0.35f);
            } else {
                float sc = 1.15f - 0.15f * t;
                c.scale(sc, sc, s.centerX(), s.centerY());
            }
            wallpaper(c, s, false);
            c.restoreToCount(hs);
            c.saveLayerAlpha(s, Math.round(255 * (1f - t)));
            if ("slide".equals(mUnlockAnim)) c.translate(0, -s.height() * t);
        }
        wallpaper(c, s, true);
        statusBar(c, s, Color.WHITE);
        drawLockClock(c, s, Color.WHITE, false);
        // Notifications (no invented content: neutral bars).
        if ("compact".equals(mLockNotif)) {
            float r = s.width() * 0.06f;
            RectF shelf = new RectF(s.centerX() - r * 4f, s.bottom - s.height() * 0.2f,
                    s.centerX() + r * 4f, s.bottom - s.height() * 0.2f + r * 2.6f);
            glass(c, s, shelf, shelf.height() / 2f, mMatNotif, true);
            for (int i = 0; i < 3; i++) {
                mPaint.setColor(LoxyDesign.withAlpha(Color.WHITE, 0.85f));
                c.drawCircle(shelf.left + shelf.width() * (0.25f + 0.25f * i), shelf.centerY(),
                        r * 0.75f, mPaint);
            }
        } else {
            for (int i = 0; i < 2; i++) {
                RectF card = new RectF(s.left + s.width() * 0.06f,
                        s.bottom - s.height() * (0.29f - 0.1f * i),
                        s.right - s.width() * 0.06f, s.bottom - s.height() * (0.21f - 0.1f * i));
                glass(c, s, card, s.width() * 0.07f, mMatNotif, true);
                contentBars(c, card, Color.WHITE);
            }
        }
        // Bottom shortcuts (real apps when chosen).
        ContentResolver cr = getContext().getContentResolver();
        String[] apps = {LoxyKeys.getString(cr, LoxyKeys.LOCK_APP_1, ""),
                LoxyKeys.getString(cr, LoxyKeys.LOCK_APP_2, "")};
        for (int i = 0; i < 2; i++) {
            if (TextUtils.isEmpty(apps[i])) continue;
            float r = s.width() * 0.075f;
            float x = i == 0 ? s.left + s.width() * 0.15f : s.right - s.width() * 0.15f;
            float y = s.bottom - s.height() * 0.06f;
            mPaint.setColor(LoxyDesign.withAlpha(Color.BLACK, 0.3f));
            c.drawCircle(x, y, r, mPaint);
            Drawable d = appIcon(apps[i]);
            if (d != null) {
                d.setBounds(Math.round(x - r * 0.6f), Math.round(y - r * 0.6f),
                        Math.round(x + r * 0.6f), Math.round(y + r * 0.6f));
                d.draw(c);
            }
        }
        c.restoreToCount(save);
    }

    /** The lock clock: style, glass / solid, weight, colour, alpha, size, position. */
    private void drawLockClock(Canvas c, RectF s, int autoColor, boolean aod) {
        String hm = time(false);
        float size = s.width() * 0.30f * (mClockSize / 100f);
        float cx = s.centerX();
        float cy;
        switch (mClockPos) {
            case "center": cy = s.top + s.height() * 0.42f; break;
            case "bottom": cy = s.top + s.height() * 0.58f; break;
            case "left": cy = s.top + s.height() * 0.26f; cx = s.left + s.width() * 0.08f; break;
            default: cy = s.top + s.height() * 0.24f;
        }
        int color = mClockColor != 0 ? (mClockColor | 0xFF000000) : autoColor;
        float alpha = aod ? 0.85f : Math.max(0.1f, mClockAlpha / 100f);
        Paint.Align align = "left".equals(mClockPos) ? Paint.Align.LEFT : Paint.Align.CENTER;
        if ("LOXY_DOTS".equals(mClockFace)) {
            float dot = size * 0.075f;
            float tw = dotTextWidth(hm, dot);
            float x0 = align == Paint.Align.LEFT ? cx : cx - tw / 2f;
            drawDotText(c, hm, x0, cy - dot * 2.5f, dot, LoxyDesign.withAlpha(color, alpha));
        } else if ("LOXY_HAIRLINE".equals(mClockFace)) {
            String[] parts = hm.split(":");
            mText.setTypeface(Typeface.create(Typeface.DEFAULT, 100, false));
            mText.setTextSize(size * 0.95f);
            mText.setTextAlign(align);
            mText.setColor(LoxyDesign.withAlpha(color, alpha));
            c.drawText(parts[0], cx, cy - size * 0.05f, mText);
            if (parts.length > 1) c.drawText(parts[1], cx, cy + size * 0.8f, mText);
            mText.setTextAlign(Paint.Align.CENTER);
        } else {
            mText.setTypeface(clockTypeface());
            mText.setTextSize(size);
            mText.setTextAlign(align);
            if (mClockGlass && "LOXY_GLASS".equals(mClockFace) && !aod) {
                // Liquid glass digits: soft white gradient fill + bright rim.
                Paint.FontMetrics fm = mText.getFontMetrics();
                mText.setShader(new LinearGradient(0, cy + fm.ascent, 0, cy,
                        LoxyDesign.withAlpha(Color.WHITE, alpha),
                        LoxyDesign.withAlpha(color, alpha * 0.35f), Shader.TileMode.CLAMP));
                c.drawText(hm, cx, cy, mText);
                mText.setShader(null);
                mText.setStyle(Paint.Style.STROKE);
                mText.setStrokeWidth(Math.max(1f, size * 0.012f));
                mText.setColor(LoxyDesign.withAlpha(Color.WHITE, Math.min(1f, alpha + 0.2f)));
                c.drawText(hm, cx, cy, mText);
                mText.setStyle(Paint.Style.FILL);
            } else {
                mText.setColor(LoxyDesign.withAlpha(color, alpha));
                c.drawText(hm, cx, cy, mText);
            }
            mText.setTextAlign(Paint.Align.CENTER);
        }
        // Real date under the clock.
        mText.setTypeface(typeface(500));
        mText.setTextSize(s.width() * 0.055f);
        mText.setColor(LoxyDesign.withAlpha(autoColor, 0.9f));
        mText.setTextAlign(align);
        float dateY = "LOXY_HAIRLINE".equals(mClockFace) ? cy + size * 1.1f : cy + size * 0.32f;
        c.drawText(date(), cx, dateY, mText);
        mText.setTextAlign(Paint.Align.CENTER);
    }

    private Typeface clockTypeface() {
        int weight = Math.max(100, Math.min(900, mClockWeight));
        switch (mClockFace) {
            case "LOXY_SERIF": return Typeface.create(Typeface.create("serif", Typeface.NORMAL),
                    Math.max(300, weight - 100), false);
            case "LOXY_CURSIVE": return Typeface.create("cursive", Typeface.NORMAL);
            case "LOXY_CYBER": return Typeface.create(Typeface.MONOSPACE, weight, false);
            case "LOXY_SANS": return Typeface.create(Typeface.create("sans-serif",
                    Typeface.NORMAL), weight, false);
            case "DEFAULT": return Typeface.create(Typeface.DEFAULT, 300, false);
            default: return Typeface.create(Typeface.DEFAULT, weight, false);
        }
    }

    /** Always-on display in the selected style (real time; LED shows the user's frame). */
    private void drawAodPhone(Canvas c, float cx, float h) {
        RectF s = phone(c, cx, h);
        int save = clip(c, s);
        mPaint.setColor(Color.BLACK);
        c.drawRect(s, mPaint);
        switch (mAodStyle) {
            case "dim_wallpaper":
                wallpaper(c, s, true);
                mPaint.setColor(LoxyDesign.withAlpha(Color.BLACK, 0.72f));
                c.drawRect(s, mPaint);
                drawLockClock(c, s, Color.WHITE, true);
                break;
            case "black": {
                mText.setTypeface(Typeface.create(Typeface.DEFAULT, 200, false));
                mText.setTextSize(s.width() * 0.2f);
                mText.setColor(LoxyDesign.withAlpha(Color.WHITE, 0.8f));
                c.drawText(time(false), s.centerX(), s.top + s.height() * 0.32f, mText);
                mText.setTextSize(s.width() * 0.05f);
                c.drawText(date(), s.centerX(), s.top + s.height() * 0.37f, mText);
                break;
            }
            case "dots": {
                float dot = s.width() * 0.028f;
                String t = time(false);
                float tw = dotTextWidth(t, dot);
                drawDotText(c, t, s.centerX() - tw / 2f, s.top + s.height() * 0.25f, dot,
                        LoxyDesign.withAlpha(Color.WHITE, 0.85f));
                break;
            }
            case "led":
                drawLed(c, new RectF(s.left + s.width() * 0.18f, s.top + s.height() * 0.2f,
                        s.right - s.width() * 0.18f, s.top + s.height() * 0.2f
                        + s.width() * 0.64f));
                mText.setTypeface(typeface(500));
                mText.setTextSize(s.width() * 0.07f);
                mText.setColor(LoxyDesign.withAlpha(Color.WHITE, 0.7f));
                c.drawText(time(false), s.centerX(), s.top + s.height() * 0.6f, mText);
                break;
            default:
                drawLockClock(c, s, Color.WHITE, true);
        }
        // battery line at the bottom of the AOD
        mText.setTypeface(typeface(500));
        mText.setTextSize(s.width() * 0.05f);
        mText.setColor(LoxyDesign.withAlpha(Color.WHITE, 0.6f));
        if (mBattery >= 0) {
            c.drawText(mBattery + "%", s.centerX(), s.bottom - s.height() * 0.06f, mText);
        }
        c.restoreToCount(save);
    }

    /** Big LED matrix panel with the user's first frame (empty grid when none drawn yet). */
    private void drawLedPanel(Canvas c, float cx, float h) {
        float size = Math.min(h - 24 * mD, getWidth() * 0.4f);
        RectF r = new RectF(cx - size / 2f, (h - size) / 2f, cx + size / 2f, (h + size) / 2f);
        mPaint.setColor(Color.BLACK);
        squircle(c, r, size * 0.12f, mPaint);
        r.inset(size * 0.1f, size * 0.1f);
        drawLed(c, r);
    }

    private void drawLed(Canvas c, RectF r) {
        int n = mLedSize;
        float cell = Math.min(r.width(), r.height()) / n;
        boolean flicker = LoxyKeys.getBool(getContext().getContentResolver(),
                LoxyKeys.LED_MATRIX_FLICKER, true);
        for (int i = 0; i < n * n; i++) {
            boolean on = mLedFrame != null && i < mLedFrame.length() && mLedFrame.charAt(i) == '1';
            float x = r.left + cell * (i % n + 0.5f), y = r.top + cell * (i / n + 0.5f);
            float a = on ? (flicker && i % 7 == 3 ? 0.75f : 1f) : 0.12f;
            mPaint.setColor(LoxyDesign.withAlpha(on ? mAccent : Color.WHITE, a));
            c.drawCircle(x, y, cell * 0.34f, mPaint);
        }
    }

    /** Display page: font, UI scale and resolution (pixel loupe). */
    private void drawDisplay(Canvas c, float w, float h) {
        drawSettingsPhone(c, w * 0.30f, h);
        float cx = w * 0.70f;
        // Font sample in the chosen family.
        mText.setTypeface(typeface(400));
        mText.setColor(LoxyDesign.textPrimary(getContext()));
        mText.setTextSize(h * 0.26f * (mUiScale / (float) LoxyKeys.UI_SCALE_DEFAULT));
        c.drawText("Aa", cx, h * 0.38f, mText);
        mText.setTypeface(typeface(600));
        mText.setTextSize(h * 0.07f);
        c.drawText(mUiScale + "%", cx, h * 0.52f, mText);
        // Resolution loupe: pixel grid gets coarser at lower resolutions.
        float r = h * 0.17f;
        float ly = h * 0.76f;
        int px = "hd".equals(mResolution) ? 6 : "fhd".equals(mResolution) ? 9
                : "qhd".equals(mResolution) ? 12 : 14;
        int save = c.save();
        mPath.reset();
        mPath.addCircle(cx, ly, r, Path.Direction.CW);
        c.clipPath(mPath);
        mPaint.setColor(LoxyDesign.card(getContext()));
        c.drawCircle(cx, ly, r, mPaint);
        float cell = 2 * r / px;
        for (int i = 0; i < px; i++) {
            for (int j = 0; j < px; j++) {
                float x = cx - r + cell * i, y = ly - r + cell * j;
                float dx = x + cell / 2f - cx, dy = y + cell / 2f - ly;
                // a diagonal accent stroke, rasterised at this pixel size
                boolean on = Math.abs(dx - dy) < r * 0.28f;
                mPaint.setColor(on ? mAccent : LoxyDesign.withAlpha(mAccent, 0.08f));
                c.drawRect(x + cell * 0.06f, y + cell * 0.06f, x + cell * 0.94f,
                        y + cell * 0.94f, mPaint);
            }
        }
        c.restoreToCount(save);
        mStroke.setShader(null);
        mStroke.setColor(LoxyDesign.separator(getContext()));
        mStroke.setStrokeWidth(mD);
        c.drawCircle(cx, ly, r, mStroke);
    }

    /** Materials: shade, folder, dock and volume over the real wallpaper. */
    private void drawMaterials(Canvas c, float w, float h) {
        RectF s = phone(c, w * 0.30f, h);
        int save = clip(c, s);
        wallpaper(c, s, false);
        drawHomeIconsOnly(c, s);
        RectF shade = new RectF(s.left, s.top, s.right, s.top + s.height() * 0.42f);
        glass(c, s, shade, s.width() * 0.12f, mMatShade, false);
        statusBar(c, s, Color.WHITE);
        drawTiles(c, new RectF(shade.left + s.width() * 0.07f, shade.top + s.height() * 0.09f,
                shade.right - s.width() * 0.07f, shade.bottom - s.height() * 0.05f), 4, 3);
        RectF dock = new RectF(s.left + s.width() * 0.05f, s.bottom - s.height() * 0.13f,
                s.right - s.width() * 0.05f, s.bottom - s.height() * 0.02f);
        glass(c, s, dock, dock.height() * 0.45f, mMatDock, false);
        RectF vol = new RectF(s.right - s.width() * 0.17f, s.top + s.height() * 0.5f,
                s.right - s.width() * 0.05f, s.top + s.height() * 0.78f);
        glass(c, s, vol, vol.width() / 2f, mMatVolume, false);
        mPaint.setColor(LoxyDesign.withAlpha(Color.WHITE, 0.9f));
        RectF lvl = new RectF(vol.left + vol.width() * 0.2f,
                vol.bottom - vol.height() * mMusicVolume, vol.right - vol.width() * 0.2f,
                vol.bottom - vol.width() * 0.2f);
        if (lvl.height() > 0) squircle(c, lvl, lvl.width() / 2f, mPaint);
        c.restoreToCount(save);
        // Right: the power menu over the same wallpaper (power material).
        drawPowerPhone(c, w * 0.70f, h);
    }

    private void drawHomeIconsOnly(Canvas c, RectF s) {
        List<AppIcon> icons = sIcons;
        if (icons == null || icons.isEmpty()) return;
        float cellW = s.width() * 0.9f / 4f;
        float icon = cellW * 0.6f * (mIconSize / 100f);
        for (int i = 0; i < 8 && i < icons.size(); i++) {
            float x = s.left + s.width() * 0.05f + cellW * (i % 4 + 0.5f);
            float y = s.top + s.height() * (0.52f + 0.13f * (i / 4));
            drawIcon(c, new RectF(x - icon / 2f, y - icon / 2f, x + icon / 2f, y + icon / 2f),
                    icons.get(i));
        }
    }

    /** Quick settings tiles in the selected shape. */
    private void drawTiles(Canvas c, RectF area, int cols, int rows) {
        float gap = area.width() * 0.04f;
        float tw = (area.width() - gap * (cols - 1)) / cols;
        float th = Math.min(tw, (area.height() - gap * (rows - 1)) / rows);
        for (int i = 0; i < cols * rows; i++) {
            RectF t = new RectF(area.left + (tw + gap) * (i % cols),
                    area.top + (th + gap) * (i / cols), 0, 0);
            t.right = t.left + tw;
            t.bottom = t.top + th;
            mPaint.setColor(i % 3 == 0 ? mAccent : LoxyDesign.withAlpha(Color.WHITE, 0.22f));
            tileShape(c, t);
        }
    }

    private void tileShape(Canvas c, RectF t) {
        switch (mTileShape) {
            case "circle": {
                float r = Math.min(t.width(), t.height()) / 2f;
                c.drawCircle(t.centerX(), t.centerY(), r, mPaint);
                break;
            }
            case "pill":
                squircle(c, t, Math.min(t.width(), t.height()) / 2f, mPaint);
                break;
            case "rounded":
                c.drawRoundRect(t, t.height() * 0.2f, t.height() * 0.2f, mPaint);
                break;
            default:
                squircle(c, t, Math.min(t.width(), t.height()) * 0.32f, mPaint);
        }
    }

    /** Icons page: a row of real app icons, big, in the shape / recolour mode. */
    private void drawIconShowcase(Canvas c, float w, float h) {
        List<AppIcon> icons = sIcons;
        RectF bgCard = new RectF(8 * mD, 8 * mD, w - 8 * mD, h - 8 * mD);
        int save = c.save();
        mPath.reset();
        LoxySquircle.addRect(mPath, bgCard, LoxyDesign.RADIUS_CARD * mD, LoxySquircle.N_CARD);
        c.clipPath(mPath);
        wallpaper(c, bgCard, false);
        c.restoreToCount(save);
        if (icons == null || icons.isEmpty()) return;
        int n = Math.min(8, icons.size());
        int perRow = 4;
        float cell = (bgCard.width() - 24 * mD) / perRow;
        float icon = cell * 0.56f * (mIconSize / 100f);
        long t = SystemClock.uptimeMillis() - mStart;
        boolean anim = LoxyKeys.getBool(getContext().getContentResolver(), LoxyKeys.ICON_ANIM,
                true);
        for (int i = 0; i < n; i++) {
            float x = bgCard.left + 12 * mD + cell * (i % perRow + 0.5f);
            float y = bgCard.top + bgCard.height() * (0.32f + 0.42f * (i / perRow));
            float bounce = anim && mTest > 0.001f
                    ? (float) Math.sin(mTest * Math.PI) * icon * 0.12f * ((i % 2) * 2 - 1) : 0f;
            RectF r = new RectF(x - icon / 2f, y - icon / 2f - Math.abs(bounce),
                    x + icon / 2f, y + icon / 2f - Math.abs(bounce));
            drawIcon(c, r, icons.get(i));
            if (!"hide".equals(mIconLabels)) {
                mText.setTypeface(typeface(500));
                mText.setTextSize(cell * 0.12f);
                mText.setColor(Color.WHITE);
                c.drawText(ellipsize(icons.get(i).label, cell * 0.95f), x,
                        r.bottom + mText.getTextSize() * 1.3f, mText);
            }
        }
    }

    /** Notifications: shade with two cards in the card style + edge light; test = notch drop. */
    private void drawNotifPhone(Canvas c, float cx, float h) {
        RectF s = phone(c, cx, h);
        int save = clip(c, s);
        wallpaper(c, s, false);
        mPaint.setColor(LoxyDesign.withAlpha(Color.BLACK, 0.25f));
        c.drawRect(s, mPaint);
        statusBar(c, s, Color.WHITE);
        float top = s.top + s.height() * 0.14f;
        float ch = s.height() * 0.11f;
        float side = s.width() * 0.05f;
        int notifMat = mMatNotif;
        switch (mNotifCard) {
            case "ios": { // glass stack: second card peeks under the first
                RectF back = new RectF(s.left + side * 2.2f, top + ch * 0.25f,
                        s.right - side * 2.2f, top + ch * 1.18f);
                glass(c, s, back, s.width() * 0.09f, LoxyMaterial.GLASS, false);
                RectF front = new RectF(s.left + side, top, s.right - side, top + ch);
                glass(c, s, front, s.width() * 0.09f, LoxyMaterial.GLASS, false);
                contentBars(c, front, mOnSurfaceFor(LoxyMaterial.GLASS));
                break;
            }
            case "oneui": { // one rounded block, rows divided
                RectF block = new RectF(s.left + side, top, s.right - side, top + ch * 2.1f);
                glass(c, s, block, s.width() * 0.1f, notifMat, false);
                RectF r1 = new RectF(block.left, block.top, block.right, block.top + ch);
                RectF r2 = new RectF(block.left, block.top + ch * 1.1f, block.right,
                        block.top + ch * 2.1f);
                contentBars(c, r1, mOnSurfaceFor(notifMat));
                mPaint.setColor(LoxyDesign.withAlpha(mOnSurfaceFor(notifMat), 0.15f));
                c.drawRect(block.left + side * 2, block.top + ch * 1.05f - mD * 0.4f,
                        block.right - side * 2, block.top + ch * 1.05f + mD * 0.4f, mPaint);
                contentBars(c, r2, mOnSurfaceFor(notifMat));
                break;
            }
            case "minimal": {
                for (int i = 0; i < 2; i++) {
                    RectF r = new RectF(s.left + side, top + ch * 1.05f * i, s.right - side,
                            top + ch * 1.05f * i + ch);
                    contentBars(c, r, Color.WHITE);
                    mPaint.setColor(LoxyDesign.withAlpha(Color.WHITE, 0.3f));
                    c.drawRect(r.left, r.bottom, r.right, r.bottom + mD * 0.5f, mPaint);
                }
                break;
            }
            default: { // AOSP standard: separate cards
                for (int i = 0; i < 2; i++) {
                    RectF r = new RectF(s.left + side, top + ch * 1.08f * i, s.right - side,
                            top + ch * 1.08f * i + ch);
                    glass(c, s, r, s.width() * 0.06f, notifMat, false);
                    contentBars(c, r, mOnSurfaceFor(notifMat));
                }
            }
        }
        if (mTest > 0.001f) {
            // "Çentikten kopma": a black drop leaves the camera and becomes the card.
            float t = mTest;
            RectF target = new RectF(s.left + side, top, s.right - side, top + ch);
            float ww = 12 * mD + (target.width() - 12 * mD) * t;
            float hh = 6 * mD + (target.height() - 6 * mD) * t;
            float y = s.top + 4 * mD + (target.top - s.top - 4 * mD) * t;
            RectF drop = new RectF(s.centerX() - ww / 2f, y, s.centerX() + ww / 2f, y + hh);
            mPaint.setColor(LoxyDesign.tint(Color.BLACK, mCard, t));
            squircle(c, drop, Math.min(hh / 2f, s.width() * 0.06f), mPaint);
        }
        if (mEdgeLight) edgeLight(c, s);
        c.restoreToCount(save);
    }

    private int mOnSurfaceFor(int material) {
        return material == LoxyMaterial.OPAQUE || material == LoxyMaterial.TRANSLUCENT
                ? mOnSurface : Color.WHITE;
    }

    /** Neutral content placeholder: icon dot + two bars (no invented text). */
    private void contentBars(Canvas c, RectF r, int color) {
        float u = r.height();
        mPaint.setColor(LoxyDesign.withAlpha(mAccent, 0.95f));
        c.drawCircle(r.left + u * 0.45f, r.centerY(), u * 0.2f, mPaint);
        mPaint.setColor(LoxyDesign.withAlpha(color, 0.85f));
        bar(c, r.left + u * 0.85f, r.centerY() - u * 0.17f, r.width() * 0.45f, u * 0.13f);
        mPaint.setColor(LoxyDesign.withAlpha(color, 0.5f));
        bar(c, r.left + u * 0.85f, r.centerY() + u * 0.06f, r.width() * 0.6f, u * 0.11f);
    }

    /** Edge lighting around the screen in the selected style and width. */
    private void edgeLight(Canvas c, RectF s) {
        long now = SystemClock.uptimeMillis() - mStart;
        float phase = (now % 2400) / 2400f;
        float wpx = Math.max(1.2f * mD, mEdgeWidth * mD * 0.45f);
        RectF r = new RectF(s);
        r.inset(wpx / 2f, wpx / 2f);
        Path p = new Path();
        LoxySquircle.addRect(p, r, s.width() * 0.14f, LoxySquircle.N_ICON);
        mStroke.setStrokeWidth(wpx);
        mStroke.setShader(null);
        switch (mEdgeStyle) {
            case "pulse":
                mStroke.setColor(LoxyDesign.withAlpha(mAccent,
                        0.35f + 0.65f * (float) Math.abs(Math.sin(phase * Math.PI))));
                break;
            case "prism":
                mStroke.setShader(new SweepGradient(s.centerX(), s.centerY(), new int[] {
                        0xFFFF5A5A, 0xFFFFD25A, 0xFF5AFF8C, 0xFF5AC8FF, 0xFFB45AFF,
                        0xFFFF5A5A}, null));
                break;
            case "shimmer":
            case "wave": {
                Matrix m = new Matrix();
                m.setRotate(phase * 360f, s.centerX(), s.centerY());
                SweepGradient g = new SweepGradient(s.centerX(), s.centerY(), new int[] {
                        LoxyDesign.withAlpha(mAccent, 0.1f), mAccent, Color.WHITE, mAccent,
                        LoxyDesign.withAlpha(mAccent, 0.1f)}, null);
                g.setLocalMatrix(m);
                mStroke.setShader(g);
                break;
            }
            default:
                mStroke.setColor(mAccent);
        }
        c.drawPath(p, mStroke);
        mStroke.setShader(null);
    }

    /** Status bar page: a big real status bar + the quick settings panel layout. */
    private void drawStatusbarPage(Canvas c, float w, float h) {
        // Big status bar strip.
        RectF bar = new RectF(10 * mD, 8 * mD, w - 10 * mD, 8 * mD + h * 0.16f);
        int save = c.save();
        mPath.reset();
        LoxySquircle.addRect(mPath, bar, bar.height() / 2f, LoxySquircle.N_CARD);
        c.clipPath(mPath);
        wallpaper(c, bar, false);
        mPaint.setColor(LoxyDesign.withAlpha(Color.BLACK, 0.25f));
        c.drawRect(bar, mPaint);
        float fs = bar.height() * 0.36f;
        mText.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        mText.setTextSize(fs);
        mText.setColor(Color.WHITE);
        float pad = bar.height() * 0.6f;
        String t = time(mClockSeconds);
        Paint.Align a = "center".equals(mSbClockPos) ? Paint.Align.CENTER
                : "right".equals(mSbClockPos) ? Paint.Align.RIGHT : Paint.Align.LEFT;
        float bw = battery(c, bar.right - pad, bar.centerY(), fs, Color.WHITE, Paint.Align.RIGHT);
        mText.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        mText.setTextSize(fs);
        mText.setColor(Color.WHITE);
        mText.setTextAlign(a);
        float tx = a == Paint.Align.LEFT ? bar.left + pad : a == Paint.Align.CENTER
                ? bar.centerX() : bar.right - pad - bw - fs;
        c.drawText(t, tx, bar.centerY() + fs * 0.36f, mText);
        if (mNetSpeed) {
            mText.setTextSize(fs * 0.62f);
            mText.setTextAlign(Paint.Align.LEFT);
            String up = "↑ " + rate(mTxRate), down = "↓ " + rate(mRxRate);
            float nx = a == Paint.Align.LEFT ? bar.left + pad + mText.measureText("00:00:00")
                    * 1.6f : bar.left + pad;
            c.drawText(down, nx, bar.centerY() - fs * 0.08f, mText);
            c.drawText(up, nx, bar.centerY() + fs * 0.62f, mText);
        }
        mText.setTextAlign(Paint.Align.CENTER);
        c.restoreToCount(save);

        // Quick settings panel.
        RectF panel = new RectF(10 * mD, bar.bottom + 8 * mD, w - 10 * mD, h - 6 * mD);
        save = c.save();
        mPath.reset();
        LoxySquircle.addRect(mPath, panel, LoxyDesign.RADIUS_CARD * mD, LoxySquircle.N_CARD);
        c.clipPath(mPath);
        wallpaper(c, panel, false);
        c.restoreToCount(save);
        glass(c, panel, panel, LoxyDesign.RADIUS_CARD * mD, mMatShade, false);
        RectF content = new RectF(panel);
        content.inset(10 * mD, 10 * mD);
        if ("dual".equals(mQsLayout)) {
            RectF left = new RectF(content.left, content.top, content.centerX() - 5 * mD,
                    content.bottom);
            for (int i = 0; i < 3; i++) {
                RectF r = new RectF(left.left, left.top + i * left.height() / 3f, left.right,
                        left.top + (i + 1) * left.height() / 3f - 5 * mD);
                mPaint.setColor(LoxyDesign.withAlpha(Color.WHITE, 0.18f));
                squircle(c, r, 12 * mD, mPaint);
                contentBars(c, r, Color.WHITE);
            }
            content.left = content.centerX() + 5 * mD;
        }
        float sliderH = content.height() * 0.22f;
        boolean slidersTop = !"bottom".equals(mQsSliderPos);
        RectF sliders = slidersTop
                ? new RectF(content.left, content.top, content.right, content.top + sliderH)
                : new RectF(content.left, content.bottom - sliderH, content.right, content.bottom);
        RectF rest = slidersTop
                ? new RectF(content.left, sliders.bottom + 6 * mD, content.right, content.bottom)
                : new RectF(content.left, content.top, content.right, sliders.top - 6 * mD);
        drawQsSliders(c, sliders);
        // connectivity module + media card + tiles
        float tileArea = rest.width();
        int cols = mQsColumns;
        float gap = 5 * mD;
        float tw = (tileArea - gap * (cols - 1)) / cols;
        float th = Math.min(tw, rest.height() / 2.2f);
        float y = rest.top;
        int start = 0;
        if (mQsConnectivity) {
            RectF big = new RectF(rest.left, y, rest.left + tw * 2 + gap, y + th * 2 + gap);
            mPaint.setColor(LoxyDesign.withAlpha(Color.WHITE, 0.2f));
            squircle(c, big, Math.min(big.width(), big.height()) * 0.2f, mPaint);
            for (int i = 0; i < 4; i++) {
                mPaint.setColor(i == 0 || i == 2 ? mAccent : LoxyDesign.withAlpha(Color.WHITE,
                        0.35f));
                c.drawCircle(big.left + big.width() * (0.28f + 0.44f * (i % 2)),
                        big.top + big.height() * (0.28f + 0.44f * (i / 2)),
                        Math.min(big.width(), big.height()) * 0.13f, mPaint);
            }
            start = 2;
        }
        for (int row = 0; row < 2; row++) {
            for (int col = start; col < cols; col++) {
                RectF tl = new RectF(rest.left + (tw + gap) * col, y + (th + gap) * row, 0, 0);
                tl.right = tl.left + tw;
                tl.bottom = tl.top + th;
                mPaint.setColor((row + col) % 3 == 0 ? mAccent
                        : LoxyDesign.withAlpha(Color.WHITE, 0.22f));
                tileShape(c, tl);
            }
        }
        // Media module (empty state: no invented song).
        float mh = "small".equals(mQsMedia) ? th * 0.6f : "medium".equals(mQsMedia) ? th
                : th * 1.5f;
        RectF media = new RectF(rest.left, y + (th + gap) * 2, rest.right,
                Math.min(rest.bottom, y + (th + gap) * 2 + mh));
        if (media.height() > 6 * mD) {
            mPaint.setColor(LoxyDesign.withAlpha(Color.WHITE, 0.16f));
            squircle(c, media, Math.min(16 * mD, media.height() / 2f), mPaint);
            mPaint.setColor(LoxyDesign.withAlpha(Color.WHITE, 0.7f));
            float pr = media.height() * 0.22f;
            mPath.reset();
            mPath.moveTo(media.centerX() - pr * 0.6f, media.centerY() - pr);
            mPath.lineTo(media.centerX() + pr, media.centerY());
            mPath.lineTo(media.centerX() - pr * 0.6f, media.centerY() + pr);
            mPath.close();
            c.drawPath(mPath, mPaint);
        }
    }

    private void drawQsSliders(Canvas c, RectF r) {
        if ("horizontal".equals(mQsSliderStyle)) {
            for (int i = 0; i < 2; i++) {
                float y = r.top + r.height() * (0.3f + 0.4f * i);
                float th = Math.max(3 * mD, r.height() * 0.12f);
                RectF track = new RectF(r.left, y - th / 2f, r.right, y + th / 2f);
                mPaint.setColor(LoxyDesign.withAlpha(Color.WHITE, 0.25f));
                c.drawRoundRect(track, th, th, mPaint);
                float lvl = i == 0 ? brightnessFraction() : mMusicVolume;
                mPaint.setColor(Color.WHITE);
                RectF fill = new RectF(track.left, track.top,
                        track.left + track.width() * lvl, track.bottom);
                c.drawRoundRect(fill, th, th, mPaint);
                c.drawCircle(fill.right, y, th * 1.3f, mPaint);
            }
        } else {
            // two thick columns side by side (brightness + volume), laid out horizontally
            float gap = 6 * mD;
            float cw = (r.width() - gap) / 2f;
            for (int i = 0; i < 2; i++) {
                RectF col = new RectF(r.left + (cw + gap) * i, r.top, r.left + (cw + gap) * i
                        + cw, r.bottom);
                mPaint.setColor(LoxyDesign.withAlpha(Color.WHITE, 0.22f));
                squircle(c, col, col.height() / 2f, mPaint);
                float lvl = i == 0 ? brightnessFraction() : mMusicVolume;
                RectF fill = new RectF(col.left, col.top, col.left + Math.max(col.height(),
                        col.width() * lvl), col.bottom);
                mPaint.setColor(LoxyDesign.withAlpha(Color.WHITE, 0.9f));
                squircle(c, fill, col.height() / 2f, mPaint);
            }
        }
    }

    /** Capsule types on a phone (test = rest, half, full stages). */
    private void drawIslandPhone(Canvas c, float cx, float h) {
        RectF s = phone(c, cx, h);
        int save = clip(c, s);
        wallpaper(c, s, false);
        statusBar(c, s, Color.WHITE);
        drawCapsule(c, s, mTest, true);
        c.restoreToCount(save);
    }

    private void drawIslandStages(Canvas c, float w, float h) {
        float[] stage = {0f, 0.5f, 1f};
        for (int i = 0; i < 3; i++) {
            float cx = w * (0.18f + 0.32f * i);
            RectF s = phone(c, cx, h);
            int save = clip(c, s);
            wallpaper(c, s, false);
            statusBar(c, s, Color.WHITE);
            drawCapsule(c, s, i == 0 ? mTest * 0.5f : stage[i], false);
            c.restoreToCount(save);
        }
    }

    private String resolvedIsland() {
        if (!"auto".equals(mIsland)) return mIsland;
        Display d = getDisplay();
        DisplayCutout cut = d != null ? d.getCutout() : null;
        if (cut != null && !cut.getBoundingRects().isEmpty()) {
            Rect b = cut.getBoundingRects().get(0);
            return b.top <= 0 && b.width() > b.height() * 3 ? "notch" : "island";
        }
        return "pill";
    }

    /** stage 0 = plain, 0.5 = half (+30 %, summary), 1 = full (controls). */
    private void drawCapsule(Canvas c, RectF s, float stage, boolean single) {
        String mode = resolvedIsland();
        if ("off".equals(mode)) return;
        mPaint.setColor(Color.BLACK);
        if ("nowbar".equals(mode)) {
            float bh = s.height() * (0.06f + 0.12f * stage);
            RectF bar = new RectF(s.left + s.width() * 0.08f, s.bottom - s.height() * 0.05f - bh,
                    s.right - s.width() * 0.08f, s.bottom - s.height() * 0.05f);
            if (mMatIsland == LoxyMaterial.OPAQUE) {
                squircle(c, bar, Math.min(bh / 2f, s.width() * 0.1f), mPaint);
            } else {
                glass(c, s, bar, Math.min(bh / 2f, s.width() * 0.1f), mMatIsland, false);
            }
            capsuleControls(c, bar, stage);
            return;
        }
        float baseW = s.width() * ("notch".equals(mode) ? 0.42f : 0.3f);
        float baseH = s.height() * 0.035f;
        float w = baseW * (1f + 0.3f * Math.min(1f, stage * 2f))
                + (s.width() * 0.9f - baseW * 1.3f) * Math.max(0f, stage * 2f - 1f);
        float hh = baseH + (s.height() * 0.2f - baseH) * Math.max(0f, stage * 2f - 1f)
                + baseH * 0.6f * Math.min(1f, stage * 2f);
        float top = "notch".equals(mode) ? s.top : s.top + s.height() * 0.012f;
        RectF cap = new RectF(s.centerX() - w / 2f, top, s.centerX() + w / 2f, top + hh);
        float radius = "notch".equals(mode) ? Math.min(hh, w) * 0.35f : Math.min(hh / 2f,
                s.width() * 0.1f);
        mPaint.setColor(Color.BLACK);
        squircle(c, cap, radius, mPaint);
        if ("notch".equals(mode)) {
            c.drawRect(cap.left, cap.top, cap.right, cap.top + radius, mPaint);
        }
        capsuleControls(c, cap, stage);
    }

    /**
     * Controls inside the capsule: phone basics when nothing is active (§8d), as the real island
     * draws them. Half stage: one row of small white glyphs. Full stage: two rows of round tonal
     * buttons (the active ones in the accent colour). Everything stays inside the capsule.
     * Plain single-colour glyphs only (the homepage icons carry their own coloured plates).
     */
    private void capsuleControls(Canvas c, RectF cap, float stage) {
        if (stage < 0.25f) return;
        int save = c.save();
        c.clipRect(cap);
        RectF box = new RectF();
        if (stage < 0.75f) {
            // Half: the user's half controls in one row (on the phone they sit around the camera).
            int n = mIslandHalf.size();
            float pad = cap.height() * 0.55f;
            float span = cap.width() - 2 * pad;
            float size = n == 0 ? 0 : Math.min(cap.height() * 0.46f, span / n * 0.7f);
            for (int i = 0; i < n; i++) {
                float x = cap.left + pad + span * (i + 0.5f) / n;
                box.set(x - size / 2f, cap.centerY() - size / 2f, x + size / 2f,
                        cap.centerY() + size / 2f);
                LoxyEditorUi.drawFit(c, mIslandHalf.get(i).first, box);
            }
        } else {
            // Full: rows of five round tonal buttons (those usually on in the accent colour).
            int n = mIslandFull.size();
            int cols = LoxyIslandControls.FULL_COLUMNS;
            int rows = Math.max(1, (n + cols - 1) / cols);
            float pad = cap.width() * 0.06f;
            float span = cap.width() - 2 * pad;
            float r = Math.min(cap.height() * 0.17f, span / cols * 0.36f);
            for (int i = 0; i < n; i++) {
                float x = cap.left + pad + span * (i % cols + 0.5f) / cols;
                float y = cap.top + cap.height() * (rows == 1 ? 0.40f
                        : i < cols ? 0.30f : 0.72f);
                mPaint.setColor(mIslandFull.get(i).second ? mAccent : 0x33FFFFFF);
                c.drawCircle(x, y, r, mPaint);
                float g = r * 0.6f;
                box.set(x - g, y - g, x + g, y + g);
                LoxyEditorUi.drawFit(c, mIslandFull.get(i).first, box);
            }
        }
        c.restoreToCount(save);
    }

    private void drawGlyph(Canvas c, int res, float cx, float cy, float size, int tint) {
        Drawable d = getContext().getDrawable(res);
        if (d == null) return;
        d = d.mutate();
        d.setTint(tint);
        d.setBounds(Math.round(cx - size / 2f), Math.round(cy - size / 2f),
                Math.round(cx + size / 2f), Math.round(cy + size / 2f));
        d.draw(c);
    }

    /** Volume panel at its edge, real music level; mixer adds an app column. */
    private void drawVolumePhone(Canvas c, float cx, float h) {
        RectF s = phone(c, cx, h);
        int save = clip(c, s);
        wallpaper(c, s, false);
        statusBar(c, s, Color.WHITE);
        drawHomeIconsOnly(c, s);
        float pw = s.width() * 0.14f, ph = s.height() * 0.36f;
        int count = mVolumeMixer ? 2 : 1;
        for (int i = 0; i < count; i++) {
            RectF p;
            float off = i * (pw + 4 * mD);
            switch (mVolumePos) {
                case "left":
                    p = new RectF(s.left + s.width() * 0.04f + off, s.centerY() - ph / 2f,
                            s.left + s.width() * 0.04f + pw + off, s.centerY() + ph / 2f);
                    break;
                case "bottom":
                    p = new RectF(s.left + s.width() * 0.12f, s.bottom - s.height() * 0.12f
                            - (pw + 4 * mD) * i, s.right - s.width() * 0.12f,
                            s.bottom - s.height() * 0.12f - (pw + 4 * mD) * i + pw);
                    break;
                case "island":
                    p = new RectF(s.centerX() - s.width() * 0.32f, s.top + s.height() * 0.015f
                            + (pw * 0.9f + 4 * mD) * i, s.centerX() + s.width() * 0.32f,
                            s.top + s.height() * 0.015f + (pw * 0.9f + 4 * mD) * i + pw * 0.9f);
                    break;
                default:
                    p = new RectF(s.right - s.width() * 0.04f - pw - off, s.centerY() - ph / 2f,
                            s.right - s.width() * 0.04f - off, s.centerY() + ph / 2f);
            }
            boolean horizontal = "bottom".equals(mVolumePos) || "island".equals(mVolumePos);
            if ("island".equals(mVolumePos)) {
                mPaint.setColor(Color.BLACK);
                squircle(c, p, p.height() / 2f, mPaint);
            } else {
                glass(c, s, p, Math.min(p.width(), p.height()) / 2f, mMatVolume, false);
            }
            float lvl = i == 0 ? mMusicVolume : mMusicVolume * 0.6f;
            RectF fill = new RectF(p);
            fill.inset(Math.min(p.width(), p.height()) * 0.18f,
                    Math.min(p.width(), p.height()) * 0.18f);
            if (horizontal) fill.right = fill.left + Math.max(fill.height(), fill.width() * lvl);
            else fill.top = fill.bottom - Math.max(fill.width(), fill.height() * lvl);
            mPaint.setColor(i == 0 ? Color.WHITE : mAccent);
            squircle(c, fill, Math.min(fill.width(), fill.height()) / 2f, mPaint);
        }
        c.restoreToCount(save);
    }

    /** Power menu in its style over a dimmed wallpaper (power material). */
    private void drawPowerPhone(Canvas c, float cx, float h) {
        RectF s = phone(c, cx, h);
        int save = clip(c, s);
        wallpaper(c, s, false);
        mPaint.setColor(LoxyDesign.withAlpha(Color.BLACK, 0.35f));
        c.drawRect(s, mPaint);
        int[] icons = {android.R.drawable.ic_lock_power_off, android.R.drawable.ic_popup_sync,
                android.R.drawable.ic_lock_lock, android.R.drawable.ic_menu_call};
        switch (mPowerStyle) {
            case "slide": {
                RectF track = new RectF(s.left + s.width() * 0.1f, s.centerY() - s.width() * 0.1f,
                        s.right - s.width() * 0.1f, s.centerY() + s.width() * 0.1f);
                glass(c, s, track, track.height() / 2f, mMatPower, false);
                float k = track.height() * 0.42f;
                float kx = track.left + track.height() / 2f + (track.width() - track.height())
                        * mTest;
                mPaint.setColor(Color.WHITE);
                c.drawCircle(kx, track.centerY(), k, mPaint);
                drawIconRes(c, icons[0], kx, track.centerY(), k * 1.1f, mAccent);
                break;
            }
            case "side": {
                RectF menu = new RectF(s.right - s.width() * 0.34f, s.top + s.height() * 0.3f,
                        s.right - s.width() * 0.05f, s.top + s.height() * 0.72f);
                glass(c, s, menu, menu.width() * 0.4f, mMatPower, false);
                for (int i = 0; i < 3; i++) {
                    drawIconRes(c, icons[i], menu.centerX(),
                            menu.top + menu.height() * (i + 0.5f) / 3f, menu.width() * 0.4f,
                            i == 0 ? mAccent : Color.WHITE);
                }
                break;
            }
            default: { // 4 big glass buttons
                float bs = s.width() * 0.3f;
                for (int i = 0; i < 4; i++) {
                    float x = s.centerX() + (i % 2 == 0 ? -1 : 1) * bs * 0.62f;
                    float y = s.centerY() + (i / 2 == 0 ? -1 : 1) * bs * 0.62f;
                    RectF b = new RectF(x - bs / 2f, y - bs / 2f, x + bs / 2f, y + bs / 2f);
                    glass(c, s, b, bs / 2f, mMatPower, false);
                    drawIconRes(c, icons[i], x, y, bs * 0.42f, i == 0 ? mAccent : Color.WHITE);
                }
            }
        }
        c.restoreToCount(save);
    }

    private void drawIconRes(Canvas c, int res, float x, float y, float size, int tint) {
        Drawable d = getContext().getDrawable(res);
        if (d == null) return;
        d = d.mutate();
        d.setTint(tint);
        d.setBounds(Math.round(x - size / 2f), Math.round(y - size / 2f),
                Math.round(x + size / 2f), Math.round(y + size / 2f));
        d.draw(c);
    }

    // ------------------------------------------------------------------ motion
    /**
     * Unit step response of a damped spring with the page's speed (stiffness) and bounce
     * (damping) after {@code t} seconds: the same physics the launcher uses.
     */
    private float spring(float t) {
        float k = 220f * (mMotionSpeed / 100f) * (mMotionSpeed / 100f);
        float zeta = Math.max(0.35f, 1f - 0.6f * mMotionBounce / 100f);
        float w0 = (float) Math.sqrt(k);
        if (zeta < 1f) {
            float wd = w0 * (float) Math.sqrt(1 - zeta * zeta);
            return 1f - (float) Math.exp(-zeta * w0 * t) * ((float) Math.cos(wd * t)
                    + zeta * w0 / wd * (float) Math.sin(wd * t));
        }
        return 1f - (float) Math.exp(-w0 * t) * (1 + w0 * t);
    }

    /** App open / close loop with the chosen variants, driven by the spring above. */
    private void drawMotionPhone(Canvas c, float cx, float h) {
        RectF s = phone(c, cx, h);
        int save = clip(c, s);
        wallpaper(c, s, false);
        statusBar(c, s, Color.WHITE);
        drawHomeIconsOnly(c, s);
        float cycle = 3.2f;
        float t = ((SystemClock.uptimeMillis() - mStart) / 1000f) % cycle;
        boolean opening = t < cycle / 2f;
        float local = opening ? t : t - cycle / 2f;
        float p = spring(local);
        float v = opening ? p : 1f - p;
        String variant = opening ? mMotionOpen : mMotionClose;
        float cellW = s.width() * 0.9f / 4f;
        RectF icon = new RectF(s.left + s.width() * 0.05f + cellW * 0.2f,
                s.top + s.height() * 0.52f - cellW * 0.3f,
                s.left + s.width() * 0.05f + cellW * 0.8f, s.top + s.height() * 0.52f + cellW * 0.3f);
        RectF from = new RectF(icon);
        switch (variant) {
            case "1": from.offset(0, s.height() * 0.25f); break;              // parabolic rise
            case "4": from.offsetTo(s.centerX() - from.width() / 2f,          // magnetic centre
                    s.centerY() - from.height() / 2f); break;
            case "5": from.set(s.left, s.bottom, s.right, s.bottom + 4 * mD); break; // sheet
            case "6": from.set(s.right, s.top, s.right + 4 * mD, s.bottom); break;   // side panel
            case "9": from.set(s.centerX() - 2, s.centerY() - 2, s.centerX() + 2,
                    s.centerY() + 2); break;                                   // massive zoom
            default: break;
        }
        RectF win = new RectF(lerp(from.left, s.left, v), lerp(from.top, s.top, v),
                lerp(from.right, s.right, v), lerp(from.bottom, s.bottom, v));
        if ("1".equals(variant)) win.offset(0, -(float) Math.sin(v * Math.PI) * s.height() * 0.08f);
        if ("3".equals(variant)) {
            mPaint.setColor(LoxyDesign.withAlpha(Color.BLACK, 0.4f * v));
            c.drawRect(s, mPaint);
        }
        float radius = lerp(icon.width() * 0.3f, s.width() * 0.14f, Math.min(1f, Math.max(0f, v)));
        if (win.width() > 1 && win.height() > 1) {
            mPaint.setColor(mBg);
            if ("8".equals(variant)) mPaint.setAlpha(Math.round(255 * Math.min(1f, Math.max(0f, v))));
            squircle(c, win, radius, mPaint);
            mPaint.setAlpha(255);
            if ("7".equals(variant)) {
                // digital grid reveal
                mPaint.setColor(mAccent);
                int n = 6;
                for (int i = 0; i < n * n; i++) {
                    float cellX = win.width() / n, cellY = win.height() / n;
                    float a = Math.max(0f, Math.min(1f, v * 2f - (i % n + i / n) / (2f * n)));
                    mPaint.setAlpha(Math.round(80 * (1f - a)));
                    c.drawRect(win.left + cellX * (i % n), win.top + cellY * (i / n),
                            win.left + cellX * (i % n + 1) - mD, win.top + cellY * (i / n + 1) - mD,
                            mPaint);
                }
                mPaint.setAlpha(255);
            }
            if (sIcons != null && !sIcons.isEmpty()) {
                float is = Math.min(win.width(), win.height()) * 0.28f;
                drawIcon(c, new RectF(win.centerX() - is / 2f, win.centerY() - is / 2f,
                        win.centerX() + is / 2f, win.centerY() + is / 2f), sIcons.get(0));
            }
        }
        drawScreenOffTest(c, s);
        c.restoreToCount(save);
    }

    private void drawScreenOffTest(Canvas c, RectF screen) {
        if (mTest <= 0.001f) return;
        float t = mTest;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.BLACK);
        switch (mScreenOff) {
            case "crt": {
                float half = screen.height() / 2f * (1f - Math.min(1f, t * 1.4f)) + mD;
                float halfW = screen.width() / 2f * (t > 0.7f ? 1f - (t - 0.7f) / 0.3f : 1f);
                c.drawRect(screen.left, screen.top, screen.right, screen.centerY() - half, p);
                c.drawRect(screen.left, screen.centerY() + half, screen.right, screen.bottom, p);
                c.drawRect(screen.left, screen.top, screen.centerX() - halfW, screen.bottom, p);
                c.drawRect(screen.centerX() + halfW, screen.top, screen.right, screen.bottom, p);
                break;
            }
            case "sweep":
                c.drawRect(screen.left, screen.top, screen.right,
                        screen.top + screen.height() * t, p);
                break;
            case "crystal":
            case "notch": {
                float cy = "notch".equals(mScreenOff) ? screen.top + 8 * mD : screen.centerY();
                float r = (float) Math.hypot(screen.width(), screen.height()) * (1f - t);
                Path hole = new Path();
                hole.addCircle(screen.centerX(), cy, Math.max(0f, r), Path.Direction.CW);
                hole.setFillType(Path.FillType.INVERSE_WINDING);
                c.drawPath(hole, p);
                break;
            }
            case "off":
                break;
            default:
                p.setAlpha(Math.round(255 * t));
                c.drawRect(screen, p);
        }
    }

    /** Boot: the real boot animation frame; test = power-menu transition (crystal collapse). */
    private void drawBootPhone(Canvas c, float cx, float h) {
        RectF s = phone(c, cx, h);
        int save = clip(c, s);
        mPaint.setColor(Color.BLACK);
        c.drawRect(s, mPaint);
        Bitmap f = sBootFrame;
        if (f != null) {
            float sc = Math.min(s.width() / f.getWidth(), s.height() / f.getHeight());
            float bw = f.getWidth() * sc, bh = f.getHeight() * sc;
            c.drawBitmap(f, null, new RectF(s.centerX() - bw / 2f, s.centerY() - bh / 2f,
                    s.centerX() + bw / 2f, s.centerY() + bh / 2f), mPaint);
        }
        if (mTest > 0.001f && "crystal".equals(mPowerAnim)
                && ("loxy_page_boot".equals(mPage))) {
            // The UI collapses into the crystal: everything outside a shrinking circle goes dark.
            wallpaper(c, s, false);
            float r = (float) Math.hypot(s.width(), s.height()) * (1f - mTest) * 0.6f;
            Path hole = new Path();
            hole.addCircle(s.centerX(), s.centerY(), Math.max(0f, r), Path.Direction.CW);
            hole.setFillType(Path.FillType.INVERSE_WINDING);
            mPaint.setColor(Color.BLACK);
            c.drawPath(hole, mPaint);
        }
        c.restoreToCount(save);
    }

    /** "powered by android" length on a 0..1500 ms scale (the real setting). */
    private void drawBootTimeline(Canvas c, float cx, float h) {
        float w = getWidth() * 0.38f;
        RectF track = new RectF(cx - w / 2f, h * 0.5f - 6 * mD, cx + w / 2f, h * 0.5f + 6 * mD);
        mPaint.setColor(LoxyDesign.sliderInactive(getContext()));
        squircle(c, track, track.height() / 2f, mPaint);
        RectF fill = new RectF(track);
        fill.right = track.left + track.width() * Math.max(0.05f, mPbaMs / 1500f);
        mPaint.setColor(mAccent);
        squircle(c, fill, track.height() / 2f, mPaint);
        mText.setTypeface(typeface(600));
        mText.setTextSize(h * 0.08f);
        mText.setColor(LoxyDesign.textPrimary(getContext()));
        c.drawText(mPbaMs + " ms", cx, track.top - h * 0.06f, mText);
    }

    /** Weather effect over the real wallpaper (left: home, right: lock). */
    private void drawWeatherPhone(Canvas c, float cx, float h, boolean home) {
        RectF s = phone(c, cx, h);
        int save = clip(c, s);
        wallpaper(c, s, !home);
        long now = SystemClock.uptimeMillis() - mStart;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        switch (mWallEffect) {
            case "rain": {
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeWidth(Math.max(1f, mD * 0.8f));
                for (int i = 0; i < 40; i++) {
                    float seed = (float) (Math.sin(i * 91.7) * 0.5 + 0.5);
                    float speed = 0.35f + (i % 5) * 0.08f;
                    float x = s.left + seed * s.width();
                    float y = s.top + ((now * speed * mD / 3f + i * 53 * mD) % s.height());
                    p.setColor(LoxyDesign.withAlpha(Color.WHITE, 0.35f + 0.1f * (i % 3)));
                    c.drawLine(x, y, x - 1.5f * mD, y + 7 * mD, p);
                }
                break;
            }
            case "snow": {
                for (int i = 0; i < 46; i++) {
                    float seed = (float) (Math.sin(i * 57.3) * 0.5 + 0.5);
                    float speed = 0.05f + (i % 4) * 0.02f;
                    float y = s.top + ((now * speed * mD / 3f + i * 41 * mD) % s.height());
                    float x = s.left + seed * s.width()
                            + (float) Math.sin(now / 900.0 + i) * 4 * mD;
                    p.setColor(LoxyDesign.withAlpha(Color.WHITE, 0.85f));
                    c.drawCircle(x, y, (1f + (i % 3) * 0.6f) * mD, p);
                }
                break;
            }
            case "fog": {
                for (int i = 0; i < 3; i++) {
                    float x = s.left + ((now / (40f + i * 15f)) * mD % (s.width() * 2))
                            - s.width() * 0.5f;
                    float y = s.top + s.height() * (0.35f + 0.22f * i);
                    p.setShader(new RadialGradient(x, y, s.width() * 0.8f,
                            LoxyDesign.withAlpha(Color.WHITE, 0.35f), Color.TRANSPARENT,
                            Shader.TileMode.CLAMP));
                    c.drawRect(s, p);
                }
                break;
            }
            default:
                break;
        }
        if (home) {
            statusBar(c, s, Color.WHITE);
            drawHomeIconsOnly(c, s);
        } else {
            statusBar(c, s, Color.WHITE);
            drawLockClock(c, s, Color.WHITE, false);
        }
        c.restoreToCount(save);
    }

    /** Sound theme waveform and haptic profile. */
    private void drawSound(Canvas c, float w, float h) {
        Context ctx = getContext();
        RectF card = new RectF(10 * mD, 8 * mD, w - 10 * mD, h - 8 * mD);
        mPaint.setColor(LoxyDesign.card(ctx));
        squircle(c, card, LoxyDesign.RADIUS_CARD * mD, mPaint);
        float t = (SystemClock.uptimeMillis() - mStart) / 1000f;
        int text = LoxyDesign.textPrimary(ctx);
        mText.setTypeface(typeface(600));
        mText.setTextSize(13 * mD);
        mText.setColor(LoxyDesign.textSecondary(ctx));
        mText.setTextAlign(Paint.Align.LEFT);
        c.drawText(ctx.getString(R.string.loxy_preview_sound), card.left + 18 * mD,
                card.top + 26 * mD, mText);
        c.drawText(ctx.getString(R.string.loxy_preview_haptic), card.left + 18 * mD,
                card.centerY() + 22 * mD, mText);
        mText.setTextAlign(Paint.Align.CENTER);
        // waveform lane
        RectF lane = new RectF(card.left + 18 * mD, card.top + 36 * mD, card.right - 18 * mD,
                card.centerY() - 6 * mD);
        int bars = 48;
        float bw = lane.width() / bars;
        for (int i = 0; i < bars; i++) {
            float x = i / (float) bars;
            float amp;
            switch (mSoundTheme) {
                case "klasik":
                    amp = (float) (Math.exp(-x * 2.2) * Math.abs(Math.sin(x * 40)));
                    break;
                case "minimal":
                    amp = x < 0.25f ? (float) Math.sin(x / 0.25 * Math.PI) : 0.04f;
                    break;
                case "retro":
                    amp = ((int) (x * 12) % 2 == 0 ? 0.8f : 0.35f) * (x < 0.8f ? 1f : 0.2f);
                    break;
                default: // kristal: bell with a bright shimmer
                    amp = (float) (Math.exp(-x * 3.5) * (0.6 + 0.4 * Math.abs(Math.sin(x * 70
                            + t * 4))));
            }
            amp = Math.max(0.05f, Math.min(1f, amp));
            float bh = lane.height() * amp;
            mPaint.setColor(LoxyDesign.withAlpha(mAccent, 0.35f + 0.65f * amp));
            RectF r = new RectF(lane.left + bw * i + bw * 0.2f, lane.centerY() - bh / 2f,
                    lane.left + bw * (i + 1) - bw * 0.2f, lane.centerY() + bh / 2f);
            c.drawRoundRect(r, bw, bw, mPaint);
        }
        // haptic lane
        RectF hl = new RectF(card.left + 18 * mD, card.centerY() + 32 * mD, card.right - 18 * mD,
                card.bottom - 16 * mD);
        Path p = new Path();
        int steps = 120;
        for (int i = 0; i <= steps; i++) {
            float x = i / (float) steps;
            float y;
            switch (mHaptic) {
                case "mechanical":
                    y = (x * 8) % 1f < 0.12f ? 1f : 0f;
                    break;
                case "off":
                    y = 0f;
                    break;
                default:
                    y = (float) Math.pow(Math.sin(x * Math.PI * 3), 2) * 0.7f;
            }
            float px = hl.left + hl.width() * x, py = hl.bottom - hl.height() * y;
            if (i == 0) p.moveTo(px, py); else p.lineTo(px, py);
        }
        mStroke.setShader(null);
        mStroke.setColor("off".equals(mHaptic) ? LoxyDesign.withAlpha(text, 0.3f) : mAccent);
        mStroke.setStrokeWidth(2 * mD);
        mStroke.setStrokeJoin(Paint.Join.ROUND);
        c.drawPath(p, mStroke);
    }

    /** Keyboard in the selected theme with the key animation and trail. */
    private void drawKeyboard(Canvas c, float w, float h) {
        RectF kb = new RectF(10 * mD, 8 * mD, w - 10 * mD, h - 8 * mD);
        int save = c.save();
        mPath.reset();
        LoxySquircle.addRect(mPath, kb, LoxyDesign.RADIUS_CARD * mD, LoxySquircle.N_CARD);
        c.clipPath(mPath);
        int bg, key, keyText;
        int sysTheme = LoxyDesign.theme(getContext());
        String theme = mKbTheme;
        if ("auto".equals(theme)) {
            theme = sysTheme == LoxyDesign.THEME_LIGHT ? "light"
                    : sysTheme == LoxyDesign.THEME_EXTRA_DARK ? "amoled" : "dark";
        }
        switch (theme) {
            case "light":
                bg = LoxyDesign.BG[0]; key = LoxyDesign.CARD[0]; keyText = LoxyDesign.TEXT_PRIMARY[0];
                break;
            case "amoled":
                bg = LoxyDesign.BG[2]; key = LoxyDesign.CARD[2]; keyText = LoxyDesign.TEXT_PRIMARY[2];
                break;
            case "accent":
                bg = LoxyDesign.tint(LoxyDesign.BG[1], mAccent, 0.35f);
                key = LoxyDesign.tint(LoxyDesign.CARD[1], mAccent, 0.25f);
                keyText = Color.WHITE;
                break;
            case "loxy_glass":
                bg = Color.TRANSPARENT; key = LoxyDesign.withAlpha(Color.WHITE, 0.22f);
                keyText = Color.WHITE;
                break;
            case "aosp":
                bg = getContext().getColor(com.android.internal.R.color.materialColorSurfaceContainer);
                key = getContext().getColor(com.android.internal.R.color.materialColorSurfaceBright);
                keyText = getContext().getColor(com.android.internal.R.color.materialColorOnSurface);
                break;
            default:
                bg = LoxyDesign.BG[1]; key = LoxyDesign.CARD[1]; keyText = LoxyDesign.TEXT_PRIMARY[1];
        }
        if ("loxy_glass".equals(theme)) {
            Bitmap b = sWall;
            if (b != null) drawCover(c, blurred(b, mGlassBlur), kb, 255);
            else wallpaper(c, kb, false);
            mPaint.setColor(LoxyDesign.withAlpha(LoxyDesign.CARD[1], 0.35f));
            c.drawRect(kb, mPaint);
        } else {
            mPaint.setColor(bg);
            c.drawRect(kb, mPaint);
        }
        String[] rows = {"qwertyuıopğü", "asdfghjklşi", "zxcvbnmöç"};
        float gap = 4 * mD;
        float top = kb.top + 10 * mD;
        float keyH = (kb.height() - 20 * mD - gap * 3) / 4f;
        float keyW = (kb.width() - 12 * mD - gap * 11) / 12f;
        long now = SystemClock.uptimeMillis() - mStart;
        int active = (int) ((now / 700) % 30);
        float phase = (now % 700) / 700f;
        int k = 0;
        RectF activeKey = null;
        for (int r = 0; r < rows.length; r++) {
            String row = rows[r];
            float rowW = row.length() * keyW + (row.length() - 1) * gap;
            float x = kb.centerX() - rowW / 2f;
            float y = top + r * (keyH + gap);
            for (int i = 0; i < row.length(); i++, k++) {
                RectF kr = new RectF(x + i * (keyW + gap), y, x + i * (keyW + gap) + keyW,
                        y + keyH);
                if (k == active) activeKey = new RectF(kr);
                float pop = k == active && "pop".equals(mKbAnim)
                        ? (float) Math.sin(phase * Math.PI) * 0.18f : 0f;
                RectF dr = new RectF(kr);
                dr.inset(-kr.width() * pop / 2f, -kr.height() * pop / 2f);
                mPaint.setColor(k == active && !"none".equals(mKbAnim)
                        ? LoxyDesign.tint(key, mAccent, 0.5f * (1f - phase)) : key);
                squircle(c, dr, keyW * 0.28f, mPaint);
                mText.setTypeface(typeface(500));
                mText.setTextSize(keyH * 0.42f);
                mText.setColor(keyText);
                c.drawText(String.valueOf(row.charAt(i)), dr.centerX(),
                        dr.centerY() + keyH * 0.15f, mText);
            }
        }
        // space bar
        RectF space = new RectF(kb.centerX() - kb.width() * 0.25f, top + 3 * (keyH + gap),
                kb.centerX() + kb.width() * 0.25f, top + 3 * (keyH + gap) + keyH);
        mPaint.setColor(key);
        squircle(c, space, keyW * 0.28f, mPaint);
        if (activeKey != null) {
            if ("ripple".equals(mKbAnim)) {
                mStroke.setShader(null);
                mStroke.setColor(LoxyDesign.withAlpha(mAccent, 1f - phase));
                mStroke.setStrokeWidth(2 * mD);
                c.drawCircle(activeKey.centerX(), activeKey.centerY(), keyW * (0.5f + phase * 1.5f),
                        mStroke);
            } else if ("particles".equals(mKbAnim)) {
                for (int i = 0; i < 8; i++) {
                    double a = i * Math.PI / 4 + 0.3;
                    float d = keyW * (0.3f + phase * 1.4f);
                    mPaint.setColor(LoxyDesign.withAlpha(mAccent, 1f - phase));
                    c.drawCircle(activeKey.centerX() + (float) Math.cos(a) * d,
                            activeKey.centerY() + (float) Math.sin(a) * d, 1.6f * mD, mPaint);
                }
            }
        }
        if (mKbTrail) {
            Path trail = new Path();
            float tt = (now % 2600) / 2600f;
            for (int i = 0; i <= 40; i++) {
                float x = i / 40f * tt;
                float px = kb.left + kb.width() * (0.1f + 0.8f * x);
                float py = top + keyH * 1.5f + (float) Math.sin(x * 9) * keyH;
                if (i == 0) trail.moveTo(px, py); else trail.lineTo(px, py);
            }
            mStroke.setColor(LoxyDesign.withAlpha(mAccent, 0.85f));
            mStroke.setStrokeWidth(3 * mD);
            mStroke.setStrokeCap(Paint.Cap.ROUND);
            c.drawPath(trail, mStroke);
        }
        c.restoreToCount(save);
    }

    /** Performance: glass blur / tint sample and the quality tier in use. */
    private void drawPerformance(Canvas c, float w, float h) {
        RectF s = phone(c, w * 0.30f, h);
        int save = clip(c, s);
        wallpaper(c, s, false);
        drawHomeIconsOnly(c, s);
        RectF g = new RectF(s.left + s.width() * 0.08f, s.top + s.height() * 0.38f,
                s.right - s.width() * 0.08f, s.top + s.height() * 0.78f);
        glass(c, s, g, s.width() * 0.12f, LoxyMaterial.GLASS, false);
        statusBar(c, s, Color.WHITE);
        c.restoreToCount(save);
        // Quality tiers: ultra .. performance; the active one is filled.
        float cx = w * 0.70f;
        String[] tiers = {"ultra", "high", "balanced", "performance"};
        int active = "auto".equals(mQuality) ? mQualityTier : java.util.Arrays.asList(tiers)
                .indexOf(mQuality);
        float bw = getWidth() * 0.06f, gap = bw * 0.6f;
        float total = 4 * bw + 3 * gap;
        for (int i = 0; i < 4; i++) {
            float bh = h * (0.62f - 0.11f * i);
            RectF b = new RectF(cx - total / 2f + i * (bw + gap), h * 0.82f - bh,
                    cx - total / 2f + i * (bw + gap) + bw, h * 0.82f);
            mPaint.setColor(i == active ? mAccent : LoxyDesign.sliderInactive(getContext()));
            squircle(c, b, bw / 2f, mPaint);
        }
    }

    // ------------------------------------------------------------------ icons
    private void drawIcon(Canvas c, RectF r, AppIcon icon) {
        if (icon == null || icon.full == null) return;
        Path shape = shapePath(r);
        int save = c.save();
        c.clipPath(shape);
        Paint p = mPaint;
        p.setShader(null);
        switch (mIconRecolor) {
            case "mono": {
                p.setColor(LoxyDesign.tint(LoxyDesign.CARD[mThemeIdx], mAccent, 0.18f));
                c.drawRect(r, p);
                if (icon.mono != null) {
                    p.setColorFilter(new PorterDuffColorFilter(mAccent, PorterDuff.Mode.SRC_IN));
                    c.drawBitmap(icon.mono, null, r, p);
                } else {
                    p.setColorFilter(duotone(mAccent, mAccent));
                    c.drawBitmap(icon.full, null, r, p);
                }
                p.setColorFilter(null);
                break;
            }
            case "duotone":
                p.setColorFilter(duotone(LoxyDesign.tint(Color.BLACK, mAccent, 0.55f),
                        LoxyDesign.tint(Color.WHITE, mAccent, 0.35f)));
                c.drawBitmap(icon.full, null, r, p);
                p.setColorFilter(null);
                break;
            case "glass":
                p.setColor(LoxyDesign.withAlpha(Color.WHITE, 0.18f));
                c.drawRect(r, p);
                p.setAlpha(150);
                c.drawBitmap(icon.full, null, r, p);
                p.setAlpha(255);
                mStroke.setShader(null);
                mStroke.setColor(LoxyDesign.withAlpha(Color.WHITE, 0.6f));
                mStroke.setStrokeWidth(Math.max(1f, r.width() * 0.03f));
                c.drawPath(shape, mStroke);
                break;
            default:
                c.drawBitmap(icon.full, null, r, p);
        }
        c.restoreToCount(save);
    }

    private static ColorMatrixColorFilter duotone(int dark, int light) {
        float dr = Color.red(dark), dg = Color.green(dark), db = Color.blue(dark);
        float lr = Color.red(light) - dr, lg = Color.green(light) - dg,
                lb = Color.blue(light) - db;
        float a = 0.299f / 255f, b = 0.587f / 255f, cc = 0.114f / 255f;
        return new ColorMatrixColorFilter(new ColorMatrix(new float[] {
                lr * a, lr * b, lr * cc, 0, dr,
                lg * a, lg * b, lg * cc, 0, dg,
                lb * a, lb * b, lb * cc, 0, db,
                0, 0, 0, 1, 0}));
    }

    private Path shapePath(RectF r) {
        if (mShape.indexOf('.') >= 0) return LoxyIconRenderer.shapePath(r, mShape);
        Path p = new Path();
        float w = r.width();
        switch (mShape) {
            case "circle":
                p.addOval(r, Path.Direction.CW);
                break;
            case "rounded":
                p.addRoundRect(r, w * 0.2f, w * 0.2f, Path.Direction.CW);
                break;
            case "teardrop": {
                float rad = w / 2f, small = w * 0.12f;
                p.addRoundRect(r, new float[] {rad, rad, rad, rad, small, small, rad, rad},
                        Path.Direction.CW);
                break;
            }
            case "hexagon": {
                for (int i = 0; i < 6; i++) {
                    double a = Math.toRadians(60 * i - 90);
                    float x = r.centerX() + (float) Math.cos(a) * w * 0.52f;
                    float y = r.centerY() + (float) Math.sin(a) * w * 0.52f;
                    if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
                }
                p.close();
                break;
            }
            case "pebble":
                LoxySquircle.addRect(p, r, w / 2f, 2.6f);
                break;
            default:
                LoxySquircle.addRect(p, r, w / 2f, LoxySquircle.N_ICON);
        }
        return p;
    }

    private Drawable appIcon(String component) {
        try {
            PackageManager pm = getContext().getPackageManager();
            String pkg = component.contains("/") ? component.substring(0, component.indexOf('/'))
                    : component;
            return pm.getApplicationIcon(pkg);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ assets
    private void ensureAssets() {
        synchronized (LOCK) {
            if (sIcons != null) return;
            if (!sWaiting.contains(this)) sWaiting.add(this);
            if (sLoading) return;
            sLoading = true;
        }
        final Context app = getContext().getApplicationContext();
        final int iconPx = Math.round(56 * mD);
        new Thread(() -> {
            List<AppIcon> icons = loadIcons(app, iconPx);
            loadWallpapers(app);
            loadBootFrame();
            synchronized (LOCK) {
                sIcons = icons;
                sLoading = false;
                for (LoxyPreviewView v : sWaiting) v.postInvalidate();
                sWaiting.clear();
            }
        }, "LoxyPreviewAssets").start();
    }

    private static List<AppIcon> loadIcons(Context ctx, int px) {
        List<AppIcon> out = new ArrayList<>();
        try {
            PackageManager pm = ctx.getPackageManager();
            Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> list = pm.queryIntentActivities(main, 0);
            final Collator col = Collator.getInstance(Locale.getDefault());
            List<Object[]> labelled = new ArrayList<>();
            for (ResolveInfo ri : list) {
                labelled.add(new Object[] {ri.loadLabel(pm).toString(), ri});
            }
            labelled.sort((a, b) -> col.compare((String) a[0], (String) b[0]));
            for (Object[] o : labelled) {
                if (out.size() >= 28) break;
                ResolveInfo ri = (ResolveInfo) o[1];
                Drawable d = ri.loadIcon(pm);
                if (d == null) continue;
                AppIcon ai = new AppIcon();
                ai.label = (String) o[0];
                ai.full = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(ai.full);
                if (d instanceof AdaptiveIconDrawable) {
                    AdaptiveIconDrawable a = (AdaptiveIconDrawable) d;
                    int ext = px / 4;
                    if (a.getBackground() != null) {
                        a.getBackground().setBounds(-ext, -ext, px + ext, px + ext);
                        a.getBackground().draw(c);
                    }
                    if (a.getForeground() != null) {
                        a.getForeground().setBounds(-ext, -ext, px + ext, px + ext);
                        a.getForeground().draw(c);
                    }
                    Drawable mono = a.getMonochrome();
                    if (mono != null) {
                        ai.mono = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
                        mono.setBounds(-ext, -ext, px + ext, px + ext);
                        mono.draw(new Canvas(ai.mono));
                    }
                } else {
                    c.drawColor(Color.WHITE);
                    int in = px / 7;
                    d.setBounds(in, in, px - in, px - in);
                    d.draw(c);
                }
                out.add(ai);
            }
        } catch (RuntimeException ignored) {
            // no icons: scenes draw without them
        }
        return out;
    }

    private static void loadWallpapers(Context ctx) {
        WallpaperManager wm = WallpaperManager.getInstance(ctx);
        try {
            WallpaperColors wc = wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM);
            if (wc != null) {
                int p = wc.getPrimaryColor().toArgb();
                int s = wc.getSecondaryColor() != null ? wc.getSecondaryColor().toArgb() : p;
                sWallColors = new int[] {p, s};
            }
        } catch (RuntimeException ignored) {
            // colours unavailable
        }
        sWall = scaledWallpaper(wm, WallpaperManager.FLAG_SYSTEM);
        sLockWall = scaledWallpaper(wm, WallpaperManager.FLAG_LOCK);
    }

    private static Bitmap scaledWallpaper(WallpaperManager wm, int which) {
        try {
            Drawable d = wm.getDrawable(which);
            if (d == null) return null;
            int iw = Math.max(1, d.getIntrinsicWidth()), ih = Math.max(1, d.getIntrinsicHeight());
            float sc = Math.min(1f, 640f / ih);
            int w = Math.max(1, Math.round(iw * sc)), h = Math.max(1, Math.round(ih * sc));
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, w, h);
            d.draw(new Canvas(b));
            return b;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static void loadBootFrame() {
        java.io.File custom = new java.io.File("/data/misc/bootanim/loxy/bootanimation.zip");
        java.io.File zf = custom.canRead() ? custom
                : new java.io.File("/product/media/bootanimation.zip");
        if (!zf.canRead()) return;
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(zf)) {
            List<String> names = new ArrayList<>();
            java.util.Enumeration<? extends java.util.zip.ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
                String n = en.nextElement().getName();
                if (n.endsWith(".png") || n.endsWith(".jpg")) names.add(n);
            }
            if (names.isEmpty()) return;
            Collections.sort(names);
            String pick = names.get(Math.min(names.size() - 1, names.size() * 2 / 3));
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inSampleSize = 2;
            sBootFrame = android.graphics.BitmapFactory.decodeStream(
                    zip.getInputStream(zip.getEntry(pick)), null, o);
        } catch (java.io.IOException | RuntimeException ignored) {
            // no frame: black screen
        }
    }

    // ------------------------------------------------------------------ live data
    private void readLiveData() {
        Intent b = getContext().registerReceiver(null,
                new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b != null) {
            int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = Math.max(1, b.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
            mBattery = level < 0 ? -1 : level * 100 / scale;
            int st = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            mCharging = st == BatteryManager.BATTERY_STATUS_CHARGING
                    || st == BatteryManager.BATTERY_STATUS_FULL;
        }
        AudioManager am = getContext().getSystemService(AudioManager.class);
        if (am != null) {
            int max = Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
            mMusicVolume = am.getStreamVolume(AudioManager.STREAM_MUSIC) / (float) max;
        }
    }

    private void sampleNetwork() {
        long rx = TrafficStats.getTotalRxBytes(), tx = TrafficStats.getTotalTxBytes();
        long now = SystemClock.uptimeMillis();
        if (mLastRx >= 0 && now > mLastNetAt && rx >= 0 && tx >= 0) {
            float sec = (now - mLastNetAt) / 1000f;
            mRxRate = (long) ((rx - mLastRx) / sec);
            mTxRate = (long) ((tx - mLastTx) / sec);
        }
        mLastRx = rx;
        mLastTx = tx;
        mLastNetAt = now;
    }

    private float brightnessFraction() {
        int v = Settings.System.getInt(getContext().getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS, 128);
        return Math.max(0.05f, Math.min(1f, v / 255f));
    }

    private static String rate(long bytesPerSec) {
        if (bytesPerSec < 1024) return Math.max(0, bytesPerSec) + " B/s";
        if (bytesPerSec < 1024 * 1024) return (bytesPerSec / 1024) + " KB/s";
        return String.format(Locale.getDefault(), "%.1f MB/s", bytesPerSec / 1048576f);
    }

    private String time(boolean seconds) {
        boolean h24 = DateFormat.is24HourFormat(getContext());
        String pattern = h24 ? (seconds ? "HH:mm:ss" : "HH:mm") : (seconds ? "h:mm:ss" : "h:mm");
        return DateFormat.format(pattern, new Date()).toString();
    }

    private String date() {
        String p = DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEdMMMM");
        return DateFormat.format(p, new Date()).toString();
    }

    // ------------------------------------------------------------------ values
    private String str(ContentResolver cr, String key, String def) {
        Object v = mStaged.get(key);
        if (v != null) return String.valueOf(v);
        if (key.startsWith("loxy_v_")) return def;
        return LoxyKeys.getString(cr, key, def);
    }

    private int num(ContentResolver cr, String key, int def) {
        Object v = mStaged.get(key);
        if (v instanceof Integer) return (Integer) v;
        if (v instanceof String) {
            try {
                return Integer.parseInt((String) v);
            } catch (NumberFormatException ignored) {
                // fall through
            }
        }
        try {
            return LoxyKeys.getInt(cr, key, def);
        } catch (RuntimeException e) {
            return def;
        }
    }

    private boolean bool(ContentResolver cr, String key, boolean def) {
        Object v = mStaged.get(key);
        if (v instanceof Boolean) return (Boolean) v;
        return LoxyKeys.getBool(cr, key, def);
    }

    private int material(ContentResolver cr, String surface) {
        String key = LoxyKeys.MATERIAL_PREFIX + surface;
        Object v = mStaged.get(key);
        if (v != null) {
            try {
                return Integer.parseInt(String.valueOf(v));
            } catch (NumberFormatException ignored) {
                // fall through
            }
        }
        return LoxyMaterial.get(cr, surface);
    }

    private int readAccent(ContentResolver cr) {
        Object staged = mStaged.get(LoxySecureDataStore.V_ACCENT);
        if (staged == null) staged = mStaged.get("loxy_v_accent_hex");
        if (staged != null) {
            int c = LoxyDesign.parseAccent(String.valueOf(staged));
            if (c != 0) return c;
        }
        return LoxyDesign.accent(getContext());
    }

    private static JSONObject overlayJson(ContentResolver cr) {
        String raw = Settings.Secure.getString(cr,
                Settings.Secure.THEME_CUSTOMIZATION_OVERLAY_PACKAGES);
        try {
            return TextUtils.isEmpty(raw) ? new JSONObject() : new JSONObject(raw);
        } catch (org.json.JSONException e) {
            return new JSONObject();
        }
    }

    /** Font family the overlay package sets (read from the overlay itself). */
    private String fontFamilyOf(String pkg) {
        if (TextUtils.isEmpty(pkg) || "default".equals(pkg)) return null;
        try {
            Resources r = getContext().getPackageManager().getResourcesForApplication(pkg);
            int id = r.getIdentifier("config_bodyFontFamily", "string", pkg);
            return id != 0 ? r.getString(id) : null;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return null;
        }
    }

    private Typeface typeface(int weight) {
        Typeface base = mFontFamily != null ? Typeface.create(mFontFamily, Typeface.NORMAL)
                : Typeface.DEFAULT;
        return Typeface.create(base, weight, false);
    }

    private static String firstLedFrame(String raw) {
        try {
            JSONArray arr = new JSONArray(raw == null ? "[]" : raw);
            return arr.length() > 0 ? arr.getString(0) : null;
        } catch (org.json.JSONException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ helpers
    private void squircle(Canvas c, RectF r, float radius, Paint p) {
        mPath.reset();
        LoxySquircle.addRect(mPath, r, radius, LoxySquircle.N_CARD);
        c.drawPath(mPath, p);
    }

    private void bar(Canvas c, float x, float y, float w, float h) {
        mR.set(x, y, x + w, y + h);
        c.drawRoundRect(mR, h / 2f, h / 2f, mPaint);
    }

    private String ellipsize(String s, float max) {
        if (s == null) return "";
        if (mText.measureText(s) <= max) return s;
        String e = "…";
        int n = s.length();
        while (n > 1 && mText.measureText(s, 0, n) + mText.measureText(e) > max) n--;
        return s.substring(0, n) + e;
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float luminance(int c) {
        return (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f;
    }

    // 3 x 5 dot-matrix digits for the "Nokta matris" clock / AOD.
    private static final String[] DOTS = {
            "111101101101111", "010110010010111", "111001111100111", "111001111001111",
            "101101111001001", "111100111001111", "111100111101111", "111001001001001",
            "111101111101111", "111101111001111"};

    private float dotTextWidth(String s, float dot) {
        float w = 0;
        for (int i = 0; i < s.length(); i++) {
            w += (s.charAt(i) == ':' ? 1.5f : 4f) * dot * 1.25f;
        }
        return w;
    }

    private void drawDotText(Canvas c, String s, float x, float y, float dot, int color) {
        mPaint.setColor(color);
        float step = dot * 1.25f;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == ':') {
                c.drawCircle(x + step * 0.5f, y + step * 1.5f, dot * 0.45f, mPaint);
                c.drawCircle(x + step * 0.5f, y + step * 3.5f, dot * 0.45f, mPaint);
                x += step * 1.5f;
                continue;
            }
            if (ch < '0' || ch > '9') {
                x += step * 4f;
                continue;
            }
            String g = DOTS[ch - '0'];
            for (int k = 0; k < 15; k++) {
                if (g.charAt(k) == '1') {
                    c.drawCircle(x + step * (k % 3 + 0.5f), y + step * (k / 3 + 0.5f),
                            dot * 0.45f, mPaint);
                }
            }
            x += step * 4f;
        }
    }
}
