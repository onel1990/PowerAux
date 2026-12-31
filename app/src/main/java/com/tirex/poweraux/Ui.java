package com.tirex.poweraux;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.OvalShape;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.PathInterpolator;
import android.widget.ImageView;
import android.widget.TextView;

/** Liquid Glass widgets built on plain framework views. */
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

    /** iOS-style settle curve (fast start, long soft landing). */
    public static android.view.animation.Interpolator springCurve() {
        return new PathInterpolator(0.22f, 1f, 0.36f, 1f);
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
        TextView t = text(c, s, sizeSp, color, true);
        t.setLetterSpacing(0.10f);
        t.setAllCaps(true);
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

    /** Gives a view a rounded outline + elevation so the platform casts its soft shadow. */
    public static void lift(View v, Context c, float radiusDp, float elevDp) {
        final float r = radiusDp < 0 ? dp(c, 999) : dp(c, radiusDp);
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
            }
        });
        v.setElevation(dp(c, elevDp));
    }

    /** Glass card container (radius in dp). */
    public static View card(Context c, Theme.Scheme cs, float radiusDp) {
        View v = new View(c);
        v.setBackground(Glass.surface(c, cs, radiusDp));
        return v;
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

    /** Glass circle icon button (the Liquid Glass toolbar button). */
    public static IconView iconButton(Context c, final int kind, int color, int rippleColor,
                                      int glyphDp, int touchDp, View.OnClickListener click) {
        return iconButton(c, null, kind, color, rippleColor, glyphDp, touchDp, click);
    }

    public static IconView iconButton(Context c, Theme.Scheme cs, final int kind, int color, int rippleColor,
                                      int glyphDp, int touchDp, View.OnClickListener click) {
        final IconView v = new IconView(c, kind, color);
        v.setGlyphPx(dpi(c, glyphDp));
        if (cs != null) {
            v.setBackground(Glass.clickable(c, cs, Glass.CAPSULE, rippleColor));
        } else {
            v.setBackground(rippleCircle(rippleColor));
        }
        v.setClickable(true);
        v.setFocusable(true);
        if (click != null) v.setOnClickListener(click);
        v.setLayoutParams(new android.view.ViewGroup.LayoutParams(dpi(c, touchDp), dpi(c, touchDp)));
        return v;
    }

    /** Prominent glass circle button — accent-tinted capsule (play / pause). */
    public static IconView filledIconButton(Context c, int kind, int iconColor, int bgColor, int rippleColor,
                                            int glyphDp, int sizeDp, View.OnClickListener click) {
        return filledIconButton(c, null, kind, iconColor, bgColor, rippleColor, glyphDp, sizeDp, click);
    }

    public static IconView filledIconButton(Context c, Theme.Scheme cs, int kind, int iconColor, int bgColor,
                                            int rippleColor, int glyphDp, int sizeDp, View.OnClickListener click) {
        IconView v = new IconView(c, kind, iconColor);
        v.setGlyphPx(dpi(c, glyphDp));
        if (cs != null) {
            v.setBackground(Glass.clickable(c, cs, Glass.CAPSULE, cs.glassTint, cs.dark ? 0.60f : 0.30f, rippleColor));
            // stronger rim on prominent glass
        } else {
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(bgColor);
            v.setBackground(new RippleDrawable(ColorStateList.valueOf(rippleColor), bg, new ShapeDrawable(new OvalShape())));
        }
        v.setClickable(true);
        v.setFocusable(true);
        if (click != null) v.setOnClickListener(click);
        v.setLayoutParams(new android.view.ViewGroup.LayoutParams(dpi(c, sizeDp), dpi(c, sizeDp)));
        return v;
    }

    // ------------------------------------------------------------------
    // Glass slider (thick capsule track, white capsule thumb)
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
        private final Paint soft = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();

        public M3Slider(Context c, int activeColor, int inactiveColor, int thumbColor) {
            super(c);
            this.activeColor = activeColor;
            this.inactiveColor = inactiveColor;
            this.thumbColor = thumbColor;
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
            int h = resolveSize(dpi(getContext(), 44), hSpec);
            setMeasuredDimension(w, h);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            Context c = getContext();
            float cy = getHeight() / 2f;
            float thumbW = dp(c, dragging ? 30 : 26);
            float thumbH = dp(c, dragging ? 16 : 14);
            pad = thumbW / 2f + dp(c, 2);
            float x0 = pad;
            float x1 = getWidth() - pad;
            if (x1 <= x0) return;
            float w = x1 - x0;
            float th = dp(c, 8);
            float ty = cy - th / 2f;

            // inactive track
            paint.setColor(inactiveColor);
            rect.set(x0, ty, x1, ty + th);
            canvas.drawRoundRect(rect, th / 2f, th / 2f, paint);

            // active track
            paint.setColor(activeColor);
            rect.set(x0, ty, Math.max(x0 + th, x0 + w * progress), ty + th);
            canvas.drawRoundRect(rect, th / 2f, th / 2f, paint);

            // thumb shadow + capsule thumb
            float tx = x0 + w * progress;
            int base = Color.alpha(thumbColor);
            for (int i = 3; i >= 1; i--) {
                float grow = dp(c, 1.2f) * i;
                soft.setColor((thumbColor & 0x00FFFFFF) | (((int) (base * 0.10f)) << 24));
                rect.set(tx - thumbW / 2f - grow, cy - thumbH / 2f + dp(c, i * 0.5f),
                        tx + thumbW / 2f + grow, cy + thumbH / 2f + dp(c, i * 0.5f) + grow);
                canvas.drawRoundRect(rect, (thumbH + grow * 2) / 2f, (thumbH + grow * 2) / 2f, soft);
            }
            paint.setColor(thumbColor);
            rect.set(tx - thumbW / 2f, cy - thumbH / 2f, tx + thumbW / 2f, cy + thumbH / 2f);
            canvas.drawRoundRect(rect, thumbH / 2f, thumbH / 2f, paint);
        }

        private void update(float x) {
            float x0 = pad > 0 ? pad : getWidth() * 0.07f;
            float x1 = getWidth() - x0;
            float p = (x - x0) / Math.max(1f, x1 - x0);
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
    // Glass switch (iOS 26 toggle: green capsule track, white thumb)
    // ------------------------------------------------------------------

    public static class M3Switch extends View {
        public interface OnChecked {
            void onChecked(boolean checked);
        }

        private boolean checked;
        private float anim;
        private OnChecked listener;
        private Theme.Scheme cs;
        private int onTrack, offTrack, thumbColor;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint soft = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();

        public M3Switch(Context c, Theme.Scheme cs) {
            super(c);
            applyColors(cs);
            setClickable(true);
            setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!isEnabled()) return;
                    checked = !checked;
                    animateTo(checked ? 1f : 0f);
                    if (listener != null) listener.onChecked(checked);
                }
            });
        }

        public void applyColors(Theme.Scheme cs) {
            this.cs = cs;
            onTrack = cs.switchOn;
            offTrack = cs.dark ? 0x40FFFFFF : 0x24000000;
            thumbColor = cs.glassThumb;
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
            ValueAnimator va = ValueAnimator.ofFloat(anim, target);
            va.setDuration(200);
            va.setInterpolator(springCurve());
            va.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator a) {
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
            Context c = getContext();
            float w = getWidth(), h = getHeight();
            float t = anim;
            float radius = h / 2f;

            // track
            paint.setColor(lerpColor(offTrack, onTrack, t));
            rect.set(0, 0, w, h);
            canvas.drawRoundRect(rect, radius, radius, paint);
            // rim
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, dp(c, 1)));
            paint.setColor(lerpColor(cs == null ? 0x33FFFFFF : cs.glassRimBottom, Color.TRANSPARENT, t));
            rect.set(dp(c, 0.5f), dp(c, 0.5f), w - dp(c, 0.5f), h - dp(c, 0.5f));
            canvas.drawRoundRect(rect, radius - dp(c, 0.5f), radius - dp(c, 0.5f), paint);
            paint.setStyle(Paint.Style.FILL);

            // thumb shadow
            float r = dp(c, 13) + dp(c, 1) * t;
            float cx = dp(c, 16) + (w - dp(c, 32)) * t;
            float cy = h / 2f;
            for (int i = 3; i >= 1; i--) {
                soft.setColor(((int) (255 * 0.09f)) << 24);
                canvas.drawCircle(cx, cy + dp(c, i * 0.7f), r + dp(c, i * 0.55f), soft);
            }
            paint.setColor(thumbColor);
            canvas.drawCircle(cx, cy, r, paint);
            // subtle top sheen on thumb
            paint.setColor(0x33FFFFFF);
            rect.set(cx - r * 0.62f, cy - r * 0.82f, cx + r * 0.62f, cy - r * 0.18f);
            canvas.drawRoundRect(rect, r * 0.5f, r * 0.5f, paint);
        }
    }

    // ------------------------------------------------------------------
    // Segmented control (Liquid Glass: capsule track + white selected pill)
    // ------------------------------------------------------------------

    public static class Segmented extends View {
        public interface OnSelect {
            void onSelect(int index);
        }

        private final String[] labels;
        private final Theme.Scheme cs;
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pillSoft = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final float density;
        private int selected;
        private float pillPos;
        private OnSelect onSelect;

        public Segmented(Context c, Theme.Scheme cs, String[] labels) {
            super(c);
            this.cs = cs;
            this.labels = labels;
            this.density = c.getResources().getDisplayMetrics().density;
            this.textPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            this.textPaint.setTextAlign(Paint.Align.CENTER);
            setBackground(Glass.surface(c, cs, Glass.CAPSULE));
            lift(this, c, Glass.CAPSULE, 3f);
            setClickable(true);
            setContentDescription(java.util.Arrays.toString(labels));
        }

        public void setOnSelect(OnSelect l) { onSelect = l; }

        public int getSelected() { return selected; }

        public void setSelected(int index) {
            setSelected(index, false);
        }

        public void setSelected(int index, boolean animate) {
            if (index < 0 || index >= labels.length || index == selected) return;
            float from = pillPos;
            selected = index;
            if (!animate) {
                pillPos = index;
                invalidate();
                return;
            }
            ValueAnimator va = ValueAnimator.ofFloat(from, index);
            va.setDuration(240);
            va.setInterpolator(springCurve());
            va.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator a) {
                    pillPos = (Float) a.getAnimatedValue();
                    invalidate();
                }
            });
            va.start();
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            int w = MeasureSpec.getSize(wSpec);
            int h = resolveSize(dpi(getContext(), 44), hSpec);
            setMeasuredDimension(w, h);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int n = labels.length;
            if (n == 0) return;
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float inset = dp(getContext(), 16);
            float insetY = dp(getContext(), 4);
            float cellW = (w - inset * 2) / n;

            // pill
            float left = inset + cellW * pillPos;
            float right = left + cellW;
            float top = insetY, bottom = h - insetY;
            float rad = (bottom - top) / 2f;

            for (int i = 3; i >= 1; i--) {
                float grow = dp(getContext(), 1.1f) * i;
                pillSoft.setColor((cs.glassShadow & 0x00FFFFFF) | ((int) (Color.alpha(cs.glassShadow) * 0.35f) << 24));
                rect.set(left - grow * 0.4f, top + dp(getContext(), i * 0.6f) - grow * 0.3f,
                        right + grow * 0.4f, bottom + dp(getContext(), i * 0.6f) + grow * 0.3f);
                canvas.drawRoundRect(rect, rad + grow, rad + grow, pillSoft);
            }
            pillPaint.setColor(cs.glassSelected);
            rect.set(left, top, right, bottom);
            canvas.drawRoundRect(rect, rad, rad, pillPaint);

            // labels
            textPaint.setTextSize(sp(getContext(), 14));
            Paint.FontMetrics fm = textPaint.getFontMetrics();
            float baseline = h / 2f - (fm.ascent + fm.descent) / 2f;
            for (int i = 0; i < n; i++) {
                boolean sel = i == selected;
                textPaint.setColor(sel ? cs.glassSelectedText : cs.onSurfaceVariant);
                float cx = inset + cellW * i + cellW / 2f;
                textPaint.setAlpha(255);
                canvas.drawText(labels[i], cx, baseline, textPaint);
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            int n = labels.length;
            if (n == 0) return false;
            if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                float inset = dp(getContext(), 16);
                float cellW = (getWidth() - inset * 2) / n;
                int idx = (int) ((e.getX() - inset) / cellW);
                if (idx >= 0 && idx < n) {
                    setSelected(idx, true);
                    if (onSelect != null) onSelect.onSelect(idx);
                    performClick();
                    return true;
                }
            }
            return true;
        }

        @Override
        public boolean performClick() {
            return super.performClick();
        }
    }

    // ------------------------------------------------------------------
    // Glass chip (capsule filter chip)
    // ------------------------------------------------------------------

    public static class Chip extends TextView {
        private boolean checked;
        private Theme.Scheme cs;

        public Chip(Context c, Theme.Scheme cs, String label) {
            super(c);
            this.cs = cs;
            setText(label);
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            setIncludeFontPadding(false);
            setGravity(android.view.Gravity.CENTER);
            setPadding(dpi(c, 16), dpi(c, 9), dpi(c, 16), dpi(c, 9));
            setClickable(true);
            setFocusable(true);
            style();
        }

        public void applyColors(Theme.Scheme cs) {
            this.cs = cs;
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
            if (checked) {
                setTextColor(cs.primary);
                setBackground(Glass.clickable(c, cs, Glass.CAPSULE,
                        cs.glassTint, cs.dark ? 0.42f : 0.22f, cs.ripple));
            } else {
                setTextColor(cs.onSurfaceVariant);
                setBackground(Glass.clickable(c, cs, Glass.CAPSULE, cs.ripple));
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
