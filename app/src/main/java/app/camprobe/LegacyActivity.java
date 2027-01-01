package app.camprobe;

import app.thyme108.compose.BuildConfig;

import android.Manifest;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.ContentUris;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.SurfaceTexture;
import android.graphics.YuvImage;
import android.database.Cursor;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.RggbChannelVector;
import android.hardware.camera2.params.ColorSpaceTransform;
import android.hardware.camera2.params.MeteringRectangle;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.media.Image;
import android.media.ImageReader;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.Log;
import android.util.Rational;
import android.util.Size;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.OrientationEventListener;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public class LegacyActivity extends Activity implements TextureView.SurfaceTextureListener {
    private static final String TAG = "THYME108";
    private static final int W = 12032;
    private static final int H = 9024;
    private static final int SESSION_MODE = 0x9004;

    private TextureView previewView;
    private Overlay overlay;
    private View shutter;
    private ImageView thumb;
    private TextView status;
    private SeekBar evBar;

    private HandlerThread workerThread;
    private Handler worker;
    private CameraManager cm;
    private CameraDevice device;
    private CameraCaptureSession previewSession;
    private volatile CameraCaptureSession captureSession = null;
    private volatile CountDownLatch activeCaptureLatch = null;
    private volatile boolean captureTimedOut = false;
    private volatile boolean captureNeedReopen = false;
    private volatile boolean recoveringCamera = false;
    private int recoveryAttempts = 0;
    // Explicit camera lifecycle state machine. All transitions that touch Camera2 run on worker.
    private static final int CAM_CLOSED = 0, CAM_OPENING = 1, CAM_PREVIEW_CONFIG = 2, CAM_READY = 3, CAM_BACKOFF = 4, CAM_RECONFIGURING = 5;
    private volatile int cameraState = CAM_CLOSED;
    private volatile int cameraGeneration = 0;
    private volatile boolean lifecyclePaused = false;
    private volatile boolean previewSurfaceReady = false;
    private volatile long lifecycleResumeToken = 0L;
    private volatile long lifecyclePausedAt = 0L, lastCameraCloseAt = 0L, lastCameraReadyAt = 0L, lastOpenStartedAt = 0L;
    private static final long RESUME_SETTLE_MS = 350L;
    private static final long STILL_CAPTURE_TIMEOUT_MS = 12000L;
    private static final long PREVIEW_PUSH_INTERVAL_MS = 40L;
    private Size previewSize = new Size(1920, 1440);
    private volatile boolean busy = false;
    private volatile boolean b2Active = false;
    private volatile boolean captureCallActive = false;
    private volatile ThymeB2Bridge.Session b2Session = null;
    private int ev = 0;
    private TextView isoText, shutterText, evText, wbText, fText;
    private int wbIdx = 40; // wbIdx 40 = 6000K in the manual-only scale
    private boolean wbAuto = true;
    private boolean fAuto = true;
    private static final String[] EV_PRESETS = {"-4","-3","-2","-1","0","1","2","3","4"};
    private static final String[] WB_PRESETS = buildWbPresets();
    // Legacy v0.4 focus stops are read only for migrating old prefs; UI is continuous dioptres now.
    private static final float[] LEGACY_F_DIOPTERS = {0f, 0.5f, 1f, 1.5f, 2f, 3f, 4f, 5f, 6f, 8f, 10f};
    private static final int F_SLIDER_MAX = 1000;
    private static final float ISO_STEP_PX = 20f; // comfortable px per 50-ISO step; ruler scrolls horizontally
    private static final float F_STEP_PX = 1.5f;   // one integer step about every 1.5px while dragging
    private static final float F_GAMMA = 1.5f;
    private int hardwareMinIso = 50, hardwareMaxIso = 1600, hardwareMaxAnalogIso = 1600;
    private int minIso = 50, maxIso = 6400;
    private int[] isoPresets = {50, 100}; // rebuilt from hardware minimum before buildUi()
    private long hardwareMinExposureNs = 84120L, hardwareMaxExposureNs = 32086534995L;
    private float maxFocusDiopter = 10f;
    private volatile float hyperfocalDiopter = -1f;
    private volatile int focusDistanceCalibration = -1;
    private volatile String maxFocusDiopterSource = "fallback_default_10D";
    private volatile float fDiopter = 0f;
    private int fSlider = 0;
    private HistogramView histView;
    private TextView rawBadge;
    private LinearLayout pickerPanel;
    private RulerView pickerRuler;
    private TextView pickerTitle;
    private TextView autoBtn;
    // ---- v0.7: precise EV, master A/M, top tools, drawer, timers and preview analysis ----
    private int evCompIndex = 0;
    private static final float EV_STEP_PX = 20f;
    private TextView masterBtn, countdownText;
    private V071GlyphView flashBtn, meterBtn, menuBtn;
    private LinearLayout topTools, drawerPanel, burstPanel;
    private V071DrawerItem itemSettings, itemGrid, itemBurst, itemStore, itemPeak, itemZebra;
    private TextView[] cdCells;
    private View[] cdViews;
    private V071GlyphView cdClock;
    private TextView[] burstCountCells, burstIntervalCells;
    private TextView burstStartButton;
    private ValueAnimator drawerAnimator;
    private int toolsTargetTx = 0, toolsTargetTy = 0;
    private LinearLayout paramBar;
    private FrameLayout.LayoutParams paramBarLp;
    private volatile int flashMode = 0; // 0 off, 1 auto, 2 single, 3 torch
    private volatile boolean flashInfoAvailable = false;
    private volatile int lastPreviewResultFlashMode = -1, lastPreviewResultFlashState = -1;
    private volatile String lastPreviewFlashReqSig = "", lastPreviewFlashResultSig = "", lastStillPartialFlashSig = "";
    // v0.9.8 shared preview-assist state. peakingEnabled is the resolved active state (mode + MF).
    private volatile boolean peakingEnabled = false, zebraEnabled = false;
    private volatile String focusPeakingMode = "off";      // off | mf | always
    private volatile int zebraThreshold = 95;              // 90 | 95 | 98 (% of 8-bit Y')
    private volatile String peakingColor = "red";          // red | green | yellow | white
    private volatile String peakingSensitivity = "medium"; // low | medium | high
    // v0.9.12 batch 1: exposure monitor overlays and lossless DNG composition metadata.
    private volatile boolean falseColorEnabled = false;
    private volatile String waveformMode = ThymeSettings.WAVEFORM_OFF; // off | on (independent from histMode 0/1/2)
    private volatile String cropAspect = ThymeSettings.CROP_43;
    private volatile String captureCropAspect = ThymeSettings.CROP_43;
    private volatile int analyzerFalseColorPixels = 0;
    private volatile float falseColorComputeMsLast = 0f, falseColorComputeMsAvg = 0f;
    private volatile int falseColorComputeFrames = 0, falseColorDrawFrames = 0, waveformFrames = 0;
    private volatile float falseColorDrawMsLast = 0f, falseColorDrawMsAvg = 0f;
    private volatile float waveformBuildMsLast = 0f, waveformBuildMsAvg = 0f;
    private volatile float waveformDrawMsLast = 0f, waveformDrawMsAvg = 0f;
    private volatile int waveformDrawFrames = 0;
    // v0.9.13 batch 2: software exposure supervisor (min_shutter + ETTR) and multi-frame gray card.
    private final ThymeExposureController exposureControl = new ThymeExposureController();
    private volatile String minShutter = ThymeSettings.MIN_SHUTTER_OFF;
    private volatile boolean ettrEnabled = false;
    private volatile boolean handshakeWarningEnabled = false;
    private volatile int grayFrames = 5, grayZonePct = 16;
    // v0.9.14 batch 3: GPU-only preview Looks and session-local quick-review records.
    private volatile String previewLook = ThymeSettings.LOOK_OFF;
    private volatile boolean dngLookMetadataEnabled = false, autoQuickReview = false;
    private volatile String captureLook = ThymeSettings.LOOK_OFF;
    private volatile boolean captureDngLookMetadata = false;
    private volatile int lookIntensity = ThymeSettings.DEFAULT_LOOK_INTENSITY;
    private volatile boolean lookBakeJpeg = false;
    // v1.3.0 organic film grain: persisted controls, capture snapshot and GPU preview state.
    private volatile String grainStrength = ThymeSettings.GRAIN_OFF;
    private volatile String grainSize = ThymeSettings.GRAIN_FINE;
    private volatile boolean grainBakeJpeg = false;
    private volatile String grainRenderMode = "off", grainLastError = "";
    private volatile String captureGrainStrength = ThymeSettings.GRAIN_OFF, captureGrainSize = ThymeSettings.GRAIN_FINE;
    private volatile boolean captureGrainBakeJpeg = false;
    private volatile long captureGrainSeed = 0L;
    private final java.util.concurrent.atomic.AtomicLong grainSeedSeq = new java.util.concurrent.atomic.AtomicLong(0L);
    private volatile boolean lastPairedJpegGrainBaked = false;
    private RuntimeShader grainRuntimeShader = null;
    private RenderEffect grainRenderEffect = null;
    private static final int GRAIN_PREVIEW_SEED = 0x108A53;
    // v1.4.0 Batch 2: warm red halation preview/capture state. Independent of look/grain bake switches.
    private volatile String halationStrength = ThymeSettings.HALATION_OFF;
    private volatile boolean halationBakeJpeg = false;
    private volatile String halationRenderMode = "off", halationLastError = "";
    private volatile String captureHalationStrength = ThymeSettings.HALATION_OFF;
    private volatile boolean captureHalationBakeJpeg = false;
    private volatile boolean lastPairedJpegHalationBaked = false;
    private RuntimeShader halationRuntimeShader = null;
    private RenderEffect halationRenderEffect = null;
    private volatile String activeLutId = "";
    private String loadedCubeId = "";
    private ThymeCube activeCubeData = null;
    ThymeLutLibrary lutLibrary = null;
    private volatile int captureLookIntensity = ThymeSettings.DEFAULT_LOOK_INTENSITY;
    private volatile boolean captureLookBakeJpeg = false;
    private volatile String captureActiveLutId = "";
    private volatile ThymeCube captureCubeData = null;
    private volatile boolean lastPairedJpegBaked = false;
    // v1.2.0 mono108 capture-time snapshots keep DNG synthesis and paired JPEG on one filter.
    private volatile boolean captureMonoActive = false, lastPairedJpegMono = false;
    private volatile String captureMonoFilter = ThymeSettings.RAW_MONO_NEUTRAL;
    // v1.1.0 Batch A: on-demand single-source ungraded filter-strip thumbnail. No buffers are
    // allocated or sampled until setFilterStripActive(true); cadence is capped at ~7.14 fps.
    private static final long FILTER_STRIP_INTERVAL_MS = 140L;
    private volatile boolean filterStripActive = false;
    private Bitmap filterStripA = null, filterStripB = null;
    private volatile Bitmap filterStripFront = null;
    private int[] filterStripPixelsA = null, filterStripPixelsB = null;
    private volatile int filterStripSeq = 0, filterStripBuilds = 0, filterStripWidth = 0, filterStripHeight = 0;
    private volatile long filterStripLastBuildAt = 0L, filterStripLastMs = 0L;
    private long lastFilterStripSampleAt = 0L;
    protected volatile boolean quickReviewActive = false;
    private volatile String lookRenderMode = "off", lookLastError = "";
    private volatile String cubeName = "";
    private volatile int cubeSize = 0;
    private volatile int lookSurfaceFrames = 0;
    private long lookFpsWindowStartMs = 0L;
    private int lookFpsWindowPreviewStart = 0;
    private volatile float lookSurfaceFps = 0f;
    private volatile int lookProbeSeq = 0;
    private volatile float lookProbeMeanR = 0f, lookProbeMeanG = 0f, lookProbeMeanB = 0f, lookProbeMeanLuma = 0f;
    private final int[] lookProbeHistR = new int[64], lookProbeHistG = new int[64], lookProbeHistB = new int[64];
    private Bitmap cubeLutBitmap = null;
    private RuntimeShader cubeRuntimeShader = null;
    private RenderEffect cubeRenderEffect = null;
    private volatile float focusTapNx = 0.5f, focusTapNy = 0.5f;
    private volatile float captureFocusNx = 0.5f, captureFocusNy = 0.5f;
    protected final ArrayDeque<CaptureRecord> captureRecords = new ArrayDeque<CaptureRecord>();
    protected final Object captureRecordsLock = new Object();
    private volatile ThymeRawStats.Result lastRawStatsResult = null;
    private volatile Uri lastPairedJpegUri = null;
    private volatile String lastPairedJpegPath = null;
    private static final int CUBE_MAX_BYTES = 4 * 1024 * 1024;
    private static final int CUBE_MAX_SIZE = 33;
    private static final String CUBE_AGSL =
            "uniform shader inputShader;\n" +
            "uniform shader lutTexture;\n" +
            "uniform float lutSize;\n" +
            "uniform float intensity;\n" +
            "uniform float3 domainMin;\n" +
            "uniform float3 domainMax;\n" +
            "half4 main(float2 coord) {\n" +
            "  half4 src = inputShader.eval(coord);\n" +
            "  float3 original = clamp(float3(src.rgb), 0.0, 1.0);\n" +
            "  float3 c = original;\n" +
            "  float3 span = max(domainMax - domainMin, float3(0.000001));\n" +
            "  float3 t = clamp((c - domainMin) / span, 0.0, 1.0);\n" +
            "  float n = lutSize;\n" +
            "  float3 pos = t * (n - 1.0);\n" +
            "  float r0 = floor(pos.r); float g0 = floor(pos.g); float b0 = floor(pos.b);\n" +
            "  float r1 = min(r0 + 1.0, n - 1.0); float g1 = min(g0 + 1.0, n - 1.0); float b1 = min(b0 + 1.0, n - 1.0);\n" +
            "  float fr = pos.r - r0; float fg = pos.g - g0; float fb = pos.b - b0;\n" +
            "  float3 c000 = float3(lutTexture.eval(float2(b0 * n + r0 + 0.5, g0 + 0.5)).rgb);\n" +
            "  float3 c100 = float3(lutTexture.eval(float2(b0 * n + r1 + 0.5, g0 + 0.5)).rgb);\n" +
            "  float3 c010 = float3(lutTexture.eval(float2(b0 * n + r0 + 0.5, g1 + 0.5)).rgb);\n" +
            "  float3 c110 = float3(lutTexture.eval(float2(b0 * n + r1 + 0.5, g1 + 0.5)).rgb);\n" +
            "  float3 c001 = float3(lutTexture.eval(float2(b1 * n + r0 + 0.5, g0 + 0.5)).rgb);\n" +
            "  float3 c101 = float3(lutTexture.eval(float2(b1 * n + r1 + 0.5, g0 + 0.5)).rgb);\n" +
            "  float3 c011 = float3(lutTexture.eval(float2(b1 * n + r0 + 0.5, g1 + 0.5)).rgb);\n" +
            "  float3 c111 = float3(lutTexture.eval(float2(b1 * n + r1 + 0.5, g1 + 0.5)).rgb);\n" +
            "  float3 c00 = mix(c000, c100, fr); float3 c10 = mix(c010, c110, fr);\n" +
            "  float3 c01 = mix(c001, c101, fr); float3 c11 = mix(c011, c111, fr);\n" +
            "  float3 graded = clamp(mix(mix(c00, c10, fg), mix(c01, c11, fg), fb), 0.0, 1.0);\n" +
            "  float3 outColor = mix(original, graded, clamp(intensity, 0.0, 1.0));\n" +
            "  return half4(half3(clamp(outColor, 0.0, 1.0)), src.a);\n" +
            "}\n";
    /**
     * v1.3.0 GRAIN_AGSL. Same model as look_bake_jni.c: stateless three-layer rotated
     * equilateral-triangle 2D Simplex noise (fine 1400/2300/3550, coarse 750/1250/1950 cells per
     * short edge), radial R^2=0.5 kernel, pure-float two-round cross hash, layer weights
     * 0.50/0.38/0.28 and gain 1.635. Seed offsets use fract(seedf * 1021 + salt), matching the
     * native 24-bit-normalised seed. Asymmetric BT.601 Y weight and the strength/size amplitude
     * table are unchanged. Uniform resolution supplies min(w,h) normalisation. The preview uses a
     * fixed seed so the live image never crawls like video noise; baked JPEG uses a fresh
     * per-shutter seed.
     */
    private static final String GRAIN_AGSL =
            "uniform shader inputShader;\n" +
            "uniform float2 resolution;\n" +
            "uniform float grainStrength;\n" +
            "uniform float grainSize;\n" +
            "uniform float grainSeed;\n" +
            "float grainFract(float v) { return v - floor(v); }\n" +
            "float grainHash(float ix, float iy, float s) {\n" +
            "  float a = grainFract(ix * 0.3183099 + iy * 0.3678794 + s * 0.2718282);\n" +
            "  float b = grainFract(ix * 0.1732051 - iy * 0.2236068 + s * 0.4142136);\n" +
            "  float c = grainFract((a + 1.618034) * (b + 2.718282) * 17.31);\n" +
            "  float a2 = grainFract(a + c * 7.13 + b * 3.71);\n" +
            "  float b2 = grainFract(b + c * 11.37 + a * 5.19);\n" +
            "  return 2.0 * grainFract((a2 * b2 + c) * 43.7585) - 1.0;\n" +
            "}\n" +
            "float grainKernel(float dx, float dy) {\n" +
            "  float q = max(0.0, 0.5 - (dx * dx + dy * dy));\n" +
            "  return q * q * q * q * 16.0;\n" +
            "}\n" +
            "float grainLayer(float2 p, float freq, float ca, float sa, float2 off, float salt, float seed, float invShort) {\n" +
            "  float u = (p.x * ca - p.y * sa) * invShort * freq + off.x;\n" +
            "  float v = (p.x * sa + p.y * ca) * invShort * freq + off.y;\n" +
            "  float t = (u + v) * 0.36602540378;\n" +
            "  float i = floor(u + t); float j = floor(v + t);\n" +
            "  float tt = (i + j) * 0.21132486540;\n" +
            "  float x0 = u - (i - tt); float y0 = v - (j - tt);\n" +
            "  float i1 = x0 > y0 ? 1.0 : 0.0; float j1 = x0 > y0 ? 0.0 : 1.0;\n" +
            "  float x1 = x0 - i1 + 0.21132486540; float y1 = y0 - j1 + 0.21132486540;\n" +
            "  float x2 = x0 - 1.0 + 2.0 * 0.21132486540; float y2 = y0 - 1.0 + 2.0 * 0.21132486540;\n" +
            "  float w0 = grainKernel(x0, y0); float w1 = grainKernel(x1, y1); float w2 = grainKernel(x2, y2);\n" +
            "  float s = grainFract(seed * 1021.0 + salt);\n" +
            "  return w0 * grainHash(i, j, s) + w1 * grainHash(i + i1, j + j1, s) + w2 * grainHash(i + 1.0, j + 1.0, s);\n" +
            "}\n" +
            "float grainWeight(float y) {\n" +
            "  if (y <= 0.0 || y >= 1.0) return 0.0;\n" +
            "  float sh = clamp(y / 0.18, 0.0, 1.0); sh = sh * sh * (3.0 - 2.0 * sh);\n" +
            "  float hi = clamp((y - 0.74) / 0.16, 0.0, 1.0); hi = hi * hi * (3.0 - 2.0 * hi);\n" +
            "  return sh * (1.0 - hi);\n" +
            "}\n" +
            "half4 main(float2 coord) {\n" +
            "  half4 src = inputShader.eval(coord);\n" +
            "  float3 rgb = float3(src.rgb);\n" +
            "  float y = dot(rgb, float3(0.299, 0.587, 0.114));\n" +
            "  float w = grainWeight(y);\n" +
            "  if (w <= 0.0) return src;\n" +
            "  float shortSide = max(min(resolution.x, resolution.y), 1.0);\n" +
            "  float invShort = 1.0 / shortSide;\n" +
            "  bool fine = grainSize < 0.5;\n" +
            "  float f0 = fine ? 1400.0 : 750.0;\n" +
            "  float f1 = fine ? 2300.0 : 1250.0;\n" +
            "  float f2 = fine ? 3550.0 : 1950.0;\n" +
            "  float amp = grainStrength < 1.5 ? (fine ? 5.0 : 5.2) : (fine ? 11.5 : 12.0);\n" +
            "  float seed = grainSeed;\n" +
            "  float n0 = grainLayer(coord, f0, 0.94275467, 0.33348709, float2(11.3, 47.9), 0.0, seed, invShort);\n" +
            "  float n1 = grainLayer(coord, f1, -0.30901699, 0.95105652, float2(73.7, 19.1), 0.61803399, seed, invShort);\n" +
            "  float n2 = grainLayer(coord, f2, -0.80901699, -0.58778525, float2(37.1, 91.7), 0.38196601, seed, invShort);\n" +
            "  float sum = 0.50 * n0 + 0.38 * n1 + 0.28 * n2;\n" +
            "  float delta = amp * w * (sum * 1.635) / 255.0;\n" +
            "  rgb = clamp(rgb + float3(delta), 0.0, 1.0);\n" +
            "  return half4(half3(rgb), src.a);\n" +
            "}\n";
    /**
     * v1.4.0 HALATION_AGSL fallback preview. RenderEffect is a single-input functional tree; a
     * hardware createBlurEffect branch cannot be added back to the unblurred original without a
     * second multi-input blend node. This single-pass RuntimeShader therefore evaluates two
     * rotated 8-tap rings (inner 1.15 sigma, outer 2.35 sigma) plus centre, with radial weights
     * 0.18 / 0.52 / 0.30 approximating the native separable Gaussian. Each tap extracts only
     * soft-knee BT.601 excess above 0.72, then the blurred scalar is tinted (1.0, 0.22, 0.03)
     * and added to the colour/LUT result before the unchanged GRAIN_AGSL outer stage.
     */
    private static final String HALATION_AGSL =
            "uniform shader inputShader;\n" +
            "uniform float2 resolution;\n" +
            "uniform float halationStrength;\n" +
            "uniform float halationSigma;\n" +
            "float halationExcessAt(float2 p) {\n" +
            "  float2 lim = max(resolution - float2(1.0), float2(0.0));\n" +
            "  half4 s = inputShader.eval(clamp(p, float2(0.0), lim));\n" +
            "  float y = dot(float3(s.rgb), float3(0.299, 0.587, 0.114));\n" +
            "  float t = clamp((y - 0.72) / 0.28, 0.0, 1.0);\n" +
            "  return t * t * (3.0 - 2.0 * t);\n" +
            "}\n" +
            "half4 main(float2 coord) {\n" +
            "  half4 src = inputShader.eval(coord);\n" +
            "  if (halationStrength < 0.5) return src;\n" +
            "  float sigma = max(halationSigma, 0.5);\n" +
            "  float2 di = float2(0.92387953, 0.38268343) * (1.15 * sigma);\n" +
            "  float2 dj = float2(0.38268343, 0.92387953) * (1.15 * sigma);\n" +
            "  float2 dro = float2(0.70710678, 0.70710678) * (2.35 * sigma);\n" +
            "  float2 dx = float2(2.35 * sigma, 0.0);\n" +
            "  float e = 0.18 * halationExcessAt(coord);\n" +
            "  e += 0.065 * (halationExcessAt(coord + di) + halationExcessAt(coord - di)\n" +
            "              + halationExcessAt(coord + dj) + halationExcessAt(coord - dj));\n" +
            "  float2 ri = float2(0.92387953, -0.38268343) * (1.15 * sigma);\n" +
            "  float2 rj = float2(0.38268343, -0.92387953) * (1.15 * sigma);\n" +
            "  e += 0.065 * (halationExcessAt(coord + ri) + halationExcessAt(coord - ri)\n" +
            "              + halationExcessAt(coord + rj) + halationExcessAt(coord - rj));\n" +
            "  e += 0.0375 * (halationExcessAt(coord + dx) + halationExcessAt(coord - dx)\n" +
            "               + halationExcessAt(coord + float2(0.0, 2.35 * sigma))\n" +
            "               + halationExcessAt(coord - float2(0.0, 2.35 * sigma)));\n" +
            "  e += 0.0375 * (halationExcessAt(coord + dro) + halationExcessAt(coord - dro)\n" +
            "               + halationExcessAt(coord + float2(dro.x, -dro.y))\n" +
            "               + halationExcessAt(coord + float2(-dro.x, dro.y)));\n" +
            "  float gain = halationStrength < 1.5 ? 0.22 : 0.42;\n" +
            "  float3 warm = float3(1.0, 0.22, 0.03);\n" +
            "  float3 rgb = clamp(float3(src.rgb) + warm * (e * gain), 0.0, 1.0);\n" +
            "  return half4(half3(rgb), src.a);\n" +
            "}\n";
    private volatile float ettrP995 = -1f, ettrP990 = -1f, ettrMeanLin = -1f;
    private final int[] ettrHist = new int[1024];
    private long lastExposureTelemetryAt = 0L, lastMinShutterTelemetryAt = 0L, lastEttrTelemetryAt = 0L;
    private String lastExposureLogState = "init", lastMinShutterLogState = "init", lastEttrLogState = "init";
    private long lastExposureLogVersion = -1L;
    private long lastExposureApplyLogAt = 0L;
    private long lastMonitorMetricAt = 0L;
    private int lastMonitorFcFrames = 0, lastMonitorWaveFrames = 0, lastMonitorPreviewFrames = 0;
    private volatile String assistLoopState = "stopped:init";
    private volatile boolean assistLoopRunning = false;
    private volatile int assistLoopStarts = 0, assistLoopStops = 0;
    private volatile int previewResultFrames = 0;
    private volatile long previewResultLastAt = 0L;
    private volatile int overlayPublishSeq = 0;
    private volatile int analyzerPeakPixels = 0, analyzerZebraPixels = 0;
    private volatile int analyzerLastZebraThresholdY = 0;
    private volatile int analyzerLastProcessedMode = 0;
    private volatile String analyzerLastStopReason = "init";
    private volatile long lastAssistMetricAt = 0L;
    private int lastAssistMetricFrames = 0, lastAssistMetricPreview = 0;
    private volatile Runnable assistUiWake, assistUiSuspend;
    private volatile boolean samplerTickerActive = false;
    private volatile float analyzerProcMsAvg = 0f;
    private volatile float analyzerProcMsLast = 0f;
    private volatile int analyzerFrames = 0;
    private volatile int analyzerEdgeCount = 0;
    private volatile int analyzerZebraCount = 0;
    // v0.9 shooting-assist state (all buffers reused on the existing sampler thread).
    private volatile int histMode = 0;
    private volatile String histBase64 = "";
    private volatile int histSeq = 0;
    private volatile float histBuildMs = 0f;
    private long lastHistBuildAtMs = 0L;
    private final int[] histOut = new int[96 * 40];
    private final int[] histBinsR = new int[64], histBinsG = new int[64], histBinsB = new int[64];
    private final int[] wfR = new int[256 * 96], wfG = new int[256 * 96], wfB = new int[256 * 96];
    private final float[] wfDensR = new float[96 * 40], wfDensG = new float[96 * 40], wfDensB = new float[96 * 40];
    private byte[] histRgba = new byte[96 * 40 * 4];
    private volatile boolean mfLoupeEnabled = true, mfLoupeRequested = false;
    private Bitmap loupeA, loupeB, loupeFront;
    private int loupeBack = 0;
    private volatile int loupeFrames = 0;
    private volatile float loupeGrabMs = 0f;
    private volatile boolean aebArmed = false, aebActive = false;
    private volatile int aebStepEv = 1, aebIndex = 0, aebDone = 0;
    private int aebBaseIso = 0, aebBaseExpNs = 0, aebShotIso = 0, aebShotExpNs = 0;
    private boolean aebSavedIsoManual, aebSavedShutterManual, aebSavedFAuto;
    private int aebSavedManualIso, aebSavedShutterIdx;
    private long aebSavedManualShutterNs;
    private float aebSavedDiopter;
    private boolean aebSavedAeLocked;
    private volatile boolean activityResumed = false;
    // v0.9.15 batch 4: focus bracketing reuses the serialized burst/AEB queue. Armed/running are RAM-only.
    private static final long FB_SETTLE_TIMEOUT_MS = 1500L;
    private static final long FB_SETTLE_DWELL_MS = 250L;
    private static final int FB_SETTLE_MIN_FRAMES = 3;
    private static final float FB_TOL_FLOOR = 0.05f;
    private static final float FB_TOL_STEP_FRACTION = 0.20f;
    private volatile int focusBracketShots = ThymeSettings.DEFAULT_FOCUS_BRACKET_SHOTS;
    private volatile float focusBracketStep = (float) ThymeSettings.DEFAULT_FOCUS_BRACKET_STEP;
    private volatile String focusBracketDirection = ThymeSettings.FOCUS_BRACKET_NEAR;
    private volatile boolean focusBracketArmed = false, focusBracketActive = false;
    private volatile float[] focusBracketTargets = null;
    private volatile int focusBracketPlannedCount = 0, focusBracketRequestedCount = 0, focusBracketIndex = 0, focusBracketDone = 0;
    private volatile boolean focusBracketClamped = false;
    private volatile int focusBracketSeq = 0, focusBracketToken = 0, focusBracketSeqCounter = 0;
    private volatile float focusBracketAnchorDiopter = 0f, focusBracketTolerance = FB_TOL_FLOOR;
    private volatile String focusBracketAnchorSource = "none";
    private volatile float focusBracketMaxDiopterAtStart = 10f;
    private volatile String focusBracketPhase = "idle", focusBracketLastError = "";
    private volatile float focusBracketTargetDiopter = 0f, focusBracketActualPreview = -1f, focusBracketCaptureTcr = -1f;
    private volatile long focusBracketSettleMs = 0L, focusBracketDwellMs = 0L, focusBracketShotStartedAt = 0L;
    private volatile long focusBracketTargetStartedMs = 0L, focusBracketInToleranceSinceMs = 0L;
    private volatile int focusBracketSettleFrames = 0, focusBracketGainStableFrames = 0;
    private volatile boolean focusBracketSettleTimeout = false, focusBracketHardwareAwbLock = false;
    private volatile String focusBracketWbFreezeMode = "none";
    private volatile float focusBracketLastGainR = -1f, focusBracketLastGainGe = -1f, focusBracketLastGainGo = -1f, focusBracketLastGainB = -1f;
    private volatile long focusBracketLastDngBytes = 0L, focusBracketLastTotalSaveMs = 0L;
    private volatile long focusBracketEmaShotMs = 0L, focusBracketEtaSec = 0L;
    private volatile int focusBracketLockIso = 0;
    private volatile long focusBracketLockExpNs = 0L, focusBracketPreviewLockExpNs = 0L;
    private boolean focusBracketSavedValid = false;
    private int fbSavedManualIso = 0, fbSavedIsoIdx = 0, fbSavedShutterIdx = 0, fbSavedFSlider = 0;
    private long fbSavedManualShutterNs = 0L;
    private boolean fbSavedFAuto = true, fbSavedAeLocked = false, fbSavedAwbLocked = false, fbSavedWbAuto = true;
    private float fbSavedDiopter = 0f, fbSavedWbLockedGainR = 1f, fbSavedWbLockedGainB = 1.5f;
    private String fbSavedWbMode = "auto";
    // v0.9.16 batch 5: opt-in LinearRaw binning / static stack over the same serial burst queue.
    private volatile String rawComputeMode = ThymeSettings.RAW_COMPUTE_OFF;
    private volatile String rawMonoFilter = ThymeSettings.RAW_MONO_NEUTRAL;
    private volatile int rawStackFrames = ThymeSettings.DEFAULT_RAW_STACK_FRAMES;
    private volatile boolean rawStackActive = false, rawStackCancelRequested = false;
    private volatile int rawStackSeq = 0, rawStackIndex = 0, rawStackDone = 0, rawStackTargetFrames = 0, rawStackFactor = 0;
    private volatile int rawStackToken = 0, rawStackSeqCounter = 0;
    private volatile String rawStackPhase = "idle", rawStackLastError = "";
    private volatile long rawStackStartedAt = 0L, rawStackShotStartedAt = 0L, rawStackEmaShotMs = 0L, rawStackEtaSec = 0L;
    private volatile long rawStackAccumulateNs = 0L, rawStackWriteMs = 0L, rawStackTotalComputeMs = 0L;
    private volatile double rawStackLastAccumulateMs = 0.0, rawStackLastWriteMs = 0.0, rawStackLastTotalComputeMs = 0.0;
    private volatile long rawStackDngBytes = 0L, rawStackTotalSaveMs = 0L, rawStackPeakAccumulatorBytes = 0L;
    private volatile int rawStackLastK = 0, rawStackLastOutW = 0, rawStackLastOutH = 0, rawStackLastFrames = 0;
    private volatile int rawStackLastIso = 0;
    private volatile long rawStackLastExpNs = 0L;
    // v0.9.23 HDR: three measured exposures on the same serial burst/native session.
    private volatile byte[] rawHdrRefPreviewJpeg = null;
    private volatile String rawHdrFrameTrace = "", rawHdrSummary = "";
    private volatile long rawHdrBaseExpNs = 0L;
    private volatile int rawHdrBaseIso = 0;
    private volatile String rawStackLastGains = "", rawStackLastDngName = "", rawStackWbFreezeMode = "none";
    private volatile boolean rawStackHardwareAwbLock = false, rawStackSavedValid = false;
    private volatile long rawStackLastFrameStartNs = 0L;
    private volatile double[] rawStackRefAsShotNeutral = null;
    private volatile int rawStackRefIso = 0, rawStackRefOrientation = 6;
    private volatile long rawStackRefExposureNs = 0L;
    private final Object rawStackSessionLock = new Object();
    private ThymeLinearRaw.Session rawStackSession;
    private int rsSavedManualIso = 0, rsSavedIsoIdx = 0, rsSavedShutterIdx = 0, rsSavedFSlider = 0;
    private long rsSavedManualShutterNs = 0L;
    private boolean rsSavedFAuto = true, rsSavedAeLocked = false, rsSavedAwbLocked = false, rsSavedWbAuto = true;
    private float rsSavedDiopter = 0f, rsSavedWbLockedGainR = 1f, rsSavedWbLockedGainB = 1.5f;
    private String rsSavedWbMode = "auto";
    private int countdownSec = 0;
    private volatile boolean countdownRunning = false, countdownForBurst = false;
    private int countdownRemaining = 0;
    private Handler uiHandler;
    private android.os.Vibrator hapticVibrator;
    private boolean hapticHasAmplitude = false;
    private boolean hapticTickPrimitive = false, hapticClickPrimitive = false, hapticLowTickPrimitive = false, hapticThudPrimitive = false;
    private volatile boolean hapticModuleTuned = false;
    private long lastHapticAt = -100000L;
    private int hapticGear = 1;
    // ---- v0.9.9: calibrated manual WB, independent metering, AE/AWB locks, extended AEB and presets ----
    static final String WB_MODE_AUTO = "auto", WB_MODE_MANUAL = "manual", WB_MODE_LOCKED = "locked";
    private volatile String wbMode = WB_MODE_AUTO; // auto | manual | locked (grey-card correction)
    private volatile int wbTempK = 5500;
    private volatile int wbTint = 0;
    private volatile float wbLockedGainR = 1f, wbLockedGainB = 1.5f; // normalized to G=1 for grey-card mode
    private volatile boolean awbLocked = false, aeLocked = false;
    private volatile int maxRegionsAe = 0, maxRegionsAf = 0, maxRegionsAwb = 0;
    private volatile boolean aeLockAvailable = false, awbLockAvailable = false, manualPostAvailable = false;
    private volatile float lastResultGainR = 1f, lastResultGainGe = 1f, lastResultGainGo = 1f, lastResultGainB = 1f;
    private volatile int lastResultAwbMode = -1, lastResultCcMode = -1;
    private volatile Boolean lastResultAwbLock = false, lastResultAeLock = false;
    private volatile boolean grayProbePending = false;
    private volatile float grayProbeNx = 0.5f, grayProbeNy = 0.5f;
    private volatile int grayProbeSeq = 0;
    private volatile String grayProbeJson = "{}";
    private final Object grayProbeLock = new Object();
    private volatile int grayFramesTarget = 5, grayFramesDone = 0;
    private int grayCollected = 0;
    private long grayLastFrameSeq = -1L, grayStartedAt = 0L;
    private double grayBaseR = 1.0, grayBaseGe = 1.0, grayBaseGo = 1.0, grayBaseB = 1.0;
    private long grayValidTotal = 0L, grayTotalPixels = 0L;
    private final double[] grayFrameGr = new double[5], grayFrameGb = new double[5];
    private final double[] grayFrameR = new double[5], grayFrameG = new double[5], grayFrameB = new double[5];
    private volatile boolean independentAeEnabled = false;
    private volatile float independentAeNx = 0.5f, independentAeNy = 0.5f;
    private volatile int aebShotCount = 3;
    private volatile int aebStepTenths = 10; // 5=±0.5 EV, 10=±1.0 EV, 20=±2.0 EV
    private volatile long aebShotStartedAt = 0L;
    private volatile long aebEmaShotMs = 0L;
    private volatile long aebEtaSec = 0L;
    private volatile String lastWbLog = "";
    private int lastDialPulseMs = 0;
    private static final int HAPTIC_DIAL_GAP_MS = 24;
    private static final String[] HAPTIC_GEAR_NAMES = {"轻脆", "清脆", "强劲"};
    // dialMinor(ms,amp), dialMajor(ms,amp), shutterDown(ms,amp), slowStart(ms,amp), slowEnd(ms,amp),
    // saveDone(ms,amp), failure pulse1 ms, pulse2 ms, gap ms, failure amplitude.
    private static final int[][] HAPTIC_PROFILES = {
        {  8,165, 12,205, 18,220, 28,150, 30,205, 18,190, 42, 55, 55,230},
        { 10,205, 14,255, 24,255, 34,185, 38,230, 20,220, 55, 75, 60,255},
        { 12,230, 18,255, 32,255, 45,220, 48,255, 25,255, 70, 90, 55,255}
    };
    // Post-capture true RAW statistics exposed to the UI layer; latest replace, no capture history retained.
    private volatile int rawStatsSeq = 0;
    private volatile String lastRawStatsJson = "{}";
    private volatile File lastPairedJpegFile = null;
    // v0.5.9: actual still CaptureResult telemetry used by the independent JPEG-only review card.
    private volatile int lastStillIso = 0, lastStillBoost = -1;
    private volatile long lastStillExpNs = 0L;
    // v0.9.10: same-frame YUV 8x preview stage. Extraction runs on the camera worker;
    // JPEG encoding is done later by the b2dng save thread from this small NV21 buffer.
    private static final int DNG_PREVIEW_W = 1504, DNG_PREVIEW_H = 1128, DNG_PREVIEW_DOWNSCALE = 8;
    private static final int DNG_PREVIEW_JPEG_QUALITY = 78;
    private static final long DNG_PREVIEW_STAGE_WAIT_MS = 2500L;
    private static final class StagedPreviewNv21 {
        final ThymeB2Bridge.Session owner;
        final byte[] nv21;
        final long stageStartNs;
        final long downsampleNs;
        StagedPreviewNv21(ThymeB2Bridge.Session owner, byte[] nv21, long stageStartNs, long downsampleNs) {
            this.owner = owner; this.nv21 = nv21; this.stageStartNs = stageStartNs; this.downsampleNs = downsampleNs;
        }
    }
    private static final class PreviewJpegResult {
        final byte[] jpeg;
        final long downsampleNs, encodeNs;
        PreviewJpegResult(byte[] jpeg, long downsampleNs, long encodeNs) {
            this.jpeg = jpeg; this.downsampleNs = downsampleNs; this.encodeNs = encodeNs;
        }
    }
    /** In-memory only record for the latest three captures; no sidecar is ever written to shared storage. */
    protected static final class CaptureRecord {
        long id = 0L, createdAt = 0L;
        boolean sessionRecord = true, hasStats = false, jpegOnly = false;
        String outputMode = ThymeSettings.OUTPUT_DNG_JPEG;
        int jpegOrientation = 0;
        String dngName = "", dngUri = "", jpegUri = "", jpegPath = "";
        int[] histLuma = null;
        double clippedPct = 0.0, belowBlackPct = 0.0, mean = 0.0;
        long zeros = 0L, clipped = 0L, belowBlack = 0L, totalSamples = 0L;
        int iso = 0;
        long exposureNs = 0L;
        double ev = 0.0;
        String wbMode = "auto";
        int wbKelvin = 5500, wbTint = 0;
        String cropAspect = "4:3", look = "off";
        int compression = 1;
        String rawComputeMode = "off", rawComputeLabel = "";
        int linearFactor = 0, linearOutW = 0, linearOutH = 0, stackFrames = 1, linearK = 0;
        long fileBytes = 0L, payloadBytes = 0L, totalSaveMs = 0L;
        double compressionRatio = 1.0, savingPct = 0.0;
        float focusNx = 0.5f, focusNy = 0.5f;
        JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id); o.put("createdAt", createdAt); o.put("sessionRecord", sessionRecord); o.put("hasStats", hasStats);
                o.put("jpegOnly", jpegOnly); o.put("outputMode", outputMode); o.put("jpegOrientation", jpegOrientation);
                o.put("dngName", dngName); o.put("dngUri", dngUri); o.put("jpegUri", jpegUri); o.put("jpegPath", jpegPath);
                o.put("iso", iso); o.put("exposureNs", exposureNs); o.put("ev", ev);
                o.put("wbMode", wbMode); o.put("wbKelvin", wbKelvin); o.put("wbTint", wbTint);
                o.put("cropAspect", cropAspect); o.put("look", look); o.put("compression", compression);
                o.put("rawComputeMode", rawComputeMode); o.put("rawComputeLabel", rawComputeLabel);
                o.put("linearFactor", linearFactor); o.put("linearOutW", linearOutW); o.put("linearOutH", linearOutH);
                o.put("stackFrames", stackFrames); o.put("linearK", linearK);
                o.put("fileBytes", fileBytes); o.put("payloadBytes", payloadBytes); o.put("compressionRatio", compressionRatio); o.put("savingPct", savingPct); o.put("totalSaveMs", totalSaveMs);
                o.put("focusNx", focusNx); o.put("focusNy", focusNy);
                if (hasStats) {
                    o.put("clippedPct", clippedPct); o.put("belowBlackPct", belowBlackPct); o.put("mean", mean); o.put("zeros", zeros); o.put("clipped", clipped); o.put("belowBlack", belowBlack); o.put("totalSamples", totalSamples);
                    JSONArray h = new JSONArray(); if (histLuma != null) for (int v : histLuma) h.put(v); o.put("histLuma", h);
                }
            } catch (Throwable ignored) {}
            return o;
        }
    }
    private static final class FocusBracketPlan {
        float[] targets = new float[0];
        int count = 0;
        boolean clamped = false;
    }
    private static final class LinearPreviewInfo {
        String mode = "none";
        int bytes = 0;
        double downsampleMs = 0.0, encodeMs = 0.0, totalMs = 0.0;
    }
    private final Object previewStageLock = new Object();
    private StagedPreviewNv21 stagedPreviewNv21 = null;
    private long previewStageEpoch = 0L;
    private volatile boolean previewStageCanceled = false;
    private TextView inAppToast;
    private ValueAnimator inAppToastAnimator;
    private long inAppToastSeq = 0L;
    private volatile boolean burstActive = false;
    private int burstCount = 3; // -1 = unlimited
    private int burstIntervalSec = 0;
    private int burstTaken = 0;
    private volatile boolean lastCaptureFailed = false;
    private volatile long lastPreviewActualExpNs = -1L;
    private volatile int lastPreviewActualIso = 0, lastPreviewActualAeMode = -1;
    private Bitmap sharedPreviewBitmap;
    private int[] sharedPreviewPixels;
    // v0.9.29: every TextureView.getBitmap() path (previewCallback, sampler, histogram, loupe,
    // MCP preview) goes through this one shared non-blocking lease. HardwareRenderer.copyLayerInto
    // is not re-entrant on one DeferredLayerUpdater; a busy lease makes non-critical paths skip
    // this turn instead of blocking the camera callback thread or the main thread.
    private static final java.util.concurrent.locks.ReentrantLock PREVIEW_BITMAP_LEASE =
            new java.util.concurrent.locks.ReentrantLock();
    private static final java.util.concurrent.atomic.AtomicLong PREVIEW_BITMAP_LEASE_ACQUIRES =
            new java.util.concurrent.atomic.AtomicLong();
    private static final java.util.concurrent.atomic.AtomicLong PREVIEW_BITMAP_LEASE_SKIPS =
            new java.util.concurrent.atomic.AtomicLong();
    protected static boolean tryAcquirePreviewBitmapLease() {
        if (PREVIEW_BITMAP_LEASE.tryLock()) { PREVIEW_BITMAP_LEASE_ACQUIRES.incrementAndGet(); return true; }
        PREVIEW_BITMAP_LEASE_SKIPS.incrementAndGet();
        return false;
    }
    protected static void releasePreviewBitmapLease() {
        if (PREVIEW_BITMAP_LEASE.isHeldByCurrentThread()) PREVIEW_BITMAP_LEASE.unlock();
    }
    protected static String previewBitmapLeaseStats() {
        return "acquires=" + PREVIEW_BITMAP_LEASE_ACQUIRES.get() + " skips=" + PREVIEW_BITMAP_LEASE_SKIPS.get();
    }
    // Shared preview analysis resolution: 288×384 (short side 288px, exact 3:4 preview ratio).
    // One getBitmap() feeds EV luma, zebra and peaking; all buffers are reused (no per-frame GC).
    private static final int PREVIEW_AN_SW = 288, PREVIEW_AN_SH = 384;
    private float[][] sharedLuma = new float[2][PREVIEW_AN_SW * PREVIEW_AN_SH];
    private volatile int publishedLuma = 0;
    // v0.5.9 stability: all TextureView readbacks execute on the UI thread. A background
    // getBitmap() can run TextureLayer.prepare/updateSurfaceTexture/setTransform while the
    // UI draw traversal and RenderThread are applying the same DeferredLayerUpdater.
    private final Object previewReadbackGate = new Object();
    protected volatile int previewReadbackMainCount = 0, previewReadbackSkipCount = 0, previewReadbackTimeoutCount = 0;
    protected volatile float previewReadbackWaitMsLast = 0f, previewReadbackWaitMsMax = 0f;

    /**
     * The only bridge from a worker to TextureView.getBitmap(). Synchronous for the caller (the
     * existing analysis cadence is unchanged) but the native TextureLayer access is UI-thread only.
     * A timed-out request is abandoned under the gate so a late Runnable can never touch the
     * caller's reusable Bitmap after its lease was released.
     */
    private Bitmap readPreviewBitmapOnMain(final Bitmap target, final String purpose) {
        if (previewView == null) return null;
        if (Looper.myLooper() == Looper.getMainLooper()) {
            try { return previewView.isAvailable() ? previewView.getBitmap(target) : null; }
            catch (Throwable t) { ThymeLogger.w(TAG, "PREVIEW_READBACK_MAIN_FAIL purpose=" + purpose + " " + t); return null; }
        }
        Handler main = uiHandler != null ? uiHandler : new Handler(Looper.getMainLooper());
        final Object gate = new Object();
        final boolean[] abandoned = {false};
        final boolean[] completed = {false};
        final Bitmap[] result = {null};
        final long t0 = SystemClock.elapsedRealtime();
        final String tag = purpose == null ? "worker" : purpose;
        boolean posted = main.post(new Runnable() {
            @Override public void run() {
                synchronized (gate) { if (abandoned[0]) return; }
                Bitmap got = null;
                try {
                    if (previewView != null && previewView.isAvailable()) got = previewView.getBitmap(target);
                } catch (Throwable t) {
                    ThymeLogger.w(TAG, "PREVIEW_READBACK_MAIN_FAIL purpose=" + tag + " " + t);
                }
                synchronized (gate) {
                    if (!abandoned[0]) { result[0] = got; completed[0] = true; }
                    gate.notifyAll();
                }
            }
        });
        if (!posted) {
            previewReadbackSkipCount++;
            ThymeLogger.w(TAG, "PREVIEW_READBACK_MAIN_SKIP purpose=" + tag + " reason=post_false");
            return null;
        }
        try {
            long end = SystemClock.elapsedRealtime() + 2000L;
            synchronized (gate) {
                while (!completed[0]) {
                    long left = end - SystemClock.elapsedRealtime();
                    if (left <= 0L) break;
                    gate.wait(left);
                }
                if (!completed[0]) {
                    abandoned[0] = true;
                    previewReadbackTimeoutCount++;
                    ThymeLogger.w(TAG, "PREVIEW_READBACK_MAIN_TIMEOUT purpose=" + tag + " timeoutMs=2000");
                    return null;
                }
            }
        } catch (InterruptedException ie) {
            synchronized (gate) { if (!completed[0]) { abandoned[0] = true; previewReadbackSkipCount++; } }
            Thread.currentThread().interrupt();
            return null;
        }
        float spent = SystemClock.elapsedRealtime() - t0;
        previewReadbackWaitMsLast = spent;
        if (spent > previewReadbackWaitMsMax) previewReadbackWaitMsMax = spent;
        previewReadbackMainCount++;
        return result[0];
    }
    private static final float METER_TARGET_Y = 142.0f; // measured AE AUTO, EV index 0, converged preview meanY≈142.25
    private float meterSmooth = 0f;
    private volatile String meterDisplay = "0.0";
    private long lastMeterUiAt = -100000L;
    private boolean zebraHintShown = false;
    private boolean forcedOverlayForTest = false;
    private Handler samplerHandler;
    private HandlerThread samplerThread;
    private Bitmap[] arMaps = new Bitmap[2];
    private int[] arPixels = new int[PREVIEW_AN_SW * PREVIEW_AN_SH];
    private int arPublished = -1;
    private long lastOverlayUpdateAt = 0L;
    private int pickerKind = -1;
    private int isoIdx = 0, shutterIdx = 0;
    // Manual-only ruler scales. AUTO is never a ruler stop; it is entered exclusively with the round A button.
    private static final int[] LEGACY_ISO_PRESETS = {100, 200, 400, 800, 1600, 3200, 6400};
    // v0.9.31: 600 ms is the verified ceiling (800 ms fails); only this stop is appended.
    private static final long MAX_USABLE_SHUTTER_NS = 600000000L;
    // Keep the legacy 25/100/400 ms centred HDR bracket unchanged after the manual-stop extension.
    private static final long HDR_BASE_MAX_EXPOSURE_NS = 100000000L;
    private static final float SHUTTER_STEP_PX = 24f;
    private static final String[] SHUTTER_PRESETS_TXT = {
            "1/8000","1/6400","1/5000","1/4000","1/3200","1/2500","1/2000","1/1600","1/1250",
            "1/1000","1/800","1/640","1/500","1/400","1/320","1/250","1/200","1/160","1/125",
            "1/100","1/80","1/60","1/50","1/40","1/30","1/25","1/20","1/15","1/13","1/10",
            "1/8","1/6","1/5","1/4","1/3","1/2.5","0.6s"};
    static final long[] SHUTTER_PRESETS_NS = {
            125000L,156250L,200000L,250000L,312500L,400000L,500000L,625000L,800000L,
            1000000L,1250000L,1562500L,2000000L,2500000L,3125000L,4000000L,5000000L,6250000L,8000000L,
            10000000L,12500000L,16666667L,20000000L,25000000L,33333333L,40000000L,50000000L,66666667L,76923077L,100000000L,
            125000000L,166666667L,200000000L,250000000L,333333333L,400000000L,600000000L};
    private static final long[] LEGACY_SHUTTER_NS = {1000000L,2000000L,4000000L,8000000L,16666667L,33333333L,66666667L,125000000L,250000000L,500000000L};
    private static final String[] SHUTTER_DECOR_LABELS = buildShutterDecorLabels();
    // ---- v0.9.31: exposure-window root backlight off ----
    private static final String BACKLIGHT_BRIGHTNESS_NODE = "/sys/class/backlight/panel0-backlight/brightness";
    private static final String BACKLIGHT_MAX_NODE = "/sys/class/backlight/panel0-backlight/max_brightness";
    private static final int BACKLIGHT_MIN_VALID_ORIGINAL = 10;
    private static final int BACKLIGHT_FALLBACK_ORIGINAL = 60;
    private static final long BACKLIGHT_MAX_HOLD_MS = 180000L;
    private static final long BACKLIGHT_WATCH_INTERVAL_MS = 250L;
    private final Object backlightLock = new Object();
    protected volatile boolean backlightOffActive = false;
    protected volatile int backlightOriginalBrightness = -1;
    private volatile long backlightOffSince = 0L;
    private volatile boolean backlightTouchSwallow = false;
    private final Runnable backlightWatchdog = new Runnable() {
        @Override public void run() {
            if (!backlightOffActive) return;
            long held = SystemClock.elapsedRealtime() - backlightOffSince;
            boolean any = busy || b2Active || captureCallActive || rawStackActive || aebActive || focusBracketActive || burstActive;
            if (held > BACKLIGHT_MAX_HOLD_MS) {
                ThymeLogger.w(TAG, "BACKLIGHT_WATCHDOG force heldMs=" + held);
                restoreBacklight("watchdog_max");
                return;
            }
            if (!any) { restoreBacklight("watchdog_idle"); return; }
            if (uiHandler != null) uiHandler.postDelayed(this, BACKLIGHT_WATCH_INTERVAL_MS);
        }
    };

    private String backlightSu(String command) {
        try {
            Process p = new ProcessBuilder("su", "-c", command).redirectErrorStream(true).start();
            StringBuilder sb = new StringBuilder();
            try (java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (sb.length() < 1024) sb.append(line).append('\n');
                }
            }
            if (!p.waitFor(2000, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                p.destroy();
                ThymeLogger.w(TAG, "BACKLIGHT_SU_TIMEOUT cmd=" + command);
                return null;
            }
            return sb.toString().trim();
        } catch (Throwable t) {
            ThymeLogger.w(TAG, "BACKLIGHT_SU_FAIL " + t);
            return null;
        }
    }

    private int backlightReadNode(String path) {
        String s = backlightSu("cat " + path);
        if (s == null) return -1;
        try {
            int i = 0;
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
            int j = i;
            while (j < s.length() && Character.isDigit(s.charAt(j))) j++;
            return j > i ? Integer.parseInt(s.substring(i, j)) : -1;
        } catch (Throwable t) { return -1; }
    }

    private void beginBacklightOffForCapture(String where) {
        SharedPreferences sp = prefs;
        if (sp == null || !sp.getBoolean(ThymeSettings.PREF_BACKLIGHT_OFF_CAPTURE, false)) return;
        synchronized (backlightLock) {
            if (backlightOffActive) return;
            int max = backlightReadNode(BACKLIGHT_MAX_NODE);
            int cur = backlightReadNode(BACKLIGHT_BRIGHTNESS_NODE);
            if (cur < 0 || max <= 0) {
                ThymeLogger.w(TAG, "BACKLIGHT_OFF_WARN reason=read_failed cur=" + cur + " max=" + max + " where=" + where);
                rollbackRootFeatureAtRuntime("backlightOffCapture", ThymeSettings.PREF_BACKLIGHT_OFF_CAPTURE,
                        "曝光期背光节点读取失败 cur=" + cur + " max=" + max);
                return;
            }
            boolean fallback = cur < BACKLIGHT_MIN_VALID_ORIGINAL;
            int safe = fallback ? Math.min(max, BACKLIGHT_FALLBACK_ORIGINAL) : cur;
            String out = backlightSu("echo 0 > " + BACKLIGHT_BRIGHTNESS_NODE);
            int after = backlightReadNode(BACKLIGHT_BRIGHTNESS_NODE);
            if (after == 0) {
                backlightOriginalBrightness = safe;
                backlightOffActive = true;
                backlightOffSince = SystemClock.elapsedRealtime();
                ThymeLogger.i(TAG, "BACKLIGHT_OFF savedOrig=" + safe + " readOrig=" + cur + " max=" + max
                        + " fallback=" + fallback + " readback=" + after + " where=" + where + " out=" + out);
                if (uiHandler != null) {
                    uiHandler.removeCallbacks(backlightWatchdog);
                    uiHandler.postDelayed(backlightWatchdog, BACKLIGHT_WATCH_INTERVAL_MS);
                }
            } else {
                ThymeLogger.w(TAG, "BACKLIGHT_OFF_WARN reason=su_write_failed readOrig=" + cur + " readback=" + after
                        + " max=" + max + " where=" + where + " out=" + out);
                rollbackRootFeatureAtRuntime("backlightOffCapture", ThymeSettings.PREF_BACKLIGHT_OFF_CAPTURE,
                        "曝光期背光写入/回读失败 orig=" + cur + " readback=" + after);
            }
        }
    }

    protected boolean restoreBacklight(String reason) {
        synchronized (backlightLock) {
            if (!backlightOffActive) return false;
            int target = backlightOriginalBrightness;
            if (target < BACKLIGHT_MIN_VALID_ORIGINAL) target = BACKLIGHT_FALLBACK_ORIGINAL;
            int after = -1;
            for (int i = 0; i < 3; i++) {
                backlightSu("echo " + target + " > " + BACKLIGHT_BRIGHTNESS_NODE);
                after = backlightReadNode(BACKLIGHT_BRIGHTNESS_NODE);
                if (after == target) break;
            }
            if (after == target) {
                backlightOffActive = false;
                backlightOriginalBrightness = -1;
                backlightOffSince = 0L;
                if (uiHandler != null) uiHandler.removeCallbacks(backlightWatchdog);
                ThymeLogger.i(TAG, "BACKLIGHT_RESTORE target=" + target + " reason=" + reason + " readback=" + after + " restored=true");
                return true;
            }
            ThymeLogger.w(TAG, "BACKLIGHT_RESTORE_FAIL target=" + target + " reason=" + reason + " readback=" + after);
            return false;
        }
    }

    // ---- v0.9.32: foreground-only low-temperature charge current limit (Root) ----
    private static final String CHARGE_LIMIT_NODE = "/sys/class/qcom-battery/restrict_chg";
    private static final long CHARGE_LIMIT_SU_TIMEOUT_MS = 2000L;
    private final Object chargeLimitLock = new Object();
    protected volatile boolean lowTempChargeLimitActive = false;
    protected volatile int lowTempChargeLimitOrig = -1;
    protected volatile int lowTempChargeLimitReadback = -1;
    private final Runnable chargeLimitWatchdog = new Runnable() {
        @Override public void run() {
            try {
                if (lowTempChargeLimitActive && !activityResumed) restoreLowTempChargeLimit("watchdog_background");
            } catch (Throwable t) { ThymeLogger.w(TAG, "CHARGE_LIMIT_WARN reason=watchdog " + t); }
            if (lowTempChargeLimitActive && uiHandler != null) uiHandler.postDelayed(this, 1000L);
        }
    };

    private String chargeLimitSu(String command) {
        try {
            Process p = new ProcessBuilder("su", "-mm", "-c", command).redirectErrorStream(true).start();
            StringBuilder sb = new StringBuilder();
            try (java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (sb.length() < 1024) sb.append(line).append('\n');
                }
            }
            if (!p.waitFor(CHARGE_LIMIT_SU_TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                p.destroy();
                ThymeLogger.w(TAG, "CHARGE_LIMIT_WARN reason=su_timeout");
                return null;
            }
            if (p.exitValue() != 0) {
                ThymeLogger.w(TAG, "CHARGE_LIMIT_WARN reason=su_exit exit=" + p.exitValue());
                return null;
            }
            return sb.toString().trim();
        } catch (Throwable t) {
            ThymeLogger.w(TAG, "CHARGE_LIMIT_WARN reason=su_fail " + t);
            return null;
        }
    }

    private static int chargeLimitParse(String out, String label) {
        if (out == null) return -1;
        int i = out.indexOf(label + "=");
        if (i < 0) return -1;
        i += label.length() + 1;
        while (i < out.length() && Character.isWhitespace(out.charAt(i))) i++;
        int j = i;
        while (j < out.length() && Character.isDigit(out.charAt(j))) j++;
        try { return j > i ? Integer.parseInt(out.substring(i, j)) : -1; } catch (Throwable t) { return -1; }
    }

    protected void engageLowTempChargeLimit(String where) {
        try {
            synchronized (chargeLimitLock) {
                if (lowTempChargeLimitActive) return;
                SharedPreferences sp = prefs;
                if (sp == null || !sp.getBoolean(ThymeSettings.PREF_LOW_TEMP_CHARGE_LIMIT, false)) return;
                if (!activityResumed) return;
                String out = chargeLimitSu("v=$(cat " + CHARGE_LIMIT_NODE + " 2>/dev/null); echo CHARGE_ORIG=$v; if [ \"$v\" = \"0\" ]; then echo 1 > " + CHARGE_LIMIT_NODE + " 2>/dev/null; echo CHARGE_READBACK=$(cat " + CHARGE_LIMIT_NODE + " 2>/dev/null); else echo CHARGE_READBACK=$v; fi");
                int orig = chargeLimitParse(out, "CHARGE_ORIG");
                int rb = chargeLimitParse(out, "CHARGE_READBACK");
                lowTempChargeLimitReadback = rb;
                if (orig == 0 && rb == 1) {
                    lowTempChargeLimitOrig = 0;
                    lowTempChargeLimitActive = true;
                    ThymeLogger.i(TAG, "CHARGE_LIMIT_ON orig=" + orig + " readback=" + rb + " where=" + where);
                    if (uiHandler != null) { uiHandler.removeCallbacks(chargeLimitWatchdog); uiHandler.postDelayed(chargeLimitWatchdog, 1000L); }
                } else {
                    if (orig == 0 && rb != 1) chargeLimitSu("echo 0 > " + CHARGE_LIMIT_NODE + " 2>/dev/null");
                    ThymeLogger.w(TAG, "CHARGE_LIMIT_WARN reason=" + (orig == 1 ? "already_one" : (orig < 0 ? "read_failed" : "write_or_readback_failed")) + " orig=" + orig + " readback=" + rb + " where=" + where);
                }
            }
        } catch (Throwable t) {
            ThymeLogger.w(TAG, "CHARGE_LIMIT_WARN reason=engage_exception where=" + where + " " + t);
        }
    }

    protected boolean restoreLowTempChargeLimit(String reason) {
        try {
            synchronized (chargeLimitLock) {
                if (!lowTempChargeLimitActive) return false;
                int target = lowTempChargeLimitOrig;
                if (target < 0) target = 0;
                int after = -1;
                for (int i = 0; i < 3; i++) {
                    String out = chargeLimitSu("echo " + target + " > " + CHARGE_LIMIT_NODE + " 2>/dev/null; echo CHARGE_READBACK=$(cat " + CHARGE_LIMIT_NODE + " 2>/dev/null)");
                    after = chargeLimitParse(out, "CHARGE_READBACK");
                    if (after == target) break;
                }
                boolean restored = after == target;
                lowTempChargeLimitReadback = after;
                if (restored) {
                    lowTempChargeLimitActive = false;
                    lowTempChargeLimitOrig = -1;
                    if (uiHandler != null) uiHandler.removeCallbacks(chargeLimitWatchdog);
                }
                String msg = "CHARGE_LIMIT_RESTORE target=" + target + " reason=" + reason + " readback=" + after + " restored=" + restored;
                if (restored) ThymeLogger.i(TAG, msg); else ThymeLogger.w(TAG, msg);
                return restored;
            }
        } catch (Throwable t) {
            ThymeLogger.w(TAG, "CHARGE_LIMIT_WARN reason=restore_exception where=" + reason + " " + t);
            return false;
        }
    }

    // ---- v0.5.9: explicit consent + bounded background probe + rollback for both Root features ----
    private static final class RootAuthResult {
        final boolean ok; final String reason;
        RootAuthResult(boolean ok, String reason) { this.ok = ok; this.reason = reason; }
        static RootAuthResult ok(String why) { return new RootAuthResult(true, why); }
        static RootAuthResult fail(String why) { return new RootAuthResult(false, why); }
    }

    private RootAuthResult probeRootIdentityForFeature() {
        String injected = BuildConfig.DEBUG ? hapticProp("debug.thyme.root_test_mode").trim().toLowerCase(Locale.US) : "";
        if ("deny".equals(injected) || "denied".equals(injected)) return RootAuthResult.fail("Root 授权被拒绝（测试注入：deny；未改动系统 allowlist）");
        if ("timeout".equals(injected)) return RootAuthResult.fail("等待 Root 授权超时（测试注入：timeout）");
        Process p = null;
        try {
            p = new ProcessBuilder("su", "-c", "id").redirectErrorStream(true).start();
            boolean done = p.waitFor(4000L, java.util.concurrent.TimeUnit.MILLISECONDS);
            if (!done) { p.destroyForcibly(); return RootAuthResult.fail("等待 Root 授权超时（su -c id 超过 4000 ms）"); }
            String out = "";
            try (java.io.InputStream is = p.getInputStream(); java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream()) {
                byte[] b = new byte[256]; int n; while ((n = is.read(b)) > 0 && bos.size() < 1024) bos.write(b, 0, n);
                out = new String(bos.toByteArray(), StandardCharsets.UTF_8).trim();
            }
            int exit = p.exitValue();
            if (exit == 0 && out.contains("uid=0")) return RootAuthResult.ok("uid=0");
            return RootAuthResult.fail("Root 权限被拒绝或不可用（su -c id exit=" + exit + " output=" + out + "）");
        } catch (Throwable t) {
            if (p != null) { try { p.destroyForcibly(); } catch (Throwable ignored) {} }
            return RootAuthResult.fail("无法执行 Root 探测（su unavailable: " + t + "）");
        }
    }

    private RootAuthResult performRootFeatureActivation(String feature) {
        String injected = BuildConfig.DEBUG ? hapticProp("debug.thyme.root_test_mode").trim().toLowerCase(Locale.US) : "";
        RootAuthResult id = probeRootIdentityForFeature();
        if (!id.ok) return id;
        if (ThymeSettings.PREF_BACKLIGHT_OFF_CAPTURE.equals(feature)) {
            if ("node_read_fail".equals(injected)) return RootAuthResult.fail("背光节点读取失败（测试注入：node_read_fail）");
            int max = backlightReadNode(BACKLIGHT_MAX_NODE);
            int cur = backlightReadNode(BACKLIGHT_BRIGHTNESS_NODE);
            if (max <= 0 || cur < 0) return RootAuthResult.fail("背光节点不可读：brightness=" + cur + " max=" + max);
            if ("node_write_fail".equals(injected) || "write_fail".equals(injected)) return RootAuthResult.fail("背光节点不可写（测试注入：node_write_fail）");
            String writable = backlightSu("test -w " + BACKLIGHT_BRIGHTNESS_NODE + " && echo WRITABLE");
            if (writable == null || !writable.contains("WRITABLE")) return RootAuthResult.fail("背光节点缺少写权限：" + BACKLIGHT_BRIGHTNESS_NODE);
            return RootAuthResult.ok("Root 已授权 · uid=0 · brightness/max 可读写 · 当前 " + cur + "/" + max + " · 仅在拍摄窗口写入 0");
        }
        if (ThymeSettings.PREF_LOW_TEMP_CHARGE_LIMIT.equals(feature)) {
            if ("node_read_fail".equals(injected)) return RootAuthResult.fail("限流充电节点读取失败（测试注入：node_read_fail）");
            synchronized (chargeLimitLock) {
                if (lowTempChargeLimitActive) return RootAuthResult.ok("Root 已授权 · 限流节点已处于本应用接管状态");
                String origOut = chargeLimitSu("v=$(cat " + CHARGE_LIMIT_NODE + " 2>/dev/null); echo CHARGE_ORIG=$v");
                int orig = chargeLimitParse(origOut, "CHARGE_ORIG");
                if (orig < 0) return RootAuthResult.fail("限流节点不可读：" + CHARGE_LIMIT_NODE + "（" + origOut + "）");
                if (orig == 1) return RootAuthResult.fail("限流节点已是 1（系统或其他程序已设置），本应用不接管且开关保持关闭");
                if (orig != 0) return RootAuthResult.fail("限流节点值异常：" + orig + "（期望 0）");
                if ("node_write_fail".equals(injected) || "write_fail".equals(injected)) return RootAuthResult.fail("限流节点写入/回读失败（测试注入：node_write_fail）；节点保持原值 0，开关回滚 OFF");
                String out = chargeLimitSu("echo 1 > " + CHARGE_LIMIT_NODE + " 2>/dev/null; echo CHARGE_READBACK=$(cat " + CHARGE_LIMIT_NODE + " 2>/dev/null)");
                int rb = chargeLimitParse(out, "CHARGE_READBACK");
                if (rb == 1) {
                    lowTempChargeLimitOrig = 0;
                    lowTempChargeLimitReadback = 1;
                    lowTempChargeLimitActive = true;
                    ThymeLogger.i(TAG, "CHARGE_LIMIT_ON orig=0 readback=1 where=root_auth");
                    if (uiHandler != null) { uiHandler.removeCallbacks(chargeLimitWatchdog); uiHandler.postDelayed(chargeLimitWatchdog, 1000L); }
                    return RootAuthResult.ok("Root 已授权 · uid=0 · restrict_chg 0→1 已回读，原值已保存");
                }
                String undo = chargeLimitSu("echo 0 > " + CHARGE_LIMIT_NODE + " 2>/dev/null; echo CHARGE_READBACK=$(cat " + CHARGE_LIMIT_NODE + " 2>/dev/null)");
                int undoRb = chargeLimitParse(undo, "CHARGE_READBACK");
                lowTempChargeLimitReadback = undoRb;
                lowTempChargeLimitActive = false; lowTempChargeLimitOrig = -1;
                return RootAuthResult.fail("限流节点写入/回读失败（orig=0 readback=" + rb + "），已回滚为 " + undoRb + "，开关保持 OFF");
            }
        }
        return RootAuthResult.fail("未知 Root 功能：" + feature);
    }

    /** Called on UI thread after the confirmation dialog. All su/id/sysfs work runs on root-auth. */
    protected void requestEnableRootFeature(final String feature, final String where) {
        final boolean backlight = ThymeSettings.PREF_BACKLIGHT_OFF_CAPTURE.equals(feature);
        final boolean charge = ThymeSettings.PREF_LOW_TEMP_CHARGE_LIMIT.equals(feature);
        if (!backlight && !charge) return;
        final int seq; final long started;
        synchronized (rootAuthLock) {
            if ("pending".equals(rootAuthStatus)) {
                ThymeLogger.w(TAG, "ROOT_AUTH_BUSY feature=" + feature);
                return;
            }
            seq = ++rootAuthSeq; started = SystemClock.elapsedRealtime();
            rootAuthFeature = backlight ? "backlightOffCapture" : "lowTempChargeLimit";
            rootAuthStatus = "pending"; rootAuthReason = ""; rootAuthElapsedMs = 0L;
        }
        ThymeLogger.i(TAG, "ROOT_AUTH_REQUEST seq=" + seq + " feature=" + rootAuthFeature + " where=" + where + " thread=" + Thread.currentThread().getName());
        new Thread(new Runnable() { public void run() {
            RootAuthResult r = performRootFeatureActivation(feature);
            if (r.ok) {
                boolean saved = prefs != null && prefs.edit().putBoolean(feature, true).commit();
                if (!saved) {
                    if (charge) restoreLowTempChargeLimit("root_auth_persist_fail");
                    r = RootAuthResult.fail("Root 节点已检查成功，但偏好持久化失败，已回滚 OFF");
                }
            } else if (prefs != null) {
                prefs.edit().putBoolean(feature, false).commit();
            }
            long elapsed = SystemClock.elapsedRealtime() - started;
            synchronized (rootAuthLock) {
                rootAuthStatus = r.ok ? "success" : "failed";
                rootAuthReason = r.reason;
                rootAuthElapsedMs = elapsed;
            }
            String msg = "ROOT_AUTH seq=" + seq + " feature=" + (backlight ? "backlightOffCapture" : "lowTempChargeLimit")
                    + " status=" + (r.ok ? "success" : "failed") + " elapsedMs=" + elapsed + " reason=\"" + r.reason + "\"";
            if (r.ok) ThymeLogger.i(TAG, msg); else ThymeLogger.w(TAG, msg);
        } }, "root-auth").start();
    }

    /** A previously authorized node may still fail at the actual transactional write; never leave a lying ON switch. */
    private void rollbackRootFeatureAtRuntime(String feature, String prefKey, String reason) {
        if (prefs != null) prefs.edit().putBoolean(prefKey, false).commit();
        synchronized (rootAuthLock) {
            rootAuthSeq++;
            rootAuthFeature = feature;
            rootAuthStatus = "failed";
            rootAuthReason = reason + "；已自动回滚开关为 OFF";
            rootAuthElapsedMs = 0L;
        }
        ThymeLogger.w(TAG, "ROOT_FEATURE_ROLLBACK feature=" + feature + " persistedOff=true reason=\"" + reason + "\"");
    }

    private void restoreBacklightIfCaptureWindowEnded(String reason) {
        if (backlightOffActive && !busy && !b2Active && !captureCallActive && !rawStackActive
                && !aebActive && !focusBracketActive && !burstActive) restoreBacklight(reason);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        if (backlightOffActive) {
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) backlightTouchSwallow = true;
            restoreBacklight("touch");
            ThymeLogger.i(TAG, "BACKLIGHT_TOUCH consumed=true action=" + action);
            return true;
        }
        if (backlightTouchSwallow) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) backlightTouchSwallow = false;
            return true;
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override protected void onStop() {
        restoreBacklight("onStop");
        restoreLowTempChargeLimit("onStop");
        super.onStop();
    }
    private int manualIso = 0;
    private long manualShutterNs = 0;
    private float focusX = -1, focusY = -1;
    private int gridType = ThymeSettings.GRID_THIRDS;
    private int meteringMode = ThymeSettings.METER_AVERAGE;
    private volatile boolean skipJpegOnDng = false;
    protected volatile String outputMode = ThymeSettings.OUTPUT_DNG_JPEG;
    // v0.5.9 Root feature activation is asynchronous on purpose: no su/node I/O on the UI thread.
    private final Object rootAuthLock = new Object();
    protected volatile int rootAuthSeq = 0;
    protected volatile String rootAuthStatus = "idle"; // idle | pending | success | failed
    protected volatile String rootAuthFeature = "";
    protected volatile String rootAuthReason = "";
    protected volatile long rootAuthElapsedMs = 0L;
    private int activeArrayW = 6016, activeArrayH = 4512, sensorOrientation = 90;
    private MeteringRectangle activeAfRegion = null;
    private volatile boolean afTriggerPending = false;
    private volatile boolean afScanSeen = false;
    private boolean lscProbeDumped = false;
    private boolean lscMissingLogged = false;
    private volatile long afTriggerStartedAt = 0L;
    private volatile int lastAfState = -1;
    private volatile float lastFocusDistance = -1f;
    private volatile long lastFrameNumber = -1L;

    // ---- preview parameter readback / realtime control state (handoff #10 tasks 1-3) ----
    private static final String PREFS_NAME = "thyme108_prefs";
    private static final String PREF_RAW_MODE = "raw_mode";
    private static final String[] RAW_MODES = {"DNG", "RAW10", "BOTH"};
    private int rawMode = 0;
    private SharedPreferences prefs;
    private volatile int lastAutoIso = 0;
    private volatile long lastAutoExpNs = 0;
    private volatile int previewReqIso = -1;
    private volatile long previewReqExpNs = -1L;
    private Bitmap previewProbeBitmap = null;
    private volatile float previewMeanYLast = -1f;
    private volatile ColorSpaceTransform lastCcm = null;
    // v0.9.12: a cold start with persisted manual/locked WB has no vendor CCM cached yet.
    // Prime AWB/FAST for the first frames, cache the real transform, then switch to fixed gains+CCM.
    private volatile boolean manualCcmPriming = false;
    private volatile int manualCcmPrimeFrames = 0;
    private volatile long manualCcmPrimeStartedAt = 0L;
    private static final int MANUAL_CCM_PRIME_MAX_FRAMES = 12;
    private volatile int aeCompMin = -24, aeCompMax = 24;
    private volatile double aeCompStep = 1.0 / 6.0;
    private volatile long lastPrvLogAt = -100000L;
    private long lastPreviewPushAt = -100000L;
    private boolean previewPushPending = false;
    private long lastParamLogAt = -100000L;
    private Uri latestThumbUri = null;
    private int thumbReqSeq = 0;
    private boolean yuvLayoutLogged = false;
    private static final Object PREVIEW_PUSH_LOCK = new Object();
    // 16:9 histogram overlay; it and the adjacent RAW badge counter-rotate with the physical device
    // while the Activity/preview stay portrait-locked.
    private static final int HIST_W_DP = 96, HIST_H_DP = 54;
    // Visible camera image inside the portrait-locked framebuffer (measured 1080x2340 screenshot:
    // rows 120..1559, full width). Grid lines and the focus ring are confined to this rectangle only;
    // black status strip and bottom control panel are outside it.
    private static final int PREVIEW_IMAGE_TOP_PX = 120, PREVIEW_IMAGE_BOTTOM_PX = 1560;
    // Portrait bottom bar: gallery thumbnail (right) and settings button (left) share the same 78dp
    // footprint so they read as equal to the 96dp shutter's ~243px outer ring. Both sit 36dp from
    // their screen side and 46dp above the bottom edge; this gives three evenly spaced controls.
    private static final int THUMB_SIZE_DP = 78, SIDE_BUTTON_MARGIN_DP = 36, THUMB_BOTTOM_MARGIN_DP = 46;
    // Portrait: preview image lives in framebuffer rows 120..1560, cols 0..1079. The 48dp top margin puts
    // the histogram 12px below the preview top; use a matching ~4dp (11px) inset on the right. Keep the
    // transparent RAW label centred directly below it.
    private static final int PORTRAIT_HIST_TOP_DP = 48, PORTRAIT_HIST_RIGHT_DP = 4, PORTRAIT_RAW_TOP_DP = 105, PORTRAIT_RAW_RIGHT_DP = 7;
    // When the overlay is rotated ±90 inside the portrait framebuffer its visual bounding box swaps
    // width/height around the pivot centre, so anchor top-right with extra top margin to stay fully on screen.
    // Landscape (deg 270 physical view) per the user's sketch: the histogram+RAW group belongs at the
    // preview's TOP-LEFT (preview x=120..1560, y=0..1080), with its visual left/top insets matching the
    // portrait corner treatment (~11-13px). TOP|RIGHT + rot90 maps (topMargin T, rightMargin R) to:
    //   physical x = [T - 57.75, T + 206.25]; physical y = [56.75 + R, 205.25 + R].
    // Negative rightMargin is intentional: rotation about the view centre moves the visual box inside the
    // framebuffer. Histogram T=69dp,R=-16dp -> physical [131,13]-[395,161] (left inset 11px, top inset 13px).
    // RAW badge (~248x74 unrotated) T=82dp,R=30dp -> physical [138,168]-[386,242], centred below the
    // histogram (centres 262 vs 263) with ~7px gap. The histogram title is drawn at the box's top-right.
    private static final int HIST_ROT_TOP_DP = 69, HIST_ROT_RIGHT_DP = -16;
    private static final int RAW_ROT_TOP_DP = 82, RAW_ROT_RIGHT_DP = 30;
    // Capture status sits immediately below RAW in both poses and rotates with the same target angle.
    // Fixed width keeps its centre stable while long diagnostic strings auto-size instead of clipping.
    private static final int STATUS_WIDTH_DP = 88; // about RAW badge width; two centred lines fit long progress text
    private static final int STATUS_PORTRAIT_TOP_DP = 135, STATUS_PORTRAIT_RIGHT_DP = 7;
    private static final int STATUS_ROT_TOP_DP = 118, STATUS_ROT_RIGHT_DP = 18;
    private volatile int deviceRotation = 0;
    private OrientationEventListener overlayOrientationListener;
    private volatile int lastOrientationRaw = OrientationEventListener.ORIENTATION_UNKNOWN;
    private ValueAnimator overlayAnimator;
    private int overlayAppliedDeg = -1;
    private static final long OVERLAY_ANIM_MS = 320L;

    /** WB ruler: 2000..10000 K in fine 100 K steps (81 manual temperature ticks); tint is separate. */
    private static String[] buildWbPresets() {
        int n = (10000 - 2000) / 100 + 1;
        String[] a = new String[n];
        for (int i = 0; i < n; i++) a[i] = String.valueOf(2000 + i * 100);
        return a;
    }

    private static String[] buildShutterDecorLabels() {
        String[] a = new String[SHUTTER_PRESETS_TXT.length];
        int[] major = {0, 3, 6, 9, 12, 15, 18, 21, 24, 27, 30, 33, 35};
        for (int i : major) if (i < a.length) a[i] = SHUTTER_PRESETS_TXT[i];
        return a;
    }

    /** Effective ISO table: start at the real hardware minimum, then align to 50-unit steps. */
    private static int[] buildIsoPresets(int first, int upper) {
        int safeFirst = Math.max(1, first);
        int safeUpper = Math.max(safeFirst, upper);
        java.util.ArrayList<Integer> list = new java.util.ArrayList<Integer>();
        list.add(safeFirst);
        int next = ((safeFirst + 49) / 50) * 50;
        if (next <= safeFirst) next = safeFirst + 50;
        for (int v = next; v <= safeUpper; v += 50) list.add(v);
        int[] out = new int[list.size()];
        for (int i = 0; i < out.length; i++) out[i] = list.get(i);
        return out;
    }

    private int indexOfIso(int iso) {
        int best = 0;
        for (int i = 1; i < isoPresets.length; i++) if (Math.abs(isoPresets[i] - iso) < Math.abs(isoPresets[best] - iso)) best = i;
        return best;
    }

    private int indexOfShutter(long shutterNs) {
        int best = 0;
        for (int i = 1; i < SHUTTER_PRESETS_NS.length; i++) if (Math.abs(SHUTTER_PRESETS_NS[i] - shutterNs) < Math.abs(SHUTTER_PRESETS_NS[best] - shutterNs)) best = i;
        return best;
    }

    private static long sanitizeManualShutter(long ns) {
        if (ns <= 0L) return 0L;
        return Math.min(ns, MAX_USABLE_SHUTTER_NS);
    }

    private float sliderToDiopter(int slider) {
        float t = Math.max(0f, Math.min(1f, slider / (float) F_SLIDER_MAX));
        return maxFocusDiopter * (float) Math.pow(t, F_GAMMA);
    }

    private int diopterToSlider(float diopter) {
        if (diopter <= 0f || maxFocusDiopter <= 0f) return 0;
        double t = Math.pow(Math.min(1f, diopter / maxFocusDiopter), 1.0 / F_GAMMA);
        return Math.max(0, Math.min(F_SLIDER_MAX, (int) Math.round(t * F_SLIDER_MAX)));
    }

    private static String formatFocusDistance(float diopter) {
        if (diopter <= 0.000001f) return "∞";
        float meters = 1f / diopter;
        if (meters >= 1f) return String.format(Locale.US, "%.2fm", meters);
        return String.format(Locale.US, "%.0fcm", meters * 100f);
    }

    private boolean isFocusCalibrationExact() {
        return focusDistanceCalibration == CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_CALIBRATED;
    }

    private static String focusCalibrationLabel(int value) {
        if (value == CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_UNCALIBRATED) return "UNCALIBRATED";
        if (value == CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_APPROXIMATE) return "APPROXIMATE";
        if (value == CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_CALIBRATED) return "CALIBRATED";
        return "UNKNOWN(" + value + ")";
    }

    /** Snapshot of all user-facing shooting parameters. Always written so enabling 保留相机状态
     *  immediately captures the current session; the toggle decides whether launch restores it. */
    private void saveCameraState() {
        if (prefs == null) return;
        prefs.edit()
                .putInt(PREF_RAW_MODE, rawMode)
                .putInt(ThymeSettings.STATE_ISO_IDX, isoIdx)
                .putBoolean(ThymeSettings.STATE_ISO_STEP50, true)
                .putInt(ThymeSettings.STATE_SHUTTER_IDX, shutterIdx)
                .putLong(ThymeSettings.STATE_SHUTTER_NS, SHUTTER_PRESETS_NS[Math.max(0, Math.min(SHUTTER_PRESETS_NS.length - 1, shutterIdx))])
                .putBoolean(ThymeSettings.STATE_SHUTTER_THIRD_EV, true)
                .putInt(ThymeSettings.STATE_EV, ev)
                .putInt(ThymeSettings.PREF_EV_INDEX, evCompIndex)
                .putInt(ThymeSettings.STATE_WB_IDX, wbIdx)
                .putBoolean(ThymeSettings.STATE_WB_AUTO, wbAuto)
                .putString("wb_mode", wbMode).putInt("wb_temp_k", wbTempK).putInt("wb_tint", wbTint)
                .putFloat("wb_locked_gain_r", wbLockedGainR).putFloat("wb_locked_gain_b", wbLockedGainB)
                .putInt(ThymeSettings.STATE_MANUAL_ISO, manualIso)
                .putLong(ThymeSettings.STATE_MANUAL_SHUTTER_NS, manualShutterNs)
                .putFloat(ThymeSettings.STATE_F_DIOPTER, fDiopter)
                .putBoolean(ThymeSettings.STATE_F_AUTO, fAuto)
                .apply();
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ThymeLogger.init(getApplicationContext());
        ThymeLogger.event("LIFE", "onCreate");
        // v0.9.9: hapticGear is a preset field and must restore on cold start; initHaptics reads prefs.
        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        initHaptics();
        if (BuildConfig.DEBUG) {
            int testDeg = getIntent().getIntExtra("overlay_deg_for_test", -1);
            if (testDeg >= 0 && testDeg % 90 == 0) { deviceRotation = testDeg % 360; forcedOverlayForTest = true; }
        }
        b2SafetyReset("coldStart");
        requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        getWindow().setFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN, android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN);
        if (android.os.Build.VERSION.SDK_INT >= 28) { android.view.WindowManager.LayoutParams wlp = getWindow().getAttributes(); wlp.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES; getWindow().setAttributes(wlp); }
        // Hardware capabilities are read before restoring controls so ISO/F ranges come from camera0,
        // not from hard-coded UI assumptions.
        cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
        try {
            CameraCharacteristics cc = cm.getCameraCharacteristics("0");
            Rect active = cc.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
            if (active != null && active.width() > 0 && active.height() > 0) {
                activeArrayW = active.width(); activeArrayH = active.height();
            }
            Integer so = cc.get(CameraCharacteristics.SENSOR_ORIENTATION);
            if (so != null) sensorOrientation = so;
            android.util.Range<Integer> sr = cc.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
            if (sr != null) { hardwareMinIso = sr.getLower(); hardwareMaxIso = sr.getUpper(); }
            Integer maxAnalog = cc.get(CameraCharacteristics.SENSOR_MAX_ANALOG_SENSITIVITY);
            android.util.Range<Integer> boostRange = cc.get(CameraCharacteristics.CONTROL_POST_RAW_SENSITIVITY_BOOST_RANGE);
            minIso = hardwareMinIso > 0 ? hardwareMinIso : 50;
            hardwareMaxAnalogIso = maxAnalog != null && maxAnalog > 0 ? maxAnalog : hardwareMaxIso;
            // v0.6: manual RAW ceiling is the real maximum analog sensitivity, not digital boost metadata.
            maxIso = Math.max(minIso, hardwareMaxAnalogIso);
            isoPresets = buildIsoPresets(minIso, maxIso);
            android.util.Range<Long> er = cc.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
            if (er != null && er.getLower() != null && er.getUpper() != null) {
                hardwareMinExposureNs = er.getLower(); hardwareMaxExposureNs = er.getUpper();
            }
            Float md = cc.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
            if (md != null && md > 0f) {
                maxFocusDiopter = md;
                maxFocusDiopterSource = "CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE";
            }
            Float hf = cc.get(CameraCharacteristics.LENS_INFO_HYPERFOCAL_DISTANCE);
            if (hf != null && hf > 0f) hyperfocalDiopter = hf;
            Integer fcal = cc.get(CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION);
            if (fcal != null) focusDistanceCalibration = fcal;
            int[] caps = cc.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
            manualPostAvailable = false;
            if (caps != null) for (int cap : caps) if (cap == CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING) manualPostAvailable = true;
            Integer mrae = cc.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE);
            Integer mraf = cc.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF);
            Integer mrawb = cc.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AWB);
            maxRegionsAe = mrae == null ? 0 : mrae;
            maxRegionsAf = mraf == null ? 0 : mraf;
            maxRegionsAwb = mrawb == null ? 0 : mrawb;
            aeLockAvailable = Boolean.TRUE.equals(cc.get(CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE));
            awbLockAvailable = Boolean.TRUE.equals(cc.get(CameraCharacteristics.CONTROL_AWB_LOCK_AVAILABLE));
            Boolean flashAvailable = cc.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
            flashInfoAvailable = Boolean.TRUE.equals(flashAvailable);
            ThymeLogger.event("FLASH_CAPS", "flashInfoAvailable=" + flashInfoAvailable + " raw=" + flashAvailable
                    + " supportedFlashModes=[OFF,SINGLE,TORCH] initialUiFlashMode=" + flashMode
                    + " manualIso=" + manualIso + " manualShutterNs=" + manualShutterNs);
            // Public SDK35 exposes AWB available modes, but not COLOR_CORRECTION_AVAILABLE_MODES.
            // Retain the calibration check in the probe evidence and rely on real request/result retention.
            ThymeLogger.i(TAG, "PRO_CONTROL_PROBE manualPost=" + manualPostAvailable + " maxRegionsAE=" + maxRegionsAe
                    + " maxRegionsAF=" + maxRegionsAf + " maxRegionsAWB=" + maxRegionsAwb + " AE_LOCK_AVAILABLE=" + aeLockAvailable
                    + " AWB_LOCK_AVAILABLE=" + awbLockAvailable + " runtimeColorMatrix=" + (cc.get(CameraCharacteristics.SENSOR_COLOR_TRANSFORM1) != null)
                    + " wbCalibration=owned_static_ColorMatrix1_D65_ColorMatrix2_A");
            ThymeLogger.i(TAG, "HW_PROBE isoRange=[" + hardwareMinIso + "," + hardwareMaxIso + "] maxAnalog=" + maxAnalog + " postRawBoostRange=" + boostRange
                    + " isoManual=[" + minIso + "," + maxIso + "] isoCount=" + isoPresets.length
                    + " exposureRangeNs=[" + hardwareMinExposureNs + "," + hardwareMaxExposureNs + "] minFocusDiopter=" + maxFocusDiopter
                    + " focusCalibration=" + fcal + " active=" + activeArrayW + "x" + activeArrayH + " orientation=" + sensorOrientation);
            ThymeLogger.event("FOCUS_CAPS", String.format(Locale.US,
                    "maxDiopter=%.9f source=%s hyperfocalDiopter=%.9f hyperfocalMeters=%.9f calibration=%s approximate=%s characteristicMin=%s characteristicHyper=%s",
                    maxFocusDiopter, maxFocusDiopterSource, hyperfocalDiopter, hyperfocalDiopter > 0f ? 1.0f / hyperfocalDiopter : -1.0f,
                    focusCalibrationLabel(focusDistanceCalibration), !isFocusCalibrationExact(), String.valueOf(md), String.valueOf(hf)));
            android.util.Range<Integer> r = cc.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
            if (r != null) { aeCompMin = r.getLower(); aeCompMax = r.getUpper(); }
            Rational st = cc.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP);
            if (st != null && st.getDenominator() > 0) aeCompStep = (double) st.getNumerator() / st.getDenominator();
            ThymeLogger.i(TAG, "AE_COMP range=[" + aeCompMin + "," + aeCompMax + "] step=" + aeCompStep);
        } catch (Throwable t) { ThymeLogger.w(TAG, "HW_PROBE fail " + t); isoPresets = buildIsoPresets(minIso, maxIso); }
        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        gridType = ThymeSettings.getGridType(prefs);
        meteringMode = ThymeSettings.getMeteringMode(prefs);
        boolean keepState = ThymeSettings.keepState(prefs);
        int savedRawMode = prefs.getInt(PREF_RAW_MODE, 0);         rawMode = 0;         if (savedRawMode != 0) {             prefs.edit().putInt(PREF_RAW_MODE, 0).apply();             ThymeLogger.i(TAG, "RAW_MODE_COLLAPSED saved=" + savedRawMode + " -> 0 DNG (RAW10/BOTH uncalibrated retired)");         }
        outputMode = ThymeSettings.getOutputMode(prefs);
        skipJpegOnDng = ThymeSettings.OUTPUT_DNG_ONLY.equals(outputMode);
        if (keepState) {
            ev = Math.max(-4, Math.min(4, prefs.getInt(ThymeSettings.STATE_EV, 0)));
            if (prefs.contains(ThymeSettings.PREF_EV_INDEX)) {
                evCompIndex = Math.max(aeCompMin, Math.min(aeCompMax, prefs.getInt(ThymeSettings.PREF_EV_INDEX, 0)));
                ev = (int) Math.round(evCompIndex * aeCompStep);
            } else {
                evCompIndex = Math.max(aeCompMin, Math.min(aeCompMax, (int) Math.round(ev / (aeCompStep > 0 ? aeCompStep : 1.0))));
            }
            wbIdx = Math.max(0, Math.min(WB_PRESETS.length - 1, prefs.getInt(ThymeSettings.STATE_WB_IDX, 40)));
            wbAuto = prefs.getBoolean(ThymeSettings.STATE_WB_AUTO, true);
            int savedManualIso = Math.max(0, prefs.getInt(ThymeSettings.STATE_MANUAL_ISO, 0));
            int savedIsoIdx = Math.max(0, prefs.getInt(ThymeSettings.STATE_ISO_IDX, 0));
            if (!prefs.contains(ThymeSettings.STATE_ISO_IDX) && !prefs.contains(ThymeSettings.STATE_MANUAL_ISO)) {
                isoIdx = 0;
                manualIso = 0;
            } else if (prefs.getBoolean(ThymeSettings.STATE_ISO_STEP50, false)) {
                isoIdx = Math.max(0, Math.min(isoPresets.length - 1, savedIsoIdx));
                manualIso = savedManualIso > 0 ? isoPresets[indexOfIso(savedManualIso)] : 0;
                if (savedManualIso > maxIso || savedIsoIdx >= isoPresets.length) {
                    ThymeLogger.i(TAG, "STATE_MIGRATE iso clamp savedManual=" + savedManualIso + " savedIdx=" + savedIsoIdx
                            + " -> range=[" + minIso + "," + maxIso + "] idx=" + isoIdx + " manual=" + manualIso);
                }
            } else {
                // v0.4 seven-stop table -> migrate remembered/manual value to nearest 50-step stop.
                int legacyIso = savedManualIso > 0 ? savedManualIso : LEGACY_ISO_PRESETS[Math.min(LEGACY_ISO_PRESETS.length - 1, savedIsoIdx)];
                isoIdx = indexOfIso(legacyIso);
                manualIso = savedManualIso > 0 ? isoPresets[isoIdx] : 0;
                ThymeLogger.i(TAG, "STATE_MIGRATE iso legacyValue=" + legacyIso + " -> idx=" + isoIdx + " value=" + isoPresets[isoIdx]);
            }
            long savedShutter = Math.max(0L, prefs.getLong(ThymeSettings.STATE_MANUAL_SHUTTER_NS, 0L));
            if (prefs.getBoolean(ThymeSettings.STATE_SHUTTER_THIRD_EV, false)) {
                long storedStop = prefs.getLong(ThymeSettings.STATE_SHUTTER_NS, 0L);
                if (storedStop <= 0L) storedStop = SHUTTER_PRESETS_NS[Math.max(0, Math.min(SHUTTER_PRESETS_NS.length - 1, prefs.getInt(ThymeSettings.STATE_SHUTTER_IDX, 0)))];
                shutterIdx = indexOfShutter(storedStop);
                if (savedShutter > 0L) {
                    long clipped = sanitizeManualShutter(savedShutter);
                    shutterIdx = indexOfShutter(clipped);
                    manualShutterNs = SHUTTER_PRESETS_NS[shutterIdx];
                    if (clipped != savedShutter) ThymeLogger.i(TAG, "STATE_MIGRATE shutter manual " + savedShutter + " -> " + manualShutterNs + " (" + SHUTTER_PRESETS_TXT[shutterIdx] + ")");
                } else manualShutterNs = 0L;
            } else {
                int oldIdx = Math.max(0, Math.min(LEGACY_SHUTTER_NS.length - 1, prefs.getInt(ThymeSettings.STATE_SHUTTER_IDX, 0)));
                long legacyStop = savedShutter > 0L ? savedShutter : LEGACY_SHUTTER_NS[oldIdx];
                shutterIdx = indexOfShutter(sanitizeManualShutter(legacyStop));
                manualShutterNs = savedShutter > 0L ? SHUTTER_PRESETS_NS[shutterIdx] : 0L;
                ThymeLogger.i(TAG, "STATE_MIGRATE shutter legacyNs=" + legacyStop + " oldIdx=" + oldIdx + " -> idx=" + shutterIdx + " ns=" + SHUTTER_PRESETS_NS[shutterIdx] + " (" + SHUTTER_PRESETS_TXT[shutterIdx] + ")");
            }
            fAuto = prefs.getBoolean(ThymeSettings.STATE_F_AUTO, true);
            if (prefs.contains(ThymeSettings.STATE_F_DIOPTER)) {
                fDiopter = Math.max(0f, Math.min(maxFocusDiopter, prefs.getFloat(ThymeSettings.STATE_F_DIOPTER, 0f)));
            } else {
                int oldF = Math.max(0, Math.min(LEGACY_F_DIOPTERS.length - 1, prefs.getInt(ThymeSettings.STATE_F_IDX, 0)));
                fDiopter = Math.max(0f, Math.min(maxFocusDiopter, LEGACY_F_DIOPTERS[oldF]));
                ThymeLogger.i(TAG, "STATE_MIGRATE focus legacyIdx=" + oldF + " -> diopter=" + fDiopter);
            }
            fSlider = diopterToSlider(fDiopter);
            fDiopter = sliderToDiopter(fSlider);
        }
        focusPeakingMode = normalizeFocusPeakingMode(prefs.getString(ThymeSettings.PREF_FOCUS_PEAKING, "off"));
        zebraEnabled = prefs.getBoolean(ThymeSettings.PREF_ZEBRA, false);
        zebraThreshold = normalizeZebraThreshold(prefs.getInt(ThymeSettings.PREF_ZEBRA_THRESHOLD, 95));
        peakingColor = normalizePeakingColor(prefs.getString(ThymeSettings.PREF_PEAKING_COLOR, "red"));
        peakingSensitivity = normalizePeakingSensitivity(prefs.getString(ThymeSettings.PREF_PEAKING_SENSITIVITY, "medium"));
        peakingEnabled = shouldDrawPeaking();
        histMode = Math.max(0, Math.min(2, prefs.getInt(ThymeSettings.PREF_HIST_MODE, 0)));
        falseColorEnabled = prefs.getBoolean(ThymeSettings.PREF_FALSE_COLOR, false);
        waveformMode = ThymeSettings.normalizeWaveformMode(prefs.getString(ThymeSettings.PREF_WAVEFORM_MODE, ThymeSettings.WAVEFORM_OFF));
        cropAspect = ThymeSettings.normalizeCropAspect(prefs.getString(ThymeSettings.PREF_CROP_ASPECT, ThymeSettings.CROP_43));
        captureCropAspect = cropAspect;
        minShutter = ThymeSettings.normalizeMinShutter(prefs.getString(ThymeSettings.PREF_MIN_SHUTTER, ThymeSettings.MIN_SHUTTER_OFF));
        ettrEnabled = prefs.getBoolean(ThymeSettings.PREF_ETTR_ENABLED, false);
        handshakeWarningEnabled = prefs.getBoolean(ThymeSettings.PREF_HANDSHAKE_WARNING, false);
        grayFrames = ThymeSettings.normalizeGrayFrames(prefs.getInt(ThymeSettings.PREF_GRAY_FRAMES, 5));
        grayZonePct = ThymeSettings.normalizeGrayZonePct(prefs.getInt(ThymeSettings.PREF_GRAY_ZONE_PCT, 16));
        previewLook = ThymeSettings.normalizePreviewLook(prefs.getString(ThymeSettings.PREF_PREVIEW_LOOK, ThymeSettings.LOOK_OFF));
        dngLookMetadataEnabled = prefs.getBoolean(ThymeSettings.PREF_DNG_LOOK_METADATA_ENABLED, false);
        autoQuickReview = prefs.getBoolean(ThymeSettings.PREF_AUTO_QUICK_REVIEW, false);
        initializeLookLibrary();
        focusBracketShots = ThymeSettings.normalizeFocusBracketShots(prefs.getInt(ThymeSettings.PREF_FOCUS_BRACKET_SHOTS, ThymeSettings.DEFAULT_FOCUS_BRACKET_SHOTS));
        focusBracketStep = (float) ThymeSettings.normalizeFocusBracketStep(
                Double.parseDouble(Float.toString(prefs.getFloat(ThymeSettings.PREF_FOCUS_BRACKET_STEP, (float) ThymeSettings.DEFAULT_FOCUS_BRACKET_STEP))));
        focusBracketDirection = ThymeSettings.normalizeFocusBracketDirection(prefs.getString(ThymeSettings.PREF_FOCUS_BRACKET_DIRECTION, ThymeSettings.FOCUS_BRACKET_NEAR));
        focusBracketArmed = false;
        focusBracketActive = false;
        focusBracketPhase = "idle";
        rawComputeMode = ThymeSettings.normalizeRawComputeMode(prefs.getString(ThymeSettings.PREF_RAW_COMPUTE_MODE, ThymeSettings.RAW_COMPUTE_OFF));
        rawStackFrames = ThymeSettings.normalizeRawStackFrames(prefs.getInt(ThymeSettings.PREF_RAW_STACK_FRAMES, ThymeSettings.DEFAULT_RAW_STACK_FRAMES));
        rawMonoFilter = ThymeSettings.getRawMonoFilter(prefs);
        if (isJpegOnlyOutput() && ThymeLinearRaw.isMonoMode(rawComputeMode)) rawComputeMode = ThymeSettings.RAW_COMPUTE_OFF;
        rawStackActive = false;
        rawStackCancelRequested = false;
        rawStackPhase = "idle";
        rawStackLastError = "";
        rawStackFactor = ThymeLinearRaw.factorForMode(rawComputeMode);
        rawStackTargetFrames = ThymeLinearRaw.framesForMode(rawComputeMode, rawStackFrames);
        boolean initMono = ThymeLinearRaw.isMonoMode(rawComputeMode);
        rawStackLastOutW = initMono ? ThymeLinearRaw.MONO_WIDTH : rawStackFactor == 0 ? 0 : ThymeLinearRaw.outputWidth(rawStackFactor);
        rawStackLastOutH = initMono ? ThymeLinearRaw.MONO_HEIGHT : rawStackFactor == 0 ? 0 : ThymeLinearRaw.outputHeight(rawStackFactor);
        rawStackLastFrames = rawStackTargetFrames;
        rawStackPeakAccumulatorBytes = initMono ? ThymeLinearRaw.monoWorkingSetBytes() : rawStackFactor == 0 ? 0L : ThymeLinearRaw.outputPayloadBytes(rawStackFactor);
        ThymeLogger.i(TAG, "RAW_COMPUTE_CONFIG mode=" + rawComputeMode + " stackFrames=" + rawStackFrames
                + " factor=" + rawStackFactor + " outW=" + rawStackLastOutW + " outH=" + rawStackLastOutH
                + " stackWarning=" + (ThymeLinearRaw.isSequentialMode(rawComputeMode) ? "此模式请使用静止机位拍摄" : "none")
                + " lscPolicy=" + (initMono ? "mono108_linear_no_cfa_no_lsc" : rawStackFactor > 0 ? "skip_bayer_gainmap_neutral_linear" : "legacy_cfa_unchanged")
                + " rawMonoFilter=" + rawMonoFilter);
        mfLoupeEnabled = prefs.getBoolean(ThymeSettings.PREF_MF_LOUPE_ENABLED, true);
        countdownSec = Math.max(0, Math.min(10, prefs.getInt(ThymeSettings.PREF_COUNTDOWN_SEC, 0)));
        if (!(countdownSec == 0 || countdownSec == 2 || countdownSec == 5 || countdownSec == 10)) countdownSec = 0;
        String savedWbMode = prefs.getString("wb_mode", wbAuto ? WB_MODE_AUTO : WB_MODE_MANUAL);
        wbMode = WB_MODE_MANUAL.equals(savedWbMode) || WB_MODE_LOCKED.equals(savedWbMode) ? savedWbMode : WB_MODE_AUTO;
        if (!WB_MODE_AUTO.equals(wbMode)) {
            try { wbTempK = Integer.parseInt(WB_PRESETS[wbIdx]); } catch (Throwable ignored) { wbTempK = 5500; }
        }
        wbTempK = Math.max(ThymeWbCalib.MIN_K, Math.min(ThymeWbCalib.MAX_K, prefs.getInt("wb_temp_k", wbTempK)));
        wbTint = Math.max(ThymeWbCalib.MIN_TINT, Math.min(ThymeWbCalib.MAX_TINT, prefs.getInt("wb_tint", 0)));
        wbLockedGainR = Math.max(0.25f, Math.min(4f, prefs.getFloat("wb_locked_gain_r", wbLockedGainR)));
        wbLockedGainB = Math.max(0.15f, Math.min(6f, prefs.getFloat("wb_locked_gain_b", wbLockedGainB)));
        wbAuto = WB_MODE_AUTO.equals(wbMode);
        awbLocked = false; aeLocked = false; independentAeEnabled = false;
        int savedAebCount = prefs.getInt("aeb_count", 3);
        aebShotCount = (savedAebCount == 5) ? 5 : 3;
        int savedAebStep = prefs.getInt("aeb_step_tenths", 10);
        aebStepTenths = (savedAebStep == 5 || savedAebStep == 10 || savedAebStep == 20) ? savedAebStep : 10;
        aebStepEv = Math.max(1, aebStepTenths / 10);
        zebraHintShown = prefs.getBoolean("zebra_hint_shown", false);
        ThymeLogger.i(TAG, "ASSIST_CONFIG focus_peaking=" + focusPeakingMode + " peakingActive=" + peakingEnabled
                + " color=" + peakingColor + " sensitivity=" + peakingSensitivity + " zebra=" + zebraEnabled
                + " zebraThreshold=" + zebraThreshold + " thresholdY=" + zebraThresholdY()
                + " falseColor=" + falseColorEnabled + " waveformMode=" + waveformMode + " cropAspect=" + cropAspect
                + " histMode=" + histMode + " min_shutter=" + minShutter + " ettr_enabled=" + ettrEnabled
                + " handshake_warning=" + handshakeWarningEnabled + " gray_frames=" + grayFrames + " gray_zone_pct=" + grayZonePct);
        // Remove legacy lens zoom state permanently; v0.5 is always 1x full active array.
        if (prefs.contains("state_lens_idx")) prefs.edit().remove("state_lens_idx").apply();
        // DEBUG-only one-shot automation extras override the persisted snapshot for this launch.
        if (BuildConfig.DEBUG) {
            int launchIso = getIntent().getIntExtra("iso", 0);
            long launchShutter = getIntent().getLongExtra("shutter_ns", 0L);
            if (launchIso > 0) { isoIdx = indexOfIso(launchIso); manualIso = isoPresets[isoIdx]; }
            if (launchShutter > 0) { shutterIdx = indexOfShutter(sanitizeManualShutter(launchShutter)); manualShutterNs = SHUTTER_PRESETS_NS[shutterIdx]; }
        }
        ThymeLogger.i(TAG, "STATE keep=" + keepState + " grid=" + gridType + " meter=" + meteringMode
                + " iso=" + manualIso + " shutterNs=" + manualShutterNs + " ev=" + ev
                + " wbAuto=" + wbAuto + " wb=" + WB_PRESETS[wbIdx]
                + " fAuto=" + fAuto + " fDiopter=" + fDiopter + " fDisplay=" + formatFocusDistance(fDiopter)
                + " zoom=1.0(full active)");
        ThymeLogger.i(TAG, "MODE=" + RAW_MODES[rawMode]);
        buildUi();
        applyPreviewEffect("restore");
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        workerThread = new HandlerThread("thyme108");
        workerThread.start();
        worker = new Handler(workerThread.getLooper());
        uiHandler = new Handler(Looper.getMainLooper());
        startPreviewSampler();
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, 7);
        }
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.READ_MEDIA_IMAGES}, 8);
        }
        overlayOrientationListener = new OrientationEventListener(this) {
            @Override public void onOrientationChanged(int orientation) {
                if (forcedOverlayForTest) return;
                if (orientation == OrientationEventListener.ORIENTATION_UNKNOWN) return;
                lastOrientationRaw = orientation;
                applyOrientationSample(orientation, "sensor");
            }
        };
    }

    /**
     * Orientation update with 10-degree hysteresis around the 45-degree quadrant boundaries.
     * The old hard (orientation + 45) / 90 rounding could flip 0<->90<->270 while the phone
     * was held near a boundary, making the level's 0/180-degree arcs look pinned while the
     * rest of the UI remained in the previous quadrant.  We only accept a new quadrant when
     * the raw sample is at least 55 degrees away from the current quadrant, so the static
     * arc layer and the gravity-derived roll share one stable rotation value.
     */
    private void applyOrientationSample(int orientation, String source) {
        if (orientation == OrientationEventListener.ORIENTATION_UNKNOWN) return;
        int deg = (((orientation + 45) / 90) * 90) % 360;
        if (deg != deviceRotation) {
            int d = ((orientation - deviceRotation) % 360 + 360) % 360;
            if (d > 180) d -= 360;
            if (Math.abs(d) >= 55) {
                int old = deviceRotation;
                deviceRotation = deg;
                ThymeLogger.i(TAG, "ORIENT deg=" + deg + " raw=" + orientation + " from=" + old + " source=" + source);
                runOnUiThread(new Runnable() { public void run() { applyOverlayOrientation(deviceRotation); } });
            }
        }
    }

    private void syncDeviceRotationFromLastOrientation() {
        if (lastOrientationRaw != OrientationEventListener.ORIENTATION_UNKNOWN)
            applyOrientationSample(lastOrientationRaw, "config");
    }

    // ===================== handoff #10 task 1: realtime preview parameters =====================

    /** Fallback vendor-like CCM (calibration_static.json colorTransform1) used only until the first
     *  real preview COLOR_CORRECTION_TRANSFORM has been cached. */
    private ColorSpaceTransform buildFallbackCcm() {
        int[][][] m = {
            {{94, 128}, {-16, 128}, {-11, 128}},
            {{-35, 128}, {142, 128}, {18, 128}},
            {{-2, 128}, {28, 128}, {52, 128}}
        };
        Rational[] e = new Rational[9];
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) e[i * 3 + j] = new Rational(m[i][j][0], m[i][j][1]);
        return new ColorSpaceTransform(e);
    }

    private static ColorSpaceTransform identityCcm() {
        Rational[] e = new Rational[9];
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++)
            e[i * 3 + j] = new Rational(i == j ? 1 : 0, 1);
        return new ColorSpaceTransform(e);
    }

    private static String ccmText(ColorSpaceTransform ct) {
        if (ct == null) return "null";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 9; i++) {
            if (i > 0) sb.append(',');
            Rational r = ct.getElement(i % 3, i / 3);
            sb.append(r == null ? "null" : (r.getNumerator() + "/" + r.getDenominator()));
        }
        return sb.toString();
    }

    private static double blackbodyGainR(double t) {
        // inverse of Tanner Helland blackbody RGB: gain = G/R
        double r, g;
        if (t <= 66.0) {
            r = 255.0;
            g = 99.4708025861 * Math.log(t) - 161.1195681661;
        } else {
            r = 329.698727446 * Math.pow(t - 60.0, -0.1332047592);
            g = 288.1221695283 * Math.pow(t - 60.0, -0.0755148492);
        }
        r = Math.max(1e-3, Math.min(255.0, r));
        g = Math.max(1e-3, Math.min(255.0, g));
        return g / r;
    }

    private static double blackbodyGainB(double t) {
        // inverse of Tanner Helland blackbody RGB: gain = G/B
        double g, b;
        if (t <= 66.0) {
            g = 99.4708025861 * Math.log(t) - 161.1195681661;
            if (t <= 19.0) b = 0.0; else b = 138.5177312231 * Math.log(t - 10.0) - 305.0447927307;
        } else {
            g = 288.1221695283 * Math.pow(t - 60.0, -0.0755148492);
            b = 255.0;
        }
        g = Math.max(1e-3, Math.min(255.0, g));
        b = Math.max(1e-3, Math.min(255.0, b));
        return g / b;
    }

    /** Kelvin -> (R gain, B gain) with G fixed at 1.0 (RggbChannelVector(r,1,1,b)).
     *  Physical inverse-blackbody ratios are anchored at 6000K to the S5KHMX RGGB baseline
     *  (R~1.90, B~1.68) and contrast-shaped so low Kelvin is visibly cool/blue and high Kelvin warm/yellow. */
    private float[] kelvinToRggb(int kelvin) {
        int k = Math.max(1500, Math.min(10000, kelvin));
        double t = k / 100.0, t0 = 60.0;
        double relR = blackbodyGainR(t) / blackbodyGainR(t0);
        double relB = blackbodyGainB(t) / blackbodyGainB(t0);
        // 6000K is anchored to the vendor AWB neutral (R~1.90, B~1.68).  Blackbody R/B only moves
        // ~13% from 6000K to 7000K, so the cool side uses gamma 1.5 and the warm side a steeper
        // calibrated gamma 3.2: at 7000K -> R~2.11, B~1.26, a clearly golden/yellow preview.
        double gamma = (k > 6000) ? 3.2 : 1.5;
        double r = 1.90 * Math.pow(relR, gamma);
        double b = 1.68 * Math.pow(relB, gamma);
        r = Math.max(0.80, Math.min(2.60, r));
        b = Math.max(0.80, Math.min(3.80, b));
        return new float[]{(float) r, (float) b};
    }

    private int compensationIndex() {
        return Math.max(aeCompMin, Math.min(aeCompMax, evCompIndex));
    }

    private boolean isFullManual() { return manualIso > 0 && manualShutterNs > 0; }
    private boolean isAeFullyAuto() { return manualIso == 0 && manualShutterNs == 0; }
    private boolean isAllAutoMaster() { return wbAuto && fAuto && manualShutterNs == 0 && manualIso == 0; }

    private String formatCompValue(int idx) {
        double v = idx * aeCompStep;
        if (Math.abs(v) < 0.0001) return "0.0";
        return String.format(Locale.US, "%+.1f", v);
    }

    private static String[] buildEvRulerLabels(int min, int max, double step) {
        String[] a = new String[max - min + 1];
        for (int idx = min; idx <= max; idx++) {
            if (Math.abs(Math.rint(idx * step) - idx * step) < 0.0001) {
                double whole = idx * step;
                if (whole >= -3.0001 && whole <= 3.0001) {
                    int w = (int) Math.round(whole);
                    a[idx - min] = w > 0 ? ("+" + w) : String.valueOf(w);
                }
            }
        }
        return a;
    }

    /** EV cell: adjustable in true AE AUTO, unavailable in half-manual AE_OFF, live meter in full manual. */
    private void updateEvDisplay() {
        if (evText == null) return;
        if (isFullManual()) {
            if (pickerKind == 2) closePicker();
            evText.setText(meterDisplay);
            evText.setTextColor(Color.WHITE);
        } else if (!isAeFullyAuto()) {
            if (pickerKind == 2) closePicker();
            evText.setText("--");
            evText.setTextColor(0xFF9A9DA4);
        } else {
            evText.setText(formatCompValue(evCompIndex));
            evText.setTextColor(pickerKind == 2 ? 0xFFFFC107 : Color.WHITE);
        }
    }

    private void closePicker() {
        if (pickerPanel != null) pickerPanel.setVisibility(View.GONE);
        pickerKind = -1;
        clearParamColors();
        updateEvDisplay();
        if (masterBtn != null) updateMasterButton();
    }

    private ThymeExposureController.Config exposureConfig() {
        ThymeExposureController.Config c = new ThymeExposureController.Config();
        c.minShutterNs = ThymeSettings.minShutterNs(minShutter);
        c.ettrEnabled = ettrEnabled;
        c.manualIso = manualIso;
        c.manualShutterNs = manualShutterNs;
        c.aeLocked = aeLocked;
        c.aebActive = aebActive;
        c.focusBracketActive = focusBracketActive;
        c.rawStackActive = rawStackActive;
        c.flashMode = flashMode;
        c.minIso = minIso;
        c.maxIso = maxIso;
        c.hardwareMinExpNs = hardwareMinExposureNs;
        c.hardwareMaxExpNs = hardwareMaxExposureNs;
        c.evTrimEv = evCompIndex * aeCompStep;
        return c;
    }

    /** Applies AE/AWB parameters. forPreview=true enables the realtime preview rules from handoff #10:
     *  preview shutter clamp <=100ms + SENSOR_FRAME_DURATION, ISO/S mutual fallback, manual WB gains+CCM. */
    private void applyParams(CaptureRequest.Builder b, boolean forPreview) {
        // Diagnostic probe: dynamic lens shading map is only populated when explicitly requested.
        try {
            b.set(CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE,
                    CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE_ON);
        } catch (Throwable t) { ThymeLogger.w(TAG, "LSC_REQ fail " + t); }
        boolean manIso = manualIso > 0;
        boolean manS = manualShutterNs > 0;
        ThymeExposureController.Request servoReq = exposureControl.snapshotForApply(exposureConfig(), SystemClock.uptimeMillis());
        if (servoReq != null) {
            // Batch-2 software servo: preview and still read the exact same equivalent exposure pair.
            int iso = Math.max(minIso, Math.min(maxIso, servoReq.iso));
            long exp = Math.max(hardwareMinExposureNs, Math.min(hardwareMaxExposureNs, servoReq.expNs));
            b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF);
            try { b.set(CaptureRequest.CONTROL_AE_LOCK, false); } catch (Throwable ignored) {}
            b.set(CaptureRequest.SENSOR_SENSITIVITY, iso);
            if (forPreview) {
                long pe = Math.max(hardwareMinExposureNs, Math.min(exp, 100000000L));
                b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, pe);
                b.set(CaptureRequest.SENSOR_FRAME_DURATION, Math.max(pe, 33333333L));
                previewReqIso = iso;
                previewReqExpNs = pe;
            } else {
                b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, exp);
            }
        } else if (manIso || manS) {
            int iso = manIso ? manualIso : (lastAutoIso > 0 ? lastAutoIso : 100);
            long exp = manS ? manualShutterNs : (lastAutoExpNs > 0 ? lastAutoExpNs : 20000000L);
            b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF);
            try { b.set(CaptureRequest.CONTROL_AE_LOCK, false); } catch (Throwable ignored) {}
            b.set(CaptureRequest.SENSOR_SENSITIVITY, iso);
            if (forPreview) {
                long pe = Math.max(hardwareMinExposureNs, Math.min(exp, 100000000L));
                b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, pe);
                b.set(CaptureRequest.SENSOR_FRAME_DURATION, Math.max(pe, 33333333L));
                previewReqIso = iso;
                previewReqExpNs = pe;
            } else {
                b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, exp);
            }
        } else {
            int aeMode = CaptureRequest.CONTROL_AE_MODE_ON;
            if (flashMode == 1) aeMode = CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH;
            // Single flash is a still-only event: keep preview in plain ON so the HAL never treats it as an auto-flash or torch preview.
            else if (flashMode == 2) aeMode = forPreview ? CaptureRequest.CONTROL_AE_MODE_ON : CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH;
            else if (flashMode == 3) aeMode = CaptureRequest.CONTROL_AE_MODE_ON;
            b.set(CaptureRequest.CONTROL_AE_MODE, aeMode);
            b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, compensationIndex());
            if (aeLockAvailable) { try { b.set(CaptureRequest.CONTROL_AE_LOCK, aeLocked && !aebActive); } catch (Throwable t) { ThymeLogger.w(TAG, "AE_LOCK req fail " + t); } }
            if (forPreview) { previewReqIso = -1; previewReqExpNs = -1L; }
        }
        // v0.5.6: every preview/still builder owns FLASH_MODE explicitly, so no HAL can retain a
        // TORCH/SINGLE value from a previous repeating request. Singles are preview-OFF/still-SINGLE.
        // Torch is driven by the active session request because setTorchMode alone returns CAMERA_IN_USE.
        int requestedFlashMode = CaptureRequest.FLASH_MODE_OFF;
        if (flashMode == 2 && !forPreview) requestedFlashMode = CaptureRequest.FLASH_MODE_SINGLE;
        else if (flashMode == 3) requestedFlashMode = CaptureRequest.FLASH_MODE_TORCH;
        try { b.set(CaptureRequest.FLASH_MODE, requestedFlashMode); }
        catch (Throwable t) { ThymeLogger.w("FLASH_REQ", "set_fail target=" + (forPreview ? "preview" : "still") + " mode=" + flashMode + " requested=" + requestedFlashMode + " err=" + t); }
        logFlashRequest(forPreview, b);
        try {
            MeteringRectangle[] ae = (independentAeEnabled && maxRegionsAe >= 1) ? new MeteringRectangle[]{sensorRegion(independentAeNx, independentAeNy, 0.05f, MeteringRectangle.METERING_WEIGHT_MAX)} : meteringRegions();
            if (ae != null) b.set(CaptureRequest.CONTROL_AE_REGIONS, ae);
        } catch (Throwable t) { ThymeLogger.w(TAG, "AE_REGIONS fail " + t); }
        if (fAuto) {
            b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
        } else {
            b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF);
            b.set(CaptureRequest.LENS_FOCUS_DISTANCE, fDiopter);
        }
        // v0.5 removed LENS/digital zoom: every preview and still request owns the full active array.
        b.set(CaptureRequest.SCALER_CROP_REGION, new Rect(0, 0, activeArrayW, activeArrayH));
        boolean fixedWb = !WB_MODE_AUTO.equals(wbMode);
        boolean lockFreeze = !fixedWb && awbLocked && awbLockAvailable;
        if (!fixedWb) manualCcmPriming = false;
        if (!forPreview && !fixedWb && !lockFreeze) return; // ordinary AUTO still keeps vendor AWB exactly as before
        if (!fixedWb) {
            b.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO);
            b.set(CaptureRequest.COLOR_CORRECTION_MODE, CaptureRequest.COLOR_CORRECTION_MODE_FAST);
            if (lockFreeze) {
                // AWB-L is an independent real CONTROL_AWB_LOCK freeze; do not reset gains while locked.
                b.set(CaptureRequest.CONTROL_AWB_LOCK, true);
            } else if (forPreview) {
                b.set(CaptureRequest.CONTROL_AWB_LOCK, false);
                // Explicitly clear manual colour state when returning to AUTO. Some vendor HALs keep
                // TRANSFORM_MATRIX gains/CCM sticky until neutral values accompany AUTO.
                try {
                    b.set(CaptureRequest.COLOR_CORRECTION_GAINS, new RggbChannelVector(1f, 1f, 1f, 1f));
                    b.set(CaptureRequest.COLOR_CORRECTION_TRANSFORM, identityCcm());
                } catch (Throwable t) { ThymeLogger.w(TAG, "AWB neutral reset fail " + t); }
            }
        } else {
            float gr, gb;
            if (WB_MODE_LOCKED.equals(wbMode)) { gr = wbLockedGainR; gb = wbLockedGainB; }
            else { double[] g = ThymeWbCalib.gainsFor(wbTempK, wbTint); gr = (float) g[0]; gb = (float) g[2]; }
            if (forPreview && lastCcm == null) {
                if (!manualCcmPriming) {
                    manualCcmPriming = true;
                    manualCcmPrimeFrames = 0;
                    manualCcmPrimeStartedAt = SystemClock.elapsedRealtime();
                    String begin = "WB_CCM_PRIME begin mode=" + wbMode + " kelvin=" + wbTempK + " tint=" + wbTint + " lastCcm=null";
                    Log.i(TAG, begin);
                    ThymeLogger.event("WB_CCM_PRIME", "begin mode=" + wbMode + " kelvin=" + wbTempK + " tint=" + wbTint);
                }
                // Cold fixed-WB startup: let the vendor AWB produce its real ColorSpaceTransform first.
                // The persisted/UI WB mode stays fixed; only this brief priming preview request uses AUTO.
                b.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO);
                b.set(CaptureRequest.CONTROL_AWB_LOCK, false);
                b.set(CaptureRequest.COLOR_CORRECTION_MODE, CaptureRequest.COLOR_CORRECTION_MODE_FAST);
                try {
                    b.set(CaptureRequest.COLOR_CORRECTION_GAINS, new RggbChannelVector(1f, 1f, 1f, 1f));
                    b.set(CaptureRequest.COLOR_CORRECTION_TRANSFORM, identityCcm());
                } catch (Throwable t) { ThymeLogger.w(TAG, "WB_CCM_PRIME neutral reset fail " + t); }
                return;
            }
            manualCcmPriming = false;
            RggbChannelVector vec = new RggbChannelVector(gr, 1.0f, 1.0f, gb);
            b.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_OFF);
            b.set(CaptureRequest.CONTROL_AWB_LOCK, false);
            b.set(CaptureRequest.COLOR_CORRECTION_MODE, CaptureRequest.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX);
            b.set(CaptureRequest.COLOR_CORRECTION_GAINS, vec);
            ColorSpaceTransform ct = lastCcm;
            if (ct == null) { try { ct = buildFallbackCcm(); } catch (Throwable t) {} }
            if (ct != null) b.set(CaptureRequest.COLOR_CORRECTION_TRANSFORM, ct);
        }
    }

    private static String flashModeLabel(int mode) {
        return mode == 0 ? "OFF" : mode == 1 ? "AUTO" : mode == 2 ? "SINGLE" : mode == 3 ? "TORCH" : "UNKNOWN";
    }
    private static String flashAeName(Integer mode) {
        if (mode == null) return "null";
        switch (mode) {
            case CaptureRequest.CONTROL_AE_MODE_OFF: return "OFF";
            case CaptureRequest.CONTROL_AE_MODE_ON: return "ON";
            case CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH: return "ON_AUTO_FLASH";
            case CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH: return "ON_ALWAYS_FLASH";
            case CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH_REDEYE: return "ON_AUTO_FLASH_REDEYE";
            case CaptureRequest.CONTROL_AE_MODE_ON_EXTERNAL_FLASH: return "ON_EXTERNAL_FLASH";
            default: return "OTHER";
        }
    }
    private static String flashHwModeName(Integer mode) {
        if (mode == null) return "null";
        switch (mode) {
            case CaptureRequest.FLASH_MODE_OFF: return "OFF";
            case CaptureRequest.FLASH_MODE_SINGLE: return "SINGLE";
            case CaptureRequest.FLASH_MODE_TORCH: return "TORCH";
            default: return "OTHER";
        }
    }
    private static String flashStateNameOf(Integer state) {
        if (state == null) return "null";
        switch (state) {
            case CaptureResult.FLASH_STATE_UNAVAILABLE: return "UNAVAILABLE";
            case CaptureResult.FLASH_STATE_CHARGING: return "CHARGING";
            case CaptureResult.FLASH_STATE_READY: return "READY";
            case CaptureResult.FLASH_STATE_FIRED: return "FIRED";
            case CaptureResult.FLASH_STATE_PARTIAL: return "PARTIAL";
            default: return "OTHER";
        }
    }
    private static String flashVal(Integer v, String name) { return v == null ? "null" : v + "(" + name + ")"; }

    /** Actual builder contents handed to Camera2 for every preview/still request; preview logs only on change. */
    private void logFlashRequest(boolean forPreview, CaptureRequest.Builder b) {
        try {
            Integer reqAe = b.get(CaptureRequest.CONTROL_AE_MODE);
            Integer reqFlash = b.get(CaptureRequest.FLASH_MODE);
            String target = forPreview ? "preview" : "still";
            String branch = reqAe != null && reqAe == CaptureRequest.CONTROL_AE_MODE_OFF
                    ? (manualIso > 0 || manualShutterNs > 0 ? "manual_ae_off" : "servo_ae_off")
                    : reqAe != null && reqAe == CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH ? "auto_always_flash"
                    : reqAe != null && reqAe == CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH ? "auto_auto_flash" : "auto_on";
            String line = "FLASH_REQ target=" + target + " mode=" + flashMode + "(" + flashModeLabel(flashMode) + ")"
                    + " reqAeMode=" + flashVal(reqAe, flashAeName(reqAe))
                    + " reqFlashMode=" + flashVal(reqFlash, flashHwModeName(reqFlash))
                    + " branch=" + branch + " flashInfoAvailable=" + flashInfoAvailable
                    + " manualIso=" + manualIso + " manualShutterNs=" + manualShutterNs
                    + " builderHasAe=" + (reqAe != null) + " builderHasFlash=" + (reqFlash != null)
                    + " ts=" + SystemClock.elapsedRealtime();
            if (forPreview) {
                String sig = flashMode + "|" + reqAe + "|" + reqFlash + "|" + branch + "|" + manualIso + "|" + manualShutterNs;
                if (sig.equals(lastPreviewFlashReqSig)) return;
                lastPreviewFlashReqSig = sig;
            }
            ThymeLogger.event("FLASH_REQ", line);
        } catch (Throwable t) { ThymeLogger.w("FLASH_REQ", "log_fail " + t); }
    }

    /** Actual submitted request vs CaptureResult readback; preview logs on change, still logs every frame. */
    private void logFlashResultIfChanged(String target, CaptureRequest request, CaptureResult tr, boolean force) {
        try {
            if (request == null || tr == null) return;
            Integer reqAe = request.get(CaptureRequest.CONTROL_AE_MODE);
            Integer reqFlash = request.get(CaptureRequest.FLASH_MODE);
            Integer resAe = tr.get(CaptureResult.CONTROL_AE_MODE);
            Integer resFlashMode = tr.get(CaptureResult.FLASH_MODE);
            Integer resFlashState = tr.get(CaptureResult.FLASH_STATE);
            if ("preview".equals(target)) {
                lastPreviewResultFlashMode = resFlashMode == null ? -1 : resFlashMode;
                lastPreviewResultFlashState = resFlashState == null ? -1 : resFlashState;
            }
            String sig = flashMode + "|" + reqAe + "|" + reqFlash + "|" + resAe + "|" + resFlashMode + "|" + resFlashState;
            if (!force) {
                if ("preview".equals(target)) {
                    if (sig.equals(lastPreviewFlashResultSig)) return;
                    lastPreviewFlashResultSig = sig;
                } else {
                    if (sig.equals(lastStillPartialFlashSig)) return;
                    lastStillPartialFlashSig = sig;
                }
            }
            boolean fired = resFlashState != null && (resFlashState == CaptureResult.FLASH_STATE_FIRED || resFlashState == CaptureResult.FLASH_STATE_PARTIAL);
            String line = "FLASH_RESULT target=" + target + " uiModeNow=" + flashMode + "(" + flashModeLabel(flashMode) + ")"
                    + " reqAeMode=" + flashVal(reqAe, flashAeName(reqAe))
                    + " reqFlashMode=" + flashVal(reqFlash, flashHwModeName(reqFlash))
                    + " resultAeMode=" + flashVal(resAe, flashAeName(resAe))
                    + " resultFlashMode=" + flashVal(resFlashMode, flashHwModeName(resFlashMode))
                    + " resultFlashState=" + flashVal(resFlashState, flashStateNameOf(resFlashState))
                    + " fired=" + fired + " flashInfoAvailable=" + flashInfoAvailable
                    + " ts=" + SystemClock.elapsedRealtime();
            ThymeLogger.event("FLASH_RESULT", line);
        } catch (Throwable t) { ThymeLogger.w("FLASH_RESULT", "log_fail " + t); }
    }

    /** Map a normalized display-preview point (0..1 across/right, 0..1 down) to the sensor active array,
     *  honoring SENSOR_ORIENTATION. The main sensor reports 90: raw X follows display Y, raw Y follows
     *  inverted display X. halfNorm is the half-size in normalized display units. */
    private MeteringRectangle sensorRegion(float nx, float ny, float halfNorm, int weight) {
        float rx, ry;
        if (sensorOrientation == 90) { rx = ny; ry = 1f - nx; }
        else if (sensorOrientation == 180) { rx = 1f - nx; ry = 1f - ny; }
        else if (sensorOrientation == 270) { rx = 1f - ny; ry = nx; }
        else { rx = nx; ry = ny; }
        rx = Math.max(0f, Math.min(1f, rx));
        ry = Math.max(0f, Math.min(1f, ry));
        int cx = Math.round(rx * activeArrayW), cy = Math.round(ry * activeArrayH);
        int hw = Math.round(halfNorm * activeArrayW), hh = Math.round(halfNorm * activeArrayH);
        int left = Math.max(0, cx - hw), top = Math.max(0, cy - hh);
        int right = Math.min(activeArrayW, cx + hw), bottom = Math.min(activeArrayH, cy + hh);
        return new MeteringRectangle(left, top, Math.max(1, right - left), Math.max(1, bottom - top), weight);
    }

    /** Metering choices implemented with Camera2 AE regions in real active-array coordinates.
     *  AVERAGE leaves regions unset so the HAL's full-frame default is preserved. */
    private MeteringRectangle[] meteringRegions() {
        if (meteringMode == ThymeSettings.METER_CENTER) {
            return new MeteringRectangle[]{sensorRegion(0.5f, 0.5f, 0.20f, MeteringRectangle.METERING_WEIGHT_MAX)};
        }
        if (meteringMode == ThymeSettings.METER_SPOT) {
            return new MeteringRectangle[]{sensorRegion(0.5f, 0.5f, 0.05f, MeteringRectangle.METERING_WEIGHT_MAX)};
        }
        return null;
    }

    /** Diagnostic only: sampled Y' (0..255) of the TextureView preview, read at the throttled PRV cadence. */
    private float samplePreviewMeanY() {
        if (previewView == null || !previewView.isAvailable()) return -1f;
        if (!tryAcquirePreviewBitmapLease()) return previewMeanYLast;
        try {
            final int sw = 96, sh = 208;
            if (previewProbeBitmap == null) previewProbeBitmap = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
            previewProbeBitmap = readPreviewBitmapOnMain(previewProbeBitmap, "camera_callback_meanY");
            if (previewProbeBitmap == null) return previewMeanYLast;
            int[] px = new int[sw * sh];
            previewProbeBitmap.getPixels(px, 0, sw, 0, 0, sw, sh);
            long sum = 0;
            for (int c : px) sum += (((c >> 16) & 255) * 54 + ((c >> 8) & 255) * 183 + (c & 255) * 19);
            previewMeanYLast = sum / (float) (px.length * 256);
            return previewMeanYLast;
        } catch (Throwable t) { return previewMeanYLast; }
        finally { releasePreviewBitmapLease(); }
    }

    /** Preview CaptureCallback: throttled readback log every 500ms + auto-exposure/CCM caching. */
    private final CameraCaptureSession.CaptureCallback previewCallback = new CameraCaptureSession.CaptureCallback() {
        @Override
        public void onCaptureCompleted(CameraCaptureSession session, CaptureRequest request, TotalCaptureResult tr) {
            try {
                try { lastFrameNumber = tr.getFrameNumber(); } catch (Throwable ignored) {}
                previewResultFrames++;
                previewResultLastAt = SystemClock.elapsedRealtime();
                Integer aeMode = tr.get(CaptureResult.CONTROL_AE_MODE);
                Integer resultFlashMode = tr.get(CaptureResult.FLASH_MODE);
                Integer resultFlashState = tr.get(CaptureResult.FLASH_STATE);
                logFlashResultIfChanged("preview", request, tr, false);
                Integer iso = tr.get(CaptureResult.SENSOR_SENSITIVITY);
                Long exp = tr.get(CaptureResult.SENSOR_EXPOSURE_TIME);
                if (exp != null) lastPreviewActualExpNs = exp;
                if (iso != null) lastPreviewActualIso = iso;
                if (aeMode != null) lastPreviewActualAeMode = aeMode;
                Integer evv = tr.get(CaptureResult.CONTROL_AE_EXPOSURE_COMPENSATION);
                Integer awb = tr.get(CaptureResult.CONTROL_AWB_MODE);
                Integer ccMode = tr.get(CaptureResult.COLOR_CORRECTION_MODE);
                RggbChannelVector g = tr.get(CaptureResult.COLOR_CORRECTION_GAINS);
                if (g != null) {
                    lastResultGainR = g.getRed(); lastResultGainGe = g.getGreenEven(); lastResultGainGo = g.getGreenOdd(); lastResultGainB = g.getBlue();
                }
                if (awb != null) lastResultAwbMode = awb;
                if (ccMode != null) lastResultCcMode = ccMode;
                lastResultAwbLock = tr.get(CaptureResult.CONTROL_AWB_LOCK);
                lastResultAeLock = tr.get(CaptureResult.CONTROL_AE_LOCK);
                ColorSpaceTransform ct = tr.get(CaptureResult.COLOR_CORRECTION_TRANSFORM);
                Integer afMode = tr.get(CaptureResult.CONTROL_AF_MODE);
                Integer afState = tr.get(CaptureResult.CONTROL_AF_STATE);
                Float focusDist = tr.get(CaptureResult.LENS_FOCUS_DISTANCE);
                Integer lensState = tr.get(CaptureResult.LENS_STATE);
                Integer postRawBoost = tr.get(CaptureResult.CONTROL_POST_RAW_SENSITIVITY_BOOST);
                if (!lscProbeDumped) {
                    try {
                        Integer lscMode = tr.get(CaptureResult.STATISTICS_LENS_SHADING_MAP_MODE);
                        android.hardware.camera2.params.LensShadingMap lsc =
                                tr.get(CaptureResult.STATISTICS_LENS_SHADING_CORRECTION_MAP);
                        if (lsc != null) {
                            int rows = lsc.getRowCount(), cols = lsc.getColumnCount();
                            File dir = getExternalFilesDir(null);
                            File out = new File(dir, "lsc_probe_result.json");
                            FileOutputStream fos = new FileOutputStream(out);
                            StringBuilder sb = new StringBuilder();
                            sb.append("{\"requested_mode\":1,\"result_mode\":").append(lscMode)
                                    .append(",\"rows\":").append(rows).append(",\"cols\":").append(cols)
                                    .append(",\"channels\":[\"R\",\"Ge\",\"Go\",\"B\"],\"order\":\"row-major\",\"gains\":[");
                            float mn = Float.MAX_VALUE, mx = -Float.MAX_VALUE;
                            boolean first = true;
                            for (int r = 0; r < rows; r++) for (int c = 0; c < cols; c++)
                                for (int ch = 0; ch < 4; ch++) {
                                    float v = lsc.getGainFactor(ch, c, r);
                                    if (Float.isNaN(v) || Float.isInfinite(v)) v = -1f;
                                    mn = Math.min(mn, v); mx = Math.max(mx, v);
                                    if (!first) sb.append(',');
                                    first = false;
                                    sb.append(v);
                                }
                            sb.append("],\"min\":").append(mn).append(",\"max\":").append(mx).append("}");
                            fos.write(sb.toString().getBytes("UTF-8")); fos.close();
                            lscProbeDumped = true;
                            ThymeLogger.i(TAG, "LSC_RESULT saved=" + out + " resultMode=" + lscMode
                                    + " rows=" + rows + " cols=" + cols + " min=" + mn + " max=" + mx);
                        } else if (!lscMissingLogged) {
                            lscMissingLogged = true;
                            ThymeLogger.i(TAG, "LSC_RESULT null resultMode=" + lscMode);
                        }
                    } catch (Throwable t) { ThymeLogger.w(TAG, "LSC_RESULT parse fail " + t); }
                }
                if (afState != null) lastAfState = afState;
                if (focusDist != null) lastFocusDistance = focusDist;
                onFocusBracketPreviewFrame(focusDist, g);
                if (afTriggerPending && afState != null) {
                    if (afState == CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN) afScanSeen = true;
                    long uptime = SystemClock.uptimeMillis();
                    // M3E tap AF: vendor HALs may skip reporting ACTIVE_SCAN and go straight to a
                    // trigger-owned locked state. Those locked states cannot be stale passive AF,
                    // so finish immediately instead of waiting for afScanSeen or the watchdog.
                    boolean explicitLock = afState == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED
                            || afState == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED;
                    boolean passiveFocusedAfterScan = afScanSeen
                            && afState == CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED;
                    if (explicitLock || passiveFocusedAfterScan) {
                        finishAfTrigger(explicitLock && !afScanSeen ? "locked_direct" : "locked", afState, focusDist);
                    } else if (uptime - afTriggerStartedAt > 1800L) {
                        finishAfTrigger("timeout", afState, focusDist);
                    }
                }
                if (aeMode != null && aeMode != CaptureRequest.CONTROL_AE_MODE_OFF
                        && iso != null && iso > 0 && exp != null && exp > 0) {
                    lastAutoIso = iso;
                    lastAutoExpNs = exp;
                }
                if (ct != null && awb != null && awb == CaptureRequest.CONTROL_AWB_MODE_AUTO
                        && ccMode != null && ccMode == CaptureRequest.COLOR_CORRECTION_MODE_FAST) {
                    if (wbAuto) {
                        lastCcm = ct;
                    } else if (manualCcmPriming) {
                        lastCcm = ct;
                        manualCcmPriming = false;
                        long dt = SystemClock.elapsedRealtime() - manualCcmPrimeStartedAt;
                        String ready = "WB_CCM_PRIME ready mode=" + wbMode + " kelvin=" + wbTempK + " tint=" + wbTint
                                + " frames=" + (manualCcmPrimeFrames + 1) + " elapsedMs=" + dt
                                + " awbMode=" + awb + " ccMode=" + ccMode + " ccm=" + ccmText(ct);
                        Log.i(TAG, ready);
                        ThymeLogger.event("WB_CCM_PRIME", "ready mode=" + wbMode + " frames=" + (manualCcmPrimeFrames + 1)
                                + " elapsedMs=" + dt + " ccm=" + ccmText(ct));
                        // Same worker that delivered this result: rebuild repeating request with fixed gains + vendor CCM.
                        pushPreviewRequest();
                    }
                }
                if (manualCcmPriming) {
                    manualCcmPrimeFrames++;
                    if (manualCcmPrimeFrames >= MANUAL_CCM_PRIME_MAX_FRAMES) {
                        long dt = SystemClock.elapsedRealtime() - manualCcmPrimeStartedAt;
                        manualCcmPriming = false;
                        String timeout = "WB_CCM_PRIME timeout mode=" + wbMode + " frames=" + manualCcmPrimeFrames
                                + " elapsedMs=" + dt + " fallback=static_ccm";
                        Log.w(TAG, timeout);
                        ThymeLogger.event("WB_CCM_PRIME", "timeout mode=" + wbMode + " frames=" + manualCcmPrimeFrames + " fallback=static");
                        pushPreviewRequest();
                    }
                }
                long now = SystemClock.elapsedRealtime();
                if (now - lastPrvLogAt >= 500L) {
                    lastPrvLogAt = now;
                    String gs = g == null ? "null" : String.format(Locale.US, "%.4f,%.4f,%.4f,%.4f",
                            g.getRed(), g.getGreenEven(), g.getGreenOdd(), g.getBlue());
                    float meanY = samplePreviewMeanY();
                    String prvLine = "aeMode=" + aeMode + " reqIso=" + previewReqIso + " reqExpNs=" + previewReqExpNs
                            + " iso=" + iso + " boost=" + postRawBoost + " exp=" + exp + " meanY=" + String.format(Locale.US, "%.2f", meanY) + " ev=" + evv
                            + " awbMode=" + awb + " ccMode=" + ccMode + " gains=" + gs
                            + " aeLock=" + lastResultAeLock + " awbLock=" + lastResultAwbLock
                            + " afMode=" + afMode + " afState=" + afState + " focusD=" + focusDist + " lens=" + lensState
                            + " lscMode=" + tr.get(CaptureResult.STATISTICS_LENS_SHADING_MAP_MODE)
                            + " reqFlash=" + request.get(CaptureRequest.FLASH_MODE) + " resultFlashMode=" + resultFlashMode + " resultFlashState=" + resultFlashState;
                    Log.i(TAG, "PRV " + prvLine); // logcat only; disk gets an in-memory ring, never per-frame writes
                    ThymeLogger.prv(prvLine);
                }
            } catch (Throwable t) {
                ThymeLogger.w(TAG, "PRV fail " + t);
            }
        }
    };

    /** Completes a tap-AF cycle on the camera worker: cancel the locked AF trigger and restore the
     *  continuous-picture repeating request, keeping the chosen focus region as its AF hint. */
    private void finishAfTrigger(String reason, Integer afState, Float focusDist) {
        if (!afTriggerPending) return;
        afTriggerPending = false;
        ThymeLogger.i(TAG, "FOCUS done reason=" + reason + " afState=" + afState + " focusD=" + focusDist
                + " sawScan=" + afScanSeen + " dt=" + (SystemClock.uptimeMillis() - afTriggerStartedAt) + "ms");
        CameraCaptureSession s = previewSession;
        CameraDevice d = device;
        TextureView pv = previewView;
        if (s != null && d != null && pv != null && pv.isAvailable()) {
            try {
                CaptureRequest.Builder cancel = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                cancel.addTarget(new Surface(pv.getSurfaceTexture()));
                cancel.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
                applyParams(cancel, true);
                if (activeAfRegion != null) cancel.set(CaptureRequest.CONTROL_AF_REGIONS, new MeteringRectangle[]{activeAfRegion});
                cancel.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_CANCEL);
                s.capture(cancel.build(), null, worker);
            } catch (Throwable t) {
                ThymeLogger.w(TAG, "FOCUS cancel fail " + t);
            }
        }
        pushPreviewRequest();
    }

    /** Throttled preview repeating-request pusher (35..45ms trailing edge; immediate flush on picker release/A). */
    private void applyPreviewEv() { schedulePreviewUpdate(false); }
    private void applyPreviewEvNow() { schedulePreviewUpdate(true); }

    private void schedulePreviewUpdate(boolean immediate) {
        if (previewSession == null || device == null || worker == null) return;
        long delay = -1;
        synchronized (PREVIEW_PUSH_LOCK) {
            long now = SystemClock.uptimeMillis();
            long since = now - lastPreviewPushAt;
            if (immediate || since >= PREVIEW_PUSH_INTERVAL_MS) {
                lastPreviewPushAt = now;
                previewPushPending = false;
            } else {
                if (previewPushPending) return;
                previewPushPending = true;
                delay = PREVIEW_PUSH_INTERVAL_MS - since;
            }
        }
        if (delay < 0) { pushPreviewRequest(); return; }
        worker.postDelayed(new Runnable() {
            public void run() {
                synchronized (PREVIEW_PUSH_LOCK) {
                    if (!previewPushPending) return;
                    previewPushPending = false;
                    lastPreviewPushAt = SystemClock.uptimeMillis();
                }
                pushPreviewRequest();
            }
        }, delay);
    }

    private void pushPreviewRequest() {
        CameraCaptureSession s = previewSession;
        CameraDevice d = device;
        if (s == null || d == null || previewView == null || !previewView.isAvailable()) return;
        try {
            CaptureRequest.Builder rb = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            rb.addTarget(new Surface(previewView.getSurfaceTexture()));
            rb.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            rb.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
            applyParams(rb, true);
            if (activeAfRegion != null) rb.set(CaptureRequest.CONTROL_AF_REGIONS, new MeteringRectangle[]{activeAfRegion});
            s.setRepeatingRequest(rb.build(), previewCallback, worker);
        } catch (Throwable t) {
            ThymeLogger.w(TAG, "PRV push fail " + t);
        }
    }

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.setClipChildren(false);
        root.setClipToPadding(false);

        previewView = new TextureView(this);
        previewView.setSurfaceTextureListener(this);
        previewView.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if ((right - left) != (oldRight - oldLeft) || (bottom - top) != (oldBottom - oldTop)) {
                    applyPreviewEffect("preview_size_changed");
                }
            }
        });
        root.addView(previewView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        overlay = new Overlay(this);
        root.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        status = new TextView(this);
        status.setText("");
        status.setTextColor(Color.WHITE);
        status.setTextSize(13);
        status.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        status.setLines(2);
        status.setAutoSizeTextTypeUniformWithConfiguration(8, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        status.setPadding(dp(4), dp(2), dp(4), dp(2));
        status.setShadowLayer(6, 0, 0, Color.BLACK);
        FrameLayout.LayoutParams statusLp = new FrameLayout.LayoutParams(dp(STATUS_WIDTH_DP), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.RIGHT);
        statusLp.topMargin = dp(STATUS_PORTRAIT_TOP_DP);
        statusLp.rightMargin = dp(STATUS_PORTRAIT_RIGHT_DP);
        root.addView(status, statusLp);

        evBar = new SeekBar(this);
        evBar.setMax(8);
        evBar.setProgress(4);
        evBar.setAlpha(0.75f);
        evBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                ev = p - 4;
                if (evText != null) evText.setText(String.valueOf(ev));
                saveCameraState();
                applyPreviewEv();
            }
            public void onStartTrackingTouch(SeekBar sb) {}
            public void onStopTrackingTouch(SeekBar sb) {}
        });
        FrameLayout.LayoutParams ep = new FrameLayout.LayoutParams(dp(320), dp(48));
        ep.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        ep.bottomMargin = dp(160);
        root.addView(evBar, ep);
        evBar.setVisibility(View.GONE);

        thumb = new ImageView(this);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setBackgroundColor(0xFF1A1A1A);
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(dp(THUMB_SIZE_DP), dp(THUMB_SIZE_DP));
        boolean landUi = getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        if (landUi) {
            tp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
            tp.rightMargin = dp(160);
        } else {
            tp.gravity = Gravity.BOTTOM | Gravity.RIGHT;
            tp.setMargins(0, 0, dp(SIDE_BUTTON_MARGIN_DP), dp(THUMB_BOTTOM_MARGIN_DP));
        }
        root.addView(thumb, tp);
        thumb.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openLatestThumbnail(); }
        });

        // v0.7: lower-left gear is replaced by the A/M master switch. Settings lives in the top ≡ drawer.
        masterBtn = new TextView(this);
        masterBtn.setGravity(Gravity.CENTER);
        masterBtn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 24f);
        masterBtn.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD));
        masterBtn.setIncludeFontPadding(false);
        masterBtn.setContentDescription("A/M 全自动与手动快照切换");
        FrameLayout.LayoutParams stp = new FrameLayout.LayoutParams(dp(THUMB_SIZE_DP), dp(THUMB_SIZE_DP));
        if (landUi) { stp.gravity = Gravity.END | Gravity.CENTER_VERTICAL; stp.rightMargin = dp(160); }
        else { stp.gravity = Gravity.BOTTOM | Gravity.LEFT; stp.setMargins(dp(SIDE_BUTTON_MARGIN_DP), 0, 0, dp(THUMB_BOTTOM_MARGIN_DP)); }
        root.addView(masterBtn, stp);
        masterBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { onMasterToggle(); } });

        shutter = new View(this) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c) {
                float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Math.min(cx, cy) - dp(6);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(4)); p.setColor(0xCCFFFFFF);
                c.drawCircle(cx, cy, r, p);
                p.setStyle(Paint.Style.FILL); p.setColor(0xFFFFFFFF);
                c.drawCircle(cx, cy, r - dp(8), p);
            }
        };
        shutter.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { onShutterClick(); }
        });
        boolean isLand = getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(dp(96), dp(96));
        if (isLand) {
            sp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
            sp.rightMargin = dp(48);
        } else {
            sp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            sp.bottomMargin = dp(38);
        }
        root.addView(shutter, sp);

        // ---- Professional-mode parameter strip (mirrors MIUI system camera Pro mode) ----
        boolean landP = false; // v0.7.3: locked portrait framebuffer, parameter bar is always the same horizontal 5-slot parent
        LinearLayout pbar = new LinearLayout(this); paramBar = pbar;
        pbar.setOrientation(LinearLayout.HORIZONTAL);
        pbar.setBackgroundColor(0x00000000); pbar.setPadding(0,0,0,0);
        FrameLayout.LayoutParams pbLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(72));
        pbLp.gravity = Gravity.BOTTOM; pbLp.leftMargin=0; pbLp.rightMargin=0; pbLp.bottomMargin=dp(210);
        root.addView(pbar, pbLp);
        paramBarLp = pbLp;
        wbText = paramCell(pbar, wbAuto ? "AUTO" : WB_PRESETS[wbIdx], "WB");
        fText = paramCell(pbar, "AUTO", "F");
        shutterText = paramCell(pbar, "AUTO", "S");
        isoText = paramCell(pbar, "AUTO", "ISO");
        evText = paramCell(pbar, formatCompValue(evCompIndex), "EV");
        View.OnClickListener isoClick = new View.OnClickListener() { public void onClick(View v) { showPicker(0); } };
        View.OnClickListener shClick = new View.OnClickListener() { public void onClick(View v) { showPicker(1); } };
        isoText.setOnClickListener(isoClick); ((View) isoText.getParent()).setOnClickListener(isoClick); ((View)isoText.getParent().getParent()).setOnClickListener(isoClick);
        shutterText.setOnClickListener(shClick); ((View) shutterText.getParent()).setOnClickListener(shClick); ((View)shutterText.getParent().getParent()).setOnClickListener(shClick);
        pbar.setClickable(true);
        pbar.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {} });
        View[] extraCells = {evText, wbText, fText};
        int[] extraKinds = {2, 3, 4};
        for (int ei = 0; ei < extraCells.length; ei++) {
            final int ek = extraKinds[ei];
            View.OnClickListener ecl = new View.OnClickListener() { public void onClick(View v) { showPicker(ek); } };
            extraCells[ei].setOnClickListener(ecl);
            ((View) extraCells[ei].getParent()).setOnClickListener(ecl);
            ((View) extraCells[ei].getParent().getParent()).setOnClickListener(ecl);
        }

        // Pro-mode style adjust wheel: [A] [----- tick scale -----] [title]
        pickerPanel = new LinearLayout(this);
        pickerPanel.setOrientation(LinearLayout.HORIZONTAL);
        pickerPanel.setBackgroundColor(0xCC000000);
        pickerPanel.setVisibility(View.GONE);
        FrameLayout.LayoutParams plp;
        if (landP) {
            plp = new FrameLayout.LayoutParams(dp(400), dp(64));
            plp.gravity = Gravity.BOTTOM | Gravity.LEFT; plp.leftMargin = dp(16); plp.bottomMargin = dp(6);
        } else {
            plp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64));
            plp.gravity = Gravity.BOTTOM; plp.bottomMargin = dp(140);
        }
        root.addView(pickerPanel, plp);
        autoBtn = new TextView(this);
        autoBtn.setText("A"); autoBtn.setTextColor(Color.BLACK);
        autoBtn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f); autoBtn.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable gd = new android.graphics.drawable.GradientDrawable();
        gd.setShape(android.graphics.drawable.GradientDrawable.OVAL); gd.setColor(0xFFFFFFFF);
        int aInset = dp(7); // 48dp touch target minus 7dp transparent inset each side => 34dp visible circle
        autoBtn.setBackground(new android.graphics.drawable.InsetDrawable(gd, aInset, aInset, aInset, aInset));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(48), dp(48));
        alp.topMargin = dp(12); // lower to visual midline of ticks + numeric labels, still inside 64dp row
        pickerPanel.addView(autoBtn, alp);
        pickerRuler = new RulerView(this);
        pickerPanel.addView(pickerRuler, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        pickerRuler.setOnChange(new RulerView.OnChange() { public void onChange(int v) { setPickerValue(v); } });
        pickerRuler.setOnRelease(new Runnable() { public void run() { logParameterChange(true); applyPreviewEvNow(); } });
        pickerRuler.setOnStart(new Runnable() { public void run() { onRulerTouchStart(); } });
        pickerRuler.setOnTick(new RulerView.OnTick() { public void onTick(int idx, boolean major) { hapticTick(major); } });
        pickerTitle = new TextView(this); pickerTitle.setTextColor(Color.WHITE); pickerTitle.setTextSize(18);
        pickerTitle.setGravity(Gravity.CENTER); pickerTitle.setPadding(dp(10), 0, dp(16), 0); pickerTitle.setVisibility(View.GONE);
        pickerPanel.addView(pickerTitle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        autoBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { setPickerAuto(); } });

        if (manualIso > 0) isoText.setText(String.valueOf(manualIso));
        if (manualShutterNs > 0) shutterText.setText(SHUTTER_PRESETS_TXT[Math.max(0, Math.min(SHUTTER_PRESETS_TXT.length - 1, shutterIdx))]);
        if (!fAuto) fText.setText(formatFocusDistance(fDiopter));
        rawBadge = new TextView(this);
        rawBadge.setText(rawModeLabel()); rawBadge.setTextColor(Color.WHITE); rawBadge.setTextSize(14);
        rawBadge.setPadding(dp(10), dp(4), dp(10), dp(4)); rawBadge.setBackground(null);
        rawBadge.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { cycleRawMode(); }
        });
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (landP) { rlp.gravity = Gravity.TOP | Gravity.LEFT; rlp.topMargin = dp(PORTRAIT_RAW_TOP_DP); rlp.leftMargin = dp(24); }
        else { rlp.gravity = Gravity.TOP | Gravity.RIGHT; rlp.topMargin = dp(PORTRAIT_RAW_TOP_DP); rlp.rightMargin = dp(PORTRAIT_RAW_RIGHT_DP); }
        root.addView(rawBadge, rlp);
        histView = new HistogramView(this);
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(dp(HIST_W_DP), dp(HIST_H_DP)); // 16:9
        if (landP) { hlp.gravity = Gravity.TOP | Gravity.LEFT; hlp.topMargin = dp(16); hlp.leftMargin = dp(24); }
        else { hlp.gravity = Gravity.TOP | Gravity.RIGHT; hlp.topMargin = dp(PORTRAIT_HIST_TOP_DP); hlp.rightMargin = dp(PORTRAIT_HIST_RIGHT_DP); }
        root.addView(histView, hlp);
        buildV071Ui(root);
        updateMasterButton();
        updateEvDisplay();
        startHistogram();

        setContentView(root);
    }

    // ===================== v0.9.14 batch 3: GPU preview Looks =====================

    private static float[] lookColorMatrix(String look) {
        return ThymeLooks.lookColorMatrix(look);
    }

    private void resetLookFpsWindow() {
        lookFpsWindowStartMs = 0L;
        lookSurfaceFrames = 0;
        lookFpsWindowPreviewStart = previewResultFrames;
        lookSurfaceFps = 0f;
    }

    /**
     * Applies the creative colour grade and, on API 33+, the film-grain RuntimeShader to the
     * TextureView render node only. Chain order: colour first (ColorMatrix / CUBE_AGSL / mono108
     * grayscale), then grain. API 29..32 keeps the existing colour path and silently leaves the
     * preview ungrained; JPEG baking remains available on every API. ImageReader, analysis
     * bitmaps, histograms, waveform, false-colour, ETTR and grey-card sampling are never touched.
     */
    private void applyPreviewEffect(String reason) {
        if (previewView == null) return;
        String requested = previewLook;
        String effective = requested;
        RenderEffect colorFx = null;
        String mode = "off";
        int strength = ThymeSettings.normalizeLookIntensity(lookIntensity);
        float mix = strength / 100f;
        boolean monoActive = ThymeLinearRaw.isMonoMode(rawComputeMode);
        String monoFilter = ThymeSettings.normalizeRawMonoFilter(rawMonoFilter);
        int sdk = android.os.Build.VERSION.SDK_INT;
        try {
            if (monoActive) {
                // mono108 owns the live preview. previewLook and its intensity/bake settings are
                // left untouched and resume automatically when RAW OFF/another compute mode is chosen.
                if (sdk >= 31) {
                    float[] monoMatrix = ThymeLooks.monoColorMatrix(monoFilter);
                    colorFx = RenderEffect.createColorFilterEffect(new ColorMatrixColorFilter(monoMatrix));
                    mode = "mono108_color_matrix_render_effect";
                    effective = "mono108:" + monoFilter;
                    lookLastError = "";
                } else {
                    effective = "mono108_unsupported";
                    mode = "unsupported_api_" + sdk;
                    lookLastError = "mono108 实时黑白预览需要 API 31+；DNG 合成不受影响";
                }
            } else {
                if (!ThymeSettings.LOOK_OFF.equals(requested)) {
                    if (sdk >= 31) {
                        if (ThymeSettings.LOOK_CUSTOM.equals(requested)) {
                            if (!ensureActiveCubeLoaded()) {
                                effective = ThymeSettings.LOOK_OFF;
                                mode = "fallback_none";
                                if (lookLastError.isEmpty()) lookLastError = "自定义 .cube 不可用，已回退 off";
                            } else {
                                cubeRuntimeShader.setFloatUniform("intensity", mix);
                                if (strength > 0) {
                                    colorFx = cubeRenderEffect;
                                    mode = "agsl_runtime_shader";
                                } else {
                                    mode = "identity_intensity_zero";
                                }
                            }
                        } else {
                            float[] m = lookColorMatrix(requested);
                            if (m != null) {
                                if (strength > 0) {
                                    float[] finalMatrix = ThymeLooks.interpolateMatrix(m, strength);
                                    colorFx = RenderEffect.createColorFilterEffect(new ColorMatrixColorFilter(finalMatrix));
                                    mode = "color_matrix_render_effect";
                                } else {
                                    mode = "identity_intensity_zero";
                                }
                            } else {
                                effective = ThymeSettings.LOOK_OFF;
                                mode = "fallback_none";
                            }
                        }
                    } else {
                        effective = ThymeSettings.LOOK_OFF;
                        mode = "unsupported_api_" + sdk;
                        lookLastError = "RenderEffect 需要 API 31+，当前版本安全降级为 off";
                    }
                }
                lookRenderMode = mode;
                if (colorFx != null || "identity_intensity_zero".equals(mode) || ThymeSettings.LOOK_OFF.equals(requested)) lookLastError = "";
            }
            if (monoActive) lookRenderMode = mode;
        } catch (Throwable t) {
            lookLastError = t.toString();
            lookRenderMode = "fallback_none";
            effective = monoActive ? "mono108_failed" : ThymeSettings.LOOK_OFF;
            colorFx = null;
        }
        RenderEffect fx = colorFx;
        String hStrength = ThymeSettings.normalizeHalationStrength(halationStrength);
        int hCode = ThymeSettings.halationStrengthCode(hStrength);
        boolean halationWanted = hCode > 0;
        String hMode = "off";
        boolean halationApplied = false;
        if (halationWanted) {
            if (monoActive) {
                hMode = "suppressed_mono108";
                halationLastError = "";
            } else if (sdk >= 33) {
                try {
                    int hw = previewView.getWidth(), hh = previewView.getHeight();
                    if (hw <= 0 || hh <= 0) { hw = 1080; hh = 2400; }
                    RenderEffect halationFx = ensureHalationRenderEffect(hCode, hw, hh);
                    fx = colorFx != null ? RenderEffect.createChainEffect(halationFx, colorFx) : halationFx;
                    halationApplied = true;
                    hMode = colorFx != null ? "agsl_chain_color_halation" : "agsl_halation_only";
                    halationLastError = "";
                } catch (Throwable ht) {
                    halationLastError = ht.toString();
                    hMode = "fallback_none";
                    fx = colorFx;
                }
            } else {
                hMode = "unsupported_api_" + sdk;
                halationLastError = "";
            }
        } else {
            halationLastError = "";
        }
        String gStrength = ThymeSettings.normalizeGrainStrength(grainStrength);
        String gSize = ThymeSettings.normalizeGrainSize(grainSize);
        boolean grainWanted = !ThymeSettings.GRAIN_OFF.equals(gStrength);
        String gMode = "off";
        if (grainWanted) {
            if (sdk >= 33) {
                try {
                    int gw = previewView.getWidth(), gh = previewView.getHeight();
                    if (gw <= 0 || gh <= 0) { gw = 1080; gh = 2400; }
                    RenderEffect grainFx = ensureGrainRenderEffect(gStrength, gSize, gw, gh);
                    if (monoActive && colorFx == null) {
                        fx = null;
                        gMode = "fallback_none";
                    } else {
                        fx = fx != null ? RenderEffect.createChainEffect(grainFx, fx) : grainFx;
                        if (halationApplied) gMode = colorFx != null ? "agsl_chain_color_halation_grain" : "agsl_chain_halation_grain";
                        else gMode = colorFx != null ? "agsl_chain_color_grain" : "agsl_grain_only";
                        grainLastError = "";
                    }
                } catch (Throwable gt) {
                    grainLastError = gt.toString();
                    gMode = "fallback_none";
                    fx = halationApplied ? fx : colorFx;
                }
            } else {
                gMode = "unsupported_api_" + sdk;
                grainLastError = "";
                fx = halationApplied ? fx : colorFx;
            }
        } else {
            grainLastError = "";
        }
        if (halationApplied && grainWanted && sdk >= 33 && gMode.startsWith("agsl_chain_")) {
            hMode = colorFx != null ? "agsl_chain_color_halation_grain" : "agsl_chain_halation_grain";
        }
        halationRenderMode = hMode;
        grainRenderMode = gMode;
        try { if (sdk >= 31) previewView.setRenderEffect(fx); } catch (Throwable ignored) {}
        resetLookFpsWindow();
        ThymeLogger.i(TAG, "LOOK_CONFIG requested=" + requested + " effective=" + effective + " renderMode=" + lookRenderMode
                + " cube=" + (cubeName == null || cubeName.isEmpty() ? "none" : cubeName) + " cubeSize=" + cubeSize
                + " intensity=" + strength + " activeLutId=" + (activeLutId == null || activeLutId.isEmpty() ? "none" : activeLutId)
                + " reason=" + reason + " monoActive=" + monoActive + " rawMonoFilter=" + monoFilter
                + " halationStrength=" + hStrength + " halationBakeJpeg=" + halationBakeJpeg + " halationRenderMode=" + halationRenderMode
                + " halationPath=" + (halationApplied ? (grainWanted ? "single_pass_dual_ring_agsl_then_grain" : "single_pass_dual_ring_agsl") : "none")
                + " grainStrength=" + gStrength + " grainSize=" + gSize + " grainRenderMode=" + grainRenderMode
                + " grainSeed=" + GRAIN_PREVIEW_SEED + " chainOrder=color_halation_grain previewLookPreserved=true gpuOnly=true bitmapPathUntouched=true"
                + (lookLastError.isEmpty() ? "" : " error=" + lookLastError)
                + (halationLastError.isEmpty() ? "" : " halationError=" + halationLastError)
                + (grainLastError.isEmpty() ? "" : " grainError=" + grainLastError));
    }

    private RenderEffect ensureGrainRenderEffect(String strength, String size, int w, int h) {
        if (grainRuntimeShader == null) {
            grainRuntimeShader = new RuntimeShader(GRAIN_AGSL);
            grainRenderEffect = RenderEffect.createRuntimeShaderEffect(grainRuntimeShader, "inputShader");
        }
        grainRuntimeShader.setFloatUniform("resolution", (float) w, (float) h);
        grainRuntimeShader.setFloatUniform("grainStrength", (float) ThymeSettings.grainStrengthCode(strength));
        grainRuntimeShader.setFloatUniform("grainSize", (float) ThymeSettings.grainSizeCode(size));
        grainRuntimeShader.setFloatUniform("grainSeed", (float) (GRAIN_PREVIEW_SEED & 0xFFFFFF) / 16777216.0f);
        return grainRenderEffect;
    }

    private RenderEffect ensureHalationRenderEffect(int strengthCode, int w, int h) {
        if (halationRuntimeShader == null) {
            halationRuntimeShader = new RuntimeShader(HALATION_AGSL);
            halationRenderEffect = RenderEffect.createRuntimeShaderEffect(halationRuntimeShader, "inputShader");
        }
        float shortSide = Math.max(1f, (float) Math.min(w, h));
        float sigma = (strengthCode == 1 ? 4.0f : 6.0f) * (shortSide / 1128f);
        sigma = Math.max(1.5f, Math.min(12.0f, sigma));
        halationRuntimeShader.setFloatUniform("resolution", (float) w, (float) h);
        halationRuntimeShader.setFloatUniform("halationStrength", (float) strengthCode);
        halationRuntimeShader.setFloatUniform("halationSigma", sigma);
        return halationRenderEffect;
    }

    protected synchronized boolean configurePreviewLook(String value, String reason) {
        String v = ThymeSettings.normalizePreviewLook(value);
        if (ThymeSettings.LOOK_CUSTOM.equals(v)) {
            if (!ensureActiveCubeLoaded()) {
                lookLastError = "未选择可用的 .cube；保留当前风格";
                ThymeLogger.i(TAG, "LOOK_CONFIG_REJECT requested=custom reason=" + reason + " current=" + previewLook + " error=" + lookLastError);
                return false;
            }
        }
        previewLook = v;
        prefs.edit().putString(ThymeSettings.PREF_PREVIEW_LOOK, v).apply();
        applyPreviewEffect(reason);
        return true;
    }

    protected synchronized boolean configureLookIntensity(int value, String reason) {
        int v = ThymeSettings.normalizeLookIntensity(value);
        lookIntensity = v;
        prefs.edit().putInt(ThymeSettings.PREF_LOOK_INTENSITY, v).apply();
        if (cubeRuntimeShader != null) {
            try { cubeRuntimeShader.setFloatUniform("intensity", v / 100f); } catch (Throwable ignored) {}
        }
        ThymeLogger.i(TAG, "LOOK_INTENSITY value=" + v + " look=" + previewLook + " reason=" + reason + " previewOnlyAffected=true");
        applyPreviewEffect(reason);
        return true;
    }

    protected void configureLookBakeJpeg(boolean on, String reason) {
        lookBakeJpeg = on;
        prefs.edit().putBoolean(ThymeSettings.PREF_LOOK_BAKE_JPEG, on).apply();
        ThymeLogger.i(TAG, "LOOK_BAKE_CONFIG enabled=" + on + " look=" + previewLook + " intensity=" + lookIntensity
                + " policy=direct_jpeg_only_dng_raw_untouched reason=" + reason);
    }

    protected synchronized boolean configureGrainStrength(String value, String reason) {
        String v = ThymeSettings.normalizeGrainStrength(value);
        grainStrength = v;
        prefs.edit().putString(ThymeSettings.PREF_GRAIN_STRENGTH, v).apply();
        ThymeLogger.i(TAG, "GRAIN_CONFIG strength=" + v + " size=" + grainSize + " bakeJpeg=" + grainBakeJpeg
                + " previewGpuOnly=true dngUntouched=true reason=" + reason);
        applyPreviewEffect(reason);
        return true;
    }

    protected synchronized boolean configureGrainSize(String value, String reason) {
        String v = ThymeSettings.normalizeGrainSize(value);
        grainSize = v;
        prefs.edit().putString(ThymeSettings.PREF_GRAIN_SIZE, v).apply();
        ThymeLogger.i(TAG, "GRAIN_CONFIG strength=" + grainStrength + " size=" + v + " bakeJpeg=" + grainBakeJpeg
                + " previewGpuOnly=true dngUntouched=true reason=" + reason);
        applyPreviewEffect(reason);
        return true;
    }

    protected void configureGrainBakeJpeg(boolean on, String reason) {
        grainBakeJpeg = on;
        prefs.edit().putBoolean(ThymeSettings.PREF_GRAIN_BAKE_JPEG, on).apply();
        ThymeLogger.i(TAG, "GRAIN_BAKE_CONFIG enabled=" + on + " strength=" + grainStrength + " size=" + grainSize
                + " policy=jpeg_only_dng_jpeg_mono108_paired_jpeg_only dngUntouched=true reason=" + reason);
    }

    protected synchronized boolean configureHalationStrength(String value, String reason) {
        String v = ThymeSettings.normalizeHalationStrength(value);
        halationStrength = v;
        prefs.edit().putString(ThymeSettings.PREF_HALATION_STRENGTH, v).apply();
        ThymeLogger.i(TAG, "HALATION_CONFIG strength=" + v + " bakeJpeg=" + halationBakeJpeg
                + " previewGpuOnly=true order=color_halation_grain dngUntouched=true reason=" + reason);
        applyPreviewEffect(reason);
        return true;
    }

    protected void configureHalationBakeJpeg(boolean on, String reason) {
        halationBakeJpeg = on;
        prefs.edit().putBoolean(ThymeSettings.PREF_HALATION_BAKE_JPEG, on).apply();
        ThymeLogger.i(TAG, "HALATION_BAKE_CONFIG enabled=" + on + " strength=" + halationStrength
                + " policy=jpeg_only_dng_jpeg_paired_jpeg_only independentOfLookAndGrain=true dngUntouched=true reason=" + reason);
    }

    private final Object filterStripLock = new Object();

    /** Enables the Batch B consumer. Off is the default and costs no extra sampling, polling or allocation. */
    protected void setFilterStripActive(boolean active, String reason) {
        synchronized (filterStripLock) {
            if (filterStripActive == active) return;
            filterStripActive = active;
            lastFilterStripSampleAt = 0L;
            if (active) {
                try {
                    if (filterStripA == null) filterStripA = Bitmap.createBitmap(ThymeFilterStrip.THUMB_SIZE, ThymeFilterStrip.THUMB_SIZE, Bitmap.Config.ARGB_8888);
                    if (filterStripB == null) filterStripB = Bitmap.createBitmap(ThymeFilterStrip.THUMB_SIZE, ThymeFilterStrip.THUMB_SIZE, Bitmap.Config.ARGB_8888);
                    if (filterStripPixelsA == null) filterStripPixelsA = new int[ThymeFilterStrip.THUMB_SIZE * ThymeFilterStrip.THUMB_SIZE];
                    if (filterStripPixelsB == null) filterStripPixelsB = new int[ThymeFilterStrip.THUMB_SIZE * ThymeFilterStrip.THUMB_SIZE];
                } catch (Throwable t) {
                    filterStripActive = false;
                    ThymeLogger.w(TAG, "FILTER_STRIP alloc_fail reason=" + t);
                }
            } else {
                filterStripFront = null;
            }
            ThymeLogger.event(TAG, "FILTER_STRIP active=" + filterStripActive + " reason=" + reason
                    + " cadenceMs=" + FILTER_STRIP_INTERVAL_MS + " targetFps=" + String.format(Locale.US, "%.2f", 1000f / FILTER_STRIP_INTERVAL_MS)
                    + " seq=" + filterStripSeq + " builds=" + filterStripBuilds + " bitmapPathUntouched=true extraReadbacks=0");
        }
    }

    /** Called only from the existing sampler tick, reusing the pixels from its single readPreviewBitmapOnMain() readback. */
    private void publishFilterStripFrame(int[] sourcePixels) {
        synchronized (filterStripLock) {
            if (!filterStripActive || filterStripA == null || filterStripB == null) return;
            long t0 = System.nanoTime();
            Bitmap back = filterStripFront == filterStripA ? filterStripB : filterStripA;
            int[] dst = back == filterStripA ? filterStripPixelsA : filterStripPixelsB;
            ThymeFilterStrip.downsampleCenterSquare(sourcePixels, PREVIEW_AN_SW, PREVIEW_AN_SH, dst);
            back.setPixels(dst, 0, ThymeFilterStrip.THUMB_SIZE, 0, 0, ThymeFilterStrip.THUMB_SIZE, ThymeFilterStrip.THUMB_SIZE);
            filterStripFront = back;
            filterStripWidth = ThymeFilterStrip.THUMB_SIZE; filterStripHeight = ThymeFilterStrip.THUMB_SIZE;
            filterStripSeq++; filterStripBuilds++;
            filterStripLastBuildAt = SystemClock.uptimeMillis();
            filterStripLastMs = (System.nanoTime() - t0) / 1000000L;
        }
    }

    /** Latest ungraded 144x144 centre-cropped snapshot; null while inactive or before the first sampled frame. */
    protected Bitmap filterStripBaseBitmap() { return filterStripFront; }

    protected String filterStripSnapshotJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("active", filterStripActive); o.put("seq", filterStripSeq); o.put("builds", filterStripBuilds);
            o.put("width", filterStripWidth); o.put("height", filterStripHeight);
            o.put("cadenceMs", FILTER_STRIP_INTERVAL_MS); o.put("targetFps", 1000.0 / FILTER_STRIP_INTERVAL_MS);
            o.put("lastBuildAt", filterStripLastBuildAt); o.put("lastMs", filterStripLastMs);
            o.put("bitmapPathUntouched", true); o.put("samplingSource", "shared_single_readback");
            o.put("extraReadbacks", 0); o.put("extraPolling", 0);
            return o.toString();
        } catch (Throwable t) { return "{\"active\":false}"; }
    }

    /**
     * Copies the current ungraded 144x144 base while holding the publish lock. Rendering then runs
     * off-lock from this immutable int[] snapshot, so the two-bitmap sampler can keep swapping
     * filterStripFront without ever mutating pixels underneath a preview worker.
     */
    private int[] snapshotFilterStripPixels() {
        synchronized (filterStripLock) {
            if (!filterStripActive || filterStripFront == null || filterStripFront.isRecycled()) return null;
            try { return ThymeFilterStrip.snapshotPixels(filterStripFront); }
            catch (Throwable t) {
                ThymeLogger.w(TAG, "FILTER_STRIP_PREVIEW_SNAPSHOT_FAIL " + t);
                return null;
            }
        }
    }

    /**
     * Batch B reusable preview helper: renders a built-in ColorMatrix or the current .cube from
     * the single ungraded strip thumbnail. Inactive/collapsed returns null before any work.
     */
    protected Bitmap renderFilterStripPreview(String look, int intensity) {
        if (!filterStripActive) return null;
        int[] base = snapshotFilterStripPixels();
        if (base == null) return null;
        ThymeCube cube = null;
        if (ThymeSettings.LOOK_CUSTOM.equals(look)) {
            ThymeLutLibrary lib = lutLibrary;
            String id = activeLutId;
            if (lib != null && id != null && !id.isEmpty()) {
                try { cube = lib.readCubeCached(id); }
                catch (Throwable t) { return null; }
            }
        }
        try {
            return ThymeFilterStrip.renderPreviewPixels(base, ThymeFilterStrip.THUMB_SIZE, ThymeFilterStrip.THUMB_SIZE,
                    look, intensity, cube);
        } catch (Throwable t) {
            ThymeLogger.w(TAG, "FILTER_STRIP_PREVIEW_FAIL look=" + look + " reason=" + t);
            return null;
        }
    }

    /**
     * Batch B multi-.cube live preview: parsed cube tables come from ThymeLutLibrary's bounded LRU,
     * never from repeated disk reads, and all LUTs reuse the same ungraded 144x144 base pixels.
     * Pure CPU render; does not select a LUT, touch the GPU shader, camera or TextureView.
     */
    protected Bitmap renderLutStripPreview(String lutId, int intensity) {
        if (!filterStripActive || lutId == null || lutId.isEmpty()) return null;
        ThymeLutLibrary lib = lutLibrary;
        if (lib == null) return null;
        final ThymeCube cube;
        try { cube = lib.readCubeCached(lutId); }
        catch (Throwable t) { return null; }
        int[] base = snapshotFilterStripPixels();
        if (base == null) return null;
        try {
            return ThymeFilterStrip.renderPreviewPixels(base, ThymeFilterStrip.THUMB_SIZE, ThymeFilterStrip.THUMB_SIZE,
                    ThymeSettings.LOOK_CUSTOM, intensity, cube);
        } catch (Throwable t) {
            ThymeLogger.w(TAG, "FILTER_STRIP_LUT_PREVIEW_FAIL id=" + lutId + " reason=" + t);
            return null;
        }
    }

    protected void configureDngLookMetadata(boolean on, String reason) {
        dngLookMetadataEnabled = on;
        prefs.edit().putBoolean(ThymeSettings.PREF_DNG_LOOK_METADATA_ENABLED, on).apply();
        ThymeLogger.i(TAG, "LOOK_META_CONFIG enabled=" + on + " previewLook=" + previewLook + " reason=" + reason
                + " rawPixelsUntouched=true targetIFD0=true");
    }

    protected void configureAutoQuickReview(boolean on, String reason) {
        autoQuickReview = on;
        prefs.edit().putBoolean(ThymeSettings.PREF_AUTO_QUICK_REVIEW, on).apply();
        ThymeLogger.i(TAG, "QUICK_REVIEW_CONFIG auto=" + on + " reason=" + reason);
    }
    protected boolean isAutoQuickReviewEnabled() { return autoQuickReview; }
    protected void quickToast(String message) { toast(message); }
    protected void quickSuspendAssist() { suspendAssistUi(); }
    protected void quickWakeAssist() { wakeAssistUi(); }
    protected void quickRefreshThumbnail() { refreshLatestThumbnail(); }

    private static final class CubeBundle {
        Bitmap bitmap; RuntimeShader shader; RenderEffect effect;
    }

    private static CubeBundle createCubeBundle(ThymeCube d, int intensity) {
        int n = d.size;
        Bitmap bm = Bitmap.createBitmap(n * n, n, Bitmap.Config.ARGB_8888);
        int[] px = new int[n * n * n];
        for (int b = 0; b < n; b++) for (int g = 0; g < n; g++) for (int r = 0; r < n; r++) {
            int line = (b * n + g) * n + r;
            int R = Math.max(0, Math.min(255, Math.round(d.values[line * 3] * 255f)));
            int G = Math.max(0, Math.min(255, Math.round(d.values[line * 3 + 1] * 255f)));
            int B = Math.max(0, Math.min(255, Math.round(d.values[line * 3 + 2] * 255f)));
            px[g * (n * n) + b * n + r] = (255 << 24) | (R << 16) | (G << 8) | B;
        }
        bm.setPixels(px, 0, n * n, 0, 0, n * n, n);
        try {
            RuntimeShader sh = new RuntimeShader(CUBE_AGSL);
            sh.setInputBuffer("lutTexture", new BitmapShader(bm, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            sh.setFloatUniform("lutSize", (float) n);
            sh.setFloatUniform("intensity", ThymeSettings.normalizeLookIntensity(intensity) / 100f);
            sh.setFloatUniform("domainMin", d.domainMin[0], d.domainMin[1], d.domainMin[2]);
            sh.setFloatUniform("domainMax", d.domainMax[0], d.domainMax[1], d.domainMax[2]);
            CubeBundle cb = new CubeBundle();
            cb.bitmap = bm; cb.shader = sh;
            cb.effect = RenderEffect.createRuntimeShaderEffect(sh, "inputShader");
            return cb;
        } catch (Throwable t) {
            try { bm.recycle(); } catch (Throwable ignored) {}
            throw new IllegalArgumentException("AGSL/RuntimeShader 创建失败: " + t);
        }
    }

    /** Restores look persistence and migrates the legacy single cube before the first effect is applied. */
    private void initializeLookLibrary() {
        lutLibrary = new ThymeLutLibrary(this);
        boolean ok = lutLibrary.initialize();
        lookIntensity = ThymeSettings.getLookIntensity(prefs);
        lookBakeJpeg = ThymeSettings.getLookBakeJpeg(prefs);
        grainStrength = ThymeSettings.getGrainStrength(prefs);
        grainSize = ThymeSettings.getGrainSize(prefs);
        grainBakeJpeg = ThymeSettings.getGrainBakeJpeg(prefs);
        halationStrength = ThymeSettings.getHalationStrength(prefs);
        halationBakeJpeg = ThymeSettings.getHalationBakeJpeg(prefs);
        boolean hadStoredActiveId = prefs.contains(ThymeSettings.PREF_ACTIVE_LUT_ID);
        String storedId = prefs.getString(ThymeSettings.PREF_ACTIVE_LUT_ID, "");
        activeLutId = storedId == null ? "" : storedId.trim();
        String migrated = lutLibrary.legacyMigratedId();
        // Only an actual legacy custom-look install gets the migrated cube selected implicitly.
        // An explicit deletion clears active_lut_id and removes the key, so it must stay cleared.
        if (activeLutId.isEmpty() && !hadStoredActiveId && ThymeSettings.LOOK_CUSTOM.equals(previewLook)
                && migrated != null && !migrated.isEmpty()) activeLutId = migrated;
        if (activeLutId.isEmpty() && !hadStoredActiveId && ThymeSettings.LOOK_CUSTOM.equals(previewLook) && lutLibrary.loadError().isEmpty()) {
            List<ThymeLutLibrary.Entry> all = lutLibrary.list();
            if (all.size() == 1) activeLutId = all.get(0).id;
        }
        if (!activeLutId.isEmpty() && !lutLibrary.exists(activeLutId)) activeLutId = "";
        if (ThymeSettings.LOOK_CUSTOM.equals(previewLook)) {
            if (activeLutId.isEmpty()) {
                previewLook = ThymeSettings.LOOK_OFF;
                lookLastError = "持久化的自定义 LUT 缺失，已回退 off";
                prefs.edit().putString(ThymeSettings.PREF_PREVIEW_LOOK, ThymeSettings.LOOK_OFF).remove(ThymeSettings.PREF_ACTIVE_LUT_ID).apply();
            } else {
                prefs.edit().putString(ThymeSettings.PREF_ACTIVE_LUT_ID, activeLutId).apply();
                if (!ensureActiveCubeLoaded()) {
                    previewLook = ThymeSettings.LOOK_OFF;
                    prefs.edit().putString(ThymeSettings.PREF_PREVIEW_LOOK, ThymeSettings.LOOK_OFF).remove(ThymeSettings.PREF_ACTIVE_LUT_ID).apply();
                }
            }
        } else if (!activeLutId.isEmpty()) {
            prefs.edit().putString(ThymeSettings.PREF_ACTIVE_LUT_ID, activeLutId).apply();
        } else if (prefs.contains(ThymeSettings.PREF_ACTIVE_LUT_ID)) {
            prefs.edit().remove(ThymeSettings.PREF_ACTIVE_LUT_ID).apply();
        }
        ThymeLogger.event("LOOK_LUT_INIT", "ok=" + ok + " count=" + (lutLibrary.loadError().isEmpty() ? lutLibrary.size() : -1)
                + " legacyMigrated=" + lutLibrary.legacyMigrated() + " legacyMigratedId=" + (migrated == null || migrated.isEmpty() ? "none" : migrated)
                + " activeLutId=" + (activeLutId.isEmpty() ? "none" : activeLutId) + " previewLook=" + previewLook
                + " intensity=" + lookIntensity + " bakeJpeg=" + lookBakeJpeg + " error=" + (lutLibrary.loadError().isEmpty() ? "none" : lutLibrary.loadError())
                + " grainStrength=" + grainStrength + " grainSize=" + grainSize + " grainBakeJpeg=" + grainBakeJpeg
                + " halationStrength=" + halationStrength + " halationBakeJpeg=" + halationBakeJpeg);
    }

    /** Loads the selected library item once; changing only intensity reuses this bundle and updates its uniform. */
    protected synchronized boolean ensureActiveCubeLoaded() {
        if (activeLutId == null || activeLutId.isEmpty()) {
            lookLastError = "未选择 .cube LUT";
            return false;
        }
        if (cubeRenderEffect != null && cubeRuntimeShader != null && cubeLutBitmap != null
                && activeCubeData != null && activeLutId.equals(loadedCubeId)) {
            cubeRuntimeShader.setFloatUniform("intensity", ThymeSettings.normalizeLookIntensity(lookIntensity) / 100f);
            return true;
        }
        if (lutLibrary == null) return false;
        try {
            ThymeLutLibrary.Entry e = lutLibrary.get(activeLutId);
            if (e == null) throw new IllegalArgumentException("active_lut_id 不在 LUT 库中");
            ThymeCube d = lutLibrary.readCubeCached(activeLutId);
            CubeBundle nb = createCubeBundle(d, lookIntensity);
            Bitmap oldBmp = cubeLutBitmap;
            cubeLutBitmap = nb.bitmap; cubeRuntimeShader = nb.shader; cubeRenderEffect = nb.effect;
            cubeSize = d.size; cubeName = e.displayName; activeCubeData = d; loadedCubeId = activeLutId;
            prefs.edit().putString(ThymeSettings.PREF_CUBE_NAME, cubeName).putInt(ThymeSettings.PREF_CUBE_SIZE, cubeSize).apply();
            if (oldBmp != null && oldBmp != nb.bitmap) try { oldBmp.recycle(); } catch (Throwable ignored) {}
            lookLastError = "";
            return true;
        } catch (Throwable t) {
            lookLastError = "加载 .cube 失败: " + t.getMessage();
            ThymeLogger.w(TAG, "LOOK_LUT_LOAD_FAIL id=" + activeLutId + " reason=" + t);
            return false;
        }
    }

    /** Backward-compatible private entry used by older call sites: now always resolves the active library item. */
    private synchronized boolean loadCubeFromPrivate() { return ensureActiveCubeLoaded(); }

    private static byte[] readBoundedUri(Context ctx, Uri uri, int maxBytes) throws java.io.IOException {
        InputStream in = ctx.getContentResolver().openInputStream(uri);
        if (in == null) throw new java.io.IOException("无法打开 LUT 文档");
        ByteArrayOutputStream bos = new ByteArrayOutputStream(16384);
        byte[] buf = new byte[8192];
        int total = 0, n;
        try {
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > maxBytes) throw new IllegalArgumentException(".cube 超过 4 MB 上限");
                bos.write(buf, 0, n);
            }
        } finally { try { in.close(); } catch (Throwable ignored) {} }
        return bos.toByteArray();
    }

    private String lutResult(boolean ok, String op, String message, ThymeLutLibrary.Entry e) {
        try {
            JSONObject r = new JSONObject();
            r.put("ok", ok); r.put("op", op); r.put("message", message == null ? "" : message);
            r.put("activeLutId", activeLutId == null ? "" : activeLutId);
            r.put("count", lutLibrary != null && lutLibrary.loadError().isEmpty() ? lutLibrary.size() : 0);
            if (e != null) r.put("lut", e.toPublicJson(e.id.equals(activeLutId)));
            ThymeLogger.event("LOOK_LUT_OP", "op=" + op + " ok=" + ok + " id=" + (e == null ? "none" : e.id)
                    + " activeLutId=" + (activeLutId == null || activeLutId.isEmpty() ? "none" : activeLutId)
                    + " message=" + message);
            return r.toString();
        } catch (Throwable t) { return "{\"ok\":false,\"message\":\"json_error\"}"; }
    }

    private String lutFail(String op, String message) { return lutResult(false, op, message, null); }

    /** SAF providers expose an opaque document id as lastPathSegment; ask for the real display name. */
    private String lutDisplayNameFromUri(Uri uri) {
        android.database.Cursor c = null;
        try {
            c = getContentResolver().query(uri, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null && !n.trim().isEmpty()) return n.trim();
            }
        } catch (Throwable ignored) {}
        finally { if (c != null) try { c.close(); } catch (Throwable ignored) {} }
        String n = uri.getLastPathSegment();
        if (n == null || n.trim().isEmpty()) return "custom.cube";
        try { n = Uri.decode(n); } catch (Throwable ignored) {}
        int slash = Math.max(n.lastIndexOf('/'), n.lastIndexOf('\\'));
        if (slash >= 0) n = n.substring(slash + 1);
        int colon = n.lastIndexOf(':');
        if (colon >= 0 && colon + 1 < n.length()) n = n.substring(colon + 1);
        return n.trim().isEmpty() ? "custom.cube" : n.trim();
    }

    /** Strict bounded import from any content/file URI; invalid data never changes the active look or library. */
    protected synchronized String importLutFromUri(Uri uri, String optionalName) {
        if (uri == null) return lutFail("import", "缺少 LUT URI");
        try {
            byte[] bytes = readBoundedUri(this, uri, ThymeCube.MAX_BYTES);
            String name = optionalName;
            if (name == null || name.trim().isEmpty()) {
                name = lutDisplayNameFromUri(uri);
            }
            return importCubeFromBytes(bytes, name);
        } catch (Throwable t) {
            lookLastError = String.valueOf(t.getMessage());
            ThymeLogger.event("LOOK_CUBE_IMPORT", "ok=false uriImport=true reason=" + t.getMessage() + " preservedLook=" + previewLook);
            return lutFail("import", "导入被拒绝：" + t.getMessage() + " · 当前风格保持不变");
        }
    }

    protected String importLutFromUriString(String uri, String optionalName) {
        try { return importLutFromUri(Uri.parse(uri), optionalName); }
        catch (Throwable t) { return lutFail("import", "导入被拒绝：" + t.getMessage()); }
    }

    /** Strict bounded import from bytes; success adds a library entry, selects it and activates custom preview. */
    protected synchronized String importCubeFromBytes(byte[] bytes, String displayName) {
        String requested = displayName == null || displayName.trim().isEmpty() ? "custom.cube" : displayName.trim();
        String oldLook = previewLook, oldActive = activeLutId;
        try {
            ThymeLutLibrary.Entry e = lutLibrary.importBytes(bytes, requested);
            activeLutId = e.id;
            if (!ensureActiveCubeLoaded()) {
                activeLutId = oldActive;
                try { lutLibrary.delete(e.id); } catch (Throwable ignored) {}
                throw new IllegalStateException(lookLastError.isEmpty() ? "LUT 激活失败" : lookLastError);
            }
            previewLook = ThymeSettings.LOOK_CUSTOM;
            prefs.edit().putString(ThymeSettings.PREF_PREVIEW_LOOK, ThymeSettings.LOOK_CUSTOM)
                    .putString(ThymeSettings.PREF_ACTIVE_LUT_ID, activeLutId)
                    .putString(ThymeSettings.PREF_CUBE_NAME, e.displayName).putInt(ThymeSettings.PREF_CUBE_SIZE, e.size).apply();
            applyPreviewEffect("cube_import");
            if (!"agsl_runtime_shader".equals(lookRenderMode) && !"identity_intensity_zero".equals(lookRenderMode)) {
                throw new IllegalStateException("AGSL 未激活: " + lookRenderMode + " " + lookLastError);
            }
            JSONObject r = new JSONObject(lutResult(true, "import", "已导入 " + e.displayName + " · " + e.size + "³ · AGSL 预览生效", e));
            r.put("id", e.id); r.put("name", e.displayName); r.put("size", e.size); r.put("triples", e.size * e.size * e.size);
            r.put("bytes", e.bytes); r.put("tableBytes", e.bytes); r.put("packedBitmap", (e.size * e.size) + "x" + e.size);
            r.put("renderMode", lookRenderMode); r.put("quantization", "RGBA8888 8-bit texel preview"); r.put("previewLook", previewLook);
            r.put("lut", e.toPublicJson(true));
            ThymeLogger.i(TAG, "LOOK_CUBE_IMPORT ok=true id=" + e.id + " name=" + e.displayName + " size=" + e.size + " triples=" + (e.size * e.size * e.size)
                    + " bytes=" + e.bytes + " renderMode=" + lookRenderMode + " packed=" + (e.size * e.size) + "x" + e.size + " libraryCount=" + lutLibrary.size());
            return r.toString();
        } catch (Throwable t) {
            lookLastError = String.valueOf(t.getMessage());
            ThymeLogger.event("LOOK_CUBE_IMPORT", "ok=false name=" + requested + " reason=" + t.getMessage() + " preservedLook=" + previewLook);
            if (!oldActive.equals(activeLutId)) activeLutId = oldActive;
            try {
                JSONObject r = new JSONObject();
                r.put("ok", false); r.put("name", requested); r.put("message", "导入被拒绝：" + t.getMessage() + " · 当前风格保持不变");
                r.put("preservedLook", previewLook); r.put("renderMode", lookRenderMode); r.put("activeLutId", activeLutId);
                return r.toString();
            } catch (Throwable ignored) { return "{\"ok\":false}"; }
        }
    }

    protected String listLutsInternal() {
        try { return lutLibrary.listJson(activeLutId).toString(); }
        catch (Throwable t) { return lutFail("list", t.getMessage()); }
    }

    protected synchronized String renameLutInternal(String id, String name) {
        try {
            ThymeLutLibrary.Entry e = lutLibrary.rename(id, name);
            if (e.id.equals(activeLutId)) { cubeName = e.displayName; prefs.edit().putString(ThymeSettings.PREF_CUBE_NAME, cubeName).apply(); }
            return lutResult(true, "rename", "已重命名为 " + e.displayName, e);
        } catch (Throwable t) { return lutFail("rename", t.getMessage()); }
    }

    protected synchronized String toggleFavoriteLutInternal(String id) {
        try {
            ThymeLutLibrary.Entry e = lutLibrary.toggleFavorite(id);
            return lutResult(true, "favorite", e.displayName + (e.favorite ? " 已收藏" : " 已取消收藏"), e);
        } catch (Throwable t) { return lutFail("favorite", t.getMessage()); }
    }

    protected synchronized String moveLutOrderInternal(String id, int newIndex) {
        try {
            ThymeLutLibrary.Entry e = lutLibrary.move(id, newIndex);
            return lutResult(true, "move", e.displayName + " 已移至 #" + (e.order + 1), e);
        } catch (Throwable t) { return lutFail("move", t.getMessage()); }
    }

    protected synchronized String reorderLutsInternal(String orderedIdsJson) {
        try {
            List<String> ids = new ArrayList<>();
            String raw = orderedIdsJson == null ? "" : orderedIdsJson.trim();
            if (raw.startsWith("[")) {
                JSONArray a = new JSONArray(raw);
                for (int i = 0; i < a.length(); i++) ids.add(a.getString(i));
            } else if (!raw.isEmpty()) {
                for (String s : raw.split(",")) ids.add(s.trim());
            }
            lutLibrary.reorder(ids);
            JSONObject r = new JSONObject(lutResult(true, "reorder", "已更新 LUT 顺序", null));
            JSONArray arr = new JSONArray();
            for (ThymeLutLibrary.Entry e : lutLibrary.list()) arr.put(e.toPublicJson(e.id.equals(activeLutId)));
            r.put("luts", arr);
            return r.toString();
        } catch (Throwable t) { return lutFail("reorder", t.getMessage()); }
    }

    protected synchronized String selectLutInternal(String id) {
        String previous = activeLutId;
        try {
            ThymeLutLibrary.Entry e = lutLibrary.get(id);
            if (e == null) throw new IllegalArgumentException("LUT 不存在: " + id);
            activeLutId = id;
            if (!ensureActiveCubeLoaded()) { activeLutId = previous; throw new IllegalStateException(lookLastError); }
            previewLook = ThymeSettings.LOOK_CUSTOM;
            prefs.edit().putString(ThymeSettings.PREF_PREVIEW_LOOK, ThymeSettings.LOOK_CUSTOM)
                    .putString(ThymeSettings.PREF_ACTIVE_LUT_ID, id).apply();
            applyPreviewEffect("lut_select");
            return lutResult(true, "select", "已选择 " + e.displayName, e);
        } catch (Throwable t) { activeLutId = previous; return lutFail("select", t.getMessage()); }
    }

    protected synchronized String deleteLutInternal(String id) {
        try {
            boolean wasActive = id != null && id.equals(activeLutId);
            ThymeLutLibrary.Entry e = lutLibrary.delete(id);
            if (wasActive) {
                Bitmap old = cubeLutBitmap;
                activeLutId = ""; loadedCubeId = ""; activeCubeData = null; cubeName = ""; cubeSize = 0;
                cubeLutBitmap = null; cubeRuntimeShader = null; cubeRenderEffect = null;
                previewLook = ThymeSettings.LOOK_OFF;
                prefs.edit().putString(ThymeSettings.PREF_PREVIEW_LOOK, ThymeSettings.LOOK_OFF)
                        .remove(ThymeSettings.PREF_ACTIVE_LUT_ID).remove(ThymeSettings.PREF_CUBE_NAME).remove(ThymeSettings.PREF_CUBE_SIZE).apply();
                applyPreviewEffect("lut_delete_active");
                if (old != null) try { old.recycle(); } catch (Throwable ignored) {}
                JSONObject r = new JSONObject(lutResult(true, "delete", "已删除当前 LUT，已回退原图并清空 active_lut_id", e));
                r.put("fallbackLook", ThymeSettings.LOOK_OFF); r.put("activeCleared", true);
                return r.toString();
            }
            return lutResult(true, "delete", "已删除 " + e.displayName, e);
        } catch (Throwable t) { return lutFail("delete", t.getMessage()); }
    }
    protected JSONObject lookProbeJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("seq", lookProbeSeq); o.put("requestedLook", previewLook); o.put("renderMode", lookRenderMode);
            o.put("surfaceFps", (double) lookSurfaceFps); o.put("cubeName", cubeName); o.put("cubeSize", cubeSize);
            o.put("intensity", ThymeSettings.normalizeLookIntensity(lookIntensity));
            o.put("activeLutId", activeLutId == null ? "" : activeLutId);
            o.put("bitmapPathUntouched", true); o.put("analysisPathUngraded", true);
            o.put("grainStrength", ThymeSettings.normalizeGrainStrength(grainStrength));
            o.put("grainSize", ThymeSettings.normalizeGrainSize(grainSize));
            o.put("grainBakeJpeg", grainBakeJpeg);
            o.put("grainRenderMode", grainRenderMode);
            o.put("grainError", grainLastError);
            o.put("grainPreviewSeed", GRAIN_PREVIEW_SEED);
            o.put("halationStrength", ThymeSettings.normalizeHalationStrength(halationStrength));
            o.put("halationBakeJpeg", halationBakeJpeg);
            o.put("halationRenderMode", halationRenderMode);
            o.put("halationError", halationLastError);
            o.put("meanR", (double) lookProbeMeanR); o.put("meanG", (double) lookProbeMeanG); o.put("meanB", (double) lookProbeMeanB); o.put("meanLuma", (double) lookProbeMeanLuma);
            JSONArray r = new JSONArray(), g = new JSONArray(), b = new JSONArray();
            synchronized (lookProbeHistR) { for (int i = 0; i < 64; i++) { r.put(lookProbeHistR[i]); g.put(lookProbeHistG[i]); b.put(lookProbeHistB[i]); } }
            o.put("histRgb", new JSONArray().put(r).put(g).put(b));
            o.put("error", lookLastError);
        } catch (Throwable ignored) {}
        return o;
    }

    // ===================== v0.9.14 batch 3: session records =====================

    protected CaptureRecord latestCaptureRecord() {
        synchronized (captureRecordsLock) { return captureRecords.peekFirst(); }
    }
    protected int captureRecordCount() { synchronized (captureRecordsLock) { return captureRecords.size(); } }
    protected void removeCaptureRecord(CaptureRecord rec) {
        if (rec == null) return;
        synchronized (captureRecordsLock) { captureRecords.remove(rec); }
    }
    protected CaptureRecord historicalLatestRecord() {
        CaptureRecord rec = new CaptureRecord();
        rec.sessionRecord = false; rec.hasStats = false;
        Cursor c = null;
        try {
            // v0.5.4 Quick Review historical open: prefer the newest real DNG row, then fall back
            // to the newest image row if the gallery contains no DNG at all.
            String[] cols = new String[]{MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME};
            String order = MediaStore.Images.Media.DATE_ADDED + " DESC, " + MediaStore.Images.Media._ID + " DESC";
            c = getContentResolver().query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cols,
                    "LOWER(" + MediaStore.Images.Media.DISPLAY_NAME + ") LIKE '%.dng'", null, order);
            if (c == null || !c.moveToFirst()) {
                if (c != null) try { c.close(); } catch (Throwable ignored) {}
                c = getContentResolver().query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cols, null, null, order);
            }
            if (c != null && c.moveToFirst()) {
                long id = c.getLong(0); rec.id = -id; rec.dngName = c.getString(1) == null ? "" : c.getString(1);
                rec.dngUri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id).toString();
                return rec;
            }
        } catch (Throwable t) { ThymeLogger.w(TAG, "QUICK_REVIEW history query fail " + t); }
        finally { if (c != null) try { c.close(); } catch (Throwable ignored) {} }
        return null;
    }
    protected void onCaptureSaved(CaptureRecord rec) {}

    private void addCaptureRecord(CaptureRecord rec) {
        synchronized (captureRecordsLock) {
            captureRecords.addFirst(rec);
            while (captureRecords.size() > 3) captureRecords.removeLast();
        }
        ThymeLogger.i(TAG, "CAPTURE_RECORD " + rec.toJson());
    }

    private android.graphics.drawable.GradientDrawable roundedBg(int color,float radiusDp) {
        android.graphics.drawable.GradientDrawable g=new android.graphics.drawable.GradientDrawable();
        g.setColor(color); g.setCornerRadius(dp(radiusDp)); return g;
    }

    private void buildV071Ui(FrameLayout root) {
        // Toolbar occupies only the black area above preview; transparent hit cells, pure-white vector glyphs.
        topTools=new LinearLayout(this); topTools.setOrientation(LinearLayout.HORIZONTAL); topTools.setBackgroundColor(Color.TRANSPARENT);
        flashBtn=new V071GlyphView(this,V071GlyphView.FLASH); meterBtn=new V071GlyphView(this,V071GlyphView.METER); menuBtn=new V071GlyphView(this,V071GlyphView.MENU);
        flashBtn.setBias(0f); meterBtn.setBias(0f); menuBtn.setBias(0f);
        flashBtn.setContentDescription("闪光灯"); meterBtn.setContentDescription("测光模式"); menuBtn.setContentDescription("更多功能");
        topTools.addView(flashBtn,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,1f));
        topTools.addView(meterBtn,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,1f));
        topTools.addView(menuBtn,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,1f));
        topTools.setClipChildren(false); topTools.setClickable(false);
        FrameLayout.LayoutParams tlp=new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(44),Gravity.TOP|Gravity.LEFT);
        tlp.topMargin=dp(3); // transparent parent; keeps the raised v0.7.2 visual centre ~74px while children rotate about true centres
        root.addView(topTools,tlp);
        flashBtn.setOnClickListener(new View.OnClickListener(){public void onClick(View v){onFlashClick();}});
        meterBtn.setOnClickListener(new View.OnClickListener(){public void onClick(View v){onMeterClick();}});
        menuBtn.setOnClickListener(new View.OnClickListener(){public void onClick(View v){toggleDrawer();}});

        drawerPanel=new LinearLayout(this); drawerPanel.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable dbg=new android.graphics.drawable.GradientDrawable();
        dbg.setColor(0xF2080808); float br=dp(20); dbg.setCornerRadii(new float[]{0,0,0,0,br,br,br,br});
        drawerPanel.setBackground(dbg); drawerPanel.setPadding(dp(20),dp(14),dp(20),dp(14));
        drawerPanel.setClickable(true); drawerPanel.setFocusable(true); drawerPanel.setVisibility(View.GONE);
        drawerPanel.setOnClickListener(new View.OnClickListener(){public void onClick(View v){}});

        // Row 1: four-way capsule countdown segmenter; first cell is a vector clock.
        LinearLayout cap=new LinearLayout(this); cap.setOrientation(LinearLayout.HORIZONTAL); cap.setGravity(Gravity.CENTER_VERTICAL);
        cap.setBackground(roundedBg(0xFF222222,21));
        final int[] cdOpts={0,3,5,10}; cdViews=new View[4]; cdCells=new TextView[4];
        for(int i=0;i<4;i++){
            View cell;
            if(i==0){LinearLayout box=new LinearLayout(this); box.setGravity(Gravity.CENTER); cdClock=new V071GlyphView(this,V071GlyphView.CLOCK); box.addView(cdClock,new LinearLayout.LayoutParams(dp(18),dp(18))); box.setContentDescription("倒计时关闭"); cell=box;}
            else{TextView tv=new TextView(this); tv.setText(cdOpts[i]+"S"); tv.setGravity(Gravity.CENTER); tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,14f); tv.setTypeface(android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL)); tv.setIncludeFontPadding(false); tv.setContentDescription("倒计时"+cdOpts[i]+"秒"); cell=tv; cdCells[i]=tv;}
            cdViews[i]=cell; final int sec=cdOpts[i]; cell.setClickable(true); cell.setOnClickListener(new View.OnClickListener(){public void onClick(View v){setCountdownSeconds(sec);}});
            cap.addView(cell,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,1f));
        }
        LinearLayout.LayoutParams clp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(40)); drawerPanel.addView(cap,clp);

        // 3x2 circular vector grid, exactly six approved functions.
        LinearLayout row1=new LinearLayout(this); row1.setOrientation(LinearLayout.HORIZONTAL); row1.setGravity(Gravity.CENTER);
        itemSettings=new V071DrawerItem(this,V071GlyphView.GEAR,"设置",false);
        itemGrid=new V071DrawerItem(this,V071GlyphView.HASH,"参考线",false);
        itemBurst=new V071DrawerItem(this,V071GlyphView.BURST,"定时连拍",true);
        itemSettings.setOnClickListener(new View.OnClickListener(){public void onClick(View v){openCameraSettings();}});
        itemGrid.setOnClickListener(new View.OnClickListener(){public void onClick(View v){toggleGridFromDrawer();}});
        itemBurst.setOnClickListener(new View.OnClickListener(){public void onClick(View v){
            if(burstActive){stopBurst("用户停止");return;}
            burstPanel.setVisibility(burstPanel.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE); refreshDrawerState();
            drawerPanel.post(new Runnable(){public void run(){applyDrawerPose(deviceRotation);}});
        }});
        row1.addView(itemSettings,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
        row1.addView(itemGrid,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
        row1.addView(itemBurst,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
        LinearLayout.LayoutParams r1lp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT); r1lp.topMargin=dp(12); drawerPanel.addView(row1,r1lp);

        LinearLayout row2=new LinearLayout(this); row2.setOrientation(LinearLayout.HORIZONTAL); row2.setGravity(Gravity.CENTER);
        itemStore=new V071DrawerItem(this,V071GlyphView.STORE,"仅DNG",false);
        itemPeak=new V071DrawerItem(this,V071GlyphView.PEAK,"峰值对焦",false);
        itemZebra=new V071DrawerItem(this,V071GlyphView.ZEBRA,"过曝斑马纹",false);
        itemStore.setOnClickListener(new View.OnClickListener(){public void onClick(View v){toggleStoreMode();}});
        itemPeak.setOnClickListener(new View.OnClickListener(){public void onClick(View v){togglePeaking();}});
        itemZebra.setOnClickListener(new View.OnClickListener(){public void onClick(View v){toggleZebra();}});
        row2.addView(itemStore,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
        row2.addView(itemPeak,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
        row2.addView(itemZebra,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
        LinearLayout.LayoutParams r2lp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT); r2lp.topMargin=dp(8); drawerPanel.addView(row2,r2lp);

        // Embedded burst expanded selectors (not a dialog/new activity).
        burstPanel=new LinearLayout(this); burstPanel.setOrientation(LinearLayout.VERTICAL); burstPanel.setVisibility(View.GONE);
        LinearLayout countRow=makeBurstSegment("张数",new String[]{"3","5","10","∞"},new int[]{3,5,10,-1},true);
        LinearLayout.LayoutParams blp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT); blp.topMargin=dp(8); burstPanel.addView(countRow,blp);
        LinearLayout intervalRow=makeBurstSegment("间隔",new String[]{"0s","3s","5s","10s","30s"},new int[]{0,3,5,10,30},false);
        LinearLayout.LayoutParams ilp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT); ilp.topMargin=dp(6); burstPanel.addView(intervalRow,ilp);
        burstStartButton=new TextView(this); burstStartButton.setGravity(Gravity.CENTER); burstStartButton.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,14f); burstStartButton.setTypeface(android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL)); burstStartButton.setIncludeFontPadding(false);
        burstStartButton.setOnClickListener(new View.OnClickListener(){public void onClick(View v){onBurstAction();}});
        LinearLayout.LayoutParams slp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(34)); slp.topMargin=dp(6); burstPanel.addView(burstStartButton,slp);
        drawerPanel.addView(burstPanel,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams dlp=new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT,Gravity.TOP|Gravity.LEFT);
        dlp.topMargin=dp(44); root.addView(drawerPanel,dlp);

        inAppToast=new TextView(this);
        inAppToast.setTextColor(0xFFFFFFFF); inAppToast.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,12.5f);
        inAppToast.setGravity(Gravity.CENTER); inAppToast.setIncludeFontPadding(false);
        inAppToast.setPadding(dp(14),dp(7),dp(14),dp(7)); inAppToast.setBackground(roundedBg(0xD91E1E1E,18));
        inAppToast.setMaxLines(2); inAppToast.setEllipsize(android.text.TextUtils.TruncateAt.END);
        inAppToast.setMaxWidth(Math.round(getResources().getDisplayMetrics().widthPixels*.86f));
        inAppToast.setClickable(false); inAppToast.setFocusable(false); inAppToast.setVisibility(View.INVISIBLE); inAppToast.setAlpha(0f);
        FrameLayout.LayoutParams toastLp=new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT,Gravity.TOP|Gravity.LEFT);
        root.addView(inAppToast,toastLp);
        countdownText=new TextView(this);
        countdownText.setTextColor(Color.WHITE); countdownText.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,78f);
        countdownText.setTypeface(android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.BOLD));
        countdownText.setGravity(Gravity.CENTER); countdownText.setShadowLayer(12,0,3,0xDD000000); countdownText.setVisibility(View.GONE);
        root.addView(countdownText,new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT,Gravity.CENTER));
        refreshDrawerState(); updateToolButtons();
    }

    private LinearLayout makeBurstSegment(String title,String[] texts,final int[] values,final boolean countMode){
        LinearLayout row=new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL); row.setGravity(Gravity.CENTER_VERTICAL);
        TextView label=new TextView(this); label.setText(title); label.setTextColor(0xFFBDBDBD); label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,12f); label.setGravity(Gravity.CENTER_VERTICAL); row.addView(label,new LinearLayout.LayoutParams(dp(46),dp(34)));
        LinearLayout capsule=new LinearLayout(this); capsule.setOrientation(LinearLayout.HORIZONTAL); capsule.setBackground(roundedBg(0xFF222222,17));
        final TextView[] arr=new TextView[texts.length];
        for(int i=0;i<texts.length;i++){
            TextView tv=new TextView(this); tv.setText(texts[i]); tv.setGravity(Gravity.CENTER); tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,12.5f); tv.setIncludeFontPadding(false); tv.setClickable(true); arr[i]=tv;
            final int val=values[i]; tv.setOnClickListener(new View.OnClickListener(){public void onClick(View v){if(countMode)setBurstCountValue(val);else setBurstIntervalValue(val);}});
            capsule.addView(tv,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,1f));
        }
        if(countMode)burstCountCells=arr; else burstIntervalCells=arr;
        row.addView(capsule,new LinearLayout.LayoutParams(0,dp(34),1f)); return row;
    }

    private void styleSegment(TextView[] cells,int[] values,int selected){
        if(cells==null)return;
        for(int i=0;i<cells.length;i++){
            boolean on=values[i]==selected;
            cells[i].setBackground(on?roundedBg(0xFFF5BE00,17):null);
            cells[i].setTextColor(on?0xFF0B0B0B:0xFFFFFFFF);
        }
    }

    private void refreshDrawerState(){
        if(drawerPanel==null)return;
        int[] cdOpts={0,3,5,10};
        for(int i=0;i<4;i++){
            boolean on=countdownSec==cdOpts[i];
            if(i==0){cdViews[i].setBackground(on?roundedBg(0xFF3A3A3A,21):null); if(cdClock!=null)cdClock.invalidate();}
            else{cdCells[i].setBackground(on?roundedBg(0xFFF5BE00,21):null); cdCells[i].setTextColor(on?0xFF0B0B0B:0xFFFFFFFF);}
        }
        itemSettings.setActive(false);
        itemGrid.setActive(gridType!=0);
        itemBurst.setActive(burstActive||burstPanel.getVisibility()==View.VISIBLE);
        itemStore.setActive(!ThymeSettings.OUTPUT_DNG_ONLY.equals(outputMode)); itemStore.setLabel(outputModeLabel());
        itemPeak.setActive(peakingEnabled); itemZebra.setActive(zebraEnabled);
        styleSegment(burstCountCells,new int[]{3,5,10,-1},burstCount);
        styleSegment(burstIntervalCells,new int[]{0,3,5,10,30},burstIntervalSec);
        if(burstStartButton!=null){
            burstStartButton.setText(burstActive?"■ 停止连拍":"▶ 开始连拍");
            burstStartButton.setBackground(roundedBg(burstActive?0xFF333333:0xFFF5BE00,17));
            burstStartButton.setTextColor(burstActive?0xFFFFFFFF:0xFF0B0B0B);
        }
        if(drawerPanel.getVisibility()==View.VISIBLE)drawerPanel.post(new Runnable(){public void run(){applyDrawerPose(deviceRotation);}});
    }

    private void updateToolButtons(){
        if(flashBtn!=null){flashBtn.setMode(flashMode);flashBtn.setContentDescription("闪光灯 "+flashStateName());}
        if(meterBtn!=null){meterBtn.setMode(meteringMode);meterBtn.setContentDescription("测光 "+ThymeSettings.METER_NAMES[meteringMode]);}
    }

    private String flashStateName(){return flashMode==0?"关":flashMode==1?"自动":flashMode==2?"单闪":"常亮";}

    private void onFlashClick(){
        if(busy||b2Active||captureCallActive){toast("抓拍处理中，暂不切换闪光灯");return;}
        flashMode=(flashMode+1)&3;
        try{
            applyPreviewEvNow();
            String extra=flashMode==0?"":flashMode==3?"（预览与静帧 TORCH 常亮）":flashMode==1?"（预览灯灭；自动曝光静帧按需触发）":"（预览灯灭；静帧单闪；手动 AE_OFF 保留 SINGLE，HAL 可能忽略）";
            toast("闪光灯："+flashStateName()+extra);
            ThymeLogger.event("FLASH","mode="+flashMode+" name="+flashModeLabel(flashMode)+" uiLabel="+flashStateName()+" flashInfoAvailable="+flashInfoAvailable+" aeOwner="+(manualIso>0||manualShutterNs>0||previewReqIso>0?"manual_or_servo_ae_off":"auto"));
        }catch(Throwable t){ThymeLogger.w(TAG,"FLASH_SET_FAIL "+flashMode+" "+t);toast("闪光灯设置失败："+t.getMessage());}
        updateToolButtons();
    }

    private void onMeterClick(){
        meteringMode=(meteringMode+1)%3; prefs.edit().putInt(ThymeSettings.PREF_METERING_MODE,meteringMode).apply(); updateToolButtons(); applyPreviewEvNow();
        ThymeLogger.event("METER","mode="+meteringMode+" "+ThymeSettings.METER_NAMES[meteringMode]); toast("测光："+ThymeSettings.METER_NAMES[meteringMode]);
    }

    private void applyParamPose(int deg,float targetRot){
        if(paramBar==null)return;
        if(paramBarLp!=null){
            paramBarLp.width=ViewGroup.LayoutParams.MATCH_PARENT; paramBarLp.height=dp(72); paramBarLp.gravity=Gravity.BOTTOM;
            paramBarLp.leftMargin=0; paramBarLp.rightMargin=0; paramBarLp.bottomMargin=dp(210); paramBar.setLayoutParams(paramBarLp);
        }
        paramBar.setRotation(0f); paramBar.setTranslationX(0f); paramBar.setTranslationY(0f); paramBar.setPadding(0,0,0,0);
        final TextView[] pv={wbText,fText,shutterText,isoText,evText};
        for(TextView tv:pv){
            if(tv==null||!(tv.getParent() instanceof LinearLayout))continue;
            LinearLayout wrap=(LinearLayout)tv.getParent();
            wrap.setTranslationX(0f); wrap.setTranslationY(0f); wrap.setPadding(0,0,0,0);
            wrap.setPivotX(wrap.getWidth()/2f); wrap.setPivotY(wrap.getHeight()/2f); wrap.setRotation(targetRot);
            for(int c=0;c<wrap.getChildCount();c++){View child=wrap.getChildAt(c);child.setRotation(0f);child.setTranslationX(0f);child.setTranslationY(0f);}
        }
        logParamCenters(deg,false);
    }

    private void logParamCenters(final int deg,boolean delayed){
        if(paramBar==null)return;
        Runnable r=new Runnable(){public void run(){
            if(deg!=overlayAppliedDeg||paramBar==null)return;
            final TextView[] pv={wbText,fText,shutterText,isoText,evText}; final String[] names={"WB","F","S","ISO","EV"};
            StringBuilder sb=new StringBuilder("LAYOUT_PARAM deg=").append(deg).append(" barRot=").append(paramBar.getRotation()).append(" barW=").append(paramBar.getWidth()).append(" barH=").append(paramBar.getHeight());
            int[] sp=new int[2],wp=new int[2];
            for(int i=0;i<pv.length;i++){
                View wrap=(View)pv[i].getParent(),slot=(View)wrap.getParent();
                slot.getLocationOnScreen(sp); wrap.getLocationOnScreen(wp);
                float scx=sp[0]+slot.getWidth()/2f,scy=sp[1]+slot.getHeight()/2f;
                // getLocationOnScreen reports the transformed local (0,0) origin for a rotated view; adding half
                // the unrotated size is not its centre. Map both origin and local centre through the live matrix.
                float[] origin={0f,0f}; float[] mid={wrap.getWidth()/2f,wrap.getHeight()/2f};
                wrap.getMatrix().mapPoints(origin); wrap.getMatrix().mapPoints(mid);
                float wcx=wp[0]+mid[0]-origin[0],wcy=wp[1]+mid[1]-origin[1];
                float lcx=sp[0]+wrap.getLeft()+wrap.getWidth()/2f,lcy=sp[1]+wrap.getTop()+wrap.getHeight()/2f;
                sb.append(" | ").append(names[i]).append(" slot=").append(String.format(Locale.US,"%.1f,%.1f",scx,scy)).append(" visualCenter=").append(String.format(Locale.US,"%.1f,%.1f",wcx,wcy)).append(" layoutCenter=").append(String.format(Locale.US,"%.1f,%.1f",lcx,lcy)).append(" locHalf=").append(String.format(Locale.US,"%.1f,%.1f",wp[0]+wrap.getWidth()/2f,wp[1]+wrap.getHeight()/2f)).append(" wrapSize=").append(wrap.getWidth()).append("x").append(wrap.getHeight()).append(" rot=").append(String.format(Locale.US,"%.1f",wrap.getRotation())).append(" pivot=").append(String.format(Locale.US,"%.1f,%.1f",wrap.getPivotX(),wrap.getPivotY()));
            }
            ThymeLogger.i(TAG,sb.toString());
        }};
        if(delayed)paramBar.postDelayed(r,360L); else paramBar.postDelayed(r,160L);
    }

    private void applyTopToolsPose(int deg){
        if(topTools==null)return;
        // v0.7.3: the transparent parent is permanently fixed above the preview. Never rotate/translate/resize it.
        topTools.setRotation(0f); topTools.setTranslationX(0f); topTools.setTranslationY(0f); topTools.setScaleX(1f); topTools.setScaleY(1f);
        float r=deg==90?-90f:deg==270?90f:deg==180?180f:0f;
        View[] buttons={flashBtn,meterBtn,menuBtn};
        float fallbackX=getResources().getDisplayMetrics().widthPixels/6f; // one weighted child is 1/3 screen wide
        for(View b:buttons){if(b==null)continue;b.setPivotX(b.getWidth()>0?b.getWidth()/2f:fallbackX);b.setPivotY(b.getHeight()>0?b.getHeight()/2f:dp(24));b.setRotation(r);}
        topTools.invalidate();
    }

    private void applyDrawerPose(int deg){
        if(drawerPanel==null)return;
        int sw=getResources().getDisplayMetrics().widthPixels, sh=getResources().getDisplayMetrics().heightPixels; float bar=dp(44);
        FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)drawerPanel.getLayoutParams(); float h=drawerPanel.getHeight();
        if(h<=0)return;
        if(deg==90||deg==270){
            // In user view: full 2340px width, top just below black toolbar. Raw fb is rotated +90 around its centre.
            lp.width=sh; lp.height=ViewGroup.LayoutParams.WRAP_CONTENT; lp.leftMargin=Math.round((sw-sh)/2f); lp.topMargin=0; drawerPanel.setLayoutParams(lp);
            float rawX=sw-bar-h/2f, rawY=sh/2f;
            drawerPanel.setPivotX(sh/2f); drawerPanel.setPivotY(h/2f);
            drawerPanel.setTranslationX(rawX-sw/2f); drawerPanel.setTranslationY(rawY-h/2f); drawerPanel.setRotation(deg==270?90f:-90f);
        }else{
            lp.width=ViewGroup.LayoutParams.MATCH_PARENT; lp.height=ViewGroup.LayoutParams.WRAP_CONTENT; lp.leftMargin=0; lp.topMargin=Math.round(bar); drawerPanel.setLayoutParams(lp);
            drawerPanel.setPivotX(sw/2f); drawerPanel.setPivotY(h/2f); drawerPanel.setTranslationX(0); drawerPanel.setTranslationY(0); drawerPanel.setRotation(deg==180?180f:0f);
        }
        drawerPanel.invalidate();
    }

    private void toggleDrawer(){
        if(drawerPanel==null)return;
        if(drawerPanel.getVisibility()==View.VISIBLE){closeDrawer();return;}
        if(activityResumed)syncSettingsFromPrefs(); refreshDrawerState(); drawerPanel.setVisibility(View.VISIBLE); drawerPanel.setAlpha(0f); drawerPanel.setScaleY(.97f);
        drawerPanel.post(new Runnable(){public void run(){applyDrawerPose(deviceRotation);}});
        if(drawerAnimator!=null)drawerAnimator.cancel();
        drawerAnimator=ValueAnimator.ofFloat(0f,1f); drawerAnimator.setDuration(170); drawerAnimator.setInterpolator(new AccelerateDecelerateInterpolator());
        drawerAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener(){public void onAnimationUpdate(ValueAnimator a){float t=(Float)a.getAnimatedValue();drawerPanel.setAlpha(t);drawerPanel.setScaleY(.97f+.03f*t);}});
        drawerAnimator.start();
    }

    private void closeDrawer(){
        if(drawerPanel==null||drawerPanel.getVisibility()!=View.VISIBLE)return;
        if(drawerAnimator!=null)drawerAnimator.cancel();
        drawerAnimator=ValueAnimator.ofFloat(1f,0f); drawerAnimator.setDuration(130); drawerAnimator.setInterpolator(new AccelerateDecelerateInterpolator());
        drawerAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener(){public void onAnimationUpdate(ValueAnimator a){float t=(Float)a.getAnimatedValue();drawerPanel.setAlpha(t);drawerPanel.setScaleY(.97f+.03f*t);}});
        drawerAnimator.addListener(new android.animation.AnimatorListenerAdapter(){public void onAnimationEnd(android.animation.Animator a){drawerPanel.setVisibility(View.GONE);drawerPanel.setAlpha(1f);drawerPanel.setScaleY(1f);}});
        drawerAnimator.start();
    }

    private void syncSettingsFromPrefs(){if(prefs==null)return;gridType=ThymeSettings.getGridType(prefs);meteringMode=ThymeSettings.getMeteringMode(prefs);outputMode=ThymeSettings.getOutputMode(prefs);skipJpegOnDng=ThymeSettings.OUTPUT_DNG_ONLY.equals(outputMode);updateToolButtons();}

    private void setCountdownSeconds(int sec){if(!(sec==0||sec==2||sec==5||sec==10)){toast("延迟快门仅支持 关 / 2s / 5s / 10s");return;}countdownSec=sec;prefs.edit().putInt(ThymeSettings.PREF_COUNTDOWN_SEC,countdownSec).apply();refreshDrawerState();ThymeLogger.event("TIMER","configured selfTimerSec="+countdownSec);}

    private String outputModeLabel(){return ThymeSettings.outputModeLabel(outputMode);}
    protected boolean isJpegOnlyOutput(){return ThymeSettings.OUTPUT_JPEG_ONLY.equals(outputMode);}

    /**
     * Synchronous UI-thread commit shared by drawer cycling and settings segment. Returns the new
     * mode so callers can paint the label + PreviewHint in the same frame as the click.
     */
    protected synchronized String commitOutputMode(String requested, String why) {
        String next = ThymeSettings.normalizeOutputMode(requested);
        if (prefs == null) return outputMode;
        if (busy || b2Active || captureCallActive || countdownRunning || aebActive || focusBracketActive || rawStackActive) {
            ThymeLogger.w(TAG, "OUTPUT_MODE_REJECT requested=" + next + " reason=capture_or_sequence_active current=" + outputMode);
            toast("拍摄或序列进行中，暂不能切换输出模式");
            return outputMode;
        }
        SharedPreferences.Editor ed = ThymeSettings.putOutputMode(prefs.edit(), next);
        if (ThymeSettings.OUTPUT_JPEG_ONLY.equals(next)) {
            // Not merely hidden: clear/reset DNG-only facilities so a shutter can never enter B2 or raw-compute.
            ed.putBoolean(ThymeSettings.PREF_DNG_LOSSLESS_ENABLED, false)
              .putBoolean(ThymeSettings.PREF_LSC_ENABLED, false)
              .putString(ThymeSettings.PREF_RAW_COMPUTE_MODE, ThymeSettings.RAW_COMPUTE_OFF);
            rawComputeMode = ThymeSettings.RAW_COMPUTE_OFF;
            rawStackFactor = 0; rawStackTargetFrames = 0; rawStackLastOutW = 0; rawStackLastOutH = 0;
            rawStackPeakAccumulatorBytes = 0L; rawStackPhase = "idle"; rawStackLastError = "";
            lastRawStatsJson = "{}"; lastRawStatsResult = null; rawStatsSeq = 0;
        }
        if (!ed.commit()) {
            ThymeLogger.w(TAG, "OUTPUT_MODE_COMMIT_FAIL requested=" + next + " current=" + outputMode);
            toast("输出模式保存失败");
            return outputMode;
        }
        outputMode = next;
        skipJpegOnDng = ThymeSettings.OUTPUT_DNG_ONLY.equals(next);
        applyPreviewEffect("output_mode:" + next);
        refreshDrawerState();
        String extra = isJpegOnlyOutput() ? " bypass=SOF3,LSC,rawCompute,rawStats" : "";
        ThymeLogger.event("OUTPUT_MODE", "mode=" + next + " label=" + outputModeLabel()
                + " legacySkipJpegOnDng=" + skipJpegOnDng + " source=" + why + extra);
        if (!ThymeSettings.OUTPUT_JPEG_ONLY.equals(next)) toast("输出 · " + outputModeLabel());
        return next;
    }

    /** Legacy Java drawer adapter; Compose uses the synchronous return directly. */
    private void toggleStoreMode() {
        String next = commitOutputMode(ThymeSettings.nextOutputMode(outputMode), "legacy_drawer");
        if (inAppToast != null) toast("输出 · " + ThymeSettings.outputModeLabel(next));
    }

    private void toggleGridFromDrawer(){
        int last=prefs.getInt(ThymeSettings.PREF_GRID_LAST_ON,2);if(last<1||last>ThymeSettings.GRID_NINE_CROSS)last=2;
        if(gridType==0)gridType=last;else{prefs.edit().putInt(ThymeSettings.PREF_GRID_LAST_ON,gridType).apply();gridType=0;}
        prefs.edit().putInt(ThymeSettings.PREF_GRID_TYPE,gridType).apply();if(overlay!=null)overlay.invalidate();refreshDrawerState();ThymeLogger.event("DRAWER","grid="+gridType);
    }

    /**
     * v0.5.8: synchronous six-mode cycle for the native Compose drawer. The caller gets the
     * committed value in the same main-thread turn, so its bottom PreviewHint cannot trail one tap.
     */
    protected synchronized int cycleGridTypeAndGetMode() {
        int current = prefs != null ? ThymeSettings.getGridType(prefs) : Math.max(0, Math.min(ThymeSettings.GRID_NINE_CROSS, gridType));
        int next = (current + 1) % ThymeSettings.GRID_NAMES.length;
        gridType = next;
        if (prefs != null) {
            SharedPreferences.Editor editor = prefs.edit().putInt(ThymeSettings.PREF_GRID_TYPE, next);
            if (next != ThymeSettings.GRID_OFF) editor.putInt(ThymeSettings.PREF_GRID_LAST_ON, next);
            editor.apply();
        }
        if (overlay != null) overlay.invalidate();
        refreshDrawerState();
        ThymeLogger.event("GRID", "mode=" + next + " name=" + ThymeSettings.GRID_NAMES[next] + " source=drawer_cycle");
        return next;
    }

    private String burstIntervalLabel(){return burstIntervalSec==0?"0s":(burstIntervalSec+"s");}
    private void setBurstCountValue(int v){if(burstActive){toast("连拍进行中，先停止");return;}burstCount=v;refreshDrawerState();}
    private void setBurstIntervalValue(int v){if(burstActive){toast("连拍进行中，先停止");return;}burstIntervalSec=v;refreshDrawerState();}
    private void updateMasterButton() {
        if (masterBtn == null) return;
        boolean allAuto = isAllAutoMaster();
        int inset = dp(12);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL); g.setColor(allAuto ? 0xFFF4F4F5 : 0xFFFFC107);
        masterBtn.setBackground(new android.graphics.drawable.InsetDrawable(g, inset, inset, inset, inset));
        masterBtn.setText(allAuto ? "A" : "M");
        masterBtn.setTextColor(allAuto ? 0xFF17181A : 0xFF17181A);
    }

    private boolean captureBusyForModes() { return busy || b2Active || captureCallActive || countdownRunning || focusBracketActive || rawStackActive; }

    private void onMasterToggle() {
        if (captureBusyForModes()) { toast("抓拍、封装、倒计时或连拍进行中，请稍候"); return; }
        if (!isAllAutoMaster()) {
            // M -> A: persist exact manual/auto state of WB/F/S/ISO before zeroing the live controls.
            prefs.edit().putBoolean(ThymeSettings.PREF_AM_VALID, true)
                    .putBoolean("am_wb_auto", wbAuto).putInt("am_wb_idx", wbIdx).putString("am_wb_mode", wbMode)
                    .putInt("am_wb_temp", wbTempK).putInt("am_wb_tint", wbTint).putFloat("am_wb_locked_r", wbLockedGainR).putFloat("am_wb_locked_b", wbLockedGainB)
                    .putBoolean("am_f_auto", fAuto).putFloat("am_f_diopter", fDiopter)
                    .putLong("am_manual_shutter_ns", manualShutterNs).putInt("am_shutter_idx", shutterIdx)
                    .putInt("am_manual_iso", manualIso).putInt("am_iso_idx", isoIdx).apply();
            wbAuto = true; wbMode = WB_MODE_AUTO; awbLocked = false; aeLocked = false; fAuto = true; manualShutterNs = 0L; manualIso = 0;
            wbText.setText("AUTO"); fText.setText("AUTO"); shutterText.setText("AUTO"); isoText.setText("AUTO");
            closePicker();
            saveCameraState(); updateMasterButton(); updateEvDisplay(); logParameterChange(true); applyPreviewEvNow();
            ThymeLogger.event("MASTER", "M->A snapshot saved; WB/F/S/ISO all AUTO; EV adjustable=" + isAeFullyAuto());
            toast("A 全自动：WB/F/S/ISO 已切回 AUTO，手动值已存为快照");
        } else {
            if (!prefs.getBoolean(ThymeSettings.PREF_AM_VALID, false)) {
                toast("请先手动调节参数，再切回 A 保存快照");
                ThymeLogger.event("MASTER", "A->M ignored: no manual snapshot yet");
                return;
            }
            wbAuto = prefs.getBoolean("am_wb_auto", true); wbIdx = Math.max(0, Math.min(WB_PRESETS.length - 1, prefs.getInt("am_wb_idx", wbIdx)));
            wbMode = prefs.getString("am_wb_mode", wbAuto ? WB_MODE_AUTO : WB_MODE_MANUAL);
            if (WB_MODE_AUTO.equals(wbMode)) wbAuto = true; else wbAuto = false;
            wbTempK = Math.max(ThymeWbCalib.MIN_K, Math.min(ThymeWbCalib.MAX_K, prefs.getInt("am_wb_temp", wbTempK)));
            wbTint = Math.max(ThymeWbCalib.MIN_TINT, Math.min(ThymeWbCalib.MAX_TINT, prefs.getInt("am_wb_tint", wbTint)));
            wbLockedGainR = prefs.getFloat("am_wb_locked_r", wbLockedGainR); wbLockedGainB = prefs.getFloat("am_wb_locked_b", wbLockedGainB);
            awbLocked = false; aeLocked = false;
            fAuto = prefs.getBoolean("am_f_auto", true); fDiopter = Math.max(0f, Math.min(maxFocusDiopter, prefs.getFloat("am_f_diopter", fDiopter)));
            fSlider = diopterToSlider(fDiopter); fDiopter = sliderToDiopter(fSlider);
            long sNs = prefs.getLong("am_manual_shutter_ns", 0L);
            shutterIdx = indexOfShutter(sanitizeManualShutter(sNs > 0 ? sNs : SHUTTER_PRESETS_NS[Math.max(0, Math.min(SHUTTER_PRESETS_NS.length - 1, prefs.getInt("am_shutter_idx", shutterIdx)))]));
            manualShutterNs = sNs > 0 ? SHUTTER_PRESETS_NS[shutterIdx] : 0L;
            int aIso = prefs.getInt("am_manual_iso", 0);
            isoIdx = aIso > 0 ? indexOfIso(aIso) : Math.max(0, Math.min(isoPresets.length - 1, prefs.getInt("am_iso_idx", isoIdx)));
            manualIso = aIso > 0 ? isoPresets[isoIdx] : 0;
            wbText.setText(WB_MODE_MANUAL.equals(wbMode) ? (wbTempK + "K") : WB_MODE_LOCKED.equals(wbMode) ? "GREY" : "AUTO"); fText.setText(fAuto ? "AUTO" : formatFocusDistance(fDiopter));
            shutterText.setText(manualShutterNs > 0 ? SHUTTER_PRESETS_TXT[shutterIdx] : "AUTO"); isoText.setText(manualIso > 0 ? String.valueOf(manualIso) : "AUTO");
            closePicker(); saveCameraState(); updateMasterButton(); updateEvDisplay(); logParameterChange(true); applyPreviewEvNow();
            ThymeLogger.event("MASTER", "A->M restored wbAuto=" + wbAuto + " wbMode=" + wbMode + " wbTemp=" + wbTempK + " tint=" + wbTint + " fAuto=" + fAuto + " manualS=" + manualShutterNs + " manualIso=" + manualIso);
            toast("M 手动快照已恢复：WB " + (WB_MODE_MANUAL.equals(wbMode) ? (wbTempK + "K/" + wbTint) : WB_MODE_LOCKED.equals(wbMode) ? "GREY" : "AUTO") + " · F " + (fAuto ? "AUTO" : formatFocusDistance(fDiopter)) + " · S " + (manualShutterNs > 0 ? SHUTTER_PRESETS_TXT[shutterIdx] : "AUTO") + " · ISO " + (manualIso > 0 ? manualIso : "AUTO"));
        }
    }

    private void clearParamColors() {
        isoText.setTextColor(Color.WHITE); shutterText.setTextColor(Color.WHITE);
        evText.setTextColor(Color.WHITE); wbText.setTextColor(Color.WHITE);
        fText.setTextColor(Color.WHITE);
    }
    private void showPicker(int kind) {
        if (pickerPanel == null) return;
        if (focusBracketActive || rawStackActive) { toast("拍摄序列运行中，暂不能调节参数"); return; }
        if (kind == 2) {
            if (isFullManual()) { toast("手动模式下为实时测光差，自动曝光下可调 EV"); return; }
            if (!isAeFullyAuto()) { toast("ISO 或 S 手动时 AE 关闭、EV 不生效；两项均 AUTO 时可调"); return; }
        }
        if (pickerPanel.getVisibility() == View.VISIBLE && pickerKind == kind) { pickerPanel.setVisibility(View.GONE); pickerKind = -1; clearParamColors(); return; }
        pickerKind = kind;
        pickerPanel.setVisibility(View.VISIBLE);
        clearParamColors();
        if (kind == 0) isoText.setTextColor(0xFFFFC107);
        else if (kind == 1) shutterText.setTextColor(0xFFFFC107);
        else if (kind == 2) evText.setTextColor(0xFFFFC107);
        else if (kind == 3) wbText.setTextColor(0xFFFFC107);
        else if (kind == 4) fText.setTextColor(0xFFFFC107);
        int n = 1, idx = 0;
        if (kind == 0) { n = isoPresets.length; idx = isoIdx; }
        else if (kind == 1) { n = SHUTTER_PRESETS_TXT.length; idx = shutterIdx; }
        else if (kind == 2) { n = aeCompMax - aeCompMin + 1; idx = evCompIndex - aeCompMin; }
        else if (kind == 3) { n = WB_PRESETS.length; idx = wbIdx; }
        else if (kind == 4) { n = F_SLIDER_MAX + 1; idx = fSlider; }
        if (kind == 0) {
            // 50-ISO per tick, 20px virtual spacing; longer ticks every 100, labels every 500.
            int first100 = 0, first500 = 0;
            while (first100 < isoPresets.length - 1 && isoPresets[first100] % 100 != 0) first100++;
            while (first500 < isoPresets.length - 1 && isoPresets[first500] % 500 != 0) first500++;
            pickerRuler.configure(ISO_STEP_PX, 1, 2, first100, 10, first500, minIso, 50);
            pickerRuler.setCustomLabels(null, 24f);
            pickerRuler.setTickPolicy(1);
        } else if (kind == 1) {
            // 36 photographic 1/3-EV stops; label every full stop plus the verified 1/2.5 endpoint.
            pickerRuler.configure(SHUTTER_STEP_PX, 1, 0, 0, 0, 0, 0, 0);
            pickerRuler.setCustomLabels(SHUTTER_DECOR_LABELS, 18f);
            pickerRuler.setTickPolicy(2);
        } else if (kind == 2) {
            pickerRuler.configure(EV_STEP_PX, 1, 0, 0, 0, 0, 0, 0);
            pickerRuler.setCustomLabels(buildEvRulerLabels(aeCompMin, aeCompMax, aeCompStep), 22f);
            pickerRuler.setTickPolicy(3);
        } else if (kind == 4) {
            // Continuous normalized focus position; sparse visual ticks only, no fixed focus stops.
            pickerRuler.configure(F_STEP_PX, 10, 50, 0, 0, 0, 0, 0);
            pickerRuler.setCustomLabels(null, 24f);
            pickerRuler.setTickPolicy(5);
        } else {
            pickerRuler.configure(0f, 1, 0, 0, 0, 0, 0, 0);
            pickerRuler.setCustomLabels(null, 24f);
            pickerRuler.setTickPolicy(4);
        }
        pickerRuler.setMax(n - 1);
        pickerRuler.setValue(idx);
    }
    private void logParameterChange(boolean force) {
        long now = SystemClock.uptimeMillis();
        if (!force && now - lastParamLogAt < 120L) return;
        lastParamLogAt = now;
        ThymeLogger.event("PARAM", "picker=" + pickerKind + " iso=" + manualIso + " isoIdx=" + isoIdx
                + " shutterNs=" + manualShutterNs + " shutterIdx=" + shutterIdx + "/" + SHUTTER_PRESETS_TXT[shutterIdx]
                + " fAuto=" + fAuto + " fDiopter=" + fDiopter + " wbAuto=" + wbAuto + " wb=" + WB_PRESETS[wbIdx]
                + " ev=" + ev + " raw=" + RAW_MODES[rawMode]);
    }

    private void setPickerValue(int p) {
        if (focusBracketActive || rawStackActive) { toast("拍摄序列运行中，暂不能调节参数"); return; }
        if (pickerKind == 0) { isoIdx = Math.max(0, Math.min(isoPresets.length - 1, p)); manualIso = isoPresets[isoIdx]; isoText.setText(String.valueOf(manualIso)); }
        else if (pickerKind == 1) { shutterIdx = p; manualShutterNs = SHUTTER_PRESETS_NS[p]; shutterText.setText(SHUTTER_PRESETS_TXT[p]); }
        else if (pickerKind == 2) { evCompIndex = Math.max(aeCompMin, Math.min(aeCompMax, aeCompMin + p)); ev = (int) Math.round(evCompIndex * aeCompStep); evText.setText(formatCompValue(evCompIndex)); }
        else if (pickerKind == 3) { wbIdx = p; wbAuto = false; wbMode = WB_MODE_MANUAL; awbLocked = false; try { wbTempK = Integer.parseInt(WB_PRESETS[p]); } catch (Throwable ignored) {} wbText.setText(WB_PRESETS[p]); }
        else if (pickerKind == 4) { fSlider = Math.max(0, Math.min(F_SLIDER_MAX, p)); fDiopter = sliderToDiopter(fSlider); fAuto = false; fText.setText(formatFocusDistance(fDiopter)); }
        saveCameraState();
        if (isFullManual() && pickerKind == 2) closePicker();
        updateEvDisplay(); updateMasterButton();
        logParameterChange(false);
        applyPreviewEv();
    }
    /** AUTO exists only on the round A button. Touching the ruler while AUTO leaves AUTO and enters
     *  the manual stop currently under the centre line (even if the finger then drags past the end). */
    private void onRulerTouchStart() {
        if (pickerRuler == null) return;
        if (focusBracketActive || rawStackActive) { toast("拍摄序列运行中，暂不能调节参数"); return; }
        int v = pickerRuler.value;
        if (pickerKind == 0 && manualIso == 0) {
            isoIdx = Math.max(0, Math.min(isoPresets.length - 1, v));
            manualIso = isoPresets[isoIdx];
            isoText.setText(String.valueOf(manualIso));
        } else if (pickerKind == 1 && manualShutterNs == 0) {
            shutterIdx = Math.max(0, Math.min(SHUTTER_PRESETS_NS.length - 1, v));
            manualShutterNs = SHUTTER_PRESETS_NS[shutterIdx];
            shutterText.setText(SHUTTER_PRESETS_TXT[shutterIdx]);
        } else if (pickerKind == 3 && wbAuto) {
            wbIdx = Math.max(0, Math.min(WB_PRESETS.length - 1, v));
            wbAuto = false;
            wbMode = WB_MODE_MANUAL; awbLocked = false;
            try { wbTempK = Integer.parseInt(WB_PRESETS[wbIdx]); } catch (Throwable ignored) {}
            wbText.setText(WB_PRESETS[wbIdx]);
        } else if (pickerKind == 4 && fAuto) {
            fSlider = Math.max(0, Math.min(F_SLIDER_MAX, v));
            fDiopter = sliderToDiopter(fSlider);
            fAuto = false;
            fText.setText(formatFocusDistance(fDiopter));
        } else {
            return;
        }
        saveCameraState();
        updateEvDisplay(); updateMasterButton();
        logParameterChange(true);
        applyPreviewEv();
    }
    private void setPickerAuto() {
        if (focusBracketActive || rawStackActive) { toast("拍摄序列运行中，暂不能调节参数"); return; }
        if (pickerKind == 0) { manualIso = 0; isoText.setText("AUTO"); pickerRuler.setValue(isoIdx); }
        else if (pickerKind == 1) { manualShutterNs = 0; shutterText.setText("AUTO"); pickerRuler.setValue(shutterIdx); }
        else if (pickerKind == 2) { evCompIndex = 0; ev = 0; evText.setText("0.0"); pickerRuler.setValue(-aeCompMin); }
        else if (pickerKind == 3) { wbAuto = true; wbMode = WB_MODE_AUTO; awbLocked = false; wbText.setText("AUTO"); pickerRuler.setValue(wbIdx); }
        else if (pickerKind == 4) { fAuto = true; fText.setText("AUTO"); pickerRuler.setValue(fSlider); }
        saveCameraState();
        updateEvDisplay(); updateMasterButton();
        logParameterChange(true);
        applyPreviewEvNow();
    }

    private String rawModeLabel() { return "RAW: " + RAW_MODES[rawMode]; }

    private void cycleRawMode() {
        int saved = rawMode;
        rawMode = 0;
        if (saved != 0) { prefs.edit().putInt(PREF_RAW_MODE, 0).apply(); }
        if (rawBadge != null) rawBadge.setText(rawModeLabel());
        toast("RAW 输出格式已收口为仅 DNG（RAW10/BOTH 未标定）");
        ThymeLogger.i(TAG, "RAW_MODE_COLLAPSED saved=" + saved + " action=cycle -> 0 DNG");
    }

    private TextView paramCell(LinearLayout parent, String value, String label) {
        // v0.7.3: fixed equal FrameLayout slots; only the centered inner wrap rotates about its live own centre.
        FrameLayout slot = new FrameLayout(this);
        slot.setPadding(0,0,0,0); slot.setClipChildren(false); slot.setClipToPadding(false);
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER); c.setPadding(0,0,0,0);
        c.setTranslationX(0f); c.setTranslationY(0f);
        TextView l = new TextView(this);
        l.setText(label); l.setTextColor(0xFFBBBBBB); l.setTextSize(11); l.setGravity(Gravity.CENTER); l.setShadowLayer(5, 0, 0, 0xCC000000);
        l.setMaxLines(1); l.setIncludeFontPadding(false); l.setPadding(0,0,0,0); l.setTranslationX(0f); l.setTranslationY(0f); l.setRotation(0f);
        TextView v = new TextView(this);
        v.setText(value); v.setTextColor(Color.WHITE); v.setTextSize(17); v.setGravity(Gravity.CENTER); v.setShadowLayer(5, 0, 0, 0xCC000000);
        v.setMaxLines(1); v.setIncludeFontPadding(false); v.setPadding(0,0,0,0); v.setTranslationX(0f); v.setTranslationY(0f); v.setRotation(0f);
        c.addView(l); c.addView(v);
        FrameLayout.LayoutParams wlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT,Gravity.CENTER);
        wlp.leftMargin=0; wlp.rightMargin=0; wlp.topMargin=0; wlp.bottomMargin=0;
        slot.addView(c,wlp);
        c.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v,int left,int top,int right,int bottom,int oldLeft,int oldTop,int oldRight,int oldBottom){
                v.setTranslationX(0f); v.setTranslationY(0f);
                v.setPivotX(v.getWidth()/2f); v.setPivotY(v.getHeight()/2f);
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,1f);
        slp.leftMargin=0; slp.rightMargin=0; slp.topMargin=0; slp.bottomMargin=0;
        parent.addView(slot,slp);
        return v;
    }

    private void startHistogram() {
        final Handler h = new Handler();
        h.post(new Runnable() {
            public void run() {
                try {
                    if (previewView != null && previewView.isAvailable() && histView != null) {
                        Bitmap bm = null;
                        if (tryAcquirePreviewBitmapLease()) {
                            try { bm = previewView.getBitmap(64, 48); }
                            finally { releasePreviewBitmapLease(); }
                        }
                        if (bm != null) {
                            int w = bm.getWidth(), hh = bm.getHeight();
                            int[] px = new int[w * hh];
                            bm.getPixels(px, 0, w, 0, 0, w, hh);
                            int[] hist = new int[64];
                            for (int i = 0; i < px.length; i++) {
                                int r = (px[i] >> 16) & 255, g = (px[i] >> 8) & 255, b = px[i] & 255;
                                int y = (r * 38 + g * 75 + b * 15) >> 7;
                                hist[y >> 2]++;
                            }
                            histView.setHist(hist);
                        }
                    }
                } catch (Throwable t) {}
                h.postDelayed(this, 500);
            }
        });
    }


    private static class RulerView extends View {
        interface OnChange { void onChange(int v); }
        interface OnTick { void onTick(int virtualIndex, boolean major); }
        int max = 1, value = 0;
        OnChange cb;
        Runnable onRelease;
        Runnable onStart;
        OnTick tickCb;
        int tickPolicy = 0;
        int lastHapticCell = Integer.MIN_VALUE;
        float downX = 0; int downVal = 0;
        // Optional fixed virtual spacing / sparse decorations for large scrolling scales.
        float stepOverride = 0f;
        int drawEvery = 1, mediumEvery = 0, labelEvery = 0, labelBase = 0, labelStep = 0;
        int mediumStart = 0, labelStart = 0;
        String[] customLabels = null;
        float labelTextPx = 24f;
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        RulerView(Context c) { super(c); }
        void setOnChange(OnChange c) { cb = c; }
        void setOnRelease(Runnable r) { onRelease = r; }
        void setOnStart(Runnable r) { onStart = r; }
        void setOnTick(OnTick t) { tickCb = t; }
        void setTickPolicy(int p) { tickPolicy = p; }
        void setMax(int m) { max = m; if (value > m) value = m; invalidate(); }
        /** step<=0 restores the legacy fit-to-screen spacing. For scrolling scales step is the
         *  comfortable virtual spacing per integer step; only ticks around the fixed centre are drawn. */
        void configure(float step, int drawEveryTicks, int mediumEveryTicks, int mediumFirst, int labelEveryTicks, int labelFirst, int base, int tickStep) {
            stepOverride = step;
            drawEvery = Math.max(1, drawEveryTicks);
            mediumEvery = Math.max(0, mediumEveryTicks);
            mediumStart = Math.max(0, mediumFirst);
            labelEvery = Math.max(0, labelEveryTicks);
            labelStart = Math.max(0, labelFirst);
            labelBase = base;
            labelStep = tickStep;
            invalidate();
        }
        void setValue(int v) { value = Math.max(0, Math.min(max, v)); lastHapticCell = Math.round(value / (float) Math.max(1, drawEvery)); invalidate(); }
        void setCustomLabels(String[] labels, float textPx) { customLabels = labels; labelTextPx = textPx; invalidate(); }
        boolean isMajorHaptic(int i) {
            if (tickPolicy == 1) return labelEvery > 0 && i >= labelStart && (i - labelStart) % labelEvery == 0;
            if (tickPolicy == 2 || tickPolicy == 3) return customLabels != null && i < customLabels.length && customLabels[i] != null;
            if (tickPolicy == 4) return i % 10 == 0;
            if (tickPolicy == 5) return i == 0 || i == max || (mediumEvery > 0 && i % mediumEvery == 0);
            return false;
        }
        void setValueFromUser(int v) {
            v = Math.max(0, Math.min(max, v));
            if (v != value) {
                value = v; invalidate(); if (cb != null) cb.onChange(v);
                int cell = Math.round(value / (float) Math.max(1, drawEvery));
                if (cell != lastHapticCell) {
                    lastHapticCell = cell;
                    if (tickCb != null) { int tick = Math.min(max, cell * Math.max(1, drawEvery)); tickCb.onTick(tick, isMajorHaptic(tick)); }
                }
            }
        }
        float stepPx() {
            if (stepOverride > 0f) return stepOverride;
            int w = getWidth();
            if (w <= 0 || max <= 0) return 24f;
            float fit = (w - 12f) / (float) max;
            float base = w / 12f;
            return Math.max(12f, Math.min(base, fit));
        }
        @Override protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            float cx = w / 2f, step = stepPx();
            for (int i = 0; i <= max; i++) {
                if (drawEvery > 1 && i % drawEvery != 0) continue;
                float x = cx + (i - value) * step;
                if (x < 6 || x > w - 6) continue;
                if (stepOverride > 0f) {
                    boolean custom = customLabels != null;
                    boolean major = custom ? (i < customLabels.length && customLabels[i] != null)
                            : (labelEvery > 0 && i >= labelStart && (i - labelStart) % labelEvery == 0);
                    boolean medium = mediumEvery > 0 && i >= mediumStart && (i - mediumStart) % mediumEvery == 0;
                    float half = major ? h * 0.27f : (medium ? h * 0.21f : h * 0.15f);
                    tp.setColor(major ? 0xFFC8C8C8 : 0xFF888888);
                    tp.setStrokeWidth(major ? 3f : 2f);
                    c.drawLine(x, h * 0.5f - half, x, h * 0.5f + half, tp);
                    if (major) {
                        String text = custom ? customLabels[i] : String.valueOf(labelBase + i * labelStep);
                        labelPaint.setColor(0xFFD2D2D2);
                        labelPaint.setTextSize(custom ? labelTextPx : 24f);
                        labelPaint.setTextAlign(Paint.Align.CENTER);
                        float tw = labelPaint.measureText(text);
                        if (x - tw / 2f >= 2f && x + tw / 2f <= w - 2f)
                            c.drawText(text, x, h * 0.95f, labelPaint);
                    }
                } else {
                    tp.setColor(0xFF888888); tp.setStrokeWidth(2);
                    if (max >= 30) {
                    // fine ruler: longer tick every 5th/10th step for readability
                    float half = (i % 10 == 0) ? h * 0.26f : ((i % 5 == 0) ? h * 0.21f : h * 0.17f);
                    c.drawLine(x, h * 0.5f - half, x, h * 0.5f + half, tp);
                    } else {
                        c.drawLine(x, h * 0.30f, x, h * 0.70f, tp);
                    }
                }
            }
            tp.setColor(0xFFFFC107); tp.setStrokeWidth(5);
            c.drawLine(cx, h * 0.10f, cx, h * 0.90f, tp);
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getAction() == MotionEvent.ACTION_DOWN) { downX = e.getX(); downVal = value; if (onStart != null) onStart.run(); return true; }
            if (e.getAction() == MotionEvent.ACTION_MOVE) {
                float step = stepPx();
                int dv = Math.round((downX - e.getX()) / step);
                setValueFromUser(downVal + dv); return true;
            }
            if (e.getAction() == MotionEvent.ACTION_UP) {
                float step = stepPx();
                int idx = value + Math.round((e.getX() - getWidth() / 2f) / step);
                if (Math.abs(e.getX() - downX) < 6) setValueFromUser(idx);
                if (onRelease != null) onRelease.run();
                return true;
            }
            if (e.getAction() == MotionEvent.ACTION_CANCEL) { if (onRelease != null) onRelease.run(); return true; }
            return super.onTouchEvent(e);
        }
    }

    private static class HistogramView extends View {
        int[] hist = new int[64];
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        HistogramView(Context c) { super(c); }
        public void setHist(int[] h) { hist = h; invalidate(); }
        @Override protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            p.setStyle(Paint.Style.FILL); p.setColor(0x66000000); c.drawRect(0, 0, w, h, p);
            int mx = 0; for (int i = 0; i < hist.length; i++) if (hist[i] > mx) mx = hist[i];
            if (mx <= 0) return;
            p.setColor(0xFFFFFFFF);
            float bw = (float) w / hist.length;
            for (int i = 0; i < hist.length; i++) {
                float bh = (float) (h - 8) * hist[i] / mx;
                c.drawRect(i * bw, h - bh, (i + 1) * bw - 1, h, p);
            }
            p.setColor(0xFFBBBBBB); p.setTextSize(20);
            c.drawText("直方图", w - 4 - p.measureText("直方图"), 20, p);
        }
    }

    private void openGallery() {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*");
            startActivity(i);
        } catch (Throwable t) {}
    }

    private void openCameraSettings() {
        // Phase 2 adaptation: the legacy SettingsActivity is not part of the 17-class core set;
        // the Compose settings page is Phase 4. Keep the entry point harmless instead of a missing class.
        toast("设置页将在 Phase 4 提供");
    }

    // ===================== handoff #10 task 2: gallery thumbnail =====================

    private void openLatestThumbnail() {
        Uri uri = latestThumbUri;
        if (uri == null) { openGallery(); return; }
        openGalleryUri(uri);
    }

    protected void openGalleryUri(Uri uri) {
        if (uri == null) { openGallery(); return; }
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            String mime = null;
            try { mime = getContentResolver().getType(uri); } catch (Throwable t) {}
            i.setDataAndType(uri, mime != null ? mime : "image/*");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            i.setPackage("com.miui.gallery");
            try {
                startActivity(i);
            } catch (ActivityNotFoundException missingGallery) {
                ThymeLogger.w(TAG, "THUMB explicit gallery missing, fallback implicit");
                Intent fallback = new Intent(Intent.ACTION_VIEW);
                fallback.setDataAndType(uri, mime != null ? mime : "image/*");
                fallback.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(fallback);
            }
        } catch (Throwable t) {
            ThymeLogger.w(TAG, "THUMB view fail " + t);
            openGallery();
        }
    }

    private void refreshLatestThumbnail() {
        Handler w = worker;
        if (w != null) {
            w.post(new Runnable() { public void run() { queryAndLoadLatestThumbnail(); } });
        } else {
            new Thread(new Runnable() { public void run() { queryAndLoadLatestThumbnail(); } }, "thumb").start();
        }
    }

    /** Minimal TIFF/DNG IFD0 reader for Orientation(274); Android's ExifInterface path is JPEG-centric. */
    private static int readTiffOrientation(InputStream is) {
        try {
            byte[] h = new byte[4096];
            int n = 0, r;
            while (n < h.length && (r = is.read(h, n, h.length - n)) > 0) n += r;
            if (n < 10) return 1;
            boolean little = h[0] == 'I' && h[1] == 'I';
            if (!little && !(h[0] == 'M' && h[1] == 'M')) return 1;
            ByteBuffer bb = ByteBuffer.wrap(h, 0, n);
            bb.order(little ? java.nio.ByteOrder.LITTLE_ENDIAN : java.nio.ByteOrder.BIG_ENDIAN);
            if ((bb.getShort(2) & 0xffff) != 42) return 1;
            int ifd = bb.getInt(4);
            if (ifd < 8 || ifd + 2 > n) return 1;
            int count = bb.getShort(ifd) & 0xffff;
            for (int i = 0; i < count; i++) {
                int e = ifd + 2 + i * 12;
                if (e + 12 > n) break;
                int tag = bb.getShort(e) & 0xffff;
                if (tag == 274) {
                    int type = bb.getShort(e + 2) & 0xffff;
                    int cnt = bb.getInt(e + 4);
                    if (type == 3 && cnt == 1) return bb.getShort(e + 8) & 0xffff;
                    if (type == 4 && cnt == 1) return bb.getInt(e + 8);
                }
            }
        } catch (Throwable ignored) {}
        return 1;
    }

    private static int readUriOrientation(ContentResolver cr, Uri uri) {
        String mime = null;
        try { mime = cr.getType(uri); } catch (Throwable ignored) {}
        boolean dng = mime != null && mime.toLowerCase(Locale.US).contains("dng");
        InputStream is = null;
        try {
            if (!dng) {
                is = cr.openInputStream(uri);
                if (is != null) {
                    int o = new ExifInterface(is).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
                    return o > 0 ? o : 1;
                }
            }
        } catch (Throwable ignored) {
        } finally { if (is != null) try { is.close(); } catch (Throwable ignored) {} }
        is = null;
        try {
            is = cr.openInputStream(uri);
            return is == null ? 1 : readTiffOrientation(is);
        } catch (Throwable ignored) { return 1; }
        finally { if (is != null) try { is.close(); } catch (Throwable ignored) {} }
    }

    /** Direct BitmapFactory decodes ignore EXIF. MediaStore thumbnails may already be upright; for
     *  90/270 rotations their aspect exposes that, so only an unrotated sideways bitmap is turned.
     *  This avoids double rotation for EXIF6 portrait JPEGs and leaves EXIF1 landscape untouched. */
    private Bitmap orientBitmapIfNeeded(Bitmap src, int exifOri, boolean rawDecoded, String source) {
        if (src == null || exifOri <= 1) return src;
        int w = src.getWidth(), h = src.getHeight();
        boolean turn = false;
        if (exifOri == 6 || exifOri == 8) turn = rawDecoded || w > h;
        else if (exifOri == 2 || exifOri == 3 || exifOri == 4 || exifOri == 5 || exifOri == 7) turn = rawDecoded;
        if (!turn) {
            ThymeLogger.i(TAG, "THUMB orient source=" + source + " exif=" + exifOri + " size=" + w + "x" + h + " action=already_upright");
            return src;
        }
        Matrix m = new Matrix();
        if (exifOri == 6) m.postRotate(90f);
        else if (exifOri == 8) m.postRotate(270f);
        else if (exifOri == 3) m.postRotate(180f);
        else if (exifOri == 2) m.postScale(-1f, 1f);
        else if (exifOri == 4) m.postScale(1f, -1f);
        else if (exifOri == 5) { m.postRotate(90f); m.postScale(-1f, 1f); }
        else if (exifOri == 7) { m.postRotate(270f); m.postScale(-1f, 1f); }
        else return src;
        try {
            Bitmap out = Bitmap.createBitmap(src, 0, 0, w, h, m, true);
            ThymeLogger.i(TAG, "THUMB orient source=" + source + " exif=" + exifOri + " size=" + w + "x" + h + " action=rotated size=" + out.getWidth() + "x" + out.getHeight());
            return out;
        } catch (Throwable t) {
            ThymeLogger.w(TAG, "THUMB orient fail source=" + source + " exif=" + exifOri + " " + t);
            return src;
        }
    }

    private Bitmap decodeSampledFromUri(ContentResolver cr, Uri uri, int req) {
        InputStream is = null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            is = cr.openInputStream(uri);
            if (is == null) return null;
            BitmapFactory.decodeStream(is, null, bounds);
            try { is.close(); } catch (Throwable t) {}
            is = null;
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            int sample = 1;
            while ((bounds.outWidth / sample) > req || (bounds.outHeight / sample) > req) sample *= 2;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            is = cr.openInputStream(uri);
            if (is == null) return null;
            return BitmapFactory.decodeStream(is, null, o);
        } catch (Throwable t) {
            return null;
        } finally {
            if (is != null) { try { is.close(); } catch (Throwable t) {} }
        }
    }

    private void queryAndLoadLatestThumbnail() {
        final int seq = ++thumbReqSeq;
        final ContentResolver cr = getContentResolver();
        Uri uri = null;
        Bitmap bmp = null;
        Cursor c = null;
        try {
            if (android.os.Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED) {
                return;
            }
            c = cr.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    new String[]{MediaStore.Images.Media._ID}, null, null,
                    MediaStore.Images.Media.DATE_ADDED + " DESC, " + MediaStore.Images.Media._ID + " DESC");
            if (c != null && c.moveToFirst()) {
                uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getLong(0));
            }
        } catch (Throwable t) {
            ThymeLogger.w(TAG, "THUMB query fail " + t);
        } finally {
            if (c != null) { try { c.close(); } catch (Throwable t) {} }
        }
        if (uri != null) {
            boolean fromProvider = false;
            try { bmp = cr.loadThumbnail(uri, new Size(256, 256), null); fromProvider = bmp != null; } catch (Throwable t) { ThymeLogger.w(TAG, "THUMB loadThumbnail fallback: " + t); }
            if (bmp == null) bmp = decodeSampledFromUri(cr, uri, 256);
            if (bmp != null) {
                int exifOri = readUriOrientation(cr, uri);
                String mime = null; try { mime = cr.getType(uri); } catch (Throwable ignored) {}
                ThymeLogger.i(TAG, "THUMB decode source=" + (fromProvider ? "provider" : "fallback") + " mime=" + mime + " exif=" + exifOri + " before=" + bmp.getWidth() + "x" + bmp.getHeight());
                bmp = orientBitmapIfNeeded(bmp, exifOri, !fromProvider, fromProvider ? "provider" : "fallback");
            }
        }
        final Uri furi = uri;
        final Bitmap fbmp = bmp;
        if (furi == null && fbmp == null) return;
        runOnUiThread(new Runnable() {
            public void run() {
                if (seq != thumbReqSeq) return;
                if (furi != null) latestThumbUri = furi;
                if (fbmp != null && thumb != null) {
                    thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    thumb.setImageBitmap(fbmp);
                    ThymeLogger.i(TAG, "THUMB updated seq=" + seq + " uri=" + furi);
                }
            }
        });
    }

    private static final float[] SRGB_LINEAR_LUT = buildSrgbLinearLut();
    private static float[] buildSrgbLinearLut() {
        float[] lut = new float[1024];
        for (int i = 0; i < lut.length; i++) {
            float v = i / (4f * 255f);
            lut[i] = v <= 0.04045f ? v / 12.92f : (float) Math.pow((v + 0.055f) / 1.055f, 2.4f);
        }
        return lut;
    }
    private static float srgbLinear(float y) {
        int i = Math.round(y * 4f);
        if (i < 0) i = 0; else if (i > 1023) i = 1023;
        return SRGB_LINEAR_LUT[i];
    }

    static String normalizeFocusPeakingMode(String value) {
        if ("mf".equals(value) || "always".equals(value)) return value;
        return "off";
    }

    static int normalizeZebraThreshold(int value) {
        return value == 90 || value == 98 ? value : 95;
    }

    static String normalizePeakingColor(String value) {
        if ("amber".equals(value)) return "yellow";
        if ("red".equals(value) || "green".equals(value) || "yellow".equals(value) || "white".equals(value)) return value;
        return "red";
    }

    static String normalizePeakingSensitivity(String value) {
        if ("low".equals(value) || "high".equals(value)) return value;
        return "medium";
    }

    private int peakingArgb() {
        String c = peakingColor;
        if ("green".equals(c)) return 0xD900E676;
        if ("yellow".equals(c)) return 0xD9FFD600;
        if ("white".equals(c)) return 0xE6FFFFFF;
        return 0xE6FF3B30; // red is the v0.9.8 default
    }

    /** NMS gradient magnitude gates: low sensitivity = stricter/higher threshold. */
    private float peakingThreshold() {
        String s = peakingSensitivity;
        if ("low".equals(s)) return 560f;
        if ("high".equals(s)) return 320f;
        return 430f;
    }

    /** Threshold in integer 8-bit luma units for Y'/255 >= 90/95/98%. */
    private int zebraThresholdY() {
        int p = normalizeZebraThreshold(zebraThreshold);
        return p == 90 ? 230 : p == 98 ? 250 : 243;
    }

    /**
     * Classic false-color exposure bands on 8-bit display luma mapped to IRE 0..100%.
     * Only reference bands are tinted; gaps stay transparent so the real preview remains readable.
     */
    private static int[] buildFalseColorLut() {
        int[] lut = new int[256];
        for (int y = 0; y < 256; y++) {
            float ire = y * 100f / 255f;
            int argb = 0;
            if (ire < 5f) argb = 0xC86A3FD1;                  // deep violet: crushed blacks
            else if (ire < 18f) argb = 0xB83AA7FF;             // light blue: shadows
            else if (ire >= 38f && ire <= 46f) argb = 0xB82BCB73; // green: near 18% middle gray
            else if (ire >= 54f && ire <= 66f) argb = 0xB8FF91A6; // peach/pink: bright skin reference
            else if (ire >= 80f && ire < 95f) argb = 0xCCFFC928;  // amber: highlights approaching clip
            else if (ire >= 95f) argb = 0xD8FF2D2D;              // red: clipping warning
            lut[y] = argb;
        }
        return lut;
    }
    private static final int[] FALSE_COLOR_LUT = buildFalseColorLut();

    /** MF-only means manual focus has actually been engaged (ruler touch / restored manual F). */
    private boolean shouldDrawPeaking() {
        String mode = focusPeakingMode;
        return "always".equals(mode) || ("mf".equals(mode) && !fAuto);
    }

    private void wakeAssistUi() {
        Runnable r = assistUiWake;
        if (r != null) try { r.run(); } catch (Throwable t) {}
    }

    private void suspendAssistUi() {
        Runnable r = assistUiSuspend;
        if (r != null) try { r.run(); } catch (Throwable t) {}
    }

    /** Independent exposure-monitor switches. No Camera2 request or output Surface is changed. */
    protected void configureFalseColor(boolean on, String reason) {
        falseColorEnabled = on;
        prefs.edit().putBoolean(ThymeSettings.PREF_FALSE_COLOR, on).apply();
        lastMonitorMetricAt = 0L;
        ThymeLogger.i(TAG, "MONITOR_CONFIG falseColorEnabled=" + on + " reason=" + reason
                + " zebraEffective=" + (zebraEnabled && !on) + " peakingRetained=" + shouldDrawPeaking());
        refreshAssistState("false_color_" + reason);
    }

    protected void configureWaveformMode(String mode, String reason) {
        waveformMode = ThymeSettings.normalizeWaveformMode(mode);
        prefs.edit().putString(ThymeSettings.PREF_WAVEFORM_MODE, waveformMode).apply();
        lastMonitorMetricAt = 0L;
        ThymeLogger.i(TAG, "MONITOR_CONFIG waveformMode=" + waveformMode + " reason=" + reason
                + " histMode=" + histMode + " source=shared_288x384_luma display=top_card_96x40 ticks=0,25,50,75,100");
    }

    protected void configureCropAspect(String aspect, String reason) {
        cropAspect = ThymeSettings.normalizeCropAspect(aspect);
        prefs.edit().putString(ThymeSettings.PREF_CROP_ASPECT, cropAspect).apply();
        int[] c = ThymeDngWriter.userCropPixels(cropAspect);
        ThymeLogger.i(TAG, "CROP_CONFIG aspect=" + cropAspect + " reason=" + reason
                + " userCrop=" + (c == null ? "omitted" : Arrays.toString(c))
                + " tag=" + (c == null ? "absent" : "0xC7B5_RATIONAL4") + " rawPixelsUnchanged=true previewJpegFullFrame=true");
        if (overlay != null) overlay.invalidate();
    }

    protected void recordFalseColorDraw(long ns) {
        float ms = ns / 1000000f;
        falseColorDrawMsLast = ms;
        falseColorDrawMsAvg = falseColorDrawFrames == 0 ? ms : falseColorDrawMsAvg * 0.85f + ms * 0.15f;
        falseColorDrawFrames++;
    }

    protected void recordWaveformDraw(double ms) {
        if (!Double.isFinite(ms) || ms < 0.0 || ms > 1000.0) return;
        float v = (float) ms;
        waveformDrawMsLast = v;
        waveformDrawMsAvg = waveformDrawFrames == 0 ? v : waveformDrawMsAvg * 0.85f + v * 0.15f;
        waveformDrawFrames++;
    }

    /** UI-thread state refresh after a setting or manual/auto focus transition. */
    void refreshAssistState(String reason) {
        boolean active = shouldDrawPeaking();
        if (active != peakingEnabled) {
            peakingEnabled = active;
            ThymeLogger.i(TAG, "ASSIST_STATE reason=" + reason + " mode=" + focusPeakingMode + " fAuto=" + fAuto
                    + " peakingActive=" + active + " color=" + peakingColor + " sensitivity=" + peakingSensitivity);
        }
        if (!active && !zebraEnabled && !falseColorEnabled) {
            if (overlay != null) overlay.analysisBitmap = null;
            suspendAssistUi();
        } else {
            wakeAssistUi();
        }
        refreshDrawerState();
        if (overlay != null) overlay.invalidate();
    }

    private void transitionAssistLoop(boolean run, String state) {
        String desired = run ? ("running:" + state) : ("stopped:" + state);
        if (desired.equals(assistLoopState)) return;
        boolean was = assistLoopRunning;
        assistLoopState = desired;
        assistLoopRunning = run;
        analyzerLastStopReason = run ? "" : state;
        if (run) {
            assistLoopStarts++;
            if (!was) {
                lastAssistMetricAt = SystemClock.uptimeMillis();
                lastAssistMetricFrames = analyzerFrames;
                lastAssistMetricPreview = previewResultFrames;
            }
            wakeAssistUi();
        }
        else {
            assistLoopStops++;
            analyzerLastStopReason = state;
            suspendAssistUi();
        }
        ThymeLogger.i(TAG, "ASSIST_LOOP " + (run ? "start" : "stop") + " reason=" + state + " was=" + was
                + " mode=" + focusPeakingMode + " peakingActive=" + peakingEnabled + " zebra=" + zebraEnabled
                + " starts=" + assistLoopStarts + " stops=" + assistLoopStops);
    }

    private void stopAssistLoopImmediate(String reason) {
        transitionAssistLoop(false, reason);
        if (overlay != null) overlay.analysisBitmap = null;
        suspendAssistUi();
    }

    private void togglePeaking() {
        String next = "off".equals(focusPeakingMode) ? "mf" : "mf".equals(focusPeakingMode) ? "always" : "off";
        focusPeakingMode = next;
        prefs.edit().putString(ThymeSettings.PREF_FOCUS_PEAKING, next).apply();
        refreshAssistState("native_cycle");
    }

    private void toggleZebra() {
        zebraEnabled = !zebraEnabled;
        prefs.edit().putBoolean(ThymeSettings.PREF_ZEBRA, zebraEnabled).apply();
        refreshAssistState("native_toggle");
    }

    // ===================== v0.9.9: manual WB, grey-card correction, locks and independent AE =====================

    private static String asnText(double r, double g, double b) {
        return String.format(Locale.US, "%.6f,%.6f,%.6f", g / r, 1.0, g / b);
    }

    /** Auto / manual calibrated temperature+tint / locked grey-card gains. Applied to preview AND still requests. */
    protected void configureWb(String mode, int kelvin, int tint) {
        if (busy || b2Active || captureCallActive || aebActive || focusBracketActive || rawStackActive || countdownRunning) { toast("拍摄或倒计时进行中，暂不能切换 WB"); return; }
        String normalized = WB_MODE_MANUAL.equals(mode) ? WB_MODE_MANUAL : WB_MODE_AUTO;
        if (WB_MODE_MANUAL.equals(normalized)) {
            wbTempK = Math.max(ThymeWbCalib.MIN_K, Math.min(ThymeWbCalib.MAX_K, kelvin));
            wbTint = Math.max(ThymeWbCalib.MIN_TINT, Math.min(ThymeWbCalib.MAX_TINT, tint));
            wbIdx = Math.max(0, Math.min(WB_PRESETS.length - 1, (wbTempK - 2000) / 100));
            wbMode = WB_MODE_MANUAL; wbAuto = false; awbLocked = false;
        } else {
            wbMode = WB_MODE_AUTO; wbAuto = true; awbLocked = false;
        }
        double[] g = WB_MODE_MANUAL.equals(wbMode) ? ThymeWbCalib.gainsFor(wbTempK, wbTint) : new double[]{1.0, 1.0, 1.0};
        double[] xyz = ThymeWbCalib.gainsFor(wbTempK, wbTint);
        lastWbLog = WB_MODE_MANUAL.equals(wbMode)
                ? String.format(Locale.US, "mode=manual kelvin=%d tint=%d gains=%.6f,1.000000,%.6f asShotNeutral=%.6f,1.000000,%.6f model=ColorMatrix_D65_LightA_mired", wbTempK, wbTint, g[0], g[2], 1.0 / g[0], 1.0 / g[2])
                : "mode=auto lock=false source=vendor_AWB";
        prefs.edit().putString("wb_mode", wbMode).putInt("wb_temp_k", wbTempK).putInt("wb_tint", wbTint)
                .putInt(ThymeSettings.STATE_WB_IDX, wbIdx).putBoolean(ThymeSettings.STATE_WB_AUTO, wbAuto).apply();
        ThymeLogger.event("WB_CONFIG", lastWbLog + (WB_MODE_MANUAL.equals(wbMode) ? " | " + ThymeWbCalib.summary(wbTempK, wbTint) : ""));
        if (wbText != null) wbText.setText(WB_MODE_MANUAL.equals(wbMode) ? (wbTempK + "K") : "AUTO");
        saveCameraState(); updateMasterButton(); logParameterChange(true); applyPreviewEvNow();
        toast(WB_MODE_MANUAL.equals(wbMode) ? String.format(Locale.US, "手动 WB · %dK · 色调 %+d（%s）", wbTempK, wbTint, wbTint > 0 ? "偏洋红" : wbTint < 0 ? "偏绿" : "中性") : "白平衡 · 自动");
    }

    /** Independent one-key CONTROL_AWB_LOCK. Manual WB already fixes gains, so AWB-L is explicitly N/A there. */
    protected void setAwbLockMode(boolean on) {
        if (busy || b2Active || captureCallActive || focusBracketActive || rawStackActive) { toast("拍摄中，暂不能切换 AWB-L"); return; }
        if (!WB_MODE_AUTO.equals(wbMode)) {
            ThymeLogger.event("AWB_LOCK", "rejected reason=manual_wb_already_fixed mode=" + wbMode);
            toast("手动 WB 已固定线性增益，AWB-L 不适用"); return;
        }
        if (!awbLockAvailable) { ThymeLogger.event("AWB_LOCK", "rejected reason=hardware_unavailable"); toast("本机不支持 AWB 锁定"); return; }
        awbLocked = on;
        ThymeLogger.event("AWB_LOCK", "request=" + on + " available=true mode=" + wbMode + " lastGains=" + String.format(Locale.US, "%.6f,1,%.6f", lastResultGainR, lastResultGainB));
        toast(on ? "AWB-L 已锁定 · 自动 WB 增益保持" : "AWB-L 已解锁 · 恢复自动白平衡");
        applyPreviewEvNow();
    }

    /** User-selected neutral patch from the visible preview; coordinates normalized to the 3:4 viewfinder. */
    protected void captureGrayProbeAt(float nx, float ny) {
        if (busy || b2Active || captureCallActive || countdownRunning || !activityResumed || previewView == null) { toast("当前无法灰卡点测"); return; }
        if (nx < 0f || nx > 1f || ny < 0f || ny > 1f) { toast("请点击取景画面内的中性灰/白区域"); return; }
        int target = ThymeSettings.normalizeGrayFrames(grayFrames);
        int zone = ThymeSettings.normalizeGrayZonePct(grayZonePct);
        synchronized (grayProbeLock) {
            grayProbeNx = nx; grayProbeNy = ny;
            grayFramesTarget = target; grayFramesDone = 0; grayCollected = 0;
            grayLastFrameSeq = -1L; grayStartedAt = SystemClock.elapsedRealtime();
            grayValidTotal = 0L; grayTotalPixels = 0L;
            grayBaseR = lastResultGainR > 0.01f ? lastResultGainR : 1.0;
            grayBaseGe = lastResultGainGe > 0.01f ? lastResultGainGe : 1.0;
            grayBaseGo = lastResultGainGo > 0.01f ? lastResultGainGo : grayBaseGe;
            grayBaseB = lastResultGainB > 0.01f ? lastResultGainB : 1.0;
            grayProbePending = true;
        }
        ThymeLogger.event("WB_GRAY", String.format(Locale.US, "arm nx=%.4f ny=%.4f frames=%d zone=%d%% buffer=%dx%d baseGains=%.6f,%.6f,%.6f,%.6f",
                nx, ny, target, zone, PREVIEW_AN_SW, PREVIEW_AN_SH, grayBaseR, grayBaseGe, grayBaseGo, grayBaseB));
        toast("灰卡采样 0/" + target + " · 保持取景稳定…");
    }

    protected void cancelGrayProbe() {
        synchronized (grayProbeLock) {
            if (grayProbePending) { grayProbePending = false; grayFramesDone = grayCollected; ThymeLogger.event("WB_GRAY", "cancelled frames=" + grayCollected + "/" + grayFramesTarget); }
        }
    }

    private static double srgbDecode(float v) {
        double s = Math.max(0.0, Math.min(1.0, v));
        return s <= 0.04045 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
    }

    private static double grayStd(double[] v, int n) {
        if (n <= 1) return 0.0;
        double sum = 0.0; for (int i = 0; i < n; i++) sum += v[i];
        double mean = sum / n, sq = 0.0;
        for (int i = 0; i < n; i++) { double d = v[i] - mean; sq += d * d; }
        return Math.sqrt(sq / n);
    }

    private static double grayMedian(double[] v, int n) {
        double[] c = java.util.Arrays.copyOf(v, n); java.util.Arrays.sort(c);
        return (n & 1) == 1 ? c[n / 2] : 0.5 * (c[n / 2 - 1] + c[n / 2]);
    }

    private static double grayMedianInt(int[] v, int n) {
        java.util.Arrays.sort(v, 0, n);
        return (n & 1) == 1 ? v[n / 2] : 0.5 * (v[n / 2 - 1] + v[n / 2]);
    }

    private static String grayReasonText(String reason) {
        if ("low_valid_ratio".equals(reason) || "too_dark".equals(reason)) return "灰卡区域有效像素不足（过曝或过暗），未修改白平衡";
        if ("timeout".equals(reason)) return "灰卡采样超时，未修改白平衡";
        if ("paused".equals(reason) || "camera_reconfigure".equals(reason) || "interrupted".equals(reason)) return "灰卡采样被中断，未修改白平衡";
        return "灰卡采样失败，未修改白平衡";
    }

    /** Must hold grayProbeLock. Old WB fields and prefs remain untouched on every rejection path. */
    private void rejectGrayProbeLocked(final String reason, double validRatio) {
        if (!grayProbePending) return;
        grayProbePending = false;
        final int collected = grayCollected, target = grayFramesTarget, zone = grayZonePct;
        final int seq = ++grayProbeSeq;
        grayFramesDone = collected;
        grayProbeJson = String.format(Locale.US, "{\"seq\":%d,\"status\":\"rejected\",\"reason\":\"%s\",\"frames\":%d,\"framesTarget\":%d,\"zone\":%d,\"validRatio\":%.6f,\"oldWB\":\"unchanged\"}",
                seq, reason, collected, target, zone, validRatio);
        ThymeLogger.event("GRAY_CARD_SAMPLE", String.format(Locale.US, "status=rejected seq=%d frames=%d/%d zone=%d validRatio=%.6f reason=%s oldWB=unchanged",
                seq, collected, target, zone, validRatio, reason));
        runOnUiThread(new Runnable() { public void run() { toast(grayReasonText(reason)); } });
    }

    private void abortGrayProbe(String reason) {
        synchronized (grayProbeLock) {
            if (!grayProbePending) return;
            double ratio = grayTotalPixels > 0L ? (double) grayValidTotal / (double) grayTotalPixels : 0.0;
            rejectGrayProbeLocked(reason, ratio);
        }
    }

    /** Runs on the shared preview sampler. Each accepted frame contributes one median RGB sample. */
    private void finishGrayProbe(float nx, float ny) {
        final int GRAY_SAMPLE_TIMEOUT_MS = 2600;
        boolean finalOk = false;
        synchronized (grayProbeLock) {
            if (!grayProbePending) return;
            long now = SystemClock.elapsedRealtime();
            long frameSeq = lastFrameNumber >= 0L ? lastFrameNumber : previewResultFrames;
            if (now - grayStartedAt > GRAY_SAMPLE_TIMEOUT_MS) {
                double ratio = grayTotalPixels > 0L ? (double) grayValidTotal / (double) grayTotalPixels : 0.0;
                rejectGrayProbeLocked("timeout", ratio);
                return;
            }
            if (frameSeq == grayLastFrameSeq) return;
            grayLastFrameSeq = frameSeq;
            try {
                if (sharedPreviewPixels == null) throw new IllegalStateException("no_shared_buffer");
                int zonePx = Math.max(8, Math.round(PREVIEW_AN_SW * grayZonePct / 100f));
                int cx = Math.round(nx * (PREVIEW_AN_SW - 1)), cy = Math.round(ny * (PREVIEW_AN_SH - 1));
                int x0 = Math.max(0, Math.min(PREVIEW_AN_SW - zonePx, cx - zonePx / 2));
                int y0 = Math.max(0, Math.min(PREVIEW_AN_SH - zonePx, cy - zonePx / 2));
                int total = zonePx * zonePx;
                int[] rr = new int[total], gg = new int[total], bb = new int[total];
                int valid = 0;
                for (int y = y0; y < y0 + zonePx; y++) for (int x = x0; x < x0 + zonePx; x++) {
                    int c = sharedPreviewPixels[y * PREVIEW_AN_SW + x];
                    int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
                    if (Math.max(r, Math.max(g, b)) >= 245 || Math.min(r, Math.min(g, b)) < 15) continue;
                    rr[valid] = r; gg[valid] = g; bb[valid] = b; valid++;
                }
                double ratio = total > 0 ? (double) valid / total : 0.0;
                if (ratio < ThymeExposureController.MIN_VALID_GRAY_RATIO) { rejectGrayProbeLocked("low_valid_ratio", ratio); return; }
                double mr = grayMedianInt(rr, valid), mg = grayMedianInt(gg, valid), mb = grayMedianInt(bb, valid);
                double lr = srgbDecode((float) (mr / 255.0)), lg = srgbDecode((float) (mg / 255.0)), lb = srgbDecode((float) (mb / 255.0));
                if (lg < 0.018) { rejectGrayProbeLocked("too_dark", ratio); return; }
                double oldR = grayBaseR, oldGe = grayBaseGe, oldGo = grayBaseGo, oldB = grayBaseB;
                double oldG = 0.5 * (oldGe + oldGo);
                double gr = Math.max(0.25, Math.min(4.0, oldR * (lg / lr) / oldG));
                double gb = Math.max(0.15, Math.min(6.0, oldB * (lg / lb) / oldG));
                int idx = grayCollected;
                grayFrameGr[idx] = gr; grayFrameGb[idx] = gb;
                grayFrameR[idx] = mr; grayFrameG[idx] = mg; grayFrameB[idx] = mb;
                grayValidTotal += valid; grayTotalPixels += total;
                grayCollected++;
                grayFramesDone = grayCollected;
                String frameLog = String.format(Locale.US, "GRAY_CARD_FRAME index=%d/%d frameSeq=%d zonePx=%d valid=%d/%d validRatio=%.6f medianRGB=%.2f/%.2f/%.2f perFrameGr=%.6f perFrameGb=%.6f",
                        grayCollected, grayFramesTarget, frameSeq, zonePx, valid, total, ratio, mr, mg, mb, gr, gb);
                ThymeLogger.event("GRAY_CARD_SAMPLE", frameLog);
                if (grayCollected < grayFramesTarget) return;

                int frames = grayCollected, zone = grayZonePct;
                double fr = grayMedian(grayFrameR, frames), fg = grayMedian(grayFrameG, frames), fb = grayMedian(grayFrameB, frames);
                double flr = srgbDecode((float) (fr / 255.0)), flg = srgbDecode((float) (fg / 255.0)), flb = srgbDecode((float) (fb / 255.0));
                float newR = (float) Math.max(0.25, Math.min(4.0, oldR * (flg / flr) / oldG));
                float newB = (float) Math.max(0.15, Math.min(6.0, oldB * (flg / flb) / oldG));
                double finalGr = newR, finalGb = newB;
                double stdGr = grayStd(grayFrameGr, frames), stdGb = grayStd(grayFrameGb, frames);
                double overallRatio = grayTotalPixels > 0L ? (double) grayValidTotal / (double) grayTotalPixels : 0.0;
                wbLockedGainR = newR; wbLockedGainB = newB; wbMode = WB_MODE_LOCKED; wbAuto = false; awbLocked = false;
                grayProbePending = false;
                int seq = ++grayProbeSeq;
                String perGr = Arrays.toString(Arrays.copyOf(grayFrameGr, frames)).replace(" ", "");
                String perGb = Arrays.toString(Arrays.copyOf(grayFrameGb, frames)).replace(" ", "");
                String asn = String.format(Locale.US, "%.6f,1.000000,%.6f", 1.0f / newR, 1.0f / newB);
                grayProbeJson = String.format(Locale.US,
                        "{\"seq\":%d,\"status\":\"ok\",\"nx\":%.4f,\"ny\":%.4f,\"frames\":%d,\"zone\":%d,\"zonePct\":%d,\"validRatio\":%.6f,"
                                + "\"gamma\":[%.3f,%.3f,%.3f],\"linear\":[%.6f,%.6f,%.6f],\"perFrameGr\":%s,\"perFrameGb\":%s,"
                                + "\"finalGr\":%.6f,\"finalGb\":%.6f,\"stdGr\":%.6f,\"stdGb\":%.6f,"
                                + "\"oldGains\":[%.6f,%.6f,%.6f,%.6f],\"newGains\":[%.6f,1.000000,%.6f],\"asShotNeutral\":[%.6f,1.000000,%.6f]}",
                        seq, nx, ny, frames, zone, zone, overallRatio, fr, fg, fb, flr, flg, flb, perGr, perGb,
                        finalGr, finalGb, stdGr, stdGb, oldR, oldGe, oldGo, oldB, newR, newB, 1.0f / newR, 1.0f / newB);
                lastWbLog = String.format(Locale.US, "mode=locked_grey frames=%d zone=%d validRatio=%.6f finalMedianRGB=%.2f/%.2f/%.2f finalGains=%.6f,1.000000,%.6f oldGains=%.6f,%.6f,%.6f asShotNeutral=%s",
                        frames, zone, overallRatio, fr, fg, fb, newR, newB, oldR, oldG, oldB, asn);
                prefs.edit().putString("wb_mode", wbMode).putFloat("wb_locked_gain_r", newR).putFloat("wb_locked_gain_b", newB).putBoolean(ThymeSettings.STATE_WB_AUTO, false).apply();
                ThymeLogger.event("GRAY_CARD_SAMPLE", String.format(Locale.US,
                        "status=ok seq=%d frames=%d zone=%d validRatio=%.6f perFrameGr=%s perFrameGb=%s finalGr=%.6f finalGb=%.6f stdGr=%.6f stdGb=%.6f oldGains=%.6f,%.6f,%.6f newGains=%.6f,1.000000,%.6f asShotNeutral=%s",
                        seq, frames, zone, overallRatio, perGr, perGb, finalGr, finalGb, stdGr, stdGb, oldR, oldG, oldB, newR, newB, asn));
                finalOk = true;
            } catch (Throwable t) {
                rejectGrayProbeLocked("interrupted", 0.0);
                ThymeLogger.w(TAG, "GRAY_CARD_SAMPLE_FAIL " + t);
                return;
            }
        }
        if (finalOk) {
            final float finalR = wbLockedGainR, finalB = wbLockedGainB;
            runOnUiThread(new Runnable() { public void run() {
                if (wbText != null) wbText.setText("GREY");
                saveCameraState(); updateMasterButton(); logParameterChange(true); applyPreviewEvNow();
                toast(String.format(Locale.US, "灰卡锁定 · %d帧中值 · 新增益 R%.3f / G1 / B%.3f", grayFramesTarget, finalR, finalB));
            }});
        }
    }

    /** Stand-alone AE-L (CONTROL_AE_LOCK). AE is OFF for manual ISO or shutter, so fail clearly instead of pretending. */
    protected void setAeLockMode(boolean on) {
        if (on && (focusBracketActive || rawStackActive)) { toast("拍摄序列进行中，AE-L 暂不可用"); ThymeLogger.event("AE_LOCK", "rejected reason=focus_bracket_or_raw_stack_active"); return; }
        if (on && aebActive) { toast("AEB 进行中，AE-L 暂不可用"); ThymeLogger.event("AE_LOCK", "rejected reason=aeb_active"); return; }
        if (on && (manualIso > 0 || manualShutterNs > 0)) {
            ThymeLogger.event("AE_LOCK", "rejected reason=manual_exposure_ae_off iso=" + manualIso + " shutterNs=" + manualShutterNs);
            toast(manualIso > 0 && manualShutterNs > 0 ? "全手动曝光下 AE 已关闭，AE-L 不适用" : "ISO 或快门手动时 AE 已关闭，AE-L 不适用"); return;
        }
        if (on && !aeLockAvailable) { ThymeLogger.event("AE_LOCK", "rejected reason=hardware_unavailable"); toast("本机不支持 AE 锁定"); return; }
        aeLocked = on;
        ThymeLogger.event("AE_LOCK", "request=" + on + " available=" + aeLockAvailable + " lastIso=" + lastAutoIso + " lastExpNs=" + lastPreviewActualExpNs);
        toast(on ? "AE-L 已锁定 · 曝光保持" : "AE-L 已解锁 · 恢复自动曝光");
        applyPreviewEvNow();
    }

    /** Toggle independent metering rectangle. Hardware probe: MAX_REGIONS_AE>=1 is required. */
    protected void configureIndependentAe(boolean enabled, float nx, float ny) {
        if (enabled && (focusBracketActive || rawStackActive)) { toast("拍摄序列进行中，暂不能切换测光"); return; }
        if (enabled && maxRegionsAe < 1) {
            independentAeEnabled = false; ThymeLogger.event("AE_METER", "rejected reason=max_regions_ae=" + maxRegionsAe);
            toast("硬件不支持独立 AE 区域（MAX_REGIONS_AE=" + maxRegionsAe + "）"); return;
        }
        independentAeEnabled = enabled;
        if (enabled) { independentAeNx = Math.max(0f, Math.min(1f, nx)); independentAeNy = Math.max(0f, Math.min(1f, ny)); }
        MeteringRectangle mr = independentAeEnabled ? sensorRegion(independentAeNx, independentAeNy, 0.05f, MeteringRectangle.METERING_WEIGHT_MAX) : null;
        ThymeLogger.event("AE_METER", "independent=" + enabled + " maxRegionsAE=" + maxRegionsAe + " nx=" + independentAeNx + " ny=" + independentAeNy + (mr == null ? "" : " region=" + mr.getRect().toShortString() + " weight=1000"));
        toast(enabled ? "独立测光开启 · 点击或拖动预览移动测光框（不移动对焦）" : "独立测光关闭 · 恢复顶部测光模式");
        applyPreviewEvNow();
    }

    protected void updateIndependentAe(float nx, float ny) {
        if (!independentAeEnabled) return;
        independentAeNx = Math.max(0f, Math.min(1f, nx)); independentAeNy = Math.max(0f, Math.min(1f, ny));
        schedulePreviewUpdate(false);
    }

    protected void commitIndependentAe() {
        if (!independentAeEnabled) return;
        MeteringRectangle mr = sensorRegion(independentAeNx, independentAeNy, 0.05f, MeteringRectangle.METERING_WEIGHT_MAX);
        ThymeLogger.event("AE_METER", String.format(Locale.US, "point nx=%.4f ny=%.4f region=%s weight=1000", independentAeNx, independentAeNy, mr.getRect().toShortString()));
        applyPreviewEvNow();
    }

    // ===================== v0.9.9: C1/C2/C3 persistent presets and strict JSON backup =====================

    private JSONObject currentPresetParams() throws JSONException {
        JSONObject p = new JSONObject();
        p.put("iso", manualIso); p.put("shutterNs", manualShutterNs); p.put("evIndex", evCompIndex);
        p.put("focusAuto", fAuto); p.put("focusDiopter", (double) fDiopter);
        p.put("wbMode", wbMode); p.put("wbKelvin", wbTempK); p.put("wbTint", wbTint);
        p.put("wbLockedR", (double) wbLockedGainR); p.put("wbLockedB", (double) wbLockedGainB);
        p.put("timerSec", countdownSec); p.put("aebCount", aebShotCount); p.put("aebStepTenths", aebStepTenths);
        p.put("lsc", prefs.getBoolean(ThymeSettings.PREF_LSC_ENABLED, false));
        p.put("sof3", prefs.getBoolean(ThymeSettings.PREF_DNG_LOSSLESS_ENABLED, false));
        p.put("focusPeakingMode", focusPeakingMode); p.put("peakingColor", peakingColor); p.put("peakingSensitivity", peakingSensitivity);
        p.put("zebra", zebraEnabled); p.put("zebraThreshold", zebraThreshold);
        p.put("level", prefs.getBoolean(ThymeSettings.PREF_LEVEL_ENABLED, false)); p.put("histMode", histMode); p.put("hapticGear", hapticGear);
        p.put("falseColorEnabled", falseColorEnabled); p.put("waveformMode", waveformMode); p.put("cropAspect", cropAspect);
        p.put("minShutter", minShutter); p.put("ettrEnabled", ettrEnabled); p.put("handshakeWarningEnabled", handshakeWarningEnabled);
        p.put("grayFrames", grayFrames); p.put("grayZonePct", grayZonePct);
        p.put("previewLook", previewLook); p.put("dngLookMetadataEnabled", dngLookMetadataEnabled); p.put("autoQuickReview", autoQuickReview);
        p.put("lookIntensity", ThymeSettings.normalizeLookIntensity(lookIntensity)); p.put("lookBakeJpeg", lookBakeJpeg);
        p.put("activeLutId", activeLutId == null ? "" : activeLutId);
        p.put("focusBracketShots", focusBracketShots); p.put("focusBracketStep", (double) focusBracketStep); p.put("focusBracketDirection", focusBracketDirection);
        p.put("rawComputeMode", rawComputeMode); p.put("rawStackFrames", rawStackFrames);
        p.put("rawMonoFilter", ThymeSettings.normalizeRawMonoFilter(rawMonoFilter));
        p.put("outputMode", outputMode);
        p.put("grainStrength", ThymeSettings.normalizeGrainStrength(grainStrength));
        p.put("grainSize", ThymeSettings.normalizeGrainSize(grainSize));
        p.put("grainBakeJpeg", grainBakeJpeg);
        p.put("halationStrength", ThymeSettings.normalizeHalationStrength(halationStrength));
        p.put("halationBakeJpeg", halationBakeJpeg);
        return p;
    }

    private static String presetResult(boolean ok, String slot, String message) {
        try { JSONObject o = new JSONObject(); o.put("ok", ok); if (slot != null) o.put("slot", slot); o.put("message", message == null ? "" : message); return o.toString(); }
        catch (Throwable t) { return "{\"ok\":false,\"message\":\"json_error\"}"; }
    }

    protected String savePresetSlot(String slot, String name) {
        try {
            if (busy || b2Active || captureCallActive || countdownRunning || aebActive || focusBracketActive || rawStackActive) return presetResult(false, slot, "拍摄进行中，暂不能保存预设");
            String n = ThymePresets.validateName(name);
            JSONObject obj = new JSONObject(); obj.put("name", n); obj.put("params", currentPresetParams());
            JSONObject clean = ThymePresets.saveSlot(prefs, slot, obj);
            ThymeLogger.event("PRESET", "SAVE slot=" + slot + " name=" + n + " params=" + clean.getJSONObject("params").toString());
            return presetResult(true, slot, "已保存 " + slot + (n.isEmpty() ? "" : " · " + n));
        } catch (Throwable t) { return presetResult(false, slot, "保存失败：" + t.getMessage()); }
    }

    protected String resetPresetSlot(String slot) {
        if (!Arrays.asList(ThymePresets.SLOTS).contains(slot)) return presetResult(false, slot, "未知槽位");
        ThymePresets.resetSlot(prefs, slot);
        ThymeLogger.event("PRESET", "RESET slot=" + slot + " stored=false");
        return presetResult(true, slot, slot + " 已重置为空");
    }

    /** Apply every persisted snapshot parameter atomically in memory/prefs; privacy EXIF keys and locks are never touched. */
    protected String applyPresetSlot(String slot) {
        try {
            if (busy || b2Active || captureCallActive || countdownRunning || aebActive || focusBracketActive || focusBracketArmed || rawStackActive) return presetResult(false, slot, "拍摄或序列待命中，暂不能应用预设");
            JSONObject obj = ThymePresets.loadSlot(prefs, slot);
            JSONObject p = obj.getJSONObject("params");
            long iso = p.getLong("iso");
            if (iso != 0) {
                int found = -1; for (int i = 0; i < isoPresets.length; i++) if (isoPresets[i] == iso) { found = i; break; }
                if (found < 0) return presetResult(false, slot, "ISO 不在本机可用档位");
                isoIdx = found; manualIso = (int) iso;
            } else { manualIso = 0; }
            long s = p.getLong("shutterNs");
            if (s != 0) { int found = -1; for (int i = 0; i < SHUTTER_PRESETS_NS.length; i++) if (SHUTTER_PRESETS_NS[i] == s) { found = i; break; } if (found < 0) return presetResult(false, slot, "快门档位无效"); shutterIdx = found; manualShutterNs = s; }
            else manualShutterNs = 0L;
            evCompIndex = Math.max(aeCompMin, Math.min(aeCompMax, p.getInt("evIndex"))); ev = (int) Math.round(evCompIndex * aeCompStep);
            fAuto = p.getBoolean("focusAuto"); fSlider = diopterToSlider((float) p.getDouble("focusDiopter")); fDiopter = sliderToDiopter(fSlider);
            wbTempK = p.getInt("wbKelvin"); wbTint = p.getInt("wbTint"); wbLockedGainR = (float) p.getDouble("wbLockedR"); wbLockedGainB = (float) p.getDouble("wbLockedB");
            wbMode = p.getString("wbMode"); wbAuto = WB_MODE_AUTO.equals(wbMode); awbLocked = false; aeLocked = false; independentAeEnabled = false;
            wbIdx = Math.max(0, Math.min(WB_PRESETS.length - 1, (wbTempK - 2000) / 100));
            countdownSec = p.getInt("timerSec"); aebShotCount = p.getInt("aebCount"); aebStepTenths = p.getInt("aebStepTenths"); aebStepEv = Math.max(1, aebStepTenths / 10); aebArmed = false; aebEtaSec = 0L;
            boolean lsc = p.getBoolean("lsc"), sof3 = p.getBoolean("sof3"), zebra = p.getBoolean("zebra"), level = p.getBoolean("level");
            focusPeakingMode = normalizeFocusPeakingMode(p.getString("focusPeakingMode")); peakingColor = normalizePeakingColor(p.getString("peakingColor")); peakingSensitivity = normalizePeakingSensitivity(p.getString("peakingSensitivity"));
            zebraEnabled = zebra; zebraThreshold = normalizeZebraThreshold(p.getInt("zebraThreshold")); histMode = p.getInt("histMode"); setHapticGear(p.getInt("hapticGear"));
            // Optional additive fields: old schemaVersion=1 slots were already normalized by validateParams.
            boolean presetFalseColor = p.optBoolean("falseColorEnabled", false);
            String presetWaveform = ThymeSettings.normalizeWaveformMode(p.optString("waveformMode", ThymeSettings.WAVEFORM_OFF));
            String presetCrop = ThymeSettings.normalizeCropAspect(p.optString("cropAspect", ThymeSettings.CROP_43));
            String presetMinShutter = ThymeSettings.normalizeMinShutter(p.optString("minShutter", ThymeSettings.MIN_SHUTTER_OFF));
            boolean presetEttr = p.optBoolean("ettrEnabled", false);
            boolean presetHandshake = p.optBoolean("handshakeWarningEnabled", false);
            int presetGrayFrames = ThymeSettings.normalizeGrayFrames(p.optInt("grayFrames", 5));
            int presetGrayZone = ThymeSettings.normalizeGrayZonePct(p.optInt("grayZonePct", 16));
            String presetLook = ThymeSettings.normalizePreviewLook(p.optString("previewLook", ThymeSettings.LOOK_OFF));
            int presetLookIntensity = ThymeSettings.normalizeLookIntensity(p.optInt("lookIntensity", ThymeSettings.DEFAULT_LOOK_INTENSITY));
            boolean presetLookBake = p.optBoolean("lookBakeJpeg", false);
            String presetActiveLut = p.optString("activeLutId", "");
            if (presetActiveLut == null) presetActiveLut = "";
            if (presetActiveLut.isEmpty()) presetActiveLut = activeLutId == null ? "" : activeLutId;
            if (!presetActiveLut.isEmpty() && !lutLibrary.exists(presetActiveLut)) presetActiveLut = "";
            if (ThymeSettings.LOOK_CUSTOM.equals(presetLook)) {
                boolean usable = false;
                if (!presetActiveLut.isEmpty()) {
                    try { usable = lutLibrary.readCube(presetActiveLut) != null; } catch (Throwable ignored) { usable = false; }
                }
                if (!usable) { presetLook = ThymeSettings.LOOK_OFF; presetActiveLut = ""; }
            }
            boolean presetDngMeta = p.optBoolean("dngLookMetadataEnabled", false);
            boolean presetAutoQuickReview = p.optBoolean("autoQuickReview", false);
            int presetFocusBracketShots = ThymeSettings.normalizeFocusBracketShots(p.optInt("focusBracketShots", ThymeSettings.DEFAULT_FOCUS_BRACKET_SHOTS));
            double presetFocusBracketStep = ThymeSettings.normalizeFocusBracketStep(p.optDouble("focusBracketStep", ThymeSettings.DEFAULT_FOCUS_BRACKET_STEP));
            String presetFocusBracketDirection = ThymeSettings.normalizeFocusBracketDirection(p.optString("focusBracketDirection", ThymeSettings.FOCUS_BRACKET_NEAR));
            String presetRawComputeMode = ThymeSettings.normalizeRawComputeMode(p.optString("rawComputeMode", ThymeSettings.RAW_COMPUTE_OFF));
            int presetRawStackFrames = ThymeSettings.normalizeRawStackFrames(p.optInt("rawStackFrames", ThymeSettings.DEFAULT_RAW_STACK_FRAMES));
            String presetRawMonoFilter = ThymeSettings.normalizeRawMonoFilter(p.optString("rawMonoFilter", ThymeSettings.RAW_MONO_NEUTRAL));
            String presetOutputMode = ThymeSettings.normalizeOutputMode(p.optString("outputMode", ThymeSettings.OUTPUT_DNG_JPEG));
            String presetGrainStrength = ThymeSettings.normalizeGrainStrength(p.optString("grainStrength", ThymeSettings.GRAIN_OFF));
            String presetGrainSize = ThymeSettings.normalizeGrainSize(p.optString("grainSize", ThymeSettings.GRAIN_FINE));
            boolean presetGrainBake = p.optBoolean("grainBakeJpeg", false);
            String presetHalationStrength = ThymeSettings.normalizeHalationStrength(p.optString("halationStrength", ThymeSettings.HALATION_OFF));
            boolean presetHalationBake = p.optBoolean("halationBakeJpeg", false);
            boolean presetJpegOnly = ThymeSettings.OUTPUT_JPEG_ONLY.equals(presetOutputMode);
            if (presetJpegOnly) { presetRawComputeMode = ThymeSettings.RAW_COMPUTE_OFF; lsc = false; sof3 = false; }
            prefs.edit().putString(ThymeSettings.PREF_OUTPUT_MODE, presetOutputMode)
                    .putBoolean(ThymeSettings.PREF_SKIP_JPEG_ON_DNG, ThymeSettings.OUTPUT_DNG_ONLY.equals(presetOutputMode))
                    .putBoolean(ThymeSettings.PREF_LSC_ENABLED, lsc).putBoolean(ThymeSettings.PREF_DNG_LOSSLESS_ENABLED, sof3)
                    .putBoolean(ThymeSettings.PREF_LEVEL_ENABLED, level).putString(ThymeSettings.PREF_FOCUS_PEAKING, focusPeakingMode)
                    .putString(ThymeSettings.PREF_PEAKING_COLOR, peakingColor).putString(ThymeSettings.PREF_PEAKING_SENSITIVITY, peakingSensitivity)
                    .putBoolean(ThymeSettings.PREF_ZEBRA, zebra).putInt(ThymeSettings.PREF_ZEBRA_THRESHOLD, zebraThreshold)
                    .putInt(ThymeSettings.PREF_HIST_MODE, histMode).putInt(ThymeSettings.PREF_COUNTDOWN_SEC, countdownSec)
                    .putInt("aeb_count", aebShotCount).putInt("aeb_step_tenths", aebStepTenths).putInt("haptic_gear", hapticGear)
                    .putBoolean(ThymeSettings.PREF_FALSE_COLOR, presetFalseColor).putString(ThymeSettings.PREF_WAVEFORM_MODE, presetWaveform)
                    .putString(ThymeSettings.PREF_CROP_ASPECT, presetCrop)
                    .putString(ThymeSettings.PREF_MIN_SHUTTER, presetMinShutter).putBoolean(ThymeSettings.PREF_ETTR_ENABLED, presetEttr)
                    .putBoolean(ThymeSettings.PREF_HANDSHAKE_WARNING, presetHandshake).putInt(ThymeSettings.PREF_GRAY_FRAMES, presetGrayFrames)
                    .putInt(ThymeSettings.PREF_GRAY_ZONE_PCT, presetGrayZone)
                    .putString(ThymeSettings.PREF_PREVIEW_LOOK, presetLook).putBoolean(ThymeSettings.PREF_DNG_LOOK_METADATA_ENABLED, presetDngMeta)
                    .putInt(ThymeSettings.PREF_LOOK_INTENSITY, presetLookIntensity).putBoolean(ThymeSettings.PREF_LOOK_BAKE_JPEG, presetLookBake)
                    .putString(ThymeSettings.PREF_ACTIVE_LUT_ID, presetActiveLut)
                    .putBoolean(ThymeSettings.PREF_AUTO_QUICK_REVIEW, presetAutoQuickReview)
                    .putInt(ThymeSettings.PREF_FOCUS_BRACKET_SHOTS, presetFocusBracketShots)
                    .putFloat(ThymeSettings.PREF_FOCUS_BRACKET_STEP, (float) presetFocusBracketStep)
                    .putString(ThymeSettings.PREF_FOCUS_BRACKET_DIRECTION, presetFocusBracketDirection)
                    .putString(ThymeSettings.PREF_RAW_COMPUTE_MODE, presetRawComputeMode)
                    .putInt(ThymeSettings.PREF_RAW_STACK_FRAMES, presetRawStackFrames)
                    .putString(ThymeSettings.PREF_RAW_MONO_FILTER, presetRawMonoFilter)
                    .putString(ThymeSettings.PREF_GRAIN_STRENGTH, presetGrainStrength)
                    .putString(ThymeSettings.PREF_GRAIN_SIZE, presetGrainSize)
                    .putBoolean(ThymeSettings.PREF_GRAIN_BAKE_JPEG, presetGrainBake)
                    .putString(ThymeSettings.PREF_HALATION_STRENGTH, presetHalationStrength)
                    .putBoolean(ThymeSettings.PREF_HALATION_BAKE_JPEG, presetHalationBake).apply();
            falseColorEnabled = presetFalseColor;
            waveformMode = presetWaveform;
            cropAspect = presetCrop;
            minShutter = presetMinShutter; ettrEnabled = presetEttr; handshakeWarningEnabled = presetHandshake;
            grayFrames = presetGrayFrames; grayZonePct = presetGrayZone;
            previewLook = presetLook; dngLookMetadataEnabled = presetDngMeta; autoQuickReview = presetAutoQuickReview;
            lookIntensity = presetLookIntensity; lookBakeJpeg = presetLookBake;
            if (!presetActiveLut.equals(activeLutId)) loadedCubeId = "";
            activeLutId = presetActiveLut;
            focusBracketShots = presetFocusBracketShots; focusBracketStep = (float) presetFocusBracketStep; focusBracketDirection = presetFocusBracketDirection;
            focusBracketArmed = false;
            outputMode = presetOutputMode;
            skipJpegOnDng = ThymeSettings.OUTPUT_DNG_ONLY.equals(outputMode);
            if (presetJpegOnly) { lastRawStatsJson = "{}"; lastRawStatsResult = null; rawStatsSeq = 0; }
            rawComputeMode = presetRawComputeMode; rawStackFrames = presetRawStackFrames;
            rawMonoFilter = presetRawMonoFilter;
            grainStrength = presetGrainStrength; grainSize = presetGrainSize; grainBakeJpeg = presetGrainBake;
            halationStrength = presetHalationStrength; halationBakeJpeg = presetHalationBake;
            rawStackFactor = ThymeLinearRaw.factorForMode(rawComputeMode);
            rawStackTargetFrames = ThymeLinearRaw.framesForMode(rawComputeMode, rawStackFrames);
            boolean presetMono = ThymeLinearRaw.isMonoMode(rawComputeMode);
            rawStackLastOutW = presetMono ? ThymeLinearRaw.MONO_WIDTH : rawStackFactor == 0 ? 0 : ThymeLinearRaw.outputWidth(rawStackFactor);
            rawStackLastOutH = presetMono ? ThymeLinearRaw.MONO_HEIGHT : rawStackFactor == 0 ? 0 : ThymeLinearRaw.outputHeight(rawStackFactor);
            rawStackLastFrames = rawStackTargetFrames;
            rawStackPeakAccumulatorBytes = ThymeLinearRaw.nativeAccumulatorBytes(rawComputeMode, rawStackFactor);
            rawStackLastError = "";
            rawStackPhase = "idle";
            applyPreviewEffect("preset_apply");
            if (wbText != null) wbText.setText(WB_MODE_MANUAL.equals(wbMode) ? (wbTempK + "K") : WB_MODE_LOCKED.equals(wbMode) ? "GREY" : "AUTO");
            if (fText != null) fText.setText(fAuto ? "AUTO" : formatFocusDistance(fDiopter));
            if (shutterText != null) shutterText.setText(manualShutterNs > 0 ? SHUTTER_PRESETS_TXT[shutterIdx] : "AUTO");
            if (isoText != null) isoText.setText(manualIso > 0 ? String.valueOf(manualIso) : "AUTO");
            closePicker(); saveCameraState(); updateMasterButton(); updateEvDisplay(); refreshAssistState("preset_apply");
            logParameterChange(true); applyPreviewEvNow();
            refreshDrawerState();
            ThymeLogger.event("PRESET", "APPLY slot=" + slot + " name=" + obj.getString("name") + " applied=" + currentPresetParams().toString() + " privacyEXIF=untouched locks=off");
            return presetResult(true, slot, "已应用 " + slot + (obj.getString("name").isEmpty() ? "" : " · " + obj.getString("name")));
        } catch (Throwable t) { return presetResult(false, slot, "应用失败：" + t.getMessage()); }
    }

    protected String exportPresetBackup() {
        try { return ThymePresets.exportBackup(prefs).toString(); }
        catch (Throwable t) {
            try { JSONObject o = new JSONObject(); o.put("schemaVersion", 1); o.put("kind", "thyme_presets"); o.put("app", "app.thyme108.compose"); o.put("slots", new JSONObject()); o.put("exportError", String.valueOf(t.getMessage())); return o.toString(); } catch (Throwable ignored) { return "{}"; }
        }
    }

    protected String importPresetBackup(String rawJson) {
        try {
            if (busy || b2Active || captureCallActive || aebActive || focusBracketActive || focusBracketArmed || rawStackActive) return presetResult(false, null, "拍摄或序列待命中，暂不能导入预设");
            JSONObject clean = ThymePresets.parseBackup(rawJson);
            JSONObject slots = clean.getJSONObject("slots");
            SharedPreferences.Editor ed = prefs.edit();
            for (String slot : ThymePresets.SLOTS) { ed.remove("preset_v1_" + slot); ed.remove("preset_name_" + slot); }
            JSONArray names = new JSONArray();
            for (String slot : ThymePresets.SLOTS) if (slots.has(slot)) { JSONObject s = slots.getJSONObject(slot); ed.putString("preset_v1_" + slot, s.toString()); ed.putString("preset_name_" + slot, s.getString("name")); names.put(slot); }
            if (!ed.commit()) return presetResult(false, null, "持久化写入失败");
            ThymeLogger.event("PRESET", "IMPORT schemaVersion=1 slots=" + names.toString() + " atomic=true activeStateUnchanged=true");
            return "{\"ok\":true,\"message\":\"已导入 " + names.length() + " 个预设槽\",\"slots\":" + names.toString() + "}";
        } catch (Throwable t) { ThymeLogger.event("PRESET", "IMPORT_REJECTED reason=" + t.getMessage()); return presetResult(false, null, "导入被拒绝：" + t.getMessage()); }
    }

    private File presetBackupFile() {
        File dir = new File(getExternalFilesDir(null), "preset_backups");
        if (!dir.isDirectory()) dir.mkdirs();
        return new File(dir, "thyme_m3e_presets_v1.json");
    }

    /** App-specific external JSON file (no storage permission): atomic replace via temp + rename. */
    protected String exportPresetBackupFile() {
        try {
            String json = exportPresetBackup();
            JSONObject check = new JSONObject(json);
            if (!check.has("slots") || !(check.opt("slots") instanceof JSONObject)) throw new java.io.IOException("backup envelope invalid");
            File target = presetBackupFile(), tmp = new File(target.getParentFile(), target.getName() + ".tmp");
            java.io.FileOutputStream fos = new java.io.FileOutputStream(tmp);
            try { fos.write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8)); fos.flush(); fos.getFD().sync(); } finally { try { fos.close(); } catch (Throwable ignored) {} }
            if (target.exists() && !target.delete()) throw new java.io.IOException("replace old backup failed");
            if (!tmp.renameTo(target)) throw new java.io.IOException("rename backup failed");
            int count = check.getJSONObject("slots").length();
            ThymeLogger.event("PRESET", "EXPORT_FILE path=" + target.getAbsolutePath() + " bytes=" + target.length() + " slots=" + count + " schemaVersion=1");
            JSONObject r = new JSONObject(); r.put("ok", true); r.put("path", target.getAbsolutePath()); r.put("bytes", target.length()); r.put("slots", count); r.put("message", "已导出 JSON 备份 · " + count + " 个槽位");
            return r.toString();
        } catch (Throwable t) { ThymeLogger.event("PRESET", "EXPORT_FILE_FAIL reason=" + t.getMessage()); return presetResult(false, null, "导出文件失败：" + t.getMessage()); }
    }

    protected String importPresetBackupFile() {
        try {
            File target = presetBackupFile();
            if (!target.isFile()) return presetResult(false, null, "尚未找到导出的备份文件");
            if (target.length() > 32768L) return presetResult(false, null, "导入被拒绝：JSON 过大（上限 32 KiB）");
            java.io.FileInputStream fis = new java.io.FileInputStream(target);
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            try { byte[] buf = new byte[4096]; int n; while ((n = fis.read(buf)) > 0) bos.write(buf, 0, n); } finally { try { fis.close(); } catch (Throwable ignored) {} }
            String res = importPresetBackup(new String(bos.toByteArray(), java.nio.charset.StandardCharsets.UTF_8));
            if (res.startsWith("{\"ok\":true")) ThymeLogger.event("PRESET", "IMPORT_FILE path=" + target.getAbsolutePath() + " bytes=" + target.length());
            return res;
        } catch (Throwable t) { ThymeLogger.event("PRESET", "IMPORT_FILE_FAIL reason=" + t.getMessage()); return presetResult(false, null, "读取备份文件失败：" + t.getMessage()); }
    }

    private void startPreviewSampler() {
        samplerThread = new HandlerThread("thyme-preview-analyzer");
        samplerThread.start();
        samplerHandler = new Handler(samplerThread.getLooper());
        sharedPreviewBitmap = Bitmap.createBitmap(PREVIEW_AN_SW, PREVIEW_AN_SH, Bitmap.Config.ARGB_8888);
        sharedPreviewPixels = new int[PREVIEW_AN_SW * PREVIEW_AN_SH];
        for (int i = 0; i < arMaps.length; i++) arMaps[i] = Bitmap.createBitmap(PREVIEW_AN_SW, PREVIEW_AN_SH, Bitmap.Config.ARGB_8888);
        loupeA = Bitmap.createBitmap(864, 1152, Bitmap.Config.ARGB_8888);
        loupeB = Bitmap.createBitmap(864, 1152, Bitmap.Config.ARGB_8888);
        samplerTickerActive = true;
        samplerHandler.postDelayed(samplerTick, 180L);
        ThymeLogger.i(TAG, "PREVIEW_PIPE start samplerPeriodMs=85 bitmap=" + PREVIEW_AN_SW + "x" + PREVIEW_AN_SH
                + " consumers=hist_rgb_waveform,mf_loupe,focus_peaking,zebra single_getBitmap=true singlePass=true targetFps=11.76");
    }

    private void scheduleSamplerTick(long delayMs) {
        if (samplerHandler == null) return;
        samplerHandler.removeCallbacks(samplerTick);
        samplerTickerActive = true;
        samplerHandler.postDelayed(samplerTick, delayMs);
    }

    private final Runnable samplerTick = new Runnable() {
        @Override public void run() {
            final long tickStartMs = SystemClock.uptimeMillis();
            try {
                boolean fullManual = isFullManual();
                boolean peakNow = shouldDrawPeaking();
                if (peakNow != peakingEnabled) {
                    peakingEnabled = peakNow;
                    ThymeLogger.i(TAG, "ASSIST_STATE reason=focus_mode_or_AF mode=" + focusPeakingMode + " fAuto=" + fAuto + " peakingActive=" + peakNow);
                }
                boolean falseColorOn = falseColorEnabled;
                boolean overlayOn = peakNow || zebraEnabled || falseColorOn;
                boolean eligible = activityResumed && !quickReviewActive && !busy && !b2Active && !captureCallActive && previewView != null && previewView.getWidth() > 0;
                if (!eligible) {
                    String why = quickReviewActive ? "quick_review"
                            : !activityResumed ? "paused_or_background"
                            : (busy || b2Active || captureCallActive) ? "capture_or_save"
                            : "preview_unavailable";
                    transitionAssistLoop(false, why);
                    if (overlay != null && overlay.analysisBitmap != null) overlay.analysisBitmap = null;
                } else {
                    if (overlayOn) {
                        String state = (peakNow ? focusPeakingMode : "") + (peakNow && (zebraEnabled || falseColorOn) ? "+" : "")
                                + (falseColorOn ? "falsecolor" : "") + (falseColorOn && zebraEnabled ? "+zebraSuppressed" : (!falseColorOn && zebraEnabled ? ("zebra" + zebraThreshold) : ""));
                        transitionAssistLoop(true, state);
                    } else {
                        // v0.9.9 regression fix: basic histogram and full-manual metering need the shared
                        // preview frame even when both overlays are off. Assist compute/publish remains stopped.
                        transitionAssistLoop(false, "both_off");
                    }
                    Bitmap got = null;
                    if (tryAcquirePreviewBitmapLease()) {
                        try { got = readPreviewBitmapOnMain(sharedPreviewBitmap, "sampler_analysis"); }
                        finally { releasePreviewBitmapLease(); }
                    }
                    if (got != null) {
                        got.getPixels(sharedPreviewPixels, 0, PREVIEW_AN_SW, 0, 0, PREVIEW_AN_SW, PREVIEW_AN_SH);
                        // v1.1.0 Batch A: opt-in strip consumer, same single ungraded readback. The
                        // disabled path does no allocation, no polling and no extra getBitmap call.
                        if (filterStripActive) {
                            long fsNow = SystemClock.uptimeMillis();
                            if (lastFilterStripSampleAt == 0L || fsNow - lastFilterStripSampleAt >= FILTER_STRIP_INTERVAL_MS) {
                                lastFilterStripSampleAt = fsNow;
                                try { publishFilterStripFrame(sharedPreviewPixels); }
                                catch (Throwable fsErr) { ThymeLogger.w(TAG, "FILTER_STRIP_FRAME_FAIL " + fsErr); }
                            }
                        }
                        int write = publishedLuma == 0 ? 1 : 0;
                        float[] dst = sharedLuma[write];
                        long pr = 0L, pg = 0L, pb = 0L; double pl = 0.0;
                        synchronized (lookProbeHistR) {
                            Arrays.fill(lookProbeHistR, 0); Arrays.fill(lookProbeHistG, 0); Arrays.fill(lookProbeHistB, 0);
                            for (int i = 0; i < dst.length; i++) {
                                int col = sharedPreviewPixels[i];
                                int rr = (col >> 16) & 255, gg = (col >> 8) & 255, bb = col & 255;
                                float yy = (rr * 0.299f + gg * 0.587f + bb * 0.114f);
                                dst[i] = yy;
                                pr += rr; pg += gg; pb += bb; pl += yy;
                                lookProbeHistR[rr >> 2]++; lookProbeHistG[gg >> 2]++; lookProbeHistB[bb >> 2]++;
                            }
                        }
                        float invN = 1f / Math.max(1, dst.length);
                        lookProbeMeanR = pr * invN; lookProbeMeanG = pg * invN; lookProbeMeanB = pb * invN; lookProbeMeanLuma = (float) (pl * invN);
                        lookProbeSeq++;
                        // Quarter-code p99.x statistics are only consumed by the min-shutter / ETTR
                        // controller. The old unconditional 110,592-pixel Math.pow pass burned
                        // ~30% CPU every 85 ms while both controls were OFF — gate it explicitly.
                        if (ettrEnabled || !ThymeSettings.MIN_SHUTTER_OFF.equals(minShutter)) computeExposureStats(dst);
                        postExposureTick(got != null);
                        if (fullManual) updateMeterFromLuma(dst);
                        if (grayProbePending) finishGrayProbe(grayProbeNx, grayProbeNy);
                        if (overlayOn) {
                            long procStart = System.nanoTime();
                            int[] ap = arPixels;
                            int W = PREVIEW_AN_SW, H = PREVIEW_AN_SH;
                            boolean zebraOn = zebraEnabled && !falseColorOn;
                            int peakColor = peakingArgb();
                            float threshold = peakingThreshold();
                            int zY = zebraThresholdY();
                            int edgeCount = 0, zebraCount = 0;
                            int fcCount = 0;
                            if (falseColorOn) {
                                // Reuse the exact same getBitmap() pixels; Rec.709 luma only for false-color bands.
                                long fcStart = System.nanoTime();
                                for (int i = 0; i < ap.length; i++) {
                                    int col = sharedPreviewPixels[i];
                                    int y8 = (((col >> 16) & 255) * 54 + ((col >> 8) & 255) * 183 + (col & 255) * 19 + 128) >> 8;
                                    int mapped = FALSE_COLOR_LUT[Math.max(0, Math.min(255, y8))];
                                    ap[i] = mapped;
                                    if (mapped != 0) fcCount++;
                                }
                                float fcMs = (System.nanoTime() - fcStart) / 1000000f;
                                falseColorComputeMsLast = fcMs;
                                falseColorComputeMsAvg = falseColorComputeFrames == 0 ? fcMs : falseColorComputeMsAvg * 0.9f + fcMs * 0.1f;
                                falseColorComputeFrames++;
                            }
                            if (zebraOn || peakNow) {
                                // v0.9.8 single traversal over the shared 288x384 Y' frame: zebra threshold
                                // and 3x3 Sobel focus-peaking gradients share the same neighbours/buffers.
                                // With false color active, zebra is suppressed and peaking is drawn over the color base.
                                for (int y = 0; y < H; y++) {
                                    int row = y * W;
                                    boolean interiorY = y > 0 && y < H - 1;
                                    for (int x = 0; x < W; x++) {
                                        int i = row + x;
                                        float v = dst[i];
                                        int out = falseColorOn ? ap[i] : 0;
                                        if (zebraOn && v >= zY) {
                                            // Static translucent 45-degree bands: (x+y) constant along a band.
                                            out = (((x + y) & 7) < 4) ? 0xA6FFD600 : 0x66101010;
                                            zebraCount++;
                                        } else if (peakNow && interiorY && x > 0 && x < W - 1) {
                                            float gx = -dst[i - W - 1] + dst[i - W + 1] - 2f * dst[i - 1] + 2f * dst[i + 1] - dst[i + W - 1] + dst[i + W + 1];
                                            float gy = -dst[i - W - 1] - 2f * dst[i - W] - dst[i - W + 1] + dst[i + W - 1] + 2f * dst[i + W] + dst[i + W + 1];
                                            float ax = Math.abs(gx), ay = Math.abs(gy);
                                            // Octile norm is within ~4% of L2 and needs no sqrt; threshold is the noise gate.
                                            float mag = Math.max(ax, ay) + 0.41421356f * Math.min(ax, ay);
                                            if (mag >= threshold) { out = peakColor; edgeCount++; }
                                        }
                                        ap[i] = out;
                                    }
                                }
                            }
                            int pub = arPublished == 0 ? 1 : 0;
                            arMaps[pub].setPixels(ap, 0, W, 0, 0, W, H);
                            arMaps[pub].setHasAlpha(true);
                            arPublished = pub;
                            overlay.analysisBitmap = arMaps[pub];
                            overlayPublishSeq++;
                            lastOverlayUpdateAt = SystemClock.uptimeMillis();
                            long procNs = System.nanoTime() - procStart;
                            analyzerProcMsLast = procNs / 1000000f;
                            analyzerProcMsAvg = analyzerFrames == 0 ? analyzerProcMsLast : (analyzerProcMsAvg * 0.9f + analyzerProcMsLast * 0.1f);
                            analyzerFrames++;
                            analyzerEdgeCount = edgeCount;
                            analyzerZebraCount = zebraCount;
                            analyzerPeakPixels = edgeCount;
                            analyzerZebraPixels = zebraCount;
                            analyzerFalseColorPixels = fcCount;
                            analyzerLastZebraThresholdY = zY;
                            analyzerLastProcessedMode = (peakNow ? 1 : 0) | (zebraOn ? 2 : 0) | (falseColorOn ? 4 : 0);
                            long nowUp = SystemClock.uptimeMillis();
                            if (lastAssistMetricAt == 0L) {
                                lastAssistMetricAt = nowUp; lastAssistMetricFrames = analyzerFrames; lastAssistMetricPreview = previewResultFrames;
                            } else if (nowUp - lastAssistMetricAt >= 5000L) {
                                long dtMs = Math.max(1L, nowUp - lastAssistMetricAt);
                                int df = analyzerFrames - lastAssistMetricFrames;
                                int dp = previewResultFrames - lastAssistMetricPreview;
                                lastAssistMetricAt = nowUp; lastAssistMetricFrames = analyzerFrames; lastAssistMetricPreview = previewResultFrames;
                                ThymeLogger.i(TAG, String.format(Locale.US,
                                        "ASSIST_METRIC dtMs=%d overlayFrames=%d overlayFps=%.2f previewFrames=%d previewFps=%.2f procMsAvg=%.3f procMsLast=%.3f edges=%d zebra=%d mode=%d zebraThreshold=%d thresholdY=%d color=%s sensitivity=%s",
                                        dtMs, df, df * 1000f / dtMs, dp, dp * 1000f / dtMs, analyzerProcMsAvg, analyzerProcMsLast,
                                        edgeCount, zebraCount, analyzerLastProcessedMode, zebraThreshold, zY, peakingColor, peakingSensitivity));
                            }
                        }
                        // Histogram rebuild is a UI-visible refresh only; polling it at every 85 ms
                        // sampling tick wasted ~5% CPU on identical bins. 180 ms (5.5 Hz) is ample.
                        long histNow = SystemClock.uptimeMillis();
                        if (histNow - lastHistBuildAtMs >= 180L) {
                            lastHistBuildAtMs = histNow;
                            try { buildHistogramFrame(sharedPreviewPixels, dst); } catch (Throwable th) { ThymeLogger.w(TAG, "HIST_FAIL " + th); }
                        }
                        logMonitorMetricsIfDue();
                        if (mfLoupeEnabled && mfLoupeRequested) {
                            try {
                                long lt0 = System.nanoTime();
                                Bitmap lb = loupeBack == 0 ? loupeA : loupeB;
                                if (tryAcquirePreviewBitmapLease()) {
                                    try {
                                        if (readPreviewBitmapOnMain(lb, "sampler_mf_loupe") != null) {
                                            loupeFront = lb;
                                            loupeBack ^= 1;
                                            loupeFrames++;
                                            loupeGrabMs = (System.nanoTime() - lt0) / 1000000f;
                                        }
                                    } finally { releasePreviewBitmapLease(); }
                                }
                            } catch (Throwable th) { ThymeLogger.w(TAG, "LOUPE_FAIL " + th); }
                        }
                        publishedLuma = write;
                    }
                }
            } catch (Throwable t) { ThymeLogger.w(TAG, "ANALYZER_FAIL " + t); }
            if (samplerHandler != null && samplerTickerActive) {
                // Fixed-cadence 85 ms throttle (~11.8 fps): getBitmap/analysis time is subtracted
                // instead of added, so 10–15 fps is maintained on the shared single-pass pipeline.
                long used = SystemClock.uptimeMillis() - tickStartMs;
                samplerHandler.postDelayed(this, Math.max(20L, 85L - used));
            }
        }
    };

    /** p99.5/p99.0 from the same 288x384 luma frame; 1024 bins keep quarter-code resolution in O(n). */
    private void computeExposureStats(float[] lum) {
        Arrays.fill(ettrHist, 0);
        double sumLin = 0.0;
        for (int i = 0; i < lum.length; i++) {
            float y = lum[i];
            int bin = Math.round(y * 4f);
            if (bin < 0) bin = 0; else if (bin > 1023) bin = 1023;
            ettrHist[bin]++;
            sumLin += SRGB_LINEAR_LUT[bin];
        }
        int total = lum.length;
        ettrP995 = (float) histPercentile(ettrHist, total, 0.995);
        ettrP990 = (float) histPercentile(ettrHist, total, 0.990);
        ettrMeanLin = (float) (sumLin / Math.max(1, total));
    }

    private static double histPercentile(int[] hist, int total, double q) {
        int target = Math.max(1, (int) Math.ceil(total * q));
        int cum = 0;
        for (int i = 0; i < hist.length; i++) {
            cum += hist[i];
            if (cum >= target) return i * 0.25;
        }
        return (hist.length - 1) * 0.25;
    }

    private void postExposureTick(final boolean statsValid) {
        final Handler h = worker;
        if (h == null) return;
        final ThymeExposureController.Config cfg = exposureConfig();
        final ThymeExposureController.Actual a = new ThymeExposureController.Actual();
        a.iso = lastPreviewActualIso; a.expNs = lastPreviewActualExpNs; a.aeMode = lastPreviewActualAeMode;
        a.frameSeq = previewResultFrames;
        long rtNow = SystemClock.elapsedRealtime();
        a.valid = a.iso > 0 && a.expNs > 0L && previewResultLastAt > 0L && rtNow - previewResultLastAt < 800L;
        final ThymeExposureController.Stats s = new ThymeExposureController.Stats();
        s.valid = statsValid; s.meanLin = ettrMeanLin; s.p995 = ettrP995; s.p990 = ettrP990;
        final long now = SystemClock.uptimeMillis();
        h.post(new Runnable() { public void run() {
            try {
                ThymeExposureController.Update u = exposureControl.onTick(cfg, a, s, now);
                if (u.changed) {
                    logExposureApply(u, a);
                    pushPreviewRequest();
                }
                logExposureTelemetryIfDue(now, cfg);
            } catch (Throwable t) { ThymeLogger.w(TAG, "EXPOSURE_CTRL fail " + t); }
        }});
    }

    private String exposureModeLabel(ThymeExposureController.Update u) {
        if (u.request == null) return "hardware_auto";
        return (u.request.ettr ? "ETTR" : "MIN_SHUTTER") + (u.request.minShutter ? "+min_shutter" : "");
    }

    private void logExposureApply(ThymeExposureController.Update u, ThymeExposureController.Actual a) {
        ThymeExposureController.Request r = u.request;
        String line = String.format(Locale.US,
                "EXPOSURE_APPLY action=%s mode=%s reqIso=%d reqExpNs=%d actualIso=%d actualExpNs=%d ceiling_fallback=%s appliedEv=%.3f reason=%s",
                u.action, exposureModeLabel(u), r == null ? -1 : r.iso, r == null ? -1L : r.expNs, a.iso, a.expNs,
                exposureControl.isCeilingFallback(), exposureControl.getAppliedEv(), exposureControl.getLastReason());
        Log.i(TAG, line);
        ThymeLogger.event("EXPOSURE_CTRL", line);
    }

    private void logExposureTelemetryIfDue(long now, ThymeExposureController.Config cfg) {
        String minState = exposureControl.getMinStatus();
        String ettrMode = exposureControl.getEttrStatus();
        String ettrReason = exposureControl.getEttrReason();
        boolean ettrWanted = ettrEnabled || !"off".equals(ettrMode);
        String ettrSig = ettrMode + ":" + ettrReason + ":" + exposureControl.isEngaged() + ":" + exposureControl.getLastReason();
        String minSig = minShutter + ":" + minState + ":" + exposureControl.isMinConstraint() + ":" + exposureControl.isCeilingFallback() + ":" + exposureControl.isEngaged();
        boolean ettrChanged = !ettrSig.equals(lastEttrLogState);
        boolean minChanged = !minSig.equals(lastMinShutterLogState);
        boolean stateChanged = !ettrMode.equals(lastExposureLogState);
        double p995 = ettrP995, p990 = ettrP990;
        double center = ThymeExposureController.ettrCenter(cfg.evTrimEv);
        double low = center - ThymeExposureController.ETTR_DEADBAND_Y, high = center + ThymeExposureController.ETTR_DEADBAND_Y;
        if ((ettrWanted && (ettrChanged || now - lastEttrTelemetryAt >= 1000L)) || (!ettrWanted && ettrChanged)) {
            String line = String.format(Locale.US,
                    "ETTR_STATE mode=%s reason=%s p995=%.3f p990=%.3f targetBand=[%.1f,%.1f] targetCenter=%.1f appliedEvOrIsoExp=%.3fEV appliedEv=%.3f appliedIso=%.3f appliedExpNs=%d reqIso=%d reqExpNs=%d actualIso=%d actualExpNs=%d evTrim=%.3f deadband=%.1f ceiling_fallback=%s engaged=%s",
                    ettrMode, ettrReason, p995, p990, low, high, center, exposureControl.getAppliedEv(), exposureControl.getAppliedEv(),
                    exposureControl.getIso(), exposureControl.getExpNs(),
                    exposureControl.isEngaged() ? (int) Math.round(exposureControl.getIso()) : -1,
                    exposureControl.isEngaged() ? exposureControl.getExpNs() : -1L,
                    lastPreviewActualIso, lastPreviewActualExpNs, cfg.evTrimEv, ThymeExposureController.ETTR_DEADBAND_Y,
                    exposureControl.isCeilingFallback(), exposureControl.isEngaged());
            ThymeLogger.i(TAG, line);
            lastEttrTelemetryAt = now; lastEttrLogState = ettrSig;
        }
        if (minChanged || (!"off".equals(minShutter) && now - lastMinShutterTelemetryAt >= 1000L)) {
            long targetNs = ThymeSettings.minShutterNs(minShutter);
            String line = String.format(Locale.US,
                    "MIN_SHUTTER_STATE setting=%s status=%s targetNs=%d active=%s engaged=%s reqIso=%d reqExpNs=%d actualIso=%d actualExpNs=%d ceiling_fallback=%s reason=%s",
                    minShutter, minState, targetNs, exposureControl.isMinConstraint(), exposureControl.isEngaged(),
                    exposureControl.isEngaged() ? (int) Math.round(exposureControl.getIso()) : -1,
                    exposureControl.isEngaged() ? exposureControl.getExpNs() : -1L,
                    lastPreviewActualIso, lastPreviewActualExpNs, exposureControl.isCeilingFallback(), exposureControl.getLastReason());
            ThymeLogger.i(TAG, line);
            lastMinShutterTelemetryAt = now; lastMinShutterLogState = minSig;
        }
        if (stateChanged) {
            lastExposureLogState = ettrMode;
            ThymeLogger.i(TAG, "EXPOSURE_CTRL state version=" + exposureControl.getStateVersion() + " min_shutter=" + minShutter
                    + " min_status=" + minState + " ettr=" + ettrMode + " ettr_reason=" + ettrReason
                    + " handshake_warning=" + handshakeWarningEnabled + " gray_frames=" + grayFrames + " gray_zone_pct=" + grayZonePct);
        }
    }

    /** Low-frequency performance telemetry for the two new monitor tools (compute + draw, 5 s cadence). */
    private void logMonitorMetricsIfDue() {
        boolean fcOn = falseColorEnabled;
        boolean waveOn = ThymeSettings.WAVEFORM_ON.equals(waveformMode);
        if (!fcOn && !waveOn) return;
        long now = SystemClock.uptimeMillis();
        if (lastMonitorMetricAt == 0L) {
            lastMonitorMetricAt = now;
            lastMonitorFcFrames = falseColorComputeFrames;
            lastMonitorWaveFrames = waveformFrames;
            lastMonitorPreviewFrames = previewResultFrames;
            return;
        }
        long dt = now - lastMonitorMetricAt;
        if (dt < 5000L) return;
        int dfc = falseColorComputeFrames - lastMonitorFcFrames;
        int dw = waveformFrames - lastMonitorWaveFrames;
        int dp = previewResultFrames - lastMonitorPreviewFrames;
        lastMonitorMetricAt = now;
        lastMonitorFcFrames = falseColorComputeFrames;
        lastMonitorWaveFrames = waveformFrames;
        lastMonitorPreviewFrames = previewResultFrames;
        ThymeLogger.i(TAG, String.format(Locale.US,
                "MONITOR_METRICS dtMs=%d falseColor=%s waveform=%s fcFrames=%d fcComputeMsAvg=%.3f fcComputeMsLast=%.3f fcDrawFrames=%d fcDrawMsAvg=%.3f fcDrawMsLast=%.3f fcPaintedPixels=%d waveFrames=%d waveBuildMsAvg=%.3f waveBuildMsLast=%.3f waveDrawFrames=%d waveDrawMsAvg=%.3f waveDrawMsLast=%.3f histBuildMs=%.3f overlayProcMsAvg=%.3f previewFrames=%d previewFps=%.2f source=shared_288x384",
                dt, fcOn, waveOn, dfc, falseColorComputeMsAvg, falseColorComputeMsLast, falseColorDrawFrames, falseColorDrawMsAvg, falseColorDrawMsLast,
                analyzerFalseColorPixels, dw, waveformBuildMsAvg, waveformBuildMsLast, waveformDrawFrames, waveformDrawMsAvg, waveformDrawMsLast,
                histBuildMs, analyzerProcMsAvg, dp, dp * 1000f / Math.max(1L, dt)));
    }

    /** Real preview statistics. One shared RGB int[] feeds luminance, RGB overlay and the 256-bin waveform. */
    private void buildHistogramFrame(int[] px, float[] lum) {
        long t0 = System.nanoTime();
        final int OW = 96, OH = 40;
        java.util.Arrays.fill(histOut, 0);
        int mode = histMode;
        boolean lumaWave = ThymeSettings.WAVEFORM_ON.equals(waveformMode);
        if (lumaWave) {
            // Independent luminance waveform: one shared 288x384 frame, columns mapped to portrait view L->R.
            java.util.Arrays.fill(wfR, 0);
            int rot = deviceRotation;
            for (int i = 0; i < lum.length; i++) {
                int sy = i / PREVIEW_AN_SW, sx = i - sy * PREVIEW_AN_SW;
                int wx;
                if (rot == 90) wx = ((PREVIEW_AN_SH - 1 - sy) * OW) / PREVIEW_AN_SH;
                else if (rot == 270) wx = (sy * OW) / PREVIEW_AN_SH;
                else if (rot == 180) wx = ((PREVIEW_AN_SW - 1 - sx) * OW) / PREVIEW_AN_SW;
                else wx = (sx * OW) / PREVIEW_AN_SW;
                wx = Math.max(0, Math.min(OW - 1, wx));
                int yb = Math.max(0, Math.min(255, Math.round(lum[i])));
                wfR[yb * OW + wx]++;
            }
            float maxD = 0.0001f;
            for (int oy = 0; oy < OH; oy++) {
                int lo = ((OH - 1 - oy) * 256) / OH, hi = Math.max(lo + 1, ((OH - oy) * 256) / OH);
                for (int x = 0; x < OW; x++) {
                    int sum = 0;
                    for (int wy = lo; wy < hi; wy++) sum += wfR[wy * OW + x];
                    float d = (float) Math.log1p(sum * 0.78);
                    wfDensR[oy * OW + x] = d;
                    if (d > maxD) maxD = d;
                }
            }
            for (int o = 0; o < OW * OH; o++) {
                float d = wfDensR[o];
                if (d <= 0.0001f) continue;
                float norm = d / maxD;
                int alpha = Math.min(232, Math.round(232f * (0.20f + 0.80f * norm)));
                // Semi-transparent neutral-cool luminance only; no chroma channels in this independent mode.
                histOut[o] = (alpha << 24) | (0xE6 << 16) | (0xF0 << 8) | 0xFF;
            }
            // Thin IRE graticule at 100/75/50/25/0% (top -> bottom).
            int[] tickRows = {0, 10, 20, 29, 39};
            int[] tickAlpha = {0x56, 0x38, 0x48, 0x38, 0x56};
            for (int k = 0; k < tickRows.length; k++) {
                int row = tickRows[k];
                for (int x = 0; x < OW; x++) histOut[row * OW + x] = (tickAlpha[k] << 24) | 0xD6E4F2;
            }
        } else if (mode == 0) {
            java.util.Arrays.fill(histBinsR, 0);
            for (int i = 0; i < px.length; i++) histBinsR[Math.min(63, Math.max(0, (int) (lum[i] * 0.25f)))]++;
            int mx = 1; for (int v : histBinsR) mx = Math.max(mx, v);
            double denom = Math.log1p(mx * 0.22);
            for (int x = 0; x < OW; x++) {
                int b = Math.min(63, x * 64 / OW);
                int h = Math.max(1, (int) Math.round(Math.log1p(histBinsR[b] * 0.22) / denom * 36.0));
                for (int y = OH - h; y < OH; y++) histOut[y * OW + x] = 0xF2FFFFFF;
            }
        } else if (mode == 1) {
            java.util.Arrays.fill(histBinsR, 0); java.util.Arrays.fill(histBinsG, 0); java.util.Arrays.fill(histBinsB, 0);
            for (int c : px) {
                int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
                histBinsR[Math.min(63, r >> 2)]++; histBinsG[Math.min(63, g >> 2)]++; histBinsB[Math.min(63, b >> 2)]++;
            }
            int mr = 1, mg = 1, mb = 1; for (int i = 0; i < 64; i++) { mr = Math.max(mr, histBinsR[i]); mg = Math.max(mg, histBinsG[i]); mb = Math.max(mb, histBinsB[i]); }
            double lr = Math.log1p(mr * 0.24), lg = Math.log1p(mg * 0.24), lb = Math.log1p(mb * 0.24);
            for (int x = 0; x < OW; x++) {
                int b = Math.min(63, x * 64 / OW);
                int hr = Math.max(1, (int) Math.round(Math.log1p(histBinsR[b] * 0.24) / lr * 37.0));
                int hg = Math.max(1, (int) Math.round(Math.log1p(histBinsG[b] * 0.24) / lg * 37.0));
                int hb = Math.max(1, (int) Math.round(Math.log1p(histBinsB[b] * 0.24) / lb * 37.0));
                for (int y = OH - 38; y < OH; y++) {
                    int fromBottom = OH - 1 - y;
                    int rr = fromBottom < hr ? 236 : 0, gg = fromBottom < hg ? 236 : 0, bb = fromBottom < hb ? 236 : 0;
                    int sum = rr + gg + bb; if (sum == 0) continue;
                    int mx = Math.max(rr, Math.max(gg, bb));
                    histOut[y * OW + x] = (Math.min(255, sum * 3 / 4) << 24) | ((rr * 255 / mx) << 16) | ((gg * 255 / mx) << 8) | (bb * 255 / mx);
                }
            }
        } else {
            java.util.Arrays.fill(wfR, 0); java.util.Arrays.fill(wfG, 0); java.util.Arrays.fill(wfB, 0);
            int rot = deviceRotation;
            for (int i = 0; i < px.length; i++) {
                int sy = i / PREVIEW_AN_SW, sx = i - sy * PREVIEW_AN_SW;
                int wx;
                if (rot == 90) wx = ((PREVIEW_AN_SH - 1 - sy) * OW) / PREVIEW_AN_SH;
                else if (rot == 270) wx = (sy * OW) / PREVIEW_AN_SH;
                else if (rot == 180) wx = ((PREVIEW_AN_SW - 1 - sx) * OW) / PREVIEW_AN_SW;
                else wx = (sx * OW) / PREVIEW_AN_SW;
                wx = Math.max(0, Math.min(OW - 1, wx));
                int c = px[i];
                wfR[(((c >> 16) & 255) * OW) + wx]++; wfG[(((c >> 8) & 255) * OW) + wx]++; wfB[((c & 255) * OW) + wx]++;
            }
            float maxD = 0.0001f;
            for (int oy = 0; oy < OH; oy++) {
                int lo = ((OH - 1 - oy) * 256) / OH, hi = Math.max(lo + 1, ((OH - oy) * 256) / OH);
                for (int x = 0; x < OW; x++) {
                    int sr = 0, sg = 0, sb = 0;
                    for (int wy = lo; wy < hi; wy++) { int p = wy * OW + x; sr += wfR[p]; sg += wfG[p]; sb += wfB[p]; }
                    int o = oy * OW + x;
                    float dr = (float) Math.log1p(sr * 0.62), dg = (float) Math.log1p(sg * 0.62), db = (float) Math.log1p(sb * 0.62);
                    wfDensR[o] = dr; wfDensG[o] = dg; wfDensB[o] = db; maxD = Math.max(maxD, Math.max(dr, Math.max(dg, db)));
                }
            }
            for (int o = 0; o < OW * OH; o++) {
                float rr = wfDensR[o], gg = wfDensG[o], bb = wfDensB[o];
                float mx = Math.max(rr, Math.max(gg, bb)); if (mx <= 0.0001f) continue;
                int alpha = Math.min(244, Math.round(244f * mx / maxD));
                int r = Math.round(rr / mx * 255f), g = Math.round(gg / mx * 255f), b = Math.round(bb / mx * 255f);
                histOut[o] = (alpha << 24) | (r << 16) | (g << 8) | b;
            }
            // Subtle graticule: 25/75 solid, 50 dashed mid-gray, 100% dashed top edge.
            for (int x = 0; x < OW; x++) {
                histOut[30 * OW + x] = 0x26C8C8C8;
                histOut[10 * OW + x] = 0x26C8C8C8;
                if ((x & 3) < 2) { histOut[20 * OW + x] = 0x5CBEBEBE; histOut[x] = 0x78D0D0D0; }
            }
        }
        for (int i = 0; i < histOut.length; i++) {
            int c = histOut[i]; histRgba[i * 4] = (byte) (c >> 16); histRgba[i * 4 + 1] = (byte) (c >> 8); histRgba[i * 4 + 2] = (byte) c; histRgba[i * 4 + 3] = (byte) (c >>> 24);
        }
        histBase64 = android.util.Base64.encodeToString(histRgba, android.util.Base64.NO_WRAP);
        histBuildMs = (System.nanoTime() - t0) / 1000000f;
        if (lumaWave) {
            waveformBuildMsLast = histBuildMs;
            waveformBuildMsAvg = waveformFrames == 0 ? histBuildMs : waveformBuildMsAvg * 0.9f + histBuildMs * 0.1f;
            waveformFrames++;
        }
        histSeq++;
    }

    private void updateMeterFromLuma(float[] y) {
        int W = PREVIEW_AN_SW, H = PREVIEW_AN_SH;
        int x0 = 0, x1 = W, y0 = 0, y1 = H;
        if (meteringMode == ThymeSettings.METER_CENTER) { x0 = Math.round(W * 0.30f); x1 = Math.round(W * 0.70f); y0 = Math.round(H * 0.30f); y1 = Math.round(H * 0.70f); }
        else if (meteringMode == ThymeSettings.METER_SPOT) { x0 = Math.round(W * 0.45f); x1 = Math.round(W * 0.55f); y0 = Math.round(H * 0.45f); y1 = Math.round(H * 0.55f); }
        float sum = 0f; int n = 0;
        for (int yy = y0; yy < y1; yy++) for (int xx = x0; xx < x1; xx++) { sum += srgbLinear(y[yy * W + xx]); n++; }
        double meanLin = n > 0 ? sum / n : 0.0;
        double target = srgbLinear(METER_TARGET_Y);
        double raw = Math.log(Math.max(meanLin, 1e-8) / Math.max(target, 1e-8)) / Math.log(2.0);
        long actual = lastPreviewActualExpNs;
        if (manualShutterNs > actual && actual > 0) raw += Math.log((double) manualShutterNs / (double) actual) / Math.log(2.0);
        if (Float.isNaN(meterSmooth) || Math.abs(meterSmooth) > 100f) meterSmooth = (float) raw;
        meterSmooth += ((float) raw - meterSmooth) * 0.24f;
        long now = SystemClock.uptimeMillis();
        if (now - lastMeterUiAt < 170L) return;
        lastMeterUiAt = now;
        final String shown = meterSmooth > 3.02f ? ">+3.0" : meterSmooth < -3.02f ? "<-3.0" : (Math.abs(meterSmooth) < 0.05f ? "0.0" : String.format(Locale.US, "%+.1f", meterSmooth));
        if (!shown.equals(meterDisplay)) {
            meterDisplay = shown;
            runOnUiThread(new Runnable() { public void run() { if (isFullManual()) { evText.setText(meterDisplay); evText.setTextColor(Color.WHITE); } } });
        }
    }

    /** Counter-rotates the parameter strip text and histogram (+RAW badge) inside the portrait-locked
     *  framebuffer so they stay upright in the user's hand for 0/90/180/270 degree device orientations. */
    private void applyOverlayOrientation(int deg) {
        if (overlayAppliedDeg == deg) return;
        boolean changed = (overlayAppliedDeg != deg);
        boolean animate = changed && overlayAppliedDeg >= 0
                && histView != null && rawBadge != null
                && histView.getWidth() > 0 && rawBadge.getWidth() > 0;
        if (overlayAnimator != null) overlayAnimator.cancel();
        overlayAnimator = null;
        overlayAppliedDeg = deg;
        float rot;
        if (deg == 90) rot = -90f;
        else if (deg == 180) rot = 180f;
        else if (deg == 270) rot = 90f;
        else rot = 0f;
        final float targetRot = rot;
        boolean sideways = (deg == 90 || deg == 270);
        final int targetHT = dp(sideways ? HIST_ROT_TOP_DP : PORTRAIT_HIST_TOP_DP);
        final int targetHR = dp(sideways ? HIST_ROT_RIGHT_DP : PORTRAIT_HIST_RIGHT_DP);
        final int targetRT = dp(sideways ? RAW_ROT_TOP_DP : PORTRAIT_RAW_TOP_DP);
        final int targetRR = dp(sideways ? RAW_ROT_RIGHT_DP : PORTRAIT_RAW_RIGHT_DP);
        // Centre status exactly on RAW's measured box. In sideways pose its rotated layout centre maps to
        // user-view x=RAW centre, y=RAW bottom+gap+halfHeight so both lines stay below RAW and in preview.
        int rawW = rawBadge != null && rawBadge.getWidth() > 0 ? rawBadge.getWidth() : dp(90);
        int rawH = rawBadge != null && rawBadge.getHeight() > 0 ? rawBadge.getHeight() : dp(27);
        int statusW = dp(STATUS_WIDTH_DP);
        int statusH = status != null && status.getHeight() > 0 ? status.getHeight() : Math.round(status != null ? status.getTextSize() * 2.4f : dp(42));
        int statusGap = dp(2);
        int rawCenterX = targetRR + Math.round(rawW / 2f);
        final int targetST, targetSR;
        if (sideways) {
            int rawUserCenterX = targetRT + Math.round(rawH / 2f);
            int rawUserBottom = targetRR + Math.round(rawW / 2f) + Math.round(rawH / 2f);
            targetST = rawUserCenterX - Math.round(statusH / 2f);
            targetSR = rawUserBottom + statusGap + Math.round(statusH / 2f) - Math.round(statusW / 2f);
        } else {
            targetST = targetRT + rawH + statusGap;
            targetSR = rawCenterX - Math.round(statusW / 2f);
        }
        ThymeLogger.i(TAG, "LAYOUT_STATUS deg=" + deg + " raw=" + rawW + "x" + rawH + " status=" + statusW + "x" + statusH
                + " targetTop=" + targetST + " targetRight=" + targetSR + " rawCenterX=" + rawCenterX);
        final TextView[] pv = {wbText, fText, shutterText, isoText, evText};
        final float paramTargetRot = rot;
        if (!animate) {
            // First layout / resume with unchanged orientation: apply the final pose without animating.
            if (histView != null) {
                FrameLayout.LayoutParams h = new FrameLayout.LayoutParams(dp(HIST_W_DP), dp(HIST_H_DP));
                h.gravity = Gravity.TOP | Gravity.RIGHT;
                h.topMargin = targetHT;
                h.rightMargin = targetHR;
                histView.setLayoutParams(h);
                histView.setRotation(targetRot);
            }
            if (rawBadge != null) {
                FrameLayout.LayoutParams r = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                r.gravity = Gravity.TOP | Gravity.RIGHT;
                r.topMargin = targetRT;
                r.rightMargin = targetRR;
                rawBadge.setLayoutParams(r);
                rawBadge.setRotation(targetRot);
            }
            if (status != null) {
                FrameLayout.LayoutParams sl = (FrameLayout.LayoutParams) status.getLayoutParams();
                sl.gravity = Gravity.TOP | Gravity.RIGHT;
                sl.topMargin = targetST;
                sl.rightMargin = targetSR;
                status.setLayoutParams(sl);
                status.setPivotX(status.getWidth() > 0 ? status.getWidth() / 2f : dp(STATUS_WIDTH_DP) / 2f);
                status.setPivotY(status.getHeight() > 0 ? status.getHeight() / 2f : dp(20) / 2f);
                status.setRotation(targetRot);
            }
            if (thumb != null) {
                thumb.setPivotX(thumb.getWidth() > 0 ? thumb.getWidth() / 2f : dp(THUMB_SIZE_DP) / 2f);
                thumb.setPivotY(thumb.getHeight() > 0 ? thumb.getHeight() / 2f : dp(THUMB_SIZE_DP) / 2f);
                thumb.setRotation(targetRot);
            }
            if (autoBtn != null) {
                autoBtn.setPivotX(autoBtn.getWidth() > 0 ? autoBtn.getWidth() / 2f : dp(24));
                autoBtn.setPivotY(autoBtn.getHeight() > 0 ? autoBtn.getHeight() / 2f : dp(24));
                autoBtn.setRotation(targetRot);
            }
            if (masterBtn != null) { masterBtn.setPivotX(masterBtn.getWidth() > 0 ? masterBtn.getWidth() / 2f : dp(THUMB_SIZE_DP) / 2f); masterBtn.setPivotY(masterBtn.getHeight() > 0 ? masterBtn.getHeight() / 2f : dp(THUMB_SIZE_DP) / 2f); masterBtn.setRotation(targetRot); }
            if (topTools != null) applyTopToolsPose(deg);
            if (drawerPanel != null) applyDrawerPose(deg);
            if (countdownText != null) countdownText.setRotation(targetRot);
            if (inAppToast != null) applyInAppToastPose(deg);
            applyParamPose(deg,paramTargetRot);
            return;
        }
        // Orientation switch: one synchronized ValueAnimator drives histogram + RAW rotation/position and
        // every parameter cell's rotation from their current in-flight values to the new target pose.
        final FrameLayout.LayoutParams hLp = (FrameLayout.LayoutParams) histView.getLayoutParams();
        final FrameLayout.LayoutParams rLp = (FrameLayout.LayoutParams) rawBadge.getLayoutParams();
        final FrameLayout.LayoutParams sLp = status != null ? (FrameLayout.LayoutParams) status.getLayoutParams() : null;
        final int startHT = hLp.topMargin, startHR = hLp.rightMargin;
        final int startRT = rLp.topMargin, startRR = rLp.rightMargin;
        final int startST = sLp != null ? sLp.topMargin : targetST, startSR = sLp != null ? sLp.rightMargin : targetSR;
        final float startHistRot = histView.getRotation(), startRawRot = rawBadge.getRotation();
        final float startStatusRot = status != null ? status.getRotation() : targetRot;
        final float startThumbRot = thumb != null ? thumb.getRotation() : targetRot;
        final float startAutoRot = autoBtn != null ? autoBtn.getRotation() : targetRot;
        final float startMasterRot = masterBtn != null ? masterBtn.getRotation() : targetRot;
        final FrameLayout.LayoutParams toolsLp = topTools != null ? (FrameLayout.LayoutParams) topTools.getLayoutParams() : null;
        final int startToolsL = toolsLp != null ? toolsLp.leftMargin : 0, startToolsT = toolsLp != null ? toolsLp.topMargin : 0;
        final float startToolsRot = topTools != null ? topTools.getRotation() : targetRot;
        final float startDrawerRot = drawerPanel != null ? drawerPanel.getRotation() : targetRot;
        final float startToolsTx = topTools != null ? topTools.getTranslationX() : 0f, startToolsTy = topTools != null ? topTools.getTranslationY() : 0f;
        final float startDrawerTx = drawerPanel != null ? drawerPanel.getTranslationX() : 0f, startDrawerTy = drawerPanel != null ? drawerPanel.getTranslationY() : 0f;
        final float startFlashRot=flashBtn!=null?flashBtn.getRotation():targetRot,startMeterRot=meterBtn!=null?meterBtn.getRotation():targetRot,startMenuRot=menuBtn!=null?menuBtn.getRotation():targetRot;
        float tf=startFlashRot,tm=startMeterRot,tn=startMenuRot;
        if (topTools != null) {
            applyTopToolsPose(deg);
            if(flashBtn!=null){tf=flashBtn.getRotation();flashBtn.setRotation(startFlashRot);}
            if(meterBtn!=null){tm=meterBtn.getRotation();meterBtn.setRotation(startMeterRot);}
            if(menuBtn!=null){tn=menuBtn.getRotation();menuBtn.setRotation(startMenuRot);}
            topTools.setRotation(0f); topTools.setTranslationX(0f); topTools.setTranslationY(0f);
        }
        final float endFlashRot=tf,endMeterRot=tm,endMenuRot=tn;
        final int endToolsTx = toolsTargetTx, endToolsTy = toolsTargetTy;
        float targetDrawerTx = startDrawerTx, targetDrawerTy = startDrawerTy;
        if (drawerPanel != null) {
            applyDrawerPose(deg);
            targetDrawerTx = drawerPanel.getTranslationX(); targetDrawerTy = drawerPanel.getTranslationY();
            drawerPanel.setRotation(startDrawerRot); drawerPanel.setTranslationX(startDrawerTx); drawerPanel.setTranslationY(startDrawerTy);
        }
        final float endDrawerTx = targetDrawerTx, endDrawerTy = targetDrawerTy;
        final float startCountdownRot = countdownText != null ? countdownText.getRotation() : targetRot;
        final float startToastRot = inAppToast != null ? inAppToast.getRotation() : targetRot;
        final float startToastX = inAppToast != null ? inAppToast.getX() : 0f, startToastY = inAppToast != null ? inAppToast.getY() : 0f;
        float targetToastX = startToastX, targetToastY = startToastY;
        if (inAppToast != null && inAppToast.getVisibility() == View.VISIBLE) {
            applyInAppToastPose(deg); targetToastX = inAppToast.getX(); targetToastY = inAppToast.getY();
        }
        final float endToastX = targetToastX, endToastY = targetToastY;
        if (inAppToast != null && inAppToast.getVisibility() == View.VISIBLE) { inAppToast.setRotation(startToastRot); inAppToast.setX(startToastX); inAppToast.setY(startToastY); }
        if (masterBtn != null) { masterBtn.setPivotX(masterBtn.getWidth() > 0 ? masterBtn.getWidth() / 2f : dp(THUMB_SIZE_DP) / 2f); masterBtn.setPivotY(masterBtn.getHeight() > 0 ? masterBtn.getHeight() / 2f : dp(THUMB_SIZE_DP) / 2f); }
        if (status != null) {
            status.setPivotX(status.getWidth() / 2f); status.setPivotY(status.getHeight() / 2f);
        }
        if (thumb != null) { thumb.setPivotX(thumb.getWidth() / 2f); thumb.setPivotY(thumb.getHeight() / 2f); }
        if (autoBtn != null) {
            autoBtn.setPivotX(autoBtn.getWidth() > 0 ? autoBtn.getWidth() / 2f : dp(24));
            autoBtn.setPivotY(autoBtn.getHeight() > 0 ? autoBtn.getHeight() / 2f : dp(24));
        }
        final View[] cells = new View[pv.length];
        final float[] startCellRot = new float[pv.length];
        for (int i = 0; i < pv.length; i++) {
            if (pv[i] != null && pv[i].getParent() != null) {
                ViewGroup pc = (ViewGroup) pv[i].getParent();
                pc.setTranslationX(0f); pc.setTranslationY(0f); pc.setPivotX(pc.getWidth()/2f); pc.setPivotY(pc.getHeight()/2f);
                for (int c = 0; c < pc.getChildCount(); c++) { View child=pc.getChildAt(c); child.setRotation(0f); child.setTranslationX(0f); child.setTranslationY(0f); }
                cells[i] = pc;
                startCellRot[i] = pc.getRotation();
            }
        }
        if(paramBar!=null&&paramBarLp!=null){paramBar.setRotation(0f);paramBar.setTranslationX(0f);paramBar.setTranslationY(0f);}
        ThymeLogger.i(TAG, "OVERLAY_ANIM deg=" + deg + " rot=" + targetRot + " dur=" + OVERLAY_ANIM_MS);
        ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(OVERLAY_ANIM_MS);
        anim.setInterpolator(new AccelerateDecelerateInterpolator());
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                float t = (Float) a.getAnimatedValue();
                hLp.gravity = Gravity.TOP | Gravity.RIGHT;
                hLp.topMargin = Math.round(startHT + (targetHT - startHT) * t);
                hLp.rightMargin = Math.round(startHR + (targetHR - startHR) * t);
                histView.setLayoutParams(hLp);
                histView.setRotation(startHistRot + (targetRot - startHistRot) * t);
                rLp.gravity = Gravity.TOP | Gravity.RIGHT;
                rLp.topMargin = Math.round(startRT + (targetRT - startRT) * t);
                rLp.rightMargin = Math.round(startRR + (targetRR - startRR) * t);
                rawBadge.setLayoutParams(rLp);
                rawBadge.setRotation(startRawRot + (targetRot - startRawRot) * t);
                if (status != null && sLp != null) {
                    sLp.gravity = Gravity.TOP | Gravity.RIGHT;
                    sLp.topMargin = Math.round(startST + (targetST - startST) * t);
                    sLp.rightMargin = Math.round(startSR + (targetSR - startSR) * t);
                    status.setLayoutParams(sLp);
                    status.setRotation(startStatusRot + (targetRot - startStatusRot) * t);
                }
                if (thumb != null) thumb.setRotation(startThumbRot + (targetRot - startThumbRot) * t);
                if (autoBtn != null) autoBtn.setRotation(startAutoRot + (targetRot - startAutoRot) * t);
                if (masterBtn != null) masterBtn.setRotation(startMasterRot + (targetRot - startMasterRot) * t);
                if (topTools != null) {
                    topTools.setRotation(0f); topTools.setTranslationX(0f); topTools.setTranslationY(0f);
                    if(flashBtn!=null)flashBtn.setRotation(startFlashRot+(endFlashRot-startFlashRot)*t);
                    if(meterBtn!=null)meterBtn.setRotation(startMeterRot+(endMeterRot-startMeterRot)*t);
                    if(menuBtn!=null)menuBtn.setRotation(startMenuRot+(endMenuRot-startMenuRot)*t);
                }
                if (drawerPanel != null) {
                    drawerPanel.setRotation(startDrawerRot + (targetRot - startDrawerRot) * t);
                    drawerPanel.setTranslationX(startDrawerTx + (endDrawerTx - startDrawerTx) * t);
                    drawerPanel.setTranslationY(startDrawerTy + (endDrawerTy - startDrawerTy) * t);
                }
                if (countdownText != null) countdownText.setRotation(startCountdownRot + (targetRot - startCountdownRot) * t);
                if (inAppToast != null) {
                    inAppToast.setRotation(startToastRot + (targetRot - startToastRot) * t);
                    inAppToast.setX(startToastX + (endToastX - startToastX) * t);
                    inAppToast.setY(startToastY + (endToastY - startToastY) * t);
                }
                for (int i = 0; i < cells.length; i++) {
                    if (cells[i] != null)
                        cells[i].setRotation(startCellRot[i] + (targetRot - startCellRot[i]) * t);
                }
            }
        });
        overlayAnimator = anim;
        anim.addListener(new android.animation.AnimatorListenerAdapter(){@Override public void onAnimationEnd(android.animation.Animator a){
            if(overlayAppliedDeg==deg){applyParamPose(deg,paramTargetRot);}
        }});
        anim.start();
        return;
    }

    @Override
    protected void onResume() {
        super.onResume();
        activityResumed = true;
        if (samplerHandler != null) scheduleSamplerTick(0L);
        ThymeLogger.i(TAG, "PREVIEW_PIPE resume ticker=1 reason=onResume");
        ThymeLogger.event("LIFE", "onResume");
        long pausedFor = lifecyclePaused && lifecyclePausedAt > 0L ? SystemClock.elapsedRealtime() - lifecyclePausedAt : 0L;
        lifecyclePaused = false;
        ThymeLogger.i(TAG, "CAMERA_LIFECYCLE resume pausedForMs=" + pausedFor + " state=" + camStateName(cameraState) + " surface=" + previewSurfaceReady);
        if (worker != null) {
            final long resumeToken = ++lifecycleResumeToken;
            worker.postDelayed(new Runnable() { public void run() {
                if (lifecyclePaused || resumeToken != lifecycleResumeToken || isFinishing() || isDestroyed()) return;
                ensureCameraOnWorker("onResume");
            } }, pausedFor > 0L ? RESUME_SETTLE_MS : 0L);
        }
        if (prefs != null) {
            int g = ThymeSettings.getGridType(prefs);
            if (g != gridType) {
                gridType = g;
                if (overlay != null) overlay.invalidate();
            }
            int m = ThymeSettings.getMeteringMode(prefs);
            if (m != meteringMode) {
                meteringMode = m;
                ThymeLogger.i(TAG, "METER mode=" + m);
                applyPreviewEvNow();
            }
            String latestOutputMode = ThymeSettings.getOutputMode(prefs);
            if (!latestOutputMode.equals(outputMode)) ThymeLogger.i(TAG, "SETTINGS output_mode=" + latestOutputMode);
            outputMode = latestOutputMode;
            skipJpegOnDng = ThymeSettings.OUTPUT_DNG_ONLY.equals(outputMode);
        }
        refreshDrawerState();
        refreshAssistState("onResume");
        updateMasterButton();
        updateEvDisplay();
        refreshLatestThumbnail();
        if (overlayOrientationListener != null) {
            try { if (overlayOrientationListener.canDetectOrientation()) overlayOrientationListener.enable(); } catch (Throwable t) {}
        }
        syncDeviceRotationFromLastOrientation();
        applyOverlayOrientation(deviceRotation);
        engageLowTempChargeLimit("onResume");
    }

    @Override
    protected void onPause() {
        restoreBacklight("onPause");
        restoreLowTempChargeLimit("onPause");
        activityResumed = false;
        abortGrayProbe("paused");
        clearStagedPreview("onPause");
        samplerTickerActive = false;
        if (samplerHandler != null) samplerHandler.removeCallbacks(samplerTick);
        stopAssistLoopImmediate("onPause");
        ThymeLogger.i(TAG, "PREVIEW_PIPE stop ticker=0 reason=onPause");
        lifecyclePaused = true;
        lifecyclePausedAt = SystemClock.elapsedRealtime();
        ThymeLogger.i(TAG, "CAMERA_LIFECYCLE pause state=" + camStateName(cameraState) + " busy=" + busy + " b2=" + b2Active + " capture=" + captureCallActive);
        if (worker != null) worker.post(new Runnable() { public void run() {
            if (!lifecyclePaused) return;
            if (busy || b2Active || captureCallActive) ThymeLogger.i(TAG, "CAMERA_LIFECYCLE deferred_close active_capture=true");
            else closeCameraForLifecycle("onPause");
        } });
        ThymeLogger.event("LIFE", "onPause busy=" + busy + " b2=" + b2Active + " capture=" + captureCallActive);
        if (focusBracketActive || focusBracketArmed) stopFocusBracket("onPause");
        if (rawStackActive) stopRawStack("onPause");
        if (burstActive) stopBurst("onPause");
        else if (countdownRunning) cancelCountdown("onPause");
        if (aebArmed && !aebActive) { aebArmed = false; setStatus(""); ThymeLogger.event("AEB", "disarmed onPause"); }
        if (overlay != null) { overlay.analysisBitmap = null; overlay.postInvalidate(); }
        saveCameraState();
        if (overlayOrientationListener != null) { try { overlayOrientationListener.disable(); } catch (Throwable t) {} }
        if (!b2Active && !captureCallActive) b2SafetyReset("onPause");
        else ThymeLogger.i(TAG, "B2 SAFETY_RESET onPause_skipped active=" + b2Active + " capturing=" + captureCallActive);
        super.onPause();
    }

    private static String hapticProp(String key) {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            java.lang.reflect.Method get = sp.getMethod("get", String.class, String.class);
            Object v = get.invoke(null, key, "");
            return v == null ? "" : String.valueOf(v);
        } catch (Throwable t) { return ""; }
    }

    private static String hapticConstName(int constant) {
        switch (constant) {
            case android.view.HapticFeedbackConstants.LONG_PRESS: return "LONG_PRESS";
            case android.view.HapticFeedbackConstants.VIRTUAL_KEY: return "VIRTUAL_KEY";
            case android.view.HapticFeedbackConstants.KEYBOARD_TAP: return "KEYBOARD_TAP";
            case android.view.HapticFeedbackConstants.CLOCK_TICK: return "CLOCK_TICK";
            case android.view.HapticFeedbackConstants.CONTEXT_CLICK: return "CONTEXT_CLICK";
            case android.view.HapticFeedbackConstants.REJECT: return "REJECT";
            case android.view.HapticFeedbackConstants.CONFIRM: return "CONFIRM";
            default: return String.valueOf(constant);
        }
    }

    private void initHaptics() {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                android.os.VibratorManager vm=(android.os.VibratorManager)getSystemService(VIBRATOR_MANAGER_SERVICE);
                hapticVibrator=vm!=null?vm.getDefaultVibrator():null;
            } else hapticVibrator=(android.os.Vibrator)getSystemService(VIBRATOR_SERVICE);
            boolean has=hapticVibrator!=null&&hapticVibrator.hasVibrator();
            hapticHasAmplitude=hapticVibrator!=null&&hapticVibrator.hasAmplitudeControl();
            hapticTickPrimitive=false; hapticClickPrimitive=false; hapticLowTickPrimitive=false; hapticThudPrimitive=false;
            if(android.os.Build.VERSION.SDK_INT>=31&&hapticVibrator!=null){
                try{hapticTickPrimitive=hapticVibrator.areAllPrimitivesSupported(android.os.VibrationEffect.Composition.PRIMITIVE_TICK);}catch(Throwable ignored){}
                try{hapticClickPrimitive=hapticVibrator.areAllPrimitivesSupported(android.os.VibrationEffect.Composition.PRIMITIVE_CLICK);}catch(Throwable ignored){}
                try{hapticLowTickPrimitive=hapticVibrator.areAllPrimitivesSupported(android.os.VibrationEffect.Composition.PRIMITIVE_LOW_TICK);}catch(Throwable ignored){}
                try{hapticThudPrimitive=hapticVibrator.areAllPrimitivesSupported(android.os.VibrationEffect.Composition.PRIMITIVE_THUD);}catch(Throwable ignored){}
            }
            String effects="unavailable";
            if(android.os.Build.VERSION.SDK_INT>=31&&hapticVibrator!=null){
                try{
                    int[] ef=hapticVibrator.areEffectsSupported(android.os.VibrationEffect.EFFECT_TICK,android.os.VibrationEffect.EFFECT_CLICK,android.os.VibrationEffect.EFFECT_HEAVY_CLICK);
                    effects="TICK="+(ef.length>0&&ef[0]>0)+" CLICK="+(ef.length>1&&ef[1]>0)+" HEAVY_CLICK="+(ef.length>2&&ef[2]>0);
                }catch(Throwable t){effects="queryFail:"+t.getClass().getSimpleName();}
            }
            try{hapticGear=Math.max(0,Math.min(2,prefs.getInt("haptic_gear",1)));}catch(Throwable ignored){hapticGear=1;}
            String hmMotor = hapticProp("sys.haptic.motor");
            String hmDynamic = hapticProp("sys.haptic.dynamiceffect");
            String hmRich = hapticProp("sys.haptic.dynamiceffect.richtap");
            String hmDown = hapticProp("sys.haptic.down");
            String hmMeshLight = hapticProp("sys.haptic.mesh.light");
            String hmMeshNormal = hapticProp("sys.haptic.mesh.normal");
            String hmMeshHeavy = hapticProp("sys.haptic.mesh.heavy");
            String hmFlick = hapticProp("sys.haptic.flick.light");
            hapticModuleTuned = has && "linear".equalsIgnoreCase(hmMotor) && "true".equalsIgnoreCase(hmDynamic) && !hmDown.isEmpty();
            ThymeLogger.i(TAG,"HAPTIC_MODULE tuned="+hapticModuleTuned+" motor="+hmMotor+" dynamiceffect="+hmDynamic
                    +" richtap="+hmRich+" down="+hmDown+" mesh.light="+hmMeshLight+" mesh.normal="+hmMeshNormal
                    +" mesh.heavy="+hmMeshHeavy+" flick.light="+hmFlick
                    +" policy="+(hapticModuleTuned?"FRAMEWORK_SEMANTIC_FEEDBACK":"RAW_FALLBACK")+" rawUsage=HARDWARE_FEEDBACK");
            ThymeLogger.i(TAG,"HAPTIC_PROBE manager=default hasVibrator="+has+" hasAmplitudeControl="+hapticHasAmplitude
                    +" PRIMITIVE_TICK="+hapticTickPrimitive+" PRIMITIVE_CLICK="+hapticClickPrimitive
                    +" PRIMITIVE_LOW_TICK="+hapticLowTickPrimitive+" PRIMITIVE_THUD="+hapticThudPrimitive
                    +" EFFECTS "+effects+" path="+((hapticTickPrimitive&&hapticClickPrimitive)?"PRIMITIVE_HIGH_SCALE":"createOneShot_FULL_RANGE")
                    +" usage=HARDWARE_FEEDBACK defaultGear="+HAPTIC_GEAR_NAMES[hapticGear]+" dialGapMs="+HAPTIC_DIAL_GAP_MS);
        } catch(Throwable t){hapticVibrator=null;hapticTickPrimitive=false;hapticClickPrimitive=false;hapticLowTickPrimitive=false;hapticThudPrimitive=false;hapticHasAmplitude=false;ThymeLogger.w(TAG,"HAPTIC_PROBE fail "+t);}
    }

    /** Persisted crisp-haptic gear 0=轻脆 1=清脆 2=强劲; invoked by the lightweight settings entry. */
    private void setHapticGear(int gear) {
        hapticGear=Math.max(0,Math.min(2,gear));
        try{prefs.edit().putInt("haptic_gear",hapticGear).apply();}catch(Throwable ignored){}
        ThymeLogger.i(TAG,"HAPTIC_GEAR gear="+hapticGear+" name="+HAPTIC_GEAR_NAMES[hapticGear]);
    }

    private void hapticFire(android.os.VibrationEffect effect,String detail) {
        if(hapticVibrator==null||!hapticVibrator.hasVibrator()){ThymeLogger.i(TAG,"HAPTIC_SKIP no_vibrator "+detail);return;}
        try {
            if(android.os.Build.VERSION.SDK_INT>=33){
                hapticVibrator.vibrate(effect,android.os.VibrationAttributes.createForUsage(android.os.VibrationAttributes.USAGE_HARDWARE_FEEDBACK));
            } else hapticVibrator.vibrate(effect);
            ThymeLogger.i(TAG,"HAPTIC_FIRE "+detail+" usage=HARDWARE_FEEDBACK result=dispatched");
        } catch(Throwable t){ThymeLogger.w(TAG,"HAPTIC_FIRE_FAIL "+detail+" "+t);}
    }

    private void hapticStage(String event,int ms,int amp) {
        if(hapticVibrator==null||!hapticVibrator.hasVibrator())return;
        ms=Math.max(1,ms); amp=Math.max(1,Math.min(255,amp));
        android.os.VibrationEffect effect=android.os.VibrationEffect.createOneShot(ms,amp);
        hapticFire(effect,"event="+event+" gear="+HAPTIC_GEAR_NAMES[hapticGear]+" mode=createOneShot durationMs="+ms+" amplitude="+amp+"/255");
    }

    private int hapticConfirmConstant() {
        if (hapticGear == 0) return android.view.HapticFeedbackConstants.CLOCK_TICK;
        if (hapticGear == 2) return android.view.HapticFeedbackConstants.VIRTUAL_KEY;
        return android.os.Build.VERSION.SDK_INT >= 30 ? android.view.HapticFeedbackConstants.CONFIRM : android.view.HapticFeedbackConstants.VIRTUAL_KEY;
    }

    private int hapticDialConstant(boolean major) {
        if (!major) return hapticGear == 2 ? android.view.HapticFeedbackConstants.VIRTUAL_KEY : android.view.HapticFeedbackConstants.CLOCK_TICK;
        if (hapticGear == 0) return android.view.HapticFeedbackConstants.CONTEXT_CLICK;
        if (hapticGear == 1) return android.view.HapticFeedbackConstants.VIRTUAL_KEY;
        return hapticConfirmConstant();
    }

    /**
     * KernelSU VibratSet publishes MIUI semantic haptic routing (linear motor + dynamic RTP).
     * Route through the framework so those tuned IDs/intensity levels are used instead of a
     * generic raw one-shot; retain raw profiles as the fallback when the module is absent.
     */
    private boolean hapticSystemTuned(final String event, final int constant, final int fallbackMs, final int fallbackAmp) {
        if (!hapticModuleTuned) return false;
        final View decor = getWindow() != null ? getWindow().getDecorView() : null;
        if (decor == null) return false;
        Runnable fire = new Runnable() { public void run() {
            try {
                boolean ok = decor.performHapticFeedback(constant);
                ThymeLogger.i(TAG,"HAPTIC_FIRE event="+event+" gear="+HAPTIC_GEAR_NAMES[hapticGear]+" mode=FRAMEWORK_TUNED constant="+hapticConstName(constant)+" result="+ok+" module=linear_dynamic");
                if (!ok) hapticStage(event, fallbackMs, fallbackAmp);
            } catch (Throwable t) {
                ThymeLogger.w(TAG,"HAPTIC_TUNED_FAIL event="+event+" "+t);
                hapticStage(event, fallbackMs, fallbackAmp);
            }
        }};
        if (Looper.myLooper() == Looper.getMainLooper()) fire.run(); else runOnUiThread(fire);
        return true;
    }

    private void hapticEvent(String event, int ms, int amp, int constant) {
        if (hapticSystemTuned(event, constant, ms, amp)) return;
        hapticStage(event, ms, amp);
    }

    private void hapticShutterConfirm(){int[] p=HAPTIC_PROFILES[hapticGear];hapticEvent("SHUTTER_DOWN",p[4],p[5],hapticConfirmConstant());}
    /** One restrained crisp tick when the slow-shutter handshake warning rises; never a continuous buzz. */
    protected void hapticHandshakeWarning() {
        int[] p = HAPTIC_PROFILES[hapticGear];
        int constant = hapticGear == 2 ? android.view.HapticFeedbackConstants.VIRTUAL_KEY : android.view.HapticFeedbackConstants.CLOCK_TICK;
        hapticEvent("HANDSHAKE_WARN", Math.max(10, p[0] + 2), Math.min(230, p[1] + 10), constant);
    }
    /** Crisp short self-timer pulse on the existing Vibrator/HARDWARE_FEEDBACK engine. */
    private void hapticTimerTick(int remaining) {
        int[] p=HAPTIC_PROFILES[hapticGear];
        hapticEvent("TIMER_TICK_"+remaining, Math.max(12,p[0]+3), p[1], android.view.HapticFeedbackConstants.CLOCK_TICK);
    }
    private void hapticSlowStart(){int[] p=HAPTIC_PROFILES[hapticGear];hapticEvent("SLOW_START",p[6],p[7],android.view.HapticFeedbackConstants.CLOCK_TICK);}
    private void hapticSlowEnd(){int[] p=HAPTIC_PROFILES[hapticGear];hapticEvent("SLOW_END",p[8],p[9],hapticConfirmConstant());}
    private void hapticSaveDone(){int[] p=HAPTIC_PROFILES[hapticGear];hapticEvent("SAVE_DONE",p[10],p[11],hapticConfirmConstant());}
    private boolean isSlowPlannedExposure(){
        long ns=manualShutterNs>0?manualShutterNs:lastPreviewActualExpNs;
        return ns>=66000000L;
    }
    private void hapticFailure(){
        if(hapticVibrator==null||!hapticVibrator.hasVibrator())return;
        int[] p=HAPTIC_PROFILES[hapticGear];int p1=p[12],p2=p[13],gap=p[14],amp=p[15];
        int reject = android.os.Build.VERSION.SDK_INT >= 30 ? android.view.HapticFeedbackConstants.REJECT : android.view.HapticFeedbackConstants.LONG_PRESS;
        if(hapticSystemTuned("FAILURE_ALERT",reject,p1,amp))return;
        long[] timings={0,p1,gap,p2}; int[] amps={0,amp,0,amp};
        android.os.VibrationEffect effect=android.os.VibrationEffect.createWaveform(timings,amps,-1);
        hapticFire(effect,"event=FAILURE_ALERT gear="+HAPTIC_GEAR_NAMES[hapticGear]+" mode=createWaveform timingsMs=[0,"+p1+","+gap+","+p2+"] amplitudes=[0,"+amp+",0,"+amp+"]/255");
    }

    /** Settings test entry: reproduce this gear's shutter-confirm pulse without firing the shutter. */
    private void hapticTest(int gear) {
        setHapticGear(gear);
        int[] p=HAPTIC_PROFILES[hapticGear];
        hapticEvent("TEST",p[4],p[5],hapticConfirmConstant());
    }
    /** Reflection bridge target for the UI ruler's per-detent tactile feedback. */
    private void nativeDialHaptic(int major) { hapticTick(major != 0); }

    /** Called synchronously from RulerView ACTION_MOVE on the UI thread only for a new physical tick. */
    private void hapticTick(boolean major) {
        long now=SystemClock.uptimeMillis(), since=now-lastHapticAt;
        int[] p=HAPTIC_PROFILES[hapticGear];
        int ms=major?p[2]:p[0], amp=major?p[3]:p[1];
        long minInterval=lastDialPulseMs+HAPTIC_DIAL_GAP_MS;
        if(lastHapticAt>=0L && since<minInterval){
            ThymeLogger.i(TAG,"HAPTIC_DIAL_THROTTLE gear="+HAPTIC_GEAR_NAMES[hapticGear]+" major="+major+" sinceLastMs="+since+" prevPulseMs="+lastDialPulseMs+" gapMs="+HAPTIC_DIAL_GAP_MS+" minIntervalMs="+minInterval);
            return;
        }
        lastHapticAt=now; lastDialPulseMs=ms;
        try {
            if(hapticVibrator==null||!hapticVibrator.hasVibrator())return;
            if(hapticModuleTuned){
                hapticSystemTuned("DIAL"+(major?"_MAJOR":"_MINOR"),hapticDialConstant(major),ms,amp);
            } else if(hapticTickPrimitive&&hapticClickPrimitive&&android.os.Build.VERSION.SDK_INT>=31){
                float scale=major?1.0f:.78f;
                int primitive=major?android.os.VibrationEffect.Composition.PRIMITIVE_CLICK:android.os.VibrationEffect.Composition.PRIMITIVE_TICK;
                android.os.VibrationEffect effect=android.os.VibrationEffect.startComposition().addPrimitive(primitive,scale).compose();
                hapticFire(effect,"event=DIAL"+(major?"_MAJOR":"_MINOR")+" gear="+HAPTIC_GEAR_NAMES[hapticGear]+" mode=COMPOSED_PRIMITIVE="+(major?"CLICK":"TICK")+" scale="+scale+" minIntervalMs="+minInterval+" sinceLastMs="+since);
            } else if(hapticHasAmplitude){
                android.os.VibrationEffect effect=android.os.VibrationEffect.createOneShot(ms,amp);
                hapticFire(effect,"event=DIAL"+(major?"_MAJOR":"_MINOR")+" gear="+HAPTIC_GEAR_NAMES[hapticGear]+" mode=createOneShot durationMs="+ms+" amplitude="+amp+"/255 minIntervalMs="+minInterval+" sinceLastMs="+since);
            } else {
                if(getWindow()!=null&&getWindow().getDecorView()!=null)getWindow().getDecorView().performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                ThymeLogger.i(TAG,"HAPTIC_FIRE event=DIAL"+(major?"_MAJOR":"_MINOR")+" mode=CLOCK_TICK fallback=no_amplitude_gate");
            }
        } catch(Throwable t){ThymeLogger.w(TAG,"HAPTIC_DIAL_FAIL "+t);}
    }

    private void applyInAppToastPose(int deg) {
        if(inAppToast==null||inAppToast.getVisibility()!=View.VISIBLE)return;
        int w=inAppToast.getWidth(),h=inAppToast.getHeight();
        if(w<=0||h<=0){inAppToast.post(new Runnable(){public void run(){applyInAppToastPose(deviceRotation);}});return;}
        int sw=getResources().getDisplayMetrics().widthPixels;
        if(deg==90||deg==270){
            // User view: bottom-centre of the preview square, just above its lower edge; portrait params stay on the right.
            float userX=840f,userY=1080f-dp(11)-h/2f;
            float rawX=(deg==270)?(sw-userY):userY;
            float rawY=(deg==270)?userX:(sw-userX);
            inAppToast.setRotation(deg==270?90f:-90f); inAppToast.setX(rawX-w/2f); inAppToast.setY(rawY-h/2f);
        } else {
            float cx=sw/2f, top=PREVIEW_IMAGE_BOTTOM_PX-dp(11)-h;
            inAppToast.setRotation(deg==180?180f:0f); inAppToast.setX(cx-w/2f); inAppToast.setY(top);
        }
    }

    private void showInAppToast(final String s) {
        if(inAppToast==null)throw new IllegalStateException("in-app capsule not ready");
        final long seq=++inAppToastSeq;
        if(inAppToastAnimator!=null){try{inAppToastAnimator.cancel();}catch(Throwable ignored){}}
        inAppToast.animate().cancel();
        inAppToast.setText(s); inAppToast.setVisibility(View.VISIBLE); inAppToast.setAlpha(0f);
        inAppToast.post(new Runnable(){public void run(){if(seq==inAppToastSeq)applyInAppToastPose(deviceRotation);}});
        inAppToastAnimator=ValueAnimator.ofFloat(0f,1f); inAppToastAnimator.setDuration(100); inAppToastAnimator.setInterpolator(new AccelerateDecelerateInterpolator());
        inAppToastAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener(){public void onAnimationUpdate(ValueAnimator a){if(seq!=inAppToastSeq)return;inAppToast.setAlpha((Float)a.getAnimatedValue());}});
        inAppToastAnimator.start();
        uiHandler.removeCallbacksAndMessages(inAppToast);
        uiHandler.postAtTime(new Runnable(){public void run(){
            if(seq!=inAppToastSeq)return;
            inAppToastAnimator=ValueAnimator.ofFloat(1f,0f); inAppToastAnimator.setDuration(200); inAppToastAnimator.setInterpolator(new AccelerateDecelerateInterpolator());
            inAppToastAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener(){public void onAnimationUpdate(ValueAnimator a){if(seq!=inAppToastSeq)return;inAppToast.setAlpha((Float)a.getAnimatedValue());}});
            inAppToastAnimator.addListener(new android.animation.AnimatorListenerAdapter(){public void onAnimationEnd(android.animation.Animator a){if(seq==inAppToastSeq){inAppToast.setVisibility(View.INVISIBLE);inAppToast.setAlpha(0f);}}});
            inAppToastAnimator.start();
        }}, inAppToast, SystemClock.uptimeMillis()+1950L);
    }

    protected void toast(final String s) {
        runOnUiThread(new Runnable() { public void run() {
            try { if(inAppToast!=null&&activityResumed){ showInAppToast(s); return; } } catch (Throwable ignored) {}
            try { Toast.makeText(LegacyActivity.this, s, Toast.LENGTH_LONG).show(); } catch (Throwable t) {}
        }});
    }

    /** Window-level light feedback for Compose host: visible above the ComposeView, never a status. */
    private void systemHint(final String s) {
        try { Toast.makeText(getApplicationContext(), s, Toast.LENGTH_LONG).show(); } catch (Throwable t) {}
    }

    /** Insurance only: watcher's finally remains the primary reset/cleanup path. */
    private void b2SafetyReset(String why) {
        final ThymeB2Bridge.Session s = b2Session;
        new Thread(new Runnable() { public void run() {
            boolean ok = ThymeB2Bridge.resetOffAndClean(s);
            ThymeLogger.i(TAG, "B2 SAFETY_RESET reason=" + why + " off_clean=" + ok);
        } }, "b2reset").start();
    }

    private void setStatus(final String s) {
        ThymeLogger.i(TAG, s);
        runOnUiThread(new Runnable() {
            public void run() {
                status.setText(s);
                status.setVisibility(s == null || s.isEmpty() ? View.GONE : View.VISIBLE);
            }
        });
    }

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
        previewSurfaceReady = true;
        ThymeLogger.i(TAG, "CAMERA_SURFACE_AVAILABLE " + w + "x" + h);
        if (worker != null) worker.post(new Runnable() { public void run() { ensureCameraOnWorker("surfaceAvailable"); } });
    }
    private void configureTransform() {
        if (previewView == null) return;
        int vw = previewView.getWidth(), vh = previewView.getHeight();
        if (vw == 0 || vh == 0) return;
        android.graphics.RectF viewRect = new android.graphics.RectF(0, 0, vw, vh);
        android.graphics.RectF bufferRect = new android.graphics.RectF(0, 0, previewSize.getHeight(), previewSize.getWidth());
        float ccx = vw / 2f, ccy = vh / 2f;
        bufferRect.offset(ccx - bufferRect.centerX(), ccy - bufferRect.centerY());
        Matrix m = new Matrix();
        m.setRectToRect(viewRect, bufferRect, Matrix.ScaleToFit.FILL);
        boolean portrait = vw < vh;
        float scale, ang;
        if (portrait) {
            scale = Math.min((float) vh / previewSize.getWidth(), (float) vw / previewSize.getHeight());
            ang = 0;
        } else {
            scale = Math.min((float) vh / previewSize.getHeight(), (float) vw / previewSize.getWidth());
            ang = -90;
        }
        m.postScale(scale, scale, vw / 2f, vh / 2f);
        m.postRotate(ang, vw / 2f, vh / 2f);
        if (portrait) m.postTranslate(0, -dp(120));
        previewView.setTransform(m);
    }

    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) { /* preview stays fixed */ }
    @Override public void onConfigurationChanged(android.content.res.Configuration nc) {
        super.onConfigurationChanged(nc);
        // Overlay rotation/position is driven by the physical orientation sensor (works while the
        // Activity itself stays portrait-locked), not by Configuration.orientation.
        syncDeviceRotationFromLastOrientation();
        applyOverlayOrientation(deviceRotation);
    }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) { previewSurfaceReady = false; ThymeLogger.i(TAG, "CAMERA_SURFACE_DESTROYED"); return true; }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture st) {
        if (!activityResumed || quickReviewActive) return;
        long now = SystemClock.elapsedRealtime();
        if (lookFpsWindowStartMs == 0L) {
            lookFpsWindowStartMs = now; lookSurfaceFrames = 0; lookFpsWindowPreviewStart = previewResultFrames; return;
        }
        lookSurfaceFrames++;
        long dt = now - lookFpsWindowStartMs;
        if (dt >= 3000L) {
            float fps = lookSurfaceFrames * 1000f / Math.max(1L, dt);
            int previewFrames = previewResultFrames - lookFpsWindowPreviewStart;
            float cameraFps = previewFrames * 1000f / Math.max(1L, dt);
            lookSurfaceFps = fps;
            ThymeLogger.i(TAG, String.format(Locale.US, "LOOK_FPS look=%s renderMode=%s halationStrength=%s halationRenderMode=%s grainStrength=%s grainRenderMode=%s dtMs=%d surfaceFrames=%d surfaceFps=%.2f cameraResultFrames=%d cameraPreviewFps=%.2f quickReview=false",
                    previewLook, lookRenderMode, ThymeSettings.normalizeHalationStrength(halationStrength), halationRenderMode,
                    ThymeSettings.normalizeGrainStrength(grainStrength), grainRenderMode, dt, lookSurfaceFrames, fps, previewFrames, cameraFps));
            lookFpsWindowStartMs = now; lookSurfaceFrames = 0; lookFpsWindowPreviewStart = previewResultFrames;
        }
    }

    private static String camStateName(int s) {
        switch (s) {
            case CAM_OPENING: return "OPENING";
            case CAM_PREVIEW_CONFIG: return "PREVIEW_CONFIG";
            case CAM_READY: return "READY";
            case CAM_BACKOFF: return "BACKOFF";
            case CAM_RECONFIGURING: return "RECONFIGURING";
            default: return "CLOSED";
        }
    }

    private void camTransition(int next, String why) {
        int old = cameraState;
        cameraState = next;
        ThymeLogger.i(TAG, "CAMERA_STATE " + camStateName(old) + "->" + camStateName(next) + " gen=" + cameraGeneration + " " + why);
        if (old == CAM_READY && next != CAM_READY) abortGrayProbe("camera_reconfigure");
    }

    private static long camBackoffMs(int attempt) {
        switch (Math.min(6, Math.max(1, attempt))) {
            case 1: return 350L;
            case 2: return 700L;
            case 3: return 1400L;
            case 4: return 2800L;
            case 5: return 5000L;
            default: return 8000L;
        }
    }

    /** Worker-only, idempotent entry after cold start or resume. */
    private void ensureCameraOnWorker(String why) {
        if (lifecyclePaused || isFinishing() || isDestroyed()) {
            ThymeLogger.i(TAG, "CAMERA_ENSURE_SKIP paused=" + lifecyclePaused + " reason=" + why);
            return;
        }
        if (cameraState == CAM_OPENING || cameraState == CAM_PREVIEW_CONFIG || cameraState == CAM_READY || cameraState == CAM_RECONFIGURING) {
            ThymeLogger.i(TAG, "CAMERA_ENSURE_NOOP state=" + camStateName(cameraState) + " reason=" + why);
            return;
        }
        if (recoveringCamera || cameraState == CAM_BACKOFF) {
            ThymeLogger.i(TAG, "CAMERA_ENSURE_WAIT state=" + camStateName(cameraState) + " attempt=" + recoveryAttempts + " reason=" + why);
            return;
        }
        if (!previewSurfaceReady || previewView == null || previewView.getSurfaceTexture() == null) {
            ThymeLogger.i(TAG, "CAMERA_ENSURE_SURFACE_WAIT reason=" + why);
            return;
        }
        openCameraAndPreview();
    }

    /** Worker-only deterministic close when Activity goes to background. Invalidates every stale callback. */
    private void closeCameraForLifecycle(String reason) {
        if (!lifecyclePaused) return;
        int old = cameraState;
        int gen = ++cameraGeneration;
        recoveringCamera = false;
        recoveryAttempts = 0;
        CameraCaptureSession ps = previewSession; previewSession = null;
        if (ps != null) { try { ps.close(); } catch (Throwable ignored) {} }
        CameraCaptureSession cs = captureSession; captureSession = null;
        if (cs != null) { try { cs.close(); } catch (Throwable ignored) {} }
        CameraDevice d = device; device = null;
        if (d != null) { try { d.close(); } catch (Throwable ignored) {} }
        cameraState = CAM_CLOSED;
        lastCameraCloseAt = SystemClock.elapsedRealtime();
        ThymeLogger.i(TAG, "CAMERA_STATE " + camStateName(old) + "->CLOSED gen=" + gen + " reason=" + reason + " sessions_closed=1");
    }

    /** Worker-only. Starts one open request with a generation token; stale callbacks cannot touch current state. */
    private void openCameraAndPreview() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            setStatus("需要相机权限");
            return;
        }
        if (lifecyclePaused || isFinishing() || isDestroyed()) return;
        manualCcmPriming = false;
        manualCcmPrimeFrames = 0;
        final int gen = ++cameraGeneration;
        final long openT0 = SystemClock.elapsedRealtime();
        lastOpenStartedAt = openT0;
        recoveringCamera = false;
        cameraState = CAM_OPENING;
        ThymeLogger.i(TAG, "CAMERA_STATE OPENING gen=" + gen + " reason=openCamera0");
        try {
            setStatus("打开相机...");
            cm.openCamera("0", new CameraDevice.StateCallback() {
                public void onOpened(CameraDevice d) {
                    if (gen != cameraGeneration || lifecyclePaused || isFinishing() || isDestroyed()) {
                        ThymeLogger.i(TAG, "CAMERA_STALE_CALLBACK onOpened gen=" + gen + " current=" + cameraGeneration);
                        try { d.close(); } catch (Throwable ignored) {}
                        return;
                    }
                    device = d;
                    ThymeLogger.i(TAG, "CAMERA_OPENED gen=" + gen + " dt_ms=" + (SystemClock.elapsedRealtime() - openT0));
                    startPreviewSession(gen);
                }
                public void onDisconnected(CameraDevice d) {
                    boolean current = gen == cameraGeneration && device == d;
                    ThymeLogger.w(TAG, "CAMERA_DISCONNECTED gen=" + gen + " current=" + current + " state=" + camStateName(cameraState));
                    if (!current) { try { d.close(); } catch (Throwable ignored) {} return; }
                    device = null;
                    try { d.close(); } catch (Throwable ignored) {}
                    markActiveCaptureFailure("camera disconnected");
                    setStatus("相机断开，正在恢复预览...");
                    scheduleRecoverCamera("disconnected gen=" + gen);
                }
                public void onError(CameraDevice d, int code) {
                    boolean current = gen == cameraGeneration && device == d;
                    ThymeLogger.w(TAG, "CAMERA_ERROR code=" + code + " gen=" + gen + " current=" + current + " state=" + camStateName(cameraState));
                    if (!current) { try { d.close(); } catch (Throwable ignored) {} return; }
                    device = null;
                    try { d.close(); } catch (Throwable ignored) {}
                    markActiveCaptureFailure("camera error code=" + code);
                    setStatus("相机异常(" + code + ")，正在恢复预览...");
                    scheduleRecoverCamera("device error " + code + " gen=" + gen);
                }
            }, worker);
        } catch (Throwable t) {
            ThymeLogger.w(TAG, "CAMERA_OPEN_THROW gen=" + gen + " " + t);
            setStatus("打开失败，重试中: " + t.getMessage());
            scheduleRecoverCamera("openCamera throw gen=" + gen);
        }
    }

    /** Called from camera callbacks or worker when an in-flight still can no longer complete. */
    private void markActiveCaptureFailure(String why) {
        captureNeedReopen = true;
        clearStagedPreview("capture_failure");
        if (focusBracketActive || focusBracketArmed) stopFocusBracket("camera_error:" + why);
        if (rawStackActive) stopRawStack("camera_error:" + why);
        ThymeLogger.maybeAutoExport(LegacyActivity.this, "camera " + why);
        ThymeB2Bridge.Session bs = b2Session;
        if (bs != null) bs.fail(why);
        CountDownLatch l = activeCaptureLatch;
        if (l != null) l.countDown();
    }

    /** Thread-safe request to rebuild preview on the camera worker. */
    private void scheduleRecoverCamera(final String reason) {
        if (worker == null) return;
        worker.post(new Runnable() { public void run() { recoverCameraNow(reason); } });
    }

    /** Worker-only: invalidate old callbacks, close sessions/device, exponential backoff, then one reopen. */
    private void recoverCameraNow(String reason) {
        if (isFinishing() || isDestroyed()) return;
        if (lifecyclePaused) {
            ThymeLogger.i(TAG, "RECOVER_DEFER_PAUSED reason=" + reason);
            closeCameraForLifecycle("recover deferred");
            return;
        }
        if (recoveringCamera || cameraState == CAM_BACKOFF) {
            ThymeLogger.i(TAG, "RECOVER_COALESCED state=" + camStateName(cameraState) + " attempt=" + recoveryAttempts + " reason=" + reason);
            return;
        }
        recoveringCamera = true;
        recoveryAttempts++;
        int gen = ++cameraGeneration;
        int old = cameraState;
        CameraCaptureSession ps = previewSession; previewSession = null;
        if (ps != null) { try { ps.close(); } catch (Throwable t) {} }
        CameraCaptureSession cs = captureSession; captureSession = null;
        if (cs != null) { try { cs.close(); } catch (Throwable t) {} }
        CameraDevice d = device; device = null;
        if (d != null) { try { d.close(); } catch (Throwable t) {} }
        lastCameraCloseAt = SystemClock.elapsedRealtime();
        final long delay = camBackoffMs(recoveryAttempts);
        cameraState = CAM_BACKOFF;
        ThymeLogger.w(TAG, "CAMERA_STATE " + camStateName(old) + "->BACKOFF gen=" + gen + " attempt=" + recoveryAttempts
                + " delayMs=" + delay + " reason=" + reason);
        ThymeLogger.w(TAG, "RECOVER begin attempt=" + recoveryAttempts + " delayMs=" + delay + " gen=" + gen);
        if (worker != null) worker.postDelayed(new Runnable() { public void run() {
            if (gen != cameraGeneration || lifecyclePaused || isFinishing() || isDestroyed()) {
                ThymeLogger.i(TAG, "RECOVER_TIMER_STALE gen=" + gen + " current=" + cameraGeneration + " paused=" + lifecyclePaused);
                return;
            }
            recoveringCamera = false;
            openCameraAndPreview();
        } }, delay);
    }

    private void startPreviewSession(final int gen) {
        final CameraDevice d = device;
        if (gen != cameraGeneration || d == null || lifecyclePaused || isFinishing() || isDestroyed()) {
            ThymeLogger.i(TAG, "PREVIEW_START_SKIP gen=" + gen + " current=" + cameraGeneration + " paused=" + lifecyclePaused);
            return;
        }
        try {
            SurfaceTexture st = previewView.getSurfaceTexture();
            if (st == null || device == null) return;
            st.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
            final Surface surface = new Surface(st);
            CaptureRequest.Builder b = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            b.addTarget(surface);
            b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            applyParams(b, true);
            List<Surface> surfaces = new ArrayList<>();
            surfaces.add(surface);
            final long configureT0 = SystemClock.elapsedRealtime();
            cameraState = CAM_PREVIEW_CONFIG;
            ThymeLogger.i(TAG, "CAMERA_STATE PREVIEW_CONFIG gen=" + gen + " request=createCaptureSession");
            d.createCaptureSession(surfaces, new CameraCaptureSession.StateCallback() {
                public void onConfigured(CameraCaptureSession s) {
                    if (gen != cameraGeneration || device != d || lifecyclePaused || isFinishing() || isDestroyed()) {
                        ThymeLogger.i(TAG, "CAMERA_STALE_CALLBACK preview_onConfigured gen=" + gen + " current=" + cameraGeneration);
                        try { s.close(); } catch (Throwable ignored) {}
                        return;
                    }
                    previewSession = s;
                    try {
                        CaptureRequest.Builder rb = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                        rb.addTarget(surface);
                        rb.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
                        applyParams(rb, true);
                        s.setRepeatingRequest(rb.build(), previewCallback, worker);
                        lastCameraReadyAt = SystemClock.elapsedRealtime();
                        camTransition(CAM_READY, "gen=" + gen + " configureMs=" + (lastCameraReadyAt - configureT0)
                                + " totalOpenMs=" + (lastCameraReadyAt - lastOpenStartedAt) + " attempt=" + recoveryAttempts);
                        ThymeLogger.i(TAG, "CAMERA_PREVIEW_READY gen=" + gen + " configureMs=" + (lastCameraReadyAt - configureT0)
                                + " totalOpenMs=" + (lastCameraReadyAt - lastOpenStartedAt) + " recoveryAttempts=" + recoveryAttempts);
                        recoveringCamera = false;
                        recoveryAttempts = 0;
                        runOnUiThread(new Runnable() { public void run() { configureTransform(); } });
                        // A rebuilt preview during an active capture must not erase the b2dng watcher's
                        // "正在封装 DNG..." / "已保存 DNG" status. Only idle preview startup clears it.
                        if (!busy && !b2Active && !captureCallActive) setStatus("");
                    } catch (Throwable t) {
                        ThymeLogger.w(TAG, "CAMERA_PREVIEW_SET_REPEATING_FAIL gen=" + gen + " " + t);
                        try { s.close(); } catch (Throwable ignored) {}
                        previewSession = null;
                        setStatus("预览失败: " + t.getMessage());
                        scheduleRecoverCamera("preview repeating failed gen=" + gen);
                    }
                }
                public void onConfigureFailed(CameraCaptureSession s) {
                    if (gen != cameraGeneration) {
                        ThymeLogger.i(TAG, "CAMERA_STALE_CALLBACK preview_onConfigureFailed gen=" + gen);
                        try { s.close(); } catch (Throwable ignored) {}
                        return;
                    }
                    try { s.close(); } catch (Throwable ignored) {}
                    ThymeLogger.w(TAG, "CAMERA_PREVIEW_CONFIGURE_FAILED gen=" + gen + " dt_ms=" + (SystemClock.elapsedRealtime() - configureT0));
                    setStatus("预览配置失败，正在恢复...");
                    scheduleRecoverCamera("preview configure failed gen=" + gen);
                }
            }, worker);
        } catch (Throwable t) {
            ThymeLogger.w(TAG, "CAMERA_PREVIEW_THROW gen=" + gen + " " + t);
            setStatus("预览失败: " + t.getMessage());
            scheduleRecoverCamera("preview throw gen=" + gen);
        }
    }

    /** Tap to focus */
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (drawerPanel != null && drawerPanel.getVisibility() == View.VISIBLE) {
            if (e.getAction() == MotionEvent.ACTION_DOWN) { closeDrawer(); return true; }
            return true;
        }
        if (countdownRunning) return true;
        if (e.getAction() == MotionEvent.ACTION_UP && previewSession != null && device != null) {
            float x = e.getX(), y = e.getY();
            if (!isInsidePreviewImage(x, y)) return super.onTouchEvent(e);
            if (!fAuto) return true; // manual focus distance is owned by the F ruler
            focusX = x; focusY = y;
            overlay.invalidate();
            try {
                float nx = x / Math.max(1, previewView.getWidth());
                float ny = (y - PREVIEW_IMAGE_TOP_PX) / (float) (PREVIEW_IMAGE_BOTTOM_PX - PREVIEW_IMAGE_TOP_PX);
                nx = Math.max(0f, Math.min(1f, nx));
                ny = Math.max(0f, Math.min(1f, ny));
                focusTapNx = nx; focusTapNy = ny;
                MeteringRectangle mr = sensorRegion(nx, ny, 0.1f, MeteringRectangle.METERING_WEIGHT_MAX);
                final CameraDevice d = device;
                final CameraCaptureSession s = previewSession;
                final long minFrame = lastFrameNumber + 1;
                activeAfRegion = mr;
                afScanSeen = false;
                afTriggerStartedAt = SystemClock.uptimeMillis();
                afTriggerPending = true;
                ThymeLogger.i(TAG, "FOCUS tap nx=" + nx + " ny=" + ny + " sensorRegion="
                        + mr.getRect().toShortString() + " weight=" + mr.getMeteringWeight()
                        + " active=" + activeArrayW + "x" + activeArrayH + " orient=" + sensorOrientation
                        + " minFrame=" + minFrame);
                CaptureRequest.Builder rb = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                rb.addTarget(new Surface(previewView.getSurfaceTexture()));
                applyParams(rb, true);
                // Use the active continuous-picture pipeline for the one-shot trigger. On this HAL it
                // keeps PDAF/CAF tracking live, so a tap converges faster than switching to AF_MODE_AUTO.
                rb.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
                rb.set(CaptureRequest.CONTROL_AF_REGIONS, new MeteringRectangle[]{mr});
                if (!independentAeEnabled || maxRegionsAe < 1) rb.set(CaptureRequest.CONTROL_AE_REGIONS, new MeteringRectangle[]{mr});
                rb.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START);
                s.capture(rb.build(), previewCallback, worker);
                ThymeLogger.i(TAG, "FOCUS trigger submitted mode=CONTINUOUS_PICTURE trigger=START");
                worker.postDelayed(new Runnable() {
                    public void run() {
                        if (afTriggerPending && SystemClock.uptimeMillis() - afTriggerStartedAt > 1800L)
                            finishAfTrigger("watchdog", lastAfState, lastFocusDistance);
                    }
                }, 1900L);
            } catch (Throwable t) {
                afTriggerPending = false;
                ThymeLogger.w(TAG, "FOCUS trigger fail " + t);
            }
            worker.postDelayed(new Runnable() {
                public void run() { focusX = -1; focusY = -1; runOnUiThread(new Runnable() {
                    public void run() { overlay.invalidate(); } }); }
            }, 1200);
            return true;
        }
        return super.onTouchEvent(e);
    }

    private boolean isInsidePreviewImage(float x, float y) {
        return x >= 0f && x < previewView.getWidth()
                && y >= PREVIEW_IMAGE_TOP_PX && y < PREVIEW_IMAGE_BOTTOM_PX;
    }

    /** v0.9.26: MainActivity overrides this to gate a user shutter press on tripod stability. */
    protected boolean onTripodStabilityGate() { return false; }

    private void onShutterClick() {
        if (onTripodStabilityGate()) return;
        if (countdownRunning) {
            if (burstActive) stopBurst("用户点快门停止"); else cancelCountdown("用户点快门取消");
            return;
        }
        if (burstActive) { stopBurst("用户点快门停止"); return; }
        if (busy || b2Active) { toast("正在抓拍/封装，请稍候"); return; }
        if (lifecyclePaused || cameraState != CAM_READY || device == null || previewSession == null) {
            ThymeLogger.i(TAG, "CAMERA_BUSY_REJECT action=shutter state=" + camStateName(cameraState) + " paused=" + lifecyclePaused
                    + " attempt=" + recoveryAttempts + " device=" + (device != null) + " preview=" + (previewSession != null));
            toast("相机正在恢复，请稍候");
            return;
        }
        hapticShutterConfirm();
        if (aebArmed) {
            if (countdownSec > 0) {
                pendingCountdownAction = new Runnable() { public void run() { if (aebArmed && !aebActive) startAebSequence(); } };
                startCountdown(countdownSec, false);
            } else startAebSequence();
            return;
        }
        if (focusBracketArmed) {
            if (countdownSec > 0) {
                pendingCountdownAction = new Runnable() { public void run() { if (focusBracketArmed && !focusBracketActive) startFocusBracketSequence(); } };
                startCountdown(countdownSec, false);
            } else startFocusBracketSequence();
            return;
        }
        if (ThymeLinearRaw.isSequentialMode(rawComputeMode)) {
            if (countdownSec > 0) {
                pendingCountdownAction = new Runnable() { public void run() { if (!rawStackActive) startRawStackSequence(); } };
                startCountdown(countdownSec, false);
            } else startRawStackSequence();
            return;
        }
        if (rawMode != 0) toast("RAW10 离线抓取仍待标定，本次仅普通JPEG路径");
        if (countdownSec > 0) { startCountdown(countdownSec, false); return; }
        startCapture();
    }

    private void startCountdown(int seconds, boolean forBurst) {
        if (uiHandler == null) return;
        countdownRunning = true; countdownForBurst = forBurst; countdownRemaining = Math.max(1, seconds);
        countdownStartedAt = SystemClock.elapsedRealtime();
        countdownText.setVisibility(View.VISIBLE); countdownText.setText(String.valueOf(countdownRemaining));
        float r = deviceRotation == 90 ? -90f : deviceRotation == 270 ? 90f : deviceRotation == 180 ? 180f : 0f;
        countdownText.setRotation(r);
        ThymeLogger.event("TIMER", "countdown start sec=" + seconds + " burst=" + forBurst + " first=" + (burstTaken == 0));
        if (!forBurst) setStatus((pendingCountdownAction != null && aebArmed ? "AEB 倒计时 " : pendingCountdownAction != null && focusBracketArmed ? "包围对焦倒计时 " : pendingCountdownAction != null && ThymeLinearRaw.isSequentialMode(rawComputeMode) ? (ThymeLinearRaw.isHdrMode(rawComputeMode) ? "HDR 倒计时 · 此模式请使用静止机位拍摄 · " : "静态堆栈倒计时 · 此模式请使用静止机位拍摄 · ") : "倒计时 ") + seconds + "s · 再点快门可取消");
        hapticTimerTick(countdownRemaining);
        uiHandler.removeCallbacks(countdownTick); uiHandler.postDelayed(countdownTick, 1000L);
    }

    private final Runnable countdownTick = new Runnable() {
        @Override public void run() {
            if (!countdownRunning) return;
            countdownRemaining--;
            if (countdownRemaining > 0) {
                countdownText.setText(String.valueOf(countdownRemaining));
                hapticTimerTick(countdownRemaining);
                uiHandler.postDelayed(this, 1000L);
                return;
            }
            countdownRunning = false; countdownText.setVisibility(View.GONE);
            hapticTimerTick(0);
            ThymeLogger.event("TIMER", "countdown complete elapsedSinceStartMs=" + (SystemClock.elapsedRealtime() - countdownStartedAt) + " armingNext=true");
            if (!countdownForBurst && !burstActive) setStatus("");
            Runnable go = pendingCountdownAction;
            pendingCountdownAction = null;
            if (go != null) go.run();
            else if (!countdownForBurst && !burstActive) startCapture();
        }
    };
    private volatile Runnable pendingCountdownAction;
    private volatile long countdownStartedAt = 0L;

    private void cancelCountdown(String why) {
        boolean was = countdownRunning;
        if (was) clearStagedPreview("countdown_cancel");
        countdownRunning = false; pendingCountdownAction = null;
        if (uiHandler != null) uiHandler.removeCallbacks(countdownTick);
        if (countdownText != null) countdownText.setVisibility(View.GONE);
        if (was) setStatus("");
        if (was) { ThymeLogger.event("TIMER", "countdown cancelled reason=" + why + " remaining=" + countdownRemaining + " b2Armed=false shots=0 elapsedMs=" + (SystemClock.elapsedRealtime() - countdownStartedAt)); toast("已取消倒计时/等待"); }
    }

    private void stopBurst(String why) {
        restoreBacklight("stopBurst:" + why);
        if (rawStackActive) { stopRawStack(why); return; }
        if (focusBracketActive) { stopFocusBracket(why); return; }
        if (aebActive) { stopAeb(why); return; }
        boolean was = burstActive;
        if (was) clearStagedPreview("burst_stop");
        burstActive = false; pendingCountdownAction = null; countdownRunning = false;
        if (uiHandler != null) uiHandler.removeCallbacks(countdownTick);
        if (countdownText != null) runOnUiThread(new Runnable() { public void run() { countdownText.setVisibility(View.GONE); refreshDrawerState(); } });
        if (was) { ThymeLogger.event("BURST", "stopped reason=" + why + " taken=" + burstTaken + " failed=" + lastCaptureFailed); toast("定时连拍已停止：" + why + "（已触发 " + burstTaken + " 张）"); }
        if (was && !why.startsWith("完成") && !busy && !b2Active && !captureCallActive) setStatus("");
        refreshDrawerState();
    }

    private static int normalizeAebCount(int count) { return count == 5 ? 5 : 3; }
    private static int normalizeAebStepTenths(int tenths) { return (tenths == 5 || tenths == 10 || tenths == 20) ? tenths : 10; }
    private static String aebStepLabel(int tenths) { return String.format(Locale.US, "%.1f", tenths / 10.0); }

    /** Legacy bridge entry (3 shots); kept so v0.9.0-v0.9.8 automation remains source-compatible. */
    protected void configureAeb(int stepEv, boolean armed) { configureAebAdvanced(3, normalizeAebStepTenths(stepEv * 10), armed); }

    // ===================== v0.9.15 batch 4: focus bracketing over the shared serialized queue =====================

    protected boolean isFocusBracketSequenceRunning() { return focusBracketActive; }

    private static String focusBracketDirLabel(String direction) {
        return ThymeSettings.FOCUS_BRACKET_FAR.equals(direction) ? "远→近" : "近→远";
    }

    private static FocusBracketPlan planFocusBracket(float start, int shots, float step, String direction, float maxD) {
        FocusBracketPlan plan = new FocusBracketPlan();
        float[] unique = new float[Math.max(1, shots)];
        int count = 0;
        float hi = Math.max(0f, maxD);
        boolean nearToFar = !ThymeSettings.FOCUS_BRACKET_FAR.equals(direction);
        for (int i = 0; i < shots; i++) {
            float raw = nearToFar ? start - i * step : start + i * step;
            float target = Math.max(0f, Math.min(hi, raw));
            if (Math.abs(raw - target) > 0.0001f) plan.clamped = true;
            if (count == 0 || Math.abs(target - unique[count - 1]) > 0.0005f) {
                unique[count++] = target;
            } else {
                plan.clamped = true;
            }
        }
        plan.targets = Arrays.copyOf(unique, count);
        plan.count = count;
        return plan;
    }

    private float currentPreviewAfFocusDiopter() {
        float fd = lastFocusDistance;
        if (!Float.isFinite(fd) || fd < 0f || fd > maxFocusDiopter + 0.05f) return Float.NaN;
        return Math.max(0f, Math.min(maxFocusDiopter, fd));
    }

    /** Persists only shots/step/direction. Armed/running are volatile RAM state and never enter prefs or presets. */
    protected synchronized void configureFocusBracket(int shots, double step, String direction, boolean armed) {
        int n = ThymeSettings.normalizeFocusBracketShots(shots);
        double d = ThymeSettings.normalizeFocusBracketStep(step);
        String dir = ThymeSettings.normalizeFocusBracketDirection(direction);
        if (focusBracketActive) {
            if (!armed) stopFocusBracket("面板停止");
            else toast("包围对焦拍摄中，可点停止或按快门中止");
            return;
        }
        if (rawStackActive) {
            if (armed) toast("静态堆栈运行中，先停止再启用包围对焦");
            return;
        }
        focusBracketShots = n;
        focusBracketStep = (float) d;
        focusBracketDirection = dir;
        prefs.edit().putInt(ThymeSettings.PREF_FOCUS_BRACKET_SHOTS, n)
                .putFloat(ThymeSettings.PREF_FOCUS_BRACKET_STEP, (float) d)
                .putString(ThymeSettings.PREF_FOCUS_BRACKET_DIRECTION, dir).apply();
        boolean disarmedAeb = false, disarmedRawStack = false;
        if (armed) {
            if (aebActive) {
                focusBracketArmed = false;
                toast("AEB 拍摄中，先停止再启用包围对焦");
                ThymeLogger.event("FOCUS_BRACKET", "ARM_REJECT reason=aeb_active");
                return;
            }
            if (burstActive && !aebActive) {
                focusBracketArmed = false;
                toast("定时连拍运行中，先停止再启用包围对焦");
                ThymeLogger.event("FOCUS_BRACKET", "ARM_REJECT reason=timed_burst_active");
                return;
            }
            if (aebArmed) {
                aebArmed = false;
                disarmedAeb = true;
                ThymeLogger.event("AEB", "disarmed reason=focus_bracket_arm");
            }
            if (ThymeLinearRaw.isSequentialMode(rawComputeMode)) {
                rawComputeMode = ThymeSettings.RAW_COMPUTE_OFF;
                rawStackFactor = 0; rawStackLastOutW = 0; rawStackLastOutH = 0; rawStackTargetFrames = 0;
                rawStackPeakAccumulatorBytes = 0L; rawStackPhase = "idle";
                prefs.edit().putString(ThymeSettings.PREF_RAW_COMPUTE_MODE, rawComputeMode).apply();
                disarmedRawStack = true;
                ThymeLogger.event("LINEAR_STACK", "disarmed reason=focus_bracket_arm mode=" + ThymeSettings.RAW_COMPUTE_OFF);
            }
            if (countdownRunning) cancelCountdown("focus_bracket_arm");
            focusBracketArmed = true;
            focusBracketLastError = "";
            setStatus("包围对焦 " + n + "张 · " + focusBracketDirLabel(dir) + " · " + String.format(Locale.US, "%.2fD", d) + " · 待命 · 按快门");
            ThymeLogger.event("FOCUS_BRACKET", String.format(Locale.US,
                    "ARM shots=%d stepD=%.3f direction=%s armedPersisted=false disarmedAeb=%s maxDiopter=%.6f calibration=%s",
                    n, d, dir, disarmedAeb, maxFocusDiopter, focusCalibrationLabel(focusDistanceCalibration)));
            if (disarmedRawStack) toast("已自动解除静态堆栈待命 · 切换为包围对焦待命");
            else if (disarmedAeb) toast("已自动解除 AEB 武装 · 切换为包围对焦待命");
        } else {
            focusBracketArmed = false;
            setStatus("");
            ThymeLogger.event("FOCUS_BRACKET", String.format(Locale.US, "DISARM shots=%d stepD=%.3f direction=%s", n, d, dir));
        }
        refreshDrawerState();
    }

    protected void cancelFocusBracketFromUi() { stopFocusBracket("停止按钮"); }

    private void startFocusBracketSequence() {
        if (focusBracketActive) return;
        if (rawStackActive) {
            focusBracketArmed = false;
            toast("静态堆栈运行中，暂不能启动包围对焦");
            ThymeLogger.event("FOCUS_BRACKET", "REJECT reason=raw_stack_active");
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (aebActive || aebArmed) {
            focusBracketArmed = false;
            toast("AEB 包围曝光待命/运行中，暂不能启动包围对焦");
            ThymeLogger.event("FOCUS_BRACKET", "REJECT reason=aeb_conflict aebActive=" + aebActive + " aebArmed=" + aebArmed);
            refreshDrawerState();
            return;
        }
        if (busy || b2Active || captureCallActive || countdownRunning) {
            toast("拍摄/封装/倒计时进行中，请稍候");
            ThymeLogger.event("FOCUS_BRACKET", "REJECT reason=busy busy=" + busy + " b2=" + b2Active + " capture=" + captureCallActive + " countdown=" + countdownRunning);
            return;
        }
        if (lifecyclePaused || cameraState != CAM_READY || device == null || previewSession == null) {
            toast("相机尚未就绪，暂不能启动包围对焦");
            ThymeLogger.event("FOCUS_BRACKET", "REJECT reason=camera_not_ready state=" + camStateName(cameraState) + " paused=" + lifecyclePaused);
            return;
        }
        float start;
        String anchorSource;
        if (!fAuto) {
            start = fDiopter;
            anchorSource = "manual_mf";
            if (!Float.isFinite(start) || start < -0.0001f || start > maxFocusDiopter + 0.0001f) {
                focusBracketArmed = false;
                focusBracketLastError = "invalid_manual_focus";
                toast("当前手动对焦屈光度无效，已拒绝启动包围对焦");
                ThymeLogger.event("FOCUS_BRACKET", "REJECT reason=invalid_manual_focus start=" + start + " maxDiopter=" + maxFocusDiopter);
                refreshDrawerState();
                return;
            }
            start = Math.max(0f, Math.min(maxFocusDiopter, start));
        } else {
            start = currentPreviewAfFocusDiopter();
            anchorSource = "af_preview_locked";
            long age = previewResultLastAt > 0L ? now - previewResultLastAt : Long.MAX_VALUE;
            if (!Float.isFinite(start) || age > 750L) {
                focusBracketArmed = false;
                focusBracketLastError = "af_preview_focus_unavailable";
                toast("当前 AF 预览结果未返回有效焦点距离，已拒绝启动；请先点按对焦或改用手动对焦");
                ThymeLogger.event("FOCUS_BRACKET", "REJECT reason=af_preview_focus_unavailable lastFocusDistance=" + lastFocusDistance
                        + " previewAgeMs=" + (age == Long.MAX_VALUE ? -1L : age) + " previewFrames=" + previewResultFrames);
                setStatus("包围对焦未启动 · AF 焦点无效");
                refreshDrawerState();
                return;
            }
        }
        FocusBracketPlan plan = planFocusBracket(start, focusBracketShots, focusBracketStep, focusBracketDirection, maxFocusDiopter);
        if (plan.count < 2) {
            focusBracketArmed = false;
            focusBracketLastError = "insufficient_unique_planes";
            String msg = String.format(Locale.US, "包围对焦已拦截：边界钳位后仅 %d 个唯一焦面（clamped=%s, plannedCount=%d），至少需要 2 张", plan.count, plan.clamped, plan.count);
            toast(msg);
            setStatus("包围对焦已拦截 · 唯一焦面不足 2 张");
            ThymeLogger.event("FOCUS_BRACKET", String.format(Locale.US,
                    "PLAN_REJECT reason=insufficient_unique_planes startDiopter=%.6f direction=%s stepD=%.3f maxDiopter=%.6f requestedCount=%d clamped=%s plannedCount=%d anchorSource=%s disarmed=true",
                    start, focusBracketDirection, focusBracketStep, maxFocusDiopter, focusBracketShots, plan.clamped, plan.count, anchorSource));
            refreshDrawerState();
            return;
        }
        int lockIso = manualIso > 0 ? manualIso : (lastPreviewActualIso > 0 ? lastPreviewActualIso : lastAutoIso);
        long lockExp = manualShutterNs > 0 ? manualShutterNs : (lastPreviewActualExpNs > 0 ? lastPreviewActualExpNs : lastAutoExpNs);
        if (lockIso <= 0 || lockExp <= 0L) {
            focusBracketArmed = false;
            focusBracketLastError = "exposure_not_ready";
            toast("当前曝光结果尚未就绪，无法锁定 ISO/快门，已拒绝启动");
            ThymeLogger.event("FOCUS_BRACKET", "REJECT reason=exposure_not_ready iso=" + lockIso + " expNs=" + lockExp);
            refreshDrawerState();
            return;
        }
        lockIso = Math.max(minIso, Math.min(maxIso, lockIso));
        lockExp = Math.max(hardwareMinExposureNs, Math.min(hardwareMaxExposureNs, lockExp));

        fbSavedManualIso = manualIso;
        fbSavedManualShutterNs = manualShutterNs;
        fbSavedIsoIdx = isoIdx;
        fbSavedShutterIdx = shutterIdx;
        fbSavedFAuto = fAuto;
        fbSavedDiopter = fDiopter;
        fbSavedFSlider = fSlider;
        fbSavedAeLocked = aeLocked;
        fbSavedAwbLocked = awbLocked;
        fbSavedWbMode = wbMode;
        fbSavedWbAuto = wbAuto;
        fbSavedWbLockedGainR = wbLockedGainR;
        fbSavedWbLockedGainB = wbLockedGainB;
        focusBracketSavedValid = true;

        focusBracketSeq = ++focusBracketSeqCounter;
        focusBracketRequestedCount = focusBracketShots;
        focusBracketPlannedCount = plan.count;
        focusBracketClamped = plan.clamped;
        focusBracketTargets = Arrays.copyOf(plan.targets, plan.count);
        focusBracketAnchorDiopter = start;
        focusBracketAnchorSource = anchorSource;
        focusBracketMaxDiopterAtStart = maxFocusDiopter;
        focusBracketTolerance = Math.max(FB_TOL_FLOOR, focusBracketStep * FB_TOL_STEP_FRACTION);
        focusBracketIndex = 0;
        focusBracketDone = 0;
        focusBracketEmaShotMs = 0L;
        focusBracketEtaSec = 0L;
        focusBracketLockIso = lockIso;
        focusBracketLockExpNs = lockExp;
        focusBracketPreviewLockExpNs = Math.min(lockExp, 100000000L);
        focusBracketActualPreview = -1f;
        focusBracketCaptureTcr = -1f;
        focusBracketSettleMs = 0L;
        focusBracketDwellMs = 0L;
        focusBracketSettleFrames = 0;
        focusBracketGainStableFrames = 0;
        focusBracketSettleTimeout = false;
        focusBracketLastDngBytes = 0L;
        focusBracketLastTotalSaveMs = 0L;
        focusBracketLastGainR = focusBracketLastGainGe = focusBracketLastGainGo = focusBracketLastGainB = -1f;
        focusBracketLastError = "";
        focusBracketHardwareAwbLock = false;
        focusBracketWbFreezeMode = "existing_fixed";

        manualIso = lockIso;
        manualShutterNs = lockExp;
        if (WB_MODE_AUTO.equals(wbMode)) {
            if (awbLockAvailable) {
                awbLocked = true;
                focusBracketHardwareAwbLock = true;
                focusBracketWbFreezeMode = "hardware_awb_lock";
            } else {
                float ge = lastResultGainGe > 0.01f ? lastResultGainGe : 1f;
                float go = lastResultGainGo > 0.01f ? lastResultGainGo : ge;
                float gr = lastResultGainR > 0.01f ? lastResultGainR / ge : 1f;
                float gb = lastResultGainB > 0.01f ? lastResultGainB / go : 1.5f;
                wbLockedGainR = Math.max(0.25f, Math.min(4f, gr));
                wbLockedGainB = Math.max(0.15f, Math.min(6f, gb));
                wbMode = WB_MODE_LOCKED;
                wbAuto = false;
                awbLocked = false;
                focusBracketWbFreezeMode = "fixed_gains_fallback";
            }
        }
        fAuto = false;
        fDiopter = focusBracketTargets[0];
        fSlider = diopterToSlider(fDiopter);
        focusBracketActive = true;
        focusBracketArmed = false;
        burstActive = true;
        focusBracketPhase = "starting";
        lastCaptureFailed = false;
        closeDrawer();
        try {
            if (isoText != null) isoText.setText(String.valueOf(lockIso));
            if (shutterText != null) shutterText.setText(String.format(Locale.US, "%.2fms", lockExp / 1000000.0));
            if (fText != null) fText.setText(formatFocusDistance(fDiopter));
        } catch (Throwable ignored) {}
        updateMasterButton(); updateEvDisplay(); refreshDrawerState();
        ThymeLogger.event("FOCUS_BRACKET", String.format(Locale.US,
                "START seq=%d requestedCount=%d plannedCount=%d clamped=%s direction=%s stepD=%.3f startDiopter=%.6f anchorSource=%s maxDiopter=%.6f maxSource=%s calibration=%s approximate=%s toleranceD=%.6f lockIso=%d lockExpNs=%d previewExpNs=%d originalManualIso=%d originalManualExpNs=%d originalFAuto=%s originalDiopter=%.6f originalAeLocked=%s originalAwbLocked=%s originalWbMode=%s wbFreeze=%s armedPersisted=false",
                focusBracketSeq, focusBracketRequestedCount, focusBracketPlannedCount, focusBracketClamped, focusBracketDirection,
                focusBracketStep, start, anchorSource, maxFocusDiopter, maxFocusDiopterSource, focusCalibrationLabel(focusDistanceCalibration),
                !isFocusCalibrationExact(), focusBracketTolerance, lockIso, lockExp, focusBracketPreviewLockExpNs,
                fbSavedManualIso, fbSavedManualShutterNs, fbSavedFAuto, fbSavedDiopter, fbSavedAeLocked, fbSavedAwbLocked, fbSavedWbMode, focusBracketWbFreezeMode));
        if (focusBracketClamped) {
            toast(String.format(Locale.US, "边界钳位：实拍 %d/%d 张（clamped=true, plannedCount=%d）", plan.count, focusBracketRequestedCount, plan.count));
        }
        startFocusBracketTarget(0);
    }

    private void startFocusBracketTarget(int index) {
        if (!focusBracketActive || focusBracketTargets == null || index < 0 || index >= focusBracketPlannedCount) return;
        final int token = ++focusBracketToken;
        focusBracketIndex = index;
        focusBracketPhase = "waiting_preview";
        focusBracketTargetDiopter = focusBracketTargets[index];
        fAuto = false;
        fDiopter = focusBracketTargetDiopter;
        fSlider = diopterToSlider(fDiopter);
        long now = SystemClock.elapsedRealtime();
        focusBracketShotStartedAt = now;
        focusBracketTargetStartedMs = 0L;
        focusBracketInToleranceSinceMs = 0L;
        focusBracketSettleFrames = 0;
        focusBracketGainStableFrames = 0;
        focusBracketActualPreview = -1f;
        focusBracketCaptureTcr = -1f;
        focusBracketSettleMs = 0L;
        focusBracketDwellMs = 0L;
        focusBracketSettleTimeout = false;
        focusBracketLastDngBytes = 0L;
        focusBracketLastTotalSaveMs = 0L;
        focusBracketLastGainR = focusBracketLastGainGe = focusBracketLastGainGo = focusBracketLastGainB = -1f;
        focusBracketLastError = "";
        try { if (fText != null) fText.setText(formatFocusDistance(focusBracketTargetDiopter)); } catch (Throwable ignored) {}
        setStatus("包围对焦 " + (index + 1) + "/" + focusBracketPlannedCount + " · " + focusBracketDirLabel(focusBracketDirection) + " · 等待马达收敛…");
        final int targetIndex = index;
        if (worker != null) worker.post(new Runnable() { public void run() { beginFocusBracketTargetOnWorker(token, targetIndex); } });
    }

    private void beginFocusBracketTargetOnWorker(final int token, final int index) {
        if (!focusBracketActive || token != focusBracketToken || !"waiting_preview".equals(focusBracketPhase)) return;
        if (device == null || previewSession == null || cameraState != CAM_READY || lifecyclePaused) {
            long waited = SystemClock.elapsedRealtime() - focusBracketShotStartedAt;
            if (waited > FB_SETTLE_TIMEOUT_MS) {
                failFocusBracketSettle(token, "preview_unavailable");
            } else if (worker != null) {
                worker.postDelayed(new Runnable() { public void run() { beginFocusBracketTargetOnWorker(token, index); } }, 30L);
            }
            return;
        }
        long now = SystemClock.elapsedRealtime();
        focusBracketTargetStartedMs = now;
        focusBracketInToleranceSinceMs = 0L;
        focusBracketSettleFrames = 0;
        focusBracketGainStableFrames = 0;
        focusBracketLastGainR = focusBracketLastGainGe = focusBracketLastGainGo = focusBracketLastGainB = -1f;
        focusBracketPhase = "settling";
        pushPreviewRequest();
        ThymeLogger.event("FOCUS_BRACKET", String.format(Locale.US,
                "TARGET seq=%d k/N=%d/%d requestedDiopter=%.6f toleranceD=%.6f timeoutMs=%d dwellMs=%d minFrames=%d phase=settling",
                focusBracketSeq, index + 1, focusBracketPlannedCount, focusBracketTargetDiopter, focusBracketTolerance, FB_SETTLE_TIMEOUT_MS, FB_SETTLE_DWELL_MS, FB_SETTLE_MIN_FRAMES));
        if (worker != null) worker.postDelayed(new Runnable() { public void run() {
            if (token == focusBracketToken && focusBracketActive && ("waiting_preview".equals(focusBracketPhase) || "settling".equals(focusBracketPhase))) {
                failFocusBracketSettle(token, "watchdog");
            }
        } }, FB_SETTLE_TIMEOUT_MS + 30L);
    }

    private void onFocusBracketPreviewFrame(Float focusDist, RggbChannelVector gains) {
        if (!focusBracketActive || !"settling".equals(focusBracketPhase)) return;
        long now = SystemClock.elapsedRealtime();
        if (focusDist == null || !Float.isFinite(focusDist) || focusDist < 0f) return;
        focusBracketActualPreview = focusDist;
        if (gains != null) {
            float r = gains.getRed(), ge = gains.getGreenEven(), go = gains.getGreenOdd(), b = gains.getBlue();
            if (focusBracketLastGainR > 0f && Math.abs(r - focusBracketLastGainR) <= 1e-5f && Math.abs(ge - focusBracketLastGainGe) <= 1e-5f
                    && Math.abs(go - focusBracketLastGainGo) <= 1e-5f && Math.abs(b - focusBracketLastGainB) <= 1e-5f) {
                focusBracketGainStableFrames++;
            } else {
                focusBracketGainStableFrames = 0;
            }
            focusBracketLastGainR = r; focusBracketLastGainGe = ge; focusBracketLastGainGo = go; focusBracketLastGainB = b;
        }
        boolean inTolerance = Math.abs(focusDist - focusBracketTargetDiopter) <= focusBracketTolerance;
        boolean wbReady = !focusBracketHardwareAwbLock || Boolean.TRUE.equals(lastResultAwbLock);
        boolean aeReady = lastPreviewActualIso == focusBracketLockIso
                && Math.abs(lastPreviewActualExpNs - focusBracketPreviewLockExpNs) <= Math.max(2000L, focusBracketPreviewLockExpNs / 100L);
        boolean gainsReady = gains != null && focusBracketGainStableFrames >= 1;
        if (!inTolerance || !wbReady || !aeReady || !gainsReady) {
            focusBracketInToleranceSinceMs = 0L;
            focusBracketSettleFrames = 0;
            return;
        }
        if (focusBracketInToleranceSinceMs == 0L) focusBracketInToleranceSinceMs = now;
        focusBracketSettleFrames++;
        if (focusBracketSettleFrames < FB_SETTLE_MIN_FRAMES || now - focusBracketInToleranceSinceMs < FB_SETTLE_DWELL_MS) return;
        final int token = focusBracketToken;
        focusBracketActualPreview = focusDist;
        focusBracketSettleMs = Math.max(0L, now - focusBracketTargetStartedMs);
        focusBracketDwellMs = Math.max(0L, now - focusBracketInToleranceSinceMs);
        focusBracketPhase = "arming";
        focusBracketSettleTimeout = false;
        ThymeLogger.event("FOCUS_BRACKET", String.format(Locale.US,
                "SETTLED seq=%d k/N=%d/%d requestedDiopter=%.6f actualPreviewDiopter=%.6f errD=%.6f settleMs=%d dwellMs=%d settleFrames=%d gainStableFrames=%d iso=%d expNs=%d previewReqExpNs=%d awbLock=%s",
                focusBracketSeq, focusBracketIndex + 1, focusBracketPlannedCount, focusBracketTargetDiopter, focusDwellValue(focusDist),
                Math.abs(focusDist - focusBracketTargetDiopter), focusBracketSettleMs, focusBracketDwellMs, focusBracketSettleFrames,
                focusBracketGainStableFrames, lastPreviewActualIso, lastPreviewActualExpNs, focusBracketPreviewLockExpNs, String.valueOf(lastResultAwbLock)));
        runOnUiThread(new Runnable() { public void run() {
            if (!focusBracketActive || token != focusBracketToken || !"arming".equals(focusBracketPhase)) return;
            if (busy || b2Active || captureCallActive || device == null || lifecyclePaused || cameraState != CAM_READY) {
                focusBracketLastError = "capture_start_rejected";
                stopFocusBracket("capture_start_rejected");
                return;
            }
            focusBracketPhase = "capturing";
            focusBracketCaptureTcr = -1f;
            startCapture();
        }});
    }

    private static float focusDwellValue(float v) { return v; }

    private void logFocusBracketTimeout(String reason) {
        float r = focusBracketLastGainR, ge = focusBracketLastGainGe, go = focusBracketLastGainGo, b = focusBracketLastGainB;
        ThymeLogger.event("FOCUS_BRACKET_STEP", String.format(Locale.US,
                "seq=%d k/N=%d/%d direction=%s requestedDiopter=%.6f actualPreviewDiopter=%.6f captureTcrDiopter=%.6f settleMs=%d dwellMs=%d settleFrames=%d settleTimeout=true iso=%d expNs=%d gains=%.6f,%.6f,%.6f,%.6f dngBytes=0 totalSaveMs=0 toleranceD=%.6f status=aborted_settle_timeout reason=%s clamped=%s plannedCount=%d requestedCount=%d wbFreeze=%s",
                focusBracketSeq, focusBracketIndex + 1, focusBracketPlannedCount, focusBracketDirection, focusBracketTargetDiopter,
                focusBracketActualPreview, -1f, focusBracketSettleMs, focusBracketDwellMs, focusBracketSettleFrames,
                focusBracketLockIso, focusBracketLockExpNs, r, ge, go, b, focusBracketTolerance, reason, focusBracketClamped,
                focusBracketPlannedCount, focusBracketRequestedCount, focusBracketWbFreezeMode));
    }

    private void logFocusBracketStepSuccess(boolean captureInTolerance) {
        float r = focusBracketLastGainR, ge = focusBracketLastGainGe, go = focusBracketLastGainGo, b = focusBracketLastGainB;
        float previewErr = focusBracketActualPreview >= 0f ? Math.abs(focusBracketActualPreview - focusBracketTargetDiopter) : -1f;
        float captureErr = Float.isFinite(focusBracketCaptureTcr) && focusBracketCaptureTcr >= 0f ? Math.abs(focusBracketCaptureTcr - focusBracketTargetDiopter) : -1f;
        ThymeLogger.event("FOCUS_BRACKET_STEP", String.format(Locale.US,
                "seq=%d k/N=%d/%d direction=%s requestedDiopter=%.6f actualPreviewDiopter=%.6f captureTcrDiopter=%.6f settleMs=%d dwellMs=%d settleFrames=%d settleTimeout=false iso=%d expNs=%d gains=%.6f,%.6f,%.6f,%.6f dngBytes=%d totalSaveMs=%d toleranceD=%.6f actualPreviewErrD=%.6f captureErrD=%.6f captureWithinTolerance=%s status=%s clamped=%s plannedCount=%d requestedCount=%d wbFreeze=%s",
                focusBracketSeq, focusBracketIndex + 1, focusBracketPlannedCount, focusBracketDirection, focusBracketTargetDiopter,
                focusBracketActualPreview, focusBracketCaptureTcr, focusBracketSettleMs, focusBracketDwellMs, focusBracketSettleFrames,
                focusBracketLockIso, focusBracketLockExpNs, r, ge, go, b, focusBracketLastDngBytes, focusBracketLastTotalSaveMs,
                focusBracketTolerance, previewErr, captureErr, captureInTolerance, captureInTolerance ? "ok" : "capture_tcr_out_of_tolerance",
                focusBracketClamped, focusBracketPlannedCount, focusBracketRequestedCount, focusBracketWbFreezeMode));
    }

    private void failFocusBracketSettle(int token, String reason) {
        if (token != focusBracketToken || !focusBracketActive) return;
        if (!"waiting_preview".equals(focusBracketPhase) && !"settling".equals(focusBracketPhase)) return;
        focusBracketSettleTimeout = true;
        focusBracketPhase = "timeout";
        focusBracketSettleMs = focusBracketTargetStartedMs > 0L ? Math.max(0L, SystemClock.elapsedRealtime() - focusBracketTargetStartedMs) : 0L;
        focusBracketDwellMs = focusBracketInToleranceSinceMs > 0L ? Math.max(0L, SystemClock.elapsedRealtime() - focusBracketInToleranceSinceMs) : 0L;
        focusBracketLastError = "settle_timeout:" + reason;
        logFocusBracketTimeout(reason);
        stopFocusBracket("settle_timeout");
    }

    private void onFocusBracketShotFinished() {
        if (!focusBracketActive) return;
        if (lastCaptureFailed) { stopFocusBracket("capture_failed"); return; }
        int n = focusBracketPlannedCount;
        focusBracketDone = Math.max(focusBracketDone, Math.min(n, focusBracketIndex + 1));
        long dur = Math.max(1L, SystemClock.elapsedRealtime() - focusBracketShotStartedAt);
        focusBracketEmaShotMs = focusBracketEmaShotMs <= 0L ? dur : Math.round(focusBracketEmaShotMs * 0.6 + dur * 0.4);
        int remaining = Math.max(0, n - focusBracketDone);
        focusBracketEtaSec = remaining == 0 ? 0L : Math.max(1L, Math.round(focusBracketEmaShotMs * remaining / 1000.0));
        float cap = focusBracketCaptureTcr;
        boolean capOk = Float.isFinite(cap) && cap >= 0f && Math.abs(cap - focusBracketTargetDiopter) <= focusBracketTolerance;
        logFocusBracketStepSuccess(capOk);
        ThymeLogger.event("FOCUS_BRACKET", "PROGRESS seq=" + focusBracketSeq + " done=" + focusBracketDone + "/" + n + " shotMs=" + dur
                + " emaShotMs=" + focusBracketEmaShotMs + " remaining=" + remaining + " etaSec=" + focusBracketEtaSec);
        if (!capOk) {
            focusBracketLastError = "capture_tcr_out_of_tolerance";
            stopFocusBracket("capture_focus_mismatch");
            return;
        }
        if (focusBracketDone >= n) {
            focusBracketActive = false;
            focusBracketArmed = false;
            burstActive = false;
            focusBracketToken++;
            focusBracketPhase = "complete";
            restoreFocusBracketBaseline();
            restoreBacklight("focus_bracket_complete");
            ThymeLogger.event("FOCUS_BRACKET", "COMPLETE seq=" + focusBracketSeq + " shots=" + n + "/" + focusBracketRequestedCount
                    + " clamped=" + focusBracketClamped + " restored=true b2_mode=off armedPersisted=false");
            setStatus("包围对焦完成 · " + n + " 张");
            refreshDrawerState();
            return;
        }
        focusBracketPhase = "between";
        startFocusBracketTarget(focusBracketDone);
    }

    private void restoreFocusBracketBaseline() {
        if (!focusBracketSavedValid) return;
        manualIso = fbSavedManualIso;
        manualShutterNs = fbSavedManualShutterNs;
        isoIdx = fbSavedIsoIdx;
        shutterIdx = fbSavedShutterIdx;
        fAuto = fbSavedFAuto;
        fDiopter = fbSavedDiopter;
        fSlider = fbSavedFSlider;
        aeLocked = fbSavedAeLocked;
        awbLocked = fbSavedAwbLocked;
        wbMode = fbSavedWbMode;
        wbAuto = fbSavedWbAuto;
        wbLockedGainR = fbSavedWbLockedGainR;
        wbLockedGainB = fbSavedWbLockedGainB;
        focusBracketHardwareAwbLock = false;
        focusBracketSavedValid = false;
        runOnUiThread(new Runnable() { public void run() {
            try {
                if (isoText != null) isoText.setText(manualIso > 0 ? String.valueOf(manualIso) : "AUTO");
                if (shutterText != null) shutterText.setText(manualShutterNs > 0 ? SHUTTER_PRESETS_TXT[Math.max(0, Math.min(SHUTTER_PRESETS_TXT.length - 1, shutterIdx))] : "AUTO");
                if (wbText != null) wbText.setText(WB_MODE_MANUAL.equals(wbMode) ? (wbTempK + "K") : WB_MODE_LOCKED.equals(wbMode) ? "GREY" : "AUTO");
                if (fText != null) fText.setText(fAuto ? "AUTO" : formatFocusDistance(fDiopter));
                saveCameraState(); updateMasterButton(); updateEvDisplay(); logParameterChange(true);
                if (!lifecyclePaused) applyPreviewEvNow();
            } catch (Throwable t) { ThymeLogger.w(TAG, "FOCUS_BRACKET_RESTORE_UI fail " + t); }
        }});
    }

    private synchronized void stopFocusBracket(String why) {
        boolean wasActive = focusBracketActive;
        boolean wasArmed = focusBracketArmed;
        if (!wasActive && !wasArmed) return;
        boolean inFlight = busy || b2Active || captureCallActive;
        restoreBacklight("focus_bracket_stop:" + why);
        focusBracketActive = false;
        focusBracketArmed = false;
        burstActive = false;
        focusBracketToken++;
        if (countdownRunning) cancelCountdown("focus_bracket_stop");
        pendingCountdownAction = null;
        clearStagedPreview("focus_bracket_stop");
        focusBracketPhase = "cancelled";
        if (wasActive) restoreFocusBracketBaseline();
        focusBracketEtaSec = 0L;
        ThymeLogger.event("FOCUS_BRACKET", "CANCEL reason=" + why + " completed=" + focusBracketDone + "/" + focusBracketPlannedCount
                + " inFlight=" + inFlight + " allowInFlightFinish=" + inFlight + " futureFramesSuppressed=true restored=" + wasActive
                + " b2_mode=request_off armedWas=" + wasArmed);
        if (!"onDestroy".equals(why)) {
            String msg;
            if ("settle_timeout".equals(why)) msg = "包围对焦已安全中止 · 马达未在 " + FB_SETTLE_TIMEOUT_MS + "ms 内收敛，未触发抓拍";
            else if ("capture_focus_mismatch".equals(why)) msg = "包围对焦已中止 · 成片对焦回读超出容差";
            else if (why != null && why.startsWith("camera_error")) msg = "相机异常，包围对焦已中止并还原原参数";
            else if ("capture_failed".equals(why) || why != null && why.contains("B2")) msg = "抓拍/B2 失败，包围对焦已中止并还原原参数";
            else if (inFlight) msg = "包围对焦已停止 · 在途帧安全收尾，不再触发后续帧";
            else msg = "包围对焦已停止 · 已还原原参数";
            setStatus(inFlight && "停止按钮".equals(why) ? "包围对焦已停止 · 在途帧收尾中…" : "");
            toast(msg);
            runOnUiThread(new Runnable() { public void run() { refreshDrawerState(); } });
        }
    }

    protected JSONObject focusBracketStateJson() {
        JSONObject o = new JSONObject();
        try {
            boolean active = focusBracketActive;
            float anchor = Float.NaN;
            String source = "none";
            boolean avail = false;
            FocusBracketPlan plan = null;
            if (active && focusBracketTargets != null) {
                anchor = focusBracketAnchorDiopter;
                source = focusBracketAnchorSource;
                avail = true;
                plan = new FocusBracketPlan();
                plan.targets = Arrays.copyOf(focusBracketTargets, focusBracketPlannedCount);
                plan.count = focusBracketPlannedCount;
                plan.clamped = focusBracketClamped;
            } else {
                if (!fAuto) {
                    anchor = fDiopter;
                    source = "manual_mf";
                    avail = Float.isFinite(anchor) && anchor >= 0f && anchor <= maxFocusDiopter + 0.0001f;
                } else {
                    anchor = currentPreviewAfFocusDiopter();
                    source = Float.isFinite(anchor) ? "af_preview" : "none";
                    avail = Float.isFinite(anchor);
                }
                if (avail) plan = planFocusBracket(anchor, focusBracketShots, focusBracketStep, focusBracketDirection, maxFocusDiopter);
            }
            int plannedCount = plan == null ? 0 : plan.count;
            boolean clamped = plan != null && plan.clamped;
            o.put("configuredShots", focusBracketShots);
            o.put("stepDiopter", (double) focusBracketStep);
            o.put("direction", focusBracketDirection);
            o.put("armed", focusBracketArmed);
            o.put("active", active);
            o.put("done", focusBracketDone);
            o.put("index", focusBracketIndex);
            o.put("seq", focusBracketSeq);
            o.put("phase", focusBracketPhase);
            o.put("etaSec", focusBracketEtaSec);
            o.put("emaShotMs", focusBracketEmaShotMs);
            o.put("maxDiopter", (double) maxFocusDiopter);
            o.put("maxDiopterSource", maxFocusDiopterSource);
            o.put("hyperfocalDiopter", (double) hyperfocalDiopter);
            o.put("calibration", focusCalibrationLabel(focusDistanceCalibration));
            o.put("approximate", !isFocusCalibrationExact());
            o.put("anchorAvailable", avail);
            o.put("anchorSource", source);
            o.put("anchorDiopter", avail ? (double) anchor : -1.0);
            JSONArray arr = new JSONArray();
            if (plan != null) for (float target : plan.targets) arr.put((double) target);
            o.put("plannedTargets", arr);
            o.put("plannedCount", plannedCount);
            o.put("clamped", clamped);
            o.put("requestedCount", active ? focusBracketRequestedCount : focusBracketShots);
            o.put("toleranceD", (double) (active ? focusBracketTolerance : Math.max(FB_TOL_FLOOR, focusBracketStep * FB_TOL_STEP_FRACTION)));
            o.put("settleTimeoutMs", FB_SETTLE_TIMEOUT_MS);
            o.put("settleDwellMs", FB_SETTLE_DWELL_MS);
            o.put("settleMinFrames", FB_SETTLE_MIN_FRAMES);
            o.put("targetDiopter", (double) focusBracketTargetDiopter);
            o.put("actualPreviewDiopter", (double) focusBracketActualPreview);
            o.put("captureTcrDiopter", (double) focusBracketCaptureTcr);
            o.put("settleMs", focusBracketSettleMs);
            o.put("dwellMs", focusBracketDwellMs);
            o.put("settleFrames", focusBracketSettleFrames);
            o.put("settleTimeout", focusBracketSettleTimeout);
            o.put("wbFreezeMode", focusBracketWbFreezeMode);
            o.put("lastError", focusBracketLastError);
        } catch (Throwable t) {
            try { o.put("error", t.toString()); } catch (Throwable ignored) {}
        }
        return o;
    }

    // ===================== v0.9.16 batch 5: LinearRaw binning / static stack =====================

    protected boolean isRawStackSequenceRunning() { return rawStackActive; }

    private static String rawComputeModeLabel(String mode) {
        if (ThymeLinearRaw.MODE_BIN2.equals(mode)) return "BIN 2×2 · 27MP";
        if (ThymeLinearRaw.MODE_BIN3.equals(mode)) return "BIN 3×3 · 12MP";
        if (ThymeLinearRaw.MODE_STACK2.equals(mode)) return "STACK 2×2 · 27MP";
        if (ThymeLinearRaw.MODE_STACK3.equals(mode)) return "STACK 3×3 · 12MP";
        if (ThymeLinearRaw.MODE_HDR2.equals(mode)) return "HDR 2×2 · 27MP";
        if (ThymeLinearRaw.MODE_HDR3.equals(mode)) return "HDR 3×3 · 12MP";
        if (ThymeLinearRaw.MODE_MONO108.equals(mode)) return "黑白 · 108MP";
        return "OFF · 108MP";
    }

    /** Persists only raw_compute_mode/raw_stack_frames. Running/accumulator state is RAM-only. */
    protected synchronized void configureRawCompute(String mode, int frames) {
        if (!ThymeSettings.isValidRawComputeMode(mode)) {
            ThymeLogger.event("RAW_COMPUTE", "REJECT reason=invalid_mode mode=" + mode);
            toast("非法计算 RAW 模式");
            return;
        }
        if (!ThymeSettings.isValidRawStackFrames(frames)) {
            ThymeLogger.event("RAW_COMPUTE", "REJECT reason=invalid_stack_frames frames=" + frames);
            toast("堆栈帧数只支持 3 或 5");
            return;
        }
        if (isJpegOnlyOutput() && !ThymeSettings.RAW_COMPUTE_OFF.equals(mode)) {
            rawComputeMode = ThymeSettings.RAW_COMPUTE_OFF;
            applyPreviewEffect("raw_compute_bypass_jpeg_only");
            ThymeLogger.event("RAW_COMPUTE", "BYPASS reason=jpeg_only requested=" + mode + " effective=off applied=false");
            toast("仅JPEG输出：计算 RAW 已旁路，仅 DNG 模式可用");
            return;
        }
        if (rawStackActive) {
            toast("静态堆栈运行中，请先停止");
            ThymeLogger.event("RAW_COMPUTE", "REJECT reason=stack_active requestedMode=" + mode);
            return;
        }
        if (busy || b2Active || captureCallActive || countdownRunning) {
            toast("拍摄、封装或倒计时进行中，暂不能切换计算 RAW");
            ThymeLogger.event("RAW_COMPUTE", "REJECT reason=busy requestedMode=" + mode);
            return;
        }
        boolean disarmedAeb = false, disarmedFocus = false;
        if (ThymeLinearRaw.isSequentialMode(mode)) {
            if (aebActive || focusBracketActive) {
                toast("AEB/包围对焦运行中，先停止再选择堆栈/HDR");
                ThymeLogger.event("RAW_COMPUTE", "REJECT reason=sequence_active aebActive=" + aebActive + " focusBracketActive=" + focusBracketActive);
                return;
            }
            if (aebArmed) {
                aebArmed = false; disarmedAeb = true;
                ThymeLogger.event("AEB", "disarmed reason=raw_stack_select");
            }
            if (focusBracketArmed) {
                focusBracketArmed = false; disarmedFocus = true;
                ThymeLogger.event("FOCUS_BRACKET", "disarmed reason=raw_stack_select");
            }
        }
        rawComputeMode = mode;
        rawStackFrames = frames;
        prefs.edit().putString(ThymeSettings.PREF_RAW_COMPUTE_MODE, mode)
                .putInt(ThymeSettings.PREF_RAW_STACK_FRAMES, frames).apply();
        rawStackFactor = ThymeLinearRaw.factorForMode(mode);
        rawStackTargetFrames = ThymeLinearRaw.framesForMode(mode, frames);
        boolean mono = ThymeLinearRaw.isMonoMode(mode);
        rawStackLastOutW = mono ? ThymeLinearRaw.MONO_WIDTH : rawStackFactor == 0 ? 0 : ThymeLinearRaw.outputWidth(rawStackFactor);
        rawStackLastOutH = mono ? ThymeLinearRaw.MONO_HEIGHT : rawStackFactor == 0 ? 0 : ThymeLinearRaw.outputHeight(rawStackFactor);
        rawStackLastFrames = rawStackTargetFrames;
        rawStackPeakAccumulatorBytes = ThymeLinearRaw.nativeAccumulatorBytes(mode, rawStackFactor);
        rawStackLastError = "";
        rawStackPhase = "idle";
        boolean stack = ThymeLinearRaw.isSequentialMode(mode);
        boolean hdr = ThymeLinearRaw.isHdrMode(mode);
        String warning = stack ? "此模式请使用静止机位拍摄" : "none";
        ThymeLogger.event("RAW_COMPUTE", "CONFIG mode=" + mode + " stackFrames=" + frames + " factor=" + rawStackFactor
                + " outW=" + rawStackLastOutW + " outH=" + rawStackLastOutH + " warning=\"" + warning + "\""
                + " armedPersisted=false lscPolicy=" + (mono ? "mono108_linear_no_cfa_no_lsc" : rawStackFactor > 0 ? "skip_bayer_gainmap_neutral_linear" : "legacy_cfa_unchanged")
                + " mono=" + mono + " monoFilter=" + rawMonoFilter
                + " disarmedAeb=" + disarmedAeb + " disarmedFocus=" + disarmedFocus);
        if (stack) {
            String msg = "此模式请使用静止机位拍摄";
            setStatus(msg + " · " + rawComputeModeLabel(mode) + " · " + (hdr ? "3 曝光" : frames + " 帧"));
            toast(msg + (disarmedAeb ? " · 已解除 AEB 待命" : "") + (disarmedFocus ? " · 已解除包围对焦待命" : ""));
        } else if (ThymeLinearRaw.MODE_BIN2.equals(mode) || ThymeLinearRaw.MODE_BIN3.equals(mode)) {
            String msg = "计算 RAW · " + rawComputeModeLabel(mode) + " · 单帧 Linear DNG";
            // Mode selection is transient feedback, not capture progress: never populate the
            // long-lived status line that drives the Compose CaptureStatus capsule.
            String hint = msg + " · 暂跳过 Bayer LSC Opcode，中性线性输出";
            ThymeLogger.event("RAW_COMPUTE", "HINT mode=" + mode + " text=\"" + hint + "\"");
            systemHint(hint);
        } else if (mono) {
            // Short window-level Toast only; the panel, settings page and snapshot disclaimer
            // keep the full S5KHMX CFA synthesis wording. A long parenthetical was clipped in portrait.
            String hint = "计算 RAW · 黑白 · 108MP";
            ThymeLogger.event("RAW_COMPUTE", "HINT mode=mono108 text=\"" + hint + "\" filter=" + rawMonoFilter + " requiresStatic=false sequential=false");
            systemHint(hint);
        } else {
            // Clear only a stale native status; the off confirmation itself is toast-only.
            setStatus("");
            String hint = "计算 RAW 已关闭 · 恢复原 108MP CFA 路径";
            ThymeLogger.event("RAW_COMPUTE", "HINT mode=off text=\"" + hint + "\"");
            systemHint(hint);
        }
        applyPreviewEffect("raw_compute:" + mode);
        refreshDrawerState();
    }

    /** Persists raw_mono_filter and immediately re-applies the GPU mono preview when mono108 is active. */
    protected synchronized boolean configureRawMonoFilter(String value, String reason) {
        String v = ThymeSettings.normalizeRawMonoFilter(value);
        rawMonoFilter = v;
        prefs.edit().putString(ThymeSettings.PREF_RAW_MONO_FILTER, v).apply();
        boolean monoActive = ThymeLinearRaw.isMonoMode(rawComputeMode);
        if (monoActive) applyPreviewEffect("raw_mono_filter:" + v);
        double[] w = ThymeSettings.rawMonoWeights(v);
        ThymeLogger.event("MONO_RAW_CONFIG", String.format(Locale.US,
                "filter=%s label=\"%s\" weights=%.4f,%.4f,%.4f mode=%s active=%s reason=%s persisted=true previewLook=%s",
                v, ThymeSettings.rawMonoFilterLabel(v), w[0], w[1], w[2], rawComputeMode, monoActive, reason, previewLook));
        refreshDrawerState();
        return true;
    }

    protected void cancelRawStackFromUi() { stopRawStack("停止按钮"); }

    private void releaseRawStackSession(String why) {
        ThymeLinearRaw.Session s;
        synchronized (rawStackSessionLock) {
            s = rawStackSession;
            rawStackSession = null;
        }
        if (s != null) {
            int done = s.framesAdded;
            s.close();
            ThymeLogger.event("LINEAR_STACK", "RELEASE reason=" + why + " framesAdded=" + done + " nativeAccumulatorFreed=true");
        }
        rawStackCancelRequested = false;
    }

    private void restoreRawStackBaseline() {
        if (!rawStackSavedValid) return;
        manualIso = rsSavedManualIso;
        manualShutterNs = rsSavedManualShutterNs;
        isoIdx = rsSavedIsoIdx;
        shutterIdx = rsSavedShutterIdx;
        fAuto = rsSavedFAuto;
        fDiopter = rsSavedDiopter;
        fSlider = rsSavedFSlider;
        aeLocked = rsSavedAeLocked;
        awbLocked = rsSavedAwbLocked;
        wbMode = rsSavedWbMode;
        wbAuto = rsSavedWbAuto;
        wbLockedGainR = rsSavedWbLockedGainR;
        wbLockedGainB = rsSavedWbLockedGainB;
        rawStackHardwareAwbLock = false;
        rawStackSavedValid = false;
        runOnUiThread(new Runnable() { public void run() {
            try {
                if (isoText != null) isoText.setText(manualIso > 0 ? String.valueOf(manualIso) : "AUTO");
                if (shutterText != null) shutterText.setText(manualShutterNs > 0 ? SHUTTER_PRESETS_TXT[Math.max(0, Math.min(SHUTTER_PRESETS_TXT.length - 1, shutterIdx))] : "AUTO");
                if (wbText != null) wbText.setText(WB_MODE_MANUAL.equals(wbMode) ? (wbTempK + "K") : WB_MODE_LOCKED.equals(wbMode) ? "GREY" : "AUTO");
                if (fText != null) fText.setText(fAuto ? "AUTO" : formatFocusDistance(fDiopter));
                saveCameraState(); updateMasterButton(); updateEvDisplay(); logParameterChange(true);
                if (!lifecyclePaused) applyPreviewEvNow();
            } catch (Throwable t) { ThymeLogger.w(TAG, "RAW_STACK_RESTORE_UI fail " + t); }
        }});
    }

    private static String rawMemorySnapshot() {
        try {
            android.os.Debug.MemoryInfo mi = new android.os.Debug.MemoryInfo();
            android.os.Debug.getMemoryInfo(mi);
            return "pssKb=" + mi.getTotalPss() + " nativePssKb=" + mi.nativePss + " dalvikPssKb=" + mi.dalvikPss;
        } catch (Throwable t) {
            return "pssKb=unavailable reason=" + t.getClass().getSimpleName();
        }
    }

    /** HDR order is reference 0 EV first, then -2 EV (highlight protection), then +2 EV (shadow SNR). */
    private void applyHdrExposureForFrame(int frameIndex) {
        if (!ThymeLinearRaw.isHdrMode(rawComputeMode)) return;
        final double deltaEv = frameIndex <= 0 ? 0.0 : (frameIndex == 1 ? -2.0 : 2.0);
        final double wanted = rawHdrBaseExpNs * Math.pow(2.0, deltaEv);
        final long cap = Math.min(hardwareMaxExposureNs, MAX_USABLE_SHUTTER_NS);
        final long exp = Math.max(hardwareMinExposureNs, Math.min(cap, Math.round(wanted)));
        manualIso = rawHdrBaseIso;
        manualShutterNs = exp;
        final boolean clamped = Math.abs(exp - wanted) > 0.5;
        try {
            if (isoText != null) isoText.setText(String.valueOf(manualIso));
            if (shutterText != null) shutterText.setText(String.format(Locale.US, "%.2fms", exp / 1000000.0));
        } catch (Throwable ignored) {}
        ThymeLogger.event("LINEAR_HDR", String.format(Locale.US,
                "EXPOSURE frame=%d/%d deltaEv=%+.1f requestedExpNs=%.0f actualRequestExpNs=%d iso=%d baseExpNs=%d clamped=%s",
                frameIndex + 1, rawStackTargetFrames, deltaEv, wanted, exp, manualIso, rawHdrBaseExpNs, clamped));
        saveCameraState(); updateMasterButton(); updateEvDisplay(); applyPreviewEvNow();
    }

    private void startRawStackSequence() {
        if (rawStackActive) return;
        if (isJpegOnlyOutput()) {
            rawComputeMode = ThymeSettings.RAW_COMPUTE_OFF; rawStackFactor = 0; rawStackTargetFrames = 0; rawStackPhase = "idle";
            ThymeLogger.event("RAW_COMPUTE", "BYPASS reason=jpeg_only stage=start_sequence effective=off");
            toast("仅JPEG输出：已旁路计算 RAW，本次按普通 JPEG 抓拍");
            startCapture();
            return;
        }
        final String mode = rawComputeMode;
        if (!ThymeLinearRaw.isSequentialMode(mode)) return;
        if (aebActive || aebArmed || focusBracketActive || focusBracketArmed) {
            toast("AEB/包围对焦待命或运行中，暂不能启动堆栈/HDR");
            ThymeLogger.event("LINEAR_STACK", "REJECT reason=exclusive_mode aeb=" + aebActive + "/" + aebArmed + " focus=" + focusBracketActive + "/" + focusBracketArmed);
            return;
        }
        if (busy || b2Active || captureCallActive || countdownRunning) {
            toast("拍摄/封装/倒计时进行中，请稍候");
            ThymeLogger.event("LINEAR_STACK", "REJECT reason=busy");
            return;
        }
        if (lifecyclePaused || cameraState != CAM_READY || device == null || previewSession == null) {
            toast("相机尚未就绪，暂不能启动堆栈/HDR");
            ThymeLogger.event("LINEAR_STACK", "REJECT reason=camera_not_ready state=" + camStateName(cameraState));
            return;
        }
        int lockIso = manualIso > 0 ? manualIso : (lastPreviewActualIso > 0 ? lastPreviewActualIso : lastAutoIso);
        long lockExp = manualShutterNs > 0 ? manualShutterNs : (lastPreviewActualExpNs > 0 ? lastPreviewActualExpNs : lastAutoExpNs);
        if (lockIso <= 0 || lockExp <= 0L) {
            toast("曝光结果尚未就绪，无法锁定 ISO/快门，已拒绝堆栈/HDR");
            ThymeLogger.event("LINEAR_STACK", "REJECT reason=exposure_not_ready iso=" + lockIso + " expNs=" + lockExp);
            return;
        }
        lockIso = Math.max(minIso, Math.min(maxIso, lockIso));
        lockExp = Math.max(hardwareMinExposureNs, Math.min(hardwareMaxExposureNs, lockExp));
        final int factor = ThymeLinearRaw.factorForMode(mode);
        final int frames = ThymeLinearRaw.framesForMode(mode, rawStackFrames);
        ThymeDngWriter.Metadata probe = new ThymeDngWriter.Metadata();
        ThymeDngMetadata.fill(this, probe);
        final ThymeLinearRaw.Session session;
        try {
            session = new ThymeLinearRaw.Session(factor, probe.linearCfaPattern, frames, ThymeLinearRaw.isHdrMode(mode));
        } catch (Throwable t) {
            rawStackLastError = "native_alloc:" + t.getMessage();
            toast("堆栈/HDR 分配失败：" + t.getMessage());
            ThymeLogger.event("LINEAR_STACK", "REJECT reason=native_alloc detail=" + t);
            return;
        }
        rsSavedManualIso = manualIso; rsSavedManualShutterNs = manualShutterNs;
        rsSavedIsoIdx = isoIdx; rsSavedShutterIdx = shutterIdx;
        rsSavedFAuto = fAuto; rsSavedDiopter = fDiopter; rsSavedFSlider = fSlider;
        rsSavedAeLocked = aeLocked; rsSavedAwbLocked = awbLocked;
        rsSavedWbMode = wbMode; rsSavedWbAuto = wbAuto;
        rsSavedWbLockedGainR = wbLockedGainR; rsSavedWbLockedGainB = wbLockedGainB;
        rawStackSavedValid = true;
        manualIso = lockIso;
        manualShutterNs = lockExp;
        rawStackHardwareAwbLock = false;
        rawStackWbFreezeMode = "existing_fixed";
        if (WB_MODE_AUTO.equals(wbMode)) {
            if (awbLockAvailable) {
                awbLocked = true;
                rawStackHardwareAwbLock = true;
                rawStackWbFreezeMode = "hardware_awb_lock";
            } else {
                float ge = lastResultGainGe > 0.01f ? lastResultGainGe : 1f;
                float go = lastResultGainGo > 0.01f ? lastResultGainGo : ge;
                float gr = lastResultGainR > 0.01f ? lastResultGainR / ge : 1f;
                float gb = lastResultGainB > 0.01f ? lastResultGainB / go : 1.5f;
                wbLockedGainR = Math.max(0.25f, Math.min(4f, gr));
                wbLockedGainB = Math.max(0.15f, Math.min(6f, gb));
                wbMode = WB_MODE_LOCKED; wbAuto = false; awbLocked = false;
                rawStackWbFreezeMode = "fixed_gains_fallback";
            }
        }
        String focusSource = "manual_mf";
        if (fAuto) {
            float fd = currentPreviewAfFocusDiopter();
            if (Float.isFinite(fd)) { fDiopter = fd; focusSource = "af_preview_locked"; }
            else { focusSource = "existing_diopter_fallback"; fDiopter = Math.max(0f, Math.min(maxFocusDiopter, fDiopter)); }
        }
        fAuto = false;
        fSlider = diopterToSlider(fDiopter);
        fDiopter = sliderToDiopter(fSlider);
        synchronized (rawStackSessionLock) { rawStackSession = session; }
        long now = SystemClock.elapsedRealtime();
        rawStackSeq = ++rawStackSeqCounter;
        rawStackToken++;
        rawStackFactor = factor; rawStackTargetFrames = frames;
        rawStackIndex = 0; rawStackDone = 0;
        rawStackCancelRequested = false; rawStackActive = true;
        rawStackPhase = "starting"; rawStackLastError = "";
        rawStackStartedAt = now; rawStackEmaShotMs = 0L; rawStackEtaSec = 0L;
        rawStackAccumulateNs = 0L; rawStackLastAccumulateMs = 0.0; rawStackLastWriteMs = 0.0; rawStackLastTotalComputeMs = 0.0;
        rawStackDngBytes = 0L; rawStackTotalSaveMs = 0L; rawStackLastDngName = "";
        rawHdrRefPreviewJpeg = null; rawHdrFrameTrace = ""; rawHdrSummary = "";
        // The HAL's legacy verified HDR envelope is 400 ms. A symmetric +/-2 EV bracket
        // therefore centres at most at 100 ms: 25 / 100 / 400 ms actual requests.
        rawHdrBaseExpNs = ThymeLinearRaw.isHdrMode(mode) ? Math.min(lockExp, HDR_BASE_MAX_EXPOSURE_NS) : lockExp;
        rawHdrBaseIso = lockIso;
        if (ThymeLinearRaw.isHdrMode(mode)) manualShutterNs = rawHdrBaseExpNs;
        rawStackLastOutW = session.outW; rawStackLastOutH = session.outH; rawStackLastFrames = frames; rawStackLastK = 0;
        rawStackLastIso = 0; rawStackLastExpNs = 0L; rawStackLastGains = "";
        rawStackPeakAccumulatorBytes = ThymeLinearRaw.nativeAccumulatorBytes(mode, factor);
        rawStackLastFrameStartNs = 0L;
        rawStackShotStartedAt = now;
        burstActive = true; lastCaptureFailed = false;
        closeDrawer();
        try {
            if (isoText != null) isoText.setText(String.valueOf(lockIso));
            if (shutterText != null) shutterText.setText(String.format(Locale.US, "%.2fms", (ThymeLinearRaw.isHdrMode(mode) ? rawHdrBaseExpNs : lockExp) / 1000000.0));
            if (fText != null) fText.setText(formatFocusDistance(fDiopter));
        } catch (Throwable ignored) {}
        updateMasterButton(); updateEvDisplay(); refreshDrawerState();
        ThymeLogger.event("LINEAR_STACK", String.format(Locale.US,
                "START seq=%d mode=%s factor=%d frames=%d outW=%d outH=%d cfa=%s blackRGB=%d,%d,%d white=%d lockIso=%d lockExpNs=%d originalManualIso=%d originalManualExpNs=%d originalFAuto=%s originalDiopter=%.6f focusSource=%s originalAeLocked=%s originalAwbLocked=%s originalWbMode=%s wbFreeze=%s warning=\"此模式请使用静止机位拍摄\" accumulatorBytes=%d lscPolicy=skip_bayer_gainmap_neutral_linear",
                rawStackSeq, mode, factor, frames, session.outW, session.outH, ThymeLinearRaw.cfaName(probe.linearCfaPattern),
                probe.linearBlackR, probe.linearBlackG, probe.linearBlackB, probe.linearWhiteLevel, lockIso, ThymeLinearRaw.isHdrMode(mode) ? rawHdrBaseExpNs : lockExp,
                rsSavedManualIso, rsSavedManualShutterNs, rsSavedFAuto, rsSavedDiopter, focusSource, rsSavedAeLocked,
                rsSavedAwbLocked, rsSavedWbMode, rawStackWbFreezeMode, ThymeLinearRaw.nativeAccumulatorBytes(mode, factor)));
        if (ThymeLinearRaw.isHdrMode(mode)) {
            ThymeLogger.event("LINEAR_HDR", String.format(Locale.US,
                    "START seq=%d mode=%s factor=%d frames=%d outW=%d outH=%d baseIso=%d baseExpNs=%d originalLockExpNs=%d envelopeCenterClamped=%s schedule=0EV,-2EV,+2EV referenceFrame=1 measuredExposureRequired=true outputWhite=61376 baselineExposureEV=+2.0 nativeAccumulatorBytes=%d %s",
                    rawStackSeq, mode, factor, frames, session.outW, session.outH, lockIso, rawHdrBaseExpNs, lockExp,
                    rawHdrBaseExpNs != lockExp,
                    rawStackPeakAccumulatorBytes, rawMemorySnapshot()));
        }
        setStatus("此模式请使用静止机位拍摄 · " + (ThymeLinearRaw.isHdrMode(mode) ? "HDR 融合" : "静态堆栈") + " 1/" + frames + " · " + rawComputeModeLabel(mode));
        startCapture();
    }

    private void onRawStackShotFinished() {
        if (!rawStackActive) return;
        if (lastCaptureFailed) {
            rawStackLastError = "capture_failed";
            stopRawStack("抓拍失败/超时自动中止");
            return;
        }
        int n = rawStackTargetFrames;
        int done = Math.max(rawStackDone, Math.min(n, rawStackIndex + 1));
        rawStackDone = done;
        long dur = Math.max(1L, SystemClock.elapsedRealtime() - rawStackShotStartedAt);
        rawStackEmaShotMs = rawStackEmaShotMs <= 0L ? dur : Math.round(rawStackEmaShotMs * 0.6 + dur * 0.4);
        int remaining = Math.max(0, n - done);
        rawStackEtaSec = remaining == 0 ? 0L : Math.max(1L, Math.round(rawStackEmaShotMs * remaining / 1000.0));
        ThymeLogger.event("LINEAR_STACK", "PROGRESS seq=" + rawStackSeq + " done=" + done + "/" + n + " shotMs=" + dur
                + " emaShotMs=" + rawStackEmaShotMs + " remaining=" + remaining + " etaSec=" + rawStackEtaSec);
        if (done >= n) {
            rawStackActive = false;
            rawStackCancelRequested = false;
            burstActive = false;
            rawStackToken++;
            rawStackPhase = "complete";
            restoreRawStackBaseline();
            restoreBacklight("stack_complete");
            ThymeLogger.event("LINEAR_STACK", String.format(Locale.US,
                    "COMPLETE seq=%d mode=%s frames=%d/%d outW=%d outH=%d dngBytes=%d totalSaveMs=%d accumulateMs=%.3f writeMs=%.3f totalComputeMs=%.3f k=%d restored=true b2_mode=off warning=\"此模式请使用静止机位拍摄\"",
                    rawStackSeq, rawComputeMode, done, n, rawStackLastOutW, rawStackLastOutH, rawStackDngBytes, rawStackTotalSaveMs,
                    rawStackLastAccumulateMs, rawStackLastWriteMs, rawStackLastTotalComputeMs, rawStackLastK));
            boolean hdrComplete = ThymeLinearRaw.isHdrMode(rawComputeMode);
            if (hdrComplete) {
                ThymeLogger.event("LINEAR_HDR", String.format(Locale.US,
                        "COMPLETE seq=%d mode=%s exposures=%d/%d outW=%d outH=%d dngBytes=%d restored=true b2_mode=off %s %s",
                        rawStackSeq, rawComputeMode, done, n, rawStackLastOutW, rawStackLastOutH, rawStackDngBytes,
                        rawHdrSummary, rawMemorySnapshot()));
            }
            if (hdrComplete) setStatus("HDR 完成 · " + (rawStackLastOutW == 6016 ? "27MP" : "12MP"));
            else setStatus("堆栈完成 · " + n + " 帧");
            refreshDrawerState();
            return;
        }
        rawStackIndex = done;
        rawStackPhase = "capturing";
        rawStackShotStartedAt = SystemClock.elapsedRealtime();
        ThymeLogger.event("LINEAR_STACK", "NEXT seq=" + rawStackSeq + " k/N=" + (rawStackIndex + 1) + "/" + n
                + " rawTempPreviousDeleted=true nativeAccumulatorReused=true");
        applyHdrExposureForFrame(rawStackIndex);
        setStatus("此模式请使用静止机位拍摄 · " + (ThymeLinearRaw.isHdrMode(rawComputeMode) ? "HDR 融合" : "静态堆栈") + " " + (rawStackIndex + 1) + "/" + n + " · " + rawComputeModeLabel(rawComputeMode));
        startCapture();
    }

    private synchronized void stopRawStack(String why) {
        if (!rawStackActive) return;
        boolean inFlight = busy || b2Active || captureCallActive;
        restoreBacklight("raw_stack_stop:" + why);
        rawStackActive = false;
        rawStackCancelRequested = true;
        burstActive = false;
        rawStackToken++;
        if (countdownRunning) cancelCountdown("raw_stack_stop");
        pendingCountdownAction = null;
        clearStagedPreview("raw_stack_stop");
        rawHdrRefPreviewJpeg = null;
        rawStackPhase = "cancelled";
        rawStackEtaSec = 0L;
        rawStackLastError = why == null ? "cancelled" : why;
        restoreRawStackBaseline();
        ThymeB2Bridge.Session bs = b2Session;
        if (bs != null) bs.fail("stack_cancelled:" + why);
        if (!inFlight) {
            releaseRawStackSession("cancel_idle:" + why);
            b2SafetyReset("raw_stack_cancel");
        }
        ThymeLogger.event("LINEAR_STACK", "CANCEL reason=" + why + " completed=" + rawStackDone + "/" + rawStackTargetFrames
                + " inFlight=" + inFlight + " futureFramesSuppressed=true restored=true nativeRelease=" + (inFlight ? "in_flight_finally" : "now")
                + " b2_mode=request_off rawTempCleanup=true");
        if (!"onDestroy".equals(why)) {
            String stopName = ThymeLinearRaw.isHdrMode(rawComputeMode) ? "HDR 融合" : "静态堆栈";
            toast(inFlight ? stopName + "已停止 · 在途帧中止，临时 RAW 清理中" : stopName + "已停止 · 已还原原参数");
            setStatus(inFlight ? stopName + "已停止 · 清理中…" : "");
            refreshDrawerState();
        }
    }

    protected JSONObject rawComputeStateJson() {
        JSONObject o = new JSONObject();
        try {
            String mode = rawComputeMode;
            int factor = ThymeLinearRaw.factorForMode(mode);
            int frames = ThymeLinearRaw.framesForMode(mode, rawStackFrames);
            boolean mono = ThymeLinearRaw.isMonoMode(mode);
            int outW = mono ? ThymeLinearRaw.MONO_WIDTH : factor == 0 ? 0 : ThymeLinearRaw.outputWidth(factor);
            int outH = mono ? ThymeLinearRaw.MONO_HEIGHT : factor == 0 ? 0 : ThymeLinearRaw.outputHeight(factor);
            long payload = mono ? ThymeLinearRaw.MONO_RAW_BYTES : factor == 0 ? 0L : ThymeLinearRaw.outputPayloadBytes(factor);
            boolean stack = ThymeLinearRaw.isStackMode(mode);
            boolean hdr = ThymeLinearRaw.isHdrMode(mode);
            boolean sequential = ThymeLinearRaw.isSequentialMode(mode);
            o.put("mode", mode);
            o.put("label", rawComputeModeLabel(mode));
            o.put("stackFrames", rawStackFrames);
            o.put("targetFrames", frames);
            o.put("factor", factor);
            o.put("outW", outW);
            o.put("outH", outH);
            o.put("megapixels", factor == 0 ? 0.0 : Math.round(outW * outH / 10000.0) / 100.0);
            o.put("payloadBytes", payload);
            o.put("stack", stack);
            o.put("hdr", hdr);
            o.put("sequential", sequential);
            o.put("requiresStatic", sequential);
            o.put("mono", mono);
            o.put("monoFilter", ThymeSettings.normalizeRawMonoFilter(rawMonoFilter));
            o.put("monoFilterLabel", ThymeSettings.rawMonoFilterLabel(rawMonoFilter));
            o.put("monoDisclaimer", "单通道线性黑白 DNG（由 S5KHMX CFA 线性合成）");
            o.put("warningText", "此模式请使用静止机位拍摄");
            o.put("lscPolicy", mono ? "mono108_linear_no_cfa_no_lsc" : factor > 0 ? "skip_bayer_gainmap_neutral_linear" : "legacy_cfa_unchanged");
            o.put("lscHint", mono ? "单通道线性黑白 DNG：不使用 Bayer LSC Opcode / 色彩矩阵" : factor > 0 ? "Linear DNG 下暂跳过 LSC Opcode / 改用中性线性输出" : "");
            o.put("active", rawStackActive);
            o.put("cancelling", rawStackCancelRequested);
            o.put("seq", rawStackSeq);
            o.put("done", rawStackActive ? rawStackDone : (("complete".equals(rawStackPhase)) ? rawStackDone : rawStackDone));
            o.put("index", rawStackIndex);
            o.put("phase", rawStackPhase);
            o.put("etaSec", rawStackEtaSec);
            o.put("emaShotMs", rawStackEmaShotMs);
            o.put("lastError", rawStackLastError);
            o.put("wbFreezeMode", rawStackWbFreezeMode);
            o.put("accumulateMs", rawStackLastAccumulateMs);
            o.put("accumulateTotalMs", rawStackAccumulateNs / 1000000.0);
            o.put("writeMs", rawStackLastWriteMs);
            o.put("totalComputeMs", rawStackLastTotalComputeMs);
            o.put("dngBytes", rawStackDngBytes);
            o.put("totalSaveMs", rawStackTotalSaveMs);
            o.put("k", rawStackLastK);
            o.put("lastOutW", rawStackLastOutW);
            o.put("lastOutH", rawStackLastOutH);
            o.put("lastFrames", rawStackLastFrames);
            o.put("lastIso", rawStackLastIso);
            o.put("lastExpNs", rawStackLastExpNs);
            o.put("lastGains", rawStackLastGains);
            o.put("lastDngName", rawStackLastDngName);
            o.put("peakAccumulatorBytes", rawStackPeakAccumulatorBytes);
            o.put("hdrHeadroomEv", ThymeLinearRaw.HDR_BASELINE_EXPOSURE_EV);
            o.put("hdrReferenceIso", rawStackRefIso);
            o.put("hdrReferenceExpNs", rawStackRefExposureNs);
            o.put("hdrBaseIso", rawHdrBaseIso);
            o.put("hdrBaseExpNs", rawHdrBaseExpNs);
            o.put("hdrFrameTrace", rawHdrFrameTrace);
            o.put("hdrSummary", rawHdrSummary);
        } catch (Throwable t) {
            try { o.put("error", t.toString()); } catch (Throwable ignored) {}
        }
        return o;
    }

    /** Arms/disarms optional 3/5-shot bracket at ±0.5/±1.0/±2.0 EV. Never persists temporary locks. */
    protected void configureAebAdvanced(int count, int stepTenths, boolean armed) {
        if (focusBracketActive) { if (armed) toast("包围对焦运行中，先停止再启用 AEB"); return; }
        if (rawStackActive) { if (armed) toast("静态堆栈/HDR 运行中，先停止再启用 AEB"); return; }
        if (aebActive) { if (!armed) stopAeb("面板取消"); else toast("AEB 拍摄中，可按取消或快门中止"); return; }
        boolean disarmedFocusBracket = false;
        if (armed && focusBracketArmed) {
            focusBracketArmed = false;
            disarmedFocusBracket = true;
            ThymeLogger.event("FOCUS_BRACKET", "disarmed reason=aeb_arm");
        }
        boolean disarmedRawStack = false;
        if (armed && ThymeLinearRaw.isSequentialMode(rawComputeMode)) {
            rawComputeMode = ThymeSettings.RAW_COMPUTE_OFF;
            rawStackFactor = 0; rawStackLastOutW = 0; rawStackLastOutH = 0; rawStackTargetFrames = 0;
            rawStackPeakAccumulatorBytes = 0L; rawStackPhase = "idle";
            prefs.edit().putString(ThymeSettings.PREF_RAW_COMPUTE_MODE, rawComputeMode).apply();
            disarmedRawStack = true;
            ThymeLogger.event("LINEAR_STACK", "disarmed reason=aeb_arm mode=" + ThymeSettings.RAW_COMPUTE_OFF);
        }
        if (armed && countdownRunning) cancelCountdown("aeb_arm");
        aebShotCount = normalizeAebCount(count);
        aebStepTenths = normalizeAebStepTenths(stepTenths);
        aebStepEv = Math.max(1, aebStepTenths / 10);
        prefs.edit().putInt("aeb_count", aebShotCount).putInt("aeb_step_tenths", aebStepTenths).apply();
        aebArmed = armed;
        if (armed) {
            setStatus("AEB " + aebShotCount + "张 ±" + aebStepLabel(aebStepTenths) + " EV · 待命 · 按快门");
            ThymeLogger.event("AEB", "armed shots=" + aebShotCount + " step=±" + aebStepLabel(aebStepTenths) + "EV");
            if (disarmedRawStack) toast("已自动解除静态堆栈待命 · 切换为 AEB 包围曝光");
            else if (disarmedFocusBracket) toast("已自动解除包围对焦待命 · 切换为 AEB 包围曝光");
        } else { setStatus(""); ThymeLogger.event("AEB", "disarmed shots=" + aebShotCount + " step=±" + aebStepLabel(aebStepTenths) + "EV"); }
        refreshDrawerState();
    }

    /** Explicit UI cancel; never aborts the in-flight B2 frame, suppress only every later frame. */
    protected void cancelAebFromUi() { stopAeb("取消按钮"); }

    private void startAebSequence() {
        if (aebActive || focusBracketActive || focusBracketArmed || rawStackActive || busy || b2Active || captureCallActive || countdownRunning) return;
        aebSavedIsoManual = manualIso > 0;
        aebSavedShutterManual = manualShutterNs > 0;
        aebSavedManualIso = manualIso;
        aebSavedManualShutterNs = manualShutterNs;
        aebSavedShutterIdx = shutterIdx;
        aebSavedFAuto = fAuto;
        aebSavedDiopter = fDiopter;
        aebSavedAeLocked = aeLocked;
        int autoIso = lastAutoIso > 0 ? lastAutoIso : 100;
        long autoExp = lastPreviewActualExpNs > 0 ? lastPreviewActualExpNs : (lastAutoExpNs > 0 ? lastAutoExpNs : 33333333L);
        aebBaseIso = aebSavedIsoManual ? aebSavedManualIso : autoIso;
        long base = aebSavedShutterManual ? aebSavedManualShutterNs : autoExp;
        aebBaseExpNs = (int) Math.max(125000L, Math.min(400000000L, base));
        aebActive = true; aebArmed = false; burstActive = true; aebIndex = 0; aebDone = 0; lastCaptureFailed = false;
        aebEmaShotMs = 0L; aebEtaSec = 0L;
        closeDrawer();
        ThymeLogger.event("AEB", "START shots=" + aebShotCount + " step=±" + aebStepLabel(aebStepTenths) + "EV baseIso=" + aebBaseIso + " baseExpNs=" + aebBaseExpNs + " originalIsoManual=" + aebSavedIsoManual + " originalShutterManual=" + aebSavedShutterManual + " originalFAuto=" + aebSavedFAuto + " aeLockSaved=" + aebSavedAeLocked);
        applyAebShot(0);
        startCapture();
    }

    private void applyAebShot(int index) {
        double delta = (index - (aebShotCount - 1) / 2.0) * (aebStepTenths / 10.0);
        double raw = aebBaseExpNs * Math.pow(2.0, delta);
        long exp = Math.round(raw);
        boolean clamped = raw < 125000.0 || raw > 400000000.0;
        exp = Math.max(125000L, Math.min(400000000L, exp));
        aebShotIso = aebBaseIso; aebShotExpNs = (int) exp;
        manualIso = aebShotIso; manualShutterNs = exp;
        // Lock the lens at the last measured dioptre for the bracket; original AF state is restored at the end.
        if (aebSavedFAuto) { fAuto = false; float fd = lastFocusDistance; if (fd >= 0f && fd <= maxFocusDiopter) fDiopter = fd; }
        double actualFactor = (exp / (double) aebBaseExpNs) * (manualIso / (double) aebBaseIso);
        double targetFactor = Math.pow(2.0, delta);
        String tag = String.format(Locale.US, "%+.1fEV", delta);
        String line = "AEB SHOT index=" + (index + 1) + "/" + aebShotCount + " delta=" + tag + " targetFactor=" + String.format(Locale.US, "%.6f", targetFactor) + " actualFactor=" + String.format(Locale.US, "%.6f", actualFactor) + " iso=" + manualIso + " exp_ns=" + exp + " clamped=" + clamped;
        ThymeLogger.event("AEB", line);
        setStatus("AEB " + (index + 1) + "/" + aebShotCount + " · " + tag + (clamped ? " · 已钳位" : ""));
        if (clamped) toast("AEB " + tag + " 已触及快门上下限，实际倍率 " + String.format(Locale.US, "%.3f×", actualFactor));
        aebShotStartedAt = SystemClock.elapsedRealtime();
        saveCameraState(); updateMasterButton(); updateEvDisplay(); applyPreviewEvNow();
    }

    private void restoreAebBaseline() {
        manualIso = aebSavedManualIso; manualShutterNs = aebSavedManualShutterNs; shutterIdx = aebSavedShutterIdx;
        fAuto = aebSavedFAuto; fDiopter = aebSavedDiopter; fSlider = diopterToSlider(fDiopter); fDiopter = sliderToDiopter(fSlider);
        aeLocked = aebSavedAeLocked;
        try {
            if (isoText != null) isoText.setText(manualIso > 0 ? String.valueOf(manualIso) : "AUTO");
            if (shutterText != null) shutterText.setText(manualShutterNs > 0 ? SHUTTER_PRESETS_TXT[Math.max(0, Math.min(SHUTTER_PRESETS_TXT.length - 1, shutterIdx))] : "AUTO");
            if (fText != null) fText.setText(fAuto ? "AUTO" : formatFocusDistance(fDiopter));
        } catch (Throwable ignored) {}
        saveCameraState(); updateMasterButton(); updateEvDisplay(); logParameterChange(true); applyPreviewEvNow();
    }

    private void onAebShotFinished() {
        if (!aebActive) return;
        if (lastCaptureFailed) { stopAeb("抓拍失败/超时自动中止"); return; }
        aebDone = Math.max(aebDone, aebIndex + 1);
        long dur = Math.max(1L, SystemClock.elapsedRealtime() - aebShotStartedAt);
        aebEmaShotMs = aebEmaShotMs <= 0L ? dur : Math.round(aebEmaShotMs * 0.6 + dur * 0.4);
        int remaining = Math.max(0, aebShotCount - aebDone);
        aebEtaSec = remaining == 0 ? 0L : Math.max(1L, Math.round(aebEmaShotMs * remaining / 1000.0));
        ThymeLogger.event("AEB", "PROGRESS done=" + aebDone + "/" + aebShotCount + " shotMs=" + dur + " emaShotMs=" + aebEmaShotMs + " remaining=" + remaining + " etaSec=" + aebEtaSec);
        if (aebDone >= aebShotCount) {
            aebActive = false; burstActive = false; aebArmed = false;
            restoreAebBaseline();
            restoreBacklight("aeb_complete");
            ThymeLogger.event("AEB", "COMPLETE shots=" + aebShotCount + " step=±" + aebStepLabel(aebStepTenths) + "EV restored=true b2_mode=off");
            setStatus("AEB 完成 · " + aebShotCount + " 张"); refreshDrawerState();
            return;
        }
        aebIndex++;
        applyAebShot(aebIndex);
        // Called only after the previous B2 DONE/JPEG wrapper released busy, b2Active and captureCallActive.
        startCapture();
    }

    private void stopAeb(String why) {
        if (!aebActive && !aebArmed) return;
        boolean was = aebActive;
        boolean inFlight = busy || b2Active || captureCallActive;
        restoreBacklight("aeb_stop:" + why);
        clearStagedPreview("aeb_cancel");
        aebActive = false; aebArmed = false; burstActive = false; pendingCountdownAction = null; countdownRunning = false;
        if (uiHandler != null) uiHandler.removeCallbacks(countdownTick);
        if (was) restoreAebBaseline();
        aebEtaSec = 0L;
        ThymeLogger.event("AEB", "CANCEL reason=" + why + " completed=" + aebDone + "/" + aebShotCount + " inFlight=" + inFlight + " allowInFlightFinish=" + inFlight + " futureFramesSuppressed=true restored=" + was + " b2_mode=request_off");
        toast(inFlight ? "AEB 已取消 · 在途帧收尾后不再触发后续帧" : "AEB 已取消 · 已还原原参数");
        setStatus(inFlight ? "AEB 已取消 · 在途帧收尾中…" : was ? "AEB 已取消 · 已还原" : "");
        refreshDrawerState();
    }

    private void onBurstAction() {
        if (burstActive) { stopBurst("用户点停止按钮"); return; }
        if (focusBracketActive || focusBracketArmed) { toast("请先停止或解除包围对焦待命"); return; }
        if (rawStackActive || ThymeLinearRaw.isSequentialMode(rawComputeMode)) { toast("请先停止静态堆栈/HDR 或切回计算 RAW OFF"); return; }
        if (busy || b2Active || captureCallActive || countdownRunning || device == null) { toast("当前忙，稍后再开始定时连拍"); return; }
        burstActive = true; burstTaken = 0; lastCaptureFailed = false; closeDrawer();
        ThymeLogger.event("BURST", "start count=" + (burstCount < 0 ? "inf" : burstCount) + " intervalSec=" + burstIntervalSec + " firstCountdownSec=" + countdownSec);
        setStatus("定时连拍准备中…");
        refreshDrawerState();
        uiHandler.postDelayed(new Runnable() { public void run() {
            if (!burstActive) return;
            if (countdownSec > 0) {
                pendingCountdownAction = new Runnable() { public void run() { if (burstActive) startCapture(); } };
                startCountdown(countdownSec, true);
            } else startCapture();
        }}, 120L);
    }

    private void onBurstShotFinished() {
        if (!burstActive) return;
        if (rawStackActive) { onRawStackShotFinished(); return; }
        if (focusBracketActive) { onFocusBracketShotFinished(); return; }
        if (aebActive) { onAebShotFinished(); return; }
        if (lastCaptureFailed) { stopBurst("抓拍失败/超时自动中止"); return; }
        burstTaken++;
        if (burstCount >= 0 && burstTaken >= burstCount) { stopBurst("完成 " + burstTaken + " 张"); return; }
        refreshDrawerState();
        final int delay = burstIntervalSec;
        // Called only after B2 DONE/JPEG wrapper cleared both active flags and busy. Never overlaps captures.
        ThymeLogger.event("BURST", "shot_complete taken=" + burstTaken + " waitMsBeforeNext=" + (delay * 1000L));
        if (delay > 0) {
            pendingCountdownAction = new Runnable() { public void run() { if (burstActive) startCapture(); } };
            startCountdown(delay, true);
        } else if (burstActive) startCapture();
    }

    /** Immutable per-shutter look snapshot shared by the paired/JPEG-only writer and DNG metadata path. */
    private void snapshotCaptureLook() {
        captureLook = previewLook;
        captureDngLookMetadata = dngLookMetadataEnabled;
        captureLookIntensity = ThymeSettings.normalizeLookIntensity(lookIntensity);
        captureLookBakeJpeg = lookBakeJpeg;
        captureGrainStrength = ThymeSettings.normalizeGrainStrength(grainStrength);
        captureGrainSize = ThymeSettings.normalizeGrainSize(grainSize);
        captureGrainBakeJpeg = grainBakeJpeg;
        captureGrainSeed = ThymeSettings.GRAIN_OFF.equals(captureGrainStrength) ? 0L : nextGrainSeed();
        captureHalationStrength = ThymeSettings.normalizeHalationStrength(halationStrength);
        captureHalationBakeJpeg = halationBakeJpeg;
        captureActiveLutId = activeLutId == null ? "" : activeLutId;
        captureMonoActive = ThymeLinearRaw.isMonoMode(rawComputeMode);
        captureMonoFilter = ThymeSettings.normalizeRawMonoFilter(rawMonoFilter);
        ThymeCube cube = null;
        if (ThymeSettings.LOOK_CUSTOM.equals(captureLook) && !captureActiveLutId.isEmpty()) {
            if (activeCubeData != null && captureActiveLutId.equals(loadedCubeId)) cube = activeCubeData;
            else if (lutLibrary != null) {
                try { cube = lutLibrary.readCube(captureActiveLutId); } catch (Throwable t) { cube = null; }
            }
        }
        captureCubeData = cube;
        ThymeLogger.i(TAG, "LOOK_CAPTURE_SNAPSHOT look=" + captureLook + " intensity=" + captureLookIntensity
                + " bakeJpeg=" + captureLookBakeJpeg + " activeLutId=" + (captureActiveLutId.isEmpty() ? "none" : captureActiveLutId)
                + " cubeReady=" + (cube != null) + " dngMetadata=" + captureDngLookMetadata
                + " monoActive=" + captureMonoActive + " monoFilter=" + captureMonoFilter
                + " grainStrength=" + captureGrainStrength + " grainSize=" + captureGrainSize
                + " grainBakeJpeg=" + captureGrainBakeJpeg + " grainSeed=" + (captureGrainSeed & 0xFFFFFFFFL)
                + " halationStrength=" + captureHalationStrength + " halationBakeJpeg=" + captureHalationBakeJpeg);
    }

    /** Fresh per-shutter 32-bit seed: monotonic sequence mixed with monotonic and wall clocks. */
    private long nextGrainSeed() {
        long c = grainSeedSeq.incrementAndGet();
        long z = System.nanoTime() ^ (System.currentTimeMillis() * 0x9E3779B97F4A7C15L) ^ (c * 0xBF58476D1CE4E5B9L);
        z ^= (z >>> 30); z *= 0xBF58476D1CE4E5B9L;
        z ^= (z >>> 27); z *= 0x94D049BB133111EBL;
        z ^= (z >>> 31);
        long s = z & 0xFFFFFFFFL;
        return s == 0L ? 0x108A53L : s;
    }

    private void startCapture() {
        if (busy || b2Active || device == null || lifecyclePaused || cameraState != CAM_READY) {
            if (!busy && !b2Active) ThymeLogger.i(TAG, "CAMERA_BUSY_REJECT action=startCapture state=" + camStateName(cameraState) + " paused=" + lifecyclePaused);
            return;
        }
        lastCaptureFailed = false;
        lastStillIso = 0; lastStillExpNs = 0L; lastStillBoost = -1;
        captureCropAspect = cropAspect;
        snapshotCaptureLook();
        captureFocusNx = focusTapNx; captureFocusNy = focusTapNy;
        if (!burstActive && countdownRunning) return;
        beginBacklightOffForCapture("startCapture");
        ThymeLogger.i(TAG, "MODE=" + RAW_MODES[rawMode]);
        if (rawMode != 0) toast("RAW10 脱机抓取待标定，当前请用 PC/Frida");
        beginPreviewStageForCapture();
        busy = true;
        captureCallActive = true;
        final boolean b2Dng = rawMode == 0 && !isJpegOnlyOutput();
        ThymeLogger.i(TAG, "OUTPUT_PIPELINE mode=" + outputMode + " rawMode=" + rawMode + " b2Dng=" + b2Dng
                + " rawComputeBypassed=" + isJpegOnlyOutput() + " rawStatsExpected=" + b2Dng);
        shutter.animate().scaleX(0.88f).scaleY(0.88f).setDuration(90).withEndAction(new Runnable() {
            public void run() { shutter.animate().scaleX(1f).scaleY(1f).setDuration(120).start(); }
        }).start();
        new Thread(new Runnable() { public void run() {
            try {
                if (b2Dng) prepareB2Capture();
                if (focusBracketActive && lastCaptureFailed) {
                    ThymeLogger.w(TAG, "FOCUS_BRACKET_ABORT b2_arm_failed=true no_still_submitted=true");
                } else {
                    doCapture();
                }
            } finally {
                captureCallActive = false;
                finishCapture();
            }
        } }, "cap").start();
    }

    /** Runs on cap thread before the still shutter request. Failure is non-fatal: ordinary JPEG continues. */
    private void prepareB2Capture() {
        setStatus("正在准备 B2 RAW16...");
        try {
            captureCropAspect = cropAspect;
            // captureLook/intensity/bake/LUT were snapshotted on the UI thread at shutter commit.
            captureFocusNx = focusTapNx; captureFocusNy = focusTapNy;
            long effectiveRequestedShutterNs = exposureControl.requestedExpNsOr(manualShutterNs);
            ThymeB2Bridge.Session s = ThymeB2Bridge.arm(ThymeDngWriter.orientationForDeviceRotation(deviceRotation), effectiveRequestedShutterNs);
            b2Session = s;
            b2Active = true;
            ThymeLogger.i(TAG, "B2 ARMED orientation=" + s.orientation + " rt_ns=" + s.armRealtimeNs
                    + " timeoutMs=" + s.timeoutMs + " requestedShutterNs=" + s.requestedShutterNs
                    + " manualShutterNs=" + manualShutterNs + " servoEngaged=" + exposureControl.isEngaged()
                    + " ceiling_fallback=" + exposureControl.isCeilingFallback());
            setStatus("正在抓拍 108MP RAW16...");
            new Thread(new Runnable() { public void run() { packageB2Capture(s); } }, "b2dng").start();
        } catch (Throwable t) {
            ThymeLogger.w(TAG, "B2 ARM_FAIL " + t.getMessage());
            b2Active = false;
            b2Session = null;
            if (focusBracketActive) {
                lastCaptureFailed = true;
                ThymeLogger.event("FOCUS_BRACKET", "ABORT reason=b2_arm_failed detail=" + t.getMessage());
            }
            setStatus("B2 不可用，按普通拍照继续");
            toast("B2 脱机抓取不可用：请确认已授 KernelSU Root 且代理 v0.2 已挂载；本次按普通拍照处理");
        }
    }

    /** Bounded wait for the same-frame paired JPEG produced on the camera worker. Never blocks the shutter path. */
    private File awaitPairedJpegForPreview(long timeoutMs) {
        long end=SystemClock.elapsedRealtime()+timeoutMs;
        while(SystemClock.elapsedRealtime()<end){
            File f=lastPairedJpegFile;
            if(f!=null&&f.isFile()&&f.length()>1024L)return f;
            try{Thread.sleep(25L);}catch(InterruptedException e){Thread.currentThread().interrupt();return null;}
        }
        return null;
    }

    /** Arm a fresh preview stage for one capture; invalidates any extraction still in flight from an older frame. */
    private void beginPreviewStageForCapture() {
        StagedPreviewNv21 old;
        synchronized (previewStageLock) {
            old = stagedPreviewNv21;
            stagedPreviewNv21 = null;
            previewStageEpoch++;
            previewStageCanceled = false;
        }
        if (old != null) ThymeLogger.i(TAG, "DNG_PREVIEW_STAGE_CLEAR reason=new_capture bytes=" + old.nv21.length);
    }

    /** Drop the staged YUV buffer immediately on cancel/failure/pause and invalidate any in-progress extraction. */
    private void clearStagedPreview(String why) {
        StagedPreviewNv21 old;
        synchronized (previewStageLock) {
            old = stagedPreviewNv21;
            stagedPreviewNv21 = null;
            previewStageEpoch++;
            previewStageCanceled = true;
        }
        if (old != null) ThymeLogger.i(TAG, "DNG_PREVIEW_STAGE_CLEAR reason=" + why + " bytes=" + old.nv21.length);
    }

    private void stagePreviewNv21(ThymeB2Bridge.Session owner, byte[] nv21, long stageStartNs, long downsampleNs, long observedEpoch) {
        boolean stored = false;
        int replaced = 0;
        synchronized (previewStageLock) {
            if (!previewStageCanceled && observedEpoch == previewStageEpoch && owner == b2Session && b2Active
                    && rawMode == 0 && !skipJpegOnDng) {
                if (stagedPreviewNv21 != null) replaced = stagedPreviewNv21.nv21.length;
                stagedPreviewNv21 = new StagedPreviewNv21(owner, nv21, stageStartNs, downsampleNs);
                stored = true;
            }
        }
        if (stored) {
            ThymeLogger.i(TAG, String.format(Locale.US,
                    "DNG_PREVIEW_STAGED previewMode=yuv_fast width=%d height=%d bufferBytes=%d previewDownsampleMs=%.3f replacedBytes=%d",
                    DNG_PREVIEW_W, DNG_PREVIEW_H, nv21.length, downsampleNs / 1_000_000.0, replaced));
        } else {
            ThymeLogger.i(TAG, "DNG_PREVIEW_STAGE_DISCARD reason=invalidated bytes=" + nv21.length);
        }
    }

    /** Save thread takes ownership of the staged buffer for this B2 Session only. */
    private StagedPreviewNv21 awaitStagedPreview(ThymeB2Bridge.Session owner, long timeoutMs) {
        long endNs = System.nanoTime() + timeoutMs * 1_000_000L;
        for (;;) {
            synchronized (previewStageLock) {
                if (stagedPreviewNv21 != null) {
                    StagedPreviewNv21 got = stagedPreviewNv21;
                    stagedPreviewNv21 = null;
                    previewStageEpoch++;
                    if (got.owner == owner) return got;
                }
                if (previewStageCanceled || !b2Active || b2Session != owner) return null;
            }
            if (System.nanoTime() >= endNs) return null;
            try { Thread.sleep(20L); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return null; }
        }
    }

    /**
     * Direct 8x point downsample from the same-frame vendor YUV_420_888 image into a compact NV21 buffer.
     * This vendor stores plane[1]=Cr(V) and plane[2]=Cb(U), so NV21 is written as Y followed by V,U pairs.
     */
    private static byte[] downsampleYuv420ToNv21(Image img) throws java.io.IOException {
        if (img == null || img.getWidth() != W || img.getHeight() != H)
            throw new java.io.IOException("preview YUV dimensions invalid");
        Image.Plane[] planes = img.getPlanes();
        if (planes == null || planes.length < 3) throw new java.io.IOException("preview YUV planes missing");
        Image.Plane py = planes[0], pv = planes[1], pu = planes[2];
        ByteBuffer yb = py.getBuffer(), vb = pv.getBuffer(), ub = pu.getBuffer();
        int ys = py.getRowStride(), yp = py.getPixelStride();
        int vs = pv.getRowStride(), vp = pv.getPixelStride();
        int us = pu.getRowStride(), up = pu.getPixelStride();
        if (ys <= 0 || yp <= 0 || vs <= 0 || vp <= 0 || us <= 0 || up <= 0)
            throw new java.io.IOException("preview YUV strides invalid");
        byte[] out = new byte[DNG_PREVIEW_W * DNG_PREVIEW_H * 3 / 2];
        int oy = 0;
        for (int dy = 0; dy < DNG_PREVIEW_H; dy++) {
            int rowBase = dy * DNG_PREVIEW_DOWNSCALE * ys;
            for (int dx = 0; dx < DNG_PREVIEW_W; dx++)
                out[oy++] = yb.get(rowBase + dx * DNG_PREVIEW_DOWNSCALE * yp);
        }
        int uvBase = DNG_PREVIEW_W * DNG_PREVIEW_H;
        // NV21 stores one V,U pair per 2x2 output luma block: 752x564 chroma pairs.
        // Output chroma (cx,cy) maps to full chroma (cx*8,cy*8), i.e. 8x on the 6016x4512 planes.
        int cw = DNG_PREVIEW_W / 2, ch = DNG_PREVIEW_H / 2;
        for (int cy = 0; cy < ch; cy++) {
            int vRow = cy * DNG_PREVIEW_DOWNSCALE * vs;
            int uRow = cy * DNG_PREVIEW_DOWNSCALE * us;
            int o = uvBase + cy * cw * 2;
            for (int cx = 0; cx < cw; cx++) {
                int sx = cx * DNG_PREVIEW_DOWNSCALE;
                out[o + cx * 2] = vb.get(vRow + sx * vp);       // V (Cr)
                out[o + cx * 2 + 1] = ub.get(uRow + sx * up);   // U (Cb)
            }
        }
        return out;
    }

    /** Called only on the b2dng save thread; YuvImage accepts NV21 as continuous Y + interleaved VU. */
    private static byte[] encodeStagedPreviewNv21(StagedPreviewNv21 staged) throws java.io.IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(262144);
        YuvImage yuv = new YuvImage(staged.nv21, ImageFormat.NV21, DNG_PREVIEW_W, DNG_PREVIEW_H, null);
        boolean ok = yuv.compressToJpeg(new Rect(0, 0, DNG_PREVIEW_W, DNG_PREVIEW_H), DNG_PREVIEW_JPEG_QUALITY, bos);
        byte[] jpeg = bos.toByteArray();
        if (!ok || jpeg.length < 1000 || jpeg[0] != (byte)0xFF || jpeg[1] != (byte)0xD8)
            throw new java.io.IOException("yuv preview encode failed");
        return jpeg;
    }

    /** Decode the unrotated same-frame JPEG at reduced sample size and re-encode an Android/Baseline JPEG for IFD0. */
    private static PreviewJpegResult buildDngPreviewJpeg(File src) throws java.io.IOException {
        return buildDngPreviewJpeg(src, null);
    }

    /** v1.2.0: optional mono ColorMatrix is applied after downscale so IFD0 preview is neutral gray. */
    private static PreviewJpegResult buildDngPreviewJpeg(File src, float[] grayMatrix) throws java.io.IOException {
        long t0=System.nanoTime();
        BitmapFactory.Options bounds=new BitmapFactory.Options(); bounds.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(src.getAbsolutePath(),bounds);
        if(bounds.outWidth<=0||bounds.outHeight<=0)throw new java.io.IOException("preview source bounds invalid");
        int sample=1; while(Math.max(bounds.outWidth,bounds.outHeight)/sample>1600&&sample<32)sample*=2;
        BitmapFactory.Options opt=new BitmapFactory.Options(); opt.inSampleSize=sample; opt.inPreferredConfig=Bitmap.Config.ARGB_8888;
        Bitmap b=BitmapFactory.decodeFile(src.getAbsolutePath(),opt);
        if(b==null)throw new java.io.IOException("preview decode failed");
        int outW=b.getWidth(),outH=b.getHeight(),longEdge=Math.max(outW,outH);
        if(longEdge>1600||longEdge<1280){
            float scale=(longEdge>1600?1600f:1280f)/longEdge; int nw=Math.max(1,Math.round(outW*scale)),nh=Math.max(1,Math.round(outH*scale));
            Bitmap scaled=Bitmap.createScaledBitmap(b,nw,nh,true); if(scaled!=b){b.recycle();b=scaled;} outW=nw;outH=nh;
        }
        if(grayMatrix!=null){
            Bitmap gray=Bitmap.createBitmap(outW,outH,Bitmap.Config.ARGB_8888);
            Canvas canvas=new Canvas(gray);
            Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
            paint.setColorFilter(new ColorMatrixColorFilter(grayMatrix));
            canvas.drawBitmap(b,0f,0f,paint);
            b.recycle();
            b=gray;
        }
        long decodeNs=System.nanoTime()-t0;
        long e0=System.nanoTime();
        int quality=78; ByteArrayOutputStream bos=new ByteArrayOutputStream(262144);
        boolean ok=b.compress(Bitmap.CompressFormat.JPEG,quality,bos); byte[] jpeg=bos.toByteArray();
        int decodedW=outW,decodedH=outH; b.recycle();
        long encodeNs=System.nanoTime()-e0;
        if(!ok||jpeg.length<1000||jpeg[0]!=(byte)0xFF||jpeg[1]!=(byte)0xD8)throw new java.io.IOException("preview encode failed");
        ThymeLogger.i(TAG,String.format(Locale.US,"DNG_PREVIEW_JPEG source=%s sourceWxH=%dx%d sample=%d outWxH=%dx%d quality=%d bytes=%d downsampleMs=%.3f encodeMs=%.3f totalMs=%.3f orientationMode=sameAsRaw",
                src.getName(),bounds.outWidth,bounds.outHeight,sample,decodedW,decodedH,quality,jpeg.length,decodeNs/1_000_000.0,encodeNs/1_000_000.0,(System.nanoTime()-t0)/1_000_000.0));
        return new PreviewJpegResult(jpeg, decodeNs, encodeNs);
    }

    /** Exact full-frame native RAW16 statistics; called once on the save thread, mmap read-only and no raw copy. */
    private void analyzeRawForUi(File raw){
        try{
            ThymeRawStats.Result r=ThymeRawStats.analyze(raw);
            lastRawStatsResult=r;
            org.json.JSONObject o=new org.json.JSONObject();
            o.put("total",r.total);o.put("clipped",r.clipped);o.put("clippedPct",r.clippedPct);o.put("zeros",r.zeros);o.put("zeroPct",r.zeroPct);
            o.put("maxRun",r.maxZeroRun);o.put("belowBlack",r.belowBlack);o.put("belowBlackPct",r.belowBlackPct);o.put("min",r.min);o.put("max",r.max);o.put("mean",r.mean);
            o.put("statsMs",r.statsMs);o.put("statsUs",r.statsUs);o.put("bins",64);o.put("threads",6);o.put("blackLevel",64);o.put("whiteLevel",1023);o.put("sampling","block_checker_1of16");o.put("samplingFraction",0.0625);
            org.json.JSONArray hr=new org.json.JSONArray(),hg=new org.json.JSONArray(),hb=new org.json.JSONArray(),hy=new org.json.JSONArray();
            StringBuilder sr=new StringBuilder(),sg=new StringBuilder(),sb=new StringBuilder(),sl=new StringBuilder();
            for(int i=0;i<64;i++){hr.put(r.histR[i]);hg.put(r.histG[i]);hb.put(r.histB[i]);hy.put(r.histLuma[i]);if(i>0){sr.append(',');sg.append(',');sb.append(',');sl.append(',');}sr.append(r.histR[i]);sg.append(r.histG[i]);sb.append(r.histB[i]);sl.append(r.histLuma[i]);}
            o.put("histR",hr);o.put("histG",hg);o.put("histB",hb);o.put("histLuma",hy);
            lastRawStatsJson=o.toString();
            ThymeLogger.i(TAG,String.format(Locale.US,"RAW_STATS sampledSamples=%d sampling=block_checker_1of16 fraction=0.0625 clipped=%d clippedPct=%.6f zeros=%d zeroPct=%.6f maxRun=%d belowBlack=%d belowBlackPct=%.6f min=%d max=%d mean=%.6f statsMs=%.3f statsUs=%d bins=64 threads=6 blackLevel=64 whiteLevel=1023 histR=[%s] histG=[%s] histB=[%s] histLuma=[%s]",
                    r.total,r.clipped,r.clippedPct,r.zeros,r.zeroPct,r.maxZeroRun,r.belowBlack,r.belowBlackPct,r.min,r.max,r.mean,r.statsMs,r.statsUs,sr,sg,sb,sl));
        }catch(Throwable t){
            lastRawStatsJson="{}";
            lastRawStatsResult=null;
            ThymeLogger.w(TAG,"RAW_STATS_FAIL "+t);
        }
    }

    /** Build the same-frame IFD0 preview for a LinearRaw DNG (never used by the legacy CFA path). */
    private LinearPreviewInfo buildLinearPreview(ThymeB2Bridge.Session s, ThymeDngWriter.Metadata meta) {
        LinearPreviewInfo info = new LinearPreviewInfo();
        if (skipJpegOnDng) {
            meta.previewJpeg = null;
            ThymeLogger.i(TAG, "LINEAR_PREVIEW none reason=skip_jpeg_on_dng layout=single_ifd_fallback");
            return info;
        }
        StagedPreviewNv21 staged = awaitStagedPreview(s, DNG_PREVIEW_STAGE_WAIT_MS);
        if (staged != null) {
            info.downsampleMs = staged.downsampleNs / 1_000_000.0;
            long e0 = System.nanoTime();
            try {
                byte[] pj = encodeStagedPreviewNv21(staged);
                info.encodeMs = (System.nanoTime() - e0) / 1_000_000.0;
                info.totalMs = info.downsampleMs + info.encodeMs;
                info.bytes = pj.length;
                info.mode = "yuv_fast";
                meta.previewJpeg = pj;
                ThymeLogger.i(TAG, String.format(Locale.US,
                        "LINEAR_PREVIEW previewMode=yuv_fast previewDownsampleMs=%.3f previewEncodeMs=%.3f previewTotalMs=%.3f previewBytes=%d layout=dual_ifd source=yuv420_8x width=%d height=%d quality=%d orientationMode=sameAsRaw",
                        info.downsampleMs, info.encodeMs, info.totalMs, info.bytes, DNG_PREVIEW_W, DNG_PREVIEW_H, DNG_PREVIEW_JPEG_QUALITY));
            } catch (Throwable pe) {
                info.encodeMs = (System.nanoTime() - e0) / 1_000_000.0;
                meta.previewJpeg = null;
                ThymeLogger.w(TAG, "LINEAR_PREVIEW_YUV_FAIL " + pe + " fallback=jpeg_fallback");
            }
        }
        if (meta.previewJpeg == null) {
            long pw0 = SystemClock.elapsedRealtime();
            File paired = awaitPairedJpegForPreview(2500L);
            if (paired == null) {
                ThymeLogger.w(TAG, "LINEAR_PREVIEW none reason=paired_jpeg_unavailable waitMs=" + (SystemClock.elapsedRealtime() - pw0) + " layout=single_ifd_fallback");
            } else if (lastPairedJpegBaked) {
                meta.previewJpeg = null;
                ThymeLogger.i(TAG, "LINEAR_PREVIEW none reason=baked_paired_jpeg_not_used_for_dng_preview rawPixelsUntouched=true layout=single_ifd_fallback");
            } else {
                try {
                    PreviewJpegResult pr = buildDngPreviewJpeg(paired);
                    meta.previewJpeg = pr.jpeg;
                    info.mode = "jpeg_fallback"; info.bytes = pr.jpeg.length;
                    info.downsampleMs = pr.downsampleNs / 1_000_000.0;
                    info.encodeMs = pr.encodeNs / 1_000_000.0;
                    info.totalMs = info.downsampleMs + info.encodeMs;
                    ThymeLogger.i(TAG, String.format(Locale.US,
                            "LINEAR_PREVIEW previewMode=jpeg_fallback previewDownsampleMs=%.3f previewEncodeMs=%.3f previewTotalMs=%.3f previewBytes=%d layout=dual_ifd source=%s waitMs=%d orientationMode=sameAsRaw",
                            info.downsampleMs, info.encodeMs, info.totalMs, info.bytes, paired.getName(), SystemClock.elapsedRealtime() - pw0));
                } catch (Throwable pe) {
                    meta.previewJpeg = null;
                    ThymeLogger.w(TAG, "LINEAR_PREVIEW none reason=" + pe + " layout=single_ifd_fallback");
                }
            }
        }
        if (!"yuv_fast".equals(info.mode) && !"jpeg_fallback".equals(info.mode)) {
            info.mode = "none"; info.bytes = 0; info.downsampleMs = info.encodeMs = info.totalMs = 0.0;
        }
        return info;
    }

    /**
     * v1.2.0 mono108 IFD0 preview. The staged camera YUV is never written as color: the same
     * optical filter weights used by the RAW synthesis are baked into neutral RGB before JPEG
     * encoding. The paired-JPEG fallback is also re-mapped to neutral gray, so dng_jpeg cannot
     * pair a mono DNG with a color thumbnail even after a paired bake fallback.
     */
    private LinearPreviewInfo buildMonoLinearPreview(ThymeB2Bridge.Session s, ThymeDngWriter.Metadata meta, String filter) {
        LinearPreviewInfo info = new LinearPreviewInfo();
        if (skipJpegOnDng) {
            meta.previewJpeg = null;
            ThymeLogger.i(TAG, "MONO_PREVIEW none reason=skip_jpeg_on_dng layout=single_ifd_fallback");
            return info;
        }
        final float[] gray = ThymeLooks.monoColorMatrix(filter);
        StagedPreviewNv21 staged = awaitStagedPreview(s, DNG_PREVIEW_STAGE_WAIT_MS);
        if (staged != null) {
            info.downsampleMs = staged.downsampleNs / 1_000_000.0;
            long e0 = System.nanoTime();
            try {
                long grayNs = ThymeLookBaker.nativeBakeMatrix(staged.nv21, DNG_PREVIEW_W, DNG_PREVIEW_H, gray);
                if (grayNs < 0) throw new java.io.IOException("native preview grayscale bake failed");
                byte[] pj = encodeStagedPreviewNv21(staged);
                info.encodeMs = (System.nanoTime() - e0) / 1_000_000.0;
                info.totalMs = info.downsampleMs + info.encodeMs;
                info.bytes = pj.length;
                info.mode = "mono_yuv_fast";
                meta.previewJpeg = pj;
                ThymeLogger.event("MONO_PREVIEW", String.format(Locale.US,
                        "previewMode=mono_yuv_fast filter=%s weights=%s previewDownsampleMs=%.3f previewEncodeMs=%.3f previewTotalMs=%.3f previewBytes=%d layout=dual_ifd source=yuv420_8x width=%d height=%d quality=%d neutralGray=true chromaExpected=128 orientationMode=sameAsRaw nativeGrayMs=%.3f",
                        filter, Arrays.toString(ThymeSettings.rawMonoWeights(filter)), info.downsampleMs, info.encodeMs, info.totalMs,
                        info.bytes, DNG_PREVIEW_W, DNG_PREVIEW_H, DNG_PREVIEW_JPEG_QUALITY, grayNs / 1_000_000.0));
            } catch (Throwable pe) {
                info.encodeMs = (System.nanoTime() - e0) / 1_000_000.0;
                meta.previewJpeg = null;
                ThymeLogger.w(TAG, "MONO_PREVIEW_YUV_FAIL " + pe + " fallback=jpeg_fallback");
            }
        }
        if (meta.previewJpeg == null) {
            long pw0 = SystemClock.elapsedRealtime();
            File paired = awaitPairedJpegForPreview(2500L);
            if (paired == null) {
                ThymeLogger.w(TAG, "MONO_PREVIEW none reason=paired_jpeg_unavailable waitMs=" + (SystemClock.elapsedRealtime() - pw0) + " layout=single_ifd_fallback");
            } else if (lastPairedJpegBaked && (lastPairedJpegGrainBaked || lastPairedJpegHalationBaked)) {
                // v1.3.0/v1.4.0: a creatively baked paired JPEG may carry grain or colour halation,
                // but DNG IFD0 must stay untouched. Never derive IFD0 from such a paired JPEG.
                meta.previewJpeg = null;
                ThymeLogger.i(TAG, "MONO_PREVIEW none reason=creative_baked_paired_jpeg_not_used_for_dng_preview rawPixelsUntouched=true layout=single_ifd_fallback");
            } else {
                try {
                    PreviewJpegResult pr = buildDngPreviewJpeg(paired, gray);
                    meta.previewJpeg = pr.jpeg;
                    info.mode = "mono_jpeg_fallback"; info.bytes = pr.jpeg.length;
                    info.downsampleMs = pr.downsampleNs / 1_000_000.0;
                    info.encodeMs = pr.encodeNs / 1_000_000.0;
                    info.totalMs = info.downsampleMs + info.encodeMs;
                    ThymeLogger.event("MONO_PREVIEW", String.format(Locale.US,
                            "previewMode=mono_jpeg_fallback filter=%s previewDownsampleMs=%.3f previewEncodeMs=%.3f previewTotalMs=%.3f previewBytes=%d layout=dual_ifd source=%s pairedJpegMono=%s waitMs=%d neutralGray=true chromaExpected=128 orientationMode=sameAsRaw",
                            filter, info.downsampleMs, info.encodeMs, info.totalMs, info.bytes, paired.getName(),
                            lastPairedJpegMono, SystemClock.elapsedRealtime() - pw0));
                } catch (Throwable pe) {
                    meta.previewJpeg = null;
                    ThymeLogger.w(TAG, "MONO_PREVIEW none reason=" + pe + " layout=single_ifd_fallback");
                }
            }
        }
        if (!"mono_yuv_fast".equals(info.mode) && !"mono_jpeg_fallback".equals(info.mode)) {
            info.mode = "none"; info.bytes = 0; info.downsampleMs = info.encodeMs = info.totalMs = 0.0;
        }
        return info;
    }

    /**
     * v1.2.0 mono108 single-frame pipeline. The native core streams the original 108MP RAW16
     * directly to either an uncompressed 16-bit mono DNG or 256px one-channel SOF3 tiles; no
     * Java RAW array and no full-frame float/RGB accumulator is allocated. DNG and paired JPEG
     * share the same capture-time optical filter snapshot.
     */
    private boolean packageMono108Output(ThymeB2Bridge.Session s, File rawTmp, File cache) throws Exception {
        final String mode = ThymeLinearRaw.MODE_MONO108;
        final String filter = ThymeSettings.normalizeRawMonoFilter(rawMonoFilter);
        final double[] w = ThymeSettings.rawMonoWeights(filter);
        final long saveT0 = SystemClock.elapsedRealtime();
        ThymeDngWriter.Metadata meta = ThymeB2Bridge.metadata(this, s);
        meta.software = "thyme108 Android B2 v0.3 MonoLinear108 v1.2.0";
        meta.profileName = null; // strict mono header never emits a color/look profile name
        meta.linearBaselineExposureEv = 0.0;
        meta.opcodeList2 = null; meta.lscBaselineExposureEv = 0.0;
        meta.lookTableDims = null; meta.lookTableData = null;
        meta.badPixelRowCol = null; meta.badPixelBayerPhase = 0;
        meta.defaultUserCrop = ThymeDngWriter.userCropPixels(captureCropAspect);
        final double[] asn = meta.asShotNeutral;
        if (asn == null || asn.length != 3 || !(asn[0] > 0.0) || !(asn[2] > 0.0)
                || !Double.isFinite(asn[0]) || !Double.isFinite(asn[2]))
            throw new java.io.IOException("invalid mono AsShotNeutral for reciprocal gains");
        final double gR = 1.0 / asn[0], gG = 1.0, gB = 1.0 / asn[2];
        if (!(gR > 0.0) || !(gB > 0.0) || !Double.isFinite(gR) || !Double.isFinite(gB))
            throw new java.io.IOException("invalid mono white-balance gains");
        final int cfa = meta.linearCfaPattern;
        final int scaledWhite = ThymeLinearRaw.scaledMonoWhite(meta.linearWhiteLevel,
                meta.linearBlackR, meta.linearBlackG, meta.linearBlackB,
                w[0], w[1], w[2], gR, gG, gB);
        meta.linearMonoWhiteLevel = scaledWhite;
        final int k = ThymeLinearRaw.scaleK(meta.linearWhiteLevel);
        final String cfaName = ThymeLinearRaw.cfaName(cfa);
        final String gains = String.format(Locale.US, "%.6f,%.6f,%.6f", gR, gG, gB);
        final boolean wantSof3 = getSharedPreferences(ThymeSettings.PREFS_NAME, 0)
                .getBoolean(ThymeSettings.PREF_DNG_LOSSLESS_ENABLED, false);
        String recipe = "mode=mono108;filter=" + filter + ";frames=1;expNs=" + meta.exposureNs + ";iso=" + meta.iso
                + ";mul=1;badPx=0;compressed=" + (wantSof3 ? "sof3" : "uncompressed")
                + ";cfa=" + cfaName + ";weights=" + String.format(Locale.US, "%.4f,%.4f,%.4f", w[0], w[1], w[2]);
        meta.imageDescription = recipe;
        meta.userComment = "Thyme108 M3E " + recipe;
        LinearPreviewInfo pinfo = buildMonoLinearPreview(s, meta, filter);
        File headerTmp = new File(cache, "mono_header_" + s.armRealtimeNs + ".bin");
        File payloadTmp = null;
        File dngTmp = null;
        boolean published = false;
        try {
            int headerBytes = 0;
            long expectedPayload = ThymeLinearRaw.MONO_RAW_BYTES;
            int compression = 1, encodeThreads = 0, maxCodeLen = 0;
            boolean sof3Ok = false;
            double synthMs = 0.0, encodeMs = 0.0, elapsedMs = 0.0, heapDeltaMB = 0.0;
            long nativeElapsedNs = 0L;
            ThymeLinearRaw.MonoResult mr = null;
            ThymeLinearRaw.MonoSof3Result sr = null;
            if (wantSof3) {
                try {
                    payloadTmp = new File(cache, "mono_sof3_" + s.armRealtimeNs + ".bin");
                    Runtime rt = Runtime.getRuntime();
                    long heapBefore = rt.totalMemory() - rt.freeMemory();
                    long call0 = System.nanoTime();
                    sr = ThymeLinearRaw.mono108Sof3ToFile(rawTmp.getAbsolutePath(), payloadTmp.getAbsolutePath(),
                            cfa, meta.linearBlackR, meta.linearBlackG, meta.linearBlackB,
                            meta.linearWhiteLevel, scaledWhite, w[0], w[1], w[2], gR, gG, gB);
                    long wallNs = System.nanoTime() - call0;
                    long heapAfter = rt.totalMemory() - rt.freeMemory();
                    heapDeltaMB = (heapAfter - heapBefore) / 1048576.0;
                    nativeElapsedNs = wallNs;
                    int tcols = (W + 255) / 256, trows = (H + 255) / 256;
                    if (sr.tileCount != tcols * trows) throw new java.io.IOException("mono SOF3 tile count mismatch " + sr.tileCount);
                    expectedPayload = sr.payloadBytes;
                    headerBytes = ThymeDngWriter.writeMonoLinearHeaderOnly(headerTmp, meta, sr.tileByteCounts);
                    do { dngTmp = new File(cache, "THYME108_" + System.currentTimeMillis() + ".dng"); } while (dngTmp.exists());
                    try (java.io.FileOutputStream fo = new java.io.FileOutputStream(dngTmp);
                         java.io.FileInputStream fi = new java.io.FileInputStream(headerTmp)) {
                        byte[] bb = new byte[1 << 20]; int nr;
                        while ((nr = fi.read(bb)) > 0) fo.write(bb, 0, nr);
                        try (java.io.FileInputStream pi = new java.io.FileInputStream(payloadTmp)) {
                            while ((nr = pi.read(bb)) > 0) fo.write(bb, 0, nr);
                        }
                        fo.flush(); fo.getFD().sync();
                    }
                    if (dngTmp.length() != headerBytes + expectedPayload)
                        throw new java.io.IOException("mono SOF3 output size mismatch got=" + dngTmp.length() + " expected=" + (headerBytes + expectedPayload));
                    compression = 7; sof3Ok = true;
                    encodeThreads = sr.threads; maxCodeLen = sr.maxCodeLen;
                    elapsedMs = sr.elapsedMs(); synthMs = sr.synthMs(); encodeMs = sr.encodeMs();
                    ThymeLogger.event("MONO_SOF3", String.format(Locale.US,
                            "filter=%s tiles=%d tileCols=%d tileRows=%d tileWidth=256 tileLength=256 components=1 bitsPerSample=16 predictor=1 payloadBytes=%d encodeMs=%.3f synthMs=%.3f totalMs=%.3f threads=%d maxCodeLen=%d compressed=true",
                            filter, sr.tileCount, tcols, trows, sr.payloadBytes, sr.encodeMs(), sr.synthMs(), sr.elapsedMs(), sr.threads, sr.maxCodeLen));
                } catch (Throwable se) {
                    sof3Ok = false; compression = 1; expectedPayload = ThymeLinearRaw.MONO_RAW_BYTES;
                    if (payloadTmp != null) { try { payloadTmp.delete(); } catch (Throwable ignored) {} }
                    if (dngTmp != null && dngTmp.exists()) { try { dngTmp.delete(); } catch (Throwable ignored) {} }
                    dngTmp = null;
                    ThymeLogger.w(TAG, "MONO_SOF3_FALLBACK reason=" + se + " compression=1");
                    meta.imageDescription = meta.imageDescription.replace("compressed=sof3", "compressed=uncompressed");
                    meta.userComment = "Thyme108 M3E " + meta.imageDescription;
                }
            }
            if (!sof3Ok) {
                headerBytes = ThymeDngWriter.writeMonoLinearHeaderOnly(headerTmp, meta);
                if (dngTmp == null) do { dngTmp = new File(cache, "THYME108_" + System.currentTimeMillis() + ".dng"); } while (dngTmp.exists());
                Runtime rt = Runtime.getRuntime();
                long heapBefore = rt.totalMemory() - rt.freeMemory();
                long call0 = System.nanoTime();
                mr = ThymeLinearRaw.mono108ToFile(rawTmp.getAbsolutePath(), headerTmp.getAbsolutePath(), dngTmp.getAbsolutePath(),
                        cfa, meta.linearBlackR, meta.linearBlackG, meta.linearBlackB,
                        meta.linearWhiteLevel, scaledWhite, w[0], w[1], w[2], gR, gG, gB);
                long wallNs = System.nanoTime() - call0;
                long heapAfter = rt.totalMemory() - rt.freeMemory();
                heapDeltaMB = (heapAfter - heapBefore) / 1048576.0;
                nativeElapsedNs = wallNs;
                expectedPayload = mr.payloadBytes();
                if (dngTmp.length() != headerBytes + expectedPayload)
                    throw new java.io.IOException("mono output size mismatch got=" + dngTmp.length() + " expected=" + (headerBytes + expectedPayload));
                if (mr.outW != W || mr.outH != H || mr.k != k || mr.scaledWhite != scaledWhite)
                    throw new java.io.IOException("mono native metrics mismatch");
                encodeThreads = mr.threads;
                elapsedMs = mr.elapsedMs(); synthMs = elapsedMs; encodeMs = 0.0;
                compression = 1;
            }
            ThymeLogger.event("MONO_RAW_SYNTH", String.format(Locale.US,
                    "width=%d height=%d filter=%s cfa=%s gains=%s weights=%.4f,%.4f,%.4f scaleK=%d scaledWhite=%d compressed=%s elapsedMs=%.3f heapDeltaMB=%.3f bytesOut=%d threads=%d synthMs=%.3f encodeMs=%.3f tileCount=%d maxCodeLen=%d nativeWallMs=%.3f",
                    W, H, filter, cfaName, gains, w[0], w[1], w[2], k, scaledWhite, sof3Ok, elapsedMs, heapDeltaMB,
                    expectedPayload, encodeThreads, synthMs, encodeMs, sof3Ok ? sr.tileCount : 0, maxCodeLen, nativeElapsedNs / 1_000_000.0));
            rawStackLastAccumulateMs = synthMs; rawStackLastWriteMs = encodeMs; rawStackLastTotalComputeMs = elapsedMs;
            rawStackLastK = k; rawStackLastOutW = W; rawStackLastOutH = H; rawStackLastFrames = 1;
            rawStackLastIso = meta.iso; rawStackLastExpNs = meta.exposureNs; rawStackLastGains = gains;
            rawStackDngBytes = dngTmp.length(); rawStackLastDngName = dngTmp.getName();
            Uri uri = publishToGallery(dngTmp, "image/x-adobe-dng");
            if (uri == null) throw new java.io.IOException("MediaStore 发布 mono Linear DNG 失败");
            published = true;
            if (!skipJpegOnDng && lastPairedJpegUri == null) {
                long pw = SystemClock.elapsedRealtime();
                while (lastPairedJpegUri == null && SystemClock.elapsedRealtime() - pw < 1800L) {
                    try { Thread.sleep(20L); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); break; }
                }
            }
            long totalSaveMs = SystemClock.elapsedRealtime() - saveT0;
            rawStackTotalSaveMs = totalSaveMs;
            CaptureRecord rec = new CaptureRecord();
            rec.id = s.armRealtimeNs; rec.createdAt = System.currentTimeMillis();
            rec.outputMode = ThymeSettings.OUTPUT_DNG_ONLY.equals(outputMode) ? ThymeSettings.OUTPUT_DNG_ONLY : ThymeSettings.OUTPUT_DNG_JPEG;
            rec.dngName = dngTmp.getName(); rec.dngUri = uri.toString();
            rec.jpegUri = lastPairedJpegUri == null ? "" : lastPairedJpegUri.toString();
            rec.jpegPath = lastPairedJpegPath == null ? "" : lastPairedJpegPath;
            rec.iso = meta.iso; rec.exposureNs = meta.exposureNs; rec.ev = evCompIndex * aeCompStep;
            rec.wbMode = wbMode; rec.wbKelvin = wbTempK; rec.wbTint = wbTint;
            rec.cropAspect = captureCropAspect; rec.look = captureLook;
            rec.compression = compression; rec.fileBytes = dngTmp.length(); rec.payloadBytes = expectedPayload;
            rec.compressionRatio = compression == 7 ? ThymeLinearRaw.MONO_RAW_BYTES / (double) Math.max(1L, dngTmp.length()) : 1.0;
            rec.savingPct = compression == 7 ? (1.0 - dngTmp.length() / (double) (headerBytes + ThymeLinearRaw.MONO_RAW_BYTES)) * 100.0 : 0.0;
            rec.totalSaveMs = totalSaveMs;
            rec.focusNx = captureFocusNx; rec.focusNy = captureFocusNy;
            rec.rawComputeMode = mode;
            rec.rawComputeLabel = "黑白 · 108MP · " + filter + " · 单通道线性黑白";
            rec.linearFactor = 0; rec.linearOutW = W; rec.linearOutH = H; rec.stackFrames = 1; rec.linearK = k;
            rec.hasStats = false;
            addCaptureRecord(rec);
            final CaptureRecord savedRec = rec;
            runOnUiThread(new Runnable() { public void run() { onCaptureSaved(savedRec); } });
            hapticSaveDone();
            ThymeLogger.event("MONO_LINEAR_DNG_SAVED", String.format(Locale.US,
                    "uri=%s mode=mono108 filter=%s cfa=%s outW=%d outH=%d k=%d scaledWhite=%d fileBytes=%d headerBytes=%d payloadBytes=%d compression=%d sof3=%s elapsedMs=%.3f totalSaveMs=%d previewMode=%s previewBytes=%d pairedJpeg=%s pairedJpegMono=%s cfaTagsWritten=0 opcodeBytes=0 colorMatrixWritten=false asShotNeutralWritten=false profileLookWritten=false blackRGB=%d,%d,%d white=%d iso=%d expNs=%d gains=%s rawTempsRemaining=0",
                    uri, filter, cfaName, W, H, k, scaledWhite, dngTmp.length(), headerBytes, expectedPayload, compression,
                    sof3Ok ? "true" : "false", elapsedMs, totalSaveMs, pinfo.mode, pinfo.bytes,
                    lastPairedJpegUri == null ? "none" : lastPairedJpegUri, lastPairedJpegMono,
                    meta.linearBlackR, meta.linearBlackG, meta.linearBlackB, meta.linearWhiteLevel, meta.iso, meta.exposureNs, gains));
            setStatus("已保存 黑白 · 108MP · 单通道线性黑白 DNG");
            toast("已保存 黑白 · 108MP · " + (sof3Ok ? "SOF3 无损" : "未压缩") + " · " + ThymeSettings.rawMonoFilterLabel(filter));
            refreshLatestThumbnail();
            return true;
        } finally {
            try { headerTmp.delete(); } catch (Throwable ignored) {}
            if (payloadTmp != null) { try { payloadTmp.delete(); } catch (Throwable ignored) {} }
            if (dngTmp != null) { try { dngTmp.delete(); } catch (Throwable ignored) {} }
        }
    }

    /**
     * v0.9.16 LinearRaw pipeline. Single bin modes allocate a one-frame handle; static stack reuses
     * rawStackSession across N serial captures. Every RAW16 temp is accumulated then deleted before
     * the next frame can start; only the final frame publishes one composite Linear DNG.
     * @return true when the final/bin Linear DNG was published, false for a successful intermediate stack frame.
     */
    private boolean packageLinearOutput(ThymeB2Bridge.Session s, File rawTmp, File cache) throws Exception {
        if (ThymeLinearRaw.isMonoMode(rawComputeMode)) return packageMono108Output(s, rawTmp, cache);
        final String mode = rawComputeMode;
        final int factor = ThymeLinearRaw.factorForMode(mode);
        final int frames = ThymeLinearRaw.framesForMode(mode, rawStackFrames);
        final boolean stack = ThymeLinearRaw.isStackMode(mode);
        final boolean hdr = ThymeLinearRaw.isHdrMode(mode);
        final boolean sequential = ThymeLinearRaw.isSequentialMode(mode);
        if (factor == 0) throw new java.io.IOException("linear pipeline with mode=" + mode);
        final long saveT0 = SystemClock.elapsedRealtime();
        ThymeDngWriter.Metadata meta = ThymeB2Bridge.metadata(this, s);
        meta.software = hdr ? "thyme108 Android B2 v0.3 LinearRaw HDR v0.9.23" : "thyme108 Android B2 v0.3 LinearRaw v0.9.16";
        meta.profileName = hdr ? ("Thyme108 M3E v0.9.23 LinearRaw HDR " + frames + "EXP " + (factor == 2 ? "27MP" : "12MP"))
                : ("Thyme108 M3E v0.9.16 LinearRaw " + (factor == 2 ? "27MP" : "12MP") + (stack ? " STACK " + frames + "F" : " BIN"));
        meta.linearBaselineExposureEv = hdr ? ThymeLinearRaw.HDR_BASELINE_EXPOSURE_EV : 0.0;
        // Explicit LSC policy: the 3,908-byte GRBG four-phase GainMap belongs to the 108MP Bayer mosaic.
        meta.opcodeList2 = null;
        meta.lscBaselineExposureEv = 0.0;
        meta.defaultUserCrop = ThymeDngWriter.userCropPixels(captureCropAspect);
        meta.lookTableDims = null; meta.lookTableData = null;
        if (captureDngLookMetadata && !ThymeSettings.LOOK_OFF.equals(captureLook)) {
            String lookName = ThymeDngWriter.lookProfileName(captureLook);
            if (lookName != null) {
                meta.profileName = lookName;
                meta.lookTableDims = ThymeDngWriter.builtinLookDims(captureLook);
                meta.lookTableData = ThymeLooks.scaleLookMetadata(ThymeDngWriter.builtinLookData(captureLook), captureLookIntensity);
                meta.lookTableEncoding = 1;
            }
        }
        final boolean ownSession = !sequential;
        ThymeLinearRaw.Session session = null;
        if (sequential) {
            synchronized (rawStackSessionLock) { session = rawStackSession; }
            if (session == null || !session.isOpen() || session.factor != factor || session.frames != frames || session.hdr != hdr)
                throw new java.io.IOException("native stack session unavailable");
            if (rawStackCancelRequested || !rawStackActive) throw new java.io.IOException("stack_cancelled");
        } else {
            session = new ThymeLinearRaw.Session(factor, meta.linearCfaPattern, 1);
        }
        boolean keepStackSession = false;
        boolean added = false;
        try {
            if (sequential && (rawStackCancelRequested || !rawStackActive)) throw new java.io.IOException("stack_cancelled");
            if (sequential && session.framesAdded == 0) {
                rawStackRefAsShotNeutral = Arrays.copyOf(meta.asShotNeutral, 3);
                rawStackRefIso = meta.iso; rawStackRefExposureNs = meta.exposureNs; rawStackRefOrientation = meta.orientation;
            }
            ThymeLinearRaw.AddResult ar = null;
            ThymeLinearRaw.HdrAddResult hr = null;
            if (hdr) hr = session.addHdrRaw16File(rawTmp.getAbsolutePath(), meta.iso, meta.exposureNs,
                    meta.linearBlackR, meta.linearBlackG, meta.linearBlackB);
            else ar = session.addRaw16File(rawTmp.getAbsolutePath());
            added = true;
            rawStackAccumulateNs = session.accumulateNs;
            rawStackLastAccumulateMs = session.accumulateNs / 1_000_000.0;
            rawStackDone = session.framesAdded;
            rawStackLastIso = sequential ? rawStackRefIso : meta.iso;
            rawStackLastExpNs = sequential ? rawStackRefExposureNs : meta.exposureNs;
            rawStackLastGains = String.format(Locale.US, "%.6f,%.6f,%.6f,%.6f", s.gainR, s.gainGe, s.gainGo, s.gainB);
            boolean deleted = rawTmp.delete();
            if (rawTmp.exists() || !deleted) throw new java.io.IOException("raw16 temp delete failed " + rawTmp.getName());
            final double addMs = hdr ? hr.accumulateMs() : ar.accumulateMs();
            final long bytesRead = hdr ? hr.bytesRead : ar.bytesRead;
            ThymeLogger.event("LINEAR_RAW_STEP", String.format(Locale.US,
                    "seq=%d k/N=%d/%d mode=%s factor=%d outW=%d outH=%d cfa=%s accumulateMs=%.3f bytesRead=%d rawTempDeleted=true tempBytes=0 accumulatorBytes=%d iso=%d expNs=%d gains=%s focusTcrLoggedByCamera=true",
                    sequential ? rawStackSeq : 0, session.framesAdded, frames, mode, factor, session.outW, session.outH,
                    ThymeLinearRaw.cfaName(session.cfaPattern), addMs, bytesRead, ThymeLinearRaw.nativeAccumulatorBytes(mode, factor),
                    sequential ? rawStackRefIso : meta.iso, sequential ? rawStackRefExposureNs : meta.exposureNs, rawStackLastGains));
            if (hdr) {
                String frLine = String.format(Locale.US,
                        "FRAME seq=%d k/N=%d/%d measuredIso=%d measuredExpNs=%d eRefOverEi=%.6f weight=%d activePixels=%d saturatedPixels=%d saturatedPct=%.4f rawTempDeleted=true accumulatorBytes=%d",
                        rawStackSeq, session.framesAdded, frames, meta.iso, meta.exposureNs, hr.norm, hr.weight,
                        hr.activePixels, hr.saturatedPixels, hr.saturatedPercent(), ThymeLinearRaw.nativeAccumulatorBytes(mode, factor));
                rawHdrFrameTrace = rawHdrFrameTrace + (rawHdrFrameTrace.length() == 0 ? "" : "; ") + frLine;
                ThymeLogger.event("LINEAR_HDR", frLine);
            }
            if (sequential && (rawStackCancelRequested || !rawStackActive)) throw new java.io.IOException("stack_cancelled");
            final boolean finalFrame = !sequential || session.framesAdded >= frames;
            if (!finalFrame) {
                if (hdr && session.framesAdded == 1) {
                    try {
                        StagedPreviewNv21 stagedRef = awaitStagedPreview(s, DNG_PREVIEW_STAGE_WAIT_MS);
                        if (stagedRef != null) {
                            byte[] pj = encodeStagedPreviewNv21(stagedRef);
                            rawHdrRefPreviewJpeg = pj;
                            ThymeLogger.event("LINEAR_HDR", "REF_PREVIEW bytes=" + pj.length + " source=first_reference_frame width=" + DNG_PREVIEW_W + " height=" + DNG_PREVIEW_H + " quality=" + DNG_PREVIEW_JPEG_QUALITY);
                        } else {
                            ThymeLogger.w(TAG, "LINEAR_HDR REF_PREVIEW unavailable; final DNG will use paired first-frame JPEG fallback");
                        }
                    } catch (Throwable pe) {
                        ThymeLogger.w(TAG, "LINEAR_HDR REF_PREVIEW encode failed " + pe);
                    }
                }
                keepStackSession = true;
                clearStagedPreview("linear_stack_frame_done");
                return false;
            }
            if (sequential) {
                // Use first/reference frame exposure metadata and neutral for the single composite DNG.
                if (rawStackRefAsShotNeutral != null) meta.asShotNeutral = Arrays.copyOf(rawStackRefAsShotNeutral, 3);
                meta.iso = rawStackRefIso; meta.exposureNs = rawStackRefExposureNs; meta.orientation = rawStackRefOrientation;
            }
            if (hdr) {
                ThymeLinearRaw.HdrOutputPlan plan = session.planHdrOutput();
                meta.linearBaselineExposureEv = plan.baselineEv();
                ThymeLogger.event("LINEAR_HDR", String.format(Locale.US,
                        "PLAN seq=%d maxNormalizedAcc=%d maxStoredWhite=%d outputMultiplier=%d referenceWhiteStored=%d baselineExposureEV=%+.2f",
                        rawStackSeq, plan.maxNormalizedAcc, plan.maxStoredWhite, plan.outputMultiplier,
                        plan.referenceWhiteStored(), plan.baselineEv()));
            }
            final boolean wantLinearSof3 = getSharedPreferences(ThymeSettings.PREFS_NAME, 0).getBoolean(ThymeSettings.PREF_DNG_LOSSLESS_ENABLED, false);
            int[] badPixels = new int[0];
            if (hdr) {
                try { badPixels = session.getAllSaturatedPixels(); } catch (Throwable bp) { ThymeLogger.w(TAG, "LINEAR_BADPIX query_failed " + bp); }
            }
            String expList = String.valueOf(meta.exposureNs);
            if (hdr) {
                String[] parts = rawHdrFrameTrace.split("measuredExpNs=");
                StringBuilder el = new StringBuilder();
                for (int i = 1; i < parts.length; i++) { int j = 0; while (j < parts[i].length() && Character.isDigit(parts[i].charAt(j))) j++; if (j > 0) { if (el.length() > 0) el.append(','); el.append(parts[i].substring(0, j)); } }
                if (el.length() > 0) expList = el.toString();
            }
            int hdrMul = hdr && session.hdrPlan != null ? session.hdrPlan.outputMultiplier : 1;
            String recipe = "mode=" + mode + ";frames=" + frames + ";expNs=" + expList + ";iso=" + meta.iso
                    + ";mul=" + hdrMul + ";badPx=" + (badPixels.length / 2) + ";compressed=" + (wantLinearSof3 ? "sof3" : "uncompressed");
            meta.badPixelRowCol = badPixels; meta.badPixelBayerPhase = 0;
            meta.imageDescription = recipe; meta.userComment = "Thyme108 M3E " + recipe;
            LinearPreviewInfo pinfo;
            if (hdr && rawHdrRefPreviewJpeg != null) {
                meta.previewJpeg = Arrays.copyOf(rawHdrRefPreviewJpeg, rawHdrRefPreviewJpeg.length);
                pinfo = new LinearPreviewInfo();
                pinfo.mode = "hdr_reference_yuv"; pinfo.bytes = meta.previewJpeg.length;
                ThymeLogger.event("LINEAR_HDR", "PREVIEW source=first_reference_frame previewMode=hdr_reference_yuv bytes=" + pinfo.bytes + " width=" + DNG_PREVIEW_W + " height=" + DNG_PREVIEW_H);
            } else {
                pinfo = buildLinearPreview(s, meta);
            }
            int k = ThymeLinearRaw.scaleK(meta.linearWhiteLevel);
            File headerTmp = new File(cache, "linear_header_" + s.armRealtimeNs + ".bin");
            File dngTmp = null;
            boolean published = false;
            try {
                long h0 = SystemClock.elapsedRealtime();
                long expectedPayload = ThymeLinearRaw.outputPayloadBytes(factor);
                int headerBytes = 0; long headerMs = 0L; long nativeWallMs = 0L;
                int linearCompression = 1;
                double linearEncodeMs = 0.0; int linearThreads = 0, linearMaxCodeLen = 0;
                ThymeLinearRaw.FinalizeResult fr = null;
                File linearPayloadTmp = null;
                boolean linearSof3Ok = false;
                byte[] linearPreviewBackup = meta.previewJpeg;
                if (wantLinearSof3) {
                    try {
                        linearPayloadTmp = new File(cache, "linear_sof3_" + s.armRealtimeNs + ".bin");
                        ThymeLinearRaw.Sof3Result sr = session.finalizeSof3ToFile(linearPayloadTmp.getAbsolutePath(),
                                meta.linearBlackR, meta.linearBlackG, meta.linearBlackB, meta.linearWhiteLevel);
                        expectedPayload = sr.payloadBytes;
                        int tcols = (ThymeLinearRaw.outputWidth(factor) + 255) / 256, trows = (ThymeLinearRaw.outputHeight(factor) + 255) / 256;
                        if (sr.tileCount != tcols * trows) throw new java.io.IOException("LinearRaw SOF3 tile count mismatch " + sr.tileCount);
                        // Tiled compressed output uses single-IFD header path (no preview in this first SOF3 LinearRaw path).
                        meta.previewJpeg = null; pinfo.mode = "none"; pinfo.bytes = 0;
                        headerBytes = ThymeDngWriter.writeLinearHeaderOnly(headerTmp, meta, factor, sr.tileByteCounts);
                        headerMs = SystemClock.elapsedRealtime() - h0;
                        do { dngTmp = new File(cache, "THYME108_" + System.currentTimeMillis() + ".dng"); } while (dngTmp.exists());
                        try (java.io.FileOutputStream fo = new java.io.FileOutputStream(dngTmp); java.io.FileInputStream fi = new java.io.FileInputStream(headerTmp)) {
                            byte[] bb = new byte[1 << 20]; int nr; while ((nr = fi.read(bb)) > 0) fo.write(bb, 0, nr); fi.close();
                            java.io.FileInputStream pi = new java.io.FileInputStream(linearPayloadTmp); while ((nr = pi.read(bb)) > 0) fo.write(bb, 0, nr); pi.close();
                            fo.flush(); fo.getFD().sync();
                        }
                        fr = new ThymeLinearRaw.FinalizeResult(sr.encodeNs, dngTmp.length(), session.outW, session.outH, k, session.framesAdded, session.accumulateNs);
                        nativeWallMs = SystemClock.elapsedRealtime() - h0;
                        linearCompression = 7; linearEncodeMs = sr.encodeMs(); linearThreads = sr.threads; linearMaxCodeLen = sr.maxCodeLen;
                        linearSof3Ok = true;
                        ThymeLogger.event("LINEAR_SOF3", "mode=" + mode + " factor=" + factor + " tiles=" + sr.tileCount + " payloadBytes=" + sr.payloadBytes
                                + " encodeMs=" + String.format(Locale.US, "%.3f", sr.encodeMs()) + " threads=" + sr.threads + " maxCodeLen=" + sr.maxCodeLen + " compressed=true");
                    } catch (Throwable se) {
                        linearSof3Ok = false; linearCompression = 1; expectedPayload = ThymeLinearRaw.outputPayloadBytes(factor);
                        if (linearPayloadTmp != null) { try { linearPayloadTmp.delete(); } catch (Throwable ig) {} }
                        if (dngTmp != null && dngTmp.exists()) { try { dngTmp.delete(); } catch (Throwable ig) {} }
                        ThymeLogger.w(TAG, "LINEAR_SOF3_FALLBACK reason=" + se + " compression=1");
                        meta.previewJpeg = linearPreviewBackup;
                        meta.imageDescription = meta.imageDescription.replace("compressed=sof3", "compressed=uncompressed");
                        meta.userComment = "Thyme108 M3E " + meta.imageDescription;
                    }
                }
                if (!linearSof3Ok) {
                    headerBytes = ThymeDngWriter.writeLinearHeaderOnly(headerTmp, meta, factor);
                    headerMs = SystemClock.elapsedRealtime() - h0;
                    if (dngTmp == null) do { dngTmp = new File(cache, "THYME108_" + System.currentTimeMillis() + ".dng"); } while (dngTmp.exists());
                    long f0 = SystemClock.elapsedRealtime();
                    fr = session.finalizeToFile(headerTmp.getAbsolutePath(), dngTmp.getAbsolutePath(),
                            meta.linearBlackR, meta.linearBlackG, meta.linearBlackB, meta.linearWhiteLevel);
                    nativeWallMs = SystemClock.elapsedRealtime() - f0;
                    linearEncodeMs = nativeWallMs;
                }
                if (linearPayloadTmp != null) { try { linearPayloadTmp.delete(); } catch (Throwable ig) {} }
                if (fr.fileBytes != headerBytes + expectedPayload || dngTmp.length() != fr.fileBytes)
                    throw new java.io.IOException("LinearRaw output size mismatch got=" + dngTmp.length() + " expected=" + (headerBytes + expectedPayload));
                if (fr.k != k || fr.outW != ThymeLinearRaw.outputWidth(factor) || fr.outH != ThymeLinearRaw.outputHeight(factor))
                    throw new java.io.IOException("LinearRaw native metrics mismatch");
                rawStackLastWriteMs = fr.writeMs();
                rawStackLastTotalComputeMs = fr.totalComputeMs();
                rawStackLastK = fr.k; rawStackLastOutW = fr.outW; rawStackLastOutH = fr.outH; rawStackLastFrames = fr.frames;
                if (hdr) {
                    long pixels = ThymeLinearRaw.outputPixels(factor);
                    double allSatPct = pixels > 0 ? session.hdrAllSatPixels * 100.0 / pixels : 0.0;
                    rawHdrSummary = String.format(Locale.US,
                            "refIso=%d refExpNs=%d allSaturatedPixels=%d weightedPixels=%d allSaturatedPct=%.6f maxWeightSum=%d outputWhite=61376 maxHeadroomEV=2.0 outputMultiplier=%d maxNormalizedAcc=%d baselineExposureEV=%+.2f referenceWhiteStored=%d weightsBytes=%d nativeAccumulatorBytes=%d",
                            rawStackRefIso, rawStackRefExposureNs, session.hdrAllSatPixels, session.hdrWeightedPixels,
                            allSatPct, session.hdrMaxWeightSum, session.hdrPlan == null ? 1 : session.hdrPlan.outputMultiplier,
                            session.hdrPlan == null ? 0 : session.hdrPlan.maxNormalizedAcc,
                            session.hdrPlan == null ? 0.0 : session.hdrPlan.baselineEv(),
                            session.hdrPlan == null ? 0 : session.hdrPlan.referenceWhiteStored(),
                            ThymeLinearRaw.hdrWeightsBytes(factor), ThymeLinearRaw.nativeAccumulatorBytes(mode, factor));
                    ThymeLogger.event("LINEAR_HDR", "FUSION seq=" + rawStackSeq + " mode=" + mode + " frames=" + frames + " " + rawHdrSummary + " " + rawMemorySnapshot());
                }
                Uri uri = publishToGallery(dngTmp, "image/x-adobe-dng");
                if (uri == null) throw new java.io.IOException("MediaStore 发布 Linear DNG 失败");
                published = true;
                if (!skipJpegOnDng && lastPairedJpegUri == null) {
                    long pw = SystemClock.elapsedRealtime();
                    while (lastPairedJpegUri == null && SystemClock.elapsedRealtime() - pw < 1800L) {
                        try { Thread.sleep(20L); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); break; }
                    }
                }
                long totalSaveMs = SystemClock.elapsedRealtime() - saveT0;
                rawStackDngBytes = dngTmp.length(); rawStackTotalSaveMs = totalSaveMs; rawStackLastDngName = dngTmp.getName();
                CaptureRecord rec = new CaptureRecord();
            rec.id = s.armRealtimeNs; rec.createdAt = System.currentTimeMillis();
            rec.outputMode = ThymeSettings.OUTPUT_DNG_ONLY.equals(outputMode) ? ThymeSettings.OUTPUT_DNG_ONLY : ThymeSettings.OUTPUT_DNG_JPEG;
            rec.dngName = dngTmp.getName(); rec.dngUri = uri.toString();
                rec.jpegUri = lastPairedJpegUri == null ? "" : lastPairedJpegUri.toString();
                rec.jpegPath = lastPairedJpegPath == null ? "" : lastPairedJpegPath;
                rec.iso = meta.iso; rec.exposureNs = meta.exposureNs; rec.ev = evCompIndex * aeCompStep;
                rec.wbMode = wbMode; rec.wbKelvin = wbTempK; rec.wbTint = wbTint;
                rec.cropAspect = captureCropAspect; rec.look = captureLook;
                rec.compression = linearCompression; rec.fileBytes = dngTmp.length(); rec.payloadBytes = expectedPayload;
                rec.compressionRatio = linearCompression == 7 ? ThymeLinearRaw.outputPayloadBytes(factor) / (double) Math.max(1L, dngTmp.length()) : 1.0;
                rec.savingPct = linearCompression == 7 ? (1.0 - dngTmp.length() / (double) (headerBytes + ThymeLinearRaw.outputPayloadBytes(factor))) * 100.0 : 0.0;
                rec.totalSaveMs = totalSaveMs;
                rec.focusNx = captureFocusNx; rec.focusNy = captureFocusNy;
                rec.rawComputeMode = mode;
                rec.rawComputeLabel = hdr ? ("LINEAR HDR · 3EXP · " + (factor == 2 ? "27MP" : "12MP"))
                        : "LINEAR " + (factor == 2 ? "27MP" : "12MP")
                        + (stack ? " · STACK " + frames + "F" : factor == 2 ? " · BIN 2×2" : " · BIN 3×3");
                rec.linearFactor = factor; rec.linearOutW = fr.outW; rec.linearOutH = fr.outH; rec.stackFrames = frames; rec.linearK = fr.k;
                rec.hasStats = false;
                addCaptureRecord(rec);
                final CaptureRecord savedRec = rec;
                runOnUiThread(new Runnable() { public void run() { onCaptureSaved(savedRec); } });
                hapticSaveDone();
                String tag = hdr ? ("LINEAR HDR · 3EXP · " + (factor == 2 ? "27MP" : "12MP"))
                        : "LINEAR " + (factor == 2 ? "27MP" : "12MP") + (stack ? " · STACK " + frames + "F" : " · BIN");
                String hdrSaveSuffix = hdr ? (" hdr=true hdrMaxHeadroomEv=2.0 hdrOutputMultiplier=" + (session.hdrPlan == null ? 1 : session.hdrPlan.outputMultiplier)
                        + String.format(Locale.US, " hdrBaselineExposureEv=%.2f", session.hdrPlan == null ? 0.0 : session.hdrPlan.baselineEv())
                        + " hdrMaxNormalizedAcc=" + (session.hdrPlan == null ? 0 : session.hdrPlan.maxNormalizedAcc)
                        + " hdrAllSaturatedPixels=" + session.hdrAllSatPixels
                        + " hdrWeightedPixels=" + session.hdrWeightedPixels + " hdrMaxWeightSum=" + session.hdrMaxWeightSum
                        + " hdrFrameTrace=\"" + rawHdrFrameTrace + "\"") : "";
                ThymeLogger.event("LINEAR_DNG_SAVED", String.format(Locale.US,
                        "uri=%s mode=%s factor=%d frames=%d outW=%d outH=%d k=%d fileBytes=%d headerBytes=%d headerMs=%d payloadBytes=%d accumulateMs=%.3f writeMs=%.3f totalComputeMs=%.3f nativeWallMs=%d totalSaveMs=%d compression=%d sof3=%s cfaTagsWritten=0 opcodeBytes=0 lscPolicy=skip_bayer_gainmap_neutral_linear blackRGB=%d,%d,%d white=%d iso=%d expNs=%d gains=%s previewMode=%s previewBytes=%d pairedJpeg=%s stackRefFirstFrame=true rawTempsRemaining=0 nativeAccumulatorFreed=true%s",
                        uri, mode, factor, frames, fr.outW, fr.outH, fr.k, dngTmp.length(), headerBytes, headerMs, expectedPayload,
                        rawStackLastAccumulateMs, fr.writeMs(), fr.totalComputeMs(), nativeWallMs, totalSaveMs, linearCompression, linearSof3Ok ? "true" : "false",
                        meta.linearBlackR, meta.linearBlackG, meta.linearBlackB, meta.linearWhiteLevel, meta.iso, meta.exposureNs,
                        rawStackLastGains, pinfo.mode, pinfo.bytes, lastPairedJpegUri == null ? "none" : lastPairedJpegUri, hdrSaveSuffix));
                setStatus("已保存 " + (hdr ? "HDR" : stack ? "堆栈" : "Linear DNG") + " · " + (factor == 2 ? "27MP" : "12MP"));
                toast("已保存 Linear DNG · " + tag);
                refreshLatestThumbnail();
                return true;
            } finally {
                try { headerTmp.delete(); } catch (Throwable ignored) {}
                if (dngTmp != null) { try { dngTmp.delete(); } catch (Throwable ignored) {} }
            }
        } finally {
            if (ownSession) {
                session.close();
            } else if (!keepStackSession) {
                rawHdrRefPreviewJpeg = null;
                releaseRawStackSession(rawStackCancelRequested ? "cancel" : "final_or_error");
            }
        }
    }

    /** Background watcher -> su raw16 stream -> standalone DNG -> MediaStore. finally always resets OFF and cleans. */
    private void packageB2Capture(ThymeB2Bridge.Session s) {
        File rawTmp = null, dngTmp = null, headerTmp = null, compressedTmp = null, publishedDng = null;
        boolean saved = false;
        boolean linearAccumOk = false;
        final boolean keepRawOnce = BuildConfig.DEBUG && ThymeSettings.RAW_COMPUTE_OFF.equals(rawComputeMode) && ThymeSof3.consumeKeepRawOnce();
        int compression = 1, opcodeBytes = 0; long headerMs = 0, encodeMs = 0, writeMs = 0, totalSaveMs = 0, pass1Ms = 0, pass2Ms = 0, payloadBytes = 0;
        int headerBytes = 0;
        int encodeThreads = 0, maxCodeLen = 0; double baselineEv = 0.0; String fallback = "none";
        String previewMode = "none";
        double previewDownsampleMs = 0.0, previewEncodeMs = 0.0, previewTotalMs = 0.0;
        int previewBytes = 0;
        try {
            // Remove any stale private raw cache left by an interrupted debug session.
            File[] staleRaw = getCacheDir().listFiles();
            if (staleRaw != null) for (File sf : staleRaw) {
                if (sf.isFile() && sf.getName().startsWith("b2_") && sf.getName().endsWith(".raw16.bin")) {
                    try { sf.delete(); } catch (Throwable ignored) {}
                }
            }
            ThymeB2Bridge.Capture cap = ThymeB2Bridge.waitForCapture(s);
            ThymeLogger.i(TAG, "B2 CAPTURE json=" + cap.jsonPath
                    + " waitMs=" + String.format(Locale.US, "%.1f", cap.waitNanos / 1000000.0) + " polls=" + cap.pollCount);
            setStatus("正在封装 DNG...");
            ThymeDngWriter.Metadata meta = ThymeB2Bridge.metadata(LegacyActivity.this, s);
            meta.defaultUserCrop = ThymeDngWriter.userCropPixels(captureCropAspect);
            if (captureDngLookMetadata && !ThymeSettings.LOOK_OFF.equals(captureLook)) {
                String lookName = ThymeDngWriter.lookProfileName(captureLook);
                if (lookName != null) {
                    int[] ld = ThymeDngWriter.builtinLookDims(captureLook);
                    float[] lv = ThymeLooks.scaleLookMetadata(ThymeDngWriter.builtinLookData(captureLook), captureLookIntensity);
                    meta.profileName = lookName;
                    meta.lookTableDims = ld; meta.lookTableData = lv; meta.lookTableEncoding = 1;
                    ThymeLogger.i(TAG, "LOOK_TAG look=" + captureLook + " profileName=\"" + lookName + "\" target=IFD0 dims=[" + ld[0] + "," + ld[1] + "," + ld[2]
                            + "] encoding=1(sRGB) bytes=" + (lv.length * 4) + " floats=" + lv.length + " intensity=" + captureLookIntensity + " tags=0xC6F8,0xC725,0xC726,0xC7A4 rawPixelsUntouched=true");
                } else {
                    ThymeLogger.i(TAG, "LOOK_TAG look=" + captureLook + " target=none dims=[] encoding=none bytes=0 reason=custom_cube_preview_only rawPixelsUntouched=true");
                }
            } else {
                ThymeLogger.i(TAG, "LOOK_TAG look=" + captureLook + " target=omitted dims=[] encoding=none bytes=0 reason="
                        + (ThymeSettings.LOOK_OFF.equals(captureLook) ? "look_off" : "metadata_disabled") + " rawPixelsUntouched=true");
            }
            File cache = getCacheDir();
            rawTmp = new File(cache, "b2_" + s.armRealtimeNs + ".raw16.bin");
            // v0.9.29: read GATE_RESULT from logcat in a small side thread while copyRaw runs;
            // the proof lookup costs ~200ms of su/logcat startup and is fully hidden behind copy.
            final ThymeB2Bridge.GateProof[] gateProofBox = new ThymeB2Bridge.GateProof[1];
            final double[] proofMsBox = new double[1];
            Thread gateProofThread = new Thread(new Runnable() { public void run() {
                long g0 = System.nanoTime();
                gateProofBox[0] = ThymeB2Bridge.gateProofFromLog(cap.meta.optLong("shot", -1L));
                proofMsBox[0] = (System.nanoTime() - g0) / 1000000.0;
            } }, "b2gateproof");
            gateProofThread.start();
            long copyStartNs = System.nanoTime();
            ThymeB2Bridge.copyRaw(rawTmp, cap);
            double copyMs = (System.nanoTime() - copyStartNs) / 1000000.0;
            if (rawTmp.length() != ThymeDngWriter.RAW_BYTES) throw new java.io.IOException("RAW16 临时文件长度错误 " + rawTmp.length());
            try { gateProofThread.join(3000L); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
            ThymeB2Bridge.GateProof gateProof = gateProofBox[0];
            double proofMs = proofMsBox[0];
            boolean gateClean = gateProof != null && gateProof.cleanReported();
            String integrity = null;
            boolean sampledUsed = false;
            if (gateClean) {
                try {
                    long sampleT0 = System.nanoTime();
                    integrity = ThymeB2Bridge.validateRaw16Sampled(rawTmp);
                    double sampleMs = (System.nanoTime() - sampleT0) / 1000000.0;
                    ThymeLogger.i(TAG, "RAW16_INTEGRITY_OK " + integrity + " proof=gate_log " + gateProof.stats()
                            + " proofMs=" + String.format(Locale.US, "%.2f", proofMs)
                            + " validateMs=" + String.format(Locale.US, "%.2f", sampleMs)
                            + " copyMs=" + String.format(Locale.US, "%.2f", copyMs));
                    sampledUsed = true;
                } catch (Throwable se) {
                    ThymeLogger.w(TAG, "RAW16_SAMPLED_FAIL " + se.getMessage() + " fallback=full");
                }
            } else {
                ThymeLogger.w(TAG, "RAW16_FULL_SCAN reason=" + (gateProof == null ? "gate_proof_missing" : "gate_proof_not_clean " + gateProof.stats())
                        + " proofMs=" + String.format(Locale.US, "%.2f", proofMs) + " fallback=full");
            }
            if (!sampledUsed) {
                long fullT0 = System.nanoTime();
                integrity = ThymeB2Bridge.validateRaw16(rawTmp);
                double fullMs = (System.nanoTime() - fullT0) / 1000000.0;
                ThymeLogger.i(TAG, "RAW16_INTEGRITY_OK mode=full " + integrity
                        + " proofMs=" + String.format(Locale.US, "%.2f", proofMs)
                        + " validateMs=" + String.format(Locale.US, "%.2f", fullMs)
                        + " copyMs=" + String.format(Locale.US, "%.2f", copyMs));
            }
            if (!ThymeSettings.RAW_COMPUTE_OFF.equals(rawComputeMode)) {
                boolean finalSaved = packageLinearOutput(s, rawTmp, cache);
                if (finalSaved) saved = true; else linearAccumOk = true;
                return;
            }
            final long saveT0 = android.os.SystemClock.elapsedRealtime();
            analyzeRawForUi(rawTmp);
            if (skipJpegOnDng) {
                ThymeLogger.i(TAG, "DNG_PREVIEW none reason=skip_jpeg_on_dng layout=single_ifd_fallback");
            } else {
                StagedPreviewNv21 staged = awaitStagedPreview(s, DNG_PREVIEW_STAGE_WAIT_MS);
                if (staged != null) {
                    previewDownsampleMs = staged.downsampleNs / 1_000_000.0;
                    long e0 = System.nanoTime();
                    try {
                        byte[] pj = encodeStagedPreviewNv21(staged);
                        previewEncodeMs = (System.nanoTime() - e0) / 1_000_000.0;
                        previewTotalMs = previewDownsampleMs + previewEncodeMs;
                        meta.previewJpeg = pj;
                        previewMode = "yuv_fast";
                        previewBytes = pj.length;
                        ThymeLogger.i(TAG, String.format(Locale.US,
                                "DNG_PREVIEW previewMode=yuv_fast previewDownsampleMs=%.3f previewEncodeMs=%.3f previewTotalMs=%.3f previewBytes=%d layout=dual_ifd source=yuv420_8x width=%d height=%d quality=%d orientationMode=sameAsRaw",
                                previewDownsampleMs, previewEncodeMs, previewTotalMs, previewBytes, DNG_PREVIEW_W, DNG_PREVIEW_H, DNG_PREVIEW_JPEG_QUALITY));
                    } catch (Throwable pe) {
                        previewEncodeMs = (System.nanoTime() - e0) / 1_000_000.0;
                        meta.previewJpeg = null;
                        ThymeLogger.w(TAG, "DNG_PREVIEW_YUV_FAIL " + pe + " fallback=jpeg_fallback");
                    }
                }
                if (meta.previewJpeg == null) {
                    long pw0 = android.os.SystemClock.elapsedRealtime();
                    File paired = awaitPairedJpegForPreview(2500L);
                    if (paired == null) {
                        previewMode = "none";
                        previewBytes = 0;
                        ThymeLogger.w(TAG, "DNG_PREVIEW none reason=paired_jpeg_unavailable waitMs=" + (android.os.SystemClock.elapsedRealtime() - pw0) + " layout=single_ifd_fallback");
                    } else if (lastPairedJpegBaked) {
                        meta.previewJpeg = null;
                        previewMode = "none";
                        previewBytes = 0;
                        ThymeLogger.i(TAG, "DNG_PREVIEW none reason=baked_paired_jpeg_not_used_for_dng_preview rawPixelsUntouched=true layout=single_ifd_fallback");
                    } else {
                        try {
                            PreviewJpegResult pr = buildDngPreviewJpeg(paired);
                            meta.previewJpeg = pr.jpeg;
                            previewMode = "jpeg_fallback";
                            previewBytes = pr.jpeg.length;
                            previewDownsampleMs = pr.downsampleNs / 1_000_000.0;
                            previewEncodeMs = pr.encodeNs / 1_000_000.0;
                            previewTotalMs = previewDownsampleMs + previewEncodeMs;
                            ThymeLogger.i(TAG, String.format(Locale.US,
                                    "DNG_PREVIEW previewMode=jpeg_fallback previewDownsampleMs=%.3f previewEncodeMs=%.3f previewTotalMs=%.3f previewBytes=%d layout=dual_ifd source=%s waitMs=%d orientationMode=sameAsRaw",
                                    previewDownsampleMs, previewEncodeMs, previewTotalMs, previewBytes, paired.getName(), android.os.SystemClock.elapsedRealtime() - pw0));
                        } catch (Throwable pe) {
                            meta.previewJpeg = null;
                            previewMode = "none";
                            previewBytes = 0;
                            previewDownsampleMs = 0.0;
                            previewEncodeMs = 0.0;
                            ThymeLogger.w(TAG, "DNG_PREVIEW none reason=" + pe + " layout=single_ifd_fallback");
                        }
                    }
                }
            }
            if (!"yuv_fast".equals(previewMode) && !"jpeg_fallback".equals(previewMode)) {
                previewDownsampleMs = 0.0;
                previewEncodeMs = 0.0;
                previewTotalMs = 0.0;
                previewBytes = 0;
                ThymeLogger.i(TAG, "DNG_PREVIEW_METRICS previewMode=none previewDownsampleMs=0.000 previewEncodeMs=0.000 previewTotalMs=0.000 previewBytes=0");
            }
            opcodeBytes = meta.opcodeList2 == null ? 0 : meta.opcodeList2.length; baselineEv = meta.lscBaselineExposureEv;
            {
                int[] uc = meta.defaultUserCrop;
                String normalized = uc == null ? "omitted" : String.format(Locale.US, "[%.6f,%.6f,%.6f,%.6f]", uc[0] / (double) ThymeDngWriter.HEIGHT, uc[1] / (double) ThymeDngWriter.WIDTH, uc[2] / (double) ThymeDngWriter.HEIGHT, uc[3] / (double) ThymeDngWriter.WIDTH);
                String rationals = uc == null ? "omitted" : "[" + uc[0] + "/" + ThymeDngWriter.HEIGHT + "," + uc[1] + "/" + ThymeDngWriter.WIDTH + "," + uc[2] + "/" + ThymeDngWriter.HEIGHT + "," + uc[3] + "/" + ThymeDngWriter.WIDTH + "]";
                String layout = ("yuv_fast".equals(previewMode) || "jpeg_fallback".equals(previewMode)) ? "dual_ifd:SubIFD0" : "single_ifd:IFD0";
                ThymeLogger.i(TAG, "CROP_TAG aspect=" + captureCropAspect + " userCrop=" + normalized + " rationals=" + rationals
                        + " pixelsTopLeftBottomRight=" + (uc == null ? "omitted" : Arrays.toString(uc))
                        + " tag=" + (uc == null ? "absent" : "0xC7B5") + " type=" + (uc == null ? "none" : "RATIONAL") + " count=" + (uc == null ? 0 : 4)
                        + " target=" + layout + " rawFull=true previewFull=true defaultCropOriginSize=unchanged");
            }
            final boolean wantCompress = getSharedPreferences(ThymeSettings.PREFS_NAME, 0).getBoolean(ThymeSettings.PREF_DNG_LOSSLESS_ENABLED, false);
            String cfaRecipe = "mode=off;frames=1;expNs=" + meta.exposureNs + ";iso=" + meta.iso + ";mul=1;badPx=0;compressed=" + (wantCompress ? "sof3" : "uncompressed");
            meta.imageDescription = cfaRecipe; meta.userComment = "Thyme108 M3E " + cfaRecipe;
            if (!wantCompress) {
                File rawOut;
                do { rawOut = new File(cache, "THYME108_" + System.currentTimeMillis() + ".dng"); } while (rawOut.exists());
                dngTmp = rawOut;
                long w0 = android.os.SystemClock.elapsedRealtime();
                ThymeDngWriter.write(rawTmp, dngTmp, meta);
                writeMs = android.os.SystemClock.elapsedRealtime() - w0;
                totalSaveMs = android.os.SystemClock.elapsedRealtime() - saveT0;
                publishedDng = dngTmp; compression = 1;
                ThymeLogger.i(TAG, "DNG_SAVE_PLAN mode=uncompressed reason=pref_off headerMs=0 encodeMs=0 writeMs=" + writeMs + " totalSaveMs=" + totalSaveMs + " bytes=" + dngTmp.length());
            } else {
                headerTmp = new File(cache, "sof3_header_" + s.armRealtimeNs + ".bin");
                long h0 = android.os.SystemClock.elapsedRealtime();
                headerBytes = ThymeDngWriter.writeHeaderOnly(headerTmp, meta);
                headerMs = android.os.SystemClock.elapsedRealtime() - h0;
                ThymeLogger.i(TAG, "SOF3_HEADER_ONLY bytes=" + headerBytes + " headerMs=" + headerMs + " fullRawTemplateWritten=0 rawBytes=" + ThymeDngWriter.RAW_BYTES + " opcodeBytes=" + opcodeBytes);
                long nativeCallT0 = 0L;
                boolean nativeCalled = false;
                try {
                    int threads = Math.min(6, Math.max(1, Runtime.getRuntime().availableProcessors()));
                    encodeThreads = threads;
                    File compressedWork = new File(cache, "sof3_work_" + s.armRealtimeNs + ".dng");
                    compressedTmp = compressedWork;
                    if (BuildConfig.DEBUG && ThymeSof3.consumeFailOnce()) throw new java.io.IOException("debug.thyme.sof3_fail_once");
                    nativeCallT0 = android.os.SystemClock.elapsedRealtime();
                    nativeCalled = true;
                    long[] stats = ThymeSof3.nativeCompress(rawTmp.getAbsolutePath(), headerTmp.getAbsolutePath(), compressedWork.getAbsolutePath(), threads);
                    long nativeWall = android.os.SystemClock.elapsedRealtime() - nativeCallT0;
                    if (stats == null || stats.length < 9 || stats[0] <= 0 || stats[1] <= 0 || stats[5] < 1 || stats[6] < 1 || stats[6] > 16 || stats[7] < 0 || stats[8] < 0)
                        throw new java.io.IOException("native SOF3 failed or invalid metrics");
                    long outBytes = stats[0];
                    if (!compressedWork.isFile() || compressedWork.length() != outBytes) throw new java.io.IOException("native SOF3 result invalid " + outBytes);
                    File namedDng;
                    do { namedDng = new File(cache, "THYME108_" + System.currentTimeMillis() + ".dng"); } while (namedDng.exists());
                    if (!compressedWork.renameTo(namedDng)) throw new java.io.IOException("SOF3 final rename failed");
                    compressedTmp = namedDng;
                    publishedDng = namedDng; compression = 7;
                    payloadBytes = stats[1]; pass1Ms = stats[2]; pass2Ms = stats[3]; encodeMs = stats[4]; writeMs = stats[7];
                    encodeThreads = (int) stats[5]; maxCodeLen = (int) stats[6];
                    totalSaveMs = android.os.SystemClock.elapsedRealtime() - saveT0;
                    ThymeLogger.i(TAG, "SOF3_SUCCESS gain=" + (headerMs + encodeMs + writeMs) + " threads=" + encodeThreads + " pass1Ms=" + pass1Ms + " pass2Ms=" + pass2Ms
                            + " headerMs=" + headerMs + " headerBytes=" + headerBytes + " encodeMs=" + encodeMs + " writeMs=" + writeMs + " nativeTotalMs=" + stats[8] + " nativeWallMs=" + nativeWall
                            + " totalSaveMs=" + totalSaveMs + " payload=" + payloadBytes + " file=" + outBytes + " maxCodeLen=" + maxCodeLen
                            + " bytes=" + outBytes + " name=" + namedDng.getName() + " uncompressedTemplateBytes=0");
                } catch (Throwable e) {
                    encodeMs = nativeCalled ? (android.os.SystemClock.elapsedRealtime() - nativeCallT0) : 0L;
                    fallback = "true"; compression = 1; payloadBytes = 0; pass1Ms = 0; pass2Ms = 0; maxCodeLen = 0;
                    ThymeLogger.w(TAG, "SOF3_FALLBACK reason=" + e + " encodeMs=" + encodeMs + " headerMs=" + headerMs + " headerBytes=" + headerBytes
                            + " threads=" + encodeThreads + " payload=0 maxCodeLen=0");
                    hapticFailure();
                    if (compressedTmp != null) { try { compressedTmp.delete(); } catch (Throwable ignored) {} compressedTmp = null; }
                    File rawOut;
                    do { rawOut = new File(cache, "THYME108_" + System.currentTimeMillis() + ".dng"); } while (rawOut.exists());
                    dngTmp = rawOut;
                    long wf0 = android.os.SystemClock.elapsedRealtime();
                    ThymeDngWriter.write(rawTmp, dngTmp, meta);
                    writeMs = android.os.SystemClock.elapsedRealtime() - wf0;
                    publishedDng = dngTmp;
                    totalSaveMs = android.os.SystemClock.elapsedRealtime() - saveT0;
                    ThymeLogger.w(TAG, "SOF3_FALLBACK_WRITE fallback=true compression=1 rawBytes=" + ThymeDngWriter.RAW_BYTES + " writeMs=" + writeMs
                            + " totalSaveMs=" + totalSaveMs + " file=" + publishedDng.length() + " fallbackOnlyFullTemplateWritten=1");
                }
            }
            Uri uri = publishToGallery(publishedDng, "image/x-adobe-dng");
            if (uri == null) throw new java.io.IOException("MediaStore 发布 DNG 失败");
            saved = true;
            rawStatsSeq++;
            if (!skipJpegOnDng && lastPairedJpegUri == null) {
                long pw = SystemClock.elapsedRealtime();
                while (lastPairedJpegUri == null && SystemClock.elapsedRealtime() - pw < 1800L) {
                    try { Thread.sleep(20L); } catch (InterruptedException ie) { break; }
                }
            }
            CaptureRecord rec = new CaptureRecord();
            rec.id = s.armRealtimeNs; rec.createdAt = System.currentTimeMillis();
            rec.outputMode = ThymeSettings.OUTPUT_DNG_ONLY.equals(outputMode) ? ThymeSettings.OUTPUT_DNG_ONLY : ThymeSettings.OUTPUT_DNG_JPEG;
            rec.dngName = publishedDng.getName(); rec.dngUri = uri.toString();
            rec.jpegUri = lastPairedJpegUri == null ? "" : lastPairedJpegUri.toString();
            rec.jpegPath = lastPairedJpegPath == null ? "" : lastPairedJpegPath;
            rec.iso = meta.iso; rec.exposureNs = meta.exposureNs; rec.ev = evCompIndex * aeCompStep;
            rec.wbMode = wbMode; rec.wbKelvin = wbTempK; rec.wbTint = wbTint;
            rec.cropAspect = captureCropAspect; rec.look = captureLook;
            rec.compression = compression; rec.fileBytes = publishedDng.length(); rec.payloadBytes = payloadBytes;
            rec.compressionRatio = ThymeDngWriter.RAW_BYTES / (double) Math.max(1L, rec.fileBytes);
            rec.savingPct = (1.0 - rec.fileBytes / (double) ThymeDngWriter.RAW_BYTES) * 100.0;
            rec.totalSaveMs = totalSaveMs; rec.focusNx = captureFocusNx; rec.focusNy = captureFocusNy;
            if (focusBracketActive && "capturing".equals(focusBracketPhase)) {
                focusBracketLastDngBytes = publishedDng.length();
                focusBracketLastTotalSaveMs = totalSaveMs;
                focusBracketLastGainR = s.gainR; focusBracketLastGainGe = s.gainGe;
                focusBracketLastGainGo = s.gainGo; focusBracketLastGainB = s.gainB;
            }
            ThymeRawStats.Result rr = lastRawStatsResult;
            if (rr != null) {
                rec.hasStats = true; rec.clippedPct = rr.clippedPct; rec.belowBlackPct = rr.belowBlackPct; rec.mean = rr.mean;
                rec.zeros = rr.zeros; rec.clipped = rr.clipped; rec.belowBlack = rr.belowBlack; rec.totalSamples = rr.total;
                rec.histLuma = Arrays.copyOf(rr.histLuma, rr.histLuma.length);
            }
            addCaptureRecord(rec);
            final CaptureRecord savedRec = rec;
            runOnUiThread(new Runnable() { public void run() { onCaptureSaved(savedRec); } });
            if (compression == 7) hapticSaveDone();
            ThymeLogger.i(TAG, "B2 DNG_SAVED uri=" + uri + " bytes=" + publishedDng.length() + " iso=" + meta.iso + " boost=" + s.boost
                    + " exp_ns=" + meta.exposureNs + " orientation=" + meta.orientation + " opcodeBytes=" + opcodeBytes
                    + " baselineEv=" + String.format(java.util.Locale.US, "%.2f", baselineEv) + " compression=" + compression
                    + " headerMs=" + headerMs + " headerBytes=" + headerBytes + " encodeMs=" + encodeMs + " writeMs=" + writeMs + " totalSaveMs=" + totalSaveMs
                    + " pass1Ms=" + pass1Ms + " pass2Ms=" + pass2Ms + " threads=" + encodeThreads
                    + " payload=" + payloadBytes + " file=" + publishedDng.length() + " maxCodeLen=" + maxCodeLen + " fallback=" + fallback
                    + " previewMode=" + previewMode + " previewDownsampleMs=" + String.format(java.util.Locale.US, "%.3f", previewDownsampleMs)
                    + " previewEncodeMs=" + String.format(java.util.Locale.US, "%.3f", previewEncodeMs)
                    + " previewTotalMs=" + String.format(java.util.Locale.US, "%.3f", previewTotalMs) + " previewBytes=" + previewBytes);
            setStatus("已保存 DNG");
            toast("已保存 DNG（108MP RAW16）");
            refreshLatestThumbnail();
        } catch (Throwable t) {
            ThymeLogger.w(TAG, "B2 PACKAGE_FAIL " + t);
            boolean stackCancelled = rawStackCancelRequested || (t.getMessage() != null && t.getMessage().contains("stack_cancelled"));
            if (!stackCancelled) hapticFailure();
            lastCaptureFailed = true;
            String why = t.getMessage();
            boolean timeout = why != null && why.contains("超时");
            boolean incomplete = why != null && why.contains("完整性校验失败");
            if (!stackCancelled) ThymeLogger.maybeAutoExport(LegacyActivity.this, "B2_PACKAGE_FAIL " + why);
            // One transient message only: never leave the old contradictory persistent status on screen.
            if (stackCancelled) {
                ThymeLogger.event("LINEAR_STACK", "ABORT reason=cancel_or_error detail=" + why + " partialDngPublished=false rawTempDeleted=true nativeAccumulatorFreed=true");
                setStatus("");
            } else {
                setStatus("");
                toast(timeout ? "RAW16 超时，已停止等待并恢复预览" : incomplete ? "RAW16 数据不完整，已拒绝保存，正在恢复预览" : ("DNG 封装失败：" + why + "，正在恢复预览"));
            }
        } finally {
            if (rawTmp != null) {
                if (keepRawOnce && saved && rawTmp.isFile()) {
                    File kept = null;
                    try {
                        File debugDir = new File(getExternalFilesDir(null), "debug_raw_once");
                        if (!debugDir.isDirectory() && !debugDir.mkdirs()) throw new java.io.IOException("mkdir debug_raw_once failed");
                        kept = new File(debugDir, rawTmp.getName());
                        java.io.FileInputStream in = new java.io.FileInputStream(rawTmp);
                        java.io.FileOutputStream out = new java.io.FileOutputStream(kept);
                        try {
                            byte[] copyBuf = new byte[1 << 16]; int nr;
                            while ((nr = in.read(copyBuf)) > 0) out.write(copyBuf, 0, nr);
                            out.flush(); out.getFD().sync();
                        } finally { try { in.close(); } catch (Throwable ignored) {} try { out.close(); } catch (Throwable ignored) {} }
                        if (kept.length() != ThymeDngWriter.RAW_BYTES) throw new java.io.IOException("debug raw copy short " + kept.length());
                        rawTmp.delete();
                        rawTmp = kept;
                    } catch (Throwable ke) {
                        ThymeLogger.w(TAG, "SOF3_KEEPRAW_FAIL " + ke + " fallbackPath=" + (kept == null ? "none" : kept.getAbsolutePath()));
                        if (kept != null) { try { kept.delete(); } catch (Throwable ignored) {} }
                    }
                    if (rawTmp.isFile() && rawTmp.getAbsolutePath().contains("/Android/data/")) {
                        ThymeLogger.i(TAG, "SOF3_KEEPRAW path=" + rawTmp.getAbsolutePath() + " bytes=" + rawTmp.length() + " once=true");
                    }
                } else { try { rawTmp.delete(); } catch (Throwable t) {} }
            }
            if (dngTmp != null) { try { dngTmp.delete(); } catch (Throwable t) {} }
            if (headerTmp != null) { try { headerTmp.delete(); } catch (Throwable t) {} }
            if (compressedTmp != null) { try { compressedTmp.delete(); } catch (Throwable t) {} }
            clearStagedPreview("package_done");
            boolean clean = ThymeB2Bridge.resetOffAndClean(s);
            ThymeLogger.i(TAG, "B2 DONE saved=" + saved + " linearAccumOk=" + linearAccumOk + " off_clean=" + clean);
            b2Active = false;
            b2Session = null;
            if (rawStackCancelRequested || !rawStackActive) releaseRawStackSession("package_finally");
            finishCapture();
            if (!saved && !linearAccumOk) {
                // A queued frozen-proxy worker can still finish its atomic write after our deadline.
                // Keep sweeping only NEW artifacts in the background; arm-time files stay untouched.
                new Thread(new Runnable() { public void run() {
                    ThymeB2Bridge.sweepLateArtifacts(s, ThymeB2Bridge.LATE_SWEEP_GRACE_MS);
                    ThymeLogger.i(TAG, "B2 LATE_SWEEP_DONE");
                } }, "b2sweep").start();
            }
        }
    }

    /** Writes a complete JPEG to a same-directory temp then renames; failures never publish a partial file. */
    private static void encodeNv21Jpeg(byte[] nv21, int width, int height, File out, int quality) throws java.io.IOException {
        File tmp = new File(out.getParentFile(), out.getName() + ".tmp");
        if (tmp.exists()) tmp.delete();
        FileOutputStream fos = new FileOutputStream(tmp);
        boolean ok = false;
        try {
            ok = new YuvImage(nv21, ImageFormat.NV21, width, height, null)
                    .compressToJpeg(new Rect(0, 0, width, height), quality, fos);
            fos.flush();
        } finally {
            try { fos.close(); } catch (Throwable ignored) {}
        }
        if (!ok || tmp.length() < 1000L) {
            try { tmp.delete(); } catch (Throwable ignored) {}
            throw new java.io.IOException("YuvImage.compressToJpeg failed ok=" + ok + " bytes=" + tmp.length());
        }
        if (out.exists() && !out.delete()) {
            try { tmp.delete(); } catch (Throwable ignored) {}
            throw new java.io.IOException("replace jpeg failed");
        }
        if (!tmp.renameTo(out)) {
            try { tmp.delete(); } catch (Throwable ignored) {}
            throw new java.io.IOException("rename jpeg failed");
        }
    }

    private void doCapture() {
        final long captureT0 = SystemClock.elapsedRealtime();
        final boolean preserveStackReference = rawStackActive && rawStackIndex > 0;
        if (!preserveStackReference) {
            lastPairedJpegFile = null;
            lastPairedJpegUri = null;
            lastPairedJpegPath = null;
            lastPairedJpegBaked = false;
            lastPairedJpegMono = false;
            lastPairedJpegGrainBaked = false;
            lastPairedJpegHalationBaked = false;
        }
        ThymeLogger.i(TAG, "STAGE doCapture_enter t=" + captureT0);
        captureTimedOut = false;
        captureNeedReopen = false;
        activeCaptureLatch = null;
        final int stillGen = cameraGeneration;
        camTransition(CAM_RECONFIGURING, "gen=" + stillGen + " action=108MP_still");
        setStatus("切换到 108MP 模式...");
        ImageReader preview = null, full = null, companion = null;
        final CountDownLatch latch = new CountDownLatch(1);
        try {
            preview = ImageReader.newInstance(1920, 1440, ImageFormat.PRIVATE, 3);
            full = ImageReader.newInstance(W, H, ImageFormat.YUV_420_888, 1, 0L);
            companion = ImageReader.newInstance(6016, 4512, ImageFormat.YUV_420_888, 1);
        } catch (Throwable t) {
            setStatus("分配失败: " + t.getMessage());
            finishCapture();
            return;
        }
        final ImageReader fPreview = preview, fFull = full, fCompanion = companion;
        final Runnable stillWatchdog = new Runnable() {
            public void run() {
                if (latch.getCount() > 0 && activeCaptureLatch == latch) {
                    captureTimedOut = true;
                    captureNeedReopen = true;
                    ThymeLogger.w(TAG, "STILL_TIMEOUT after_ms=" + (SystemClock.elapsedRealtime() - captureT0) + " latch=" + latch.getCount());
                    lastCaptureFailed = true;
                    ThymeLogger.maybeAutoExport(LegacyActivity.this, "STILL_TIMEOUT ms=" + (SystemClock.elapsedRealtime() - captureT0));
                    clearStagedPreview("still_timeout");
                    ThymeB2Bridge.Session bs = b2Session;
                    if (bs != null) bs.fail("108MP still capture timeout");
                    latch.countDown();
                }
            }
        };
        activeCaptureLatch = latch;
        worker.postDelayed(stillWatchdog, STILL_CAPTURE_TIMEOUT_MS);
        fPreview.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
            public void onImageAvailable(ImageReader r) {
                try { Image i = r.acquireLatestImage(); if (i != null) i.close(); } catch (Throwable t) {}
            }
        }, worker);
        fCompanion.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
            public void onImageAvailable(ImageReader r) {
                try { Image i = r.acquireLatestImage(); if (i != null) i.close(); } catch (Throwable t) {}
            }
        }, worker);
        fFull.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
            public void onImageAvailable(ImageReader r) {
                Image img = null;
                long t0 = System.currentTimeMillis();
                try {
                    img = r.acquireNextImage();
                    if (rawMode == 0 && skipJpegOnDng && b2Active) {
                        ThymeLogger.i(TAG, "JPEG_SKIPPED reason=skip_jpeg_on_dng");
                        return;
                    }
                    ThymeB2Bridge.Session previewOwner = b2Session;
                    if (rawMode == 0 && b2Active && !skipJpegOnDng && previewOwner != null) {
                        long stageStartNs = System.nanoTime();
                        long observedEpoch;
                        synchronized (previewStageLock) { observedEpoch = previewStageEpoch; }
                        try {
                            byte[] previewNv21 = downsampleYuv420ToNv21(img);
                            long downsampleNs = System.nanoTime() - stageStartNs;
                            stagePreviewNv21(previewOwner, previewNv21, stageStartNs, downsampleNs, observedEpoch);
                        } catch (Throwable yuvErr) {
                            ThymeLogger.w(TAG, "DNG_PREVIEW_YUV_FAIL " + yuvErr + " fallback=jpeg_fallback");
                            clearStagedPreview("yuv_extract_failed");
                        }
                    }
                    if (rawStackCancelRequested || (rawStackActive && rawStackIndex > 0)) {
                        ThymeLogger.i(TAG, "JPEG_SKIPPED reason=" + (rawStackCancelRequested ? "stack_cancelled" : "stack_reference_only")
                                + " frame=" + (rawStackIndex + 1) + "/" + rawStackTargetFrames + " pairedJpegCount=1");
                        return;
                    }
                    setStatus("108MP 处理中...");
                    final String snapLook = captureLook;
                    final int snapIntensity = ThymeSettings.normalizeLookIntensity(captureLookIntensity);
                    final boolean snapBake = captureLookBakeJpeg;
                    final String snapLutId = ThymeSettings.LOOK_CUSTOM.equals(snapLook) ? captureActiveLutId : "";
                    final ThymeCube snapCube = captureCubeData;
                    final boolean snapMono = captureMonoActive && !isJpegOnlyOutput();
                    final String snapMonoFilter = ThymeSettings.normalizeRawMonoFilter(captureMonoFilter);
                    final String bakeMode = ThymeSettings.OUTPUT_JPEG_ONLY.equals(outputMode) ? "jpeg_only" : "dng_jpeg";
                    final int snapGrainStrength = ThymeSettings.grainStrengthCode(captureGrainStrength);
                    final int snapGrainSize = ThymeSettings.grainSizeCode(captureGrainSize);
                    final boolean snapGrainBake = captureGrainBakeJpeg && snapGrainStrength > 0;
                    final long snapGrainSeed = captureGrainSeed;
                    final String snapHalationStrength = ThymeSettings.normalizeHalationStrength(captureHalationStrength);
                    final int snapHalationCode = ThymeSettings.halationStrengthCode(snapHalationStrength);
                    final boolean snapHalationBake = captureHalationBakeJpeg && snapHalationCode > 0 && !snapMono;
                    byte[] nv21 = toNv21(img);
                    File dir = getExternalFilesDir(null);
                    if (dir != null && !dir.exists()) dir.mkdirs();
                    final File jpg = new File(dir, "THYME108_" + System.currentTimeMillis() + ".jpg");
                    boolean jpegBaked = false, grainBaked = false, halationBaked = false;
                    final boolean wantColorBake = snapMono || (snapBake && snapIntensity > 0 && !ThymeSettings.LOOK_OFF.equals(snapLook));
                    final boolean wantGrainBake = snapGrainBake;
                    final boolean wantHalationBake = snapHalationBake;
                    if (wantColorBake || wantGrainBake || wantHalationBake) {
                        final Runtime rt = Runtime.getRuntime();
                        long heapBefore = rt.totalMemory() - rt.freeMemory();
                        long bakeStartNs = System.nanoTime();
                        long nativeNs = -1L;
                        int grainModeUsed = -1;
                        try {
                            if (wantHalationBake) {
                                // v1.4.0: Color/LUT -> warm red halation -> optional grain. No colour bake
                                // requested means an identity base, so halation works independently of LUT.
                                final int hGrainStrength = wantGrainBake ? snapGrainStrength : 0;
                                if (wantColorBake && ThymeSettings.LOOK_CUSTOM.equals(snapLook)) {
                                    if (snapCube == null) throw new java.io.IOException("active cube snapshot unavailable");
                                    nativeNs = ThymeLookBaker.nativeBakeCubeHalation(nv21, W, H, snapCube.values, snapCube.size,
                                            snapCube.domainMin, snapCube.domainMax, snapIntensity / 100f,
                                            snapHalationCode, hGrainStrength, snapGrainSize, snapGrainSeed);
                                    grainModeUsed = wantGrainBake ? 1 : -1;
                                } else {
                                    float[] matrix = ThymeLooks.IDENTITY;
                                    if (wantColorBake) {
                                        float[] builtIn = ThymeLooks.lookColorMatrix(snapLook);
                                        if (builtIn == null) throw new java.io.IOException("unknown built-in look " + snapLook);
                                        matrix = ThymeLooks.interpolateMatrix(builtIn, snapIntensity);
                                    }
                                    nativeNs = ThymeLookBaker.nativeBakeMatrixHalation(nv21, W, H, matrix,
                                            snapHalationCode, hGrainStrength, snapGrainSize, snapGrainSeed);
                                    grainModeUsed = wantGrainBake ? 0 : -1;
                                }
                            } else if (wantColorBake && wantGrainBake) {
                                // Fused mode 0/1: colour grade then luminance grain in one native traversal.
                                if (snapMono) {
                                    nativeNs = ThymeLookBaker.nativeBakeMatrixGrain(nv21, W, H,
                                            ThymeLooks.monoColorMatrix(snapMonoFilter), snapGrainStrength, snapGrainSize, snapGrainSeed);
                                    grainModeUsed = 0;
                                } else if (ThymeSettings.LOOK_CUSTOM.equals(snapLook)) {
                                    if (snapCube == null) throw new java.io.IOException("active cube snapshot unavailable");
                                    nativeNs = ThymeLookBaker.nativeBakeCubeGrain(nv21, W, H, snapCube.values, snapCube.size,
                                            snapCube.domainMin, snapCube.domainMax, snapIntensity / 100f,
                                            snapGrainStrength, snapGrainSize, snapGrainSeed);
                                    grainModeUsed = 1;
                                } else {
                                    float[] matrix = ThymeLooks.lookColorMatrix(snapLook);
                                    if (matrix == null) throw new java.io.IOException("unknown built-in look " + snapLook);
                                    nativeNs = ThymeLookBaker.nativeBakeMatrixGrain(nv21, W, H,
                                            ThymeLooks.interpolateMatrix(matrix, snapIntensity), snapGrainStrength, snapGrainSize, snapGrainSeed);
                                    grainModeUsed = 0;
                                }
                            } else if (wantColorBake) {
                                if (snapMono) {
                                    nativeNs = ThymeLookBaker.nativeBakeMatrix(nv21, W, H, ThymeLooks.monoColorMatrix(snapMonoFilter));
                                } else if (ThymeSettings.LOOK_CUSTOM.equals(snapLook)) {
                                    if (snapCube == null) throw new java.io.IOException("active cube snapshot unavailable");
                                    nativeNs = ThymeLookBaker.nativeBakeCube(nv21, W, H, snapCube.values, snapCube.size,
                                            snapCube.domainMin, snapCube.domainMax, snapIntensity / 100f);
                                } else {
                                    float[] matrix = ThymeLooks.lookColorMatrix(snapLook);
                                    if (matrix == null) throw new java.io.IOException("unknown built-in look " + snapLook);
                                    nativeNs = ThymeLookBaker.nativeBakeMatrix(nv21, W, H, ThymeLooks.interpolateMatrix(matrix, snapIntensity));
                                }
                            } else {
                                // Mode 2: original colour (no look bake) + grain only. U/V bytes untouched.
                                nativeNs = ThymeLookBaker.nativeBakeGrainY(nv21, W, H, snapGrainStrength, snapGrainSize, snapGrainSeed);
                                grainModeUsed = 2;
                            }
                            if (nativeNs < 0) throw new java.io.IOException("native look bake returned failure");
                            if (BuildConfig.DEBUG && "1".equals(hapticProp("debug.thyme.look_bake_fail_once").trim()))
                                throw new java.io.IOException("debug.thyme.look_bake_fail_once");
                            long transformEndNs = System.nanoTime();
                            encodeNv21Jpeg(nv21, W, H, jpg, 95);
                            long elapsedNs = System.nanoTime() - bakeStartNs;
                            long heapAfter = rt.totalMemory() - rt.freeMemory();
                            double heapDeltaMB = (heapAfter - heapBefore) / 1048576.0;
                            jpegBaked = true;
                            grainBaked = wantGrainBake;
                            halationBaked = wantHalationBake;
                            if (snapMono) {
                                ThymeLogger.event("MONO_JPEG_BAKE", String.format(Locale.US,
                                        "mode=%s filter=%s weights=%s width=%d height=%d elapsedMs=%.3f heapDeltaMB=%.3f neutralGray=true chromaExpected=128 dngIndependent=true ok=true nativeMs=%.3f transformMs=%.3f encodeMs=%.3f threads=%d",
                                        bakeMode, snapMonoFilter, Arrays.toString(ThymeSettings.rawMonoWeights(snapMonoFilter)), W, H,
                                        elapsedNs / 1_000_000.0, heapDeltaMB, nativeNs / 1_000_000.0,
                                        (transformEndNs - bakeStartNs) / 1_000_000.0,
                                        (System.nanoTime() - transformEndNs) / 1_000_000.0,
                                        Math.min(8, Math.max(1, Runtime.getRuntime().availableProcessors()))));
                            }
                            if (wantColorBake && !snapMono) {
                                ThymeLogger.event(TAG, String.format(Locale.US,
                                        "LOOK_JPEG_BAKE mode=%s look=%s lutId=%s intensity=%d width=%d height=%d elapsedMs=%.3f heapDeltaMB=%.3f dngUntouched=true ok=true nativeMs=%.3f transformMs=%.3f encodeMs=%.3f threads=%d halationBaked=%s halationStrength=%s",
                                        bakeMode, snapLook, snapLutId.isEmpty() ? "none" : snapLutId, snapIntensity, W, H,
                                        elapsedNs / 1_000_000.0, heapDeltaMB, nativeNs / 1_000_000.0,
                                        (transformEndNs - bakeStartNs) / 1_000_000.0,
                                        (System.nanoTime() - transformEndNs) / 1_000_000.0,
                                        Math.min(8, Math.max(1, Runtime.getRuntime().availableProcessors())),
                                        halationBaked, snapHalationStrength));
                            }
                            if (halationBaked) {
                                long hw = (W + 7L) / 8L, hh = (H + 7L) / 8L;
                                long hBufferBytes = hw * hh * 4L;
                                ThymeLogger.event("HALATION_JPEG_BAKE", String.format(Locale.US,
                                        "strength=%s mode=%s colorBake=%s look=%s lutId=%s intensity=%d grainBake=%s grainStrength=%s grainSize=%s width=%d height=%d lowW=%d lowH=%d nativeBufferBytes=%d elapsedMs=%.3f nativeMs=%.3f transformMs=%.3f encodeMs=%.3f heapDeltaMB=%.3f dngUntouched=true ifd0Untouched=true order=color_halation_grain tintR=1.000 tintG=0.220 tintB=0.030 ok=true threads=%d",
                                        snapHalationStrength, bakeMode, wantColorBake, snapLook, snapLutId.isEmpty() ? "none" : snapLutId,
                                        snapIntensity, wantGrainBake, captureGrainStrength, captureGrainSize, W, H, hw, hh, hBufferBytes,
                                        elapsedNs / 1_000_000.0, nativeNs / 1_000_000.0,
                                        (transformEndNs - bakeStartNs) / 1_000_000.0,
                                        (System.nanoTime() - transformEndNs) / 1_000_000.0, heapDeltaMB,
                                        Math.min(8, Math.max(1, Runtime.getRuntime().availableProcessors()))));
                            }
                            if (wantGrainBake) {
                                boolean uvUntouched = grainModeUsed == 2;
                                String colorPath = wantColorBake ? (wantHalationBake ? "fused_halation" : "fused") : (wantHalationBake ? "identity_halation" : "none");
                                ThymeLogger.event("GRAIN_JPEG_BAKE", String.format(Locale.US,
                                        "mode=%d strength=%s size=%s seed=%d width=%d height=%d elapsedMs=%.3f nativeMs=%.3f transformMs=%.3f encodeMs=%.3f heapDeltaMB=%.3f uvUntouched=%s dngUntouched=true colorPath=%s mono=%s ok=true threads=%d halationBaked=%s halationStrength=%s",
                                        grainModeUsed, captureGrainStrength, captureGrainSize, (snapGrainSeed & 0xFFFFFFFFL), W, H,
                                        elapsedNs / 1_000_000.0, nativeNs / 1_000_000.0,
                                        (transformEndNs - bakeStartNs) / 1_000_000.0,
                                        (System.nanoTime() - transformEndNs) / 1_000_000.0, heapDeltaMB,
                                        uvUntouched, colorPath, snapMono,
                                        Math.min(8, Math.max(1, Runtime.getRuntime().availableProcessors())),
                                        halationBaked, snapHalationStrength));
                            }
                        } catch (Throwable bakeErr) {
                            long failNs = System.nanoTime() - bakeStartNs;
                            String failReason = String.valueOf(bakeErr.getMessage()).replace(' ', '_');
                            if (wantGrainBake) {
                                int logMode = grainModeUsed >= 0 ? grainModeUsed : (wantColorBake ? (snapMono ? 0 : (ThymeSettings.LOOK_CUSTOM.equals(snapLook) ? 1 : 0)) : 2);
                                String failColorPath = wantColorBake ? (wantHalationBake ? "fused_halation" : "fused") : (wantHalationBake ? "identity_halation" : "none");
                                ThymeLogger.event("GRAIN_JPEG_BAKE", String.format(Locale.US,
                                        "mode=%d strength=%s size=%s seed=%d width=%d height=%d elapsedMs=%.3f nativeMs=-1 encodeMs=0.000 heapDeltaMB=0.000 uvUntouched=false dngUntouched=true colorPath=%s mono=%s ok=false fallback=%s reason=%s",
                                        logMode, captureGrainStrength, captureGrainSize, (snapGrainSeed & 0xFFFFFFFFL), W, H,
                                        failNs / 1_000_000.0, failColorPath, snapMono,
                                        wantColorBake ? (snapMono ? "mono_gray_without_grain" : "raw_original") : "raw_original", failReason));
                            }
                            if (wantHalationBake) {
                                ThymeLogger.event("HALATION_JPEG_BAKE", String.format(Locale.US,
                                        "strength=%s mode=%s colorBake=%s look=%s lutId=%s grainBake=%s width=%d height=%d elapsedMs=%.3f nativeMs=-1 encodeMs=0.000 heapDeltaMB=0.000 dngUntouched=true ifd0Untouched=true ok=false fallback=raw_original reason=%s",
                                        snapHalationStrength, bakeMode, wantColorBake, snapLook, snapLutId.isEmpty() ? "none" : snapLutId,
                                        wantGrainBake, W, H, failNs / 1_000_000.0, failReason));
                            }
                            if (wantColorBake) {
                                ThymeLogger.w(TAG, "LOOK_JPEG_BAKE_FAIL mode=" + bakeMode + " look=" + snapLook
                                        + " lutId=" + (snapLutId.isEmpty() ? "none" : snapLutId) + " intensity=" + snapIntensity
                                        + " width=" + W + " height=" + H + " elapsedMs=" + String.format(Locale.US, "%.3f", failNs / 1_000_000.0)
                                        + " dngUntouched=true mono=" + snapMono + " grain=" + wantGrainBake + " reason=" + bakeErr + " fallback=" + (snapMono ? "mono_gray_without_grain" : "raw_original"));
                            }
                            if (snapMono) {
                                if (!wantGrainBake) throw bakeErr instanceof java.io.IOException ? (java.io.IOException) bakeErr : new java.io.IOException("mono JPEG bake failed", bakeErr);
                                // Grain-fused mono failure: keep DNG, retry neutral grayscale without grain.
                                try {
                                    nv21 = null;
                                    byte[] originalNv21 = toNv21(img);
                                    long fbStartNs = System.nanoTime();
                                    long fbNativeNs = ThymeLookBaker.nativeBakeMatrix(originalNv21, W, H, ThymeLooks.monoColorMatrix(snapMonoFilter));
                                    if (fbNativeNs < 0) throw new java.io.IOException("mono grayscale fallback native failure");
                                    encodeNv21Jpeg(originalNv21, W, H, jpg, 95);
                                    long heapAfter = rt.totalMemory() - rt.freeMemory();
                                    jpegBaked = true; grainBaked = false;
                                    ThymeLogger.event("MONO_JPEG_BAKE", String.format(Locale.US,
                                            "mode=%s filter=%s weights=%s width=%d height=%d elapsedMs=%.3f heapDeltaMB=%.3f neutralGray=true chromaExpected=128 dngIndependent=true ok=false fallback=mono_gray_without_grain nativeMs=%.3f encodeMs=%.3f reason=%s",
                                            bakeMode, snapMonoFilter, Arrays.toString(ThymeSettings.rawMonoWeights(snapMonoFilter)), W, H,
                                            (failNs + (System.nanoTime() - fbStartNs)) / 1_000_000.0,
                                            (heapAfter - heapBefore) / 1048576.0, fbNativeNs / 1_000_000.0,
                                            (System.nanoTime() - fbStartNs) / 1_000_000.0, failReason));
                                } catch (Throwable fallbackErr) {
                                    ThymeLogger.w(TAG, "MONO_JPEG_BAKE_FALLBACK_FAIL mode=" + bakeMode + " dngUntouched=true reason=" + fallbackErr);
                                    throw fallbackErr instanceof java.io.IOException ? (java.io.IOException) fallbackErr
                                            : new java.io.IOException("mono JPEG fallback failed", fallbackErr);
                                }
                                // Fall through: the no-grain mono JPEG is complete.
                            } else {
                            // The source Image is still open and the transformed buffer is private to this writer.
                            // Re-read the original planes for the colour-faithful fallback; the graded bytes are discarded.
                            try {
                                nv21 = null;
                                byte[] originalNv21 = toNv21(img);
                                long fbStartNs = System.nanoTime();
                                encodeNv21Jpeg(originalNv21, W, H, jpg, 95);
                                long heapAfter = rt.totalMemory() - rt.freeMemory();
                                jpegBaked = false;
                                grainBaked = false;
                                if (wantColorBake) {
                                    ThymeLogger.event(TAG, String.format(Locale.US,
                                            "LOOK_JPEG_BAKE mode=%s look=%s lutId=%s intensity=%d width=%d height=%d elapsedMs=%.3f heapDeltaMB=%.3f dngUntouched=true ok=false fallback=raw_original encodeMs=%.3f reason=%s",
                                            bakeMode, snapLook, snapLutId.isEmpty() ? "none" : snapLutId, snapIntensity, W, H,
                                            (failNs + (System.nanoTime() - fbStartNs)) / 1_000_000.0,
                                            (heapAfter - heapBefore) / 1048576.0, (System.nanoTime() - fbStartNs) / 1_000_000.0,
                                            String.valueOf(bakeErr.getMessage()).replace(' ', '_')));
                                }
                            } catch (Throwable fallbackErr) {
                                ThymeLogger.w(TAG, "LOOK_JPEG_BAKE_FALLBACK_FAIL mode=" + bakeMode + " look=" + snapLook
                                        + " dngUntouched=true reason=" + fallbackErr);
                                throw fallbackErr instanceof java.io.IOException ? (java.io.IOException) fallbackErr
                                        : new java.io.IOException("raw JPEG fallback failed", fallbackErr);
                            }
                            }
                        }
                    } else {
                        final Runtime rt = Runtime.getRuntime();
                        long heapBefore = rt.totalMemory() - rt.freeMemory();
                        long encodeStartNs = System.nanoTime();
                        encodeNv21Jpeg(nv21, W, H, jpg, 95);
                        long encodeOnlyNs = System.nanoTime() - encodeStartNs;
                        long heapAfter = rt.totalMemory() - rt.freeMemory();
                        ThymeLogger.event("JPEG_ENCODE_ONLY", String.format(Locale.US,
                                "mode=%s width=%d height=%d elapsedMs=%.3f nativeMs=0.000 heapDeltaMB=%.3f dngUntouched=true ifd0Untouched=true lookBake=false grainBake=false halationBake=false ok=true",
                                bakeMode, W, H, encodeOnlyNs / 1_000_000.0, (heapAfter - heapBefore) / 1048576.0));
                    }
                    lastPairedJpegBaked = jpegBaked;
                    lastPairedJpegGrainBaked = grainBaked;
                    lastPairedJpegHalationBaked = halationBaked;
                    lastPairedJpegMono = jpegBaked && snapMono;
                    lastPairedJpegFile = jpg;
                    int jpgOri = ThymeDngWriter.orientationForDeviceRotation(deviceRotation);
                    try {
                        ExifInterface exif = new ExifInterface(jpg.getAbsolutePath());
                        exif.setAttribute(ExifInterface.TAG_ORIENTATION, String.valueOf(jpgOri));
                        exif.saveAttributes();
                        ThymeLogger.i(TAG, "JPEG_EXIF orientation=" + jpgOri + " rotation=" + deviceRotation);
                    } catch (Throwable te) { ThymeLogger.w(TAG, "JPEG_EXIF fail " + te); }
                    lastPairedJpegPath = jpg.getAbsolutePath();
                    lastPairedJpegUri = publishToGallery(jpg, "image/jpeg");
                    if (isJpegOnlyOutput()) {
                        if (lastPairedJpegUri == null) throw new java.io.IOException("MediaStore 发布 JPEG 失败");
                        CaptureRecord jr = new CaptureRecord();
                        try { jr.id = ContentUris.parseId(lastPairedJpegUri); } catch (Throwable ignored) { jr.id = jpg.lastModified(); }
                        jr.createdAt = System.currentTimeMillis();
                        jr.sessionRecord = true; jr.hasStats = false; jr.jpegOnly = true;
                        jr.outputMode = ThymeSettings.OUTPUT_JPEG_ONLY;
                        jr.jpegUri = lastPairedJpegUri.toString();
                        jr.jpegPath = lastPairedJpegPath;
                        jr.jpegOrientation = jpgOri;
                        jr.iso = lastStillIso > 0 ? lastStillIso : lastPreviewActualIso;
                        jr.exposureNs = lastStillExpNs > 0L ? lastStillExpNs : lastPreviewActualExpNs;
                        jr.ev = evCompIndex * aeCompStep;
                        jr.wbMode = wbMode; jr.wbKelvin = wbTempK; jr.wbTint = wbTint;
                        jr.cropAspect = captureCropAspect; jr.look = captureLook;
                        jr.compression = 0; jr.fileBytes = jpg.length(); jr.totalSaveMs = SystemClock.elapsedRealtime() - captureT0;
                        jr.rawComputeMode = ThymeSettings.RAW_COMPUTE_OFF; jr.rawComputeLabel = "";
                        jr.focusNx = captureFocusNx; jr.focusNy = captureFocusNy;
                        addCaptureRecord(jr);
                        final CaptureRecord savedJpegRec = jr;
                        ThymeLogger.i(TAG, "JPEG_ONLY_SAVED uri=" + lastPairedJpegUri + " path=" + jpg.getName() + " bytes=" + jpg.length()
                                + " dimensions=" + W + "x" + H + " orientation=" + jpgOri + " quality=95 iso=" + jr.iso
                                + " exposureNs=" + jr.exposureNs + " totalSaveMs=" + jr.totalSaveMs
                                + " b2Armed=false dngWritten=false rawStats=false rawStatsSeq=" + rawStatsSeq
                                + " sof3=false lsc=false rawCompute=off recordId=" + jr.id);
                        runOnUiThread(new Runnable() { public void run() { onCaptureSaved(savedJpegRec); } });
                        hapticSaveDone();
                    }
                    refreshLatestThumbnail();
                    final long secs = (System.currentTimeMillis() - t0) / 1000;
                    setStatus((isJpegOnlyOutput() ? "已保存仅 JPEG · " : "已保存 · ") + (jpg.length() / 1024 / 1024) + " MB");
                    runOnUiThread(new Runnable() { public void run() { loadThumb(jpg); } });
                } catch (Throwable t) {
                    setStatus("拍摄失败: " + t.getMessage());
                } finally {
                    if (img != null) { try { img.close(); } catch (Throwable t) {} }
                    latch.countDown();
                }
            }
        }, worker);

        try {
            if (previewSession != null) { previewSession.close(); previewSession = null; }
            List<OutputConfiguration> outs = new ArrayList<>();
            outs.add(new OutputConfiguration(fPreview.getSurface()));
            outs.add(new OutputConfiguration(fFull.getSurface()));
            outs.add(new OutputConfiguration(fCompanion.getSurface()));
            Executor ex = new Executor() { public void execute(Runnable r) { worker.post(r); } };
            SessionConfiguration sc = new SessionConfiguration(SESSION_MODE, outs, ex,
                    new CameraCaptureSession.StateCallback() {
                        public void onConfigured(final CameraCaptureSession s) {
                            try {
                                if (stillGen != cameraGeneration || device == null) {
                                    ThymeLogger.w(TAG, "STILL_SESSION_STALE gen=" + stillGen + " current=" + cameraGeneration + " state=" + camStateName(cameraState));
                                    try { s.close(); } catch (Throwable ignored) {}
                                    captureNeedReopen = true;
                                    ThymeB2Bridge.Session staleBs = b2Session;
                                    if (staleBs != null) staleBs.fail("108MP session stale generation");
                                    latch.countDown();
                                    return;
                                }
                                if (latch.getCount() == 0 || device == null) {
                                    ThymeLogger.w(TAG, "STILL_SESSION late/closed after abort");
                                    try { s.close(); } catch (Throwable ignored) {}
                                    return;
                                }
                                captureSession = s;
                                setStatus(fAuto ? "108MP 对焦中..." : "108MP 准备拍摄…");
                                CaptureRequest.Builder pb = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                                pb.addTarget(fPreview.getSurface());
                                pb.set(CaptureRequest.CONTROL_ENABLE_ZSL, false);
                                pb.set(new CaptureRequest.Key<Boolean>("xiaomi.remosaic.enabled", Boolean.class), true);
                                applyParams(pb, true);
                                s.setRepeatingRequest(pb.build(), previewCallback, worker);
                                final Runnable submitStill = new Runnable() {
                                    public void run() {
                                        try {
                                            setStatus("拍摄中...");
                                            CaptureRequest.Builder sb =
                                                    device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
                                            sb.addTarget(fFull.getSurface());
                                            sb.set(CaptureRequest.CONTROL_ENABLE_ZSL, false);
                                            applyParams(sb, false);
                                            sb.set(new CaptureRequest.Key<Boolean>("xiaomi.remosaic.enabled", Boolean.class), true);
                                            ThymeLogger.i(TAG, "STAGE still_capture_submit dt_ms=" + (SystemClock.elapsedRealtime() - captureT0));
                                            if (isSlowPlannedExposure()) hapticSlowStart();
                                            s.capture(sb.build(), new CameraCaptureSession.CaptureCallback() {
                                                @Override
                                                public void onCaptureProgressed(CameraCaptureSession cs, CaptureRequest cr, CaptureResult partial) {
                                                    logFlashResultIfChanged("still_partial", cr, partial, false);
                                                }
                                                @Override
                                                public void onCaptureCompleted(CameraCaptureSession cs, CaptureRequest cr, TotalCaptureResult tr) {
                                                    ThymeLogger.i(TAG, "STAGE still_onCaptureCompleted dt_ms=" + (SystemClock.elapsedRealtime() - captureT0));
                                                    logFlashResultIfChanged("still", cr, tr, true);
                                                    if (isSlowPlannedExposure()) hapticSlowEnd();
                                                    try {
                                                        Integer iso = tr.get(CaptureResult.SENSOR_SENSITIVITY);
                                                        Long expt = tr.get(CaptureResult.SENSOR_EXPOSURE_TIME);
                                                        Long ts = tr.get(CaptureResult.SENSOR_TIMESTAMP);
                                                        Float stillFocus = tr.get(CaptureResult.LENS_FOCUS_DISTANCE);
                                                        if (stillFocus != null && focusBracketActive && "capturing".equals(focusBracketPhase)) {
                                                            focusBracketCaptureTcr = stillFocus;
                                                        }
                                                        RggbChannelVector g = tr.get(CaptureResult.COLOR_CORRECTION_GAINS);
                                                        ColorSpaceTransform ct = tr.get(CaptureResult.COLOR_CORRECTION_TRANSFORM);
                                                        String gs = g == null ? "null" : (g.getRed() + "," + g.getGreenEven() + "," + g.getGreenOdd() + "," + g.getBlue());
                                                        StringBuilder cts = new StringBuilder("null");
                                                        if (ct != null) {
                                                            cts = new StringBuilder();
                                                            for (int ci = 0; ci < 3; ci++) for (int cj = 0; cj < 3; cj++) {
                                                                android.util.Rational rr = ct.getElement(ci, cj);
                                                                cts.append(rr.getNumerator()).append("/").append(rr.getDenominator()).append(" ");
                                                            }
                                                        }
                                                        Integer stillBoost = tr.get(CaptureResult.CONTROL_POST_RAW_SENSITIVITY_BOOST);
                                                        if (iso != null && iso > 0) lastStillIso = iso;
                                                        if (expt != null && expt > 0) lastStillExpNs = expt;
                                                        if (stillBoost != null) lastStillBoost = stillBoost;
                                                        ThymeLogger.i(TAG, "TCR iso=" + iso + " reqIso=" + manualIso + " servoReqIso=" + previewReqIso + " servoReqExpNs=" + previewReqExpNs
                                                                + " servoEngaged=" + exposureControl.isEngaged() + " ceiling_fallback=" + exposureControl.isCeilingFallback()
                                                                + " boost=" + stillBoost + " exp_ns=" + expt + " ts=" + ts + " gains=" + gs + " focusD=" + stillFocus + " ccm=" + cts);
                                                        ThymeB2Bridge.Session b2s = b2Session;
                                                        if (b2s != null && iso != null && expt != null && g != null) {
                                                            b2s.setTcr(iso, stillBoost == null ? -1 : stillBoost, expt, g.getRed(), g.getGreenEven(), g.getGreenOdd(), g.getBlue());
                                                        }
                                                    } catch (Throwable t2) { ThymeLogger.w(TAG, "TCR fail " + t2); }
                                                }
                                                @Override
                                                public void onCaptureFailed(CameraCaptureSession cs, CaptureRequest cr, android.hardware.camera2.CaptureFailure failure) {
                                                    ThymeLogger.w(TAG, "STILL_FAIL reason=" + failure.getReason() + " frame=" + failure.getFrameNumber()
                                                            + " dt_ms=" + (SystemClock.elapsedRealtime() - captureT0));
                                                    lastCaptureFailed = true;
                                                    ThymeLogger.maybeAutoExport(LegacyActivity.this, "onCaptureFailed reason=" + failure.getReason());
                                                    captureNeedReopen = true;
                                                    clearStagedPreview("still_capture_failed");
                                                    ThymeB2Bridge.Session bs = b2Session;
                                                    if (bs != null) bs.fail("108MP capture failed reason=" + failure.getReason());
                                                    latch.countDown();
                                                }
                                            }, worker);
                                        } catch (Throwable t) {
                                            captureNeedReopen = true;
                                            clearStagedPreview("still_request_failed");
                                            setStatus("拍摄失败: " + t.getMessage());
                                            ThymeB2Bridge.Session bs = b2Session;
                                            if (bs != null) bs.fail("still request failed: " + t.getMessage());
                                            latch.countDown();
                                        }
                                    }
                                };
                                // v0.9.29: no unconditional 1500ms sleep. A 10ms worker-side gate
                                // waits only for one preview frame (<=150ms) on the no-AF path, or
                                // for the previewCallback's lastAfState to become stable on fAuto
                                // (with the old 1500ms watchdog ceiling as a last-resort bound).
                                final long stillGateStartMs = SystemClock.elapsedRealtime();
                                final int stillGateStartFrames = previewResultFrames;
                                final boolean stillNeedsAfGate = fAuto;
                                final boolean[] stillGateSubmitted = {false};
                                final Runnable stillGateTick = new Runnable() {
                                    public void run() {
                                        if (stillGateSubmitted[0] || latch.getCount() == 0 || device == null) return;
                                        long waited = SystemClock.elapsedRealtime() - stillGateStartMs;
                                        boolean frameSeen = previewResultFrames != stillGateStartFrames && previewResultLastAt >= stillGateStartMs;
                                        int afState = lastAfState;
                                        boolean afStable = frameSeen && (afState == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED
                                                || afState == CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED
                                                || afState == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED);
                                        boolean ready = stillNeedsAfGate ? (afStable || waited >= 1500L) : (frameSeen || waited >= 150L);
                                        if (ready) {
                                            stillGateSubmitted[0] = true;
                                            String reason = stillNeedsAfGate ? (afStable ? "af_" + afState : "af_timeout")
                                                    : (frameSeen ? "preview_frame" : "preview_timeout");
                                            ThymeLogger.i(TAG, "STILL_GATE submit reason=" + reason + " waitedMs=" + waited
                                                    + " afState=" + afState + " fAuto=" + fAuto + " frameDelta="
                                                    + (previewResultFrames - stillGateStartFrames));
                                            submitStill.run();
                                            return;
                                        }
                                        worker.postDelayed(this, 10L);
                                    }
                                };
                                worker.postDelayed(stillGateTick, 0L);
                            } catch (Throwable t) {
                                setStatus("请求失败: " + t.getMessage());
                                latch.countDown();
                            }
                        }
                        public void onConfigureFailed(CameraCaptureSession s) {
                            captureNeedReopen = true;
                            clearStagedPreview("still_session_configure_failed");
                            ThymeLogger.w(TAG, "STILL_SESSION_CONFIGURE_FAILED gen=" + stillGen + " current=" + cameraGeneration + " state=" + camStateName(cameraState));
                            ThymeB2Bridge.Session bs = b2Session;
                            if (bs != null) bs.fail("108MP session configure failed");
                            setStatus("108MP 配置失败");
                            latch.countDown();
                        }
                    });
            CaptureRequest.Builder spb = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            spb.set(CaptureRequest.CONTROL_ENABLE_ZSL, false);
            spb.set(new CaptureRequest.Key<Boolean>("xiaomi.remosaic.enabled", Boolean.class), true);
            applyParams(spb, true);
            sc.setSessionParameters(spb.build());
            device.createCaptureSession(sc);
        } catch (Throwable t) {
            captureNeedReopen = true;
            clearStagedPreview("still_session_failed");
            ThymeB2Bridge.Session bs = b2Session;
            if (bs != null) bs.fail("108MP session failed: " + t.getMessage());
            setStatus("会话失败: " + t.getMessage());
            latch.countDown();
        }

        boolean completedInTime = false;
        try { completedInTime = latch.await(STILL_CAPTURE_TIMEOUT_MS + 3000L, TimeUnit.MILLISECONDS); } catch (InterruptedException e) {}
        worker.removeCallbacks(stillWatchdog);
        activeCaptureLatch = null;
        if (!completedInTime && !captureNeedReopen) {
            captureTimedOut = true;
            captureNeedReopen = true;
            clearStagedPreview("still_latch_timeout");
            ThymeB2Bridge.Session bs = b2Session;
            if (bs != null) bs.fail("108MP still capture timeout");
        }
        if (captureTimedOut || captureNeedReopen) {
            CameraCaptureSession stalled = captureSession;
            captureSession = null;
            clearStagedPreview("still_abort");
            if (stalled != null) { try { stalled.close(); } catch (Throwable t) {} }
        }
        try { fFull.close(); } catch (Throwable t) {}
        try { fCompanion.close(); } catch (Throwable t) {}
        try { fPreview.close(); } catch (Throwable t) {}
        CameraCaptureSession done = captureSession;
        captureSession = null;
        if (done != null && !recoveringCamera) { try { done.close(); } catch (Throwable t) {} }
        finishCapture();
        if (captureTimedOut || captureNeedReopen) {
        ThymeLogger.w(TAG, "STILL_ABORT reason=" + (captureTimedOut ? "timeout" : "capture_error") + " -> rebuild camera preview");
        lastCaptureFailed = true;
            scheduleRecoverCamera(captureTimedOut ? "still timeout" : "capture failure");
        } else {
            worker.post(new Runnable() {
                public void run() { if (device != null) startPreviewSession(stillGen); }
            });
        }
    }

    private void publishToGallery(File f) {
        publishToGallery(f, "image/jpeg");
    }

    private Uri publishToGallery(File f, String mime) {
        Uri uri = null;
        try {
            ContentResolver cr = getContentResolver();
            ContentValues v = new ContentValues();
            v.put(MediaStore.Images.Media.DISPLAY_NAME, f.getName());
            v.put(MediaStore.Images.Media.MIME_TYPE, mime);
            v.put(MediaStore.Images.Media.RELATIVE_PATH, "DCIM/Camera");
            if (android.os.Build.VERSION.SDK_INT >= 29) v.put(MediaStore.Images.Media.IS_PENDING, 1);
            uri = cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
            if (uri != null) {
                OutputStream os = cr.openOutputStream(uri);
                java.io.FileInputStream fis = new java.io.FileInputStream(f);
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = fis.read(buf)) > 0) os.write(buf, 0, n);
                os.flush();
                fis.close();
                os.close();
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    ContentValues done = new ContentValues();
                    done.put(MediaStore.Images.Media.IS_PENDING, 0);
                    cr.update(uri, done, null, null);
                }
                ThymeLogger.i(TAG, "GALLERY published uri=" + uri);
            }
        } catch (Throwable t) {
            ThymeLogger.w(TAG, "gallery publish failed: " + t);
            if (uri != null) { try { getContentResolver().delete(uri, null, null); } catch (Throwable t2) {} }
            uri = null;
        }
        return uri;
    }

    private void loadThumb(File f) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            int sample = 1;
            while ((o.outWidth / sample) > 200) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            Bitmap bm = BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
            if (bm != null) {
                int exifOri = new ExifInterface(f.getAbsolutePath()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
                ThymeLogger.i(TAG, "THUMB decode source=file exif=" + exifOri + " before=" + bm.getWidth() + "x" + bm.getHeight());
                bm = orientBitmapIfNeeded(bm, exifOri, true, "file");
                thumb.setImageBitmap(bm);
            }
        } catch (Throwable t) {}
    }

    private synchronized void finishCapture() {
        boolean wasBusy = busy;
        if (!captureCallActive && !b2Active) busy = false;
        if (wasBusy && !busy && burstActive && uiHandler != null) {
            uiHandler.post(new Runnable() { public void run() { onBurstShotFinished(); } });
        }
        if (!busy && lifecyclePaused && worker != null) {
            worker.post(new Runnable() { public void run() {
                if (lifecyclePaused && !busy && !b2Active && !captureCallActive) closeCameraForLifecycle("capture_finished_while_paused");
            } });
        }
        restoreBacklightIfCaptureWindowEnded("capture_finished");
    }

    private byte[] toNv21(Image img) {
        int w = img.getWidth(), h = img.getHeight();
        byte[] out = new byte[w * h * 3 / 2];
        Image.Plane p0 = img.getPlanes()[0];
        ByteBuffer b0 = p0.getBuffer();
        int rs0 = p0.getRowStride();
        for (int y = 0; y < h; y++) {
            b0.position(y * rs0);
            b0.get(out, y * w, w);
        }
        Image.Plane p1 = img.getPlanes()[1];
        Image.Plane p2 = img.getPlanes()[2];
        ByteBuffer b1 = p1.getBuffer(), b2 = p2.getBuffer();
        int rs1 = p1.getRowStride(), ps1 = p1.getPixelStride();
        int rs2 = p2.getRowStride(), ps2 = p2.getPixelStride();
        if (!yuvLayoutLogged) {
            yuvLayoutLogged = true;
            ThymeLogger.i(TAG, "YUV layout w=" + w + " h=" + h + " p0[rowStride=" + rs0 + " pxStride=" + p0.getPixelStride() + " limit=" + b0.limit()
                    + "] p1[rowStride=" + rs1 + " pxStride=" + ps1 + " limit=" + b1.limit()
                    + "] p2[rowStride=" + rs2 + " pxStride=" + ps2 + " limit=" + b2.limit() + "]");
        }
        int off = w * h;
        for (int y = 0; y < h / 2; y++) {
            int r1 = y * rs1, r2 = y * rs2;
            int o = off + y * w;
            for (int x = 0; x < w / 2; x++) {
                int i1 = r1 + x * ps1, i2 = r2 + x * ps2;
                if (i1 < b1.limit() && i2 < b2.limit()) {
                    // Vendor 108MP YUV_420_888 full buffer stores Cr(V) in plane[1] and Cb(U) in plane[2]
                    // (opposite of the nominal Camera2 order). NV21 is Y + interleaved V,U, so the
                    // original b2->even / b1->odd mapping swapped U/V and turned blue into tan/orange.
                    out[o + x * 2] = b1.get(i1);     // V (Cr)
                    out[o + x * 2 + 1] = b2.get(i2); // U (Cb)
                }
            }
        }
        return out;
    }

    /** Grid + focus ring overlay */
    class Overlay extends View {
        private final Paint grid = new Paint();
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF previewDst = new RectF();
        volatile Bitmap analysisBitmap;
        Overlay(Context c) {
            super(c);
            grid.setColor(0x33FFFFFF);
            grid.setStrokeWidth(2);
            ring.setColor(0xFFFFD54F);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(4);
        }
        @Override protected void onDraw(Canvas c) {
            int w = getWidth();
            if (w <= 0 || PREVIEW_IMAGE_BOTTOM_PX <= PREVIEW_IMAGE_TOP_PX) return;
            float left = 0f, right = w;
            float top = PREVIEW_IMAGE_TOP_PX, bottom = PREVIEW_IMAGE_BOTTOM_PX;
            float gw = right - left, gh = bottom - top;
            // Clip both overlays to the visible preview image so neither can bleed into the black
            // status strip or bottom parameter/control panel.
            c.save();
            c.clipRect(left, top, right, bottom);
            Bitmap ab = analysisBitmap;
            if (ab != null && (peakingEnabled || zebraEnabled || falseColorEnabled)) {
                previewDst.set(left, top, right, bottom);
                c.drawBitmap(ab, null, previewDst, null);
            }
            if (gridType == ThymeSettings.GRID_THIRDS || gridType == ThymeSettings.GRID_NINE_CROSS) {
                for (int i = 1; i <= 2; i++) {
                    c.drawLine(left + gw * i / 3f, top, left + gw * i / 3f, bottom, grid);
                    c.drawLine(left, top + gh * i / 3f, right, top + gh * i / 3f, grid);
                }
                if (gridType == ThymeSettings.GRID_NINE_CROSS) {
                    c.drawLine(left + gw * .5f, top, left + gw * .5f, bottom, grid);
                    c.drawLine(left, top + gh * .5f, right, top + gh * .5f, grid);
                }
            } else if (gridType == ThymeSettings.GRID_GOLDEN) {
                // Golden-ratio composition lines at 1-1/phi (~0.382) and 1/phi (~0.618).
                float a = 0.381966f, b = 0.618034f;
                c.drawLine(left + gw * a, top, left + gw * a, bottom, grid);
                c.drawLine(left + gw * b, top, left + gw * b, bottom, grid);
                c.drawLine(left, top + gh * a, right, top + gh * a, grid);
                c.drawLine(left, top + gh * b, right, top + gh * b, grid);
            } else if (gridType == ThymeSettings.GRID_DIAGONAL) {
                c.drawLine(left, top, right, bottom, grid);
                c.drawLine(right, top, left, bottom, grid);
            } else if (gridType == ThymeSettings.GRID_CENTER_CROSS) {
                c.drawLine(left + gw * .5f, top, left + gw * .5f, bottom, grid);
                c.drawLine(left, top + gh * .5f, right, top + gh * .5f, grid);
            }
            if (focusX >= left && focusX < right && focusY >= top && focusY < bottom) {
                float r = dp(60);
                c.drawCircle(focusX, focusY, r, ring);
            }
            c.restore();
        }
    }

    @Override
    public void onBackPressed() {
        if (drawerPanel != null && drawerPanel.getVisibility() == View.VISIBLE) { closeDrawer(); return; }
        if (burstActive) { stopBurst("返回键中止"); return; }
        if (countdownRunning) { cancelCountdown("返回键取消"); return; }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        restoreBacklight("onDestroy");
        restoreLowTempChargeLimit("onDestroy");
        ThymeLogger.event("LIFE", "onDestroy");
        if (focusBracketActive || focusBracketArmed) stopFocusBracket("onDestroy");
        if (rawStackActive) stopRawStack("onDestroy");
        abortGrayProbe("interrupted");
        clearStagedPreview("onDestroy");
        b2SafetyReset("onDestroy");
        lifecyclePaused = true;
        cameraGeneration++;
        cameraState = CAM_CLOSED;
        super.onDestroy();
        try { if (previewSession != null) previewSession.close(); } catch (Throwable t) {}
        try { if (captureSession != null) captureSession.close(); } catch (Throwable t) {}
        try { if (device != null) device.close(); } catch (Throwable t) {}
        if (workerThread != null) workerThread.quitSafely();
        samplerTickerActive = false;
        if (samplerHandler != null) samplerHandler.removeCallbacks(samplerTick);
        if (samplerThread != null) samplerThread.quitSafely();
    }

    @Override public void onTrimMemory(int level) {
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) restoreLowTempChargeLimit("onTrimMemory");
        super.onTrimMemory(level);
    }
}
