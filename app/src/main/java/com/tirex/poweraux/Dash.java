package com.tirex.poweraux;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/**
 * Motorcycle-dashboard widgets for the Now Playing screen: an instrument-cluster
 * seek gauge with a ticked scale, red needle and rolling mechanical odometer
 * digits, plus circular gauge buttons for transport control.
 */
public final class Dash {

    private static final int GREEN = 0xFF1DB954;
    private static final int WHITE = 0xFFF4FFF8;
    private static final int NEEDLE = 0xFFF23F36;
    private static final int PLATE_HI = 0xFF212C27;
    private static final int PLATE_MID = 0xFF0D1311;
    private static final int PLATE_LO = 0xFF060908;
    private static final int RIM = 0xFF39473F;
    private static final int TICK_OFF = 0xFF45534C;
    private static final int CELL_BG = 0xFF0A0F0D;
    private static final int CELL_EDGE = 0xFF2B3832;
    private static final int DIGIT = 0xFFF4FFF8;
    private static final int DIGIT_DIM = 0xFF86A794;
    private static final Typeface MONO_BOLD = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD);

    private Dash() {}

    private static float density(Context c) {
        return c.getResources().getDisplayMetrics().density;
    }

    private static Paint stroke(Paint p, float w, int color) {
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(w);
        p.setColor(color);
        return p;
    }

    private static Paint fill(Paint p, int color) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        return p;
    }

    // ------------------------------------------------------------------
    // odometer seek gauge
    // ------------------------------------------------------------------

    public static class SeekGauge extends View {
        public interface OnChange {
            void onChange(float p, boolean fromUser);
        }

        private static final int DIVS = 50;
        private static final int MAJOR = 5;
        private static final float PAD_DP = 12f;
        private static final float ROLL_WINDOW = 0.4f;

        private final float d;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        private float progress;
        private boolean dragging;
        private long elapsedMs, totalMs;
        private OnChange onChange;
        private Shader plateShader;

        public SeekGauge(Context c) {
            super(c);
            d = density(c);
            setClickable(true);
            txt.setTypeface(MONO_BOLD);
            txt.setTextAlign(Paint.Align.CENTER);
        }

        public void setOnChange(OnChange l) {
            onChange = l;
        }

        public void setProgress(float pr) {
            pr = Math.max(0f, Math.min(1f, pr));
            if (Math.abs(pr - progress) < 0.0005f) return;
            progress = pr;
            invalidate();
        }

        public float getProgress() {
            return progress;
        }

        public boolean isDragging() {
            return dragging;
        }

        public void setTimes(long elapsed, long total) {
            elapsed = Math.max(0, elapsed);
            total = Math.max(0, total);
            if (elapsed == elapsedMs && total == totalMs) return;
            elapsedMs = elapsed;
            totalMs = total;
            invalidate();
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            int w = resolveSize((int) (d * 240f), wSpec);
            int h = resolveSize((int) (d * 74f), hSpec);
            setMeasuredDimension(w, h);
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            plateShader = w > 0 && h > 0 ? new RadialGradient(w / 2f, -h * 0.4f, h * 2.2f,
                    new int[]{PLATE_HI, PLATE_MID, PLATE_LO}, new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP) : null;
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0 || plateShader == null) return;

            // cluster plate
            r.set(0, 0, w, h);
            p.setShader(plateShader);
            p.setStyle(Paint.Style.FILL);
            c.drawRoundRect(r, d * 12f, d * 12f, p);
            stroke(p, Math.max(1f, d * 0.8f), RIM);
            c.drawRoundRect(r, d * 12f, d * 12f, p);

            float pad = d * PAD_DP;
            float x0 = pad, x1 = w - pad;
            if (x1 <= x0) return;
            float span = x1 - x0;
            float base = d * 32f;

            // tick scale: lit ticks up to the playhead, dim beyond it
            p.setStrokeCap(Paint.Cap.ROUND);
            for (int i = 0; i <= DIVS; i++) {
                float t = i / (float) DIVS;
                float x = x0 + span * t;
                boolean major = i % MAJOR == 0;
                float len = major ? d * 12f : d * 6f;
                boolean lit = t <= progress + 0.002f;
                stroke(p, major ? d * 1.7f : d * 1.1f, lit ? GREEN : TICK_OFF);
                c.drawLine(x, base, x, base - len, p);
            }

            // hairline under the scale
            stroke(p, Math.max(1f, d * 0.7f), 0x26FFFFFF);
            c.drawLine(x0, base + d * 2f, x1, base + d * 2f, p);

            // marker/cap on the scale edge
            fill(p, RIM);
            c.drawCircle(x0, base + d * 2f, d * 1.6f, p);
            c.drawCircle(x1, base + d * 2f, d * 1.6f, p);

            // red needle
            float nx = x0 + span * progress;
            stroke(p, d * 2.2f, NEEDLE);
            c.drawLine(nx, base + d * 4f, nx, base - d * 17f, p);
            fill(p, NEEDLE);
            p.setStrokeCap(Paint.Cap.ROUND);
            c.drawCircle(nx, base - d * 17f, d * 2.2f, p);

            // odometer row
            float otop = base + d * 9f;
            float ch = d * 26f;
            float cursor = drawOdometer(c, x0, otop, ch);
            drawTotal(c, x1, otop, ch, cursor);
        }

        /** Rolling drum digits for the elapsed time; returns the x where it ended. */
        private float drawOdometer(Canvas c, float left, float top, float ch) {
            float sec = elapsedMs / 1000f;
            int type = templateType();
            String pattern;
            float[] periods;
            int[] mods;
            if (type == 2) {
                pattern = "d:dd:dd";
                periods = new float[]{3600f, 600f, 60f, 10f, 1f};
                mods = new int[]{24, 6, 10, 6, 10};
            } else if (type == 1) {
                pattern = "dd:dd";
                periods = new float[]{600f, 60f, 10f, 1f};
                mods = new int[]{6, 10, 6, 10};
            } else {
                pattern = "d:dd";
                periods = new float[]{60f, 10f, 1f};
                mods = new int[]{10, 6, 10};
            }

            float cw = d * 19f;
            float gap = d * 2f;
            float colonW = d * 8f;
            float x = left;
            int di = 0;
            for (int i = 0; i < pattern.length(); i++) {
                if (pattern.charAt(i) == ':') {
                    drawColon(c, x, top, colonW, ch);
                    x += colonW;
                } else {
                    float period = periods[di];
                    int mod = mods[di];
                    int value = (int) Math.floor(sec / period) % mod;
                    drawDrum(c, x, top, cw, ch, value, (value + 1) % mod, roll(sec, period));
                    x += cw + gap;
                    di++;
                }
            }
            return x;
        }

        private int templateType() {
            if (totalMs >= 3600000L) return 2;
            if (totalMs >= 600000L) return 1;
            return 0;
        }

        private void drawDrum(Canvas c, float x, float y, float w, float h,
                              int value, int next, float frac) {
            float rad = d * 4f;
            r.set(x, y, x + w, y + h);
            fill(p, CELL_BG);
            c.drawRoundRect(r, rad, rad, p);
            stroke(p, Math.max(1f, d * 0.8f), CELL_EDGE);
            c.drawRoundRect(r, rad, rad, p);

            txt.setTextSize(d * 19f);
            txt.setColor(DIGIT);
            float base = y + h / 2f - (txt.ascent() + txt.descent()) / 2f;
            float shift = frac * h;
            int save = c.save();
            c.clipRect(x + d, y + d * 2f, x + w - d, y + h - d * 2f);
            c.drawText(String.valueOf((char) ('0' + value)), x + w / 2f, base - shift, txt);
            c.drawText(String.valueOf((char) ('0' + next)), x + w / 2f, base + h - shift, txt);
            c.restoreToCount(save);
        }

        private void drawColon(Canvas c, float x, float y, float w, float h) {
            fill(p, DIGIT);
            float cx = x + w / 2f;
            float rr = d * 1.9f;
            c.drawCircle(cx, y + h * 0.35f, rr, p);
            c.drawCircle(cx, y + h * 0.65f, rr, p);
        }

        private void drawTotal(Canvas c, float right, float top, float ch, float odometerEnd) {
            String s = Library.fmtDuration(totalMs);
            txt.setTextSize(d * 13f);
            txt.setColor(DIGIT_DIM);
            float tw = txt.measureText(s);
            float bw = tw + d * 12f;
            float x = right - bw;
            // keep clear of the odometer on very narrow screens
            if (x < odometerEnd + d * 4f) return;
            r.set(x, top + d * 3f, right, top + ch - d * 3f);
            fill(p, CELL_BG);
            c.drawRoundRect(r, d * 4f, d * 4f, p);
            stroke(p, Math.max(1f, d * 0.8f), CELL_EDGE);
            c.drawRoundRect(r, d * 4f, d * 4f, p);
            txt.setTextAlign(Paint.Align.CENTER);
            float base = r.centerY() - (txt.ascent() + txt.descent()) / 2f;
            c.drawText(s, r.centerX(), base, txt);
        }

        /**
         * Mechanical odometer carry: a drum sits on its digit for most of its period
         * and rolls to the next digit over the final ROLL_WINDOW seconds before the
         * carry (the tick samples at 4 Hz, so the window is wide enough to be seen).
         */
        private static float roll(float sec, float period) {
            float t = sec - (float) Math.floor(sec / period) * period;
            float f = (t - (period - ROLL_WINDOW)) / ROLL_WINDOW;
            return Math.max(0f, Math.min(1f, f));
        }

        private void update(float x) {
            float pad = d * PAD_DP;
            float span = Math.max(1f, getWidth() - pad * 2f);
            progress = Math.max(0f, Math.min(1f, (x - pad) / span));
            invalidate();
            if (onChange != null) onChange.onChange(progress, true);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragging = true;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    update(e.getX());
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (dragging) update(e.getX());
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (dragging) {
                        dragging = false;
                        if (e.getActionMasked() == MotionEvent.ACTION_UP) update(e.getX());
                        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                        invalidate();
                    }
                    return true;
                default:
                    return super.onTouchEvent(e);
            }
        }
    }

    // ------------------------------------------------------------------
    // play/pause speedometer dial
    // ------------------------------------------------------------------

    public static class GaugePlay extends View {
        private static final float START = 135f;
        private static final float SWEEP = 270f;
        private static final int TICKS = 30;

        private final float d;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private Shader shader;
        private float cx, cy, r;
        private int kind = Icon.PLAY;
        private float progress;

        public GaugePlay(Context c) {
            super(c);
            d = density(c);
            setClickable(true);
        }

        public void setKind(int k) {
            if (kind == k) return;
            kind = k;
            invalidate();
        }

        public void setProgress(float pr) {
            pr = Math.max(0f, Math.min(1f, pr));
            if (Math.abs(pr - progress) < 0.001f) return;
            progress = pr;
            invalidate();
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            int w = resolveSize((int) (d * 92f), wSpec);
            int h = resolveSize((int) (d * 92f), hSpec);
            setMeasuredDimension(w, h);
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            cx = w / 2f;
            cy = h / 2f;
            r = Math.min(w, h) / 2f;
            shader = new RadialGradient(cx, cy - r * 0.25f, r * 1.15f,
                    new int[]{PLATE_HI, PLATE_MID, PLATE_LO}, new float[]{0f, 0.62f, 1f},
                    Shader.TileMode.CLAMP);
        }

        @Override
        protected void onDraw(Canvas c) {
            if (r <= 0) return;

            // dial plate + rim
            p.setShader(shader);
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(cx, cy, r - d, p);
            stroke(p, d * 1.6f, RIM);
            c.drawCircle(cx, cy, r - d * 1.5f, p);
            stroke(p, Math.max(1f, d * 0.7f), 0x16FFFFFF);
            c.drawCircle(cx, cy, r - d * 6.5f, p);

            // tick ring
            float tickOut = r - d * 7.5f;
            p.setStrokeCap(Paint.Cap.ROUND);
            for (int i = 0; i <= TICKS; i++) {
                float t = i / (float) TICKS;
                boolean major = i % 5 == 0;
                float a = START + SWEEP * t;
                double rad = Math.toRadians(a);
                float sn = (float) Math.sin(rad), cs = (float) Math.cos(rad);
                float len = major ? d * 7.5f : d * 4f;
                boolean lit = t <= progress + 0.002f;
                stroke(p, major ? d * 2f : d * 1.2f, lit ? GREEN : TICK_OFF);
                c.drawLine(cx + cs * tickOut, cy + sn * tickOut,
                        cx + cs * (tickOut - len), cy + sn * (tickOut - len), p);
            }

            // red needle over the lit arc
            double na = Math.toRadians(START + SWEEP * progress);
            float nsn = (float) Math.sin(na), ncs = (float) Math.cos(na);
            float nIn = r * 0.56f, nOut = r * 0.79f;
            stroke(p, d * 2.4f, NEEDLE);
            c.drawLine(cx + ncs * nIn, cy + nsn * nIn,
                    cx + ncs * nOut, cy + nsn * nOut, p);
            fill(p, NEEDLE);
            c.drawCircle(cx + ncs * nIn, cy + nsn * nIn, d * 2.2f, p);

            // centre bezel + glyph
            fill(p, 0xFF0D1311);
            c.drawCircle(cx, cy, r * 0.46f, p);
            stroke(p, Math.max(1f, d * 0.9f), 0x2A3E4C44);
            c.drawCircle(cx, cy, r * 0.46f, p);
            fill(p, WHITE);
            float gs = r * 0.62f;
            Icon.draw(c, kind, WHITE, cx - gs / 2f, cy - gs / 2f, gs);

            if (isPressed()) {
                p.setShader(null);
                p.setStyle(Paint.Style.FILL);
                p.setColor(0x1EFFFFFF);
                c.drawCircle(cx, cy, r - d, p);
            }
        }
    }

    // ------------------------------------------------------------------
    // prev / next dial knob
    // ------------------------------------------------------------------

    public static class DialButton extends View {
        private final float d;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private Shader shader;
        private float cx, cy, r;
        private int kind;
        private int glyphColor = WHITE;

        public DialButton(Context c, int kind) {
            super(c);
            d = density(c);
            this.kind = kind;
            setClickable(true);
        }

        public void setKind(int k) {
            if (kind == k) return;
            kind = k;
            invalidate();
        }

        /** Glyph colour — active states (shuffle on / repeat / favourite) tint it green. */
        public void setColor(int c) {
            if (glyphColor == c) return;
            glyphColor = c;
            invalidate();
        }

        public int getColor() { return glyphColor; }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            int w = resolveSize((int) (d * 58f), wSpec);
            int h = resolveSize((int) (d * 58f), hSpec);
            setMeasuredDimension(w, h);
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            cx = w / 2f;
            cy = h / 2f;
            r = Math.min(w, h) / 2f;
            shader = new RadialGradient(cx, cy - r * 0.25f, r * 1.15f,
                    new int[]{PLATE_HI, PLATE_MID, PLATE_LO}, new float[]{0f, 0.62f, 1f},
                    Shader.TileMode.CLAMP);
        }

        @Override
        protected void onDraw(Canvas c) {
            if (r <= 0) return;

            p.setShader(shader);
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(cx, cy, r - d, p);
            stroke(p, d * 1.4f, RIM);
            c.drawCircle(cx, cy, r - d * 1.3f, p);

            // radial tick ring (12 ticks), one red index mark at 12 o'clock
            float tickOut = r - d * 4.6f;
            p.setStrokeCap(Paint.Cap.ROUND);
            for (int i = 0; i < 12; i++) {
                double rad = Math.toRadians(i * 30 - 90);
                float sn = (float) Math.sin(rad), cs = (float) Math.cos(rad);
                boolean major = i % 3 == 0;
                float len = major ? d * 3.2f : d * 1.8f;
                stroke(p, major ? d * 1.5f : d, major ? 0xFF5C6E64 : TICK_OFF);
                c.drawLine(cx + cs * tickOut, cy + sn * tickOut,
                        cx + cs * (tickOut - len), cy + sn * (tickOut - len), p);
            }
            stroke(p, d * 1.8f, NEEDLE);
            c.drawLine(cx, cy - r * 0.60f, cx, cy - r * 0.99f, p);

            fill(p, glyphColor);
            float gs = r * 1.05f;
            Icon.draw(c, kind, glyphColor, cx - gs / 2f, cy - gs / 2f, gs);

            if (isPressed()) {
                p.setShader(null);
                p.setStyle(Paint.Style.FILL);
                p.setColor(0x1EFFFFFF);
                c.drawCircle(cx, cy, r - d, p);
            }
        }
    }

    // ------------------------------------------------------------------
    // mini player ruler: ticked progress scale with a red needle
    // ------------------------------------------------------------------

    public static class MiniRuler extends View {
        private final float d;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float progress;

        public MiniRuler(Context c) {
            super(c);
            d = density(c);
        }

        public void setProgress(float pr) {
            pr = Math.max(0f, Math.min(1f, pr));
            if (Math.abs(pr - progress) < 0.001f) return;
            progress = pr;
            invalidate();
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            int w = resolveSize((int) (d * 240f), wSpec);
            int h = resolveSize((int) (d * 14f), hSpec);
            setMeasuredDimension(w, h);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float x0 = d * 12f, x1 = w - d * 12f;
            float span = x1 - x0;
            if (span <= 0) return;
            float base = h - d * 4.5f;

            stroke(p, Math.max(1f, d * 0.7f), 0x26FFFFFF);
            c.drawLine(x0, base, x1, base, p);

            int n = Math.max(12, Math.round(span / (d * 4.6f)));
            p.setStrokeCap(Paint.Cap.ROUND);
            for (int i = 0; i <= n; i++) {
                float t = i / (float) n;
                float x = x0 + span * t;
                boolean major = i % 5 == 0;
                boolean lit = t <= progress + 0.004f;
                stroke(p, major ? d * 1.4f : d * 0.9f, lit ? GREEN : TICK_OFF);
                c.drawLine(x, base, x, base - (major ? d * 6.2f : d * 3.4f), p);
            }

            float nx = x0 + span * progress;
            stroke(p, d * 1.6f, NEEDLE);
            c.drawLine(nx, base + d * 2f, nx, base - d * 8f, p);
            fill(p, NEEDLE);
            c.drawCircle(nx, base - d * 8f, d * 1.6f, p);
        }
    }
}
