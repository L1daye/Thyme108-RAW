package app.camprobe;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.Log;
import android.util.Size;
import android.util.Range;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Lightweight, failure-isolated diagnostics. Disk writes are single-thread background only; PRV is memory-only. */
final class ThymeLogger {
    interface Callback { void onDone(String message, boolean ok); }
    private static final String TAG = "ThymeLogger";
    private static final int MAX_LOG_BYTES = 2 * 1024 * 1024;
    private static final int PRV_KEEP = 30;
    private static final long AUTO_COOLDOWN_MS = 30_000L;
    private static final Object FILE_LOCK = new Object();
    private static final Object PRV_LOCK = new Object();
    private static final Object AUTO_LOCK = new Object();
    private static final ThreadLocal<SimpleDateFormat> FMT = new ThreadLocal<SimpleDateFormat>() {
        @Override protected SimpleDateFormat initialValue() { return new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US); }
    };
    private static ExecutorService executor;
    private static Context appContext;
    private static File logDir, activeLog, olderLog;
    private static boolean crashHandlerInstalled = false;
    private static long lastAutoExportAt = -AUTO_COOLDOWN_MS - 1L;
    private static final ArrayDeque<String> PRV = new ArrayDeque<String>();

    private ThymeLogger() {}

    private static String stamp(long millis) { return FMT.get().format(new Date(millis)); }

    private static String line(String tag, String msg) {
        return stamp(System.currentTimeMillis()) + " " + Process.myPid() + " " + Thread.currentThread().getId() + " " + tag + ": " + msg;
    }

    static synchronized void init(Context ctx) {
        if (executor != null) return;
        appContext = ctx.getApplicationContext();
        logDir = new File(appContext.getFilesDir(), "logs");
        try { if (!logDir.exists()) logDir.mkdirs(); } catch (Throwable ignored) {}
        activeLog = new File(logDir, "events.1.log");
        olderLog = new File(logDir, "events.0.log");
        executor = Executors.newSingleThreadExecutor(new java.util.concurrent.ThreadFactory() {
            @Override public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "thyme-logger");
                t.setDaemon(true);
                return t;
            }
        });
        if (!crashHandlerInstalled) {
            crashHandlerInstalled = true;
            final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
            Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
                @Override public void uncaughtException(Thread t, Throwable e) {
                    try {
                        StringWriter sw = new StringWriter();
                        e.printStackTrace(new PrintWriter(sw));
                        appendSync(line("CRASH", "uncaught thread=" + t.getName() + "\n" + sw.toString()));
                        flushAndSync();
                    } catch (Throwable ignored) {}
                    if (previous != null) previous.uncaughtException(t, e);
                }
            });
        }
    }

    private static void submit(Runnable r) {
        try { ExecutorService ex = executor; if (ex != null && !ex.isShutdown()) ex.execute(r); } catch (Throwable ignored) {}
    }

    private static void appendSync(String text) {
        synchronized (FILE_LOCK) {
            try {
                if (logDir == null) return;
                if (!logDir.exists()) logDir.mkdirs();
                if (activeLog == null) activeLog = new File(logDir, "events.1.log");
                if (olderLog == null) olderLog = new File(logDir, "events.0.log");
                byte[] data = (text + "\n").getBytes("UTF-8");
                if (activeLog.length() + data.length > MAX_LOG_BYTES) {
                    if (olderLog.exists()) olderLog.delete();
                    if (!activeLog.renameTo(olderLog)) {
                        // If rename fails still bound growth rather than risk unbounded logs.
                        if (activeLog.length() + data.length > MAX_LOG_BYTES) activeLog.delete();
                    }
                }
                FileOutputStream out = new FileOutputStream(activeLog, true);
                try { out.write(data); } finally { out.close(); }
            } catch (Throwable ignored) {}
        }
    }

    private static void flushAndSync() { synchronized (FILE_LOCK) { try { FileOutputStream o = new FileOutputStream(activeLog, true); o.getFD().sync(); o.close(); } catch (Throwable ignored) {} } }

    /** Log to logcat and queue one low-frequency rolling-file event; never blocks the caller. */
    public static void i(String tag, String msg) {
        Log.i(tag, msg);
        final String record = line(tag, msg);
        submit(new Runnable() { public void run() { appendSync(record); } });
    }

    public static void w(String tag, String msg) {
        Log.w(tag, msg);
        final String record = line(tag, msg);
        submit(new Runnable() { public void run() { appendSync(record); } });
    }

    public static void event(String tag, String msg) { i(tag, msg); }

    /** High-frequency preview samples stay strictly in memory. */
    public static void prv(String msg) {
        final String record = line("PRV", msg);
        synchronized (PRV_LOCK) {
            while (PRV.size() >= PRV_KEEP) PRV.removeFirst();
            PRV.addLast(record);
        }
    }

    private static String dumpPrv() {
        synchronized (PRV_LOCK) {
            if (PRV.isEmpty()) return "(no preview frames recorded)";
            StringBuilder sb = new StringBuilder();
            for (String s : PRV) sb.append(s).append('\n');
            return sb.toString();
        }
    }

    /** Auto export is best-effort and rate-limited so a burst of failures cannot hammer storage. */
    public static void maybeAutoExport(Context ctx, String reason) {
        init(ctx);
        long now = SystemClock.elapsedRealtime();
        synchronized (AUTO_LOCK) {
            if (now - lastAutoExportAt >= 0 && now - lastAutoExportAt < AUTO_COOLDOWN_MS) return;
            lastAutoExportAt = now;
        }
        event("LOG", "auto_export reason=" + reason);
        exportAsync(ctx, "auto:" + reason, null);
    }

    public static void exportAsync(final Context ctx, final String reason, final Callback cb) {
        init(ctx);
        final Context app = ctx.getApplicationContext();
        submit(new Runnable() { public void run() {
            String result = null;
            try { result = exportNow(app, reason); } catch (Throwable t) { result = null; }
            final boolean ok = result != null;
            final String message = ok ? result : "导出失败，请检查存储空间/MediaStore";
            if (cb != null) new Handler(Looper.getMainLooper()).post(new Runnable() { public void run() { cb.onDone(message, ok); } });
        }});
    }

    private static String cameraRanges(Context ctx) {
        StringBuilder sb = new StringBuilder();
        try {
            CameraManager cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
            CameraCharacteristics cc = cm.getCameraCharacteristics("0");
            Range<Integer> sr = cc.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
            Integer maxAnalog = cc.get(CameraCharacteristics.SENSOR_MAX_ANALOG_SENSITIVITY);
            Range<Integer> br = cc.get(CameraCharacteristics.CONTROL_POST_RAW_SENSITIVITY_BOOST_RANGE);
            Range<Long> er = cc.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
            Float md = cc.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
            Integer fc = cc.get(CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION);
            android.graphics.Rect ar = cc.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
            Integer so = cc.get(CameraCharacteristics.SENSOR_ORIENTATION);
            sb.append("sensitivityRange=").append(sr).append('\n');
            sb.append("maxAnalogSensitivity=").append(maxAnalog).append('\n');
            sb.append("postRawSensitivityBoostRange=").append(br).append('\n');
            sb.append("exposureTimeRangeNs=").append(er).append('\n');
            sb.append("minFocusDistanceD=").append(md).append(" focusCalibration=").append(fc).append('\n');
            sb.append("activeArray=").append(ar).append(" orientation=").append(so).append('\n');
        } catch (Throwable t) { sb.append("CameraCharacteristics unavailable: ").append(t).append('\n'); }
        return sb.toString();
    }

    private static String readEventsTail(int maxLines) {
        ArrayDeque<String> tail = new ArrayDeque<String>();
        for (File f : new File[] { olderLog, activeLog }) {
            if (f == null || !f.isFile()) continue;
            BufferedReader r = null;
            try {
                r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
                String s;
                while ((s = r.readLine()) != null) {
                    if (tail.size() >= maxLines) tail.removeFirst();
                    tail.addLast(s);
                }
            } catch (Throwable ignored) {
            } finally { if (r != null) try { r.close(); } catch (Throwable ignored) {} }
        }
        if (tail.isEmpty()) return "(no rolling events yet)";
        StringBuilder sb = new StringBuilder();
        for (String s : tail) sb.append(s).append('\n');
        return sb.toString();
    }

    private static String exportNow(Context ctx, String reason) throws Exception {
        StringBuilder out = new StringBuilder(32768);
        out.append("=== Thyme108 diagnostics ===\n");
        out.append("exportTime=").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(new Date())).append('\n');
        out.append("reason=").append(reason).append(" pid=").append(Process.myPid()).append('\n');
        try {
            android.content.pm.PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            long size = new File(ctx.getPackageCodePath()).length();
            out.append("apk package=").append(ctx.getPackageName()).append(" versionName=").append(pi.versionName)
                    .append(" versionCode=").append(Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode)
                    .append(" sizeBytes=").append(size).append('\n');
        } catch (Throwable t) { out.append("apk info unavailable=").append(t).append('\n'); }
        out.append("device=").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(" android=").append(Build.VERSION.RELEASE).append('\n');

        out.append("\n=== SharedPreferences (all) ===\n");
        try {
            SharedPreferences prefs = ctx.getSharedPreferences(ThymeSettings.PREFS_NAME, Context.MODE_PRIVATE);
            TreeMap<String, ?> sorted = new TreeMap<String, Object>(prefs.getAll());
            for (Map.Entry<String, ?> e : sorted.entrySet()) out.append(e.getKey()).append('=').append(String.valueOf(e.getValue())).append('\n');
        } catch (Throwable t) { out.append("prefs unavailable=").append(t).append('\n'); }

        out.append("\n=== CameraCharacteristics camera0 ===\n").append(cameraRanges(ctx));

        out.append("\n=== su read-only device state + logcat tail (max 800 lines) ===\n");
        try {
            String cmd = "echo '-- provider --'; pidof android.hardware.camera.provider@2.4-service_64 || true;"
                    + " echo '-- enforce --'; getenforce;"
                    + " echo '-- thyme_b2_mode --'; cat " + ThymeB2Bridge.MODE + " 2>&1 || true; echo;"
                    + " echo '-- vendor ls -lZ --'; ls -lZ " + ThymeB2Bridge.DIR + " 2>&1 | grep -E 'thyme_b2|camera\\.provider|total' || true;"
                    + " echo '-- logcat tail --'; logcat -d -v threadtime | grep -E 'THYME108|ThymeB2Proxy|AndroidRuntime|DEBUG|avc: denied|camera\\.provider' | tail -n 800";
            ThymeB2Bridge.SuResult r = ThymeB2Bridge.runSu(cmd, 12000);
            if (r.timedOut) out.append("[su unavailable: timeout; App-side logs and PRV below only]\n");
            else {
                if (r.code != 0) out.append("[su exit code=").append(r.code).append("; partial output retained]\n");
                out.append(r.output).append('\n');
            }
        } catch (Throwable t) { out.append("[su unavailable: ").append(t).append("; App-side logs and PRV below only]\n"); }

        out.append("\n=== App rolling events (last 500 lines) ===\n").append(readEventsTail(500));
        out.append("\n=== In-memory PRV ring (last ").append(PRV_KEEP).append(" only) ===\n").append(dumpPrv());

        byte[] bytes = out.toString().getBytes("UTF-8");
        String name = "thyme_diag_" + new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(new Date()) + ".txt";
        ContentResolver cr = ctx.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.Downloads.DISPLAY_NAME, name);
        v.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
        v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Thyme108_logs");
        v.put(MediaStore.Downloads.IS_PENDING, 1);
        Uri uri = null;
        try {
            uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (uri == null) throw new IllegalStateException("MediaStore insert returned null");
            OutputStream os = cr.openOutputStream(uri);
            try { os.write(bytes); os.flush(); } finally { os.close(); }
            ContentValues done = new ContentValues();
            done.put(MediaStore.Downloads.IS_PENDING, 0);
            cr.update(uri, done, null, null);
            return name;
        } catch (Throwable t) {
            if (uri != null) try { cr.delete(uri, null, null); } catch (Throwable ignored) {}
            return null;
        }
    }

    public static void clearAsync(final Context ctx, final Callback cb) {
        init(ctx);
        final Context app = ctx.getApplicationContext();
        submit(new Runnable() { public void run() {
            boolean ok = true;
            synchronized (FILE_LOCK) {
                try { if (activeLog != null && activeLog.exists()) ok &= activeLog.delete(); } catch (Throwable t) { ok = false; }
                try { if (olderLog != null && olderLog.exists()) ok &= olderLog.delete(); } catch (Throwable t) { ok = false; }
            }
            synchronized (PRV_LOCK) { PRV.clear(); }
            try {
                ContentResolver cr = app.getContentResolver();
                Cursor c = cr.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, new String[]{MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME, MediaStore.Downloads.RELATIVE_PATH},
                        MediaStore.Downloads.DISPLAY_NAME + " LIKE ?", new String[]{"thyme_diag_%"}, null);
                List<Long> ids = new ArrayList<Long>();
                if (c != null) {
                    while (c.moveToNext()) {
                        String rel = c.getString(2);
                        if (rel != null && rel.startsWith(Environment.DIRECTORY_DOWNLOADS + "/Thyme108_logs")) ids.add(c.getLong(0));
                    }
                    c.close();
                }
                for (Long id : ids) {
                    try { if (cr.delete(ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id), null, null) <= 0) ok = false; } catch (Throwable t) { ok = false; }
                }
            } catch (Throwable t) { ok = false; }
            final boolean resultOk = ok;
            if (cb != null) new Handler(Looper.getMainLooper()).post(new Runnable() { public void run() { cb.onDone(resultOk ? "日志已清空" : "部分日志未能清理", resultOk); } });
        }});
    }
}
