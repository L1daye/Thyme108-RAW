package app.camprobe;

import android.content.Context;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.params.ColorSpaceTransform;
import android.os.Build;
import android.util.Log;
import android.util.Rational;
import android.util.SizeF;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Reads real camera0 static calibration/optics and Build identity for DNG/EXIF metadata. */
final class ThymeDngMetadata {
    private static final String TAG = "THYME108";
    private ThymeDngMetadata() {}
    static void fill(Context ctx, ThymeDngWriter.Metadata m) {
        m.make = Build.MANUFACTURER;
        m.model = Build.MODEL;
        m.dateTime = new SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(new Date());
        m.profileName = "Thyme108 M3E v0.9.2 DNG";
        try {
            CameraManager cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
            CameraCharacteristics cc = cm.getCameraCharacteristics("0");
            m.forwardMatrix1 = matrix(cc.get(CameraCharacteristics.SENSOR_FORWARD_MATRIX1));
            m.forwardMatrix2 = matrix(cc.get(CameraCharacteristics.SENSOR_FORWARD_MATRIX2));
            Integer cfa = cc.get(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT);
            // Vendor note: camera0's Java characteristic reports enum 1 (RGGB) on this unit, while the
            // actual 0x9004/B2 RAW16 stream is GRBG.  The real B2 frame's 2x2 site means are
            // [[349.291,234.148],[200.179,349.985]] on the wall ROI: diagonal greens at (0,0)/(1,1),
            // R at (0,1), B at (1,0).  This also matches the frozen CFA writer's GRBG phase.
            // Therefore the LinearRaw kernel is bound to the empirically validated RAW16 phase, not enum-1.
            m.linearCfaPattern = ThymeLinearRaw.CFA_GRBG;
            Integer wl = cc.get(CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL);
            if (wl != null && wl > 0 && wl <= 65535) m.linearWhiteLevel = wl;
            android.hardware.camera2.params.BlackLevelPattern blp =
                    cc.get(CameraCharacteristics.SENSOR_BLACK_LEVEL_PATTERN);
            if (blp != null) {
                int[] sum = new int[3], cnt = new int[3];
                int[] pattern = new int[4];
                for (int py = 0; py < 2; py++) for (int px = 0; px < 2; px++) {
                    int v = blp.getOffsetForIndex(px, py);
                    pattern[py * 2 + px] = v;
                    int c = rawColor(m.linearCfaPattern, px, py);
                    sum[c] += v; cnt[c]++;
                }
                if (cnt[0] > 0 && cnt[1] > 0 && cnt[2] > 0) {
                    m.linearBlackR = (sum[0] + cnt[0] / 2) / cnt[0];
                    m.linearBlackG = (sum[1] + cnt[1] / 2) / cnt[1];
                    m.linearBlackB = (sum[2] + cnt[2] / 2) / cnt[2];
                }
                Log.i(TAG, "DNG_RAW_MODEL rawCfa=" + ThymeLinearRaw.cfaName(m.linearCfaPattern)
                        + " source=b2_raw16_empirical_matches_legacy_cfa cameraApiCfaEnum=" + cfa
                        + " cameraApiCfaName=" + (cfa != null && cfa >= 1 && cfa <= 4 ? ThymeLinearRaw.cfaName(cfa - 1) : "unknown")
                        + " blackPattern=" + java.util.Arrays.toString(pattern)
                        + " blackRGB=" + m.linearBlackR + "," + m.linearBlackG + "," + m.linearBlackB
                        + " whiteLevel=" + m.linearWhiteLevel);
            }
            float[] ap = cc.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES);
            if (ap != null && ap.length > 0 && Float.isFinite(ap[0]) && ap[0] > 0f) m.fNumber = ap[0];
            float[] fl = cc.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
            if (fl != null && fl.length > 0 && Float.isFinite(fl[0]) && fl[0] > 0f) m.focalLength = fl[0];
            SizeF phys = cc.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
            if (phys != null) {
                double diag = Math.hypot(phys.getWidth(), phys.getHeight());
                if (diag > 0 && m.focalLength > 0) m.focalLength35mm = m.focalLength * 43.266615305567875 / diag;
            }
            Log.i(TAG, "DNG_META make=" + m.make + " model=" + m.model + " f=" + m.focalLength + " fnum=" + m.fNumber + " eq35=" + m.focalLength35mm + " fm1=" + (m.forwardMatrix1 != null) + " fm2=" + (m.forwardMatrix2 != null));
        } catch (Throwable t) {
            Log.w(TAG, "DNG_META camera0 unavailable: " + t);
        }
    }
    private static double[] matrix(ColorSpaceTransform t) {
        if (t == null) return null;
        Rational[] r = new Rational[9]; t.copyElements(r, 0);
        if (r.length != 9) { Log.w(TAG, "DNG_META unexpected matrix length " + r.length); return null; }
        double[] v = new double[9];
        for (int i = 0; i < 9; i++) {
            if (r[i] == null) return null;
            v[i] = (double) r[i].getNumerator() / (double) r[i].getDenominator();
        }
        return v;
    }

    /** 0=R,1=G,2=B at raw top-left-relative coordinates for the four Bayer phases. */
    private static int rawColor(int cfa, int x, int y) {
        int px = x & 1, py = y & 1;
        switch (cfa) {
            case ThymeLinearRaw.CFA_RGGB: return py == 0 ? (px == 0 ? 0 : 1) : (px == 0 ? 1 : 2);
            case ThymeLinearRaw.CFA_GRBG: return py == 0 ? (px == 0 ? 1 : 0) : (px == 0 ? 2 : 1);
            case ThymeLinearRaw.CFA_GBRG: return py == 0 ? (px == 0 ? 1 : 2) : (px == 0 ? 0 : 1);
            default: return py == 0 ? (px == 0 ? 2 : 1) : (px == 0 ? 1 : 0);
        }
    }
}
