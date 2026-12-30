package com.tirex.poweraux;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.OvalShape;
import android.graphics.drawable.shapes.RoundRectShape;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import android.widget.TextView;

/** Material 3 flavoured widgets built on plain framework views. */
public final class Ui {

    private Ui() {}

    public static float dp(Context c, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    public static int dpi(Context c, float v) {
        return Math.round(dp(c, v));
    }

    public static int sp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, c.getResources().getDisplayMetrics()));
    }

    public static int lerpColor(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int aa = (int) (Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * t);
        int rr = (int) (Color.red(a) + (Color.red(b) - Color.red(a)) * t);
        int gg = (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * t);
        int bb = (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t);
        return Color.argb(aa, rr, gg, bb);
    }

    public static GradientDrawable round(int fill, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(fill);
        g.setCornerRadius(radiusPx);
        return g;
    }

    public static GradientDrawable roundStroke(int fill, int strokeColor, float strokePx, float radiusPx) {
        GradientDrawable g = round(fill, radiusPx);
        g.setStroke(Math.max(1, Math.round(strokePx)), strokeColor);
        return g;
    }

    public static RippleDrawable rippleRound(Context c, int fill, int rippleColor, float radiusPx, int strokeColor, float strokePx) {
        GradientDrawable content = strokeColor != 0
                ? roundStroke(fill, strokeColor, strokePx, radiusPx)
                : round(fill, radiusPx);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, null);
    }

    public static RippleDrawable rippleCircle(int rippleColor) {
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), null,
                new ShapeDrawable(new OvalShape()));
    }

    public static TextView text(Context c, String s, float sizeSp, int color, boolean medium) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        if (medium) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    public static TextView label(Context c, String s, float sizeSp, int color) {
        TextView t = text(c, s, sizeSp, color, false);
        t.setLetterSpacing(0.08f);
        return t;
    }

    public static void clipRounded(View v, float radiusPx) {
        final float r = radiusPx;
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
            }
        });
        v.setClipToOutline(true);
    }

    // ------------------------------------------------------------------
    // IconView + buttons
    // ------------------------------------------------------------------

    public static class IconView extends View {
        private int kind;
        private int color;
        private int glyphPx; // 0 = fit view

        public IconView(Context c, int kind, int color) {
            super(c);
            this.kind = kind;
            this.color = color;
        }

        public void setKind(int k) { kind = k; invalidate(); }
        public void setColor(int c) { color = c; invalidate(); }
        public void setGlyphPx(int px) { glyphPx = px; invalidate(); }

        @Override
        protected void onDraw(Canvas canvas) {
            int size = glyphPx > 0 ? glyphPx : Math.min(getWidth(), getHeight());
            float l = (getWidth() - size) / 2f;
            float t = (getHeight() - size) / 2f;
            Icon.draw(canvas, kind, color, l, t, size);
        }
    }

    public static IconView iconButton(Context c, final int kind, int color, int rippleColor,
                                      int glyphDp, int touchDp, View.OnClickListener click) {
        final IconView v = new IconView(c, kind, color);
        v.setGlyphPx(dpi(c, glyphDp));
        v.setBackground(rippleCircle(rippleColor));
        v.setClickable(true);
        v.setFocusable(true);
        if (click != null) v.setOnClickListener(click);
        v.setLayoutParams(new android.view.ViewGroup.LayoutParams(dpi(c, touchDp), dpi(c, touchDp)));
        return v;
    }

    public static IconView filledIconButton(Context c, int kind, int iconColor, int bgColor, int rippleColor,
                                            int glyphDp, int sizeDp, View.OnClickListener click) {
        IconView v = new IconView(c, kind, iconColor);
        v.setGlyphPx(dpi(c, glyphDp));
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(bgColor);
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(rippleColor), bg, new ShapeDrawable(new OvalShape())));
        v.setClickable(true);
        v.setFocusable(true);
        if (click != null) v.setOnClickListener(click);
        v.setLayoutParams(new android.view.ViewGroup.LayoutParams(dpi(c, sizeDp), dpi(c, sizeDp)));
        return v;
    }

    // ------------------------------------------------------------------
    // M3Slider
    // ------------------------------------------------------------------

    public static class M3Slider extends View {
        public interface OnChange {
            void onChange(float p, boolean fromUser);
        }

        private float progress;
        private boolean dragging;
        private int activeColor, inactiveColor, thumbColor;
        private float pad;
        private OnChange onChange;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        public M3Slider(Context c, int activeColor, int inactiveColor, int thumbColor) {
            super(c);
            this.activeColor = activeColor;
            this.inactiveColor = inactiveColor;
            this.thumbColor = thumbColor;
            this.pad = dp(c, 13);
            setClickable(true);
        }

        public void setColors(int active, int inactive, int thumb) {
            activeColor = active;
            inactiveColor = inactive;
            thumbColor = thumb;
            invalidate();
        }

        public void setOnChange(OnChange l) { onChange = l; }

        public void setProgress(float p) {
            progress = Math.max(0f, Math.min(1f, p));
            invalidate();
        }

        public float getProgress() { return progress; }

        public boolean isDragging() { return dragging; }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            int w = MeasureSpec.getSize(wSpec);
            int h = resolveSize(dpi(getContext(), 40), hSpec);
            setMeasuredDimension(w, h);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cy = getHeight() / 2f;
            float x0 = pad;
            float x1 = getWidth() - pad;
            if (x1 <= x0) return;
            float w = x1 - x0;
            float th = dp(getContext(), 4);
            float ty = cy - th / 2f;

            paint.setColor(inactiveColor);
            canvas.drawRoundRect(new RectF(x0, ty, x1, ty + th), th / 2f, th / 2f, paint);
            paint.setColor(activeColor);
            canvas.drawRoundRect(new RectF(x0, ty, x0 + w * progress, ty + th), th / 2f, th / 2f, paint);

            float tx = x0 + w * progress;
            float r = dp(getContext(), dragging ? 10.5f : 8.5f);
            paint.setColor(thumbColor);
            canvas.drawCircle(tx, cy, r, paint);
        }

        private void update(float x) {
            float x0 = pad;
            float x1 = getWidth() - pad;
            float p = (x - x0) / (x1 - x0);
            progress = Math.max(0f, Math.min(1f, p));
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
                    invalidate();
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
    // M3Switch
    // ------------------------------------------------------------------

    public static class M3Switch extends View {
        public interface OnChecked {
            void onChecked(boolean checked);
        }

        private boolean checked;
        private float anim;
        private OnChecked listener;
        private int onTrack, onThumb, offTrack, offBorder, offThumb, rippleColor;

        public M3Switch(Context c, Theme.Scheme cs) {
            super(c);
            applyColors(cs);
            setClickable(true);
            setBackground(rippleCircle(cs.ripple));
            setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    checked = !checked;
                    animateTo(checked ? 1f : 0f);
                    if (listener != null) listener.onChecked(checked);
                }
            });
        }

        public void applyColors(Theme.Scheme cs) {
            onTrack = cs.primary;
            onThumb = cs.onPrimary;
            offTrack = cs.surfaceContainerHighest;
            offBorder = cs.outline;
            offThumb = cs.outline;
            rippleColor = cs.ripple;
            if (getBackground() instanceof RippleDrawable) {
                setBackground(rippleCircle(rippleColor));
            }
            invalidate();
        }

        public void setOnChecked(OnChecked l) { listener = l; }

        public void setChecked(boolean c) {
            if (checked == c) return;
            checked = c;
            animateTo(c ? 1f : 0f);
        }

        public boolean isChecked() { return checked; }

        private void animateTo(float target) {
            android.animation.ValueAnimator va = android.animation.ValueAnimator.ofFloat(anim, target);
            va.setDuration(140);
            va.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(android.animation.ValueAnimator a) {
                    anim = (Float) a.getAnimatedValue();
                    invalidate();
                }
            });
            va.start();
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            setMeasuredDimension(dpi(getContext(), 52), dpi(getContext(), 32));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float t = anim;
            float radius = h / 2f;
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(lerpColor(offTrack, onTrack, t));
            canvas.drawRoundRect(new RectF(0, 0, w, h), radius, radius, p);
            if (t < 0.999f) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(dp(getContext(), 2));
                p.setColor(lerpColor(offBorder, Color.TRANSPARENT, t));
                canvas.drawRoundRect(new RectF(dp(getContext(), 1), dp(getContext(), 1), w - dp(getContext(), 1), h - dp(getContext(), 1)), radius - dp(getContext(), 1), radius - dp(getContext(), 1), p);
                p.setStyle(Paint.Style.FILL);
            }
            float cx = dp(getContext(), 16) + (w - dp(getContext(), 32)) * t;
            float r = dp(getContext(), 8) + dp(getContext(), 4) * t;
            p.setColor(lerpColor(offThumb, onThumb, t));
            canvas.drawCircle(cx, h / 2f, r, p);
        }
    }

    // ------------------------------------------------------------------
    // Chip (M3 filter chip look, toggleable)
    // ------------------------------------------------------------------

    public static class Chip extends TextView {
        private boolean checked;
        private int onBg, onText, offText, offStroke, rippleColor;

        public Chip(Context c, Theme.Scheme cs, String label) {
            super(c);
            applyColors(cs);
            setText(label);
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            setIncludeFontPadding(false);
            setGravity(android.view.Gravity.CENTER);
            setPadding(dpi(c, 16), dpi(c, 7), dpi(c, 16), dpi(c, 7));
            setClickable(true);
            setFocusable(true);
            style();
        }

        public void applyColors(Theme.Scheme cs) {
            onBg = cs.secondaryContainer;
            onText = cs.onSecondaryContainer;
            offText = cs.onSurfaceVariant;
            offStroke = cs.outlineVariant;
            rippleColor = cs.ripple;
            style();
        }

        public void setChecked(boolean v) {
            if (checked == v) return;
            checked = v;
            style();
        }

        public boolean isChecked() { return checked; }

        private void style() {
            Context c = getContext();
            setTextColor(checked ? onText : offText);
            float r = dp(c, 8);
            if (checked) {
                setBackground(rippleRound(c, onBg, rippleColor, r, 0, 0));
            } else {
                setBackground(rippleRound(c, 0x00000000, rippleColor, r, offStroke, dp(c, 1)));
            }
        }
    }

    // ------------------------------------------------------------------
    // Placeholder art drawable
    // ------------------------------------------------------------------

    public static class ArtPlaceholder extends android.graphics.drawable.Drawable {
        private final int bgColor, iconColor;
        private final float radius;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        public ArtPlaceholder(int bgColor, int iconColor, float radiusPx) {
            this.bgColor = bgColor;
            this.iconColor = iconColor;
            this.radius = radiusPx;
        }

        @Override
        public void draw(Canvas canvas) {
            RectF r = new RectF(getBounds());
            paint.setColor(bgColor);
            canvas.drawRoundRect(r, radius, radius, paint);
            float size = Math.min(r.width(), r.height()) * 0.42f;
            float cx = r.centerX(), cy = r.centerY();
            Icon.draw(canvas, Icon.NOTE, iconColor, cx - size / 2f, cy - size / 2f, size);
        }

        @Override
        public void setAlpha(int alpha) {}

        @Override
        public void setColorFilter(android.graphics.ColorFilter colorFilter) {}

        @Override
        public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** ImageView that clips its content (bitmap or placeholder) to a rounded rect. */
    public static class RoundedImageView extends ImageView {
        private final float radius;
        private final Path clip = new Path();
        private final RectF rect = new RectF();

        public RoundedImageView(Context c, float radiusPx) {
            super(c);
            this.radius = radiusPx;
            setScaleType(ScaleType.CENTER_CROP);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            clip.reset();
            rect.set(0, 0, w, h);
            clip.addRoundRect(rect, radius, radius, Path.Direction.CW);
            int save = canvas.save();
            canvas.clipPath(clip);
            super.onDraw(canvas);
            canvas.restoreToCount(save);
        }
    }
}
