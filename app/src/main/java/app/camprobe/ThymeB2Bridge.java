package app.camprobe;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

/** KernelSU su bridge for B2 proxy v0.3 (or explicit rollback v0.2). Never writes vendor files. */
public final class ThymeB2Bridge {
    public static final String LIB = "/vendor/lib64/" + "libremosaic" + "lib.so";
    // v0.3 adds DMA-BUF cache sync + bounded whole-frame RAW16 completion gate.
    public static final String EXPECTED_MD5 = "57439eda1d45bde24019db3f8e898aea";
    public static final String LEGACY_V02_MD5 = "e17ad56538fcc394a9d814c80f6b9a1c";
    private static final int RAW_W = 12032, RAW_H = 9024;
    private static final int MIN_ZERO_RUN = 256;
    private static final long MAX_TOTAL_ZEROS = 8192L;
    public static final String DIR = "/data/vendor/camera";
    public static final String MODE = DIR + "/thyme_b2_mode";
    // Observed arm->DUMP_OK on this device can reach ~12.5s even for 320ms; keep generous margin.
    // Real still freezes abort earlier through Session.fail() from the capture watchdog/onError.
    public static final long BASE_TIMEOUT_MS = 18_000L;
    public static final long LATE_SWEEP_GRACE_MS = 6_500L;
    private static final long RAW_BYTES = ThymeDngWriter.RAW_BYTES;
    private ThymeB2Bridge() {}

    public static final class Session {
        public final long armRealtimeNs;
        public final long deadlineNano;
        public final long timeoutMs;
        public final long requestedShutterNs;
        public final int orientation;
        final Set<String> oldPaths;
        final Set<String> created = Collections.synchronizedSet(new HashSet<String>());
        public final CountDownLatch tcrReady = new CountDownLatch(1);
        public volatile int iso = 0;
        public volatile long exposureNs = 0L;
        public volatile float gainR = 0f, gainGe = 0f, gainGo = 0f, gainB = 0f;
        public volatile int boost = 0;
        public volatile boolean failed = false;
        public volatile String failureReason = "";
        Session(long armRealtimeNs, long deadlineNano, long timeoutMs, long requestedShutterNs, int orientation, Set<String> oldPaths) {
            this.armRealtimeNs=armRealtimeNs; this.deadlineNano=deadlineNano; this.timeoutMs=timeoutMs;
            this.requestedShutterNs=requestedShutterNs; this.orientation=orientation; this.oldPaths=oldPaths;
        }
        public void fail(String why) { failureReason = why == null ? "capture failed" : why; failed = true; }
        public void setTcr(int iso, int boost, long exposureNs, float r, float ge, float go, float b) {
            this.iso=iso; this.boost=boost; this.exposureNs=exposureNs; this.gainR=r; this.gainGe=ge; this.gainGo=go; this.gainB=b; this.tcrReady.countDown();
        }
    }
    public static final class Capture {
        public final String jsonPath, binPath, rawName;
        public final JSONObject meta;
        Capture(String jsonPath,String binPath,JSONObject meta){this.jsonPath=jsonPath;this.binPath=binPath;this.meta=meta;this.rawName=binPath.substring(binPath.lastIndexOf('/')+1);}
        public long waitNanos = 0L;
        public int pollCount = 0;
    }
    /** Gate evidence reported by the frozen ThymeB2Proxy worker for one shot id. */
    public static final class GateProof {
        public final long id, zeros, allZeroRows, badRows, maxZeroRun;
        public final int complete;
        GateProof(long id, int complete, long zeros, long allZeroRows, long badRows, long maxZeroRun) {
            this.id=id; this.complete=complete; this.zeros=zeros; this.allZeroRows=allZeroRows; this.badRows=badRows; this.maxZeroRun=maxZeroRun;
        }
        public boolean cleanReported() {
            return complete == 1 && zeros == 0 && allZeroRows == 0 && badRows == 0 && maxZeroRun == 0;
        }
        public String stats() {
            return "id=" + id + " complete=" + complete + " zeros=" + zeros + " all_zero_rows=" + allZeroRows
                    + " bad_rows=" + badRows + " max_zero_run=" + maxZeroRun;
        }
    }
    public static final class SuResult { public final int code; public final String output; public final boolean timedOut; SuResult(int c,String o,boolean t){code=c;output=o;timedOut=t;} }

    public static SuResult runSu(String script, long timeoutMs) throws IOException, InterruptedException {
        Process p=new ProcessBuilder("su","-c",script).redirectErrorStream(true).start();
        boolean done=p.waitFor(timeoutMs,TimeUnit.MILLISECONDS);
        if(!done){ p.destroyForcibly(); return new SuResult(-1,"SU_TIMEOUT",true); }
        InputStream in=p.getInputStream(); ByteArrayOutputStream b=new ByteArrayOutputStream(); byte[] buf=new byte[4096]; int n;
        while((n=in.read(buf))>0){ if(b.size()<262144)b.write(buf,0,n); }
        in.close(); return new SuResult(p.exitValue(),b.toString("UTF-8"),false);
    }
    private static boolean validName(String p){
        if(p==null||!p.startsWith(DIR+"/thyme_b2_"))return false;
        String n=p.substring(DIR.length()+1); if(n.contains("/")||n.contains("..")||n.contains("'"))return false;
        return n.matches("thyme_b2_[A-Za-z0-9_.-]+");
    }
    private static List<String> listArtifacts(Session s) throws Exception {
        SuResult r=runSu("ls -1 "+DIR+"/thyme_b2_*.json "+DIR+"/thyme_b2_*.bin 2>/dev/null || true",3000);
        if(r.timedOut||r.code!=0) throw new IOException("B2 list su failed code="+r.code+" out="+r.output.trim());
        List<String> out=new ArrayList<String>();
        for(String l:r.output.split("\\r?\\n")){
            l=l.trim(); if(!validName(l))continue; out.add(l); if(s!=null&&!s.oldPaths.contains(l))s.created.add(l);
        }
        return out;
    }
    /** Check frozen proxy state, snapshot old artifacts, set mode raw16 atomically-ish with ownership/label.
     *  Deadline starts at arm: 12s base plus 2x the requested manual shutter in milliseconds. */
    public static Session arm(int orientation, long requestedShutterNs) throws Exception {
        long rt=System.currentTimeMillis()*1000000L;
        long extraMs = requestedShutterNs > 0 ? (requestedShutterNs / 1_000_000L) * 3L : 0L;
        long timeoutMs = BASE_TIMEOUT_MS + extraMs;
        long deadline=System.nanoTime()+timeoutMs*1_000_000L;
        String script=
            "if [ -f "+LIB+" ]; then echo B2_LIB_PRESENT; else echo B2_LIB_MISSING; exit 21; fi;"+
            "H=$(md5sum "+LIB+" 2>/dev/null | cut -d' ' -f1); echo B2_LIB_MD5=$H;"+
            "{ [ \"$H\" = \""+EXPECTED_MD5+"\" ] || [ \"$H\" = \""+LEGACY_V02_MD5+"\" ]; } || { echo B2_ERR_HASH; exit 22; };"+
            "[ -d "+DIR+" ] || { echo B2_ERR_DIR; exit 23; };"+
            "if [ -e "+MODE+" ]; then echo B2_MODE_EXISTED=1; else echo B2_MODE_EXISTED=0; fi;"+
            "echo B2_SNAPSHOT_BEGIN; ls -1 "+DIR+"/thyme_b2_*.json "+DIR+"/thyme_b2_*.bin 2>/dev/null || true; echo B2_SNAPSHOT_END;"+
            "if printf raw16 > "+MODE+" && chown 0:0 "+MODE+" && chmod 0644 "+MODE+" && chcon u:object_r:vendor_camera_data_file:s0 "+MODE+"; then echo B2_ARMED; else printf off > "+MODE+" 2>/dev/null || true; echo B2_ERR_WRITE; exit 24; fi";
        SuResult r=runSu(script,12000);
        if(r.timedOut) throw new IOException("KernelSU su 超时/未授权");
        Set<String> old=new HashSet<String>(); boolean in=false;
        for(String l:r.output.split("\\r?\\n")){
            l=l.trim(); if(l.equals("B2_SNAPSHOT_BEGIN")){in=true;continue;} if(l.equals("B2_SNAPSHOT_END")){in=false;continue;}
            if(in&&validName(l))old.add(l);
        }
        if(r.code!=0||!r.output.contains("B2_ARMED")) throw new IOException("B2 未就绪 (code="+r.code+"): "+r.output.replace('\n',' ').trim());
        return new Session(rt,deadline,timeoutMs,requestedShutterNs,orientation,old);
    }
    private static String readText(String path,int timeout) throws Exception {
        if(!validName(path))throw new IOException("invalid vendor path");
        SuResult r=runSu("cat '"+path+"'",timeout);
        if(r.timedOut||r.code!=0)throw new IOException("su cat failed code="+r.code);
        return r.output.trim();
    }
    /** Stream the vendor dir inside ONE persistent su process (30ms cadence, no per-poll su spawn).
     *  The same shell also cats each JSON so discovery has no second su round-trip.
     *  Falls back to the bounded-backoff poll below if the stream cannot start. */
    public static Capture waitForCapture(Session s) throws Exception {
        long waitStart=System.nanoTime();
        Process p=null;
        try{
            String script="while true; do for f in "+DIR+"/thyme_b2_*.json "+DIR+"/thyme_b2_*.bin; do [ -e \"$f\" ] && echo \"$f\"; done; for f in "+DIR+"/thyme_b2_*.json; do [ -e \"$f\" ] && { echo \"__B2JSON_BEGIN__ $f\"; cat \"$f\"; echo; echo \"__B2JSON_END__\"; }; done; echo __B2_TICK__; sleep 0.03; done";
            p=new ProcessBuilder("su","-c",script).redirectErrorStream(true).start();
            java.io.BufferedReader br=new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream(),StandardCharsets.UTF_8));
            java.util.ArrayList<String> files=new java.util.ArrayList<String>(); int polls=0;
            String jsonPath=null; StringBuilder jsonBuf=null;
            while(System.nanoTime()<s.deadlineNano){
                if(s.failed) throw new IOException("RAW16 取消失败: "+s.failureReason);
                String line=br.readLine();
                if(line==null) break;
                line=line.trim();
                if(line.startsWith("__B2JSON_BEGIN__ ")){ jsonPath=line.substring("__B2JSON_BEGIN__ ".length()).trim(); jsonBuf=new StringBuilder(); continue; }
                if("__B2JSON_END__".equals(line)){
                    if(jsonPath!=null&&jsonBuf!=null&&!s.oldPaths.contains(jsonPath)&&jsonPath.endsWith(".json")){
                        try{
                            JSONObject o=new JSONObject(jsonBuf.toString());
                            long bytes=o.optLong("bytes",-1); long rt=o.optLong("realtime_ns",-1); String q=o.optString("path","");
                            long now=System.currentTimeMillis()*1000000L;
                            if(bytes==RAW_BYTES&&rt>=s.armRealtimeNs-500_000_000L&&rt<=now+2_000_000_000L){
                                String bin=jsonPath.substring(0,jsonPath.length()-5)+".bin";
                                if(validName(bin)&&q.equals(bin)&&files.contains(bin)){
                                    Capture cap=new Capture(jsonPath,bin,o); cap.waitNanos=System.nanoTime()-waitStart; cap.pollCount=polls; return cap;
                                }
                            }
                        }catch(Throwable t){/* partial JSON/read race: retry next tick */}
                    }
                    jsonPath=null; jsonBuf=null; continue;
                }
                if("__B2_TICK__".equals(line)){ polls++; Collections.sort(files); files.clear(); continue; }
                if(jsonBuf!=null){ jsonBuf.append(line).append('\n'); continue; }
                if(validName(line)){ files.add(line); if(!s.oldPaths.contains(line)) s.created.add(line); }
            }
        } catch(Throwable streamErr){
            // fall through to the bounded-backoff poll fallback
        } finally { if(p!=null) try{p.destroyForcibly();}catch(Throwable ignored){} }
        return waitForCapturePoll(s);
    }

    /** Bounded-backoff polling fallback (20 -> 40 -> 80ms); per-call su spawn is slower than streaming. */
    private static Capture waitForCapturePoll(Session s) throws Exception {
        long waitStart=System.nanoTime(); int polls=0; long sleepMs=20L; int lastCount=-1; int idle=0;
        while(System.nanoTime()<s.deadlineNano){
            if(s.failed) throw new IOException("RAW16 取消失败: "+s.failureReason);
            List<String> files=listArtifacts(s);
            polls++;
            if(files.size()!=lastCount){lastCount=files.size();sleepMs=20L;idle=0;}
            Collections.sort(files);
            for(String path:files){
                if(!path.endsWith(".json")||s.oldPaths.contains(path))continue;
                try{
                    String txt=readText(path,1500); if(txt.isEmpty())continue;
                    JSONObject o=new JSONObject(txt);
                    long bytes=o.optLong("bytes",-1); long rt=o.optLong("realtime_ns",-1); String p=o.optString("path","");
                    long now=System.currentTimeMillis()*1000000L;
                    if(bytes!=RAW_BYTES||rt<s.armRealtimeNs-500_000_000L||rt>now+2_000_000_000L)continue;
                    String bin=path.substring(0,path.length()-5)+".bin";
                    if(!validName(bin)||!p.equals(bin)||!files.contains(bin))continue;
                    Capture cap=new Capture(path,bin,o); cap.waitNanos=System.nanoTime()-waitStart; cap.pollCount=polls; return cap;
                }catch(Throwable t){/* partial JSON/read race: retry next poll */}
            }
            Thread.sleep(sleepMs);
            idle++;
            if(idle>=1 && idle<=2){sleepMs=Math.min(80L,sleepMs*2L);}
        }
        if(s.failed) throw new IOException("RAW16 取消失败: "+s.failureReason);
        throw new IOException("等待 RAW16 超时（"+s.timeoutMs+"ms）");
    }
    /** Best-effort read of the proxy's GATE_RESULT line for this shot (logcat via su; no vendor write). */
    public static GateProof gateProofFromLog(long shotId) {
        try {
            SuResult r=runSu("logcat -d -v brief -s ThymeB2Proxy:V -t 120",2500);
            String out=r.timedOut?null:r.output;
            if(out==null||!out.contains("GATE_RESULT id=")) {
                r=runSu("logcat -d -v brief -s ThymeB2Proxy:V -t 2000",2500);
                out=r.timedOut?null:r.output;
            }
            if(out==null)return null;
            GateProof found=null;
            for(String line:out.split("\\r?\\n")){
                int p=line.indexOf("GATE_RESULT ");
                if(p<0)continue;
                String rest=line.substring(p+"GATE_RESULT ".length()).trim();
                String[] tok=rest.split("\\s+");
                long id=-1,zeros=0,azr=0,br=0,mzr=0; int complete=-1;
                for(String t:tok){
                    try{
                        if(t.startsWith("id="))id=Long.parseLong(t.substring(3));
                        else if(t.startsWith("complete="))complete=Integer.parseInt(t.substring(9));
                        else if(t.startsWith("zeros="))zeros=Long.parseLong(t.substring(6));
                        else if(t.startsWith("all_zero_rows="))azr=Long.parseLong(t.substring(14));
                        else if(t.startsWith("bad_rows="))br=Long.parseLong(t.substring(9));
                        else if(t.startsWith("max_zero_run="))mzr=Long.parseLong(t.substring(13));
                    }catch(NumberFormatException ignored){}
                }
                if(id==shotId&&complete>=0)found=new GateProof(id,complete,zeros,azr,br,mzr);
            }
            return found;
        } catch (Throwable t) { return null; }
    }
    /** 4 MiB buffer cuts su-pipe syscall count while preserving the full byte-count and size checks. */
    public static void copyRaw(File dest, Capture cap) throws Exception {
        if(!validName(cap.binPath)||!cap.rawName.endsWith(".bin"))throw new IOException("invalid raw path");
        Process p=new ProcessBuilder("su","-c","cat '"+cap.binPath+"'").start();
        InputStream in=p.getInputStream(); FileOutputStream out=null; boolean ok=false; long total=0; byte[] buf=new byte[4<<20];
        try{
            out=new FileOutputStream(dest); int n;
            while((n=in.read(buf))>0){out.write(buf,0,n);total+=n;if(total>RAW_BYTES)throw new IOException("RAW16 oversized");}
            out.flush(); out.getFD().sync(); ok=true;
        } finally { try{in.close();}catch(Throwable t){} if(out!=null)try{out.close();}catch(Throwable t){} if(!ok&&dest.exists())dest.delete(); }
        int code=p.waitFor();
        if(code!=0||total!=RAW_BYTES){dest.delete();throw new IOException("su RAW16 流失败 code="+code+" bytes="+total);}
    }

    /**
     * App-side defense in depth. Scan the downloaded RAW16 (not sampled) using the S5KHMX black
     * pedestal 64: reject whole zero rows, exact-zero runs >=256 samples, or >8192 zeros total.
     * Normal calibrated frames observed only 26..34 isolated zeros. Throws before DNG publishing.
     */
    public static String validateRaw16(File file) throws Exception {
        if (file == null || file.length() != RAW_BYTES) throw new IOException("RAW16 长度错误，拒绝封装");
        long zeros = 0L; int allZeroRows = 0, badRows = 0, maxRun = 0, maxRunRow = 0, maxRunCol = 0;
        int firstBadRow = -1, firstBadCol = -1;
        byte[] buf = new byte[1 << 20];
        int col = 0, run = 0; long samples = 0L;
        try (InputStream in = new java.io.BufferedInputStream(new java.io.FileInputStream(file), 1 << 20)) {
            while (true) {
                int n = 0, r;
                while (n < buf.length && (r = in.read(buf, n, buf.length - n)) >= 0) n += r;
                if (n == 0) break;
                if ((n & 1) != 0) throw new IOException("RAW16 读取长度非偶数字节");
                for (int i = 0; i + 1 < n; i += 2) {
                    int val = (buf[i] & 255) | ((buf[i + 1] & 255) << 8);
                    if (val == 0) {
                        zeros++; samples++;
                        if (++run > maxRun) { maxRun = run; maxRunRow = (int) ((samples - 1) / RAW_W); maxRunCol = col + 1 - run; }
                        if (run == MIN_ZERO_RUN && firstBadRow < 0) { firstBadRow = (int) ((samples - 1) / RAW_W); firstBadCol = col + 1 - run; }
                    } else { samples++; run = 0; }
                    if (++col == RAW_W) {
                        // A run cannot continue across a row boundary for this gate.
                        if (run == RAW_W) { allZeroRows++; if (firstBadRow < 0) { firstBadRow = (int) ((samples - 1) / RAW_W); firstBadCol = 0; } }
                        if (run >= MIN_ZERO_RUN) badRows++;
                        run = 0; col = 0;
                    }
                }
            }
        }
        if (samples != (long) RAW_W * RAW_H) throw new IOException("RAW16 样本数错误 " + samples);
        boolean complete = allZeroRows == 0 && badRows == 0 && zeros <= MAX_TOTAL_ZEROS;
        String stats = "zeros=" + zeros + " allZeroRows=" + allZeroRows + " badRows=" + badRows + " maxRun=" + maxRun + " at=" + maxRunRow + ":" + maxRunCol + " firstBad=" + firstBadRow + ":" + firstBadCol;
        if (!complete) throw new IOException("RAW16 完整性校验失败（" + stats + "），代理抓取未完成，已拒绝写入相册");
        return stats;
    }
    /**
     * v0.9.29 fast path after the proxy's GATE_RESULT reports a clean complete pass:
     * only the first/middle/last 64 rows (192 of 9024 = 2.13%) are scanned. Any
     * suspicious sample throws IOException so the caller falls back to the full scan.
     */
    public static String validateRaw16Sampled(File file) throws Exception {
        if (file == null || file.length() != RAW_BYTES) throw new IOException("RAW16 长度错误，拒绝封装");
        final int blockRows = 64;
        final long rowBytes = (long) RAW_W * 2L;
        final int[] starts = {0, RAW_H / 2 - blockRows / 2, RAW_H - blockRows};
        final long maxSampleZeros = 256L;
        long zeros = 0L; int allZeroRows = 0, badRows = 0, maxRun = 0, maxRunRow = 0, maxRunCol = 0, firstBadRow = -1, firstBadCol = -1;
        byte[] b = new byte[(int) (rowBytes * blockRows)];
        try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(file, "r")) {
            for (int bi = 0; bi < starts.length; bi++) {
                raf.seek(starts[bi] * rowBytes); raf.readFully(b);
                for (int yy = 0; yy < blockRows; yy++) {
                    int row = starts[bi] + yy; int run = 0, rowMax = 0, rowZeros = 0;
                    for (int x = 0; x < RAW_W; x++) {
                        int i = yy * RAW_W * 2 + x * 2;
                        int val = (b[i] & 255) | ((b[i + 1] & 255) << 8);
                        if (val == 0) { zeros++; rowZeros++; run++; if (run > rowMax) rowMax = run; if (run > maxRun) { maxRun = run; maxRunRow = row; maxRunCol = x + 1 - run; }
                            if (run == MIN_ZERO_RUN && firstBadRow < 0) { firstBadRow = row; firstBadCol = x + 1 - run; }
                        } else run = 0;
                    }
                    if (rowZeros == RAW_W) allZeroRows++;
                    if (rowMax >= MIN_ZERO_RUN) badRows++;
                }
            }
        }
        if (allZeroRows != 0 || badRows != 0 || zeros > maxSampleZeros) {
            throw new IOException("RAW16 抽样异常 zeros=" + zeros + " allZeroRows=" + allZeroRows + " badRows=" + badRows
                    + " maxRun=" + maxRun + " at=" + maxRunRow + ":" + maxRunCol + " firstBad=" + firstBadRow + ":" + firstBadCol);
        }
        return "mode=sampled rows=" + (blockRows * starts.length) + " bytes=" + b.length + " zeros=" + zeros
                + " allZeroRows=" + allZeroRows + " badRows=" + badRows + " maxRun=" + maxRun + " at=" + maxRunRow + ":" + maxRunCol
                + " firstBad=" + firstBadRow + ":" + firstBadCol;
    }
    private static void applyExtendedExif(android.content.Context ctx, ThymeDngWriter.Metadata m) {
        android.content.SharedPreferences p=ctx.getSharedPreferences(ThymeSettings.PREFS_NAME,0);
        boolean artistOn=p.getBoolean("exif_artist_enabled",false), copyrightOn=p.getBoolean("exif_copyright_enabled",false), gpsOn=p.getBoolean("exif_gps_enabled",false);
        if(artistOn){String s=p.getString("exif_artist_text","").trim();if(s.length()>0)m.artist=s;}
        if(copyrightOn){String s=p.getString("exif_copyright_text","").trim();if(s.length()>0)m.copyright=s;}
        if(m.artist!=null||m.copyright!=null)android.util.Log.i("THYME108","EXIF_EXTRAS artistBytes="+(m.artist==null?0:m.artist.getBytes(StandardCharsets.UTF_8).length)+" copyrightBytes="+(m.copyright==null?0:m.copyright.getBytes(StandardCharsets.UTF_8).length)+" switches="+artistOn+","+copyrightOn);
        if(!gpsOn){android.util.Log.i("THYME108","EXIF_GPS enabled=false tagsWritten=false");return;}
        long t0=android.os.SystemClock.elapsedRealtime(); boolean fine=ctx.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)==android.content.pm.PackageManager.PERMISSION_GRANTED;
        boolean coarse=ctx.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION)==android.content.pm.PackageManager.PERMISSION_GRANTED;
        if(!fine&&!coarse){android.util.Log.i("THYME108","EXIF_GPS enabled=true authorized=false tagsWritten=false waitMs=0");return;}
        android.location.Location best=null; String bestProvider="none";
        try{
            android.location.LocationManager lm=(android.location.LocationManager)ctx.getSystemService(android.content.Context.LOCATION_SERVICE);
            if(lm!=null){
                long now=System.currentTimeMillis();
                for(String provider:lm.getProviders(true)){
                    try{android.location.Location l=lm.getLastKnownLocation(provider);if(l==null)continue;long age=now-l.getTime();if(age<-60000L||age>300000L)continue;if(best==null||l.getTime()>best.getTime()){best=l;bestProvider=provider;}}catch(Throwable ignored){}
                }
                if(best==null){
                    final android.location.Location[] box=new android.location.Location[1];
                    final java.util.concurrent.CountDownLatch gate=new java.util.concurrent.CountDownLatch(1);
                    android.location.LocationListener listener=new android.location.LocationListener(){
                        public void onLocationChanged(android.location.Location l){if(l!=null){box[0]=l;gate.countDown();}}
                        public void onProviderEnabled(String provider){} public void onProviderDisabled(String provider){} public void onStatusChanged(String provider,int status,android.os.Bundle extras){}
                    };
                    String provider=lm.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER)?"gps":lm.isProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER)?"network":null;
                    if(provider!=null){
                        try{lm.requestLocationUpdates(provider,1000L,0f,listener,android.os.Looper.getMainLooper());gate.await(1200L,java.util.concurrent.TimeUnit.MILLISECONDS);}catch(Throwable ignored){}finally{try{lm.removeUpdates(listener);}catch(Throwable ignored){}}
                        if(box[0]!=null){best=box[0];bestProvider=provider+"_single";}
                    }
                }
            }
        }catch(Throwable t){android.util.Log.w("THYME108","EXIF_GPS lookup failed "+t);}
        long waited=android.os.SystemClock.elapsedRealtime()-t0;
        if(best!=null&&Double.isFinite(best.getLatitude())&&Double.isFinite(best.getLongitude())){
            m.gpsLatitude=best.getLatitude();m.gpsLongitude=best.getLongitude();if(best.hasAltitude()&&Double.isFinite(best.getAltitude()))m.gpsAltitude=best.getAltitude();
            android.util.Log.i("THYME108",String.format(java.util.Locale.US,"EXIF_GPS enabled=true authorized=true tagsWritten=true provider=%s ageMs=%d accuracyM=%.2f altWritten=%s lat=%.7f lon=%.7f waitMs=%d",bestProvider,System.currentTimeMillis()-best.getTime(),best.hasAccuracy()?best.getAccuracy():-1f,m.gpsAltitude!=null,m.gpsLatitude,m.gpsLongitude,waited));
        }else android.util.Log.i("THYME108","EXIF_GPS enabled=true authorized=true tagsWritten=false reason=no_valid_cache_or_timeout waitMs="+waited);
    }

    public static ThymeDngWriter.Metadata metadata(android.content.Context ctx, Session s) throws Exception {
        if(!s.tcrReady.await(4,TimeUnit.SECONDS))throw new IOException("TCR 元数据未就绪");
        if(s.iso<=0||s.exposureNs<=0||!(s.gainR>0)||!(s.gainGe>0)||!(s.gainGo>0)||!(s.gainB>0))throw new IOException("TCR 数值无效");
        ThymeDngWriter.Metadata m=new ThymeDngWriter.Metadata();
        m.iso=s.iso; m.exposureNs=s.exposureNs; m.orientation=s.orientation;
        // Both green phases are averaged by the LinearRaw kernel; normalise their
        // hardware gains to one effective green reference before deriving R/B neutral.
        double greenGain=0.5*((double)s.gainGe+(double)s.gainGo);
        m.asShotNeutral=new double[]{greenGain/(double)s.gainR,1.0,greenGain/(double)s.gainB};
        m.software="thyme108 Android B2 v0.3 DNG";
        ThymeDngMetadata.fill(ctx,m);
        boolean lsc=ctx.getSharedPreferences(ThymeSettings.PREFS_NAME,0).getBoolean(ThymeSettings.PREF_LSC_ENABLED,false);
        if(lsc){ m.opcodeList2=ThymeLsc.buildOpcodeList2(); m.lscBaselineExposureEv=-0.05; }
        else { m.opcodeList2=null; m.lscBaselineExposureEv=0.0; }
        android.util.Log.i("THYME108","DNG_META_FINAL lsc="+lsc+" opcode="+(m.opcodeList2==null?0:m.opcodeList2.length)+" baselineEv="+m.lscBaselineExposureEv);
        applyExtendedExif(ctx,m);
        return m;
    }
    /** Always set mode off first, then remove only artifacts absent from arm-time snapshot. */
    public static boolean resetOffAndClean(Session s) {
        try{
            String reset="printf off > "+MODE+" && chown 0:0 "+MODE+" && chmod 0644 "+MODE+" && chcon u:object_r:vendor_camera_data_file:s0 "+MODE;
            SuResult rr=runSu(reset,5000); boolean ok=!rr.timedOut&&rr.code==0;
            if(s!=null){
                try{ listArtifacts(s); }catch(Throwable t){}
                StringBuilder rm=new StringBuilder();
                synchronized(s.created){
                    for(String p:s.created){ if(validName(p)&&!s.oldPaths.contains(p))rm.append("rm -f '").append(p).append("';"); }
                }
                if(rm.length()>0){ SuResult cr=runSu(rm.toString(),5000); if(cr.timedOut||cr.code!=0)ok=false; }
            }
            return ok;
        }catch(Throwable t){return false;}
    }

    /** Background post-failure sweeper: the frozen proxy may already hold a queued dup and finish
     *  writing after the app's deadline. Never delete files present at arm time. */
    public static void sweepLateArtifacts(Session s, long graceMs) {
        if (s == null) return;
        long end = System.nanoTime() + graceMs * 1_000_000L;
        try {
            while (System.nanoTime() < end) {
                Thread.sleep(250);
                int before;
                synchronized (s.created) { before = s.created.size(); }
                try { listArtifacts(s); } catch (Throwable ignored) {}
                int after;
                synchronized (s.created) { after = s.created.size(); }
                if (after > before) resetOffAndClean(s);
            }
        } catch (InterruptedException ignored) {
        } finally {
            resetOffAndClean(s);
        }
    }
}
