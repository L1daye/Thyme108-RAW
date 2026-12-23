package app.camprobe;

import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.compose.ui.platform.ComposeView;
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
import java.util.Map;

import app.thyme108.compose.CameraShellHostKt;
import app.thyme108.compose.bridge.NativeCameraBridge;

/**
 * Phase 2 Compose camera host.
 *
 * Extends the unmodified Camera2 engine (LegacyActivity, package app.camprobe) and replaces the
 * old browser page with a full-screen transparent ComposeView.  No legacy web types exist in
 * this class or anywhere in the repository.
 */
public class ComposeCameraActivity extends LegacyActivity implements LifecycleOwner, SavedStateRegistryOwner {
    private static final String TAG = "THYME108_COMPOSE";

    private final Map<String, Field> fields = new HashMap<>();
    private final LifecycleRegistry lifecycleRegistry = new LifecycleRegistry(this);
    private final SavedStateRegistryController savedStateRegistryController = SavedStateRegistryController.create(this);
    private NativeCameraBridge cameraBridge;
    private ThymeMcpBridgeServer mcpBridgeServer;
    private View previewView;
    private AnalysisOverlayView analysisView;
    private View quickReviewRoot;
    private String cachedVersionName = "";
    private String splashSpeedTier = "medium";
    private static boolean composeSplashShown = false;
    private View composeSplashView;
    private ThymeSplashWordmarkView composeSplashWordmark;

    // Fields that belonged to the deleted Web UI host, kept as inert defaults for the snapshot contract.
    private volatile boolean tripodWaitingStable = false;
    private volatile long tripodWaitElapsedMs = 0L;
    private static final long TRIPOD_TIMEOUT_MS = 6000L;
    private static final long TRIPOD_STABLE_MS = 400L;
    private volatile boolean gyroAvailable = false, gyroWarn = false;
    private volatile boolean gyroRegistered = false;
    private volatile double gyroRate = 0.0, gyroRaw = 0.0, gyroThreshold = 0.0, gyroShutterMs = 0.0;
    private volatile long gyroCallbackCount = 0L;
    private volatile int safPresetSeq = 0;
    private volatile String safPresetResult = "";
    private volatile String safPresetState = "idle";
    private volatile int safCubeSeq = 0;
    private volatile String safCubeResult = "";
    private volatile String safCubeState = "idle";
    private volatile boolean levelRegistered = false;
    private volatile boolean levelReady = false;
    private volatile float levelGx = 0f, levelGy = 0f, levelGz = 0f;
    private android.hardware.SensorManager levelSensorManager;
    private android.hardware.Sensor levelRotationSensor;
    private android.hardware.Sensor levelFallbackSensor;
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
                float a = levelReady ? 0.18f : 1f;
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
            if (!levelRegistered) { levelReady = false; levelRegistered = levelSensorManager.registerListener(levelListener, use, android.hardware.SensorManager.SENSOR_DELAY_UI); }
        } catch (Throwable t) { Log.w(TAG, "level start " + t); }
    }
    private void stopLevelSensor() {
        try { if (levelSensorManager != null && levelRegistered) levelSensorManager.unregisterListener(levelListener); } catch (Throwable ignored) {}
        levelRegistered = false; levelReady = false;
    }

    @Override public Lifecycle getLifecycle() { return lifecycleRegistry; }
    @Override public SavedStateRegistry getSavedStateRegistry() { return savedStateRegistryController.getSavedStateRegistry(); }

    @Override protected void onCreate(Bundle b) {
        savedStateRegistryController.performRestore(b);
        super.onCreate(b);
        try { cachedVersionName = String.valueOf(getPackageManager().getPackageInfo(getPackageName(), 0).versionName); } catch (Throwable ignored) { cachedVersionName = ""; }
        try { splashSpeedTier = getSharedPreferences("thyme108_prefs", MODE_PRIVATE).getString("splash_speed_tier", "medium"); } catch (Throwable ignored) { splashSpeedTier = "medium"; }
        if (!"fast".equals(splashSpeedTier) && !"slow".equals(splashSpeedTier)) splashSpeedTier = "medium";
        lifecycleRegistry.setCurrentState(Lifecycle.State.CREATED);
        cameraBridge = new NativeCameraBridge(this);
        attachComposeShell();
        maybeShowComposeSplash(b == null);
        maybeStartMcpBridge();
    }

    /**
     * 开屏独立板块（Phase 4 轻量挂载）：只实例化既有 ThymeSplashWordmarkView 并按原有
     * configureSpeedTier/startWriting 原参数播放；完全不经过 Compose 的 MotionScheme。
     * 不复制 v0.9.36 的 icon 淡入 / 飞行 / ring 反色全流程（留 Phase 5 精调）。
     */
    private void maybeShowComposeSplash(boolean cold) {
        if (!cold || composeSplashShown) return;
        composeSplashShown = true;
        try {
            ViewGroup content = (ViewGroup) findViewById(android.R.id.content);
            FrameLayout layer = new FrameLayout(this);
            layer.setBackgroundColor(Color.BLACK);
            layer.setClickable(true); layer.setFocusable(true);
            ThymeSplashWordmarkView wm = new ThymeSplashWordmarkView(this);
            wm.configureSpeedTier(splashSpeedTier);
            wm.setClickable(false); wm.setFocusable(false);
            layer.addView(wm, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.CENTER));
            content.addView(layer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            composeSplashView = layer; composeSplashWordmark = wm;
            Log.i(TAG, "COMPOSE_SPLASH show tier=" + splashSpeedTier + " totalMs=" + wm.getActiveWriteTotalMs());
            wm.post(new Runnable() { public void run() {
                wm.startWriting(wm.getActiveWriteTotalMs(), new ThymeSplashWordmarkView.WritingListener() {
                    public void onWritingStart(long realtimeMs, long plannedDurationMs) { Log.i(TAG, "COMPOSE_SPLASH start tier=" + splashSpeedTier + " plannedMs=" + plannedDurationMs); }
                    public void onWritingProgress(long realtimeMs, float progress) { }
                    public void onWritingComplete(long realtimeMs, long writeMs) {
                        Log.i(TAG, "COMPOSE_SPLASH complete writeMs=" + writeMs);
                        View v = composeSplashView;
                        if (v != null) v.animate().alpha(0f).setDuration(180L).withEndAction(new Runnable() { public void run() { try { ViewGroup c = (ViewGroup) findViewById(android.R.id.content); c.removeView(v); } catch (Throwable ignored) {} } }).start();
                        composeSplashView = null; composeSplashWordmark = null;
                    }
                });
            }});
        } catch (Throwable t) { Log.w(TAG, "COMPOSE_SPLASH fail " + t); }
    }

    @Override protected void onResume() {
        super.onResume();
        if (lifecycleRegistry.getCurrentState() != Lifecycle.State.RESUMED) lifecycleRegistry.setCurrentState(Lifecycle.State.RESUMED);
        startLevelSensorIfEnabled();
        getWindow().getDecorView().postDelayed(new Runnable() { public void run() { writeBridgeProof(); } }, 800L);
    }

    private int bridgeProofCount = 0;
    private void writeBridgeProof() {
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
        if (bridgeProofCount < 1000000) { bridgeProofCount++; getWindow().getDecorView().postDelayed(new Runnable() { public void run() { writeBridgeProof(); } }, 1000L); }
    }

    // Phase 2 debug-build verification channel: a command file in the app's own external files dir.
    private String lastDebugCommand = "";
    private void pollDebugCommand() {
        try {
            java.io.File ext = getExternalFilesDir(null); if (ext == null) return;
            java.io.File cf = new java.io.File(ext, "phase2_command.txt"); if (!cf.isFile()) return;
            String cmd = new String(java.nio.file.Files.readAllBytes(cf.toPath()), "UTF-8").trim();
            if (cmd.equals(lastDebugCommand) || cmd.isEmpty()) return;
            lastDebugCommand = cmd;
            String[] p = cmd.split(":", 3);
            String res = "unknown";
            if ("setParam".equals(p[0]) && p.length >= 3) { setParam(p[1], Integer.parseInt(p[2])); res = "setParam " + p[1] + "=" + p[2]; }
            else if ("resetParam".equals(p[0]) && p.length >= 2) { resetParam(p[1]); res = "resetParam " + p[1]; }
            else if ("master".equals(p[0])) { master(); res = "master"; }
            else if ("flash".equals(p[0])) { flash(); res = "flash"; }
            else if ("meter".equals(p[0])) { meter(); res = "meter"; }
            else if ("shutter".equals(p[0])) { shutter(); res = "shutter"; }
            else if ("thumbnail".equals(p[0])) { thumbnail(); res = "thumbnail"; }
            else if ("setting".equals(p[0]) && p.length >= 3) { setting(p[1], p[2]); res = "setting " + p[1] + "=" + p[2]; }
            else if ("rawCompute".equals(p[0]) && p.length >= 3) { rawComputeConfig(p[1], Integer.parseInt(p[2])); res = "rawCompute " + p[1] + "/" + p[2]; }
            Log.i(TAG, "DEBUG_CMD " + res);
            java.io.File lf = new java.io.File(ext, "phase2_command_log.txt");
            java.io.FileOutputStream lo = new java.io.FileOutputStream(lf, true); lo.write((res + "\n").getBytes("UTF-8")); lo.close();
        } catch (Throwable t) { Log.w(TAG, "DEBUG_CMD_FAIL " + t); }
    }

    @Override protected void onPause() {
        stopLevelSensor();
        super.onPause();
        if (lifecycleRegistry.getCurrentState() == Lifecycle.State.RESUMED) lifecycleRegistry.setCurrentState(Lifecycle.State.STARTED);
    }

    @Override protected void onDestroy() {
        if (mcpBridgeServer != null) { try { mcpBridgeServer.shutdown(); } catch (Throwable ignored) {} mcpBridgeServer = null; }
        super.onDestroy();
        lifecycleRegistry.setCurrentState(Lifecycle.State.DESTROYED);
    }

    /** Real SAF document plumbing for the preset/cube actions (Activity result path). */
    @Override protected void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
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
                byte[] b = readSafBytes(uri, 4 * 1024 * 1024);
                String nm = uri.getLastPathSegment(); if (nm == null || nm.isEmpty()) nm = "custom.cube"; else { int k = nm.lastIndexOf('/'); if (k >= 0) nm = nm.substring(k + 1); }
                String res = importCubeFromBytes(b, nm);
                safCubeSeq++; safCubeResult = res; safCubeState = "ok";
                Log.i(TAG, "SAF_CUBE_IMPORT " + res);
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
        ViewTreeLifecycleOwner.set(content, this);
        ViewTreeSavedStateRegistryOwner.set(content, this);
        ViewGroup legacyRoot = (ViewGroup) content.getChildAt(0);
        ViewTreeLifecycleOwner.set(legacyRoot, this);
        ViewTreeSavedStateRegistryOwner.set(legacyRoot, this);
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
        CameraShellHostKt.setCameraShell(composeView, this);
        legacyRoot.addView(composeView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** Minimal analysis overlay: draws the shared analyzer bitmap when peaking/zebra is active. */
    private final class AnalysisOverlayView extends View {
        private final Paint paint = new Paint();
        private Field bitmapField;
        AnalysisOverlayView(android.content.Context c) {
            super(c); setClickable(false); setFocusable(false);
            try { bitmapField = Class.forName("app.camprobe.LegacyActivity$Overlay").getDeclaredField("analysisBitmap"); bitmapField.setAccessible(true); } catch (Throwable t) { bitmapField = null; }
        }
        @Override protected void onDraw(Canvas c) {
            try {
                Object ov = getVal("overlay");
                Bitmap bm = bitmapField == null || ov == null ? null : (Bitmap) bitmapField.get(ov);
                if (bm != null && !bm.isRecycled() && (getBool("peakingEnabled") || getBool("zebraEnabled") || getBool("falseColorEnabled"))) {
                    float s = getWidth() / 1080f;
                    c.drawBitmap(bm, null, new android.graphics.RectF(0f, 120f * s, getWidth(), 1560f * s), paint);
                }
            } catch (Throwable ignored) {}
            postInvalidateDelayed(55L);
        }
    }

    // ---------- reflection helpers (only read/write LegacyActivity private fields) ----------
    private Field field(String name) throws Exception {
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
                    for (int i = 0; i < args.length; i++) types[i] = args[i] instanceof String ? String.class : args[i].getClass();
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
    public String rawStatsJson() { try { return String.valueOf(getVal("lastRawStatsJson")); } catch (Throwable t) { return "{}"; } }
    public void histNext() { post(new Runnable() { public void run() { try { int m = (getInt("histMode") + 1) % 3; field("histMode").setInt(ComposeCameraActivity.this, m); p0().edit().putInt("hist_mode", m).apply(); Log.i(TAG, "HIST_MODE " + m); } catch (Throwable t) { Log.w(TAG, "histNext " + t); } } }); }
    public void monitorDraw(String kind, double ms) { if ("waveform".equals(kind)) recordWaveformDraw(ms); }
    public void loupe(String active) { post(new Runnable() { public void run() { try { field("mfLoupeRequested").setBoolean(ComposeCameraActivity.this, "1".equals(active) && getBool("mfLoupeEnabled")); } catch (Throwable t) {} } }); }
    public void aeb(int stepEv, boolean armed) { post(new Runnable() { public void run() { try { configureAeb(stepEv, armed); } catch (Throwable t) { Log.w(TAG, "aeb " + t); } } }); }
    public void aebConfig(int count, int stepTenths, boolean armed) { post(new Runnable() { public void run() { try { configureAebAdvanced(count, stepTenths, armed); } catch (Throwable t) {} } }); }
    public void aebCancel() { post(new Runnable() { public void run() { try { cancelAebFromUi(); } catch (Throwable t) {} } }); }
    public void focusBracketConfig(int shots, double step, String direction, boolean armed) { post(new Runnable() { public void run() { try { configureFocusBracket(shots, step, direction == null ? "" : direction, armed); } catch (Throwable t) {} } }); }
    public void focusBracketCancel() { post(new Runnable() { public void run() { try { cancelFocusBracketFromUi(); } catch (Throwable t) {} } }); }
    public void rawComputeConfig(String mode, int frames) { post(new Runnable() { public void run() { try { configureRawCompute(mode == null ? "off" : mode, frames); } catch (Throwable t) {} } }); }
    public void rawComputeCancel() { post(new Runnable() { public void run() { try { cancelRawStackFromUi(); } catch (Throwable t) {} } }); }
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
    private static final int REQ_SAF_PRESET_EXPORT = 6101, REQ_SAF_PRESET_IMPORT = 6102, REQ_SAF_CUBE_IMPORT = 6103;

    public void exportPresetsSaf() { post(new Runnable() { public void run() { try { android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT); i.addCategory(android.content.Intent.CATEGORY_OPENABLE); i.setType("application/json"); i.putExtra(android.content.Intent.EXTRA_TITLE, "thyme108_presets.json"); startActivityForResult(i, REQ_SAF_PRESET_EXPORT); } catch (Throwable t) { Log.w(TAG, "exportPresetsSaf " + t); } } }); }
    public void importPresetsSaf() { post(new Runnable() { public void run() { try { android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT); i.addCategory(android.content.Intent.CATEGORY_OPENABLE); i.setType("application/json"); startActivityForResult(i, REQ_SAF_PRESET_IMPORT); } catch (Throwable t) { Log.w(TAG, "importPresetsSaf " + t); } } }); }
    public void shutter() { post(new Runnable() { public void run() { call("onShutterClick"); } }); }
    public void tripodCancel() { }
    public void hapticDial(int major) { post(new Runnable() { public void run() { call("nativeDialHaptic", major == 0 ? 0 : 1); } }); }
    public void thumbnail() { post(new Runnable() { public void run() { call("openLatestThumbnail"); } }); }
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
    public void openQuickReview() { thumbnail(); }
    public String lookProbe() { return lookProbeJson().toString(); }
    public String captureRecords() { JSONArray a = new JSONArray(); synchronized (captureRecordsLock) { for (CaptureRecord r : captureRecords) a.put(r.toJson()); } return a.toString(); }
    public String quickReviewInfo() { JSONObject o = new JSONObject(); try { o.put("open", false); o.put("zoom100", false); } catch (Throwable ignored) {} return o.toString(); }
    public void importLookCubeSaf() { post(new Runnable() { public void run() { try { android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT); i.addCategory(android.content.Intent.CATEGORY_OPENABLE); i.setType("*/*"); startActivityForResult(i, REQ_SAF_CUBE_IMPORT); } catch (Throwable t) { Log.w(TAG, "importLookCubeSaf " + t); } } }); }
    public void master() { post(new Runnable() { public void run() { call("onMasterToggle"); } }); }
    public void flash() { post(new Runnable() { public void run() { call("onFlashClick"); } }); }
    public void meter() { post(new Runnable() { public void run() { call("onMeterClick"); } }); }
    public void focus(float designX, float designPageY) { post(new Runnable() { public void run() { nativeTapFocus(designX, designPageY); } }); }
    public void raw() { post(new Runnable() { public void run() { call("cycleRawMode"); } }); }
    public void setParam(String kind, int value) { post(new Runnable() { public void run() { try { nativeSetParam(kind, value); } catch (Throwable t) { Log.e(TAG, "setParam " + kind, t); } } }); }
    public void resetParam(String kind) { post(new Runnable() { public void run() { try { nativeResetParam(kind); } catch (Throwable t) { Log.e(TAG, "resetParam " + kind, t); } } }); }
    public void setting(String key, String value) { post(new Runnable() { public void run() { try { applySetting(key, value); } catch (Throwable t) { Log.e(TAG, "setting " + key, t); } } }); }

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
        else if ("skipJpeg".equals(key)) { boolean want = "1".equals(value); if (getBool("skipJpegOnDng") != want) call("toggleStoreMode"); }
        else if ("grid".equals(key)) { int v = "off".equals(value) ? 0 : "thirds".equals(value) ? 1 : 2; field("gridType").setInt(this, v); p.edit().putInt("grid_type", v).apply(); }
        else if ("meter".equals(key)) { int v = "average".equals(value) ? 0 : "center".equals(value) ? 1 : 2; field("meteringMode").setInt(this, v); p.edit().putInt("metering_mode", v).apply(); call("updateToolButtons"); call("applyPreviewEvNow"); }
        else if ("histMode".equals(key)) { int m = Math.max(0, Math.min(2, Integer.parseInt(value))); field("histMode").setInt(this, m); p.edit().putInt("hist_mode", m).apply(); }
        else if ("levelEnabled".equals(key)) { p.edit().putBoolean("level_enabled", "1".equals(value)).apply(); if ("1".equals(value)) startLevelSensorIfEnabled(); else stopLevelSensor(); }
        else if ("levelStyle".equals(key)) p.edit().putString(ThymeSettings.PREF_LEVEL_STYLE, ThymeSettings.normalizeLevelStyle(value)).apply();
        else if ("levelTopdownEnabled".equals(key)) p.edit().putBoolean(ThymeSettings.PREF_LEVEL_TOPDOWN_ENABLED, "1".equals(value)).apply();
        else if ("lscEnabled".equals(key)) p.edit().putBoolean("lsc_enabled", "1".equals(value)).apply();
        else if ("dngLosslessEnabled".equals(key)) p.edit().putBoolean("dng_lossless_enabled", "1".equals(value)).apply();
        else if ("peaking".equals(key) || "focusPeakingMode".equals(key)) { String mode = "peaking".equals(key) ? ("1".equals(value) ? "always" : "off") : value; field("focusPeakingMode").set(this, mode); p.edit().putString("focus_peaking", mode).apply(); refreshAssistState("setting_" + key); }
        else if ("peakingColor".equals(key)) { field("peakingColor").set(this, value); p.edit().putString("peaking_color", value).apply(); }
        else if ("peakingSensitivity".equals(key)) { field("peakingSensitivity").set(this, value); p.edit().putString("peaking_sensitivity", value).apply(); }
        else if ("zebra".equals(key)) { boolean on = "1".equals(value); field("zebraEnabled").setBoolean(this, on); p.edit().putBoolean("zebra_enabled", on).apply(); refreshAssistState("setting_zebra"); }
        else if ("zebraThreshold".equals(key)) { int v = Integer.parseInt(value); field("zebraThreshold").setInt(this, v); p.edit().putInt("zebra_threshold", v).apply(); }
        else if ("falseColorEnabled".equals(key)) configureFalseColor("1".equals(value), "setting");
        else if ("waveformMode".equals(key)) configureWaveformMode(value, "setting");
        else if ("cropAspect".equals(key)) configureCropAspect(value, "setting");
        else if ("previewLook".equals(key)) configurePreviewLook(value, "setting");
        else if ("dngLookMetadataEnabled".equals(key)) configureDngLookMetadata("1".equals(value), "setting");
        else if ("autoQuickReview".equals(key)) configureAutoQuickReview("1".equals(value), "setting");
        else if ("handshakeWarningEnabled".equals(key)) { field("handshakeWarningEnabled").setBoolean(this, "1".equals(value)); p.edit().putBoolean(ThymeSettings.PREF_HANDSHAKE_WARNING, "1".equals(value)).apply(); }
        else if ("backlightOffCapture".equals(key)) p.edit().putBoolean(ThymeSettings.PREF_BACKLIGHT_OFF_CAPTURE, "1".equals(value)).apply();
        else if ("lowTempChargeLimit".equals(key)) { p.edit().putBoolean(ThymeSettings.PREF_LOW_TEMP_CHARGE_LIMIT, "1".equals(value)).apply(); if ("1".equals(value)) engageLowTempChargeLimit("setting_on"); else restoreLowTempChargeLimit("setting_off"); }
        else if ("loupeEnabled".equals(key)) { p.edit().putBoolean("mf_loupe_enabled", "1".equals(value)).apply(); field("mfLoupeEnabled").setBoolean(this, "1".equals(value)); }
        else if ("volumeShutter".equals(key)) p.edit().putBoolean("volume_shutter_enabled", "1".equals(value)).apply();
        else if ("exifArtistEnabled".equals(key)) p.edit().putBoolean("exif_artist_enabled", "1".equals(value)).apply();
        else if ("exifArtistText".equals(key)) p.edit().putString("exif_artist_text", value == null ? "" : value).apply();
        else if ("exifCopyrightEnabled".equals(key)) p.edit().putBoolean("exif_copyright_enabled", "1".equals(value)).apply();
        else if ("exifCopyrightText".equals(key)) p.edit().putString("exif_copyright_text", value == null ? "" : value).apply();
        else if ("exifGpsEnabled".equals(key)) p.edit().putBoolean("exif_gps_enabled", "1".equals(value)).apply();
        else if ("hapticGear".equals(key)) method("setHapticGear", int.class).invoke(this, Integer.parseInt(value));
        else if ("hapticTest".equals(key)) method("hapticTest", int.class).invoke(this, Integer.parseInt(value));
        else if ("splashSpeedTier".equals(key)) { String t = "fast".equals(value) || "slow".equals(value) ? value : "medium"; splashSpeedTier = t; p.edit().putString("splash_speed_tier", t).apply(); }
        else if ("minShutter".equals(key)) { String t = ThymeSettings.normalizeMinShutter(value); field("minShutter").set(this, t); p.edit().putString(ThymeSettings.PREF_MIN_SHUTTER, t).apply(); }
        else if ("ettrEnabled".equals(key)) { field("ettrEnabled").setBoolean(this, "1".equals(value)); p.edit().putBoolean(ThymeSettings.PREF_ETTR_ENABLED, "1".equals(value)).apply(); }
        else if ("tripodStabilityTrigger".equals(key)) p.edit().putBoolean(ThymeSettings.PREF_TRIPOD_STABILITY_TRIGGER, "1".equals(value)).apply();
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
            o.put("volumeShutter", p0().getBoolean("volume_shutter_enabled", true));
            o.put("lscEnabled", p0().getBoolean("lsc_enabled", false));
            o.put("dngLosslessEnabled", p0().getBoolean("dng_lossless_enabled", false));
            o.put("skipJpeg", getBool("skipJpegOnDng"));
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
            try { o.put("hapticGear", getInt("hapticGear")); } catch (Throwable ignored) { o.put("hapticGear", 1); }
            try { o.put("rawStatsSeq", getInt("rawStatsSeq")); } catch (Throwable ignored) { o.put("rawStatsSeq", 0); }
            o.put("exifArtistEnabled", p.getBoolean("exif_artist_enabled", false));
            o.put("exifArtistText", p.getString("exif_artist_text", ""));
            o.put("exifCopyrightEnabled", p.getBoolean("exif_copyright_enabled", false));
            o.put("exifCopyrightText", p.getString("exif_copyright_text", ""));
            o.put("exifGpsEnabled", p.getBoolean("exif_gps_enabled", false));
            o.put("previewLook", String.valueOf(getVal("previewLook")));
            o.put("dngLookMetadataEnabled", getBool("dngLookMetadataEnabled"));
            o.put("autoQuickReview", getBool("autoQuickReview"));
            o.put("lookRenderMode", String.valueOf(getVal("lookRenderMode")));
            o.put("lookSurfaceFps", ((Number) getVal("lookSurfaceFps")).doubleValue());
            o.put("lookCubeName", String.valueOf(getVal("cubeName")));
            o.put("lookCubeSize", getInt("cubeSize"));
            o.put("lookError", String.valueOf(getVal("lookLastError")));
            o.put("quickReviewOpen", quickReviewRoot != null && quickReviewRoot.getVisibility() == View.VISIBLE);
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

