package com.tirex.poweraux;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;

/**
 * Odometer / instrument-cluster surfaces drawn from scratch: a carbon (dark) or
 * brushed-alloy (light) plate with a metal bezel rim, inner hairline, soft cast
 * shadow, a dial plate for round buttons and a dot-matrix backdrop with the LED
 * bloom. Same visual language as the Now Playing widgets in Dash.java.
 */
public final class Panel {

    private Panel() {}

    public static final float CAPSULE = -1f;

    /** Panel plate over the backdrop, radius in dp; use CAPSULE for a pill. */
    public static SurfaceDrawable surface(Context c, Theme.Scheme cs, float radiusDp) {
        return surface(c, cs, radiusDp, 0, 0f);
    }

    /** Panel with an accent tint (tintAlpha 0..1) — active chips, prominent buttons. */
    public static SurfaceDrawable surface(Context c, Theme.Scheme cs, float radiusDp, int tint, float tintAlpha) {
        return new SurfaceDrawable(c, cs, radiusDp < 0 ? CAPSULE : Ui.dp(c, radiusDp), tint, tintAlpha, true);
    }

    /** Ripple-enabled plate for anything clickable. */
    public static Drawable clickable(Context c, Theme.Scheme cs, float radiusDp, int rippleColor) {
        return clickable(c, cs, radiusDp, 0, 0f, rippleColor);
    }

    public static Drawable clickable(Context c, Theme.Scheme cs, float radiusDp, int tint, float tintAlpha, int rippleColor) {
        SurfaceDrawable content = surface(c, cs, radiusDp, tint, tintAlpha);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask(c, radiusDp));
    }

    /** Ripple-enabled instrument dial (round plate + bezel rim + tick ring) for icon buttons. */
    public static Drawable dial(Context c, Theme.Scheme cs, int rippleColor) {
        DialDrawable content = new DialDrawable(c, cs);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask(c, CAPSULE));
    }

    /** Shape mask (opaque capsule/round rect) for RippleDrawable bounds. */
    public static Drawable mask(Context c, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(0xFFFFFFFF);
        g.setCornerRadius(radiusDp < 0 ? Ui.dp(c, 999) : Ui.dp(c, radiusDp));
        return g;
    }

    // ------------------------------------------------------------------
    // Plate surface
    // ------------------------------------------------------------------

    public static final class SurfaceDrawable extends Drawable {
        private final boolean dark;
        private final float cornerRadius;   // px, CAPSULE = -1
        private final int tint;
        private final float tintAlpha;
        private final boolean elevated;
        private final float density;

        private final int plateTop, plateMid, plateBottom, rimColor, rimSoft, shadowColor;

        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint wash = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Path path = new Path();

        SurfaceDrawable(Context c, Theme.Scheme cs, float radiusPx, int tint, float tintAlpha, boolean elevated) {
            this.dark = cs.dark;
            this.cornerRadius = radiusPx;
            this.tint = tint;
            this.tintAlpha = Math.max(0f, Math.min(1f, tintAlpha));
            this.elevated = elevated;
            this.density = c.getResources().getDisplayMetrics().density;
            this.plateTop = cs.plateTop;
            this.plateMid = cs.plateMid;
            this.plateBottom = cs.plateBottom;
            this.rimColor = cs.plateRim;
            this.rimSoft = cs.plateRimSoft;
            this.shadowColor = cs.plateShadow;
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            int w = b.width(), h = b.height();
            if (w <= 0 || h <= 0) return;

            float x0 = b.left, y0 = b.top, x1 = b.right, y1 = b.bottom;
            float rad = cornerRadius < 0 ? Math.min(w, h) / 2f
                    : Math.min(cornerRadius, Math.min(w, h) / 2f);

            // ---- 1. cast shadow: tight lobes under the plate only ----
            if (elevated) {
                int base = Color.alpha(shadowColor);
                float small = Math.min(w, h) / Math.max(1f, density * 64f);
                small = Math.max(0.3f, Math.min(1f, small));
                int lobes = 3;
                float maxOut = 2.4f * density * small;
                float drop = 1.6f * density * small;
                for (int i = lobes; i >= 1; i--) {
                    float grow = maxOut * (i / (float) lobes);
                    float dy = drop * (i / (float) lobes);
                    r.set(x0 - grow * 0.20f, y0 + dy, x1 + grow * 0.20f, y1 + dy + grow * 0.18f);
                    fill.setShader(null);
                    fill.setColor((shadowColor & 0x00FFFFFF) | (((int) (base * 0.16f)) << 24));
                    canvas.drawRoundRect(r, rad + grow * 0.5f, rad + grow * 0.5f, fill);
                }
            }

            // ---- geometry ----
            r.set(x0, y0, x1, y1);
            path.reset();
            path.addRoundRect(r, rad, rad, Path.Direction.CW);

            // ---- 2. plate body: vertical carbon/alloy gradient ----
            fill.setShader(new LinearGradient(x0, y0, x0, y1,
                    new int[]{plateTop, plateMid, plateBottom}, new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP));
            fill.setColor(Color.WHITE);
            canvas.drawPath(path, fill);
            fill.setShader(null);

            // ---- 3. accent tint (active chips / prominent buttons) ----
            if (tint != 0 && tintAlpha > 0f) {
                int top = blendAlpha(tint, tintAlpha);
                int bot = blendAlpha(tint, tintAlpha * 0.72f);
                tintPaint.setShader(new LinearGradient(x0, y0, x0, y1, top, bot, Shader.TileMode.CLAMP));
                canvas.drawPath(path, tintPaint);
                tintPaint.setShader(null);
            }

            // ---- 4. inner lighting: top wash + bottom shade, clipped to the plate ----
            int save = canvas.save();
            canvas.clipPath(path);
            float topH = y0 + h * 0.45f;
            wash.setShader(new LinearGradient(x0, y0, x0, topH,
                    dark ? 0x18FFFFFF : 0x66FFFFFF, 0x00000000, Shader.TileMode.CLAMP));
            canvas.drawRect(x0, y0, x1, topH, wash);
            wash.setShader(null);

            float low = y1 - Math.min(h * 0.42f, 26f * density);
            wash.setShader(new LinearGradient(x0, low, x0, y1,
                    0x00000000, dark ? 0x33000000 : 0x1F000000, Shader.TileMode.CLAMP));
            canvas.drawRect(x0, low, x1, y1, wash);
            wash.setShader(null);
            canvas.restoreToCount(save);

            // ---- 5. bezel rim + inner hairline ----
            float sw = Math.max(1f, 1.2f * density);
            r.set(x0 + sw / 2f, y0 + sw / 2f, x1 - sw / 2f, y1 - sw / 2f);
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(sw);
            rim.setShader(new LinearGradient(x0, y0, x0, y1,
                    blendAlpha(rimColor, 1f), blendAlpha(rimColor, 0.55f), Shader.TileMode.CLAMP));
            canvas.drawRoundRect(r, Math.max(0f, rad - sw / 2f), Math.max(0f, rad - sw / 2f), rim);
            rim.setShader(null);

            float inner = sw * 2.6f;
            if (w > inner * 2f && h > inner * 2f) {
                rim.setStrokeWidth(Math.max(1f, 0.8f * density));
                rim.setColor(rimSoft);
                r.set(x0 + inner, y0 + inner, x1 - inner, y1 - inner);
                canvas.drawRoundRect(r, Math.max(0f, rad - inner), Math.max(0f, rad - inner), rim);
            }
        }

        private int blendAlpha(int color, float alpha) {
            int a = (int) (255f * Math.max(0f, Math.min(1f, alpha)));
            return (color & 0x00FFFFFF) | (a << 24);
        }

        @Override
        public void setAlpha(int alpha) {
            fill.setAlpha(alpha);
            rim.setAlpha(alpha);
            wash.setAlpha(alpha);
            tintPaint.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
            fill.setColorFilter(cf);
            rim.setColorFilter(cf);
            invalidateSelf();
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    // ------------------------------------------------------------------
    // Instrument dial (round icon button background)
    // ------------------------------------------------------------------

    public static final class DialDrawable extends Drawable {
        private final Theme.Scheme cs;
        private final float density;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int[] plate;
        private Shader shader;
        private float cx, cy, r;

        DialDrawable(Context c, Theme.Scheme cs) {
            this.cs = cs;
            this.density = c.getResources().getDisplayMetrics().density;
            this.plate = new int[]{cs.plateTop, cs.plateMid, cs.plateBottom};
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            int w = b.width(), h = b.height();
            if (w <= 0 || h <= 0) return;
            cx = b.left + w / 2f;
            cy = b.top + h / 2f;
            r = Math.min(w, h) / 2f;
            float d = density;
            shader = new RadialGradient(cx, cy - r * 0.25f, r * 1.15f, plate,
                    new float[]{0f, 0.62f, 1f}, Shader.TileMode.CLAMP);

            p.setShader(shader);
            p.setStyle(Paint.Style.FILL);
            canvas.drawCircle(cx, cy, r - d * 0.8f, p);

            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(d * 1.4f);
            p.setColor(cs.plateRim);
            canvas.drawCircle(cx, cy, r - d * 1.3f, p);

            float tickOut = r - d * 4.4f;
            p.setStrokeCap(Paint.Cap.ROUND);
            for (int i = 0; i < 12; i++) {
                double rad = Math.toRadians(i * 30 - 90);
                float sn = (float) Math.sin(rad), csn = (float) Math.cos(rad);
                boolean major = i % 3 == 0;
                float len = major ? d * 2.8f : d * 1.6f;
                p.setStrokeWidth(major ? d * 1.4f : d * 0.9f);
                p.setColor(major ? cs.tickOffMajor : cs.tickOff);
                canvas.drawLine(cx + csn * tickOut, cy + sn * tickOut,
                        cx + csn * (tickOut - len), cy + sn * (tickOut - len), p);
            }
        }

        @Override
        public void setAlpha(int alpha) {
            p.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            p.setColorFilter(colorFilter);
            invalidateSelf();
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    // ------------------------------------------------------------------
    // Dot-matrix backdrop
    // ------------------------------------------------------------------

    /** Vertical gradient + staggered dot matrix + LED bloom, matching the ASCII art panel. */
    public static final class BackdropDrawable extends Drawable {
        private final Theme.Scheme cs;
        private final float density;
        private final Paint base = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dots = new Paint(Paint.ANTI_ALIAS_FLAG);

        public BackdropDrawable(Theme.Scheme cs, Context c) {
            this.cs = cs;
            this.density = c.getResources().getDisplayMetrics().density;
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            int w = b.width(), h = b.height();
            if (w <= 0 || h <= 0) return;
            base.setShader(new LinearGradient(b.left, b.top, b.left, b.bottom,
                    cs.backdropTop, cs.backdropBottom, Shader.TileMode.CLAMP));
            canvas.drawRect(b, base);
            base.setShader(null);

            // staggered dot matrix (same pattern as the ASCII art panel)
            float step = 12f * density;
            float gr = Math.max(1f, 0.85f * density);
            dots.setColor(cs.dots);
            int row = 0;
            for (float y = b.top + step * 0.6f; y < b.bottom; y += step * 0.86f, row++) {
                float start = b.left + (row % 2 == 0 ? 0f : step * 0.5f);
                for (float x = start; x < b.right; x += step) {
                    canvas.drawCircle(x, y, gr, dots);
                }
            }

            // LED bloom from the top-left cluster area
            float radius = Math.max(w, h) * 0.85f;
            glow.setShader(new RadialGradient(b.left + w * 0.22f, b.top + h * 0.08f, radius,
                    cs.backdropGlow, 0x00000000, Shader.TileMode.CLAMP));
            canvas.drawRect(b, glow);
            glow.setShader(null);
        }

        @Override
        public void setAlpha(int alpha) {}

        @Override
        public void setColorFilter(ColorFilter colorFilter) {}

        @Override
        public int getOpacity() {
            return PixelFormat.OPAQUE;
        }
    }
}
