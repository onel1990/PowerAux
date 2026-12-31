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
 * Liquid Glass material, drawn from scratch: translucent fill, brighter top
 * sheen, specular rim (bright at the top, fading at the bottom), soft shadow.
 * Same visual grammar as iOS 26 glass surfaces, on plain framework Views.
 */
public final class Glass {

    private Glass() {}

    public static final float CAPSULE = -1f;

    /** Glass surface over the backdrop, radius in dp; use CAPSULE for a pill. */
    public static SurfaceDrawable surface(Context c, Theme.Scheme cs, float radiusDp) {
        return surface(c, cs, radiusDp, 0, 0f);
    }

    /** Glass surface with an accent tint (tintAlpha 0..1) — prominent buttons, active chips. */
    public static SurfaceDrawable surface(Context c, Theme.Scheme cs, float radiusDp, int tint, float tintAlpha) {
        return new SurfaceDrawable(c, cs, radiusDp < 0 ? CAPSULE : Ui.dp(c, radiusDp), tint, tintAlpha, true);
    }

    /** Ripple-enabled glass surface for anything clickable. */
    public static Drawable clickable(Context c, Theme.Scheme cs, float radiusDp, int rippleColor) {
        return clickable(c, cs, radiusDp, 0, 0f, rippleColor);
    }

    public static Drawable clickable(Context c, Theme.Scheme cs, float radiusDp, int tint, float tintAlpha, int rippleColor) {
        SurfaceDrawable content = surface(c, cs, radiusDp, tint, tintAlpha);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask(c, radiusDp));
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
    // Glass surface
    // ------------------------------------------------------------------

    public static final class SurfaceDrawable extends Drawable {
        private final boolean dark;
        private final float cornerRadius;   // px, CAPSULE = -1
        private final int tint;
        private final float tintAlpha;
        private final boolean elevated;
        private final float density;

        private final int fillTop, fillBottom, rimTop, rimBottom, shadowColor;

        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Path path = new Path();

        SurfaceDrawable(Context c, Theme.Scheme cs, float radiusPx, int tint, float tintAlpha, boolean elevated) {
            this.dark = cs.dark;
            this.cornerRadius = radiusPx;
            this.tint = tint;
            this.tintAlpha = Math.max(0f, Math.min(1f, tintAlpha));
            this.elevated = elevated;
            this.density = c.getResources().getDisplayMetrics().density;
            this.fillTop = cs.glassFillTop;
            this.fillBottom = cs.glassFillBottom;
            this.rimTop = cs.glassRimTop;
            this.rimBottom = cs.glassRimBottom;
            this.shadowColor = cs.glassShadow;
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            int w = b.width(), h = b.height();
            if (w <= 0 || h <= 0) return;

            float x0 = b.left, y0 = b.top, x1 = b.right, y1 = b.bottom;
            float rad = cornerRadius < 0 ? Math.min(w, h) / 2f
                    : Math.min(cornerRadius, Math.min(w, h) / 2f);

            // ---- 1. soft shadow: stacked low-alpha lobes under the surface ----
            if (elevated) {
                int base = Color.alpha(shadowColor);
                int lobes = 5;
                float maxOut = 5f * density;
                float drop = 2.5f * density;
                for (int i = lobes; i >= 1; i--) {
                    float grow = maxOut * (i / (float) lobes);
                    float dy = drop * (i / (float) lobes);
                    r.set(x0 - grow * 0.6f, y0 + dy, x1 + grow * 0.6f, y1 + dy + grow * 0.55f);
                    fill.setShader(null);
                    fill.setColor((shadowColor & 0x00FFFFFF) | (((int) (base * 0.16f)) << 24));
                    canvas.drawRoundRect(r, rad + grow, rad + grow, fill);
                }
            }

            // ---- geometry ----
            r.set(x0, y0, x1, y1);
            path.reset();
            path.addRoundRect(r, rad, rad, Path.Direction.CW);

            // ---- 2. glass body: translucent vertical gradient ----
            fill.setShader(new LinearGradient(x0, y0, x0, y1, fillTop, fillBottom, Shader.TileMode.CLAMP));
            fill.setColor(Color.WHITE);
            canvas.drawPath(path, fill);
            fill.setShader(null);

            // ---- 3. accent tint (prominent buttons / active chips) ----
            if (tint != 0 && tintAlpha > 0f) {
                int top = blendAlpha(tint, tintAlpha);
                int bot = blendAlpha(tint, tintAlpha * 0.72f);
                tintPaint.setShader(new LinearGradient(x0, y0, x0, y1, top, bot, Shader.TileMode.CLAMP));
                canvas.drawPath(path, tintPaint);
                tintPaint.setShader(null);
            }

            // ---- 4. top sheen: liquid gloss band over the upper half ----
            int save = canvas.save();
            canvas.clipPath(path);
            float mid = y0 + h * 0.52f;
            sheen.setShader(new LinearGradient(x0, y0, x0, mid,
                    dark ? 0x22FFFFFF : 0x40FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
            canvas.drawRect(x0, y0, x1, mid, sheen);
            sheen.setShader(null);

            // bottom inner shading for depth
            float low = y1 - Math.min(h * 0.42f, 26f * density);
            shade.setShader(new LinearGradient(x0, low, x0, y1,
                    0x00000000, dark ? 0x2B000000 : 0x14000000, Shader.TileMode.CLAMP));
            canvas.drawRect(x0, low, x1, y1, shade);
            shade.setShader(null);
            canvas.restoreToCount(save);

            // ---- 5. specular rim: brighter top edge, fading down the sides ----
            float sw = Math.max(1f, 1f * density);
            r.set(x0 + sw / 2f, y0 + sw / 2f, x1 - sw / 2f, y1 - sw / 2f);
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(sw);
            rim.setShader(new LinearGradient(x0, y0, x0, y1, rimTop, rimBottom, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(r, Math.max(0f, rad - sw / 2f), Math.max(0f, rad - sw / 2f), rim);
            rim.setShader(null);
        }

        private int blendAlpha(int color, float alpha) {
            int a = (int) (255f * Math.max(0f, Math.min(1f, alpha)));
            return (color & 0x00FFFFFF) | (a << 24);
        }

        @Override
        public void setAlpha(int alpha) {
            fill.setAlpha(alpha);
            rim.setAlpha(alpha);
            sheen.setAlpha(alpha);
            shade.setAlpha(alpha);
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
    // Mesh backdrop
    // ------------------------------------------------------------------

    /** Vertical gradient plus two soft colour blooms that the glass refracts. */
    public static final class BackdropDrawable extends Drawable {
        private final Theme.Scheme cs;
        private final Paint base = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glowA = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glowB = new Paint(Paint.ANTI_ALIAS_FLAG);

        public BackdropDrawable(Theme.Scheme cs) {
            this.cs = cs;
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

            float ra = w * 0.95f;
            glowA.setShader(new RadialGradient(b.left + w * 0.12f, b.top + h * 0.16f, ra,
                    cs.backdropGlowA, 0x00000000, Shader.TileMode.CLAMP));
            canvas.drawRect(b, glowA);
            glowA.setShader(null);

            float rb = w * 0.9f;
            glowB.setShader(new RadialGradient(b.left + w * 0.92f, b.top + h * 0.92f, rb,
                    cs.backdropGlowB, 0x00000000, Shader.TileMode.CLAMP));
            canvas.drawRect(b, glowB);
            glowB.setShader(null);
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
