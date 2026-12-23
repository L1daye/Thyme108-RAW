package app.camprobe;

import android.content.Context;
import android.graphics.*;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** v0.7.1 pure-UI vector glyphs. No camera/storage/logic dependencies. */
final class V071GlyphView extends View {
    static final int FLASH=0, METER=1, MENU=2, CLOCK=3, GEAR=4, HASH=5, BURST=6, STORE=7, PEAK=8, ZEBRA=9;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    final int kind;
    private int mode = 0;
    private boolean circle = false, active = false;
    private float biasPx = 0f;
    V071GlyphView(Context c, int kind) { super(c); this.kind = kind; }
    void setMode(int m) { mode = m; invalidate(); }
    void setCircle(boolean c) { circle = c; invalidate(); }
    void setActive(boolean a) { active = a; invalidate(); }
    void setBias(float px) { biasPx = px; invalidate(); }

    private void stroke(float s, float width) {
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(s * width); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
    }
    private void fill() { p.setStyle(Paint.Style.FILL); }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), dim = Math.min(w, h);
        float cx = w / 2f, cy = h / 2f + (circle ? 0f : biasPx);
        int ink = circle && active ? 0xFF0B0B0B : 0xFFFFFFFF;
        if (circle) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(active ? 0xFFF5BE00 : 0xFF262626);
            c.drawCircle(w / 2f, h / 2f, dim / 2f, p);
        }
        float s = dim * (circle ? .54f : .50f);
        p.setColor(ink);
        switch (kind) {
            case FLASH: drawFlash(c, cx, cy, s); break;
            case METER: drawMeter(c, cx, cy, s); break;
            case MENU:
                stroke(s, .075f);
                c.drawLine(cx - s * .34f, cy - s * .23f, cx + s * .34f, cy - s * .23f, p);
                c.drawLine(cx - s * .34f, cy, cx + s * .34f, cy, p);
                c.drawLine(cx - s * .34f, cy + s * .23f, cx + s * .34f, cy + s * .23f, p);
                break;
            case CLOCK:
                stroke(s, .075f); c.drawCircle(cx, cy, s * .35f, p);
                c.drawLine(cx, cy, cx, cy - s * .20f, p); c.drawLine(cx, cy, cx + s * .15f, cy + s * .08f, p);
                break;
            case GEAR:
                stroke(s, .095f); c.drawCircle(cx, cy, s * .235f, p);
                stroke(s, .12f);
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI * i / 4.0;
                    c.drawLine(cx + (float) Math.cos(a) * s * .31f, cy + (float) Math.sin(a) * s * .31f,
                            cx + (float) Math.cos(a) * s * .43f, cy + (float) Math.sin(a) * s * .43f, p);
                }
                break;
            case HASH:
                stroke(s, .085f);
                c.drawLine(cx - s * .15f, cy - s * .36f, cx - s * .22f, cy + s * .36f, p);
                c.drawLine(cx + s * .22f, cy - s * .36f, cx + s * .15f, cy + s * .36f, p);
                c.drawLine(cx - s * .38f, cy - s * .14f, cx + s * .38f, cy - s * .14f, p);
                c.drawLine(cx - s * .38f, cy + s * .14f, cx + s * .38f, cy + s * .14f, p);
                break;
            case BURST:
                stroke(s, .075f); c.drawCircle(cx, cy + s * .065f, s * .295f, p);
                stroke(s, .12f); c.drawLine(cx - s * .10f, cy - s * .35f, cx + s * .10f, cy - s * .35f, p);
                stroke(s, .075f); c.drawLine(cx + s * .235f, cy - s * .245f, cx + s * .32f, cy - s * .33f, p);
                c.drawLine(cx, cy + s * .065f, cx, cy - s * .12f, p); c.drawLine(cx, cy + s * .065f, cx + s * .15f, cy + s * .12f, p);
                break;
            case STORE:
                stroke(s, .072f);
                rect.set(cx - s * .31f, cy - s * .31f, cx + s * .13f, cy + s * .17f); c.drawRoundRect(rect, s * .07f, s * .07f, p);
                rect.set(cx - s * .08f, cy - s * .11f, cx + s * .32f, cy + s * .35f); c.drawRoundRect(rect, s * .07f, s * .07f, p);
                break;
            case PEAK:
                stroke(s, .078f);
                path.reset(); path.moveTo(cx - s * .42f, cy + s * .25f); path.lineTo(cx - s * .15f, cy - s * .15f);
                path.lineTo(cx + s * .015f, cy + s * .07f); path.lineTo(cx + s * .15f, cy - s * .10f);
                path.lineTo(cx + s * .42f, cy + s * .25f); c.drawPath(path, p);
                fill(); c.drawCircle(cx - s * .25f, cy - s * .27f, s * .065f, p);
                break;
            case ZEBRA:
                stroke(s, .058f);
                rect.set(cx - s * .34f, cy - s * .34f, cx + s * .34f, cy + s * .34f);
                c.save(); c.clipRect(rect);
                for (int i = 0; i <= 5; i++) { float k = i * s * .18f - s * .26f; c.drawLine(cx - s * .42f + k, cy + s * .42f, cx + s * .42f + k, cy - s * .42f, p); }
                c.restore();
                stroke(s, .072f); c.drawRoundRect(rect, s * .06f, s * .06f, p);
                break;
        }
    }

    private void drawFlash(Canvas c, float cx, float cy, float s) {
        if (mode == 3) {
            // Capture torch: lamp head + body + rays.
            fill();
            path.reset(); path.moveTo(cx - s * .16f, cy - s * .12f); path.lineTo(cx + s * .16f, cy - s * .12f);
            path.lineTo(cx + s * .25f, cy - s * .36f); path.lineTo(cx - s * .25f, cy - s * .36f); path.close(); c.drawPath(path, p);
            rect.set(cx - s * .13f, cy - s * .12f, cx + s * .13f, cy + s * .36f); c.drawRoundRect(rect, s * .05f, s * .05f, p);
            stroke(s, .065f);
            c.drawLine(cx - s * .33f, cy - s * .42f, cx - s * .40f, cy - s * .49f, p);
            c.drawLine(cx + s * .33f, cy - s * .42f, cx + s * .40f, cy - s * .49f, p);
            return;
        }
        path.reset();
        path.moveTo(cx + s * .07f, cy - s * .48f); path.lineTo(cx - s * .28f, cy + s * .025f);
        path.lineTo(cx - s * .02f, cy + s * .025f); path.lineTo(cx - s * .12f, cy + s * .48f);
        path.lineTo(cx + s * .29f, cy - s * .055f); path.lineTo(cx + s * .04f, cy - s * .055f); path.close();
        if (mode == 2) { fill(); c.drawPath(path, p); }
        else {
            stroke(s, .065f); c.drawPath(path, p);
            if (mode == 0) { stroke(s, .10f); c.drawLine(cx - s * .43f, cy + s * .43f, cx + s * .43f, cy - s * .43f, p); }
            else if (mode == 1) {
                p.setTextAlign(Paint.Align.CENTER); p.setTypeface(Typeface.DEFAULT_BOLD); p.setTextSize(s * .34f); p.setColor(p.getColor());
                c.drawText("A", cx + s * .27f, cy + s * .43f, p); p.setTypeface(Typeface.DEFAULT);
            }
        }
    }

    private void drawMeter(Canvas c, float cx, float cy, float s) {
        fill();
        if (mode == 0) {
            stroke(s, .075f); rect.set(cx - s * .34f, cy - s * .25f, cx + s * .34f, cy + s * .25f);
            c.drawRoundRect(rect, s * .035f, s * .035f, p); fill(); c.drawCircle(cx, cy, s * .085f, p);
        } else if (mode == 1) {
            stroke(s, .075f);
            rect.set(cx - s * .30f, cy - s * .34f, cx + s * .30f, cy + s * .34f);
            c.drawArc(rect, 125f, 110f, false, p); c.drawArc(rect, -55f, 110f, false, p);
            fill(); c.drawCircle(cx, cy, s * .105f, p);
        } else {
            stroke(s, .075f); c.drawCircle(cx, cy, s * .32f, p);
            fill(); c.drawCircle(cx, cy, s * .135f, p);
        }
    }
}

/** Small gray bottom-right triangle attached to a drawer label. */
final class V071BadgeLabel extends TextView {
    private final Paint tri = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean badge = false;
    V071BadgeLabel(Context c) { super(c); tri.setColor(0xFF8E8E8E); tri.setStyle(Paint.Style.FILL); }
    void setBadge(boolean b) { badge = b; requestLayout(); invalidate(); }
    @Override protected void onMeasure(int w, int h) {
        super.onMeasure(w, h);
        int extra = badge ? Math.round(getResources().getDisplayMetrics().density * 8) : 0;
        setMeasuredDimension(getMeasuredWidth() + extra, getMeasuredHeight());
    }
    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        if (!badge) return;
        float d = getResources().getDisplayMetrics().density;
        float r = getWidth() - 1f, b = getHeight() - d * 2.5f, q = d * 4.5f;
        path.reset(); path.moveTo(r - q, b - q); path.lineTo(r, b); path.lineTo(r - q, b); path.close(); c.drawPath(path, tri);
    }
    private final Path path = new Path();
}

/** Vertical circular icon + short label cell used in the 3x2 drawer grid. */
final class V071DrawerItem extends LinearLayout {
    final V071GlyphView icon;
    final V071BadgeLabel label;
    V071DrawerItem(Context c, int kind, String text, boolean badge) {
        super(c);
        setOrientation(VERTICAL); setGravity(Gravity.CENTER_HORIZONTAL); setClickable(true); setFocusable(true);
        icon = new V071GlyphView(c, kind); icon.setCircle(true);
        addView(icon, new LayoutParams(dp(c, 48), dp(c, 48)));
        label = new V071BadgeLabel(c);
        label.setBadge(badge);
        label.setText(text); label.setTextColor(0xFFE9E9E9); label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        label.setGravity(Gravity.CENTER); label.setIncludeFontPadding(false);
        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT); lp.topMargin = dp(c, 6); lp.bottomMargin = dp(c, 1);
        addView(label, lp);
    }
    private static int dp(Context c, int v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }
    void setActive(boolean a) { icon.setActive(a); }
    void setLabel(String s) { label.setText(s); }
}
