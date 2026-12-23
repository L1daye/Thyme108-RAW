package app.camprobe;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.view.animation.LinearInterpolator;

/**
 * v0.9.17..v0.9.20 cold-start wordmark: the original 42sp italic serif "Thyme" is revealed
 * by a round-brush mask written in natural glyph order. v0.9.19 introduced the
 * curvature-coupled equal-arc time LUTs, asymmetric pen-role easing and graded lifts.
 * v0.9.20 keeps all 13 glyph paths, brush diameters, curvature weights and pen curves
 * unchanged, tightens three lifts and replaces the old dark underlay with an in-layer
 * SRC_ATOP #1B1B1D ink inversion clipped by the real shutter circle while flying.
 */
public final class ThymeSplashWordmarkView extends View {
    public interface WritingListener {
        void onWritingStart(long realtimeMs, long plannedDurationMs);
        void onWritingProgress(long realtimeMs, float progress);
        void onWritingComplete(long realtimeMs, long writeMs);
    }

    private static final String WORD = "Thyme";
    private static final int TEXT_COLOR = 0xFFF5F5F7;
    private static final float GLOW_RADIUS_DP = 6f;
    private static final int GLOW_COLOR = 0x66F5F5F7;
    private static final float TEXT_SIZE_SP = 42f;
    private static final float LETTER_SPACING_EM = 0.06f;
    private static final float REFERENCE_TEXT_PX = 115.5f;
    private static final long WRITE_TOTAL_MS = 2200L;
    private static final float CRISP_CUTOVER = 0.96f;
    public static final float OVERFLOW_X_DP = 20f;
    public static final float OVERFLOW_Y_DP = 10f;
    // v0.9.20: no underlay, no drop shadow. The revealed white glyph layer is recoloured
    // in place by a #1B1B1D oval using SRC_ATOP. The oval is the inverse-mapped image of
    // the real window-space shutter circle, so non-uniform flight scaleX/scaleY cannot
    // turn it into a wrongly flattened circle in window space. Everything is preallocated.
    private static final int RING_INVERT_COLOR = Color.parseColor("#1B1B1D");

    // v0.9.19 motion model. Each stroke gets 96 equal-arc tangent samples. The smoothed
    // absolute turn per sample (radians, saturated at CURVATURE_FULL_TURN_RAD) is the
    // dimensionless curvature in dw = ds * (1 + alpha * curvature)^beta. Inverting the
    // cumulative weights gives a strictly monotone local-time -> normalized-distance LUT.
    // A prebuilt cubic-bezier PathInterpolator per stroke supplies the asymmetric attack,
    // momentum and settle; onDraw performs only array lookups and PathMeasure.getSegment.
    private static final int KIN_SAMPLES = 96;
    private static final float CURVATURE_ALPHA = 4.2f;
    private static final float CURVATURE_BETA = 0.76f;
    private static final float CURVATURE_FULL_TURN_RAD = 0.25f;
    private static final int CURVATURE_SMOOTH_PASSES = 8;
    private static final int WEIGHT_SMOOTH_PASSES = 6;
    private static final String KIN_TAG = "ThymeSplashKin";

    // Per-glyph normalized [u,v] knots. u=0..1 spans that glyph's real ink left..right,
    // v=0..1 spans its real ink top..bottom. Values were planned from the device's
    // NotoSerif-Italic outlines and validated against the actual Android Paint bounds.
    private static final float[][] KNOTS = {
        // T: top bar (left serif -> top -> right hanging serif)
        {.052f,.185f, .061f,.145f, .078f,.090f, .105f,.042f, .160f,.034f, .350f,.033f, .650f,.033f, .870f,.033f, .910f,.036f, .934f,.075f, .932f,.120f, .920f,.185f},
        // T: slanted stem, top -> bottom
        {.511f,.070f, .301f,.925f},
        // T: bottom serif, left -> right
        {.075f,.965f, .300f,.966f, .510f,.965f},
        // h: stem with entry serif, top -> bottom
        {.078f,.032f, .200f,.031f, .340f,.032f, .372f,.047f, .359f,.088f, .347f,.108f, .289f,.300f, .231f,.500f, .171f,.700f, .113f,.900f, .095f,.945f},
        // h: arch and right leg with exit hook
        {.268f,.523f, .305f,.506f, .350f,.482f, .400f,.437f, .450f,.395f, .500f,.362f, .550f,.341f, .600f,.326f, .650f,.321f, .700f,.329f, .745f,.326f, .775f,.315f, .795f,.345f, .793f,.380f, .7895f,.400f, .794f,.450f, .7845f,.500f, .7705f,.550f, .7545f,.600f, .7385f,.650f, .7245f,.700f, .7085f,.750f, .6965f,.800f, .692f,.850f, .695f,.895f, .708f,.935f, .745f,.958f, .820f,.945f, .900f,.918f, .965f,.890f},
        // y: left diagonal, upper-left -> junction
        {.285f,.048f, .350f,.045f, .430f,.052f, .440f,.080f, .430f,.100f, .451f,.150f, .466f,.200f, .485f,.250f, .502f,.300f, .519f,.350f, .536f,.400f, .553f,.450f, .570f,.500f, .584f,.550f, .605f,.600f, .615f,.620f},
        // y: right sweep through the junction and long descender hook
        {.893f,.052f, .897f,.075f, .915f,.105f, .925f,.150f, .924f,.200f, .911f,.250f, .890f,.300f, .8655f,.350f, .839f,.400f, .8085f,.450f, .7745f,.500f, .7385f,.550f, .700f,.602f, .650f,.620f, .617f,.700f, .570f,.750f, .519f,.800f, .462f,.850f, .400f,.8945f, .350f,.9185f, .300f,.938f, .250f,.9505f, .200f,.9585f, .150f,.962f, .100f,.961f, .050f,.952f, .025f,.950f, .010f,.960f},
        // m: left stem with entry serif
        {.055f,.035f, .120f,.028f, .190f,.032f, .225f,.047f, .205f,.090f, .178f,.140f, .167f,.180f, .1625f,.220f, .153f,.300f, .1435f,.400f, .124f,.500f, .109f,.600f, .0955f,.700f, .0805f,.800f, .067f,.900f, .060f,.945f},
        // m: first arch and middle stem
        {.200f,.265f, .235f,.235f, .265f,.200f, .300f,.144f, .350f,.088f, .400f,.062f, .445f,.055f, .485f,.070f, .505f,.105f, .5075f,.150f, .5135f,.200f, .512f,.270f, .5065f,.350f, .4985f,.400f, .488f,.450f, .479f,.500f, .464f,.600f, .452f,.700f, .442f,.800f, .4315f,.900f, .4285f,.952f},
        // m: second arch, right stem and exit hook
        {.515f,.270f, .570f,.235f, .624f,.200f, .6555f,.150f, .700f,.095f, .750f,.0635f, .790f,.050f, .825f,.060f, .855f,.085f, .868f,.130f, .8685f,.200f, .867f,.250f, .861f,.300f, .855f,.350f, .8475f,.400f, .8405f,.450f, .833f,.500f, .8255f,.550f, .818f,.600f, .812f,.650f, .806f,.700f, .8015f,.750f, .8015f,.820f, .805f,.880f, .820f,.925f, .850f,.945f, .900f,.9365f, .950f,.9095f, .985f,.892f},
        // e: crossbar, left -> right
        {.100f,.540f, .160f,.535f, .220f,.527f, .280f,.526f, .330f,.527f, .380f,.524f, .430f,.520f, .480f,.511f, .530f,.498f, .580f,.485f, .630f,.466f, .675f,.443f, .710f,.425f},
        // e: right side -> top -> left side, counter-clockwise
        {.700f,.440f, .735f,.418f, .765f,.398f, .795f,.370f, .8175f,.350f, .837f,.325f, .8525f,.300f, .865f,.275f, .8725f,.250f, .876f,.225f, .8755f,.200f, .873f,.175f, .867f,.150f, .852f,.125f, .8325f,.100f, .800f,.078f, .765f,.062f, .720f,.052f, .680f,.048f, .640f,.050f, .600f,.060f, .560f,.073f, .520f,.085f, .480f,.097f, .425f,.105f, .390f,.125f, .353f,.150f, .322f,.175f, .298f,.200f, .276f,.225f, .2575f,.250f, .240f,.275f, .2225f,.300f, .207f,.325f, .1935f,.350f, .181f,.375f, .1705f,.400f, .160f,.425f, .1505f,.450f, .142f,.475f, .134f,.500f, .126f,.525f, .118f,.555f},
        // e: lower-left bowl -> bottom -> rising tail at right
        {.118f,.555f, .118f,.600f, .118f,.650f, .121f,.700f, .128f,.735f, .136f,.755f, .146f,.775f, .162f,.790f, .180f,.820f, .203f,.850f, .243f,.885f, .284f,.908f, .325f,.923f, .365f,.935f, .406f,.939f, .446f,.941f, .487f,.941f, .528f,.939f, .568f,.935f, .609f,.930f, .649f,.919f, .690f,.905f, .730f,.887f, .771f,.860f, .812f,.823f, .842f,.795f, .858f,.780f}
    };

    // Round-brush diameters at the 42sp / 440dpi reference, then scaled by actual textSize.
    private static final float[] BRUSH_DIAMETER_PX = {
        13.0f, 13.8f, 10.2f, 14.2f, 12.6f, 12.2f, 14.5f,
        13.2f, 13.6f, 13.6f, 13.4f, 13.0f, 12.6f
    };
    // v0.9.20 natural pen order (same 13 strokes, same DURATION_MS and pen curves):
    // T bar/stem/serif, h stem/arch, y left/right, m stem/arch/arch, e bar/upper/bowl.
    // Wall-clock budgets at wordmarkStart (real ms after animator-scale normalization):
    // T=394ms (incl. 30+24ms lifts), T->h=90ms, h+y=637ms (incl. 30ms h lift,
    // 50ms h->y, 32ms y lift), y->m=70ms, m=422ms (24+26ms lifts), m->e=40ms,
    // e=370ms (16+24ms lifts). Last ink ends at +2011ms (p=.914091); .96 crisp
    // cutover stays at +2112ms and the 2200ms animator completes after the crisp hold.
    private static final long[] DURATION_MS = {
        118L, 173L, 49L, 118L, 139L, 78L, 190L,
        98L, 118L, 156L, 62L, 134L, 122L
    };
    private static final long[] GAP_MS = {
        30L, 24L, 90L, 30L, 50L, 32L, 70L, 24L, 26L, 40L, 16L, 24L
    };
    // One asymmetric timing warp per stroke: cubic-bezier (x1,y1,x2,y2).
    // stem: fast attack, peak about 25%, long steady brake; serif: crisp early peak;
    // arch/loop: lighter lift, flowing mid-stroke, curvature LUT slows the bends;
    // tail: inertia carries the pen to a late peak, then only a short soft settle.
    private static final float[][] EASE_CONTROLS = {
        {0.24f, 0.03f, 0.24f, 1.00f}, // 0  T top bar: crisp
        {0.30f, 0.01f, 0.24f, 1.00f}, // 1  T stem: firm, steady finish
        {0.20f, 0.03f, 0.22f, 1.00f}, // 2  T foot serif: short decisive tap
        {0.30f, 0.01f, 0.24f, 1.00f}, // 3  h stem
        {0.42f, 0.06f, 0.28f, 0.92f}, // 4  h arch + right leg
        {0.40f, 0.05f, 0.28f, 0.92f}, // 5  y left lead-in
        {0.68f, 0.06f, 0.40f, 0.90f}, // 6  y right descender: late inertial surge
        {0.30f, 0.01f, 0.24f, 1.00f}, // 7  m left stem
        {0.44f, 0.06f, 0.28f, 0.92f}, // 8  m first arch
        {0.46f, 0.06f, 0.30f, 0.92f}, // 9  m second arch + exit
        {0.24f, 0.03f, 0.24f, 1.00f}, // 10 e crossbar
        {0.50f, 0.07f, 0.32f, 0.90f}, // 11 e upper loop: slowest lift, flowing turn
        {0.70f, 0.06f, 0.42f, 0.90f}  // 12 e lower bowl -> rising tail
    };
    private static final int[] STROKE_GLYPH = {0,0,0, 1,1, 2,2, 3,3,3, 4,4,4};

    private final Paint textPaint;
    private final Paint maskLayerPaint;
    private final Paint brushPaint;
    private final Paint ringInvertPaint;
    private final RectF ringInvertOval;
    private final float textSizePx;
    private final float measuredWidth;
    private final float measuredHeight;
    private final int baseWidth;
    private final int baseHeight;
    private final int padX;
    private final int padY;
    private final float textX;
    private final float baselineY;
    private final float inkBoundsLeft, inkBoundsTop, inkBoundsRight, inkBoundsBottom;
    private final float[] inkLeft = new float[WORD.length()];
    private final float[] inkTop = new float[WORD.length()];
    private final float[] inkRight = new float[WORD.length()];
    private final float[] inkBottom = new float[WORD.length()];
    private final float[] advances = new float[WORD.length()];
    private final Path[] strokePaths = new Path[KNOTS.length];
    private final float[] strokeWidths = new float[KNOTS.length];
    private final float[] strokeStart = new float[KNOTS.length];
    private final float[] strokeEnd = new float[KNOTS.length];
    // v0.9.25: immutable authored strokes above are never edited; each speed tier
    // proportionally resamples the original 13 durations + 12 gaps into two segments.
    private final long[] activeDurations = DURATION_MS.clone();
    private final long[] activeGaps = GAP_MS.clone();
    private long activeWriteTotalMs = WRITE_TOTAL_MS;
    private long activeFrontMs = 1121L;
    private long activeBackMs = 1079L;
    private long activeTrailingHoldMs = 189L;
    private String activeSpeedTier = "original";
    private final float[] strokeLengths = new float[KNOTS.length];
    private final float[] strokeMeanWeight = new float[KNOTS.length];
    private final float[] strokeMeanCurvature = new float[KNOTS.length];
    private final float[] strokeMaxCurvature = new float[KNOTS.length];
    private final float[][] timeToDistLut = new float[KNOTS.length][KIN_SAMPLES];
    private final PathInterpolator[] strokeEase = new PathInterpolator[KNOTS.length];
    private final PathMeasure pathMeasure = new PathMeasure();
    private final Path segment = new Path();
    private float progress = 0f;
    private ValueAnimator animator;
    private WritingListener writingListener;
    private long writeStartRealtime = 0L;
    // Parent-coordinate circle supplied by MainActivity, then inverse-transformed on every
    // draw through the view's live translation, pivot and non-uniform scale.
    private float flightRingCenterX = 0f;
    private float flightRingCenterY = 0f;
    private float flightRingRadius = 0f;
    private float flightRingInvertAlpha = 0f;
    private boolean flightRingIntersects = false;
    private float flightRingLocalCx = 0f, flightRingLocalCy = 0f;
    private float flightRingLocalRx = 0f, flightRingLocalRy = 0f;

    public ThymeSplashWordmarkView(Context context) {
        super(context);
        setWillNotDraw(false);
        float density = getResources().getDisplayMetrics().density;
        int glowPad = (int) Math.ceil(GLOW_RADIUS_DP * density);
        padX = Math.round(OVERFLOW_X_DP * density) + glowPad;
        padY = Math.round(OVERFLOW_Y_DP * density) + glowPad;
        textSizePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, TEXT_SIZE_SP,
                getResources().getDisplayMetrics());

        textPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        textPaint.setTypeface(Typeface.create("serif", Typeface.ITALIC));
        textPaint.setTextSize(textSizePx);
        textPaint.setColor(TEXT_COLOR);
        textPaint.setLetterSpacing(LETTER_SPACING_EM);
        textPaint.setTextAlign(Paint.Align.LEFT);
        // Restrained same-family white micro-glow. Padding above reserves its full radius.
        textPaint.setShadowLayer(GLOW_RADIUS_DP * density, 0f, 0f, GLOW_COLOR);

        maskLayerPaint = new Paint();
        maskLayerPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));

        brushPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        brushPaint.setStyle(Paint.Style.STROKE);
        brushPaint.setStrokeCap(Paint.Cap.ROUND);
        brushPaint.setStrokeJoin(Paint.Join.ROUND);
        brushPaint.setColor(Color.WHITE);
        brushPaint.setXfermode(null);

        ringInvertOval = new RectF();
        ringInvertPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        ringInvertPaint.setStyle(Paint.Style.FILL);
        ringInvertPaint.setColor(RING_INVERT_COLOR);
        ringInvertPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
        ringInvertPaint.setAlpha(0);

        measuredWidth = textPaint.measureText(WORD);
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        measuredHeight = fm.descent - fm.ascent;
        baseWidth = (int) Math.ceil(measuredWidth);
        baseHeight = (int) Math.ceil(measuredHeight);
        textX = padX + (baseWidth - measuredWidth) * 0.5f;
        baselineY = padY + (baseHeight - measuredHeight) * 0.5f - fm.ascent;
        Rect inkBounds = new Rect();
        textPaint.getTextBounds(WORD, 0, WORD.length(), inkBounds);
        inkBoundsLeft = textX + inkBounds.left;
        inkBoundsTop = baselineY + inkBounds.top;
        inkBoundsRight = textX + inkBounds.right;
        inkBoundsBottom = baselineY + inkBounds.bottom;
        textPaint.getTextWidths(WORD, advances);
        buildGeometry();
        buildKinematics();
        configureSpeedTierInternal("medium", false);
    }

    private void buildGeometry() {
        float pen = 0f;
        Rect r = new Rect();
        for (int i = 0; i < WORD.length(); i++) {
            textPaint.getTextBounds(WORD, i, i + 1, r);
            inkLeft[i] = textX + pen + r.left;
            inkTop[i] = baselineY + r.top;
            inkRight[i] = textX + pen + r.right;
            inkBottom[i] = baselineY + r.bottom;
            pen += advances[i];
        }
        float widthScale = textSizePx / REFERENCE_TEXT_PX;
        for (int i = 0; i < KNOTS.length; i++) {
            int g = STROKE_GLYPH[i];
            float l = inkLeft[g], t = inkTop[g];
            float w = inkRight[g] - l, h = inkBottom[g] - t;
            float[] k = KNOTS[i];
            Path path = new Path();
            if (k.length == 4) {
                path.moveTo(l + k[0] * w, t + k[1] * h);
                path.lineTo(l + k[2] * w, t + k[3] * h);
            } else {
                int n = k.length / 2;
                path.moveTo(l + k[0] * w, t + k[1] * h);
                for (int j = 0; j < n - 1; j++) {
                    int i0 = Math.max(0, j - 1), i1 = j, i2 = j + 1, i3 = Math.min(n - 1, j + 2);
                    float p0x = l + k[i0 * 2] * w, p0y = t + k[i0 * 2 + 1] * h;
                    float p1x = l + k[i1 * 2] * w, p1y = t + k[i1 * 2 + 1] * h;
                    float p2x = l + k[i2 * 2] * w, p2y = t + k[i2 * 2 + 1] * h;
                    float p3x = l + k[i3 * 2] * w, p3y = t + k[i3 * 2 + 1] * h;
                    float c1x = p1x + (p2x - p0x) / 6f, c1y = p1y + (p2y - p0y) / 6f;
                    float c2x = p2x - (p3x - p1x) / 6f, c2y = p2y - (p3y - p1y) / 6f;
                    path.cubicTo(c1x, c1y, c2x, c2y, p2x, p2y);
                }
            }
            strokePaths[i] = path;
            strokeWidths[i] = BRUSH_DIAMETER_PX[i] * widthScale;
        }
    }

    /**
     * v0.9.19 constructor-only preparation: equal-arc curvature sampling -> nonlinear
     * time weights -> monotone local-time-to-distance LUTs, plus one prebuilt
     * asymmetric PathInterpolator per stroke. No objects are allocated in onDraw.
     */
    private void buildKinematics() {
        final float[] pos = new float[2];
        final float[] tan = new float[2];
        for (int i = 0; i < strokePaths.length; i++) {
            strokeEase[i] = new PathInterpolator(EASE_CONTROLS[i][0], EASE_CONTROLS[i][1],
                    EASE_CONTROLS[i][2], EASE_CONTROLS[i][3]);
            Path path = strokePaths[i];
            pathMeasure.setPath(path, false);
            float length = pathMeasure.getLength();
            strokeLengths[i] = length;
            float[] angles = new float[KIN_SAMPLES];
            float[] turn = new float[KIN_SAMPLES];
            float[] next = new float[KIN_SAMPLES];
            for (int k = 0; k < KIN_SAMPLES; k++) {
                float d = length * k / (float) (KIN_SAMPLES - 1);
                pathMeasure.getPosTan(d, pos, tan);
                angles[k] = (float) Math.atan2(tan[1], tan[0]);
            }
            if (KIN_SAMPLES > 1) {
                float first = wrapRadians(angles[1] - angles[0]);
                float last = wrapRadians(angles[KIN_SAMPLES - 1] - angles[KIN_SAMPLES - 2]);
                turn[0] = Math.abs(first);
                turn[KIN_SAMPLES - 1] = Math.abs(last);
                for (int k = 1; k < KIN_SAMPLES - 1; k++) {
                    // Centered difference spans two equal arc intervals: half the turn
                    // is the radians-per-sample turning used as dimensionless curvature.
                    turn[k] = 0.5f * Math.abs(wrapRadians(angles[k + 1] - angles[k - 1]));
                }
            }
            // Repeated light binomial passes suppress PathMeasure tangent quantisation
            // jitter without erasing the real high-curvature serif hooks or loop shoulders.
            for (int pass = 0; pass < CURVATURE_SMOOTH_PASSES; pass++) {
                for (int k = 0; k < KIN_SAMPLES; k++) {
                    int lo = Math.max(0, k - 1), hi = Math.min(KIN_SAMPLES - 1, k + 1);
                    next[k] = (turn[lo] + 2f * turn[k] + turn[hi]) * 0.25f;
                }
                float[] swap = turn; turn = next; next = swap;
            }
            float[] weight = new float[KIN_SAMPLES];
            float sumCurvature = 0f, maxCurvature = 0f;
            for (int k = 0; k < KIN_SAMPLES; k++) {
                float curvature = Math.min(1f, turn[k] / CURVATURE_FULL_TURN_RAD);
                sumCurvature += curvature;
                if (curvature > maxCurvature) maxCurvature = curvature;
                weight[k] = (float) Math.pow(1f + CURVATURE_ALPHA * curvature, CURVATURE_BETA);
            }
            // Smooth the nonlinear time-density too (sigma ~sqrt(6/2) samples): this
            // removes sample-to-sample micro ripples that would feel like micro-stutter,
            // while retaining the broad high-curvature slowdown at arches and ring turns.
            for (int pass = 0; pass < WEIGHT_SMOOTH_PASSES; pass++) {
                for (int k = 0; k < KIN_SAMPLES; k++) {
                    int lo = Math.max(0, k - 1), hi = Math.min(KIN_SAMPLES - 1, k + 1);
                    next[k] = (weight[lo] + 2f * weight[k] + weight[hi]) * 0.25f;
                }
                float[] swap = weight; weight = next; next = swap;
            }
            float[] cumulative = new float[KIN_SAMPLES];
            for (int k = 1; k < KIN_SAMPLES; k++) {
                cumulative[k] = cumulative[k - 1] + 0.5f * (weight[k - 1] + weight[k]);
            }
            float total = cumulative[KIN_SAMPLES - 1];
            if (!(total > 0f)) total = 1f;
            for (int k = 0; k < KIN_SAMPLES; k++) cumulative[k] /= total;
            cumulative[0] = 0f;
            cumulative[KIN_SAMPLES - 1] = 1f;
            // Invert tau(s): at uniform normalized local time t, what normalized arc
            // distance has been reached? Strict monotonicity follows from weights >= 1.
            float[] lut = timeToDistLut[i];
            int j = 0;
            for (int q = 0; q < KIN_SAMPLES; q++) {
                float t = q / (float) (KIN_SAMPLES - 1);
                while (j < KIN_SAMPLES - 2 && cumulative[j + 1] < t) j++;
                float den = cumulative[j + 1] - cumulative[j];
                float f = den > 0f ? (t - cumulative[j]) / den : 0f;
                f = Math.max(0f, Math.min(1f, f));
                lut[q] = (j + f) / (float) (KIN_SAMPLES - 1);
            }
            lut[0] = 0f;
            lut[KIN_SAMPLES - 1] = 1f;
            strokeMeanWeight[i] = total / (float) (KIN_SAMPLES - 1);
            strokeMeanCurvature[i] = sumCurvature / KIN_SAMPLES;
            strokeMaxCurvature[i] = maxCurvature;
            StringBuilder hex = new StringBuilder(KIN_SAMPLES * 4);
            for (int q = 0; q < KIN_SAMPLES; q++) {
                int v = Math.round(lut[q] * 65535f);
                hex.append(HEX[(v >>> 12) & 15]).append(HEX[(v >>> 8) & 15])
                   .append(HEX[(v >>> 4) & 15]).append(HEX[v & 15]);
            }
            android.util.Log.i(KIN_TAG, String.format(java.util.Locale.US,
                    "SPLASH_KIN stroke=%02d lengthPx=%.3f meanCurvature=%.5f maxCurvature=%.5f meanWeight=%.5f lutHex=%s",
                    i, length, strokeMeanCurvature[i], maxCurvature, strokeMeanWeight[i], hex.toString()));
        }
    }

    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private static float wrapRadians(float x) {
        return (float) Math.atan2(Math.sin(x), Math.cos(x));
    }

    /**
     * v0.9.25 tiered two-half writing. The authored DURATION_MS/GAP_MS, KNOTS,
     * BRUSH_DIAMETER_PX, curvature constants and EASE_CONTROLS stay untouched.
     * T/h/y (strokes 0..6 plus gaps 0..5, original 1121ms) scale to frontMs;
     * the y->m gap, m/e strokes/gaps and trailing crisp hold (original 1079ms)
     * scale to backMs. Cumulative rounding makes every half sum exactly.
     */
    public void configureSpeedTier(String tier) {
        configureSpeedTierInternal(tier, true);
    }

    private void configureSpeedTierInternal(String tier, boolean announce) {
        String t = "fast".equals(tier) || "slow".equals(tier) ? tier : "medium";
        if (t.equals(activeSpeedTier)) {
            if (announce) buildTimeline(true);
            return;
        }
        long totalMs;
        long frontMs;
        if ("fast".equals(t)) {
            totalMs = 1500L;
            frontMs = 640L;
        } else if ("slow".equals(t)) {
            totalMs = 2080L;
            frontMs = 785L;
        } else {
            totalMs = 1650L;
            frontMs = 720L;
        }
        long backMs = totalMs - frontMs;
        long[] frontSrc = {
                DURATION_MS[0], GAP_MS[0], DURATION_MS[1], GAP_MS[1],
                DURATION_MS[2], GAP_MS[2], DURATION_MS[3], GAP_MS[3],
                DURATION_MS[4], GAP_MS[4], DURATION_MS[5], GAP_MS[5],
                DURATION_MS[6]
        };
        // Original trailing crisp hold = WRITE_TOTAL_MS 2200 - inkEnd 2011 = 189ms.
        long[] backSrc = {
                GAP_MS[6], DURATION_MS[7], GAP_MS[7], DURATION_MS[8], GAP_MS[8],
                DURATION_MS[9], GAP_MS[9], DURATION_MS[10], GAP_MS[10],
                DURATION_MS[11], GAP_MS[11], DURATION_MS[12], 189L
        };
        long[] front = new long[frontSrc.length];
        long[] back = new long[backSrc.length];
        scaleSegment(frontSrc, frontMs, front);
        scaleSegment(backSrc, backMs, back);
        for (int i = 0; i < 6; i++) {
            activeDurations[i] = front[i * 2];
            activeGaps[i] = front[i * 2 + 1];
        }
        activeDurations[6] = front[12];
        activeGaps[6] = back[0];
        int k = 1;
        for (int i = 7; i < KNOTS.length; i++) {
            activeDurations[i] = back[k++];
            if (i < activeGaps.length) activeGaps[i] = back[k++];
        }
        activeSpeedTier = t;
        activeWriteTotalMs = totalMs;
        activeFrontMs = frontMs;
        activeBackMs = backMs;
        activeTrailingHoldMs = back[back.length - 1];
        buildTimeline(announce);
    }

    private static void scaleSegment(long[] src, long targetMs, long[] dst) {
        long total = 0L;
        for (long v : src) total += v;
        long cumulative = 0L;
        long previous = 0L;
        for (int i = 0; i < src.length; i++) {
            cumulative += src[i];
            long next = Math.round((double) cumulative * (double) targetMs / (double) total);
            dst[i] = next - previous;
            previous = next;
        }
    }

    public long getActiveWriteTotalMs() { return activeWriteTotalMs; }

    private void buildTimeline(boolean announce) {
        // Values are actual normalized animator time: ValueAnimator is linear 0..1 over
        // activeWriteTotalMs, so strokeStart/End = real elapsed ms / activeWriteTotalMs.
        long cursor = 0L;
        for (int i = 0; i < KNOTS.length; i++) {
            strokeStart[i] = cursor / (float) activeWriteTotalMs;
            cursor += activeDurations[i];
            strokeEnd[i] = cursor / (float) activeWriteTotalMs;
            if (i < activeGaps.length) cursor += activeGaps[i];
        }
        if (announce) android.util.Log.i(KIN_TAG, String.format(java.util.Locale.US,
                "SPLASH_KIN_CONFIG speedTier=%s samples=%d alpha=%.3f beta=%.3f fullTurnRad=%.3f smoothPasses=%d weightSmoothPasses=%d totalMs=%d frontMs=%d backMs=%d inkEndMs=%d trailingHoldMs=%d inkEndProgress=%.6f crispCutover=%.3f crispCutoverMs=%.1f triggerStroke=6 triggerEndMs=%d triggerProgress=%.6f activeDurations=%s activeGaps=%s",
                activeSpeedTier,
                KIN_SAMPLES, CURVATURE_ALPHA, CURVATURE_BETA, CURVATURE_FULL_TURN_RAD,
                CURVATURE_SMOOTH_PASSES, WEIGHT_SMOOTH_PASSES, activeWriteTotalMs, activeFrontMs, activeBackMs,
                cursor, activeTrailingHoldMs, strokeEnd[strokeEnd.length - 1], CRISP_CUTOVER,
                activeWriteTotalMs * CRISP_CUTOVER, Math.round(strokeEnd[6] * activeWriteTotalMs), strokeEnd[6],
                java.util.Arrays.toString(activeDurations), java.util.Arrays.toString(activeGaps)));
    }

    /** First frame at/after this progress is the real pause after y and before m. */
    public float getFlightTriggerProgress() {
        return strokeEnd[6];
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int desiredW = baseWidth + 2 * padX;
        int desiredH = baseHeight + 2 * padY;
        setMeasuredDimension(resolveSize(desiredW, widthMeasureSpec),
                resolveSize(desiredH, heightMeasureSpec));
    }

    /** Progress-driven drawing; all Path/Paint/PathMeasure objects are reused. */
    @Override
    protected void onDraw(Canvas canvas) {
        float p = progress;
        if (p <= 0f) return;
        // v0.9.20 hardware layer: draw full #F5F5F7 text once, optionally recolour the
        // exact circle overlap to #1B1B1D with SRC_ATOP, then apply the brush DST_IN mask
        // only during writing. At .96+ crisp we skip the mask but keep outerLayer and the
        // oval until the flying view no longer intersects the shutter or invertAlpha is 0.
        boolean ringActive = updateFlightRingLocalOval() && flightRingInvertAlpha > 0.001f;
        if (p >= CRISP_CUTOVER && !ringActive) {
            textPaint.setAlpha(255);
            canvas.drawText(WORD, textX, baselineY, textPaint);
            return;
        }
        int outer = canvas.saveLayer(0, 0, getWidth(), getHeight(), null);
        textPaint.setAlpha(255);
        canvas.drawText(WORD, textX, baselineY, textPaint);
        if (ringActive) {
            float a = Math.max(0f, Math.min(1f, flightRingInvertAlpha));
            ringInvertPaint.setAlpha(Math.round(255f * a));
            canvas.drawOval(ringInvertOval, ringInvertPaint);
        }
        if (p < CRISP_CUTOVER) {
            int mask = canvas.saveLayer(0, 0, getWidth(), getHeight(), maskLayerPaint);
            drawBrush(canvas, p);
            canvas.restoreToCount(mask);
        }
        canvas.restoreToCount(outer);
        textPaint.setAlpha(255);
        ringInvertPaint.setAlpha(0);
    }

    /**
     * Zero-allocation inverse mapping of the parent-space shutter circle into this view's
     * local coordinates. Window -> parent is done once in MainActivity; parent -> local is:
     *   local = pivot + (ring - (layout + translation + pivot)) / scale
     * The circle becomes an ellipse here whenever scaleX != scaleY, so after View applies
     * its non-uniform scale the dark fill is again the exact round shutter circle on screen.
     */
    private boolean updateFlightRingLocalOval() {
        flightRingIntersects = false;
        if (!(flightRingRadius > 0f)) return false;
        float sx = Math.max(0.0001f, getScaleX());
        float sy = Math.max(0.0001f, getScaleY());
        float l = getLeft(), t = getTop();
        float tx = getTranslationX(), ty = getTranslationY();
        float px = getPivotX(), py = getPivotY();
        float mappedPivotX = l + tx + px;
        float mappedPivotY = t + ty + py;
        float minX = mappedPivotX - px * sx;
        float maxX = mappedPivotX + (getWidth() - px) * sx;
        float minY = mappedPivotY - py * sy;
        float maxY = mappedPivotY + (getHeight() - py) * sy;
        float nearestX = Math.max(minX, Math.min(flightRingCenterX, maxX));
        float nearestY = Math.max(minY, Math.min(flightRingCenterY, maxY));
        float dx = flightRingCenterX - nearestX;
        float dy = flightRingCenterY - nearestY;
        float rr = flightRingRadius;
        flightRingIntersects = dx * dx + dy * dy <= rr * rr;
        flightRingLocalCx = px + (flightRingCenterX - mappedPivotX) / sx;
        flightRingLocalCy = py + (flightRingCenterY - mappedPivotY) / sy;
        flightRingLocalRx = rr / sx;
        flightRingLocalRy = rr / sy;
        ringInvertOval.set(flightRingLocalCx - flightRingLocalRx,
                flightRingLocalCy - flightRingLocalRy,
                flightRingLocalCx + flightRingLocalRx,
                flightRingLocalCy + flightRingLocalRy);
        return flightRingIntersects;
    }

    private void drawBrush(Canvas canvas, float p) {
        drawBrush(canvas, p, brushPaint, 0f);
    }

    private void drawBrush(Canvas canvas, float p, Paint paint, float widthBoost) {
        for (int i = 0; i < strokePaths.length; i++) {
            if (p >= strokeEnd[i]) {
                paint.setStrokeWidth(strokeWidths[i] + widthBoost);
                canvas.drawPath(strokePaths[i], paint);
            } else if (p > strokeStart[i]) {
                float t = (p - strokeStart[i]) / (strokeEnd[i] - strokeStart[i]);
                // Asymmetric pen-role curve first, then curvature-coupled distance LUT.
                // Both are prebuilt in the constructor; this path allocates nothing.
                float shapedTime = strokeEase[i].getInterpolation(t);
                float distance = lookupTimeToDist(i, shapedTime);
                paint.setStrokeWidth(strokeWidths[i] + widthBoost);
                pathMeasure.setPath(strokePaths[i], false);
                segment.reset();
                pathMeasure.getSegment(0f, strokeLengths[i] * distance, segment, true);
                canvas.drawPath(segment, paint);
            }
        }
    }

    private float lookupTimeToDist(int stroke, float t) {
        if (t <= 0f) return 0f;
        if (t >= 1f) return 1f;
        float pos = t * (KIN_SAMPLES - 1);
        int j = (int) pos;
        if (j >= KIN_SAMPLES - 1) return 1f;
        float f = pos - j;
        float[] lut = timeToDistLut[stroke];
        return lut[j] + (lut[j + 1] - lut[j]) * f;
    }

    public void startWriting(long durationMs, WritingListener listener) {
        cancelWriting();
        writingListener = listener;
        progress = 0f;
        writeStartRealtime = SystemClock.elapsedRealtime();
        final long plannedDurationMs = activeWriteTotalMs;
        if (writingListener != null) writingListener.onWritingStart(writeStartRealtime, plannedDurationMs);
        final ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        // Wall-clock choreography follows the configured tier even when the device's
        // animator duration scale is not 1.0 (this handset is configured at 1.5x).
        float systemScale = ValueAnimator.getDurationScale();
        long frameworkDuration = systemScale > 0.01f ? Math.max(1L, Math.round(plannedDurationMs / systemScale)) : Math.max(1L, plannedDurationMs);
        a.setDuration(frameworkDuration);
        a.setInterpolator(new LinearInterpolator());
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator animation) {
                progress = ((Float) animation.getAnimatedValue()).floatValue();
                invalidate();
                WritingListener l = writingListener;
                if (l != null) l.onWritingProgress(SystemClock.elapsedRealtime(), progress);
            }
        });
        a.addListener(new AnimatorListenerAdapter() {
            private boolean canceled = false;
            @Override public void onAnimationCancel(Animator animation) { canceled = true; }
            @Override public void onAnimationEnd(Animator animation) {
                if (canceled || animator != a) return;
                animator = null;
                progress = 1f;
                invalidate();
                long now = SystemClock.elapsedRealtime();
                WritingListener l = writingListener;
                if (l != null) l.onWritingComplete(now, now - writeStartRealtime);
            }
        });
        animator = a;
        invalidate();
        a.start();
    }

    public void cancelWriting() {
        ValueAnimator a = animator;
        animator = null;
        writingListener = null;
        if (a != null) {
            a.removeAllUpdateListeners();
            a.removeAllListeners();
            a.cancel();
        }
        invalidate();
    }

    public boolean isWriting() { return animator != null; }

    public float getProgress() { return progress; }

    public float getTextMeasuredWidth() { return measuredWidth; }

    public float getTextMeasuredHeight() { return measuredHeight; }

    /** v0.5.4: actual painted ink bounds in this view's local coordinates (excludes glow padding). */
    public float getInkLeft() { return inkBoundsLeft; }
    public float getInkTop() { return inkBoundsTop; }
    public float getInkRight() { return inkBoundsRight; }
    public float getInkBottom() { return inkBoundsBottom; }
    public float getInkWidth() { return Math.max(1f, inkBoundsRight - inkBoundsLeft); }
    public float getInkHeight() { return Math.max(1f, inkBoundsBottom - inkBoundsTop); }
    public float getInkCenterX() { return (inkBoundsLeft + inkBoundsRight) * 0.5f; }
    public float getInkCenterY() { return (inkBoundsTop + inkBoundsBottom) * 0.5f; }

    /** Explicit hardware layer only for the flying pass; cleared on land/cancel. */
    public void beginFlightLayer() {
        setLayerType(View.LAYER_TYPE_HARDWARE, null);
        invalidate();
    }

    public void endFlightLayer() {
        flightRingCenterX = 0f;
        flightRingCenterY = 0f;
        flightRingRadius = 0f;
        flightRingInvertAlpha = 0f;
        flightRingIntersects = false;
        ringInvertPaint.setAlpha(0);
        setLayerType(View.LAYER_TYPE_NONE, null);
        invalidate();
    }

    /** Shutter circle centre/radius in wordmark-layer coordinates (window minus layer origin). */
    public void setFlightRingGeometry(float centerX, float centerY, float radius) {
        flightRingCenterX = centerX;
        flightRingCenterY = centerY;
        flightRingRadius = Math.max(0f, radius);
        invalidate();
    }

    /** Backdrop-coupled 0..1 strength; MainActivity derives it from 1 - backdropAlpha. */
    public void setFlightRingInvertAlpha(float alpha) {
        float v = Math.max(0f, Math.min(1f, alpha));
        if (Math.abs(v - flightRingInvertAlpha) < 0.0001f) return;
        flightRingInvertAlpha = v;
        invalidate();
    }

    public boolean isFlightRingActive() {
        return updateFlightRingLocalOval() && flightRingInvertAlpha > 0.001f;
    }

    /** Allocated only when MainActivity emits wordmarkFlyStart / RingCross / Landed logs. */
    public String flightRingDiagnostic() {
        updateFlightRingLocalOval();
        return String.format(java.util.Locale.US,
                "ringCenter=[%.2f,%.2f] ringRadius=%.2f localCenter=[%.2f,%.2f] localRx=%.2f localRy=%.2f ringIntersects=%s invertAlpha=%.4f",
                flightRingCenterX, flightRingCenterY, flightRingRadius,
                flightRingLocalCx, flightRingLocalCy, flightRingLocalRx, flightRingLocalRy,
                flightRingIntersects, flightRingInvertAlpha);
    }

    @Override protected void onDetachedFromWindow() {
        cancelWriting();
        flightRingCenterX = 0f;
        flightRingCenterY = 0f;
        flightRingRadius = 0f;
        flightRingInvertAlpha = 0f;
        flightRingIntersects = false;
        ringInvertPaint.setAlpha(0);
        super.onDetachedFromWindow();
    }
}
