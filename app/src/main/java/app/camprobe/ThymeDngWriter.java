package app.camprobe;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Minimal standalone DNG 1.4 CFA writer for Thyme108 RAW16. Pure java.io, no Android
 * DngCreator and no third-party code. Pixel data is copied with one 1 MiB byte[] buffer.
 * Default tags mirror mono/dng_writer.py calibrated=True; OpcodeList2 is opt-in only.
 */
public final class ThymeDngWriter {
    public static final int WIDTH = 12032;
    public static final int HEIGHT = 9024;
    public static final long RAW_BYTES = 217153536L;
    public static final int BLACK = 64;
    public static final int WHITE = 1023;
    private static final String UNIQUE_MODEL = "Xiaomi Mi 10S (thyme) 108MP RAW";
    private ThymeDngWriter() {}

    public static final class Metadata {
        public int iso = 100;
        public long exposureNs = 1L;
        public int orientation = 6;
        public double[] asShotNeutral = new double[]{1.0, 1.0, 1.0};
        public String software = "thyme108 Android B2 DNG writer";
        // Runtime camera0 identity/optics metadata (filled from CameraCharacteristics/Build).
        public String make = null, model = null, dateTime = null;
        public String profileName = "Thyme108 M3E synthetic CFA";
        /**
         * Optional DNG ProfileLookTable (0xC725/0xC726/0xC7A4) for a built-in preview Look.
         * Null means the v0.9.13 tag layout is emitted byte-for-byte. All four Look tags
         * (including ProfileName 0xC6F8) live in the root IFD0, including dual-IFD files.
         */
        public int[] lookTableDims = null;
        public float[] lookTableData = null;
        public int lookTableEncoding = 1; // 1 = sRGB encoding, 0 = linear
        public double fNumber = 0.0, focalLength = 0.0, focalLength35mm = 0.0;
        public double[] forwardMatrix1 = null, forwardMatrix2 = null;
        public double lscBaselineExposureEv = 0.0;
        /** Experimental HAL LSC GainMap opcode; null when lsc_enabled is false. */
        public byte[] opcodeList2 = null;
        /** Same-frame reduced-resolution JPEG for IFD0 preview; null/empty keeps legacy single-IFD raw. */
        public byte[] previewJpeg = null;
        /** Optional extended EXIF, only populated when the corresponding user switch is on. */
        public String artist = null, copyright = null;
        /** Optional GPS in WGS84 degrees; all three null unless enabled, authorized and a location was obtained. */
        public Double gpsLatitude = null, gpsLongitude = null, gpsAltitude = null;
        /**
         * Optional DNG 1.4 DefaultUserCrop (0xC7B5) in stored RAW pixel edges [top,left,bottom,right].
         * null/omitted for the default 4:3 full frame; RAW samples and DefaultCrop* stay untouched.
         */
        public int[] defaultUserCrop = null;
        /** v0.9.16 LinearRaw: runtime camera0 raw colour model; never consulted by the frozen CFA layout. */
        public int linearCfaPattern = ThymeLinearRaw.CFA_GRBG;
        public int linearBlackR = BLACK, linearBlackG = BLACK, linearBlackB = BLACK;
        public int linearWhiteLevel = WHITE;
        /** v1.2.0 mono108 only: pedestal-free single-channel WhiteLevel (already scaled to uint16). */
        public int linearMonoWhiteLevel = 0;
        /** v0.9.23 HDR only: DNG BaselineExposure in EV for the reduced 2 EV-headroom linear scale. */
        public double linearBaselineExposureEv = 0.0;
        /** v0.9.27: DNG OpcodeList1 FixBadPixelsList (row,col pairs), null when none. */
        public int[] badPixelRowCol = null;
        public int badPixelBayerPhase = 0;
        /** v0.9.27: searchable capture recipe in IFD0 ImageDescription and ExifIFD UserComment. */
        public String imageDescription = null, userComment = null;
    }

    /** Raw-coordinate crop edges for the five supported compositions; default 4:3 emits no tag. */
    public static int[] userCropPixels(String aspect) {
        if ("3:2".equals(aspect)) return new int[]{502, 0, 8522, WIDTH};
        if ("16:9".equals(aspect)) return new int[]{1128, 0, 7896, WIDTH};
        if ("65:24".equals(aspect)) return new int[]{2292, 0, 6732, WIDTH};
        if ("1:1".equals(aspect)) return new int[]{0, 1504, HEIGHT, 10528};
        return null;
    }

    /** Android back-camera mapping for sensor orientation 90: (90 + deviceRotation) mod 360. */
    public static int orientationForDeviceRotation(int deg) {
        switch (((deg % 360) + 360) % 360) {
            case 0: return 6;     // portrait natural: rotate 90 CW
            case 90: return 3;    // upside-down relative to raw landscape: rotate 180
            case 180: return 8;   // upside-down portrait: rotate 270 CW
            case 270: return 1;   // landscape (mRotation=1): raw already upright
            default: return 6;
        }
    }

    private static final class E {
        final int tag, type; final long count; byte[] data; int offset;
        E(int tag, int type, long count, byte[] data) { this.tag=tag; this.type=type; this.count=count; this.data=data; }
    }
    private static byte[] ascii(String s) {
        byte[] a=s.getBytes(StandardCharsets.US_ASCII); byte[] b=new byte[a.length+1]; System.arraycopy(a,0,b,0,a.length); return b;
    }
    private static byte[] shorts(int... v) { byte[] b=new byte[v.length*2]; for(int i=0;i<v.length;i++){b[i*2]=(byte)v[i];b[i*2+1]=(byte)(v[i]>>>8);} return b; }
    private static byte[] longs(long... v) { byte[] b=new byte[v.length*4]; for(int i=0;i<v.length;i++){b[i*4]=(byte)v[i];b[i*4+1]=(byte)(v[i]>>>8);b[i*4+2]=(byte)(v[i]>>>16);b[i*4+3]=(byte)(v[i]>>>24);} return b; }
    private static byte[] floats(float[] v) {
        byte[] b=new byte[v.length*4];
        for(int i=0;i<v.length;i++){
            if(Float.isNaN(v[i])||Float.isInfinite(v[i]))throw new IllegalArgumentException("non-finite FLOAT tag value");
            int x=Float.floatToRawIntBits(v[i]);
            b[i*4]=(byte)x;b[i*4+1]=(byte)(x>>>8);b[i*4+2]=(byte)(x>>>16);b[i*4+3]=(byte)(x>>>24);
        }
        return b;
    }
    private static byte[] rationals(long[]... pairs) { byte[] b=new byte[pairs.length*8]; for(int i=0;i<pairs.length;i++){long n=pairs[i][0],d=pairs[i][1];for(int j=0;j<4;j++){b[i*8+j]=(byte)(n>>>(8*j));b[i*8+4+j]=(byte)(d>>>(8*j));}} return b; }
    private static byte[] srationals(int[]... pairs) { byte[] b=new byte[pairs.length*8]; for(int i=0;i<pairs.length;i++){int n=pairs[i][0],d=pairs[i][1];for(int j=0;j<4;j++){b[i*8+j]=(byte)(n>>>(8*j));b[i*8+4+j]=(byte)(d>>>(8*j));}} return b; }
    private static byte[] matrixRationals(double[] v) {
        if(v==null || v.length!=9) throw new IllegalArgumentException("matrix needs 9 values");
        int[][] p=new int[9][2];
        for(int i=0;i<9;i++){ long[] q=rational(v[i],1000000L); p[i][0]=(int)q[0]; p[i][1]=(int)q[1]; }
        return srationals(p);
    }

    /** Best rational approximation with denominator <= maxDen (continued fractions + semiconvergent). */
    public static long[] rational(double value, long maxDen) {
        if (Double.isNaN(value) || Double.isInfinite(value)) throw new IllegalArgumentException("non-finite rational");
        boolean neg=value<0; double v=Math.abs(value);
        if(v==0) return new long[]{0,1};
        long p0=0,q0=1,p1=1,q1=0; double x=v;
        for(int i=0;i<64;i++) {
            double fl=Math.floor(x); if(fl>9e15) break; long a=(long)fl;
            if(a!=0 && q1>maxDen/a) break; long q2=q0+a*q1; if(q2>maxDen) break;
            long p2=p0+a*p1; p0=p1;q0=q1;p1=p2;q1=q2;
            double rem=x-fl; if(rem<1e-15) break; x=1.0/rem;
        }
        if(q1==0) return new long[]{neg?-1:1,1};
        long k=(maxDen-q0)/q1;
        double b1=(p0+k*p1)/(double)(q0+k*q1), b2=p1/(double)q1;
        long pn,qd;
        if(Math.abs(b2-v)<=Math.abs(b1-v)){pn=p1;qd=q1;}else{pn=p0+k*p1;qd=q0+k*q1;}
        return new long[]{neg?-pn:pn,qd};
    }

    private static void putShort(byte[] b,int o,int v){b[o]=(byte)v;b[o+1]=(byte)(v>>>8);}
    private static void putInt(byte[] b,int o,int v){b[o]=(byte)v;b[o+1]=(byte)(v>>>8);b[o+2]=(byte)(v>>>16);b[o+3]=(byte)(v>>>24);}
    private static byte[] textAscii(String s) {
        if(s==null||s.length()==0)return null;
        byte[] a=s.getBytes(StandardCharsets.UTF_8); byte[] b=new byte[a.length+1]; System.arraycopy(a,0,b,0,a.length); return b;
    }
    private static void putIntBE(byte[] b,int o,int v){b[o]=(byte)(v>>>24);b[o+1]=(byte)(v>>>16);b[o+2]=(byte)(v>>>8);b[o+3]=(byte)v;}
    /**
     * DNG 1.4 OpcodeList1 tag 0xC740: one optional FixBadPixelsList opcode (id 5).
     * All opcode-list integers are big-endian: count=1, opcode 5, version 1.3.0.0,
     * flags OPTIONAL=1, explicit data size, then BayerPhase/BadPointCount/BadRectCount=0
     * and the (row,col) LONG pairs. badPixelRowCol is a flattened row,col int array.
     */
    public static byte[] buildOpcodeList1(int[] points, int bayerPhase) throws IOException {
        if(points==null||points.length==0) return null;
        if((points.length&1)!=0||points.length>4000) throw new IOException("bad pixel count must be an even non-empty int row,col array");
        int n=points.length/2;
        for(int i=0;i<points.length;i++) if(points[i]<0) throw new IOException("negative bad pixel coordinate");
        int dataSize=(3+n*2)*4;
        byte[] out=new byte[4+16+dataSize];
        putIntBE(out,0,1);                 // number of opcodes
        putIntBE(out,4,5);                 // FixBadPixelsList
        out[8]=1; out[9]=3; out[10]=0; out[11]=0; // opcode version 1.3.0.0
        putIntBE(out,12,1);                // optional flag
        putIntBE(out,16,dataSize);
        putIntBE(out,20,bayerPhase);
        putIntBE(out,24,n);
        putIntBE(out,28,0);                // BadRectCount
        for(int i=0;i<n;i++){ putIntBE(out,32+i*8,points[i*2]); putIntBE(out,36+i*8,points[i*2+1]); }
        return out;
    }
    private static void sortEs(List<E> a){Collections.sort(a,new Comparator<E>(){public int compare(E x,E y){return x.tag-y.tag;}});}
    private static int ifdBytes(List<E> a){return 2+a.size()*12+4;}
    private static void writeIfd(byte[] all,int at,List<E> a) {
        putShort(all,at,(short)a.size()); int ep=at+2;
        for(E e:a){
            putShort(all,ep,e.tag); putShort(all,ep+2,e.type); putInt(all,ep+4,(int)e.count);
            if(e.data.length<=4)System.arraycopy(e.data,0,all,ep+8,e.data.length); else putInt(all,ep+8,e.offset);
            ep+=12;
        }
        putInt(all,ep,0);
        for(E e:a)if(e.data.length>4)System.arraycopy(e.data,0,all,e.offset,e.data.length);
    }
    private static E findE(List<E> a,int tag){for(E e:a)if(e.tag==tag)return e;return null;}

    /** DNG ProfileName for the built-in DNG-writable Looks; null for off/custom preview-only. */
    public static String lookProfileName(String look) {
        if ("bw_hc".equals(look)) return "Thyme108 High Contrast BW";
        if ("film_warm".equals(look)) return "Thyme108 Film Warm";
        if ("film_cool".equals(look)) return "Thyme108 Film Cool";
        if ("fade_matte".equals(look)) return "Thyme108 Fade Matte";
        if ("vivid".equals(look)) return "Thyme108 Vivid";
        if ("bw_gold".equals(look)) return "Thyme108 Black Gold";
        if ("jp_fresh".equals(look)) return "Thyme108 JP Fresh";
        if ("cinematic".equals(look)) return "Thyme108 Cinematic";
        return null;
    }

    /** Compact, explicit ProfileLookTableDims [HueDivs,SaturationDivs,ValueDivs]. */
    public static int[] builtinLookDims(String look) {
        return lookProfileName(look) == null ? null : new int[]{6,6,4};
    }

    /**
     * Smooth analytic HSV look intent on a 6x6x4 grid. DNG stores (HueShiftDeg, SatScale,
     * ValScale) per node with hue varying fastest, then saturation, then value. These tables
     * are a restrained metadata approximation of the GPU preview grade, not a pixel-exact
     * inverse of its color matrix. SatScale is exactly 0 for bw_hc.
     */
    public static float[] builtinLookData(String look) {
        if (lookProfileName(look) == null) return null;
        final int H=6,S=6,V=4;
        float[] out=new float[H*S*V*3];
        int p=0;
        for(int k=0;k<V;k++){
            double v=k/(double)(V-1);
            for(int j=0;j<S;j++){
                double s=j/(double)(S-1);
                for(int i=0;i<H;i++){
                    double h=i/(double)H, a=2.0*Math.PI*h;
                    double c=Math.cos(a), c2=Math.cos(2.0*a), sn=Math.sin(a);
                    double hs,ss,vs;
                    if("bw_hc".equals(look)){
                        hs=0.0; ss=0.0; vs=0.88+0.26*v;
                    } else if("film_warm".equals(look)){
                        hs=4.0*c+2.0*c2;
                        ss=1.0+0.10*c+0.025*(s-0.5);
                        vs=1.0+0.045*c+0.035*(v-0.5);
                    } else if("film_cool".equals(look)){
                        hs=-3.0*c+2.0*sn;
                        ss=1.0-0.07*c+0.03*(0.5-s);
                        vs=1.0-0.035*c+0.025*(v-0.5);
                    } else if ("vivid".equals(look)){
                        hs=1.5*sn;
                        ss=1.055+0.045*c;
                        vs=1.0+0.018*(v-0.5);
                    } else if ("bw_gold".equals(look)){
                        hs=14.0+4.0*c;
                        ss=0.10+0.08*(1.0-v);
                        vs=0.90+0.24*v;
                    } else if ("jp_fresh".equals(look)){
                        hs=2.0*sn;
                        ss=0.88+0.035*c+0.02*(0.5-s);
                        vs=1.025+0.035*v;
                    } else if ("cinematic".equals(look)){
                        hs=-8.0+5.0*c+2.0*sn;
                        ss=0.96+0.045*c+0.035*(s-0.5);
                        vs=1.0-0.025*(v-0.5)+0.02*c;
                    } else { // fade_matte: restrained desaturation and highlight roll-in; no additive black lift in multiplicative table
                        hs=0.0;
                        ss=0.78+0.035*(1.0-v)+0.02*(s-0.5);
                        vs=0.955+0.035*v;
                    }
                    hs=Math.max(-18.0,Math.min(18.0,hs));
                    ss=Math.max(0.0,Math.min(1.35,ss));
                    vs=Math.max(0.5,Math.min(1.35,vs));
                    out[p++]=(float)hs; out[p++]=(float)ss; out[p++]=(float)vs;
                }
            }
        }
        return out;
    }

    private static void validateLook(Metadata m) throws IOException {
        if(m.lookTableDims==null&&m.lookTableData==null)return;
        if(m.lookTableDims==null||m.lookTableDims.length!=3||m.lookTableData==null)throw new IOException("incomplete ProfileLookTable metadata");
        int h=m.lookTableDims[0],s=m.lookTableDims[1],v=m.lookTableDims[2];
        if(h<1||s<1||v<1||h>32||s>32||v>32)throw new IOException("invalid ProfileLookTableDims");
        long want=(long)h*s*v*3L;
        if(want!=m.lookTableData.length)throw new IOException("ProfileLookTableData count mismatch");
        if(m.lookTableEncoding!=0&&m.lookTableEncoding!=1)throw new IOException("invalid ProfileLookTableEncoding");
        for(float f:m.lookTableData)if(Float.isNaN(f)||Float.isInfinite(f))throw new IOException("non-finite ProfileLookTableData");
    }

    private static void addLookEntries(List<E> target, Metadata m) throws IOException {
        validateLook(m);
        if(m.lookTableDims==null)return;
        target.add(new E(0xC725,4,3,longs(m.lookTableDims[0],m.lookTableDims[1],m.lookTableDims[2])));
        target.add(new E(0xC726,11,m.lookTableData.length,floats(m.lookTableData)));
        target.add(new E(0xC7A4,4,1,longs(m.lookTableEncoding)));
    }
    /**
     * Shared ExifIFD for CFA OFF/SOF3 and LinearRaw. The camera exposure/ISO tags
     * are mirrored in ExifIFD (the standard location read by EXIF-aware tools)
     * while the legacy DNG IFD0 copies remain for existing DNG consumers.
     */
    private static List<E> exifEntries(Metadata m) throws IOException {
        List<E> exif=new ArrayList<E>();
        if(m.exposureNs<=0)throw new IOException("exposureNs <= 0");
        if(m.iso<=0||m.iso>65535)throw new IOException("ISO out of SHORT range: "+m.iso);
        exif.add(new E(33434,5,1,rationals(new long[]{m.exposureNs,1000000000L}))); // ExposureTime 0x829A
        if(m.fNumber>0)exif.add(new E(33437,5,1,rationals(rational(m.fNumber,1000L)))); // FNumber 0x829D
        exif.add(new E(34855,3,1,shorts(m.iso))); // ISOSpeedRatings 0x8827
        exif.add(new E(36864,7,4,new byte[]{'0','2','3','2'})); // ExifVersion
        if(m.userComment!=null&&m.userComment.length()>0){
            byte[] c=m.userComment.getBytes(StandardCharsets.US_ASCII); byte[] u=new byte[8+c.length];
            System.arraycopy(new byte[]{'A','S','C','I','I',0,0,0},0,u,0,8); System.arraycopy(c,0,u,8,c.length);
            exif.add(new E(37510,7,u.length,u)); // ExifIFD UserComment 0x9286
        }
        if(m.dateTime!=null&&m.dateTime.length()>0)exif.add(new E(36867,2,ascii(m.dateTime).length,ascii(m.dateTime)));
        if(m.focalLength>0)exif.add(new E(37386,5,1,rationals(rational(m.focalLength,1000L)))); // FocalLength 0x920A
        if(m.focalLength35mm>0)exif.add(new E(41989,3,1,shorts((int)Math.round(m.focalLength35mm))));
        sortEs(exif);
        return exif;
    }
    /** LinearRaw-only AsShotNeutral neutralisation, green remains exactly 1.0. */
    private static double[] linearAsShotNeutral(Metadata m) throws IOException {
        if(m.asShotNeutral==null||m.asShotNeutral.length!=3)throw new IOException("asShotNeutral needs 3 values");
        double g=m.asShotNeutral[1];
        if(!(g>0)||!Double.isFinite(g))throw new IOException("invalid AsShotNeutral green");
        // Calibrated on the binned LinearRaw output: darktable 5.6.2 dark-region
        // R/G .974, B/G .950 (G-M +1.58) -> neutral. Small R/B neutralisation;
        // G1/G2 hardware gains are already normalised by ThymeB2Bridge.metadata.
        double r=(m.asShotNeutral[0]/g)*0.9968;
        double b=(m.asShotNeutral[2]/g)*0.9945;
        if(!Double.isFinite(r)||!Double.isFinite(b)||r<0||b<0)throw new IOException("invalid AsShotNeutral");
        return new double[]{r,1.0,b};
    }
    private static List<E> gpsEntries(Metadata m) throws IOException {
        if(m.gpsLatitude==null||m.gpsLongitude==null)return null;
        double lat=m.gpsLatitude,lon=m.gpsLongitude;
        if(Double.isNaN(lat)||Double.isInfinite(lat)||lat<-90||lat>90||Double.isNaN(lon)||Double.isInfinite(lon)||lon<-180||lon>180)throw new IOException("invalid GPS coordinate");
        List<E> g=new ArrayList<E>();
        g.add(new E(0,1,4,new byte[]{2,3,0,0}));
        g.add(new E(1,2,2,ascii(lat<0?"S":"N")));
        long[][] la=new long[3][]; double a=Math.abs(lat); long d=(long)Math.floor(a); double mr=(a-d)*60; long mi=(long)Math.floor(mr); long[] sec=rational((mr-mi)*60,1000000L); la[0]=new long[]{d,1};la[1]=new long[]{mi,1};la[2]=sec;
        g.add(new E(2,5,3,rationals(la)));
        g.add(new E(3,2,2,ascii(lon<0?"W":"E")));
        long[][] lo=new long[3][]; double b=Math.abs(lon); d=(long)Math.floor(b); mr=(b-d)*60; mi=(long)Math.floor(mr); sec=rational((mr-mi)*60,1000000L); lo[0]=new long[]{d,1};lo[1]=new long[]{mi,1};lo[2]=sec;
        g.add(new E(4,5,3,rationals(lo)));
        if(m.gpsAltitude!=null&&!m.gpsAltitude.isNaN()&&!m.gpsAltitude.isInfinite()){
            boolean neg=m.gpsAltitude<0; g.add(new E(5,1,1,new byte[]{(byte)(neg?1:0)}));
            long[] alt=rational(Math.abs(m.gpsAltitude),1000L); g.add(new E(6,5,1,rationals(alt)));
        }
        sortEs(g); return g;
    }

    /** Adobe DNG-style reduced preview in IFD0 plus full raw CFA in SubIFD0. */
    private static byte[] packDual(Metadata m,List<E> rawInput,List<E> rawExif,List<E> gps) throws IOException {
        return packDual(m,rawInput,rawExif,gps,null,false);
    }

    /**
     * v1.2.0: optional tiled SOF3 offsets and strict mono color-metadata suppression. When
     * {@code sof3TileCounts} is non-null the raw SubIFD keeps TileOffsets/ByteCounts and the
     * offsets are rebased after the preview JPEG; {@code mono} omits ProfileName/Look/BaselineExposure
     * from the primary IFD0 as well as the raw SubIFD.
     */
    private static byte[] packDual(Metadata m,List<E> rawInput,List<E> rawExif,List<E> gps,
                                   long[] sof3TileCounts,boolean mono) throws IOException {
        List<E> raw=new ArrayList<E>();
        E artist=null,copyright=null;
        for(E e:rawInput){
            if(e.tag==315){artist=e;continue;} if(e.tag==33432){copyright=e;continue;} if(e.tag==34853)continue;
            // ExifIFD pointer belongs to the primary IFD0, not only the raw SubIFD.
            if(e.tag==34665)continue;
            // With a Look active, all four Adobe look/profile tags are emitted in root IFD0 only.
            if(m.lookTableDims!=null&&(e.tag==50936||e.tag==0xC725||e.tag==0xC726||e.tag==0xC7A4))continue;
            raw.add(e);
        }
        int pw=0,ph=0;
        try{java.io.ByteArrayInputStream bin=new java.io.ByteArrayInputStream(m.previewJpeg);java.io.DataInputStream din=new java.io.DataInputStream(bin);if(din.readUnsignedShort()!=0xFFD8)return null;while(true){int mk=din.readUnsignedByte();if(mk!=0xFF)continue;int c;do{c=din.readUnsignedByte();}while(c==0xFF);if(c==0xC0||c==0xC1||c==0xC2){din.readUnsignedShort();din.readUnsignedByte();ph=din.readUnsignedShort();pw=din.readUnsignedShort();break;}if(c==0xD8||c==0xD9||c==0x01||(c>=0xD0&&c<=0xD7))continue;int len=din.readUnsignedShort();if(len<2)break;din.skipBytes(len-2);}}catch(Throwable t){return null;}
        if(pw<=0||ph<=0||pw>4096||ph>4096)return null;
        List<E> p=new ArrayList<E>();
        p.add(new E(254,4,1,longs(1))); p.add(new E(256,4,1,longs(pw))); p.add(new E(257,4,1,longs(ph)));
        p.add(new E(258,3,1,shorts(8))); p.add(new E(259,3,1,shorts(7))); p.add(new E(262,3,1,shorts(6)));
        if(m.make!=null&&m.make.length()>0)p.add(new E(271,2,ascii(m.make).length,ascii(m.make)));
        if(m.model!=null&&m.model.length()>0)p.add(new E(272,2,ascii(m.model).length,ascii(m.model)));
        p.add(new E(273,4,1,longs(0))); p.add(new E(274,3,1,shorts(m.orientation)));
        p.add(new E(277,3,1,shorts(3))); p.add(new E(278,4,1,longs(ph))); p.add(new E(279,4,1,longs(m.previewJpeg.length)));
        p.add(new E(284,3,1,shorts(1))); p.add(new E(305,2,ascii(m.software).length,ascii(m.software)));
        if(m.dateTime!=null&&m.dateTime.length()>0)p.add(new E(306,2,ascii(m.dateTime).length,ascii(m.dateTime)));
        if(m.imageDescription!=null&&m.imageDescription.length()>0)p.add(new E(270,2,ascii(m.imageDescription).length,ascii(m.imageDescription)));
        if(artist!=null)p.add(new E(315,2,artist.count,artist.data.clone()));
        if(copyright!=null)p.add(new E(33432,2,copyright.count,copyright.data.clone()));
        p.add(new E(330,4,1,longs(0)));
        p.add(new E(50706,1,4,new byte[]{1,4,0,0})); p.add(new E(50707,1,4,new byte[]{1,3,0,0}));
        p.add(new E(50708,2,ascii(UNIQUE_MODEL).length,ascii(UNIQUE_MODEL)));
        if(!mono&&m.linearBaselineExposureEv!=0.0){
            if(!Double.isFinite(m.linearBaselineExposureEv)||m.linearBaselineExposureEv<-10.0||m.linearBaselineExposureEv>10.0)
                throw new IOException("invalid LinearRaw BaselineExposure "+m.linearBaselineExposureEv);
            int rootBeNum=(int)Math.round(m.linearBaselineExposureEv*100.0);
            // RawSpeed/darktable consume DNG exposure metadata from the primary IFD0 in dual-IFD files.
            p.add(new E(50730,10,1,srationals(new int[][]{{rootBeNum,100}})));
        }
        if(!mono&&m.profileName!=null&&m.profileName.length()>0)p.add(new E(50936,2,ascii(m.profileName).length,ascii(m.profileName)));
        if(!mono)addLookEntries(p,m);
        if(gps!=null&&!gps.isEmpty())p.add(new E(34853,4,1,longs(0)));
        if(rawExif!=null&&!rawExif.isEmpty())p.add(new E(34665,4,1,longs(0)));
        sortEs(p); sortEs(raw); if(!rawExif.isEmpty())sortEs(rawExif);
        int pos=8+ifdBytes(p);
        for(E e:p)if(e.data.length>4){pos=(pos+3)&~3;e.offset=pos;pos+=e.data.length;}
        int gpsOff=0;
        if(gps!=null&&!gps.isEmpty()){
            if((pos&1)!=0)pos++;gpsOff=pos;pos+=ifdBytes(gps);
            for(E e:gps)if(e.data.length>4){pos=(pos+3)&~3;e.offset=pos;pos+=e.data.length;}
            findE(p,34853).data=longs(gpsOff);
        }
        // Keep the RAW SubIFD 4-byte aligned for strict TIFF/DNG validators; preview length is independent.
        pos=(pos+3)&~3; int rawOff=pos; pos+=ifdBytes(raw); findE(p,330).data=longs(rawOff);
        for(E e:raw)if(e.data.length>4){pos=(pos+3)&~3;e.offset=pos;pos+=e.data.length;}
        int exifOff=0,exifEnd=pos;
        if(!rawExif.isEmpty()){
            pos=(pos+3)&~3;exifOff=pos;pos+=ifdBytes(rawExif);
            for(E e:rawExif)if(e.data.length>4){pos=(pos+3)&~3;e.offset=pos;pos+=e.data.length;}
            exifEnd=pos; E ex=findE(p,34665); if(ex!=null)ex.data=longs(exifOff);
        }
        int previewOff=(Math.max(pos,exifEnd)+15)&~15;
        int dataOffset=Math.max(928,(previewOff+m.previewJpeg.length+15)&~15);
        findE(p,273).data=longs(previewOff);
        E rawStrip=findE(raw,273); if(rawStrip!=null)rawStrip.data=longs(dataOffset);
        if(sof3TileCounts!=null){
            E tileOffsets=findE(raw,324),tileCounts=findE(raw,325);
            if(tileOffsets==null||tileCounts==null||tileCounts.count!=sof3TileCounts.length)
                throw new IOException("dual-IFD SOF3 tile table missing or mismatched");
            long[] toff=new long[sof3TileCounts.length]; long cur=dataOffset;
            for(int i=0;i<toff.length;i++){toff[i]=cur;cur+=sof3TileCounts[i];}
            tileOffsets.data=longs(toff); tileCounts.data=longs(sof3TileCounts);
        }
        byte[] all=new byte[dataOffset];
        all[0]='I';all[1]='I';all[2]=42;putInt(all,4,8);
        writeIfd(all,8,p); if(gpsOff>0)writeIfd(all,gpsOff,gps); writeIfd(all,rawOff,raw);
        if(exifOff>0)writeIfd(all,exifOff,rawExif);
        System.arraycopy(m.previewJpeg,0,all,previewOff,m.previewJpeg.length);
        return all;
    }

    /**
     * Build only the self-contained TIFF/DNG metadata prefix (all IFD/Exif values,
     * matrices, optional OpcodeList2 and BaselineExposure), with no RAW payload.
     * For uncompressed output StripOffsets points just past this returned prefix.
     */
    public static byte[] headerOnly(Metadata m) throws IOException {
        if(m==null) throw new IOException("null metadata");
        validateLook(m);
        if(m.iso<=0||m.iso>65535) throw new IOException("ISO out of SHORT range: "+m.iso);
        if(m.exposureNs<=0) throw new IOException("exposureNs <= 0");
        if(m.asShotNeutral==null||m.asShotNeutral.length!=3) throw new IOException("asShotNeutral needs 3 values");
        List<E> es=new ArrayList<E>();
        es.add(new E(254,4,1,longs(0))); // NewSubfileType
        es.add(new E(256,4,1,longs(WIDTH)));
        es.add(new E(257,4,1,longs(HEIGHT)));
        es.add(new E(258,3,1,shorts(16)));
        es.add(new E(259,3,1,shorts(1))); // uncompressed
        es.add(new E(262,3,1,shorts(32803))); // CFA
        es.add(new E(273,4,1,longs(0))); // StripOffsets patched below
        es.add(new E(274,3,1,shorts(m.orientation)));
        es.add(new E(277,3,1,shorts(1)));
        es.add(new E(278,4,1,longs(HEIGHT))); // one strip: RowsPerStrip=H
        es.add(new E(279,4,1,longs(RAW_BYTES)));
        es.add(new E(282,5,1,rationals(new long[]{1,1})));
        es.add(new E(283,5,1,rationals(new long[]{1,1})));
        es.add(new E(296,3,1,shorts(1)));
        es.add(new E(305,2,ascii(m.software).length,ascii(m.software)));
        if(m.make!=null&&m.make.length()>0) es.add(new E(271,2,ascii(m.make).length,ascii(m.make)));
        if(m.model!=null&&m.model.length()>0) es.add(new E(272,2,ascii(m.model).length,ascii(m.model)));
        if(m.dateTime!=null&&m.dateTime.length()>0) es.add(new E(306,2,ascii(m.dateTime).length,ascii(m.dateTime)));
        if(m.imageDescription!=null&&m.imageDescription.length()>0) es.add(new E(270,2,ascii(m.imageDescription).length,ascii(m.imageDescription)));
        es.add(new E(33421,3,2,shorts(2,2)));
        es.add(new E(33422,1,4,new byte[]{1,0,2,1})); // GRBG, never CFALayout
        es.add(new E(33434,5,1,rationals(new long[]{m.exposureNs,1000000000L})));
        es.add(new E(34855,3,1,shorts(m.iso)));
        es.add(new E(50706,1,4,new byte[]{1,4,0,0}));
        es.add(new E(50707,1,4,new byte[]{1,3,0,0}));
        es.add(new E(50708,2,ascii(UNIQUE_MODEL).length,ascii(UNIQUE_MODEL)));
        es.add(new E(50713,3,2,shorts(2,2)));
        es.add(new E(50714,4,4,longs(BLACK,BLACK,BLACK,BLACK)));
        es.add(new E(50717,4,1,longs(WHITE)));
        es.add(new E(50719,4,2,longs(0,0)));
        es.add(new E(50720,4,2,longs(WIDTH,HEIGHT)));
        // colorTransform1/2 and calibrationTransform1/2 from p1dumps/calibration_static.json.
        es.add(new E(50721,10,9,srationals(new int[][]{{94,128},{-16,128},{-11,128},{-35,128},{142,128},{18,128},{-2,128},{28,128},{52,128}})));
        es.add(new E(50722,10,9,srationals(new int[][]{{142,128},{-47,128},{0,128},{-47,128},{158,128},{61,128},{-1,128},{14,128},{98,128}})));
        es.add(new E(50723,10,9,srationals(new int[][]{{75,128},{0,128},{0,128},{0,128},{128,128},{0,128},{0,128},{0,128},{74,128}})));
        es.add(new E(50724,10,9,srationals(new int[][]{{128,128},{0,128},{0,128},{0,128},{128,128},{0,128},{0,128},{0,128},{128,128}})));
        long[][] asn=new long[3][];
        for(int i=0;i<3;i++){asn[i]=rational(m.asShotNeutral[i],100000); if(asn[i][0]<0) throw new IOException("negative AsShotNeutral");}
        es.add(new E(50728,5,3,rationals(asn)));
        int beNum=m.opcodeList2!=null ? (int)Math.round(m.lscBaselineExposureEv*100.0) : 0;
        es.add(new E(50730,10,1,srationals(new int[][]{{beNum,100}})));
        es.add(new E(50778,3,1,shorts(21))); // D65
        es.add(new E(50779,3,1,shorts(17))); // Standard Light A
        es.add(new E(50829,4,4,longs(0,0,HEIGHT,WIDTH)));
        if(m.defaultUserCrop!=null){
            int[] c=m.defaultUserCrop;
            if(c.length!=4||c[0]<0||c[1]<0||c[2]>HEIGHT||c[3]>WIDTH||c[0]>=c[2]||c[1]>=c[3])
                throw new IOException("invalid DefaultUserCrop pixel edges");
            // DNG DefaultUserCrop is RATIONAL[4] normalized [top,left,bottom,right] in stored RAW coordinates.
            es.add(new E(0xC7B5,5,4,rationals(new long[]{c[0],HEIGHT},new long[]{c[1],WIDTH},new long[]{c[2],HEIGHT},new long[]{c[3],WIDTH})));
        }
        if(m.forwardMatrix1!=null) es.add(new E(50964,10,9,matrixRationals(m.forwardMatrix1)));
        if(m.forwardMatrix2!=null) es.add(new E(50965,10,9,matrixRationals(m.forwardMatrix2)));
        if(m.profileName!=null&&m.profileName.length()>0) es.add(new E(50936,2,ascii(m.profileName).length,ascii(m.profileName)));
        addLookEntries(es,m);
        byte[] artistData=textAscii(m.artist), copyrightData=textAscii(m.copyright);
        if(artistData!=null) es.add(new E(315,2,artistData.length,artistData));
        if(copyrightData!=null) es.add(new E(33432,2,copyrightData.length,copyrightData));
        List<E> gps=gpsEntries(m);
        if(gps!=null) es.add(new E(34853,4,1,longs(0)));
        // Standard ExifIFD child (0x8769) is referenced from primary IFD0 in every path.
        List<E> exif=exifEntries(m);
        es.add(new E(34665,4,1,longs(0)));
        if(m.opcodeList2!=null && m.opcodeList2.length>0) es.add(new E(51009,1,m.opcodeList2.length,m.opcodeList2.clone()));
        if(m.badPixelRowCol!=null&&m.badPixelRowCol.length>0) { byte[] ol1=buildOpcodeList1(m.badPixelRowCol,m.badPixelBayerPhase); es.add(new E(0xC740,1,ol1.length,ol1)); }
        if(m.previewJpeg!=null&&m.previewJpeg.length>0){byte[] dual=packDual(m,es,exif,gps);if(dual!=null)return dual;}
        Collections.sort(es,new Comparator<E>(){public int compare(E a,E b){return a.tag-b.tag;}});
        int n=es.size(); int ifdEnd=8+2+n*12+4; int pos=ifdEnd;
        for(E e:es){int len=e.data.length;if(len>4){pos=(pos+3)&~3;e.offset=pos;pos+=len;}}
        int exifOffset=(pos+3)&~3;
        int exifEnd=exifOffset;
        if(!exif.isEmpty()){
            Collections.sort(exif,new Comparator<E>(){public int compare(E a,E b){return a.tag-b.tag;}});
            int ec=exif.size(); int ep=exifOffset+2+ec*12+4;
            for(E e:exif){int len=e.data.length;if(len>4){ep=(ep+3)&~3;e.offset=ep;ep+=len;}}
            exifEnd=ep;
            for(E e:es) if(e.tag==34665) e.data=longs(exifOffset);
        }
        int gpsOffset=0,gpsEnd=exifEnd;
        if(gps!=null&&!gps.isEmpty()){
            gpsOffset=(exifEnd+1)&~1; int gp=gpsOffset+ifdBytes(gps);
            for(E e:gps){int len=e.data.length;if(len>4){gp=(gp+3)&~3;e.offset=gp;gp+=len;}}
            gpsEnd=gp; for(E e:es)if(e.tag==34853)e.data=longs(gpsOffset);
        }
        int dataOffset=Math.max(928, (Math.max(exifEnd,gpsEnd)+15)&~15);
        for(E e:es) if(e.tag==273){e.data=longs(dataOffset);}
        ByteArrayOutputStream head=new ByteArrayOutputStream(dataOffset);
        head.write(new byte[]{'I','I',42,0,8,0,0,0});
        head.write(new byte[]{(byte)n,(byte)(n>>>8)});
        for(E e:es){
            byte[] ent=new byte[12]; putShort(ent,0,e.tag); putShort(ent,2,e.type); putInt(ent,4,(int)e.count);
            if(e.data.length<=4){System.arraycopy(e.data,0,ent,8,e.data.length);}
            else putInt(ent,8,e.offset);
            head.write(ent,0,12);
        }
        head.write(new byte[4]);
        byte[] hb=head.toByteArray(); byte[] all=new byte[dataOffset]; System.arraycopy(hb,0,all,0,hb.length);
        for(E e:es) if(e.data.length>4) System.arraycopy(e.data,0,all,e.offset,e.data.length);
        if(!exif.isEmpty()){
            int ec=exif.size(); putShort(all,exifOffset,ec);
            int ep=exifOffset+2;
            for(E e:exif){
                putShort(all,ep,e.tag); putShort(all,ep+2,e.type); putInt(all,ep+4,(int)e.count);
                if(e.data.length<=4) System.arraycopy(e.data,0,all,ep+8,e.data.length); else putInt(all,ep+8,e.offset);
                ep+=12;
            }
            putInt(all,ep,0);
            for(E e:exif) if(e.data.length>4) System.arraycopy(e.data,0,all,e.offset,e.data.length);
        }
        if(gpsOffset>0)writeIfd(all,gpsOffset,gps);
        return all;
    }

    /** Write only the small DNG metadata prefix, used as the SOF3 native encoder template. */
    public static int writeHeaderOnly(File outHeader, Metadata m) throws IOException {
        if(outHeader==null) throw new IOException("null header output");
        byte[] all=headerOnly(m);
        File parent=outHeader.getParentFile(); if(parent!=null&&!parent.exists())parent.mkdirs();
        if(outHeader.exists()&&!outHeader.delete()) throw new IOException("cannot replace "+outHeader);
        boolean ok=false; FileOutputStream out=null;
        try {
            out=new FileOutputStream(outHeader); out.write(all); out.flush(); out.getFD().sync(); ok=true;
            return all.length;
        } finally {
            if(out!=null)try{out.close();}catch(Throwable t){}
            if(!ok&&outHeader.exists())outHeader.delete();
        }
    }

    /**
     * v0.9.16 LinearRaw metadata prefix (chunky RGB16 uncompressed LinearRaw, Photometric 34892).
     * This is a separate writer branch: the legacy CFA path above remains byte-for-byte untouched.
     * Bayer-only tags and the 108MP GRBG OpcodeList2 GainMap are never emitted here.
     */
    public static byte[] linearHeaderOnly(Metadata m, int factor) throws IOException { return linearHeaderOnly(m, factor, null); }

    /** v0.9.27: optional 256x256 tiled RGB16 SOF3 header; pass tile byte counts from native encoder. */
    public static byte[] linearHeaderOnly(Metadata m, int factor, long[] sof3TileCounts) throws IOException {
        if(m==null) throw new IOException("null metadata");
        if(!(factor==2||factor==3)) throw new IOException("LinearRaw factor must be 2 or 3");
        validateLook(m);
        if(m.iso<=0||m.iso>65535) throw new IOException("ISO out of SHORT range: "+m.iso);
        if(m.exposureNs<=0) throw new IOException("exposureNs <= 0");
        double[] asShot=linearAsShotNeutral(m);
        int outW=ThymeLinearRaw.outputWidth(factor), outH=ThymeLinearRaw.outputHeight(factor);
        final int TS=256, tileCols=(outW+TS-1)/TS, tileRows=(outH+TS-1)/TS;
        final boolean sof3=sof3TileCounts!=null;
        long payload=ThymeLinearRaw.outputPayloadBytes(factor);
        if(sof3){
            if(sof3TileCounts.length!=tileCols*tileRows) throw new IOException("SOF3 tile count mismatch "+sof3TileCounts.length+" != "+(tileCols*tileRows));
            long sum=0; for(long c:sof3TileCounts){ if(c<=0||c>0x7fffffffL) throw new IOException("invalid SOF3 tile byte count "+c); sum+=c; }
            payload=sum;
        }
        int white=m.linearWhiteLevel;
        if(white<=0||white>65535) throw new IOException("invalid raw white level "+white);
        int k=ThymeLinearRaw.scaleK(white);
        int[] bl={m.linearBlackR,m.linearBlackG,m.linearBlackB};
        for(int v:bl) if(v<0||v>white) throw new IOException("invalid raw black level "+v+" white="+white);
        List<E> es=new ArrayList<E>();
        es.add(new E(254,4,1,longs(0))); // full-resolution LinearRaw
        es.add(new E(256,4,1,longs(outW)));
        es.add(new E(257,4,1,longs(outH)));
        es.add(new E(258,3,3,shorts(16,16,16)));
        es.add(new E(259,3,1,shorts(sof3?7:1))); // DNG Compression: 7=SOF3 lossless JPEG, 1=uncompressed
        es.add(new E(262,3,1,shorts(34892))); // LinearRaw, never CFA
        es.add(new E(274,3,1,shorts(m.orientation)));
        es.add(new E(277,3,1,shorts(3)));
        if(sof3){
            es.add(new E(322,4,1,longs(TS))); // TileWidth
            es.add(new E(323,4,1,longs(TS))); // TileLength
            es.add(new E(324,4,tileCols*tileRows,longs(new long[tileCols*tileRows]))); // TileOffsets
            es.add(new E(325,4,tileCols*tileRows,longs(new long[tileCols*tileRows]))); // TileByteCounts
        }else{
            es.add(new E(273,4,1,longs(0))); // StripOffsets patched below
            es.add(new E(278,4,1,longs(outH)));
            es.add(new E(279,4,1,longs(payload)));
        }
        es.add(new E(284,3,1,shorts(1))); // chunky
        es.add(new E(282,5,1,rationals(new long[]{1,1})));
        es.add(new E(283,5,1,rationals(new long[]{1,1})));
        es.add(new E(296,3,1,shorts(1)));
        es.add(new E(305,2,ascii(m.software).length,ascii(m.software)));
        if(m.make!=null&&m.make.length()>0) es.add(new E(271,2,ascii(m.make).length,ascii(m.make)));
        if(m.model!=null&&m.model.length()>0) es.add(new E(272,2,ascii(m.model).length,ascii(m.model)));
        if(m.dateTime!=null&&m.dateTime.length()>0) es.add(new E(306,2,ascii(m.dateTime).length,ascii(m.dateTime)));
        if(m.imageDescription!=null&&m.imageDescription.length()>0) es.add(new E(270,2,ascii(m.imageDescription).length,ascii(m.imageDescription)));
        es.add(new E(33434,5,1,rationals(new long[]{m.exposureNs,1000000000L})));
        es.add(new E(34855,3,1,shorts(m.iso)));
        es.add(new E(50706,1,4,new byte[]{1,4,0,0}));
        es.add(new E(50707,1,4,new byte[]{1,3,0,0}));
        es.add(new E(50708,2,ascii(UNIQUE_MODEL).length,ascii(UNIQUE_MODEL)));
        es.add(new E(50713,3,2,shorts(1,1)));
        // Native output has the pedestal baked out: (raw-black)*k. darktable 5.6.2 /
        // RawSpeed refuses DNG BlackLevel when SamplesPerPixel != 1 (rawspeed #215), so
        // nonzero tags here would render a strong magenta cast in that decoder.
        // Record the already-subtracted representation truthfully: BlackLevel=0 and
        // reduced signal WhiteLevel=(white-black_c)*k. Hardware gains remain AsShotNeutral.
        long[] storedWhite={ (long)(white-bl[0])*k, (long)(white-bl[1])*k, (long)(white-bl[2])*k };
        for(long sw:storedWhite) if(sw<=0||sw>65535) throw new IOException("invalid reduced LinearRaw white level "+sw);
        es.add(new E(50714,4,3,longs(0,0,0)));
        es.add(new E(50717,4,3,longs(storedWhite)));
        es.add(new E(50719,4,2,longs(0,0)));
        es.add(new E(50720,4,2,longs(outW,outH)));
        // Camera0 static calibration: ColorMatrix1/2, CameraCalibration1/2, AsShotNeutral.
        es.add(new E(50721,10,9,srationals(new int[][]{{94,128},{-16,128},{-11,128},{-35,128},{142,128},{18,128},{-2,128},{28,128},{52,128}})));
        es.add(new E(50722,10,9,srationals(new int[][]{{142,128},{-47,128},{0,128},{-47,128},{158,128},{61,128},{-1,128},{14,128},{98,128}})));
        es.add(new E(50723,10,9,srationals(new int[][]{{75,128},{0,128},{0,128},{0,128},{128,128},{0,128},{0,128},{0,128},{74,128}})));
        es.add(new E(50724,10,9,srationals(new int[][]{{128,128},{0,128},{0,128},{0,128},{128,128},{0,128},{0,128},{0,128},{128,128}})));
        long[][] asn=new long[3][];
        for(int i=0;i<3;i++){asn[i]=rational(asShot[i],100000); if(asn[i][0]<0) throw new IOException("negative AsShotNeutral");}
        es.add(new E(50728,5,3,rationals(asn)));
        es.add(new E(50778,3,1,shorts(21)));
        es.add(new E(50779,3,1,shorts(17)));
        es.add(new E(50829,4,4,longs(0,0,outH,outW)));
        if(m.defaultUserCrop!=null){
            int[] c=m.defaultUserCrop;
            if(c.length!=4||c[0]<0||c[1]<0||c[2]>HEIGHT||c[3]>WIDTH||c[0]>=c[2]||c[1]>=c[3])
                throw new IOException("invalid DefaultUserCrop pixel edges");
            // Preserve the original composition normalized [top,left,bottom,right], independent of bin factor.
            es.add(new E(0xC7B5,5,4,rationals(new long[]{c[0],HEIGHT},new long[]{c[1],WIDTH},new long[]{c[2],HEIGHT},new long[]{c[3],WIDTH})));
        }
        if(m.forwardMatrix1!=null) es.add(new E(50964,10,9,matrixRationals(m.forwardMatrix1)));
        if(m.forwardMatrix2!=null) es.add(new E(50965,10,9,matrixRationals(m.forwardMatrix2)));
        if(m.linearBaselineExposureEv!=0.0){
            if(!Double.isFinite(m.linearBaselineExposureEv)||m.linearBaselineExposureEv<-10.0||m.linearBaselineExposureEv>10.0)
                throw new IOException("invalid LinearRaw BaselineExposure "+m.linearBaselineExposureEv);
            int linBeNum=(int)Math.round(m.linearBaselineExposureEv*100.0);
            es.add(new E(50730,10,1,srationals(new int[][]{{linBeNum,100}})));
        }
        if(m.profileName!=null&&m.profileName.length()>0) es.add(new E(50936,2,ascii(m.profileName).length,ascii(m.profileName)));
        addLookEntries(es,m);
        byte[] artistData=textAscii(m.artist), copyrightData=textAscii(m.copyright);
        if(artistData!=null) es.add(new E(315,2,artistData.length,artistData));
        if(copyrightData!=null) es.add(new E(33432,2,copyrightData.length,copyrightData));
        List<E> gps=gpsEntries(m);
        if(gps!=null) es.add(new E(34853,4,1,longs(0)));
        List<E> exif=exifEntries(m);
        es.add(new E(34665,4,1,longs(0)));
        if(m.badPixelRowCol!=null&&m.badPixelRowCol.length>0) { byte[] ol1=buildOpcodeList1(m.badPixelRowCol,m.badPixelBayerPhase); es.add(new E(0xC740,1,ol1.length,ol1)); }
        // Deliberately no OpcodeList2 (Bayer GRBG GainMap is not valid for RGB LinearRaw) and no CFA tags.
        if(m.previewJpeg!=null&&m.previewJpeg.length>0){byte[] dual=packDual(m,es,exif,gps);if(dual!=null)return dual;}
        sortEs(es);
        int n=es.size(), ifdEnd=8+2+n*12+4, pos=ifdEnd;
        for(E e:es){if(e.data.length>4){pos=(pos+3)&~3;e.offset=pos;pos+=e.data.length;}}
        int exifOffset=(pos+3)&~3, exifEnd=exifOffset;
        if(!exif.isEmpty()){
            sortEs(exif);
            int ep=exifOffset+2+exif.size()*12+4;
            for(E e:exif){if(e.data.length>4){ep=(ep+3)&~3;e.offset=ep;ep+=e.data.length;}}
            exifEnd=ep;
            for(E e:es)if(e.tag==34665)e.data=longs(exifOffset);
        }
        int gpsOffset=0,gpsEnd=exifEnd;
        if(gps!=null&&!gps.isEmpty()){
            gpsOffset=(exifEnd+1)&~1;
            int gp=gpsOffset+ifdBytes(gps);
            for(E e:gps){if(e.data.length>4){gp=(gp+3)&~3;e.offset=gp;gp+=e.data.length;}}
            gpsEnd=gp;
            for(E e:es)if(e.tag==34853)e.data=longs(gpsOffset);
        }
        int dataOffset=Math.max(928,(Math.max(exifEnd,gpsEnd)+15)&~15);
        if(sof3){
            long[] toff=new long[tileCols*tileRows]; long cur=dataOffset;
            for(int i=0;i<toff.length;i++){ toff[i]=cur; cur+=sof3TileCounts[i]; }
            findE(es,324).data=longs(toff); findE(es,325).data=longs(sof3TileCounts);
        }else for(E e:es)if(e.tag==273)e.data=longs(dataOffset);
        byte[] all=new byte[dataOffset];
        all[0]='I';all[1]='I';all[2]=42;putInt(all,4,8);
        writeIfd(all,8,es);
        if(!exif.isEmpty())writeIfd(all,exifOffset,exif);
        if(gpsOffset>0)writeIfd(all,gpsOffset,gps);
        return all;
    }

    /** Write the LinearRaw metadata prefix for native finalizeToFile. */
    public static int writeLinearHeaderOnly(File outHeader, Metadata m, int factor) throws IOException {
        if(outHeader==null) throw new IOException("null header output");
        byte[] all=linearHeaderOnly(m,factor);
        File parent=outHeader.getParentFile(); if(parent!=null&&!parent.exists())parent.mkdirs();
        if(outHeader.exists()&&!outHeader.delete()) throw new IOException("cannot replace "+outHeader);
        boolean ok=false; FileOutputStream out=null;
        try {
            out=new FileOutputStream(outHeader); out.write(all); out.flush(); out.getFD().sync(); ok=true;
            return all.length;
        } finally {
            if(out!=null)try{out.close();}catch(Throwable t){}
            if(!ok&&outHeader.exists())outHeader.delete();
        }
    }

    public static int writeLinearHeaderOnly(File outHeader, Metadata m, int factor, long[] sof3TileCounts) throws IOException {
        byte[] all=linearHeaderOnly(m,factor,sof3TileCounts);
        File parent=outHeader.getParentFile(); if(parent!=null&&!parent.exists())parent.mkdirs();
        if(outHeader.exists()&&!outHeader.delete()) throw new IOException("cannot replace "+outHeader);
        boolean ok=false; FileOutputStream out=null;
        try { out=new FileOutputStream(outHeader); out.write(all); out.flush(); out.getFD().sync(); ok=true; return all.length; }
        finally { if(out!=null)try{out.close();}catch(Throwable t){} if(!ok&&outHeader.exists())outHeader.delete(); }
    }

    /**
     * v1.2.0 mono108: strict single-channel 16-bit LinearRaw DNG metadata. Full 12032x9024
     * frame, SamplesPerPixel=1, Photometric=34892, BlackLevel scalar 0, WhiteLevel scalar
     * m.linearMonoWhiteLevel. No CFA tags, OpcodeList2, ColorMatrix/ForwardMatrix,
     * AsShotNeutral, ProfileName, ProfileLookTable or BaselineExposure are emitted. EXIF,
     * Artist/Copyright, GPS, Orientation, DefaultCrop* and optional DefaultUserCrop remain.
     * Optional 256x256 one-channel SOF3 tiles use row-major TileOffsets/ByteCounts; a dual-IFD
     * IFD0 preview JPEG is supported for both uncompressed and tiled output.
     */
    public static byte[] monoLinearHeaderOnly(Metadata m) throws IOException { return monoLinearHeaderOnly(m,null); }

    public static byte[] monoLinearHeaderOnly(Metadata m, long[] sof3TileCounts) throws IOException {
        if(m==null) throw new IOException("null metadata");
        if(m.iso<=0||m.iso>65535) throw new IOException("ISO out of SHORT range: "+m.iso);
        if(m.exposureNs<=0) throw new IOException("exposureNs <= 0");
        final int outW=WIDTH,outH=HEIGHT,TS=256;
        final int tileCols=(outW+TS-1)/TS,tileRows=(outH+TS-1)/TS;
        final boolean sof3=sof3TileCounts!=null;
        long payload=RAW_BYTES;
        if(sof3){
            if(sof3TileCounts.length!=tileCols*tileRows) throw new IOException("SOF3 mono tile count mismatch "+sof3TileCounts.length+" != "+(tileCols*tileRows));
            long sum=0; for(long c:sof3TileCounts){ if(c<=0||c>0x7fffffffL) throw new IOException("invalid SOF3 mono tile byte count "+c); sum+=c; }
            payload=sum;
        }
        int white=m.linearWhiteLevel;
        if(white<=0||white>65535) throw new IOException("invalid raw white level "+white);
        int k=ThymeLinearRaw.scaleK(white);
        int scaledWhite=m.linearMonoWhiteLevel;
        if(scaledWhite<=0||scaledWhite>65535||(long)scaledWhite>(long)white*k)
            throw new IOException("invalid mono scaled white level "+scaledWhite+" k="+k+" white="+white);
        List<E> es=new ArrayList<E>();
        es.add(new E(254,4,1,longs(0))); // full-resolution single-channel LinearRaw
        es.add(new E(256,4,1,longs(outW)));
        es.add(new E(257,4,1,longs(outH)));
        es.add(new E(258,3,1,shorts(16))); // BitsPerSample scalar, one sample
        es.add(new E(259,3,1,shorts(sof3?7:1))); // uncompressed or lossless SOF3
        es.add(new E(262,3,1,shorts(34892))); // LinearRaw; never CFA
        es.add(new E(274,3,1,shorts(m.orientation)));
        es.add(new E(277,3,1,shorts(1))); // SamplesPerPixel=1
        if(sof3){
            es.add(new E(322,4,1,longs(TS))); // TileWidth
            es.add(new E(323,4,1,longs(TS))); // TileLength
            es.add(new E(324,4,tileCols*tileRows,longs(new long[tileCols*tileRows])));
            es.add(new E(325,4,tileCols*tileRows,longs(new long[tileCols*tileRows])));
        }else{
            es.add(new E(273,4,1,longs(0))); // StripOffsets patched below
            es.add(new E(278,4,1,longs(outH)));
            es.add(new E(279,4,1,longs(payload)));
        }
        es.add(new E(284,3,1,shorts(1))); // chunky; one component
        es.add(new E(282,5,1,rationals(new long[]{1,1})));
        es.add(new E(283,5,1,rationals(new long[]{1,1})));
        es.add(new E(296,3,1,shorts(1)));
        es.add(new E(305,2,ascii(m.software).length,ascii(m.software)));
        if(m.make!=null&&m.make.length()>0) es.add(new E(271,2,ascii(m.make).length,ascii(m.make)));
        if(m.model!=null&&m.model.length()>0) es.add(new E(272,2,ascii(m.model).length,ascii(m.model)));
        if(m.dateTime!=null&&m.dateTime.length()>0) es.add(new E(306,2,ascii(m.dateTime).length,ascii(m.dateTime)));
        if(m.imageDescription!=null&&m.imageDescription.length()>0) es.add(new E(270,2,ascii(m.imageDescription).length,ascii(m.imageDescription)));
        es.add(new E(33434,5,1,rationals(new long[]{m.exposureNs,1000000000L})));
        es.add(new E(34855,3,1,shorts(m.iso)));
        es.add(new E(50706,1,4,new byte[]{1,4,0,0}));
        es.add(new E(50707,1,4,new byte[]{1,3,0,0}));
        es.add(new E(50708,2,ascii(UNIQUE_MODEL).length,ascii(UNIQUE_MODEL)));
        es.add(new E(50714,4,1,longs(0))); // BlackLevel scalar LONG 0 (pedestal already removed)
        es.add(new E(50717,4,1,longs(scaledWhite))); // WhiteLevel scalar LONG
        es.add(new E(50719,4,2,longs(0,0)));
        es.add(new E(50720,4,2,longs(outW,outH)));
        if(m.defaultUserCrop!=null){
            int[] c=m.defaultUserCrop;
            if(c.length!=4||c[0]<0||c[1]<0||c[2]>HEIGHT||c[3]>WIDTH||c[0]>=c[2]||c[1]>=c[3])
                throw new IOException("invalid DefaultUserCrop pixel edges");
            es.add(new E(0xC7B5,5,4,rationals(new long[]{c[0],HEIGHT},new long[]{c[1],WIDTH},new long[]{c[2],HEIGHT},new long[]{c[3],WIDTH})));
        }
        byte[] artistData=textAscii(m.artist), copyrightData=textAscii(m.copyright);
        if(artistData!=null) es.add(new E(315,2,artistData.length,artistData));
        if(copyrightData!=null) es.add(new E(33432,2,copyrightData.length,copyrightData));
        List<E> gps=gpsEntries(m);
        if(gps!=null) es.add(new E(34853,4,1,longs(0)));
        List<E> exif=exifEntries(m);
        es.add(new E(34665,4,1,longs(0)));
        // Deliberately absent: CFARepeatPatternDim/CFAPattern/CFAPlaneColor/CFALayout,
        // OpcodeList1/2, ColorMatrix1/2, ForwardMatrix1/2, AsShotNeutral, calibration
        // illuminants, ProfileName and ProfileLookTable. This is a linear monochrome image.
        if(m.previewJpeg!=null&&m.previewJpeg.length>0){
            byte[] dual=packDual(m,es,exif,gps,sof3?sof3TileCounts:null,true);
            if(dual!=null)return dual;
        }
        sortEs(es);
        int n=es.size(),ifdEnd=8+2+n*12+4,pos=ifdEnd;
        for(E e:es){if(e.data.length>4){pos=(pos+3)&~3;e.offset=pos;pos+=e.data.length;}}
        int exifOffset=(pos+3)&~3,exifEnd=exifOffset;
        if(!exif.isEmpty()){
            sortEs(exif);
            int ep=exifOffset+2+exif.size()*12+4;
            for(E e:exif){if(e.data.length>4){ep=(ep+3)&~3;e.offset=ep;ep+=e.data.length;}}
            exifEnd=ep;
            for(E e:es)if(e.tag==34665)e.data=longs(exifOffset);
        }
        int gpsOffset=0,gpsEnd=exifEnd;
        if(gps!=null&&!gps.isEmpty()){
            gpsOffset=(exifEnd+1)&~1;
            int gp=gpsOffset+ifdBytes(gps);
            for(E e:gps){if(e.data.length>4){gp=(gp+3)&~3;e.offset=gp;gp+=e.data.length;}}
            gpsEnd=gp;
            for(E e:es)if(e.tag==34853)e.data=longs(gpsOffset);
        }
        int dataOffset=Math.max(928,(Math.max(exifEnd,gpsEnd)+15)&~15);
        if(sof3){
            long[] toff=new long[tileCols*tileRows]; long cur=dataOffset;
            for(int i=0;i<toff.length;i++){toff[i]=cur;cur+=sof3TileCounts[i];}
            findE(es,324).data=longs(toff); findE(es,325).data=longs(sof3TileCounts);
        }else for(E e:es)if(e.tag==273)e.data=longs(dataOffset);
        byte[] all=new byte[dataOffset];
        all[0]='I';all[1]='I';all[2]=42;putInt(all,4,8);
        writeIfd(all,8,es);
        if(!exif.isEmpty())writeIfd(all,exifOffset,exif);
        if(gpsOffset>0)writeIfd(all,gpsOffset,gps);
        return all;
    }

    public static int writeMonoLinearHeaderOnly(File outHeader, Metadata m) throws IOException {
        return writeMonoLinearHeaderOnly(outHeader,m,null);
    }

    public static int writeMonoLinearHeaderOnly(File outHeader, Metadata m, long[] sof3TileCounts) throws IOException {
        if(outHeader==null) throw new IOException("null header output");
        byte[] all=monoLinearHeaderOnly(m,sof3TileCounts);
        File parent=outHeader.getParentFile(); if(parent!=null&&!parent.exists())parent.mkdirs();
        if(outHeader.exists()&&!outHeader.delete()) throw new IOException("cannot replace "+outHeader);
        boolean ok=false; FileOutputStream out=null;
        try { out=new FileOutputStream(outHeader); out.write(all); out.flush(); out.getFD().sync(); ok=true; return all.length; }
        finally { if(out!=null)try{out.close();}catch(Throwable t){} if(!ok&&outHeader.exists())outHeader.delete(); }
    }

    public static void write(File rawLe, File outDng, Metadata m) throws IOException {
        if(rawLe==null||outDng==null||m==null) throw new IOException("null argument");
        if(rawLe.length()!=RAW_BYTES) throw new IOException("raw size " + rawLe.length() + " != " + RAW_BYTES);
        byte[] all=headerOnly(m);
        File parent=outDng.getParentFile(); if(parent!=null&&!parent.exists())parent.mkdirs();
        if(outDng.exists()&&!outDng.delete()) throw new IOException("cannot replace "+outDng);
        boolean ok=false; FileInputStream in=null; FileOutputStream out=null;
        try{
            in=new FileInputStream(rawLe); out=new FileOutputStream(outDng);
            out.write(all);
            byte[] buf=new byte[1<<20]; long total=0; int r;
            while((r=in.read(buf))>0){out.write(buf,0,r);total+=r;}
            if(total!=RAW_BYTES) throw new IOException("raw short read "+total+" != "+RAW_BYTES);
            out.flush(); out.getFD().sync(); ok=true;
        } finally {
            if(in!=null)try{in.close();}catch(Throwable t){}
            if(out!=null)try{out.close();}catch(Throwable t){}
            if(!ok&&outDng.exists())outDng.delete();
        }
    }
}
