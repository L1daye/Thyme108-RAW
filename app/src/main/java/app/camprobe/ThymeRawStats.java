package app.camprobe;

import java.io.File;
import java.io.IOException;

/** Full-frame native statistics of the true packed RAW16 Bayer samples (0..1023 nominal, black64). */
final class ThymeRawStats {
    static { System.loadLibrary("thyme_sof3"); }
    private ThymeRawStats() {}
    static native long[] nativeAnalyze(String rawPath);
    static final int BINS = 64;

    static final class Result {
        long total, clipped, zeros, maxZeroRun, belowBlack, statsUs, min, max, sum;
        int[] histR = new int[BINS], histG = new int[BINS], histB = new int[BINS], histLuma = new int[BINS];
        double clippedPct, zeroPct, belowBlackPct, mean, statsMs;
    }

    static Result analyze(File raw) throws IOException {
        if (raw == null || !raw.isFile()) throw new IOException("raw stats missing file");
        long[] a = nativeAnalyze(raw.getAbsolutePath());
        if (a == null || a.length != 265 || a[0] <= 0) throw new IOException("native raw stats failed");
        Result r = new Result();
        r.total=a[0]; r.clipped=a[1]; r.zeros=a[2]; r.maxZeroRun=a[3]; r.belowBlack=a[4]; r.statsUs=a[5]; r.min=a[6]; r.max=a[7]; r.sum=a[8];
        for (int i=0;i<BINS;i++){ r.histR[i]=(int)a[9+i]; r.histG[i]=(int)a[73+i]; r.histB[i]=(int)a[137+i]; r.histLuma[i]=(int)a[201+i]; }
        r.clippedPct=r.clipped*100.0/r.total; r.zeroPct=r.zeros*100.0/r.total; r.belowBlackPct=r.belowBlack*100.0/r.total;
        r.mean=r.sum/(double)r.total; r.statsMs=r.statsUs/1000.0;
        return r;
    }
}
