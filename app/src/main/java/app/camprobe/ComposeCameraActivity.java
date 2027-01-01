package app.camprobe;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedDispatcher;
import androidx.activity.OnBackPressedDispatcherOwner;
import androidx.activity.ViewTreeOnBackPressedDispatcherOwner;
import androidx.compose.ui.platform.ComposeView;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LifecycleRegistry;
import androidx.lifecycle.ViewTreeLifecycleOwner;
import androidx.savedstate.SavedStateRegistry;
import androidx.savedstate.SavedStateRegistryController;
import androidx.savedstate.SavedStateRegistryOwner;
import androidx.savedstate.ViewTreeSavedStateRegistryOwner;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import app.thyme108.compose.BuildConfig;
import app.thyme108.compose.CameraShellHostKt;
import app.thyme108.compose.bridge.NativeCameraBridge;

/**
 * Phase 2 Compose camera host.
 *
 * Extends the unmodified Camera2 engine (LegacyActivity, package app.camprobe) and replaces the
 * old browser page with a full-screen transparent ComposeView.  No legacy web types exist in
 * this class or anywhere in the repository.
 */
public class ComposeCameraActivity extends LegacyActivity implements LifecycleOwner, SavedStateRegistryOwner, OnBackPressedDispatcherOwner {
    private static final String TAG = "THYME108_COMPOSE";

    /**
     * v0.5.4 bottom Thyme plate: independent Java View (splash track, never MotionScheme).
     * Draws the 10.5sp+10px italic serif wordmark with a warm-white LinearGradient highlight
     * that travels across glyphs and outer glow via a reusable Matrix.  The shimmer animator
     * is owned by this view and is started/stopped strictly by ComposeCameraActivity only
     * while the plate is visible, unobstructed and the activity is resumed.
     */
    private static final class FlowingPlateView extends View {
        static final long SHIMMER_PERIOD_MS = 4200L;
        private static final int BASE_COLOR = 0xFFE2DEDA;
        private static final int HIGHLIGHT_COLOR = 0xFFFFFCF5;
        private static final int GLOW_BASE_COLOR = 0x66F5F5F7;
        private static final int GLOW_WARM_COLOR = 0xCCFFF0D6;
        private final String text = "Thyme";
        private final Paint paint;
        private final float textPx, glowRadiusPx, bandWidth;
        private final int pad;
        private final float measuredWidth, measuredHeight, textX, baselineY;
        private final float inkLeft, inkTop, inkRight, inkBottom;
        private final LinearGradient gradient;
        private final Matrix gradientMatrix = new Matrix();
        private static final long SHIMMER_FRAME_MS = 80L; // 12.5 fps is ample for a soft 4.2 s gradient sweep
        private final android.os.Handler shimmerHandler = new android.os.Handler(android.os.Looper.getMainLooper());
        private boolean shimmerRunning = false;
        private long shimmerStartMs = 0L;
        private final Runnable shimmerTick = new Runnable() {
            @Override public void run() {
                if (!shimmerRunning) return;
                long elapsed = android.os.SystemClock.elapsedRealtime() - shimmerStartMs;
                float p = (elapsed % SHIMMER_PERIOD_MS) / (float) SHIMMER_PERIOD_MS;
                applyPhase(p);
                invalidate();
                if (shimmerRunning) shimmerHandler.postDelayed(this, SHIMMER_FRAME_MS);
            }
        };
        private float phase = 0f;
        private boolean shimmerEnabled = true;

        FlowingPlateView(Context context) {
            super(context);
            setWillNotDraw(false);
            float density = getResources().getDisplayMetrics().density;
            glowRadiusPx = SPLASH_PLATE_GLOW_RADIUS_DP * density;
            pad = Math.round(SPLASH_PLATE_GLOW_PAD_DP * density);
            textPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, SPLASH_PLATE_SP, getResources().getDisplayMetrics()) + SPLASH_PLATE_EXTRA_PX;
            paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
            paint.setTypeface(Typeface.create("serif", Typeface.ITALIC));
            paint.setTextSize(textPx);
            paint.setLetterSpacing(SPLASH_PLATE_TRACKING);
            paint.setTextAlign(Paint.Align.LEFT);
            paint.setColor(BASE_COLOR);
            paint.setShadowLayer(glowRadiusPx, 0f, 0f, GLOW_BASE_COLOR);
            measuredWidth = paint.measureText(text);
            Paint.FontMetrics fm = paint.getFontMetrics();
            measuredHeight = fm.descent - fm.ascent;
            int baseW = (int) Math.ceil(measuredWidth), baseH = (int) Math.ceil(measuredHeight);
            textX = pad + (baseW - measuredWidth) * 0.5f;
            baselineY = pad + (baseH - measuredHeight) * 0.5f - fm.ascent;
            Rect ink = new Rect();
            paint.getTextBounds(text, 0, text.length(), ink);
            inkLeft = textX + ink.left; inkTop = baselineY + ink.top;
            inkRight = textX + ink.right; inkBottom = baselineY + ink.bottom;
            bandWidth = Math.max(1f, (inkRight - inkLeft) * 0.62f);
            gradient = new LinearGradient(0f, 0f, bandWidth, 0f,
                    new int[]{BASE_COLOR, BASE_COLOR, HIGHLIGHT_COLOR, BASE_COLOR, BASE_COLOR},
                    new float[]{0f, .22f, .50f, .78f, 1f}, Shader.TileMode.CLAMP);
            paint.setShader(gradient);
            applyPhase(0f);
        }

        float getInkLeft() { return inkLeft; }
        float getInkTop() { return inkTop; }
        float getInkRight() { return inkRight; }
        float getInkBottom() { return inkBottom; }
        float getInkWidth() { return Math.max(1f, inkRight - inkLeft); }
        float getInkHeight() { return Math.max(1f, inkBottom - inkTop); }
        float getInkCenterX() { return (inkLeft + inkRight) * 0.5f; }
        float getInkCenterY() { return (inkTop + inkBottom) * 0.5f; }

        private static int blendArgb(int a, int b, float t) {
            float u = Math.max(0f, Math.min(1f, t));
            int aa = Color.alpha(a), ar = Color.red(a), ag = Color.green(a), ab = Color.blue(a);
            int ba = Color.alpha(b), br = Color.red(b), bg = Color.green(b), bb = Color.blue(b);
            return Color.argb(Math.round(aa + (ba - aa) * u), Math.round(ar + (br - ar) * u), Math.round(ag + (bg - ag) * u), Math.round(ab + (bb - ab) * u));
        }

        private void applyPhase(float p) {
            phase = p;
            float tx = inkLeft - bandWidth + ((inkRight - inkLeft) + bandWidth) * p;
            gradientMatrix.setTranslate(tx, 0f);
            gradient.setLocalMatrix(gradientMatrix);
            // Subtle warm lift of the outer glow as the highlight crosses the wordmark.
            float bell = (float) Math.pow(Math.sin(Math.PI * Math.max(0f, Math.min(1f, p))), 2.0);
            paint.setShadowLayer(glowRadiusPx, 0f, 0f, blendArgb(GLOW_BASE_COLOR, GLOW_WARM_COLOR, bell));
        }

        @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int desiredW = (int) Math.ceil(measuredWidth) + 2 * pad;
            int desiredH = (int) Math.ceil(measuredHeight) + 2 * pad;
            setMeasuredDimension(resolveSize(desiredW, widthMeasureSpec), resolveSize(desiredH, heightMeasureSpec));
        }

        @Override protected void onDraw(Canvas canvas) {
            canvas.drawText(text, textX, baselineY, paint);
        }

        void setShimmerEnabled(boolean on) {
            shimmerEnabled = on;
            if (!on) stopShimmer();
        }
        boolean isShimmerEnabled() { return shimmerEnabled; }
        boolean isShimmerRunning() { return shimmerRunning; }

        void startShimmer() {
            if (!shimmerEnabled || shimmerRunning) return;
            shimmerRunning = true;
            shimmerStartMs = android.os.SystemClock.elapsedRealtime();
            shimmerHandler.removeCallbacks(shimmerTick);
            shimmerHandler.post(shimmerTick);
        }

        void stopShimmer() {
            shimmerRunning = false;
            shimmerHandler.removeCallbacks(shimmerTick);
            applyPhase(0f);
            invalidate();
        }

        @Override protected void onDetachedFromWindow() {
            stopShimmer();
            super.onDetachedFromWindow();
        }
    }

    private final OnBackPressedDispatcher backPressedDispatcher = new OnBackPressedDispatcher();
    private final Map<String, Field> fields = new HashMap<>();
    private final LifecycleRegistry lifecycleRegistry = new LifecycleRegistry(this);
    private final SavedStateRegistryController savedStateRegistryController = SavedStateRegistryController.create(this);
    private NativeCameraBridge cameraBridge;
    private ThymeMcpBridgeServer mcpBridgeServer;
    private View previewView;
    private AnalysisOverlayView analysisView;
    private boolean quickReviewVisible = false;
    private long thumbRefreshSeq = 0L;
    private String cachedVersionName = "";
    private static boolean composeSplashShown = false;

    // ===== Phase 4.5: complete v0.9.36 cold-start splash — independent Java View block. =====
    // Two full-screen layers: pure-black + icon backdrop below, transparent wordmark above.
    // Every timing constant is the original v0.9.36 View number; none of them use, or may
    // use, the Compose MotionScheme tokens (the splash is its own independent track).
    private static final long SPLASH_BG_MAX_MS = 2500L;
    private static final long SPLASH_ICON_EXIT_MS = 340L;
    private static final long SPLASH_ICON_MS = 600L;
    private static final String SPLASH_SPEED_KEY = "splash_speed_tier";
    private static final String SPLASH_SPEED_DEFAULT = "medium";
    private static final long SPLASH_FLY_MS = 480L;
    private static final float SPLASH_FLY_TRIGGER_MIN_PROGRESS = 0.80f;
    private static final float SPLASH_FLY_ALPHA_FADE_START = 0.982f;
    private static final float SPLASH_FLY_ALPHA_FADE_END = 0.9955f;
    private static final float SPLASH_RING_INVERT_BACKDROP_SWITCH = 0.55f;
    private static final float SPLASH_RING_WHITE_EDGE_RATIO = 0.975f;
    private static final long SPLASH_PLATE_FADE_MS = 150L;
    private static final float SPLASH_PLATE_ALPHA = 0.44f;
    private static final float SPLASH_PLATE_SP = 10.5f;
    private static final float SPLASH_PLATE_EXTRA_PX = 10f;
    private static final float SPLASH_PLATE_TRACKING = 0.14f;
    private static final int SPLASH_PLATE_COLOR = 0xFFF5F5F7;
    private static final float SPLASH_PLATE_GLOW_RADIUS_DP = 6f;
    private static final float SPLASH_PLATE_GLOW_PAD_DP = 8f;
    private static final int SPLASH_PLATE_GLOW_COLOR = 0x66F5F5F7;
    private static final long SPLASH_OVERLAY_POLL_MS = 72L;

    private FrameLayout splashBackdropLayer, splashWordmarkLayer;
    private ImageView splashIcon;
    private ThymeSplashWordmarkView splashWordmark;
    private FlowingPlateView splashPlate;
    private boolean splashShimmerEnabled = true;
    private String splashSpeedTier = SPLASH_SPEED_DEFAULT;
    private long splashWordDelayMs = 150L;
    private long splashBgMinMs = 1200L;
    private long splashBgFadeMs = 520L;
    private long splashWordTotalMs = 1650L;
    private boolean splashActive = false;
    private boolean splashBgActive = false, splashBgFading = false, splashBgGone = false;
    private boolean splashIconGone = false;
    private float splashBackdropAlpha = 1f;
    private boolean splashCamGate = false, splashCamLogged = false, splashComposeLogged = false;
    private String splashCamReason = "", splashBgReason = "";
    private long splashCreateElapsed = 0L;
    private long splashShowAtRealtime = 0L;
    private long splashWordStartAtRealtime = 0L;
    private long splashWordCompleteAtRealtime = 0L;
    private long splashWordCompleteElapsed = -1L;
    private long splashWordWriteMs = 0L;
    private long splashWordDurationMs = 0L;
    private long splashWordPlannedDelayMs = 0L;
    private long splashWordFlyStartAtRealtime = 0L;
    private long splashWordLandedElapsed = -1L;
    private float splashFlyStartProgress = -1f;
    private boolean splashWordmarkDone = false, splashWordFlyStarted = false;
    private boolean splashWordLanded = false, splashWordSettled = false;
    private boolean splashFlightLayerHeld = false;
    private boolean splashRingCrossActive = false;
    private boolean splashFlyTriggerReached = false;
    private float splashLastFlyRaw = 0f, splashLastFlyPos = 0f, splashLastFlyScale = 0f;
    private Runnable splashStartWordRunnable;
    private boolean composeFirstFrameReady = false;
    private final android.os.Handler splashHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private AnimatorSet splashIntroAnim;
    private ValueAnimator splashBgFadeAnim, splashIconExitAnim, splashWordFlyAnim, splashPlateFadeAnim;
    private float splashWordmarkInitialTy = 0f;
    private boolean splashWordPositioned = false;
    private boolean splashAnchorReady = false, splashFlightTargetLocked = false;
    private float splashAnchorX = 0f, splashAnchorY = 0f;
    private float splashRingBottom = 0f, splashSafeBottom = 0f, splashNavBottom = 0f;
    private float splashRingCenterX = 0f, splashRingCenterY = 0f, splashRingRadius = 0f;
    private float splashRingRectLeft = 0f, splashRingRectTop = 0f, splashRingRectRight = 0f, splashRingRectBottom = 0f;
    private float splashRingRectWidth = 0f, splashRingRectHeight = 0f;
    private boolean splashRingGeometryReady = false;
    private String splashAnchorSource = "";
    private RectF splashFlyFromRect = null, splashFlyToRect = null;
    private float splashFlyScaleX = 1f, splashFlyScaleY = 1f;
    private float splashFlyBaseTx = 0f, splashFlyBaseTy = 0f;
    private float splashLastInkTargetX = 0f, splashLastInkTargetY = 0f;
    private float splashLastInkFinalX = 0f, splashLastInkFinalY = 0f;
    private float splashLastInkErrX = 0f, splashLastInkErrY = 0f;
    private boolean splashUiResumed = false;
    private boolean splashComposeBlocked = false;
    private String splashComposeReason = "";
    private boolean splashPlateHidden = false;
    private float splashPlateTargetAlpha = 0f;
    private float splashPlateTextPx = 0f;
    private final PathInterpolator splashFlyPosInterp = new PathInterpolator(0.05f, 0.70f, 0.10f, 1.0f);
    private final PathInterpolator splashFlyScaleInterp = new PathInterpolator(0.08f, 0.70f, 0.12f, 1.0f);

    // Fields that belonged to the deleted Web UI host, kept as inert defaults for the snapshot contract.
    private volatile boolean tripodWaitingStable = false;
    private volatile long tripodWaitElapsedMs = 0L;
    private static final long TRIPOD_TIMEOUT_MS = 6000L;
    private static final long TRIPOD_STABLE_MS = 400L;
    private volatile boolean gyroAvailable = false, gyroWarn = false;
    private volatile boolean gyroRegistered = false;
    private volatile double gyroRate = 0.0, gyroRaw = 0.0, gyroThreshold = 0.0, gyroShutterMs = 0.0;
    private volatile long gyroCallbackCount = 0L;
    // v0.5.6: real TYPE_GYROSCOPE handshake monitor. K=0.0002 rad is the angular displacement
    // budget per exposure; omega_safe = K / shutterSeconds, with 35% clear hysteresis.
    private static final int GYRO_WINDOW = 5;
    private static final double GYRO_THRESHOLD_K = 0.0002;
    private static final double GYRO_CLEAR_FACTOR = 0.65;
    private static final long GYRO_CLEAR_DWELL_MS = 1200L;
    private static final long GYRO_MIN_SHUTTER_NS = 125_000L;      // 1/8000 s, fastest app stop
    private static final long GYRO_MAX_SHUTTER_NS = 600_000_000L;  // 0.6 s, verified slow limit
    private static final long GYRO_FALLBACK_SHUTTER_NS = 33_333_333L;
    private android.hardware.SensorManager gyroManager;
    private android.hardware.Sensor gyroSensor;
    private boolean gyroActivityResumed = false;
    private long gyroLastCallbackAt = 0L, gyroLastLogAt = 0L, gyroBelowClearSinceMs = -1L, lastHandshakeHapticAt = -100000L;
    private final double[] gyroWindow = new double[GYRO_WINDOW];
    private int gyroWindowIndex = 0, gyroWindowCount = 0;
    // v0.5.6: MF loupe snapshot bridge. The legacy sampler owns loupeA/B under
    // PREVIEW_BITMAP_LEASE; we only copy the 96x96 centre ROI into a tiny independent
    // snapshot while holding that same lease. Snapshots are never recycled explicitly, so
    // RenderThread can never sample a freed bitmap; dropping references is GC-managed.
    private static final int LOUPE_SNAPSHOT_LEFT = 384, LOUPE_SNAPSHOT_TOP = 528, LOUPE_SNAPSHOT_SIZE = 96;
    private final Object loupeSnapshotLock = new Object();
    private Bitmap loupeSnapshotCache = null;
    private int loupeSnapshotSeq = -1;
    private volatile Runnable loupeStateListener = null;
    private volatile int safPresetSeq = 0;
    private volatile String safPresetResult = "";
    private volatile String safPresetState = "idle";
    private volatile int safCubeSeq = 0;
    private volatile String safCubeResult = "";
    private volatile String safCubeState = "idle";
    private volatile boolean levelRegistered = false;
    private volatile boolean levelReady = false;
    private volatile float levelGx = 0f, levelGy = 0f, levelGz = 0f;
    // DEBUG-only deterministic gravity override, written exclusively by the guarded command
    // channel below. Release builds compile out both the writes and the reads.
    private volatile boolean levelFakeActive = false;
    private volatile float levelFakeGx = 0f, levelFakeGy = 1f, levelFakeGz = 0f;
    private volatile long captureSavedSeq = 0L;
    private volatile long latestMediaId = 0L;
    private android.hardware.SensorManager levelSensorManager;
    private android.hardware.Sensor levelRotationSensor;
    private android.hardware.Sensor levelFallbackSensor;
    // v0.5.3: level sampling at 60 Hz (16.666 ms). The low-pass coefficient is time-based:
    // alpha(dt) = 1 - exp(-dt / tau), tau = 334 ms. The old 0.18 at SENSOR_DELAY_UI
    // (15 Hz, dt = 66.7 ms) corresponds to tau = -dt / ln(1 - 0.18) ~= 334 ms; at 60 Hz
    // (dt = 16.7 ms) the equivalent alpha is 1 - exp(-16.7 / 334) ~= 0.049, keeping the same
    // physical smoothing time constant instead of over-damping at 4x the sample rate.
    private static final float LEVEL_TAU_MS = 334f;
    private volatile long levelLastSampleNs = 0L;
    private volatile long levelSampleCount = 0L;
    private volatile long levelSampleIntervalNs = 0L;
    // v0.5.3: diagnostic-only sensor-rate window. It is maintained with plain field writes
    // inside the callback (no allocation, no locks) and is never part of any UI snapshot.
    private volatile long levelRateWinStartNs = 0L;
    private volatile long levelRateWinCount = 0L;
    private volatile float levelRateHz = 0f;
    private final android.hardware.SensorEventListener levelListener = new android.hardware.SensorEventListener() {
        @Override public void onSensorChanged(android.hardware.SensorEvent event) {
            try {
                float gx, gy, gz;
                if (event.sensor.getType() == android.hardware.Sensor.TYPE_ROTATION_VECTOR) {
                    float[] R = new float[9];
                    android.hardware.SensorManager.getRotationMatrixFromVector(R, event.values);
                    gx = R[6]; gy = R[7]; gz = R[8];
                } else {
                    float n = (float) Math.sqrt(event.values[0] * event.values[0] + event.values[1] * event.values[1] + event.values[2] * event.values[2]);
                    if (n < 0.1f) return; gx = event.values[0] / n; gy = event.values[1] / n; gz = event.values[2] / n;
                }
                long now = android.os.SystemClock.elapsedRealtimeNanos();
                float a;
                if (!levelReady || levelLastSampleNs == 0L) {
                    a = 1f;
                } else {
                    long dtNs = now - levelLastSampleNs;
                    if (dtNs <= 0L || dtNs > 500_000_000L) dtNs = 16_666_667L;
                    levelSampleIntervalNs = dtNs;
                    float dtMs = dtNs / 1_000_000f;
                    a = (float) (1.0 - Math.exp(-dtMs / LEVEL_TAU_MS));
                    a = Math.max(0.01f, Math.min(1f, a));
                }
                levelLastSampleNs = now;
                levelSampleCount++;
                if (levelRateWinStartNs == 0L) {
                    levelRateWinStartNs = now;
                    levelRateWinCount = 1L;
                } else {
                    levelRateWinCount++;
                    long winNs = now - levelRateWinStartNs;
                    if (winNs >= 500_000_000L) {
                        levelRateHz = levelRateWinCount * 1_000_000_000f / winNs;
                        levelRateWinStartNs = now;
                        levelRateWinCount = 0L;
                    }
                }
                levelGx += (gx - levelGx) * a; levelGy += (gy - levelGy) * a; levelGz += (gz - levelGz) * a;
                levelReady = true;
            } catch (Throwable ignored) {}
        }
        @Override public void onAccuracyChanged(android.hardware.Sensor sensor, int accuracy) {}
    };
    private void startLevelSensorIfEnabled() {
        try {
            if (!p0().getBoolean("level_enabled", false)) { stopLevelSensor(); return; }
            if (levelSensorManager == null) levelSensorManager = (android.hardware.SensorManager) getSystemService(SENSOR_SERVICE);
            if (levelSensorManager == null) return;
            if (levelRotationSensor == null) levelRotationSensor = levelSensorManager.getDefaultSensor(android.hardware.Sensor.TYPE_ROTATION_VECTOR);
            if (levelFallbackSensor == null) levelFallbackSensor = levelSensorManager.getDefaultSensor(android.hardware.Sensor.TYPE_GRAVITY);
            if (levelFallbackSensor == null) levelFallbackSensor = levelSensorManager.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER);
            android.hardware.Sensor use = levelRotationSensor != null ? levelRotationSensor : levelFallbackSensor;
            if (use == null) return;
            if (!levelRegistered) {
                levelReady = false;
                levelLastSampleNs = 0L;
                levelSampleCount = 0L;
                levelSampleIntervalNs = 0L;
                levelRateWinStartNs = 0L;
                levelRateWinCount = 0L;
                levelRateHz = 0f;
                boolean ok = false;
                try {
                    ok = levelSensorManager.registerListener(levelListener, use, 16_666);
                } catch (Throwable ignored) {}
                if (!ok) {
                    // Device rejects custom microsecond periods: fall back to SENSOR_DELAY_GAME.
                    ok = levelSensorManager.registerListener(levelListener, use, android.hardware.SensorManager.SENSOR_DELAY_GAME);
                    Log.i(TAG, "LEVEL_SENSOR custom 16666us rejected, fallback SENSOR_DELAY_GAME ok=" + ok);
                } else {
                    Log.i(TAG, "LEVEL_SENSOR registered 16666us ok=true");
                }
                levelRegistered = ok;
            }
        } catch (Throwable t) { Log.w(TAG, "level start " + t); }
    }
    private void stopLevelSensor() {
        try { if (levelSensorManager != null && levelRegistered) levelSensorManager.unregisterListener(levelListener); } catch (Throwable ignored) {}
        levelRegistered = false; levelReady = false;
    }
    public float levelGxLive() { return BuildConfig.DEBUG && levelFakeActive ? levelFakeGx : levelGx; }
    public float levelGyLive() { return BuildConfig.DEBUG && levelFakeActive ? levelFakeGy : levelGy; }
    public float levelGzLive() { return BuildConfig.DEBUG && levelFakeActive ? levelFakeGz : levelGz; }
    public boolean levelReadyLive() { return BuildConfig.DEBUG && levelFakeActive || levelReady; }
    /** v0.5.3 diagnostics: sensor callback count, windowed delivery rate (Hz) and registration state. */
    public long levelSampleCount() { return levelSampleCount; }
    public float levelRateHz() { return levelRateHz; }
    public boolean levelRegisteredLive() { return levelRegistered; }

    // ===== v0.5.6 B1#15: real gyroscope handshake warning =====
    private final android.hardware.SensorEventListener gyroListener = new android.hardware.SensorEventListener() {
        @Override public void onSensorChanged(android.hardware.SensorEvent event) {
            if (!gyroRegistered || event == null || event.sensor == null || event.sensor.getType() != android.hardware.Sensor.TYPE_GYROSCOPE) return;
            try {
                if (event.values == null || event.values.length < 3) return;
                double x = event.values[0], y = event.values[1], z = event.values[2];
                double raw = Math.sqrt(x * x + y * y + z * z);
                if (!Double.isFinite(raw)) raw = 0.0;
                gyroRaw = raw;
                gyroWindow[gyroWindowIndex] = raw;
                gyroWindowIndex = (gyroWindowIndex + 1) % GYRO_WINDOW;
                if (gyroWindowCount < GYRO_WINDOW) gyroWindowCount++;
                double sum = 0.0;
                for (int i = 0; i < gyroWindowCount; i++) sum += gyroWindow[i];
                gyroRate = gyroWindowCount > 0 ? sum / gyroWindowCount : 0.0;
                gyroCallbackCount++;
                long now = SystemClock.elapsedRealtime();
                gyroLastCallbackAt = now;
                long expNs = currentGyroShutterNs();
                gyroShutterMs = expNs / 1_000_000.0;
                double shutterSec = expNs / 1_000_000_000.0;
                double threshold = shutterSec > 0.0 ? GYRO_THRESHOLD_K / shutterSec : 0.0;
                gyroThreshold = Double.isFinite(threshold) && threshold > 0.0 ? threshold : 0.0;
                boolean previewActive = false;
                try {
                    long previewAt = ((Number) getVal("previewResultLastAt")).longValue();
                    previewActive = gyroActivityResumed && getBool("activityResumed") && !getBool("busy")
                            && !getBool("b2Active") && !getBool("captureCallActive")
                            && getInt("cameraState") == 3 && previewAt > 0L && gyroLastCallbackAt - previewAt < 800L;
                } catch (Throwable ignored) {}
                boolean warningEnabled = false;
                try { warningEnabled = getBool("handshakeWarningEnabled"); } catch (Throwable ignored) {}
                boolean before = gyroWarn;
                if (!previewActive || gyroThreshold <= 0.0 || !warningEnabled) {
                    gyroWarn = false;
                    gyroBelowClearSinceMs = -1L;
                } else if (!gyroWarn) {
                    gyroBelowClearSinceMs = -1L;
                    if (gyroRate >= gyroThreshold) gyroWarn = true;
                } else if (gyroRate <= gyroThreshold * GYRO_CLEAR_FACTOR) {
                    // Keep the chip steady through short rate dips while the hand is still moving:
                    // exit hysteresis must hold continuously for 1.2 s before clearing the warning.
                    if (gyroBelowClearSinceMs < 0L) gyroBelowClearSinceMs = now;
                    if (now - gyroBelowClearSinceMs >= GYRO_CLEAR_DWELL_MS) {
                        gyroWarn = false;
                        gyroBelowClearSinceMs = -1L;
                    }
                } else {
                    gyroBelowClearSinceMs = -1L;
                }
                // One crisp tick per warning episode; a 6 s guard also absorbs brief hysteresis re-crossings.
                if (!before && gyroWarn && previewActive && now - lastHandshakeHapticAt >= 6000L) {
                    lastHandshakeHapticAt = now;
                    hapticHandshakeWarning();
                }
                if (before != gyroWarn || now - gyroLastLogAt >= 500L) {
                    gyroLastLogAt = now;
                    logGyroWarn("sample", previewActive ? "preview" : "not_preview");
                }
            } catch (Throwable t) { Log.w(TAG, "GYRO_WARN handler " + t); }
        }
        @Override public void onAccuracyChanged(android.hardware.Sensor sensor, int accuracy) {}
    };

    /** Actual preview exposure in ns, with requested/manual fallbacks and safe range guards. */
    private long currentGyroShutterNs() {
        long exp = 0L;
        try {
            exp = ((Number) getVal("lastPreviewActualExpNs")).longValue();
            if (exp <= 0L) exp = ((Number) getVal("previewReqExpNs")).longValue();
            if (exp <= 0L) exp = ((Number) getVal("manualShutterNs")).longValue();
        } catch (Throwable ignored) { exp = 0L; }
        if (exp <= 0L) exp = GYRO_FALLBACK_SHUTTER_NS;
        return Math.max(GYRO_MIN_SHUTTER_NS, Math.min(GYRO_MAX_SHUTTER_NS, exp));
    }

    private void logGyroWarn(String state, String detail) {
        boolean hs = false, tripod = false;
        try { hs = getBool("handshakeWarningEnabled"); } catch (Throwable ignored) {}
        try { tripod = p0().getBoolean(ThymeSettings.PREF_TRIPOD_STABILITY_TRIGGER, false); } catch (Throwable ignored) {}
        long belowForMs = gyroBelowClearSinceMs >= 0L ? Math.max(0L, SystemClock.elapsedRealtime() - gyroBelowClearSinceMs) : 0L;
        String line = String.format(Locale.US,
                "GYRO_WARN state=%s detail=%s available=%s registered=%s rawRadS=%.5f rateRadS=%.5f window=%d samples=%d shutterMs=%.3f thresholdRadS=%.5f triggered=%s callbacks=%d handshakeEnabled=%s tripodEnabled=%s k=%.4f clearFactor=%.2f clearDwellMs=%d belowForMs=%d resumed=%s",
                state, detail, gyroAvailable, gyroRegistered, gyroRaw, gyroRate, GYRO_WINDOW, gyroWindowCount,
                gyroShutterMs, gyroThreshold, gyroWarn, gyroCallbackCount, hs, tripod, GYRO_THRESHOLD_K, GYRO_CLEAR_FACTOR, GYRO_CLEAR_DWELL_MS, belowForMs, gyroActivityResumed);
        ThymeLogger.event("GYRO_WARN", line);
    }

    /** Registers TYPE_GYROSCOPE only while resumed and at least one gyro consumer is enabled. */
    private void startGyroIfEnabled() {
        try {
            if (!gyroActivityResumed) { stopGyro("not_resumed"); return; }
            boolean hs = getBool("handshakeWarningEnabled");
            boolean wanted = hs || p0().getBoolean(ThymeSettings.PREF_TRIPOD_STABILITY_TRIGGER, false);
            if (!wanted) { stopGyro("disabled"); return; }
            if (gyroRegistered) return;
            if (gyroManager == null) gyroManager = (android.hardware.SensorManager) getSystemService(SENSOR_SERVICE);
            if (gyroManager == null) { gyroAvailable = false; gyroWarn = false; logGyroWarn("unavailable", "no_sensor_manager"); return; }
            if (gyroSensor == null) gyroSensor = gyroManager.getDefaultSensor(android.hardware.Sensor.TYPE_GYROSCOPE);
            if (gyroSensor == null) { gyroAvailable = false; gyroWarn = false; logGyroWarn("unavailable", "no_gyroscope"); return; }
            gyroAvailable = true;
            gyroWindowIndex = 0; gyroWindowCount = 0; gyroRate = 0.0; gyroRaw = 0.0; gyroWarn = false; gyroLastLogAt = 0L; gyroBelowClearSinceMs = -1L;
            gyroRegistered = gyroManager.registerListener(gyroListener, gyroSensor, android.hardware.SensorManager.SENSOR_DELAY_UI);
            if (!gyroRegistered) { gyroWarn = false; logGyroWarn("unavailable", "register_failed"); return; }
            logGyroWarn("register", "resumed_enabled");
        } catch (Throwable t) {
            gyroRegistered = false; gyroWarn = false; Log.w(TAG, "GYRO_WARN start " + t);
        }
    }

    private void stopGyro(String reason) {
        boolean was = gyroRegistered;
        try { if (gyroRegistered && gyroManager != null) gyroManager.unregisterListener(gyroListener); }
        catch (Throwable t) { Log.w(TAG, "GYRO_WARN stop " + t); }
        gyroRegistered = false;
        gyroWarn = false;
        gyroBelowClearSinceMs = -1L;
        if (was) logGyroWarn("unregister", reason);
        gyroWindowIndex = 0;
        gyroWindowCount = 0;
        gyroRate = 0.0; gyroRaw = 0.0; gyroThreshold = 0.0; gyroShutterMs = 0.0;
    }

    private void syncGyroRegistration(String reason) {
        try {
            boolean hs = getBool("handshakeWarningEnabled");
            boolean wanted = hs || p0().getBoolean(ThymeSettings.PREF_TRIPOD_STABILITY_TRIGGER, false);
            if (!hs) { gyroWarn = false; gyroBelowClearSinceMs = -1L; }
            if (wanted && gyroActivityResumed) startGyroIfEnabled();
            else stopGyro(reason);
        } catch (Throwable t) { Log.w(TAG, "GYRO_WARN sync " + t); }
    }

    @Override public Lifecycle getLifecycle() { return lifecycleRegistry; }
    @Override public SavedStateRegistry getSavedStateRegistry() { return savedStateRegistryController.getSavedStateRegistry(); }
    @Override public OnBackPressedDispatcher getOnBackPressedDispatcher() { return backPressedDispatcher; }

    @Override public void onBackPressed() {
        // Phase 4.5: Compose BackHandler first (settings -> drawer -> raw menu -> ruler).
        if (backPressedDispatcher.hasEnabledCallbacks()) { backPressedDispatcher.onBackPressed(); return; }
        super.onBackPressed();
    }

    @Override protected void onCreate(Bundle b) {
        savedStateRegistryController.performRestore(b);
        super.onCreate(b);
        applyImmersiveFullscreen();
        try { cachedVersionName = String.valueOf(getPackageManager().getPackageInfo(getPackageName(), 0).versionName); } catch (Throwable ignored) { cachedVersionName = ""; }
        loadSplashSpeedTierFromPrefs();
        lifecycleRegistry.setCurrentState(Lifecycle.State.CREATED);
        cameraBridge = new NativeCameraBridge(this);
        attachComposeShell();
        maybeShowComposeSplash(b == null);
        try {
            gyroManager = (android.hardware.SensorManager) getSystemService(SENSOR_SERVICE);
            gyroSensor = gyroManager == null ? null : gyroManager.getDefaultSensor(android.hardware.Sensor.TYPE_GYROSCOPE);
            gyroAvailable = gyroSensor != null;
        } catch (Throwable t) { gyroManager = null; gyroSensor = null; gyroAvailable = false; Log.w(TAG, "GYRO_WARN probe " + t); }
        if (BuildConfig.DEBUG) maybeStartMcpBridge();
    }

    /**
     * Unified immersive policy for the Compose shell. Re-applied on create, resume and every
     * window-focus gain because transient bars / dialogs can drop the old legacy flags.
     */
    private void applyImmersiveFullscreen() {
        android.view.Window window = getWindow();
        if (window == null) return;
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            android.view.WindowManager.LayoutParams lp = window.getAttributes();
            lp.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            window.setAttributes(lp);
        }
        WindowCompat.setDecorFitsSystemWindows(window, false);
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(window, window.getDecorView());
        if (controller != null) {
            controller.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            controller.hide(WindowInsetsCompat.Type.statusBars());
            controller.hide(WindowInsetsCompat.Type.navigationBars());
        }
    }

    // ===== Phase 4.5: full v0.9.36 cold-start splash (independent Java View block) =====

    private int splashDp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static String normalizeSplashSpeedTier(String tier) {
        return "fast".equals(tier) || "slow".equals(tier) ? tier : SPLASH_SPEED_DEFAULT;
    }

    private void loadSplashSpeedTierFromPrefs() {
        String stored = SPLASH_SPEED_DEFAULT;
        try { stored = getSharedPreferences("thyme108_prefs", MODE_PRIVATE).getString(SPLASH_SPEED_KEY, SPLASH_SPEED_DEFAULT); } catch (Throwable ignored) {}
        applySplashSpeedTier(normalizeSplashSpeedTier(stored));
    }

    private void applySplashSpeedTier(String tier) {
        splashSpeedTier = normalizeSplashSpeedTier(tier);
        if ("fast".equals(splashSpeedTier)) {
            splashWordDelayMs = 120L; splashBgMinMs = 1100L; splashBgFadeMs = 500L; splashWordTotalMs = 1500L;
        } else if ("slow".equals(splashSpeedTier)) {
            splashWordDelayMs = 200L; splashBgMinMs = 1400L; splashBgFadeMs = 550L; splashWordTotalMs = 2080L;
        } else {
            splashSpeedTier = "medium";
            splashWordDelayMs = 150L; splashBgMinMs = 1200L; splashBgFadeMs = 520L; splashWordTotalMs = 1650L;
        }
    }

    /** Compensate the system animator_duration_scale (1.5 on the test handset) so every
     *  backdrop, wordmark, flight and plate animation is measured in real milliseconds. */
    private long splashFrameworkDuration(long realMs) {
        float scale = ValueAnimator.getDurationScale();
        return scale > 0.01f ? Math.max(1L, Math.round(realMs / scale)) : Math.max(1L, realMs);
    }

    /** Two independent full-screen layers: black+icon below, transparent wordmark above. */
    private void showColdSplash(long createElapsed) {
        splashCreateElapsed = createElapsed;
        if (previewView != null) previewView.setAlpha(0f);
        ViewGroup content = (ViewGroup) findViewById(android.R.id.content);

        splashBackdropLayer = new FrameLayout(this);
        splashBackdropLayer.setBackgroundColor(Color.BLACK);
        splashBackdropLayer.setClickable(true);
        splashBackdropLayer.setFocusable(true);
        splashBackdropLayer.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {} });
        splashBackdropLayer.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, android.view.MotionEvent event) { return true; }
        });

        splashWordmark = new ThymeSplashWordmarkView(this);
        splashWordmark.configureSpeedTier(splashSpeedTier);
        splashWordmark.setClickable(false);
        splashWordmark.setFocusable(false);
        splashWordmark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int unspec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        splashWordmark.measure(unspec, unspec);
        int wordHeight = splashWordmark.getMeasuredHeight();

        LinearLayout brand = new LinearLayout(this);
        brand.setOrientation(LinearLayout.VERTICAL);
        brand.setGravity(Gravity.CENTER_HORIZONTAL);
        brand.setTranslationY(-splashDp(32f));
        splashIcon = new ImageView(this);
        int splashIconRes = getResources().getIdentifier("ic_thyme_splash", "drawable", getPackageName());
        if (splashIconRes != 0) splashIcon.setImageResource(splashIconRes);
        splashIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        splashIcon.setAlpha(0f);
        splashIcon.setScaleX(0.92f);
        splashIcon.setScaleY(0.92f);
        splashIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        brand.addView(splashIcon, new LinearLayout.LayoutParams(splashDp(168f), splashDp(168f)));
        splashIcon.setTranslationY(splashDp(ThymeSplashWordmarkView.OVERFLOW_Y_DP));
        View slotSpacer = new View(this);
        LinearLayout.LayoutParams slotLp = new LinearLayout.LayoutParams(1, wordHeight);
        slotLp.topMargin = splashDp(18f);
        brand.addView(slotSpacer, slotLp);
        splashBackdropLayer.addView(brand, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        splashWordmarkLayer = new FrameLayout(this);
        splashWordmarkLayer.setBackgroundColor(Color.TRANSPARENT);
        splashWordmarkLayer.setClickable(false);
        splashWordmarkLayer.setFocusable(false);
        splashWordmarkLayer.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        splashWordmarkLayer.addView(splashWordmark, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        splashPlate = new FlowingPlateView(this);
        splashPlateTextPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, SPLASH_PLATE_SP, getResources().getDisplayMetrics()) + SPLASH_PLATE_EXTRA_PX;
        splashPlate.setAlpha(0f);
        splashPlate.setClickable(false);
        splashPlate.setFocusable(false);
        splashPlate.setLongClickable(false);
        splashPlate.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        splashWordmarkLayer.addView(splashPlate, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        content.addView(splashBackdropLayer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        content.addView(splashWordmarkLayer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        splashWordmarkLayer.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                if (r - l <= 0 || b - t <= 0) return;
                positionSplashWordmarkInitial();
                if (splashAnchorReady) positionSplashPlateAtAnchor("layout");
            }
        });

        splashActive = true;
        splashBgActive = true;
        splashBgFading = false;
        splashBgGone = false;
        splashIconGone = false;
        splashBackdropAlpha = 1f;
        splashCamGate = false;
        splashCamLogged = false;
        splashComposeLogged = false;
        splashCamReason = "";
        splashBgReason = "";
        splashShowAtRealtime = SystemClock.elapsedRealtime();
        splashWordStartAtRealtime = 0L;
        splashWordCompleteAtRealtime = 0L;
        splashWordCompleteElapsed = -1L;
        splashWordWriteMs = 0L;
        splashWordDurationMs = splashWordTotalMs;
        splashWordPlannedDelayMs = 0L;
        splashWordFlyStartAtRealtime = 0L;
        splashWordLandedElapsed = -1L;
        splashFlyStartProgress = -1f;
        splashWordmarkDone = false;
        splashWordFlyStarted = false;
        splashWordLanded = false;
        splashWordSettled = false;
        splashFlightLayerHeld = false;
        splashRingCrossActive = false;
        splashFlyTriggerReached = false;
        splashLastFlyRaw = 0f;
        splashLastFlyPos = 0f;
        splashLastFlyScale = 0f;
        splashWordPositioned = false;
        splashWordmarkInitialTy = 0f;
        splashAnchorReady = false;
        splashFlightTargetLocked = false;
        splashAnchorSource = "";
        splashRingCenterX = 0f;
        splashRingCenterY = 0f;
        splashRingRadius = 0f;
        splashRingRectLeft = 0f;
        splashRingRectTop = 0f;
        splashRingRectRight = 0f;
        splashRingRectBottom = 0f;
        splashRingRectWidth = 0f;
        splashRingRectHeight = 0f;
        splashRingGeometryReady = false;
        splashFlyFromRect = null;
        splashFlyToRect = null;
        splashFlyScaleX = 1f;
        splashFlyScaleY = 1f;
        splashPlateHidden = false;
        splashPlateTargetAlpha = 0f;
        splashStartWordRunnable = null;
        Log.i(TAG, "SPLASH_STATE state=show elapsedMs=" + (SystemClock.elapsedRealtime() - splashCreateElapsed)
                + " cold=true layers=backdrop+wordmark speedTier=" + splashSpeedTier
                + " wordDelayMs=" + splashWordDelayMs + " bgMinMs=" + splashBgMinMs
                + " bgFadeMs=" + splashBgFadeMs + " plannedWriteMs=" + splashWordTotalMs);
        splashWordmarkLayer.post(new Runnable() {
            @Override public void run() {
                if (!splashActive) return;
                positionSplashWordmarkInitial();
                startSplashIntro();
                splashHandler.removeCallbacks(splashGatePoll);
                splashHandler.post(splashGatePoll);
            }
        });
    }

    /** Recreate the original v0.9.17 vertical wordmark center without sharing a parent. */
    private void positionSplashWordmarkInitial() {
        if (splashWordPositioned || splashWordmark == null || splashWordmarkLayer == null) return;
        int layerH = splashWordmarkLayer.getHeight();
        int wordH = splashWordmark.getMeasuredHeight();
        if (layerH <= 0 || wordH <= 0) return;
        int iconH = splashDp(168f), gap = splashDp(18f);
        int brandH = iconH + gap + wordH;
        float brandTop = (layerH - brandH) * 0.5f - splashDp(32f);
        float wordTop = brandTop + iconH + gap;
        float wantedCenterY = wordTop + wordH * 0.5f;
        splashWordmarkInitialTy = wantedCenterY - layerH * 0.5f;
        splashWordmark.setTranslationY(splashWordmarkInitialTy);
        splashWordPositioned = true;
    }

    private void startSplashIntro() {
        if (splashIntroAnim != null || splashIcon == null || splashWordmark == null) return;
        long iconDuration = splashFrameworkDuration(SPLASH_ICON_MS);
        ObjectAnimator iconAlpha = ObjectAnimator.ofFloat(splashIcon, View.ALPHA, 0f, 1f).setDuration(iconDuration);
        ObjectAnimator iconSx = ObjectAnimator.ofFloat(splashIcon, View.SCALE_X, 0.92f, 1f).setDuration(iconDuration);
        ObjectAnimator iconSy = ObjectAnimator.ofFloat(splashIcon, View.SCALE_Y, 0.92f, 1f).setDuration(iconDuration);
        DecelerateInterpolator dec = new DecelerateInterpolator(1.6f);
        for (ObjectAnimator a : new ObjectAnimator[]{iconAlpha, iconSx, iconSy}) a.setInterpolator(dec);
        splashIntroAnim = new AnimatorSet();
        splashIntroAnim.playTogether(iconAlpha, iconSx, iconSy);
        splashIntroAnim.start();
        scheduleSplashWordmark();
    }

    /** Tier-tuned show+delay and wall-clock write; background exit no longer trims it. */
    private void scheduleSplashWordmark() {
        long now = SystemClock.elapsedRealtime();
        long nowElapsed = now - splashCreateElapsed;
        long showElapsed = splashShowAtRealtime > 0L ? splashShowAtRealtime - splashCreateElapsed : nowElapsed;
        long desiredStartElapsed = showElapsed + splashWordDelayMs;
        long delayMs = Math.max(0L, desiredStartElapsed - nowElapsed);
        splashWordDurationMs = splashWordTotalMs;
        splashWordPlannedDelayMs = delayMs;
        final long plannedDurationMs = splashWordTotalMs;
        Runnable r = new Runnable() {
            @Override public void run() {
                splashStartWordRunnable = null;
                if (!splashActive || splashWordmark == null) return;
                splashWordmark.startWriting(plannedDurationMs, new ThymeSplashWordmarkView.WritingListener() {
                    @Override public void onWritingStart(long realtimeMs, long plannedMs) {
                        splashWordStartAtRealtime = realtimeMs;
                        long elapsed = realtimeMs - splashCreateElapsed;
                        Log.i(TAG, "SPLASH_STATE state=wordmarkStart elapsedMs=" + elapsed
                                + " writeMs=0 plannedWriteMs=" + plannedMs
                                + " delayFromShowMs=" + (realtimeMs - splashShowAtRealtime)
                                + " speedTier=" + splashSpeedTier + " wordDelayMs=" + splashWordDelayMs
                                + " bgFadeMs=" + splashBgFadeMs);
                    }
                    @Override public void onWritingProgress(long realtimeMs, float progress) {
                        if (splashWordFlyStarted || splashWordLanded) return;
                        if (!splashFlyTriggerReached && progress >= splashFlyTriggerProgress()) {
                            splashFlyTriggerReached = true;
                            maybeStartSynchronizedSplashExit(realtimeMs, progress);
                        }
                    }
                    @Override public void onWritingComplete(long realtimeMs, long writeMs) {
                        if (splashWordmarkDone) return;
                        splashWordCompleteAtRealtime = realtimeMs;
                        splashWordCompleteElapsed = realtimeMs - splashCreateElapsed;
                        splashWordWriteMs = writeMs;
                        splashWordmarkDone = true;
                        Log.i(TAG, "SPLASH_STATE state=wordmarkComplete elapsedMs=" + splashWordCompleteElapsed
                                + " writeMs=" + writeMs + " plannedWriteMs=" + plannedDurationMs
                                + " writeEndFromShowMs=" + (realtimeMs - splashShowAtRealtime)
                                + " speedTier=" + splashSpeedTier);
                        maybeFinishSplashSequence(realtimeMs);
                    }
                });
            }
        };
        splashStartWordRunnable = r;
        splashHandler.postDelayed(r, delayMs);
    }

    private final Runnable splashGatePoll = new Runnable() {
        @Override public void run() {
            if (!splashBgActive || splashBgFading) return;
            long elapsed = SystemClock.elapsedRealtime() - splashCreateElapsed;
            pollSplashCameraGate(elapsed);
            if (composeFirstFrameReady && splashCamGate && elapsed >= splashBgMinMs) {
                if (splashFlyTriggerReached && !splashWordFlyStarted) {
                    startSplashBgFade("ready", elapsed);
                    startSplashWordmarkFlight(SystemClock.elapsedRealtime(), splashWordmark.getProgress());
                    return;
                }
            } else if (elapsed >= SPLASH_BG_MAX_MS) {
                startSplashBgFade("timeout", elapsed);
                if (splashFlyTriggerReached && !splashWordFlyStarted) {
                    startSplashWordmarkFlight(SystemClock.elapsedRealtime(), splashWordmark.getProgress());
                }
                return;
            }
            splashHandler.postDelayed(this, 20L);
        }
    };

    /** v0.9.24: the backdrop exit and the short flight share one trigger frame. */
    private void maybeStartSynchronizedSplashExit(long realtimeMs, float progress) {
        if (!splashActive || !splashFlyTriggerReached || splashWordFlyStarted || splashWordLanded) return;
        long elapsed = realtimeMs - splashCreateElapsed;
        boolean ready = composeFirstFrameReady && splashCamGate && elapsed >= splashBgMinMs;
        if (ready) {
            startSplashBgFade("ready", elapsed);
            startSplashWordmarkFlight(realtimeMs, progress);
        } else if (elapsed >= SPLASH_BG_MAX_MS) {
            startSplashBgFade("timeout", elapsed);
            startSplashWordmarkFlight(realtimeMs, progress);
        }
    }

    private void pollSplashCameraGate(long elapsed) {
        if (splashCamGate) return;
        int frames = 0, state = -1;
        try {
            boolean granted = checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED;
            if (!granted) {
                splashCamGate = true; splashCamReason = "no_permission";
            } else {
                frames = getInt("previewResultFrames");
                state = getInt("cameraState");
                if (frames > 0) {
                    splashCamGate = true; splashCamReason = "ready";
                    if (previewView != null) previewView.setAlpha(1f);
                } else if (state == 4) {
                    splashCamGate = true; splashCamReason = "error";
                    if (previewView != null) previewView.setAlpha(1f);
                }
            }
            if (splashCamGate && !splashCamLogged) {
                splashCamLogged = true;
                Log.i(TAG, "SPLASH_STATE state=camFirstFrame elapsedMs=" + elapsed + " reason=" + splashCamReason + " frames=" + frames + " cameraState=" + state);
            }
        } catch (Throwable t) { Log.w(TAG, "SPLASH_STATE camGate probe failed " + t); }
    }

    /** Compose first-frame signal: replaces the old page double-rAF readiness probe. */
    public void onComposeFirstFrame(String source) {
        if (composeFirstFrameReady) return;
        composeFirstFrameReady = true;
        if (splashActive && !splashComposeLogged) {
            splashComposeLogged = true;
            long elapsed = SystemClock.elapsedRealtime() - splashCreateElapsed;
            Log.i(TAG, "SPLASH_STATE state=composeFirstFrame elapsedMs=" + elapsed + " source=" + source);
        }
        if (splashActive) startSplashOverlayPoll();
    }

    private void startSplashBgFade(String reason, long elapsed) {
        if (!splashBgActive || splashBgFading) return;
        splashBgFading = true;
        splashBgReason = reason;
        splashHandler.removeCallbacks(splashGatePoll);
        // Hotfix v0.4.2 alpha fallback: a timeout fade can start before the camera gate
        // ever saw a frame (showColdSplash left previewView at alpha 0f). Never fade the
        // backdrop away onto a transparent preview — force it visible for the reveal.
        if (previewView != null) previewView.setAlpha(1f);
        if (splashIntroAnim != null) {
            try { splashIntroAnim.cancel(); } catch (Throwable ignored) {}
            splashIntroAnim = null;
        }
        if (splashIcon != null) {
            splashIcon.setAlpha(1f); splashIcon.setScaleX(1f); splashIcon.setScaleY(1f);
        }
        Log.i(TAG, "SPLASH_STATE state=bgFadeStart elapsedMs=" + elapsed + " reason=" + reason
                + " composeFirstFrame=" + composeFirstFrameReady
                + " camGate=" + splashCamGate + " camReason=" + splashCamReason
                + " durationMs=" + splashBgFadeMs + " iconExitDurationMs=" + SPLASH_ICON_EXIT_MS
                + " speedTier=" + splashSpeedTier + " wordDelayMs=" + splashWordDelayMs
                + " bgFadeMs=" + splashBgFadeMs + " plannedWriteMs=" + splashWordTotalMs);
        final ValueAnimator a = ValueAnimator.ofFloat(1f, 0f);
        a.setDuration(splashFrameworkDuration(splashBgFadeMs));
        a.setInterpolator(new DecelerateInterpolator(1.3f));
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator animation) {
                if (splashBgFadeAnim != animation) return;
                float v = (Float) animation.getAnimatedValue();
                splashBackdropAlpha = v;
                if (splashBackdropLayer != null) splashBackdropLayer.setAlpha(v);
            }
        });
        a.addListener(new AnimatorListenerAdapter() {
            private boolean canceled = false;
            @Override public void onAnimationCancel(Animator animation) { canceled = true; }
            @Override public void onAnimationEnd(Animator animation) {
                if (canceled || splashBgFadeAnim != a) return;
                splashBgFadeAnim = null;
                finishSplashBgGone(splashBgReason, false);
            }
        });
        splashBgFadeAnim = a;
        a.start();
        startSplashIconExit();
    }

    /** v0.9.20 independent icon exit: 340ms real, alpha 1->0, scale 1.00->0.90. */
    private void startSplashIconExit() {
        if (splashIcon == null || splashIconGone) return;
        if (splashIconExitAnim != null) {
            try { splashIconExitAnim.removeAllUpdateListeners(); splashIconExitAnim.removeAllListeners(); splashIconExitAnim.cancel(); } catch (Throwable ignored) {}
            splashIconExitAnim = null;
        }
        final ValueAnimator ia = ValueAnimator.ofFloat(1f, 0f);
        ia.setDuration(splashFrameworkDuration(SPLASH_ICON_EXIT_MS));
        ia.setInterpolator(new DecelerateInterpolator(1.3f));
        ia.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator animation) {
                if (splashIconExitAnim != animation || splashIcon == null) return;
                float v = (Float) animation.getAnimatedValue();
                splashIcon.setAlpha(v);
                float s = 1f - 0.10f * (1f - v);
                splashIcon.setScaleX(s); splashIcon.setScaleY(s);
            }
        });
        ia.addListener(new AnimatorListenerAdapter() {
            private boolean canceled = false;
            @Override public void onAnimationCancel(Animator animation) { canceled = true; }
            @Override public void onAnimationEnd(Animator animation) {
                if (canceled || splashIconExitAnim != ia) return;
                splashIconExitAnim = null;
                if (splashIcon != null) { splashIcon.setAlpha(0f); splashIcon.setScaleX(0.90f); splashIcon.setScaleY(0.90f); }
                if (!splashIconGone) {
                    splashIconGone = true;
                    long endElapsed = splashCreateElapsed > 0L ? SystemClock.elapsedRealtime() - splashCreateElapsed : 0L;
                    Log.i(TAG, "SPLASH_STATE state=iconGone elapsedMs=" + endElapsed
                            + " durationMs=" + SPLASH_ICON_EXIT_MS
                            + String.format(Locale.US, " alpha=0.000 scale=0.900 backdropAlpha=%.4f", splashBackdropAlpha)
                            + " bgGone=" + splashBgGone);
                }
            }
        });
        splashIconExitAnim = ia;
        ia.start();
    }

    private void finishSplashBgGone(String reason, boolean lifecycleCleanup) {
        boolean wasOpen = !splashBgGone;
        // Hotfix v0.4.2 alpha fallback: splash gone always ends the alpha-0 window.
        if (previewView != null) previewView.setAlpha(1f);
        if (splashIconExitAnim != null) {
            try { splashIconExitAnim.removeAllUpdateListeners(); splashIconExitAnim.removeAllListeners(); splashIconExitAnim.cancel(); } catch (Throwable ignored) {}
            splashIconExitAnim = null;
        }
        splashBackdropAlpha = 0f;
        if (splashIcon != null) { splashIcon.setAlpha(0f); splashIcon.setScaleX(0.90f); splashIcon.setScaleY(0.90f); }
        if (splashBackdropLayer != null) {
            splashBackdropLayer.setAlpha(0f);
            splashBackdropLayer.setVisibility(View.GONE);
            splashBackdropLayer.setClickable(false);
            splashBackdropLayer.setFocusable(false);
            splashBackdropLayer.setOnTouchListener(null);
            splashBackdropLayer.setOnClickListener(null);
        }
        splashBgGone = true;
        splashBgActive = false;
        splashBgFading = false;
        if (wasOpen) {
            long elapsed = splashCreateElapsed > 0L ? SystemClock.elapsedRealtime() - splashCreateElapsed : 0L;
            Log.i(TAG, "SPLASH_STATE state=bgGone elapsedMs=" + elapsed + " reason=" + reason + " lifecycleCleanup=" + lifecycleCleanup
                    + " speedTier=" + splashSpeedTier + " wordDelayMs=" + splashWordDelayMs + " bgFadeMs=" + splashBgFadeMs + " plannedWriteMs=" + splashWordTotalMs);
            maybeFinishSplashSequence(SystemClock.elapsedRealtime());
        }
    }

    private void startSplashOverlayPoll() {
        if (splashWordmarkLayer == null) return;
        splashHandler.removeCallbacks(splashOverlayPoll);
        splashHandler.post(splashOverlayPoll);
    }

    /** Read-only native overlay poll: quickReviewRoot visibility joins the same plate avoidance. */
    private final Runnable splashOverlayPoll = new Runnable() {
        @Override public void run() {
            if (!splashUiResumed || splashWordmarkLayer == null || !composeFirstFrameReady) return;
            refreshSplashPlateVisibility("overlayPoll");
            splashHandler.postDelayed(this, SPLASH_OVERLAY_POLL_MS);
        }
    };

    /** Compose-side overlay visibility (drawerOpen/settingsOpen/rawMenuOpen/aebHud) entry. */
    public void setSplashUiBlocked(boolean blocked, String reason) {
        if (blocked == splashComposeBlocked && (reason == null || reason.equals(splashComposeReason))) return;
        splashComposeBlocked = blocked;
        splashComposeReason = blocked && reason != null ? reason : "";
        refreshSplashPlateVisibility("compose");
    }

    /** BottomControls measures the real ShutterButton outer-ring window RectF and safeBottom. */
    public void setSplashShutterRingGeometry(float left, float top, float right, float bottom, float safeBottom) {
        if (splashFlightTargetLocked) return;
        float centerX = (left + right) * 0.5f;
        float centerY = (top + bottom) * 0.5f;
        float width = Math.max(0f, right - left);
        float height = Math.max(0f, bottom - top);
        float radius = 0.25f * (width + height) * SPLASH_RING_WHITE_EDGE_RATIO;
        if (!(radius > 0f)) return;
        boolean changed = !splashRingGeometryReady
                || Math.abs(centerX - splashRingCenterX) > 0.05f
                || Math.abs(centerY - splashRingCenterY) > 0.05f
                || Math.abs(radius - splashRingRadius) > 0.05f;
        splashRingCenterX = centerX; splashRingCenterY = centerY; splashRingRadius = radius;
        splashRingRectLeft = left; splashRingRectTop = top; splashRingRectRight = right; splashRingRectBottom = bottom;
        splashRingRectWidth = width; splashRingRectHeight = height;
        splashRingGeometryReady = true;
        if (changed) {
            long elapsed = splashCreateElapsed > 0L ? SystemClock.elapsedRealtime() - splashCreateElapsed : 0L;
            Log.i(TAG, "SPLASH_STATE state=wordmarkRingGeometry elapsedMs=" + elapsed + " source=compose"
                    + String.format(Locale.US, " left=%.2f top=%.2f right=%.2f bottom=%.2f width=%.2f height=%.2f center=[%.2f,%.2f] radius=%.2f edgeRatio=%.3f",
                    left, top, right, bottom, width, height, centerX, centerY, radius, SPLASH_RING_WHITE_EDGE_RATIO));
        }
        if (!(safeBottom > bottom + 1f)) return;
        boolean anchorChanged = !splashAnchorReady || Math.abs(safeBottom - splashSafeBottom) > 0.05f || Math.abs(bottom - splashRingBottom) > 0.05f;
        splashRingBottom = bottom; splashSafeBottom = safeBottom; splashNavBottom = 0f;
        if (splashWordmarkLayer != null) splashAnchorX = splashWordmarkLayer.getWidth() * 0.5f;
        splashAnchorSource = "compose";
        splashAnchorReady = true;
        if (anchorChanged) positionSplashPlateAtAnchor("compose");
    }

    private void positionSplashPlateAtAnchor(String source) {
        if (!splashAnchorReady || splashFlightTargetLocked || splashPlate == null || splashWordmarkLayer == null) return;
        int layerW = splashWordmarkLayer.getWidth(), layerH = splashWordmarkLayer.getHeight();
        if (layerW <= 0 || layerH <= 0) return;
        int plateW = splashPlate.getWidth(), plateH = splashPlate.getHeight();
        if (plateW <= 0 || plateH <= 0) {
            int unspec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
            splashPlate.measure(unspec, unspec);
            plateW = splashPlate.getMeasuredWidth(); plateH = splashPlate.getMeasuredHeight();
            if (plateW <= 0 || plateH <= 0) return;
        }
        float density = getResources().getDisplayMetrics().density;
        float gap = splashSafeBottom - splashRingBottom;
        float mid = (splashRingBottom + splashSafeBottom) * 0.5f;
        // v0.5.4: the plate is a custom view with glowPad around its ink.  Centre and clamp the
        // real painted ink (not the padded view box), then translate the view so its ink centre
        // lands exactly on the gap centre.  The flight below targets this same ink centre.
        float inkW = splashPlate.getInkWidth(), inkH = splashPlate.getInkHeight();
        float inkOffX = splashPlate.getInkCenterX() - plateW * 0.5f;
        float inkOffY = splashPlate.getInkCenterY() - plateH * 0.5f;
        float minInkY = splashRingBottom + inkH * 0.5f + 2f * density;
        float maxInkY = splashSafeBottom - inkH * 0.5f - 3f * density;
        float inkCenterY = mid;
        if (minInkY <= maxInkY) inkCenterY = Math.max(minInkY, Math.min(maxInkY, mid));
        float targetInkX = layerW * 0.5f;
        float oldX = splashAnchorX, oldY = splashAnchorY;
        splashAnchorX = targetInkX - inkOffX;
        splashAnchorY = inkCenterY - inkOffY;
        splashPlate.setTranslationX(splashAnchorX - layerW * 0.5f);
        splashPlate.setTranslationY(splashAnchorY - layerH * 0.5f);
        if (Math.abs(oldX - splashAnchorX) > 0.05f || Math.abs(oldY - splashAnchorY) > 0.05f || "compose".equals(source)) {
            long elapsed = splashCreateElapsed > 0L ? SystemClock.elapsedRealtime() - splashCreateElapsed : 0L;
            Log.i(TAG, "SPLASH_STATE state=wordmarkAnchor elapsedMs=" + elapsed + " source=" + source
                    + String.format(Locale.US, " x=%.2f y=%.2f ringBottom=%.2f safeBottom=%.2f navBottom=%.0f gap=%.2f plateW=%d plateH=%d textPx=%.3f inkW=%.2f inkH=%.2f inkCenter=[%.2f,%.2f] inkOffset=[%.2f,%.2f]",
                    splashAnchorX, splashAnchorY, splashRingBottom, splashSafeBottom, splashNavBottom, gap, plateW, plateH, splashPlateTextPx, inkW, inkH, targetInkX, inkCenterY, inkOffX, inkOffY));
        }
    }

    private static String splashRectText(RectF r) {
        if (r == null) return "none";
        return String.format(Locale.US, "[%.2f,%.2f,%.2f,%.2f]", r.left, r.top, r.right, r.bottom);
    }

    private static float splashSmooth(float edge0, float edge1, float x) {
        float t = Math.max(0f, Math.min(1f, (x - edge0) / (edge1 - edge0)));
        return t * t * (3f - 2f * t);
    }

    private float splashRingInvertAlphaForBackdrop() {
        return (1f - splashBackdropAlpha) >= SPLASH_RING_INVERT_BACKDROP_SWITCH ? 1f : 0f;
    }

    private float splashFlightGlyphAlpha(float pos) {
        float late = splashSmooth(SPLASH_FLY_ALPHA_FADE_START, SPLASH_FLY_ALPHA_FADE_END, pos);
        return 1f - (1f - SPLASH_PLATE_ALPHA) * late;
    }

    private float splashFlyTriggerProgress() {
        return Math.max(splashWordmark.getFlightTriggerProgress(), SPLASH_FLY_TRIGGER_MIN_PROGRESS);
    }

    private void logSplashRingCross(String phase, String reason, long elapsed, long flyElapsed) {
        if (splashWordmark == null) return;
        Log.i(TAG, "SPLASH_STATE state=wordmarkRingCross phase=" + phase + " elapsedMs=" + elapsed
                + " flyElapsedMs=" + flyElapsed + " reason=" + reason
                + String.format(Locale.US, " raw=%.5f pos=%.5f scaleProgress=%.5f glyphAlpha=%.4f",
                splashLastFlyRaw, splashLastFlyPos, splashLastFlyScale, splashFlightGlyphAlpha(splashLastFlyPos))
                + " " + splashWordmark.flightRingDiagnostic());
    }

    /** Triggered by the first writing frame after y's sweep completes: start the 480ms flight. */
    private void startSplashWordmarkFlight(long realtimeMs, float progress) {
        if (splashWordFlyStarted || splashWordLanded || splashWordmark == null || splashPlate == null || splashWordmarkLayer == null) return;
        positionSplashWordmarkInitial();
        if (splashAnchorReady) positionSplashPlateAtAnchor(splashAnchorSource);
        if (!splashAnchorReady || !splashRingGeometryReady || splashWordmarkLayer.getWidth() <= 0 || splashPlate.getWidth() <= 0 || splashPlate.getHeight() <= 0) return;
        splashWordFlyStarted = true;
        splashWordFlyStartAtRealtime = realtimeMs;
        splashFlyStartProgress = progress;
        splashFlightTargetLocked = true;
        splashRingCrossActive = false;
        splashLastFlyRaw = 0f; splashLastFlyPos = 0f; splashLastFlyScale = 0f;
        if (splashPlateFadeAnim != null) {
            try { splashPlateFadeAnim.removeAllUpdateListeners(); splashPlateFadeAnim.removeAllListeners(); splashPlateFadeAnim.cancel(); } catch (Throwable ignored) {}
            splashPlateFadeAnim = null;
        }
        int[] floc = new int[2], tloc = new int[2], lloc = new int[2];
        splashWordmark.getLocationInWindow(floc);
        splashPlate.getLocationInWindow(tloc);
        splashWordmarkLayer.getLocationInWindow(lloc);
        // v0.5.4 ink-exact geometry: both rectangles below are painted ink bounds, excluding
        // the wordmark's overflow/glow padding and the plate's 8dp glowPad.  Scale matches ink
        // extents, and the translation targets the plate's real ink centre after scaling about
        // the view's centre pivot, so padding and baseline differences cannot bias the landing.
        float wmInkLeft = splashWordmark.getInkLeft(), wmInkTop = splashWordmark.getInkTop();
        float wmInkRight = splashWordmark.getInkRight(), wmInkBottom = splashWordmark.getInkBottom();
        float wmInkCx = splashWordmark.getInkCenterX(), wmInkCy = splashWordmark.getInkCenterY();
        float plateInkLeft = splashPlate.getInkLeft(), plateInkTop = splashPlate.getInkTop();
        float plateInkRight = splashPlate.getInkRight(), plateInkBottom = splashPlate.getInkBottom();
        float plateInkCx = splashPlate.getInkCenterX(), plateInkCy = splashPlate.getInkCenterY();
        splashFlyFromRect = new RectF(floc[0] + wmInkLeft, floc[1] + wmInkTop, floc[0] + wmInkRight, floc[1] + wmInkBottom);
        splashFlyToRect = new RectF(tloc[0] + plateInkLeft, tloc[1] + plateInkTop, tloc[0] + plateInkRight, tloc[1] + plateInkBottom);
        float wmInkW = Math.max(1f, wmInkRight - wmInkLeft), wmInkH = Math.max(1f, wmInkBottom - wmInkTop);
        float plateInkW = Math.max(1f, plateInkRight - plateInkLeft), plateInkH = Math.max(1f, plateInkBottom - plateInkTop);
        splashFlyScaleX = Math.max(0.05f, Math.min(1f, plateInkW / wmInkW));
        splashFlyScaleY = Math.max(0.05f, Math.min(1f, plateInkH / wmInkH));
        float wmViewCx = floc[0] + splashWordmark.getWidth() * 0.5f;
        float wmViewCy = floc[1] + splashWordmark.getHeight() * 0.5f;
        float wmPivotX = splashWordmark.getWidth() * 0.5f;
        float wmPivotY = splashWordmark.getHeight() * 0.5f;
        splashLastInkTargetX = tloc[0] + plateInkCx;
        splashLastInkTargetY = tloc[1] + plateInkCy;
        splashFlyBaseTx = splashWordmark.getTranslationX();
        splashFlyBaseTy = splashWordmark.getTranslationY();
        splashPlate.setAlpha(0f);
        splashPlateTargetAlpha = 0f;
        splashWordmark.setTranslationX(splashFlyBaseTx);
        splashWordmark.setTranslationY(splashFlyBaseTy);
        splashWordmark.setScaleX(1f); splashWordmark.setScaleY(1f); splashWordmark.setAlpha(1f);
        splashWordmark.beginFlightLayer();
        splashFlightLayerHeld = true;
        splashWordmark.setFlightRingGeometry(splashRingCenterX - lloc[0], splashRingCenterY - lloc[1], splashRingRadius);
        float initialInvert = splashRingInvertAlphaForBackdrop();
        splashWordmark.setFlightRingInvertAlpha(initialInvert);
        String ringDiag = splashWordmark.flightRingDiagnostic();
        long elapsed = realtimeMs - splashCreateElapsed;
        long writeElapsed = splashWordStartAtRealtime > 0L ? realtimeMs - splashWordStartAtRealtime : -1L;
        float geometricScale = (float) Math.sqrt(splashFlyScaleX * splashFlyScaleY);
        Log.i(TAG, "SPLASH_STATE state=wordmarkFlyStart elapsedMs=" + elapsed
                + " speedTier=" + splashSpeedTier + " wordDelayMs=" + splashWordDelayMs
                + " bgFadeMs=" + splashBgFadeMs + " plannedWriteMs=" + splashWordTotalMs
                + String.format(Locale.US, " writeProgress=%.5f writeElapsedMs=%d durationMs=%d scale=%.5f scaleX=%.5f scaleY=%.5f", progress, writeElapsed, SPLASH_FLY_MS, geometricScale, splashFlyScaleX, splashFlyScaleY)
                + " fromRect=" + splashRectText(splashFlyFromRect) + " -> toRect=" + splashRectText(splashFlyToRect)
                + String.format(Locale.US, " anchorX=%.2f anchorY=%.2f ringBottom=%.2f safeBottom=%.2f navBottom=%.0f anchorSource=%s trigger=late_write_guard plannedTriggerProgress=%.3f viewTriggerProgress=%.6f triggerGapMs=0 flyPosBezier=0.05,0.70,0.10,1.00 flyScaleBezier=0.08,0.70,0.12,1.00 glyphAlphaHold=1.0 glyphAlphaFadePos=%.3f..%.4f glyphAlphaTarget=%.2f ringInvert=SRC_ATOP ringColor=#1B1B1D ringInvertAlpha=step(0.55,1-backdropAlpha) ringInvertInitial=%.4f ringScope=singleOuterCircle",
                splashAnchorX, splashAnchorY, splashRingBottom, splashSafeBottom, splashNavBottom, splashAnchorSource,
                splashFlyTriggerProgress(), splashWordmark.getFlightTriggerProgress(), SPLASH_FLY_ALPHA_FADE_START, SPLASH_FLY_ALPHA_FADE_END, SPLASH_PLATE_ALPHA, initialInvert)
                + " " + ringDiag);
        final float dx = splashLastInkTargetX - wmViewCx - (wmInkCx - wmPivotX) * splashFlyScaleX;
        final float dy = splashLastInkTargetY - wmViewCy - (wmInkCy - wmPivotY) * splashFlyScaleY;
        splashLastInkFinalX = wmViewCx + dx + (wmInkCx - wmPivotX) * splashFlyScaleX;
        splashLastInkFinalY = wmViewCy + dy + (wmInkCy - wmPivotY) * splashFlyScaleY;
        splashLastInkErrX = splashLastInkFinalX - splashLastInkTargetX;
        splashLastInkErrY = splashLastInkFinalY - splashLastInkTargetY;
        Log.i(TAG, "SPLASH_STATE state=plateInkAlign elapsedMs=" + elapsed
                + String.format(Locale.US, " fromInkRect=%s toInkRect=%s fromInkCenter=[%.3f,%.3f] toInkCenter=[%.3f,%.3f] finalInkCenter=[%.3f,%.3f] inkErr=[%.4f,%.4f] inkScaleX=%.6f inkScaleY=%.6f glowPadPx=%d wmViewPad=[%d,%d]",
                splashRectText(splashFlyFromRect), splashRectText(splashFlyToRect),
                splashFlyFromRect.centerX(), splashFlyFromRect.centerY(), splashLastInkTargetX, splashLastInkTargetY,
                splashLastInkFinalX, splashLastInkFinalY, splashLastInkErrX, splashLastInkErrY,
                splashFlyScaleX, splashFlyScaleY, splashDp(SPLASH_PLATE_GLOW_PAD_DP),
                splashWordmark.getWidth() - (int) Math.ceil(splashWordmark.getTextMeasuredWidth()), splashWordmark.getHeight() - (int) Math.ceil(splashWordmark.getTextMeasuredHeight())));
        final ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(splashFrameworkDuration(SPLASH_FLY_MS));
        a.setInterpolator(new LinearInterpolator());
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator animation) {
                if (splashWordFlyAnim != animation || splashWordmark == null) return;
                float raw = ((Float) animation.getAnimatedValue()).floatValue();
                float pos = splashFlyPosInterp.getInterpolation(raw);
                float sc = splashFlyScaleInterp.getInterpolation(raw);
                splashLastFlyRaw = raw; splashLastFlyPos = pos; splashLastFlyScale = sc;
                splashWordmark.setTranslationX(splashFlyBaseTx + dx * pos);
                splashWordmark.setTranslationY(splashFlyBaseTy + dy * pos);
                splashWordmark.setScaleX(1f + (splashFlyScaleX - 1f) * sc);
                splashWordmark.setScaleY(1f + (splashFlyScaleY - 1f) * sc);
                float invertAlpha = splashRingInvertAlphaForBackdrop();
                splashWordmark.setFlightRingInvertAlpha(invertAlpha);
                boolean ringActive = splashWordmark.isFlightRingActive();
                if (ringActive != splashRingCrossActive) {
                    splashRingCrossActive = ringActive;
                    long now = SystemClock.elapsedRealtime();
                    logSplashRingCross(ringActive ? "enter" : "exit", "frame",
                            now - splashCreateElapsed,
                            splashWordFlyStartAtRealtime > 0L ? now - splashWordFlyStartAtRealtime : -1L);
                }
                // v0.5.4: no early cross-fade and no (0.44-alpha)/(1-alpha) overlap.  The flying
                // wordmark alone eases from full ink to the final plate alpha; the plate stays
                // strictly alpha=0 until the flight has fully landed, then swaps in one frame.
                float alpha = Math.max(0f, Math.min(1f, splashFlightGlyphAlpha(pos)));
                splashWordmark.setAlpha(alpha);
                if (splashPlate != null) splashPlate.setAlpha(0f);
            }
        });
        a.addListener(new AnimatorListenerAdapter() {
            private boolean canceled = false;
            @Override public void onAnimationCancel(Animator animation) { canceled = true; }
            @Override public void onAnimationEnd(Animator animation) {
                if (canceled || splashWordFlyAnim != a) return;
                splashWordFlyAnim = null;
                finishSplashWordmarkLanded(SystemClock.elapsedRealtime());
            }
        });
        splashWordFlyAnim = a;
        a.start();
    }

    private void finishSplashWordmarkLanded(long realtimeMs) {
        if (splashWordLanded) return;
        splashWordLanded = true;
        splashWordSettled = true;
        float landedProgress = splashWordmark != null ? splashWordmark.getProgress() : -1f;
        String ringDiagBeforeClear = "ring=cleared";
        if (splashWordmark != null) {
            long elapsedNow = realtimeMs - splashCreateElapsed;
            long flyNow = splashWordFlyStartAtRealtime > 0L ? realtimeMs - splashWordFlyStartAtRealtime : -1L;
            if (splashRingCrossActive) { logSplashRingCross("exit", "landed", elapsedNow, flyNow); splashRingCrossActive = false; }
            splashWordmark.setFlightRingInvertAlpha(0f);
            ringDiagBeforeClear = splashWordmark.flightRingDiagnostic();
            splashWordmark.setAlpha(0f);
            splashWordmark.endFlightLayer();
            splashFlightLayerHeld = false;
            splashWordmark.setVisibility(View.GONE);
        }
        float targetAlpha = splashPlateHidden ? 0f : SPLASH_PLATE_ALPHA;
        if (splashPlate != null) { splashPlate.setAlpha(targetAlpha); splashPlateTargetAlpha = targetAlpha; }
        if (targetAlpha > 0f && splashUiResumed) startSplashPlateShimmer("landed"); else stopSplashPlateShimmer("landed_hidden");
        long elapsed = realtimeMs - splashCreateElapsed;
        long flyElapsed = splashWordFlyStartAtRealtime > 0L ? realtimeMs - splashWordFlyStartAtRealtime : -1L;
        splashWordLandedElapsed = elapsed;
        float geometricScale = (float) Math.sqrt(splashFlyScaleX * splashFlyScaleY);
        Log.i(TAG, "SPLASH_STATE state=wordmarkLanded elapsedMs=" + elapsed
                + " flyElapsedMs=" + flyElapsed
                + " speedTier=" + splashSpeedTier + " wordDelayMs=" + splashWordDelayMs + " bgFadeMs=" + splashBgFadeMs + " plannedWriteMs=" + splashWordTotalMs
                + String.format(Locale.US, " fromRect=%s -> toRect=%s scale=%.5f scaleX=%.5f scaleY=%.5f writeProgress=%.5f alpha=%.3f raw=%.5f pos=%.5f ringInvertAlpha=0.000 ringInvertCleared=true hardwareLayerCleared=true",
                splashRectText(splashFlyFromRect), splashRectText(splashFlyToRect), geometricScale, splashFlyScaleX, splashFlyScaleY, landedProgress, targetAlpha, splashLastFlyRaw, splashLastFlyPos)
                + String.format(Locale.US, " inkTarget=[%.3f,%.3f] inkFinal=[%.3f,%.3f] inkErr=[%.4f,%.4f] inkErrAbs=%.4f",
                splashLastInkTargetX, splashLastInkTargetY, splashLastInkFinalX, splashLastInkFinalY, splashLastInkErrX, splashLastInkErrY, Math.max(Math.abs(splashLastInkErrX), Math.abs(splashLastInkErrY)))
                + " " + ringDiagBeforeClear);
        maybeFinishSplashSequence(realtimeMs);
    }

    private void maybeFinishSplashSequence(long realtimeMs) {
        if (splashActive && splashBgGone && splashWordLanded && splashWordmarkDone) {
            splashActive = false;
            Log.i(TAG, "SPLASH_STATE state=sequenceComplete elapsedMs=" + (realtimeMs - splashCreateElapsed) + " bgGone=true wordmarkComplete=true wordmarkLanded=true"
                    + " speedTier=" + splashSpeedTier + " wordDelayMs=" + splashWordDelayMs + " bgFadeMs=" + splashBgFadeMs + " plannedWriteMs=" + splashWordTotalMs);
        }
    }

    private void refreshSplashPlateVisibility(String source) {
        if (splashPlate == null) return;
        boolean quickVisible = quickReviewVisible;
        StringBuilder sb = new StringBuilder();
        if (splashComposeReason != null && splashComposeReason.length() > 0) sb.append(splashComposeReason);
        if (quickVisible) { if (sb.length() > 0) sb.append(','); sb.append("quickReview"); }
        boolean hide = sb.length() > 0;
        String reason = hide ? sb.toString() : "none";
        if (hide != splashPlateHidden) {
            splashPlateHidden = hide;
            if (hide) stopSplashPlateShimmer("hidden:" + reason);
            long elapsed = splashCreateElapsed > 0L ? SystemClock.elapsedRealtime() - splashCreateElapsed : 0L;
            Log.i(TAG, "SPLASH_STATE state=plateAvoidance elapsedMs=" + elapsed + " hidden=" + hide + " reason=" + reason + " source=" + source + " durationMs=" + SPLASH_PLATE_FADE_MS);
        }
        if (splashWordSettled && splashWordFlyAnim == null) {
            animateSplashPlateAlpha(hide ? 0f : SPLASH_PLATE_ALPHA, source + ":" + reason);
            if (hide) stopSplashPlateShimmer("hidden:" + reason);
            else if (splashUiResumed) startSplashPlateShimmer("visible:" + source);
        }
    }

    /** v0.5.4 shimmer lifecycle: only while plate is visible, unobstructed and resumed. */
    private void startSplashPlateShimmer(String reason) {
        if (splashPlate == null || !splashShimmerEnabled || !splashUiResumed || splashPlateHidden
                || !splashWordSettled || splashWordFlyAnim != null) return;
        if (splashPlate.getAlpha() <= 0.001f && splashPlateTargetAlpha <= 0.001f) return;
        if (!splashPlate.isShimmerRunning()) {
            splashPlate.startShimmer();
            Log.i(TAG, "SPLASH_STATE state=plateShimmer start reason=" + reason + " periodMs=" + FlowingPlateView.SHIMMER_PERIOD_MS
                    + " alpha=" + String.format(Locale.US, "%.3f", splashPlate.getAlpha()) + " enabled=" + splashShimmerEnabled);
        }
    }

    private void stopSplashPlateShimmer(String reason) {
        if (splashPlate != null && splashPlate.isShimmerRunning()) {
            splashPlate.stopShimmer();
            Log.i(TAG, "SPLASH_STATE state=plateShimmer stop reason=" + reason);
        }
    }

    /** DEBUG instrumentation only: toggles the bottom Thyme shimmer for the on/off idle A/B run. */
    public void setSplashShimmerEnabledForTest(boolean on) {
        if (!BuildConfig.DEBUG) return;
        runOnUiThread(() -> {
            splashShimmerEnabled = on;
            if (splashPlate != null) splashPlate.setShimmerEnabled(on);
            if (on) startSplashPlateShimmer("test_on"); else stopSplashPlateShimmer("test_off");
            Log.i(TAG, "SPLASH_STATE state=plateShimmer config enabled=" + on + " running=" + (splashPlate != null && splashPlate.isShimmerRunning()));
        });
    }

    private void animateSplashPlateAlpha(float target, String reason) {
        if (splashPlate == null) return;
        if (splashPlateFadeAnim != null && Math.abs(splashPlateTargetAlpha - target) < 0.001f) return;
        if (splashPlateFadeAnim != null) {
            try { splashPlateFadeAnim.removeAllUpdateListeners(); splashPlateFadeAnim.removeAllListeners(); splashPlateFadeAnim.cancel(); } catch (Throwable ignored) {}
            splashPlateFadeAnim = null;
        }
        float current = splashPlate.getAlpha();
        splashPlateTargetAlpha = target;
        if (target <= 0f) stopSplashPlateShimmer("fade_out:" + reason);
        if (Math.abs(current - target) < 0.001f) { splashPlate.setAlpha(target); return; }
        Log.i(TAG, "SPLASH_STATE state=plateFadeStart elapsedMs=" + (SystemClock.elapsedRealtime() - splashCreateElapsed)
                + String.format(Locale.US, " fromAlpha=%.3f targetAlpha=%.3f durationMs=%d reason=%s", current, target, SPLASH_PLATE_FADE_MS, reason));
        final ValueAnimator a = ValueAnimator.ofFloat(current, target);
        a.setDuration(splashFrameworkDuration(SPLASH_PLATE_FADE_MS));
        a.setInterpolator(new DecelerateInterpolator(1.4f));
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator animation) {
                if (splashPlateFadeAnim == animation && splashPlate != null) splashPlate.setAlpha((Float) animation.getAnimatedValue());
            }
        });
        a.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) { if (splashPlateFadeAnim == a) splashPlateFadeAnim = null; }
        });
        splashPlateFadeAnim = a;
        a.start();
    }

    private void cleanupSplashForLifecycle(String why) {
        // Hotfix v0.4.2 alpha fallback: a lifecycle interruption must not strand the
        // previewView at the alpha 0f installed by showColdSplash.
        stopSplashPlateShimmer("lifecycle:" + why);
        if (previewView != null) previewView.setAlpha(1f);
        splashHandler.removeCallbacks(splashGatePoll);
        splashHandler.removeCallbacks(splashOverlayPoll);
        if (splashStartWordRunnable != null) { splashHandler.removeCallbacks(splashStartWordRunnable); splashStartWordRunnable = null; }
        if (splashIntroAnim != null) { try { splashIntroAnim.cancel(); } catch (Throwable ignored) {} splashIntroAnim = null; }
        if (splashBgFadeAnim != null) { try { splashBgFadeAnim.removeAllUpdateListeners(); splashBgFadeAnim.removeAllListeners(); splashBgFadeAnim.cancel(); } catch (Throwable ignored) {} splashBgFadeAnim = null; }
        if (splashIconExitAnim != null) { try { splashIconExitAnim.removeAllUpdateListeners(); splashIconExitAnim.removeAllListeners(); splashIconExitAnim.cancel(); } catch (Throwable ignored) {} splashIconExitAnim = null; }
        if (splashWordFlyAnim != null) { try { splashWordFlyAnim.removeAllUpdateListeners(); splashWordFlyAnim.removeAllListeners(); splashWordFlyAnim.cancel(); } catch (Throwable ignored) {} splashWordFlyAnim = null; }
        if (splashPlateFadeAnim != null) { try { splashPlateFadeAnim.removeAllUpdateListeners(); splashPlateFadeAnim.removeAllListeners(); splashPlateFadeAnim.cancel(); } catch (Throwable ignored) {} splashPlateFadeAnim = null; }
        boolean wasActive = splashActive;
        boolean writing = splashWordmark != null && splashWordmark.isWriting();
        float wp = splashWordmark != null ? splashWordmark.getProgress() : -1f;
        String phase = splashWordLanded ? "landed" : splashWordFlyStarted ? "flying" : writing ? "writing" : (splashWordmark != null && !splashWordSettled) ? "pending" : "none";
        if (splashWordmark != null) {
            long cancelNow = SystemClock.elapsedRealtime();
            if (splashRingCrossActive) { logSplashRingCross("exit", "lifecycle:" + why, cancelNow - splashCreateElapsed, splashWordFlyStartAtRealtime > 0L ? cancelNow - splashWordFlyStartAtRealtime : -1L); splashRingCrossActive = false; }
            splashWordmark.cancelWriting();
            splashWordmark.setFlightRingInvertAlpha(0f);
            splashWordmark.endFlightLayer();
            splashFlightLayerHeld = false;
        }
        if (splashBackdropLayer != null && !splashBgGone) finishSplashBgGone(why, true);
        if (splashWordmark != null) { splashWordmark.setAlpha(0f); splashWordmark.setVisibility(View.GONE); }
        if (wasActive || (splashWordmark != null && !splashWordSettled)) {
            splashActive = false; splashBgActive = false; splashBgFading = false; splashWordSettled = true;
            if (splashPlate != null) { float target = splashPlateHidden ? 0f : SPLASH_PLATE_ALPHA; splashPlate.setAlpha(target); splashPlateTargetAlpha = target; }
            long elapsed = splashCreateElapsed > 0L ? SystemClock.elapsedRealtime() - splashCreateElapsed : 0L;
            Log.i(TAG, "SPLASH_STATE state=wordmarkCanceled elapsedMs=" + elapsed + " reason=" + why + " phase=" + phase
                    + " speedTier=" + splashSpeedTier + " wordDelayMs=" + splashWordDelayMs + " bgFadeMs=" + splashBgFadeMs + " plannedWriteMs=" + splashWordTotalMs
                    + String.format(Locale.US, " writeProgress=%.5f", wp) + " ringInvertAlpha=0.000 ringInvertCleared=true backdropGone=true flyingGone=true plateAlpha=" + (splashPlateHidden ? "0.000" : "0.440"));
            Log.i(TAG, "SPLASH_STATE state=gone elapsedMs=" + elapsed + " reason=" + why + " lifecycleCleanup=true");
        } else if (splashPlate != null) {
            splashPlate.setAlpha(splashPlateHidden ? 0f : SPLASH_PLATE_ALPHA);
        }
    }

    private void maybeShowComposeSplash(boolean cold) {
        if (!cold || composeSplashShown) {
            if (previewView != null) previewView.setAlpha(1f);
            return;
        }
        composeSplashShown = true;
        try { showColdSplash(SystemClock.elapsedRealtime()); } catch (Throwable t) {
            Log.w(TAG, "SPLASH_STATE show fail " + t);
            if (previewView != null) previewView.setAlpha(1f);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        gyroActivityResumed = true;
        syncGyroRegistration("onResume");
        applyImmersiveFullscreen();
        splashUiResumed = true;
        if (!splashActive && previewView != null) previewView.setAlpha(1f);
        if (lifecycleRegistry.getCurrentState() != Lifecycle.State.RESUMED) lifecycleRegistry.setCurrentState(Lifecycle.State.RESUMED);
        startLevelSensorIfEnabled();
        if (splashWordmarkLayer != null && composeFirstFrameReady) startSplashOverlayPoll();
        if (splashWordSettled && !splashPlateHidden) startSplashPlateShimmer("resume");
        scheduleBridgeProofIfEnabled();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) applyImmersiveFullscreen();
    }

    private static final long BRIDGE_PROOF_INTERVAL_MS = 1000L;
    private static final String BRIDGE_PROOF_FLAG_FILE = "phase2_debug_enabled.txt";
    private int bridgeProofCount = 0;
    private boolean bridgeProofScheduled = false;
    private boolean bridgeProofEnabled() {
        if (!BuildConfig.DEBUG) return false;
        try { java.io.File d = getExternalFilesDir(null); return d != null && new java.io.File(d, BRIDGE_PROOF_FLAG_FILE).isFile(); }
        catch (Throwable ignored) { return false; }
    }
    private void scheduleBridgeProofIfEnabled() {
        if (!BuildConfig.DEBUG || bridgeProofScheduled || !bridgeProofEnabled()) return;
        bridgeProofScheduled = true;
        bridgeProofCount = 0;
        getWindow().getDecorView().postDelayed(new Runnable() { public void run() { writeBridgeProof(); } }, 800L);
    }
    private void writeBridgeProof() {
        // DEBUG-only file channel. In release this whole branch is a compile-time no-op, so even
        // pre-seeding the flag cannot schedule polls, write JSON, or execute a command.
        if (!BuildConfig.DEBUG) return;
        if (!bridgeProofEnabled()) { bridgeProofScheduled = false; return; }
        try {
            String json = pollSnapshotJson();
            JSONObject o = new JSONObject(json);
            java.io.File f = new java.io.File(getFilesDir(), "phase2_bridge_poll.json");
            java.io.FileOutputStream fo = new java.io.FileOutputStream(f); fo.write(json.getBytes("UTF-8")); fo.close();
            java.io.File ext = getExternalFilesDir(null);
            if (ext != null) { java.io.File ef = new java.io.File(ext, "phase2_bridge_poll.json"); java.io.FileOutputStream eo = new java.io.FileOutputStream(ef); eo.write(json.getBytes("UTF-8")); eo.close(); }
            Log.i(TAG, "BRIDGE_POLL_OK fields=" + o.length() + " bytes=" + json.length() + " previewFrames=" + o.optInt("previewFrames") + " actualIso=" + o.optInt("actualIso") + " actualExpNs=" + o.optLong("actualExpNs"));
        } catch (Throwable t) { Log.e(TAG, "BRIDGE_POLL_FAIL " + t, t); }
        pollDebugCommand();
        if (bridgeProofCount < 1000000) { bridgeProofCount++; getWindow().getDecorView().postDelayed(new Runnable() { public void run() { writeBridgeProof(); } }, BRIDGE_PROOF_INTERVAL_MS); }
        else bridgeProofScheduled = false;
    }

    // DEBUG-only Phase 2 verification channel: a command file in the app's own external files dir.
    private String lastDebugCommand = "";
    /**
     * v1.2.0 release prep: the acceptance harness is compiled only from src/debug. The main
     * source set keeps no compile-time reference; this reflection path is itself unreachable
     * after R8 folds BuildConfig.DEBUG=false in Release.
     */
    private void runV110DebugHarness(String suite) throws Exception {
        if (!BuildConfig.DEBUG) return;
        String method;
        if ("lut".equals(suite)) method = "runLutSuite";
        else if ("native".equals(suite)) method = "runNativeSuite";
        else if ("stripdump".equals(suite)) method = "runStripDump";
        else if ("cache".equals(suite)) method = "runCacheSuite";
        else if ("grain".equals(suite)) method = "runGrainSuite";
        else if ("luts14".equals(suite)) method = "runLutV14Suite";
        else if ("luts14verify".equals(suite)) method = "runLutV14Verify";
        else if ("halation".equals(suite)) method = "runHalationSuite";
        else return;
        Class<?> harness = Class.forName("app.camprobe.V110DebugHarness");
        java.lang.reflect.Method entry = harness.getDeclaredMethod(method, ComposeCameraActivity.class);
        entry.setAccessible(true);
        try {
            entry.invoke(null, this);
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            if (cause instanceof Error) throw (Error) cause;
            throw e;
        }
    }

    private void pollDebugCommand() {
        if (!BuildConfig.DEBUG) return;
        try {
            java.io.File ext = getExternalFilesDir(null); if (ext == null) return;
            java.io.File cf = new java.io.File(ext, "phase2_command.txt"); if (!cf.isFile()) return;
            String cmd = new String(java.nio.file.Files.readAllBytes(cf.toPath()), "UTF-8").trim();
            if (cmd.equals(lastDebugCommand) || cmd.isEmpty()) return;
            lastDebugCommand = cmd;
            String[] p = cmd.split(":", 5);
            String res = "unknown";
            if ("setParam".equals(p[0]) && p.length >= 3) { setParam(p[1], Integer.parseInt(p[2])); res = "setParam " + p[1] + "=" + p[2]; }
            else if ("resetParam".equals(p[0]) && p.length >= 2) { resetParam(p[1]); res = "resetParam " + p[1]; }
            else if ("master".equals(p[0])) { master(); res = "master"; }
            else if ("flash".equals(p[0])) { flash(); res = "flash"; }
            else if ("meter".equals(p[0])) { meter(); res = "meter"; }
            else if ("shutter".equals(p[0])) { shutter(); res = "shutter"; }
            else if ("thumbnail".equals(p[0])) { thumbnail(); res = "thumbnail"; }
            else if ("rotate".equals(p[0]) && p.length >= 2) { int d = Math.floorMod(Integer.parseInt(p[1]), 360); field("deviceRotation").setInt(this, d); call("applyOverlayOrientation", d); res = "rotate " + d; }
            else if ("setting".equals(p[0]) && p.length >= 3) { setting(p[1], p[2]); res = "setting " + p[1] + "=" + p[2]; }
            else if ("rawCompute".equals(p[0]) && p.length >= 3) { rawComputeConfig(p[1], Integer.parseInt(p[2])); res = "rawCompute " + p[1] + "/" + p[2]; }
            else if ("splashShimmer".equals(p[0]) && p.length >= 2) { setSplashShimmerEnabledForTest("on".equals(p[1]) || "1".equals(p[1])); res = "splashShimmer " + p[1]; }
            else if ("burst".equals(p[0])) { burstAction(); res = "burst"; }
            else if ("v110test".equals(p[0]) && p.length >= 2) {
                runV110DebugHarness(p[1]);
                res = "v110test " + p[1];
            }
            else if ("lookprobe".equals(p[0])) {
                JSONObject lp = lookProbeJson();
                java.io.File pf = new java.io.File(ext, "look_probe.json");
                java.io.FileOutputStream po = new java.io.FileOutputStream(pf);
                try { po.write(lp.toString().getBytes("UTF-8")); } finally { po.close(); }
                res = "lookprobe seq=" + lp.optInt("seq");
            }
            else if ("levelFake".equals(p[0]) && p.length >= 2) {
                if ("off".equals(p[1])) { levelFakeActive = false; res = "levelFake off"; }
                else if (p.length >= 4) { levelFakeGx = Float.parseFloat(p[1]); levelFakeGy = Float.parseFloat(p[2]); levelFakeGz = Float.parseFloat(p[3]); levelFakeActive = true; res = "levelFake " + p[1] + "," + p[2] + "," + p[3]; }
            }
            Log.i(TAG, "DEBUG_CMD " + res);
            java.io.File lf = new java.io.File(ext, "phase2_command_log.txt");
            java.io.FileOutputStream lo = new java.io.FileOutputStream(lf, true); lo.write((res + "\n").getBytes("UTF-8")); lo.close();
        } catch (Throwable t) { Log.w(TAG, "DEBUG_CMD_FAIL " + t); }
    }

    @Override protected void onPause() {
        // Batch B: leaving the page always tears the strip consumer down immediately.
        try { super.setFilterStripActive(false, "host_onPause"); } catch (Throwable ignored) {}
        gyroActivityResumed = false;
        stopGyro("onPause");
        stopLoupeRequest("onPause");
        splashUiResumed = false;
        stopSplashPlateShimmer("onPause");
        cleanupSplashForLifecycle("onPause");
        stopLevelSensor();
        super.onPause();
        if (lifecycleRegistry.getCurrentState() == Lifecycle.State.RESUMED) lifecycleRegistry.setCurrentState(Lifecycle.State.STARTED);
    }

    @Override protected void onDestroy() {
        gyroActivityResumed = false;
        stopGyro("onDestroy");
        stopLoupeRequest("onDestroy");
        setLoupeStateListener(null);
        splashUiResumed = false;
        cleanupSplashForLifecycle("onDestroy");
        if (mcpBridgeServer != null) { try { mcpBridgeServer.shutdown(); } catch (Throwable ignored) {} mcpBridgeServer = null; }
        super.onDestroy();
        lifecycleRegistry.setCurrentState(Lifecycle.State.DESTROYED);
    }

    /** Real SAF document plumbing for the preset/cube actions (Activity result path). */
    @Override protected void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        // Multi-document SAF results may carry only ClipData (getData() is null), so gate on
        // the result intent and let the request-specific branch pick the URI(s) it understands.
        if (resultCode != RESULT_OK || data == null) return;
        if (data.getData() == null && data.getClipData() == null) return;
        try {
            android.net.Uri uri = data.getData();
            if (requestCode == REQ_SAF_PRESET_EXPORT) {
                byte[] b = exportPresets().getBytes(java.nio.charset.StandardCharsets.UTF_8);
                java.io.OutputStream os = getContentResolver().openOutputStream(uri);
                try { os.write(b); os.flush(); } finally { os.close(); }
                safPresetSeq++; safPresetResult = "exported " + b.length + " bytes"; safPresetState = "ok";
                Log.i(TAG, "SAF_PRESET_EXPORT " + b.length + " bytes");
            } else if (requestCode == REQ_SAF_PRESET_IMPORT) {
                byte[] b = readSafBytes(uri, 32768);
                String res = importPresets(new String(b, java.nio.charset.StandardCharsets.UTF_8));
                safPresetSeq++; safPresetResult = res; safPresetState = "ok";
                Log.i(TAG, "SAF_PRESET_IMPORT " + res);
            } else if (requestCode == REQ_SAF_CUBE_IMPORT) {
                // Batch B multi-file SAF: one picker may return ClipData with several documents.
                java.util.List<android.net.Uri> picked = new java.util.ArrayList<>();
                android.content.ClipData clip = data.getClipData();
                if (clip != null) {
                    for (int ci = 0; ci < clip.getItemCount(); ci++) {
                        android.net.Uri cu = clip.getItemAt(ci) == null ? null : clip.getItemAt(ci).getUri();
                        if (cu != null) picked.add(cu);
                    }
                }
                if (picked.isEmpty() && data.getData() != null) picked.add(data.getData());
                int okCount = 0, failCount = 0;
                StringBuilder failures = new StringBuilder(), imported = new StringBuilder();
                for (android.net.Uri pick : picked) {
                    String nm = null;
                    android.database.Cursor nc = null;
                    try {
                        nc = getContentResolver().query(pick, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null);
                        if (nc != null && nc.moveToFirst()) nm = nc.getString(0);
                    } catch (Throwable ignored) {}
                    finally { if (nc != null) try { nc.close(); } catch (Throwable ignored) {} }
                    if (nm == null || nm.trim().isEmpty()) {
                        nm = pick.getLastPathSegment();
                        if (nm == null || nm.isEmpty()) nm = "custom.cube";
                        else {
                            try { nm = android.net.Uri.decode(nm); } catch (Throwable ignored) {}
                            int k = Math.max(nm.lastIndexOf('/'), nm.lastIndexOf('\\')); if (k >= 0) nm = nm.substring(k + 1);
                            int colon = nm.lastIndexOf(':');
                            if (colon >= 0 && colon + 1 < nm.length()) nm = nm.substring(colon + 1);
                        }
                    }
                    String res = importLutFromUri(pick, nm);
                    boolean ok = false;
                    String msg = res;
                    try {
                        JSONObject ro = new JSONObject(res);
                        ok = ro.optBoolean("ok", false);
                        msg = ro.optString("message", res);
                    } catch (Throwable ignored) {}
                    if (ok) {
                        okCount++;
                        if (imported.length() > 0) imported.append("、");
                        imported.append(nm);
                    } else {
                        failCount++;
                        if (failures.length() > 0) failures.append("；");
                        failures.append(nm).append("：").append(msg == null ? "未知错误" : msg);
                    }
                }
                safCubeSeq++;
                if (picked.isEmpty()) {
                    safCubeState = "error"; safCubeResult = "未选择任何 .cube 文件";
                } else if (failCount == 0) {
                    safCubeState = "ok";
                    safCubeResult = "已导入 " + okCount + " 个 LUT：" + imported + " · 当前选中最后导入项";
                } else if (okCount > 0) {
                    safCubeState = "partial";
                    safCubeResult = "已导入 " + okCount + " 个，拒绝 " + failCount + " 个：" + failures;
                } else {
                    safCubeState = "error";
                    safCubeResult = "导入被拒绝：" + failures;
                }
                Log.i(TAG, "SAF_CUBE_IMPORT picked=" + picked.size() + " ok=" + okCount + " rejected=" + failCount + " result=" + safCubeResult);
            }
        } catch (Throwable t) { Log.w(TAG, "onActivityResult " + requestCode + " " + t); safPresetResult = "error " + t; safCubeResult = "error " + t; }
    }
    private byte[] readSafBytes(android.net.Uri uri, int max) throws Exception {
        java.io.InputStream in = getContentResolver().openInputStream(uri);
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192]; int n;
        try { while ((n = in.read(buf)) > 0) { if (bo.size() + n > max) throw new IllegalArgumentException("file too large > " + max); bo.write(buf, 0, n); } } finally { in.close(); }
        return bo.toByteArray();
    }

    // ---------- opt-in loopback ThymeMcpBridgeServer debug bridge (default off) ----------
    private static String mcpSystemProperty(String key, String def) {
        try { Class<?> sp = Class.forName("android.os.SystemProperties"); Method get = sp.getMethod("get", String.class, String.class); Object v = get.invoke(null, key, def); return v == null ? def : String.valueOf(v); } catch (Throwable t) { return def; }
    }
    private void maybeStartMcpBridge() {
        if (!BuildConfig.DEBUG) return;
        try {
            String enabled = mcpSystemProperty("debug.thyme.mcp_bridge", "0").trim();
            if (!"1".equals(enabled)) return;
            int port = 18108;
            try { int o = Integer.parseInt(mcpSystemProperty("debug.thyme.mcp_port", "18108").trim()); if (o >= 1 && o <= 65535) port = o; } catch (Throwable ignored) {}
            ThymeMcpBridgeServer s = new ThymeMcpBridgeServer(port, new java.io.File(getFilesDir(), "mcp_bridge_token.txt"), new McpHost());
            s.start(); mcpBridgeServer = s; Log.i(TAG, "MCP_BRIDGE_STATE state=started port=" + port);
        } catch (Throwable t) { mcpBridgeServer = null; Log.e(TAG, "MCP_BRIDGE_STATE state=start_failed " + t, t); }
    }
    private final class McpHost implements ThymeMcpBridgeServer.Host {
        public JSONObject health(int port) throws Exception { JSONObject o = new JSONObject(); o.put("ok", true); o.put("versionName", cachedVersionName); o.put("versionCode", 2); o.put("previewReady", true); o.put("busy", getBool("busy")); o.put("port", port); return o; }
        public JSONObject state() throws Exception { return snapshot(); }
        public JSONObject preview(int maxEdge, int quality) throws Exception { throw new ThymeMcpBridgeServer.BridgeException(501, "not_implemented", "Phase 2 minimal shell has no preview encoder"); }
        public JSONObject setParams(JSONObject body) throws Exception { JSONObject o = new JSONObject(); o.put("ok", false); o.put("message", "Phase 2: use NativeCameraBridge.setParam; MCP setParams is not wired"); return o; }
        public JSONObject startCapture(JSONObject body) throws Exception { shutter(); JSONObject o = new JSONObject(); o.put("ok", true); o.put("status", "accepted"); return o; }
        public JSONObject jobStatus(String jobId) throws Exception { JSONObject o = new JSONObject(); o.put("ok", true); o.put("status", "unknown"); return o; }
        public JSONObject cancelJob(String jobId) throws Exception { JSONObject o = new JSONObject(); o.put("ok", true); o.put("status", "unknown"); return o; }
        public void log(String message) { Log.i(TAG, "MCP_BRIDGE " + message); }
    }

    public NativeCameraBridge getCameraBridge() { return cameraBridge; }
    public String pollSnapshotJson() { return snapshot().toString(); }

    private void attachComposeShell() {
        FrameLayout content = findViewById(android.R.id.content);
        View decorView = getWindow().getDecorView();
        ViewTreeLifecycleOwner.set(decorView, this);
        ViewTreeSavedStateRegistryOwner.set(decorView, this);
        ViewTreeOnBackPressedDispatcherOwner.set(decorView, this);
        ViewTreeLifecycleOwner.set(content, this);
        ViewTreeSavedStateRegistryOwner.set(content, this);
        ViewTreeOnBackPressedDispatcherOwner.set(content, this);
        ViewGroup legacyRoot = (ViewGroup) content.getChildAt(0);
        ViewTreeLifecycleOwner.set(legacyRoot, this);
        ViewTreeSavedStateRegistryOwner.set(legacyRoot, this);
        ViewTreeOnBackPressedDispatcherOwner.set(legacyRoot, this);
        try { previewView = (View) getVal("previewView"); } catch (Throwable t) { previewView = null; }
        for (int i = legacyRoot.getChildCount() - 1; i >= 0; i--) {
            View child = legacyRoot.getChildAt(i);
            if (child != previewView) legacyRoot.removeViewAt(i);
        }
        if (previewView != null) previewView.setVisibility(View.VISIBLE);
        legacyRoot.setBackgroundColor(Color.BLACK);

        analysisView = new AnalysisOverlayView(this);
        legacyRoot.addView(analysisView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ComposeView composeView = new ComposeView(this);
        composeView.setBackgroundColor(Color.TRANSPARENT);
        ViewTreeLifecycleOwner.set(composeView, this);
        ViewTreeSavedStateRegistryOwner.set(composeView, this);
        ViewTreeOnBackPressedDispatcherOwner.set(composeView, this);
        CameraShellHostKt.setCameraShell(composeView, this);
        legacyRoot.addView(composeView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** Minimal analysis overlay: draws the shared analyzer bitmap when peaking/zebra is active. */
    private final class AnalysisOverlayView extends View {
        private final Paint paint = new Paint();
        private Field bitmapField;
        private int lastOverlaySeq = -1;
        AnalysisOverlayView(android.content.Context c) {
            super(c); setClickable(false); setFocusable(false);
            try { bitmapField = Class.forName("app.camprobe.LegacyActivity$Overlay").getDeclaredField("analysisBitmap"); bitmapField.setAccessible(true); } catch (Throwable t) { bitmapField = null; }
        }
        @Override protected void onDraw(Canvas c) {
            try {
                Object ov = getVal("overlay");
                Bitmap bm = bitmapField == null || ov == null ? null : (Bitmap) bitmapField.get(ov);
                boolean any = getBool("peakingEnabled") || getBool("zebraEnabled") || getBool("falseColorEnabled");
                int seq = getInt("overlayPublishSeq");
                // v0.5.8: onDraw rebuilds the view's display list on every invalidate. Skipping the
                // draw when seq was unchanged therefore erased the coloured layer for a beat
                // whenever the 85 ms UI tick raced ahead of the next published preview frame.
                // Always draw the current published buffer; a genuinely new seq simply swaps it.
                if (bm != null && !bm.isRecycled() && any) {
                    float s = getWidth() / 1080f;
                    c.drawBitmap(bm, null, new android.graphics.RectF(0f, 120f * s, getWidth(), 1560f * s), paint);
                    lastOverlaySeq = seq;
                } else {
                    lastOverlaySeq = -1;
                }
                if (any) postInvalidateDelayed(85L); else lastOverlaySeq = -1;
            } catch (Throwable ignored) {}
        }
    }
    public void invalidateAnalysisOverlay() { if (analysisView != null) analysisView.invalidate(); }

    // ---------- reflection helpers (only read/write LegacyActivity private fields) ----------
    private synchronized Field field(String name) throws Exception {
        Field cached = fields.get(name);
        if (cached != null) return cached;
        Field f = LegacyActivity.class.getDeclaredField(name);
        f.setAccessible(true);
        fields.put(name, f);
        return f;
    }
    private Object getVal(String name) throws Exception { return field(name).get(this); }
    private boolean getBool(String name) throws Exception { return field(name).getBoolean(this); }
    private int getInt(String name) throws Exception { return field(name).getInt(this); }
    private void post(Runnable r) { runOnUiThread(r); }

    private void call(String name, Object... args) {
        try {
            Class<?>[] types = new Class<?>[args.length];
            for (int i = 0; i < args.length; i++) {
                if (args[i] instanceof Integer) types[i] = int.class;
                else if (args[i] instanceof Boolean) types[i] = boolean.class;
                else if (args[i] instanceof Float) types[i] = float.class;
                else types[i] = args[i].getClass();
            }
            Method m = LegacyActivity.class.getDeclaredMethod(name, types); m.setAccessible(true); m.invoke(this, args);
        } catch (Throwable t) { Log.w(TAG, "legacy call " + name + " " + t); }
    }

    private String invokeStringOnUi(final String name, final Object... args) {
        java.util.concurrent.FutureTask<String> task = new java.util.concurrent.FutureTask<>(new java.util.concurrent.Callable<String>() {
            public String call() {
                try {
                    Class<?>[] types = new Class<?>[args.length];
                    for (int i = 0; i < args.length; i++) {
                        if (args[i] instanceof String) types[i] = String.class;
                        else if (args[i] instanceof Integer) types[i] = int.class;
                        else if (args[i] instanceof Boolean) types[i] = boolean.class;
                        else if (args[i] instanceof Float) types[i] = float.class;
                        else types[i] = args[i].getClass();
                    }
                    Method m = LegacyActivity.class.getDeclaredMethod(name, types); m.setAccessible(true);
                    return String.valueOf(m.invoke(ComposeCameraActivity.this, args));
                } catch (Throwable t) { Log.e(TAG, "native UI call failed " + name, t); return "{\"ok\":false,\"message\":\"native_error\"}"; }
            }
        });
        runOnUiThread(task);
        try { return task.get(5, java.util.concurrent.TimeUnit.SECONDS); }
        catch (Throwable t) { Log.e(TAG, "native UI wait failed " + name, t); return "{\"ok\":false,\"message\":\"native_timeout\"}"; }
    }

    private SharedPreferences p0() { return getSharedPreferences("thyme108_prefs", MODE_PRIVATE); }

    // ---------- bridge-facing host operations ----------
    public String histogramJson() {
        JSONObject o = new JSONObject();
        try { o.put("seq", getInt("histSeq")); o.put("mode", getInt("histMode")); o.put("waveform", ThymeSettings.WAVEFORM_ON.equals(getVal("waveformMode"))); o.put("ms", ((Number) getVal("histBuildMs")).doubleValue()); o.put("data", String.valueOf(getVal("histBase64"))); } catch (Throwable t) {}
        return o.toString();
    }
    public int histogramSeq() { try { return getInt("histSeq"); } catch (Throwable t) { return -1; } }
    public String rawStatsJson() { try { return String.valueOf(getVal("lastRawStatsJson")); } catch (Throwable t) { return "{}"; } }
    public void histNext() { post(new Runnable() { public void run() { try { int m = (getInt("histMode") + 1) % 3; field("histMode").setInt(ComposeCameraActivity.this, m); p0().edit().putInt("hist_mode", m).apply(); Log.i(TAG, "HIST_MODE " + m); } catch (Throwable t) { Log.w(TAG, "histNext " + t); } } }); }
    public void monitorDraw(String kind, double ms) { if ("waveform".equals(kind)) recordWaveformDraw(ms); }
    public void loupe(final String active) {
        post(new Runnable() { public void run() {
            try {
                boolean enabled = getBool("mfLoupeEnabled");
                boolean want = "1".equals(active) && enabled;
                boolean prev = getBool("mfLoupeRequested");
                if (prev == want) return;
                field("mfLoupeRequested").setBoolean(ComposeCameraActivity.this, want);
                clearLoupeSnapshotCache();
                int seq = loupeSeq();
                ThymeLogger.event("LOUPE_STATE", "event=" + (want ? "request_on" : "request_off") + " requested=" + want
                        + " enabled=" + enabled + " frames=" + seq + " ts=" + SystemClock.elapsedRealtime());
                notifyLoupeStateChanged();
            } catch (Throwable t) { Log.w(TAG, "loupe " + t); }
        }});
    }
    public boolean loupeRequested() { try { return getBool("mfLoupeRequested"); } catch (Throwable t) { return false; } }
    public int loupeSeq() { try { return getInt("loupeFrames"); } catch (Throwable t) { return -1; } }
    public void setLoupeStateListener(Runnable listener) { loupeStateListener = listener; }
    private void notifyLoupeStateChanged() {
        Runnable r = loupeStateListener;
        if (r != null) { try { r.run(); } catch (Throwable t) { Log.w(TAG, "loupe listener " + t); } }
    }
    private void clearLoupeSnapshotCache() {
        synchronized (loupeSnapshotLock) { loupeSnapshotCache = null; loupeSnapshotSeq = -1; }
    }
    /** UI-thread request stop shared by setting-off, onPause and onDestroy; clears cached snapshot references. */
    private void stopLoupeRequest(String reason) {
        try {
            boolean was = getBool("mfLoupeRequested");
            if (was) field("mfLoupeRequested").setBoolean(this, false);
            clearLoupeSnapshotCache();
            if (was) {
                boolean enabled = getBool("mfLoupeEnabled");
                ThymeLogger.event("LOUPE_STATE", "event=request_off requested=false enabled=" + enabled
                        + " frames=" + loupeSeq() + " reason=" + reason + " ts=" + SystemClock.elapsedRealtime());
                notifyLoupeStateChanged();
            }
        } catch (Throwable t) { Log.w(TAG, "stopLoupeRequest " + t); }
    }
    /**
     * Compose-safe snapshot of the current loupeFront centre ROI (96x96 from 864x1152, identical
     * to the verified 3.33x apparent-magnification crop at 400px on a 1080px viewfinder).
     * Only copies when loupeFrames advances and only while a loupe request is active. The copy is
     * made under the legacy PREVIEW_BITMAP_LEASE, returns a new independent Bitmap, and is cached
     * until the next frame or request end. Never call recycle(): old wrappers may still be in
     * RenderThread's pipeline; unreferenced snapshots are left to GC.
     */
    public Bitmap loupeBitmap() {
        try {
            if (!getBool("mfLoupeRequested") || !getBool("mfLoupeEnabled")) return null;
        } catch (Throwable t) { return null; }
        synchronized (loupeSnapshotLock) {
            try {
                int seq = getInt("loupeFrames");
                if (loupeSnapshotCache != null && !loupeSnapshotCache.isRecycled() && loupeSnapshotSeq == seq) return loupeSnapshotCache;
                if (!tryAcquirePreviewBitmapLease()) return loupeSnapshotCache != null && !loupeSnapshotCache.isRecycled() ? loupeSnapshotCache : null;
                try {
                    seq = getInt("loupeFrames");
                    if (loupeSnapshotCache != null && !loupeSnapshotCache.isRecycled() && loupeSnapshotSeq == seq) return loupeSnapshotCache;
                    Object front = getVal("loupeFront");
                    if (!(front instanceof Bitmap)) return null;
                    Bitmap src = (Bitmap) front;
                    if (src.isRecycled() || src.getWidth() != 864 || src.getHeight() != 1152) return null;
                    boolean first = loupeSnapshotCache == null;
                    Bitmap copy = Bitmap.createBitmap(src, LOUPE_SNAPSHOT_LEFT, LOUPE_SNAPSHOT_TOP, LOUPE_SNAPSHOT_SIZE, LOUPE_SNAPSHOT_SIZE);
                    loupeSnapshotCache = copy;
                    loupeSnapshotSeq = seq;
                    if (first) ThymeLogger.event("LOUPE_FRAME", "first_snapshot frames=" + seq + " src=864x1152 roi="
                            + LOUPE_SNAPSHOT_LEFT + "," + LOUPE_SNAPSHOT_TOP + "," + LOUPE_SNAPSHOT_SIZE + "x" + LOUPE_SNAPSHOT_SIZE
                            + " apparentScale=3.33 ts=" + SystemClock.elapsedRealtime());
                    return copy;
                } finally { releasePreviewBitmapLease(); }
            } catch (Throwable t) { Log.w(TAG, "loupeBitmap " + t); return loupeSnapshotCache != null && !loupeSnapshotCache.isRecycled() ? loupeSnapshotCache : null; }
        }
    }
    public void aeb(int stepEv, boolean armed) { post(new Runnable() { public void run() { try { configureAeb(stepEv, armed); } catch (Throwable t) { Log.w(TAG, "aeb " + t); } } }); }
    public void aebConfig(int count, int stepTenths, boolean armed) { post(new Runnable() { public void run() { try { configureAebAdvanced(count, stepTenths, armed); } catch (Throwable t) {} } }); }
    public void aebCancel() { post(new Runnable() { public void run() { try { cancelAebFromUi(); } catch (Throwable t) {} } }); }
    public void focusBracketConfig(int shots, double step, String direction, boolean armed) { post(new Runnable() { public void run() { try { configureFocusBracket(shots, step, direction == null ? "" : direction, armed); } catch (Throwable t) {} } }); }
    public void focusBracketCancel() { post(new Runnable() { public void run() { try { cancelFocusBracketFromUi(); } catch (Throwable t) {} } }); }
    public void rawComputeConfig(String mode, int frames) { post(new Runnable() { public void run() { try { configureRawCompute(mode == null ? "off" : mode, frames); } catch (Throwable t) {} } }); }
    public void rawComputeCancel() { post(new Runnable() { public void run() { try { cancelRawStackFromUi(); } catch (Throwable t) {} } }); }
    public void rawMonoFilterConfig(String filter) { post(new Runnable() { public void run() { try { configureRawMonoFilter(filter == null ? "neutral" : filter, "bridge"); } catch (Throwable t) {} } }); }
    public void wb(String mode, int kelvin, int tint) { post(new Runnable() { public void run() { try { configureWb(mode, kelvin, tint); } catch (Throwable t) {} } }); }
    public void awbLock(boolean on) { post(new Runnable() { public void run() { try { setAwbLockMode(on); } catch (Throwable t) {} } }); }
    public void wbGrayAt(float nx, float ny) { post(new Runnable() { public void run() { try { captureGrayProbeAt(nx, ny); } catch (Throwable t) {} } }); }
    public void wbGrayCancel() { post(new Runnable() { public void run() { try { cancelGrayProbe(); } catch (Throwable t) {} } }); }
    public void aeLock(boolean on) { post(new Runnable() { public void run() { try { setAeLockMode(on); } catch (Throwable t) {} } }); }
    public void independentAe(boolean on, float nx, float ny) { post(new Runnable() { public void run() { try { configureIndependentAe(on, nx, ny); } catch (Throwable t) {} } }); }
    public void aePoint(float nx, float ny) { post(new Runnable() { public void run() { try { updateIndependentAe(nx, ny); } catch (Throwable t) {} } }); }
    public void aeCommit() { post(new Runnable() { public void run() { try { commitIndependentAe(); } catch (Throwable t) {} } }); }

    public String savePreset(String slot, String name) { return invokeStringOnUi("savePresetSlot", slot, name == null ? "" : name); }
    public String applyPreset(String slot) { return invokeStringOnUi("applyPresetSlot", slot); }
    public String resetPreset(String slot) { return invokeStringOnUi("resetPresetSlot", slot); }
    public String exportPresets() { return invokeStringOnUi("exportPresetBackup"); }
    public String importPresets(String json) { return invokeStringOnUi("importPresetBackup", json == null ? "" : json); }
    public String exportPresetFile() { return invokeStringOnUi("exportPresetBackupFile"); }
    public String importPresetFile() { return invokeStringOnUi("importPresetBackupFile"); }
    // v1.1.0 Batch A: additive LUT library + on-demand strip, all state changes on the UI thread.
    public void setFilterStripActive(boolean active) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) super.setFilterStripActive(active, "bridge");
        else post(new Runnable() { public void run() { setFilterStripActive(active); } });
    }
    public String filterStripState() { return filterStripSnapshotJson(); }
    @Override public Bitmap filterStripBaseBitmap() { return super.filterStripBaseBitmap(); }
    @Override public Bitmap renderFilterStripPreview(String look, int intensity) { return super.renderFilterStripPreview(look, intensity); }
    /** Batch B: cached-cube CPU preview for one library LUT from the same ungraded 144px strip base. */
    public Bitmap renderLutStripPreview(String lutId, int intensity) { return super.renderLutStripPreview(lutId, intensity); }
    public String listLuts() { return invokeStringOnUi("listLutsInternal"); }
    public String importLutFromUri(String uri, String optionalName) { return invokeStringOnUi("importLutFromUriString", uri == null ? "" : uri, optionalName == null ? "" : optionalName); }
    public String renameLut(String id, String name) { return invokeStringOnUi("renameLutInternal", id == null ? "" : id, name == null ? "" : name); }
    public String toggleFavoriteLut(String id) { return invokeStringOnUi("toggleFavoriteLutInternal", id == null ? "" : id); }
    public String moveLutOrder(String id, int newIndex) { return invokeStringOnUi("moveLutOrderInternal", id == null ? "" : id, newIndex); }
    public String reorderLuts(String orderedIdsJson) { return invokeStringOnUi("reorderLutsInternal", orderedIdsJson == null ? "" : orderedIdsJson); }
    public String deleteLut(String id) { return invokeStringOnUi("deleteLutInternal", id == null ? "" : id); }
    public String selectLut(String id) { return invokeStringOnUi("selectLutInternal", id == null ? "" : id); }
    private static final int REQ_SAF_PRESET_EXPORT = 6101, REQ_SAF_PRESET_IMPORT = 6102, REQ_SAF_CUBE_IMPORT = 6103;

    public void exportPresetsSaf() { post(new Runnable() { public void run() { try { android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT); i.addCategory(android.content.Intent.CATEGORY_OPENABLE); i.setType("application/json"); i.putExtra(android.content.Intent.EXTRA_TITLE, "thyme108_presets.json"); startActivityForResult(i, REQ_SAF_PRESET_EXPORT); } catch (Throwable t) { Log.w(TAG, "exportPresetsSaf " + t); } } }); }
    public void importPresetsSaf() { post(new Runnable() { public void run() { try { android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT); i.addCategory(android.content.Intent.CATEGORY_OPENABLE); i.setType("application/json"); startActivityForResult(i, REQ_SAF_PRESET_IMPORT); } catch (Throwable t) { Log.w(TAG, "importPresetsSaf " + t); } } }); }
    public void shutter() { post(new Runnable() { public void run() { call("onShutterClick"); } }); }
    public void tripodCancel() { }
    public void hapticDial(int major) { post(new Runnable() { public void run() { call("nativeDialHaptic", major == 0 ? 0 : 1); } }); }
    /** v0.5.4: thumbnail tile opens the native Compose Quick Review instead of jumping to Gallery. */
    public void thumbnail() { post(new Runnable() { public void run() { openQuickReviewInternal(null, false); } }); }
    /** Phase 3 live thumbnail tile: snapshot of LegacyActivity's own thumb ImageView (no extra decode). */
    public Bitmap thumbnailBitmap() {
        try {
            Object v = getVal("thumb");
            if (v instanceof android.widget.ImageView) {
                android.graphics.drawable.Drawable d = ((android.widget.ImageView) v).getDrawable();
                if (d instanceof android.graphics.drawable.BitmapDrawable) return ((android.graphics.drawable.BitmapDrawable) d).getBitmap();
            }
        } catch (Throwable ignored) {}
        return null;
    }
    public void openQuickReview() { post(new Runnable() { public void run() { openQuickReviewInternal(null, false); } }); }
    public String lookProbe() { return lookProbeJson().toString(); }
    public String captureRecords() { JSONArray a = new JSONArray(); synchronized (captureRecordsLock) { for (CaptureRecord r : captureRecords) a.put(r.toJson()); } return a.toString(); }
    public String quickReviewInfo() { return app.thyme108.compose.ui.review.QuickReviewUi.infoJson(); }

    private void openQuickReviewInternal(CaptureRecord preferred, boolean auto) {
        try {
            if (quickReviewVisible) app.thyme108.compose.ui.review.QuickReviewUi.dismiss(this, "reopen");
            if (preferred == null && (getBool("busy") || getBool("b2Active") || getBool("captureCallActive"))) {
                toast("拍摄或保存进行中，稍后打开快检");
                return;
            }
            CaptureRecord rec = preferred != null ? preferred : latestCaptureRecord();
            if (rec == null) rec = historicalLatestRecord();
            if (rec == null) { toast("暂无可快检的照片"); return; }
            app.thyme108.compose.ui.review.QuickReviewUi.open(this, rec.toJson().toString(), auto);
        } catch (Throwable t) {
            Log.w(TAG, "QUICK_REVIEW open fail " + t);
        }
    }

    /** Called by QuickReviewUi.open on the UI thread. */
    public void onQuickReviewOpened(boolean auto) {
        quickReviewVisible = true;
        quickReviewActive = true;
        quickSuspendAssist();
        if (analysisView != null) analysisView.setVisibility(View.INVISIBLE);
        refreshSplashPlateVisibility("quickReviewOpen");
        Log.i(TAG, "QUICK_REVIEW event=open auto=" + auto + " active=true");
    }

    /** Called by QuickReviewUi.dismiss; restores camera assist and the splash plate avoidance. */
    public void onQuickReviewClosed(String reason) {
        quickReviewVisible = false;
        quickReviewActive = false;
        if (analysisView != null) analysisView.setVisibility(View.VISIBLE);
        quickWakeAssist();
        refreshSplashPlateVisibility("quickReviewClosed");
        Log.i(TAG, "QUICK_REVIEW event=close reason=" + reason + " active=false splashPlateHidden=" + splashPlateHidden);
    }

    /** Called after the linked DNG/JPEG/private-copy delete fully succeeded. */
    public void onQuickReviewDeleted(String dngName) {
        final boolean jpegOnly = dngName != null && dngName.startsWith("jpeg:");
        long parsedId = -1L;
        if (jpegOnly) { try { parsedId = Long.parseLong(dngName.substring(5)); } catch (Throwable ignored) {} }
        final long jpegId = parsedId;
        try {
            synchronized (captureRecordsLock) {
                if (jpegOnly) captureRecords.removeIf(r -> r.jpegOnly && r.id == jpegId);
                else if (dngName != null && !dngName.isEmpty()) captureRecords.removeIf(r -> dngName.equals(r.dngName));
            }
        } catch (Throwable ignored) {}
        thumbRefreshSeq++;
        quickRefreshThumbnail();
        toast(jpegOnly ? "已删除独立 JPEG + 私有全分辨率副本" : "已连带删除 DNG + 配对 JPEG + 私有副本");
        Log.i(TAG, "QUICK_REVIEW event=delete ok=true jpegOnly=" + jpegOnly + " dngName=" + dngName + " recordId=" + jpegId
                + " thumbRefreshSeq=" + thumbRefreshSeq + " remainingRecords=" + captureRecordCount());
    }

    public void openQuickReviewGallery(String uri) {
        post(new Runnable() { public void run() {
            try { openGalleryUri(android.net.Uri.parse(uri)); } catch (Throwable t) { Log.w(TAG, "QUICK_REVIEW gallery fail " + t); }
        }});
    }
    public void importLookCubeSaf() { post(new Runnable() { public void run() { try { android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT); i.addCategory(android.content.Intent.CATEGORY_OPENABLE); i.setType("*/*"); i.putExtra(android.content.Intent.EXTRA_ALLOW_MULTIPLE, true); i.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION); startActivityForResult(i, REQ_SAF_CUBE_IMPORT); } catch (Throwable t) { Log.w(TAG, "importLookCubeSaf " + t); } } }); }
    public void master() { post(new Runnable() { public void run() { call("onMasterToggle"); } }); }
    public void flash() { post(new Runnable() { public void run() { call("onFlashClick"); } }); }
    public void meter() { post(new Runnable() { public void run() { call("onMeterClick"); } }); }
    /** Compose main-thread tap entry: returns the committed mode so the hint never trails by one tap. */
    public int flashCycleAndGetMode() { try { call("onFlashClick"); return getInt("flashMode"); } catch (Throwable t) { return -1; } }
    public int meterCycleAndGetMode() { try { call("onMeterClick"); return getInt("meteringMode"); } catch (Throwable t) { return -1; } }
    /** Compose drawer grid tap: commit and return the new 0..5 mode synchronously for the hint. */
    public int gridCycleAndGetMode() {
        try {
            int mode = cycleGridTypeAndGetMode();
            Log.i(TAG, "GRID_COMMIT mode=" + mode + " label=" + ThymeSettings.GRID_NAMES[mode]);
            return mode;
        } catch (Throwable t) {
            Log.e(TAG, "gridCycleAndGetMode", t);
            return -1;
        }
    }
    /** v0.5.9: sync commit of dng_only -> dng_jpeg -> jpeg_only -> dng_only; returns committed mode for same-frame UI hint. */
    public String outputCycleAndGetMode() {
        try {
            String mode = commitOutputMode(ThymeSettings.nextOutputMode(outputMode), "drawer_tile");
            Log.i(TAG, "OUTPUT_COMMIT mode=" + mode + " label=" + ThymeSettings.outputModeLabel(mode));
            return mode;
        } catch (Throwable t) {
            Log.e(TAG, "outputCycleAndGetMode", t);
            return "";
        }
    }
    public String setOutputModeAndGetMode(String requested) {
        try {
            String mode = commitOutputMode(requested, "settings_segment");
            Log.i(TAG, "OUTPUT_COMMIT mode=" + mode + " label=" + ThymeSettings.outputModeLabel(mode));
            return mode;
        } catch (Throwable t) {
            Log.e(TAG, "setOutputModeAndGetMode", t);
            return "";
        }
    }
    public void focus(float designX, float designPageY) { post(new Runnable() { public void run() { nativeTapFocus(designX, designPageY); } }); }
    public void raw() { post(new Runnable() { public void run() { call("cycleRawMode"); } }); }
    public void setParam(String kind, int value) { post(new Runnable() { public void run() { try { nativeSetParam(kind, value); } catch (Throwable t) { Log.e(TAG, "setParam " + kind, t); } } }); }
    public void resetParam(String kind) { post(new Runnable() { public void run() { try { nativeResetParam(kind); } catch (Throwable t) { Log.e(TAG, "resetParam " + kind, t); } } }); }
    public void setting(String key, String value) { post(new Runnable() { public void run() { try { applySetting(key, value); } catch (Throwable t) { Log.e(TAG, "setting " + key, t); } } }); }

    @Override protected void onCaptureSaved(CaptureRecord rec) {
        captureSavedSeq++;
        if (rec != null) latestMediaId = rec.id;
        if (isAutoQuickReviewEnabled() && rec != null && !isFocusBracketSequenceRunning() && !isRawStackSequenceRunning()) {
            openQuickReviewInternal(rec, true);
        }
    }

    private void nativeSetParam(final String kind, final int value) throws Exception {
        if ("iso".equals(kind)) { field("pickerKind").setInt(this, 0); method("setPickerValue", int.class).invoke(this, value); }
        else if ("shutter".equals(kind)) { field("pickerKind").setInt(this, 1); method("setPickerValue", int.class).invoke(this, value); }
        else if ("ev".equals(kind)) { int aeMin = getInt("aeCompMin"); field("pickerKind").setInt(this, 2); method("setPickerValue", int.class).invoke(this, value - aeMin); }
        else if ("wb".equals(kind)) { field("pickerKind").setInt(this, 3); method("setPickerValue", int.class).invoke(this, value); }
        else if ("focus".equals(kind)) { float diopter = value / 1000f; float maxD = ((Number) getVal("maxFocusDiopter")).floatValue(); double t = maxD <= 0f || diopter <= 0f ? 0.0 : Math.pow(Math.min(1.0, diopter / maxD), 1.0 / 1.5); int slider = (int) Math.max(0, Math.min(1000, Math.round(t * 1000))); field("pickerKind").setInt(this, 4); method("setPickerValue", int.class).invoke(this, slider); }
    }
    private void nativeResetParam(final String kind) throws Exception {
        int code = "iso".equals(kind) ? 0 : "shutter".equals(kind) ? 1 : "ev".equals(kind) ? 2 : "wb".equals(kind) ? 3 : 4;
        field("pickerKind").setInt(this, code); method("setPickerAuto").invoke(this);
    }
    private Method method(String name, Class<?>... args) throws Exception { Method m = LegacyActivity.class.getDeclaredMethod(name, args); m.setAccessible(true); return m; }
    private void nativeTapFocus(float designX, float designPageY) { try { if (previewView == null || previewView.getWidth() <= 0 || previewView.getHeight() <= 0) return; float rawX = designX / 430f * previewView.getWidth(); float rawY = designPageY / 932f * previewView.getHeight(); long now = android.os.SystemClock.uptimeMillis(); android.view.MotionEvent up = android.view.MotionEvent.obtain(now, now, android.view.MotionEvent.ACTION_UP, rawX, rawY, 0); try { super.onTouchEvent(up); } finally { up.recycle(); } } catch (Throwable t) { Log.w(TAG, "focus forward " + t); } }

    private void applySetting(String key, String value) throws Exception {
        SharedPreferences p = p0();
        if ("keep".equals(key)) p.edit().putBoolean("keep_camera_state", "1".equals(value)).apply();
        else if ("outputMode".equals(key)) { setOutputModeAndGetMode(value); }
        else if ("skipJpeg".equals(key)) { String wanted = "1".equals(value) ? ThymeSettings.OUTPUT_DNG_ONLY : ThymeSettings.OUTPUT_DNG_JPEG; if (!wanted.equals(outputMode)) setOutputModeAndGetMode(wanted); }
        else if ("grid".equals(key)) {
            int v;
            if ("off".equals(value)) v = ThymeSettings.GRID_OFF;
            else if ("thirds".equals(value)) v = ThymeSettings.GRID_THIRDS;
            else if ("golden".equals(value)) v = ThymeSettings.GRID_GOLDEN;
            else if ("diagonal".equals(value)) v = ThymeSettings.GRID_DIAGONAL;
            else if ("centerCross".equals(value)) v = ThymeSettings.GRID_CENTER_CROSS;
            else if ("nineCross".equals(value)) v = ThymeSettings.GRID_NINE_CROSS;
            else return;
            field("gridType").setInt(this, v);
            SharedPreferences.Editor editor = p.edit().putInt("grid_type", v);
            if (v != ThymeSettings.GRID_OFF) editor.putInt(ThymeSettings.PREF_GRID_LAST_ON, v);
            editor.apply();
            call("refreshDrawerState");
            ThymeLogger.event("GRID", "mode=" + v + " name=" + ThymeSettings.GRID_NAMES[v] + " source=settings");
        }
        else if ("meter".equals(key)) { int v = "average".equals(value) ? 0 : "center".equals(value) ? 1 : 2; field("meteringMode").setInt(this, v); p.edit().putInt("metering_mode", v).apply(); call("updateToolButtons"); call("applyPreviewEvNow"); }
        else if ("histMode".equals(key)) { int m = Math.max(0, Math.min(2, Integer.parseInt(value))); field("histMode").setInt(this, m); p.edit().putInt("hist_mode", m).apply(); }
        else if ("levelEnabled".equals(key)) { p.edit().putBoolean("level_enabled", "1".equals(value)).apply(); if ("1".equals(value)) startLevelSensorIfEnabled(); else stopLevelSensor(); }
        else if ("levelStyle".equals(key)) p.edit().putString(ThymeSettings.PREF_LEVEL_STYLE, ThymeSettings.normalizeLevelStyle(value)).apply();
        else if ("levelTopdownEnabled".equals(key)) p.edit().putBoolean(ThymeSettings.PREF_LEVEL_TOPDOWN_ENABLED, "1".equals(value)).apply();
        else if ("lscEnabled".equals(key)) {
            boolean want = "1".equals(value);
            if (want && isJpegOnlyOutput()) { p.edit().putBoolean("lsc_enabled", false).apply(); ThymeLogger.event("DNG_FEATURE_BYPASS", "feature=lsc requested=on output=jpeg_only effective=off"); }
            else p.edit().putBoolean("lsc_enabled", want).apply();
        }
        else if ("dngLosslessEnabled".equals(key)) {
            boolean want = "1".equals(value);
            if (want && isJpegOnlyOutput()) { p.edit().putBoolean("dng_lossless_enabled", false).apply(); ThymeLogger.event("DNG_FEATURE_BYPASS", "feature=sof3 requested=on output=jpeg_only effective=off"); }
            else p.edit().putBoolean("dng_lossless_enabled", want).apply();
        }
        else if ("peaking".equals(key) || "focusPeakingMode".equals(key)) { String mode = "peaking".equals(key) ? ("1".equals(value) ? "always" : "off") : value; field("focusPeakingMode").set(this, mode); p.edit().putString("focus_peaking", mode).apply(); refreshAssistState("setting_" + key); }
        else if ("peakingColor".equals(key)) { field("peakingColor").set(this, value); p.edit().putString("peaking_color", value).apply(); }
        else if ("peakingSensitivity".equals(key)) { field("peakingSensitivity").set(this, value); p.edit().putString("peaking_sensitivity", value).apply(); }
        else if ("zebra".equals(key)) { boolean on = "1".equals(value); field("zebraEnabled").setBoolean(this, on); p.edit().putBoolean("zebra_enabled", on).apply(); refreshAssistState("setting_zebra"); }
        else if ("zebraThreshold".equals(key)) { int v = Integer.parseInt(value); field("zebraThreshold").setInt(this, v); p.edit().putInt("zebra_threshold", v).apply(); }
        else if ("falseColorEnabled".equals(key)) configureFalseColor("1".equals(value), "setting");
        else if ("waveformMode".equals(key)) configureWaveformMode(value, "setting");
        else if ("cropAspect".equals(key)) configureCropAspect(value, "setting");
        else if ("previewLook".equals(key)) configurePreviewLook(value, "setting");
        else if ("lookIntensity".equals(key)) configureLookIntensity(Integer.parseInt(value), "setting");
        else if ("lookBakeJpeg".equals(key)) configureLookBakeJpeg("1".equals(value) || "true".equalsIgnoreCase(value), "setting");
        else if ("grainStrength".equals(key)) configureGrainStrength(value, "setting");
        else if ("grainSize".equals(key)) configureGrainSize(value, "setting");
        else if ("grainBakeJpeg".equals(key)) configureGrainBakeJpeg("1".equals(value) || "true".equalsIgnoreCase(value), "setting");
        else if ("halationStrength".equals(key)) configureHalationStrength(value, "setting");
        else if ("halationBakeJpeg".equals(key)) configureHalationBakeJpeg("1".equals(value) || "true".equalsIgnoreCase(value), "setting");
        else if ("activeLutId".equals(key) || "selectLut".equals(key)) { if (value != null && !value.isEmpty()) selectLut(value); }
        else if ("filterStripActive".equals(key)) setFilterStripActive("1".equals(value) || "true".equalsIgnoreCase(value));
        else if ("dngLookMetadataEnabled".equals(key)) configureDngLookMetadata("1".equals(value), "setting");
        else if ("autoQuickReview".equals(key)) configureAutoQuickReview("1".equals(value), "setting");
        else if ("handshakeWarningEnabled".equals(key)) {
            boolean on = "1".equals(value);
            field("handshakeWarningEnabled").setBoolean(this, on);
            p.edit().putBoolean(ThymeSettings.PREF_HANDSHAKE_WARNING, on).apply();
            syncGyroRegistration(on ? "setting_handshake_on" : "setting_handshake_off");
        }
        else if ("backlightOffCapture".equals(key)) {
            if ("1".equals(value)) {
                requestEnableRootFeature(ThymeSettings.PREF_BACKLIGHT_OFF_CAPTURE, "compose_dialog_confirm");
            } else {
                p.edit().putBoolean(ThymeSettings.PREF_BACKLIGHT_OFF_CAPTURE, false).commit();
                restoreBacklight("setting_off");
                ThymeLogger.i(TAG, "ROOT_FEATURE_OFF feature=backlightOffCapture source=compose_immediate");
            }
        }
        else if ("lowTempChargeLimit".equals(key)) {
            if ("1".equals(value)) {
                requestEnableRootFeature(ThymeSettings.PREF_LOW_TEMP_CHARGE_LIMIT, "compose_dialog_confirm");
            } else {
                p.edit().putBoolean(ThymeSettings.PREF_LOW_TEMP_CHARGE_LIMIT, false).commit();
                restoreLowTempChargeLimit("setting_off");
                ThymeLogger.i(TAG, "ROOT_FEATURE_OFF feature=lowTempChargeLimit source=compose_immediate");
            }
        }
        else if ("loupeEnabled".equals(key)) {
            boolean on = "1".equals(value);
            p.edit().putBoolean("mf_loupe_enabled", on).apply();
            field("mfLoupeEnabled").setBoolean(this, on);
            if (!on) {
                stopLoupeRequest("setting_off");
                ThymeLogger.event("LOUPE_STATE", "event=setting_off enabled=false requested=false frames=" + loupeSeq() + " ts=" + SystemClock.elapsedRealtime());
            } else ThymeLogger.event("LOUPE_STATE", "event=setting_on enabled=true frames=" + loupeSeq() + " ts=" + SystemClock.elapsedRealtime());
        }
        else if ("volumeShutter".equals(key)) p.edit().putBoolean("volume_shutter_enabled", "1".equals(value)).apply();
        else if ("exifArtistEnabled".equals(key)) p.edit().putBoolean("exif_artist_enabled", "1".equals(value)).apply();
        else if ("exifArtistText".equals(key)) p.edit().putString("exif_artist_text", value == null ? "" : value).apply();
        else if ("exifCopyrightEnabled".equals(key)) p.edit().putBoolean("exif_copyright_enabled", "1".equals(value)).apply();
        else if ("exifCopyrightText".equals(key)) p.edit().putString("exif_copyright_text", value == null ? "" : value).apply();
        else if ("exifGpsEnabled".equals(key)) p.edit().putBoolean("exif_gps_enabled", "1".equals(value)).apply();
        else if ("hapticGear".equals(key)) method("setHapticGear", int.class).invoke(this, Integer.parseInt(value));
        else if ("hapticTest".equals(key)) method("hapticTest", int.class).invoke(this, Integer.parseInt(value));
        else if ("splashSpeedTier".equals(key)) { String t = "fast".equals(value) || "slow".equals(value) ? value : "medium"; splashSpeedTier = t; p.edit().putString("splash_speed_tier", t).apply(); }
        else if ("motionStyle".equals(key)) { String t = "standard".equals(value) ? "standard" : "expressive"; p.edit().putString("motion_style", t).apply(); }
        else if ("motionSpeed".equals(key)) { String t = "fast".equals(value) || "slow".equals(value) ? value : "medium"; p.edit().putString("motion_speed", t).apply(); }
        else if ("minShutter".equals(key)) { String t = ThymeSettings.normalizeMinShutter(value); field("minShutter").set(this, t); p.edit().putString(ThymeSettings.PREF_MIN_SHUTTER, t).apply(); }
        else if ("ettrEnabled".equals(key)) { field("ettrEnabled").setBoolean(this, "1".equals(value)); p.edit().putBoolean(ThymeSettings.PREF_ETTR_ENABLED, "1".equals(value)).apply(); }
        else if ("tripodStabilityTrigger".equals(key)) {
            boolean on = "1".equals(value);
            p.edit().putBoolean(ThymeSettings.PREF_TRIPOD_STABILITY_TRIGGER, on).apply();
            syncGyroRegistration(on ? "setting_tripod_on" : "setting_tripod_off");
        }
        else if ("grayFrames".equals(key)) { int v = ThymeSettings.normalizeGrayFrames(Integer.parseInt(value)); field("grayFrames").setInt(this, v); p.edit().putInt(ThymeSettings.PREF_GRAY_FRAMES, v).apply(); }
        else if ("grayZonePct".equals(key)) { int v = ThymeSettings.normalizeGrayZonePct(Integer.parseInt(value)); field("grayZonePct").setInt(this, v); p.edit().putInt(ThymeSettings.PREF_GRAY_ZONE_PCT, v).apply(); }
        else if ("burstCount".equals(key)) method("setBurstCountValue", int.class).invoke(this, Integer.parseInt(value));
        else if ("burstInterval".equals(key)) method("setBurstIntervalValue", int.class).invoke(this, Integer.parseInt(value));
        else p.edit().putString(key, value == null ? "" : value).apply();
    }

    /** ToolsDrawer 开始定时连拍 / 停止连拍 入口：直连 LegacyActivity 的既有串行连拍状态机。 */
    public void burstAction() { post(new Runnable() { public void run() { try { method("onBurstAction").invoke(ComposeCameraActivity.this); } catch (Throwable t) { Log.w(TAG, "burstAction " + t); } } }); }

    /** 诊断日志：直接接 ThymeLogger 的异步导出（真实写 Download/Thyme108_logs）。 */
    public void exportDiagnostics() { ThymeLogger.exportAsync(this, "manual", new ThymeLogger.Callback() { public void onDone(String message, boolean ok) { Log.i(TAG, "DIAG_EXPORT ok=" + ok + " " + message); android.widget.Toast.makeText(ComposeCameraActivity.this, "导出诊断日志：" + message, android.widget.Toast.LENGTH_LONG).show(); } }); }
    /** 诊断日志：清空 App 私有 logs、内存 PRV 环与 Download/Thyme108_logs 导出文件。 */
    public void clearDiagnostics() { ThymeLogger.clearAsync(this, new ThymeLogger.Callback() { public void onDone(String message, boolean ok) { Log.i(TAG, "DIAG_CLEAR ok=" + ok + " " + message); android.widget.Toast.makeText(ComposeCameraActivity.this, message, android.widget.Toast.LENGTH_SHORT).show(); } }); }

    private JSONObject snapshot() {
        JSONObject o = new JSONObject();
        try {
            o.put("versionName", cachedVersionName);
            int nativeIsoIdx = getInt("isoIdx");
            int manualIso = getInt("manualIso");
            int shutterIdx = getInt("shutterIdx");
            long manualShutter = ((Number) getVal("manualShutterNs")).longValue();
            boolean fAuto = getBool("fAuto");
            float fDiopter = ((Number) getVal("fDiopter")).floatValue();
            int wbIdx = getInt("wbIdx");
            boolean wbAuto = getBool("wbAuto");
            int evUnits = getInt("evCompIndex");
            int rawMode = getInt("rawMode");
            boolean busy = getBool("busy");
            boolean b2Active = getBool("b2Active");
            boolean captureCall = getBool("captureCallActive");
            String statusText = "";
            View sv = (View) getVal("status");
            if (sv instanceof TextView) statusText = ((TextView) sv).getText().toString();
            o.put("native", true);
            o.put("busy", busy);
            o.put("b2Active", b2Active);
            o.put("captureCallActive", captureCall);
            o.put("status", statusText);
            o.put("isoIndex", nativeIsoIdx);
            o.put("isoManual", manualIso > 0);
            o.put("manualIso", manualIso);
            o.put("shutterIndex", shutterIdx);
            o.put("shutterManual", manualShutter > 0L);
            o.put("manualShutterNs", manualShutter);
            o.put("focusAuto", fAuto);
            o.put("fDiopter", fDiopter);
            o.put("wbIndex", wbIdx);
            o.put("wbAuto", wbAuto);
            o.put("wbMode", String.valueOf(getVal("wbMode"))); o.put("wbTempK", getInt("wbTempK")); o.put("wbTint", getInt("wbTint"));
            o.put("awbLocked", getBool("awbLocked")); o.put("aeLocked", getBool("aeLocked"));
            o.put("awbLockAvailable", getBool("awbLockAvailable")); o.put("aeLockAvailable", getBool("aeLockAvailable"));
            o.put("manualPostAvailable", getBool("manualPostAvailable")); o.put("maxRegionsAe", getInt("maxRegionsAe")); o.put("maxRegionsAf", getInt("maxRegionsAf"));
            o.put("lastWbLog", String.valueOf(getVal("lastWbLog")));
            o.put("resultGainR", ((Number) getVal("lastResultGainR")).doubleValue()); o.put("resultGainB", ((Number) getVal("lastResultGainB")).doubleValue());
            o.put("resultAwbMode", getInt("lastResultAwbMode")); o.put("resultCcMode", getInt("lastResultCcMode"));
            o.put("resultAwbLock", Boolean.TRUE.equals(getVal("lastResultAwbLock"))); o.put("resultAeLock", Boolean.TRUE.equals(getVal("lastResultAeLock")));
            o.put("grayProbePending", getBool("grayProbePending")); o.put("grayProbeSeq", getInt("grayProbeSeq")); o.put("grayProbeJson", String.valueOf(getVal("grayProbeJson")));
            o.put("independentAeEnabled", getBool("independentAeEnabled")); o.put("independentAeNx", ((Number) getVal("independentAeNx")).doubleValue()); o.put("independentAeNy", ((Number) getVal("independentAeNy")).doubleValue());
            o.put("evUnits", evUnits);
            o.put("rawMode", rawMode);
            o.put("rotation", getInt("deviceRotation"));
            o.put("afPending", getBool("afTriggerPending"));
            o.put("afState", getInt("lastAfState"));
            o.put("focusD", ((Number) getVal("lastFocusDistance")).doubleValue());
            o.put("peakingColor", String.valueOf(getVal("peakingColor")));
            o.put("peakingSensitivity", String.valueOf(getVal("peakingSensitivity")));
            o.put("focusPeakingMode", String.valueOf(getVal("focusPeakingMode")));
            o.put("zebraThreshold", getInt("zebraThreshold"));
            o.put("assistLoopState", String.valueOf(getVal("assistLoopState")));
            o.put("assistLoopRunning", getBool("assistLoopRunning"));
            o.put("assistLoopStarts", getInt("assistLoopStarts"));
            o.put("assistLoopStops", getInt("assistLoopStops"));
            o.put("overlayPublishSeq", getInt("overlayPublishSeq"));
            o.put("previewFrames", getInt("previewResultFrames"));
            o.put("previewBitmapLease", previewBitmapLeaseStats());
            o.put("previewFrameAgeMs", getVal("previewResultLastAt") == null ? -1L : android.os.SystemClock.elapsedRealtime() - ((Number) getVal("previewResultLastAt")).longValue());
            o.put("analyzerMs", ((Number) getVal("analyzerProcMsAvg")).doubleValue());
            o.put("analyzerLastMs", ((Number) getVal("analyzerProcMsLast")).doubleValue());
            o.put("analyzerFrames", getInt("analyzerFrames"));
            o.put("analyzerEdges", getInt("analyzerEdgeCount"));
            o.put("analyzerZebra", getInt("analyzerZebraCount"));
            o.put("analyzerPeak", getInt("analyzerPeakPixels"));
            o.put("analyzerZebraPixels", getInt("analyzerZebraPixels"));
            o.put("analyzerThresholdY", getInt("analyzerLastZebraThresholdY"));
            o.put("analyzerModeMask", getInt("analyzerLastProcessedMode"));
            o.put("histMode", getInt("histMode"));
            o.put("histSeq", getInt("histSeq"));
            o.put("histMs", ((Number) getVal("histBuildMs")).doubleValue());
            o.put("falseColorEnabled", getBool("falseColorEnabled"));
            o.put("waveformMode", String.valueOf(getVal("waveformMode")));
            o.put("cropAspect", String.valueOf(getVal("cropAspect")));
            o.put("fcComputeMsAvg", ((Number) getVal("falseColorComputeMsAvg")).doubleValue());
            o.put("fcDrawMsAvg", ((Number) getVal("falseColorDrawMsAvg")).doubleValue());
            o.put("waveBuildMsAvg", ((Number) getVal("waveformBuildMsAvg")).doubleValue());
            o.put("waveDrawMsAvg", ((Number) getVal("waveformDrawMsAvg")).doubleValue());
            o.put("waveformFrames", getInt("waveformFrames"));
            o.put("falseColorFrames", getInt("falseColorComputeFrames"));
            ThymeExposureController ec = (ThymeExposureController) getVal("exposureControl");
            double evTrim = evUnits * ((Number) getVal("aeCompStep")).doubleValue();
            double ettrCenter = ThymeExposureController.ettrCenter(evTrim);
            o.put("minShutter", String.valueOf(getVal("minShutter")));
            o.put("minShutterStatus", ec.getMinStatus());
            o.put("minShutterActive", ec.isMinConstraint());
            o.put("exposureServoEngaged", ec.isEngaged());
            o.put("exposureServoIso", ec.getIso());
            o.put("exposureServoExpNs", ec.getExpNs());
            o.put("ceilingFallback", ec.isCeilingFallback());
            o.put("ettrEnabled", getBool("ettrEnabled"));
            o.put("ettrStatus", ec.getEttrStatus());
            o.put("ettrReason", ec.getEttrReason());
            o.put("ettrEngaged", ec.isEttrEngaged());
            o.put("ettrAppliedEv", ec.getAppliedEv());
            o.put("ettrP995", ((Number) getVal("ettrP995")).doubleValue());
            o.put("ettrP990", ((Number) getVal("ettrP990")).doubleValue());
            o.put("ettrTargetCenter", ettrCenter);
            o.put("ettrTargetLow", ettrCenter - ThymeExposureController.ETTR_DEADBAND_Y);
            o.put("ettrTargetHigh", ettrCenter + ThymeExposureController.ETTR_DEADBAND_Y);
            o.put("handshakeWarningEnabled", getBool("handshakeWarningEnabled"));
            o.put("tripodStabilityTrigger", p0().getBoolean(ThymeSettings.PREF_TRIPOD_STABILITY_TRIGGER, false));
            o.put("tripodWaitingStable", tripodWaitingStable);
            o.put("tripodWaitElapsedMs", tripodWaitElapsedMs);
            o.put("tripodWaitTimeoutMs", TRIPOD_TIMEOUT_MS);
            o.put("tripodStableMs", TRIPOD_STABLE_MS);
            o.put("gyroAvailable", gyroAvailable);
            o.put("gyroRegistered", gyroRegistered);
            o.put("gyroWarn", gyroWarn);
            o.put("gyroRate", gyroRate);
            o.put("gyroRaw", gyroRaw);
            o.put("gyroThreshold", gyroThreshold);
            o.put("gyroShutterMs", gyroShutterMs);
            o.put("gyroCallbacks", gyroCallbackCount);
            o.put("grayFrames", getInt("grayFrames"));
            o.put("grayZonePct", getInt("grayZonePct"));
            o.put("grayFramesDone", getInt("grayFramesDone"));
            o.put("grayFramesTarget", getInt("grayFramesTarget"));
            o.put("grayProbeNx", ((Number) getVal("grayProbeNx")).doubleValue());
            o.put("grayProbeNy", ((Number) getVal("grayProbeNy")).doubleValue());
            o.put("actualIso", getInt("lastPreviewActualIso"));
            o.put("actualExpNs", ((Number) getVal("lastPreviewActualExpNs")).longValue());
            o.put("actualAeMode", getInt("lastPreviewActualAeMode"));
            o.put("servoReqIso", getInt("previewReqIso"));
            o.put("servoReqExpNs", ((Number) getVal("previewReqExpNs")).longValue());
            o.put("safPresetSeq", safPresetSeq);
            o.put("safPresetResult", safPresetResult);
            o.put("safPresetState", safPresetState);
            o.put("loupeEnabled", getBool("mfLoupeEnabled"));
            o.put("loupeFrames", getInt("loupeFrames"));
            o.put("loupeMs", ((Number) getVal("loupeGrabMs")).doubleValue());
            o.put("aebArmed", getBool("aebArmed"));
            o.put("aebActive", getBool("aebActive"));
            o.put("aebStepEv", getInt("aebStepEv"));
            o.put("aebCount", getInt("aebShotCount")); o.put("aebStepTenths", getInt("aebStepTenths")); o.put("aebEtaSec", ((Number) getVal("aebEtaSec")).longValue());
            o.put("aebEmaShotMs", ((Number) getVal("aebEmaShotMs")).longValue());
            o.put("aebDone", getInt("aebDone"));
            o.put("aebIndex", getInt("aebIndex"));
            o.put("burstActive", getBool("burstActive"));
            o.put("burstCount", getInt("burstCount"));
            o.put("burstIntervalSec", getInt("burstIntervalSec"));
            o.put("focusBracket", focusBracketStateJson());
            o.put("rawCompute", rawComputeStateJson());
            o.put("levelEnabled", p0().getBoolean("level_enabled", false));
            o.put("levelStyle", ThymeSettings.normalizeLevelStyle(p0().getString(ThymeSettings.PREF_LEVEL_STYLE, ThymeSettings.LEVEL_STYLE_OPTICAL)));
            o.put("levelTopdownEnabled", p0().getBoolean(ThymeSettings.PREF_LEVEL_TOPDOWN_ENABLED, true));
            o.put("backlightOffCapture", p0().getBoolean(ThymeSettings.PREF_BACKLIGHT_OFF_CAPTURE, false));
            o.put("backlightOffActive", backlightOffActive);
            o.put("backlightOriginalBrightness", backlightOriginalBrightness);
            o.put("lowTempChargeLimit", p0().getBoolean(ThymeSettings.PREF_LOW_TEMP_CHARGE_LIMIT, false));
            o.put("lowTempChargeLimitActive", lowTempChargeLimitActive);
            o.put("lowTempChargeLimitReadback", lowTempChargeLimitReadback);
            o.put("lowTempChargeLimitOrig", lowTempChargeLimitOrig);
            o.put("levelRegistered", levelRegistered);
            o.put("levelReady", levelReady);
            o.put("levelGx", (double) levelGx); o.put("levelGy", (double) levelGy); o.put("levelGz", (double) levelGz);
        o.put("levelHz", levelRateHz);
        o.put("levelPeriodUs", 16666);
        o.put("levelSamples", levelSampleCount);
            o.put("volumeShutter", p0().getBoolean("volume_shutter_enabled", true));
            o.put("lscEnabled", p0().getBoolean("lsc_enabled", false));
            o.put("dngLosslessEnabled", p0().getBoolean("dng_lossless_enabled", false));
            o.put("skipJpeg", getBool("skipJpegOnDng"));
            o.put("outputMode", outputMode);
            o.put("outputModeLabel", ThymeSettings.outputModeLabel(outputMode));
            o.put("dngFeaturesAvailable", !isJpegOnlyOutput());
            o.put("rootAuthSeq", rootAuthSeq);
            o.put("rootAuthStatus", rootAuthStatus);
            o.put("rootAuthFeature", rootAuthFeature);
            o.put("rootAuthReason", rootAuthReason);
            o.put("rootAuthElapsedMs", rootAuthElapsedMs);
            o.put("previewReadbackMainCount", previewReadbackMainCount);
            o.put("previewReadbackSkipCount", previewReadbackSkipCount);
            o.put("previewReadbackTimeoutCount", previewReadbackTimeoutCount);
            o.put("previewReadbackWaitMsLast", (double) previewReadbackWaitMsLast);
            o.put("previewReadbackWaitMsMax", (double) previewReadbackWaitMsMax);
            o.put("peaking", getBool("peakingEnabled"));
            o.put("zebra", getBool("zebraEnabled"));
            o.put("countdown", getInt("countdownSec"));
            o.put("countdownRunning", getBool("countdownRunning")); o.put("countdownRemaining", getInt("countdownRemaining"));
            o.put("metering", getInt("meteringMode"));
            o.put("grid", getInt("gridType"));
            o.put("flashMode", getInt("flashMode"));
            SharedPreferences p = getSharedPreferences("thyme108_prefs", MODE_PRIVATE);
            for (String slot : new String[]{"C1", "C2", "C3"}) {
                o.put("preset" + slot + "Saved", p.contains("preset_v1_" + slot));
                o.put("preset" + slot + "Name", p.getString("preset_name_" + slot, ""));
            }
            o.put("keepState", p.getBoolean("keep_camera_state", true));
            o.put("splashSpeedTier", splashSpeedTier);
            o.put("motionStyle", "standard".equals(p.getString("motion_style", "expressive")) ? "standard" : "expressive");
            o.put("motionSpeed", p.getString("motion_speed", "medium"));
            o.put("splashActive", splashActive);
            o.put("splashComposeFirstFrame", composeFirstFrameReady);
            o.put("splashPlateAlpha", splashPlate == null ? 0.0 : (double) splashPlate.getAlpha());
            o.put("splashShimmerEnabled", splashShimmerEnabled);
            o.put("splashShimmerRunning", splashPlate != null && splashPlate.isShimmerRunning());
            // Hotfix v0.4.2 evidence fields: previewView alpha / view-stack z-order.
            o.put("previewAlpha", previewView == null ? -1.0 : (double) previewView.getAlpha());
            o.put("previewVisible", previewView != null && previewView.getVisibility() == View.VISIBLE);
            o.put("analysisVisible", analysisView != null && analysisView.getVisibility() == View.VISIBLE);
            try {
                ViewGroup content = findViewById(android.R.id.content);
                ViewGroup legacy = content != null && content.getChildCount() > 0 && content.getChildAt(0) instanceof ViewGroup ? (ViewGroup) content.getChildAt(0) : null;
                if (legacy != null) {
                    o.put("legacyChildCount", legacy.getChildCount());
                    o.put("previewIndex", legacy.indexOfChild(previewView));
                    o.put("analysisIndex", legacy.indexOfChild(analysisView));
                }
            } catch (Throwable ignored) {}
            try { o.put("hapticGear", getInt("hapticGear")); } catch (Throwable ignored) { o.put("hapticGear", 1); }
            try { o.put("rawStatsSeq", getInt("rawStatsSeq")); } catch (Throwable ignored) { o.put("rawStatsSeq", 0); }
            o.put("captureSavedSeq", captureSavedSeq);
            o.put("latestMediaId", latestMediaId);
            o.put("exifArtistEnabled", p.getBoolean("exif_artist_enabled", false));
            o.put("exifArtistText", p.getString("exif_artist_text", ""));
            o.put("exifCopyrightEnabled", p.getBoolean("exif_copyright_enabled", false));
            o.put("exifCopyrightText", p.getString("exif_copyright_text", ""));
            o.put("exifGpsEnabled", p.getBoolean("exif_gps_enabled", false));
            o.put("previewLook", String.valueOf(getVal("previewLook")));
            o.put("lookIntensity", ThymeSettings.normalizeLookIntensity(((Number) getVal("lookIntensity")).intValue()));
            o.put("lookBakeJpeg", getBool("lookBakeJpeg"));
            o.put("activeLutId", String.valueOf(getVal("activeLutId")));
            o.put("lookLabel", ThymeSettings.lookLabel(String.valueOf(getVal("previewLook"))));
            int lutCount = 0;
            try { ThymeLutLibrary lib = (ThymeLutLibrary) getVal("lutLibrary"); if (lib != null && lib.loadError().isEmpty()) lutCount = lib.size(); } catch (Throwable ignored) {}
            o.put("lutCount", lutCount);
            o.put("filterStripActive", getBool("filterStripActive"));
            o.put("filterStripSeq", getInt("filterStripSeq"));
            o.put("filterStripBuilds", getInt("filterStripBuilds"));
            o.put("dngLookMetadataEnabled", getBool("dngLookMetadataEnabled"));
            o.put("autoQuickReview", getBool("autoQuickReview"));
            o.put("lookRenderMode", String.valueOf(getVal("lookRenderMode")));
            o.put("lookSurfaceFps", ((Number) getVal("lookSurfaceFps")).doubleValue());
            o.put("lookCubeName", String.valueOf(getVal("cubeName")));
            o.put("lookCubeSize", getInt("cubeSize"));
            o.put("lookError", String.valueOf(getVal("lookLastError")));
            o.put("grainStrength", ThymeSettings.normalizeGrainStrength(String.valueOf(getVal("grainStrength"))));
            o.put("grainSize", ThymeSettings.normalizeGrainSize(String.valueOf(getVal("grainSize"))));
            o.put("grainBakeJpeg", getBool("grainBakeJpeg"));
            o.put("grainRenderMode", String.valueOf(getVal("grainRenderMode")));
            o.put("grainError", String.valueOf(getVal("grainLastError")));
            o.put("halationStrength", ThymeSettings.normalizeHalationStrength(String.valueOf(getVal("halationStrength"))));
            o.put("halationBakeJpeg", getBool("halationBakeJpeg"));
            o.put("halationRenderMode", String.valueOf(getVal("halationRenderMode")));
            o.put("halationError", String.valueOf(getVal("halationLastError")));
            o.put("quickReviewOpen", quickReviewVisible);
            o.put("thumbRefreshSeq", thumbRefreshSeq);
            o.put("captureRecordCount", captureRecordCount());
            o.put("safCubeSeq", safCubeSeq);
            o.put("safCubeResult", safCubeResult);
            o.put("safCubeState", safCubeState);
        } catch (Throwable t) {
            try { o.put("error", t.toString()); } catch (Throwable ignored) {}
        }
        try { if (!o.has("error")) o.put("error", JSONObject.NULL); } catch (Throwable ignored) {}
        return o;
    }
}
