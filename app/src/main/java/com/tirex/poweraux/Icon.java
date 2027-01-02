package com.tirex.poweraux;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;

/** Minimal line/solid icons drawn directly on a Canvas (24x24 viewport, no assets). */
public final class Icon {
    public static final int TUNE = 1;
    public static final int BACK = 2;
    public static final int DOWN = 3;
    public static final int PLAY = 4;
    public static final int PAUSE = 5;
    public static final int NEXT = 6;
    public static final int PREV = 7;
    public static final int SHUFFLE = 8;
    public static final int REPEAT = 9;
    public static final int REPEAT_ONE = 10;
    public static final int SEARCH = 11;
    public static final int CLOSE = 12;
    public static final int NOTE = 13;
    public static final int CHECK = 14;
    public static final int CROSSFEED = 15;
    public static final int TUNE432 = 16;
    public static final int MORE = 17;
    public static final int HEART = 18;
    public static final int HEART_FILL = 19;
    public static final int VOL_LOW = 20;
    public static final int VOL_HIGH = 21;
    public static final int QUEUE = 22;
    public static final int STOP = 23;

    private Icon() {}

    public static void draw(Canvas c, int kind, int color, float left, float top, float size) {
        float s = size / 24f;
        Paint st = new Paint(Paint.ANTI_ALIAS_FLAG);
        st.setColor(color);
        st.setStyle(Paint.Style.STROKE);
        // canvas is scaled by s already, so stroke widths are in icon units (no * s)
        st.setStrokeWidth(2f);
        st.setStrokeCap(Paint.Cap.ROUND);
        st.setStrokeJoin(Paint.Join.ROUND);
        Paint fl = new Paint(Paint.ANTI_ALIAS_FLAG);
        fl.setColor(color);
        fl.setStyle(Paint.Style.FILL);
        Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
        txt.setColor(color);
        txt.setTextAlign(Paint.Align.CENTER);
        txt.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));

        c.save();
        c.translate(left, top);
        c.scale(s, s);

        switch (kind) {
            case TUNE: {
                float[] ys = {6f, 12f, 18f};
                float[] kx = {15f, 8f, 17f};
                for (int i = 0; i < 3; i++) {
                    c.drawLine(3f, ys[i], kx[i] - 3.4f, ys[i], st);
                    c.drawLine(kx[i] + 3.4f, ys[i], 21f, ys[i], st);
                    c.drawCircle(kx[i], ys[i], 2.4f, fl);
                }
                break;
            }
            case BACK: {
                c.drawLine(19f, 12f, 5.5f, 12f, st);
                Path p = new Path();
                p.moveTo(11.2f, 5.8f);
                p.lineTo(5f, 12f);
                p.lineTo(11.2f, 18.2f);
                c.drawPath(p, st);
                break;
            }
            case DOWN: {
                Path p = new Path();
                p.moveTo(6f, 9f);
                p.lineTo(12f, 15f);
                p.lineTo(18f, 9f);
                c.drawPath(p, st);
                break;
            }
            case PLAY: {
                Path p = new Path();
                p.moveTo(8f, 5f);
                p.lineTo(19f, 12f);
                p.lineTo(8f, 19f);
                p.close();
                Paint pst = new Paint(st);
                pst.setStrokeWidth(2.4f);
                c.drawPath(p, fl);
                c.drawPath(p, pst);
                break;
            }
            case PAUSE: {
                c.drawRoundRect(new RectF(6.4f, 5f, 10.2f, 19f), 1.4f, 1.4f, fl);
                c.drawRoundRect(new RectF(13.8f, 5f, 17.6f, 19f), 1.4f, 1.4f, fl);
                break;
            }
            case NEXT: {
                Path p = new Path();
                p.moveTo(5.1f, 5f);
                p.lineTo(14.7f, 12f);
                p.lineTo(5.1f, 19f);
                p.close();
                Paint pst = new Paint(st);
                pst.setStrokeWidth(2.2f);
                c.drawPath(p, fl);
                c.drawPath(p, pst);
                c.drawRoundRect(new RectF(16.3f, 5f, 18.9f, 19f), 1.2f, 1.2f, fl);
                break;
            }
            case PREV: {
                Path p = new Path();
                p.moveTo(18.9f, 5f);
                p.lineTo(9.3f, 12f);
                p.lineTo(18.9f, 19f);
                p.close();
                Paint pst = new Paint(st);
                pst.setStrokeWidth(2.2f);
                c.drawPath(p, fl);
                c.drawPath(p, pst);
                c.drawRoundRect(new RectF(5.1f, 5f, 7.7f, 19f), 1.2f, 1.2f, fl);
                break;
            }
            case SHUFFLE: {
                Path p1 = new Path();
                p1.moveTo(3f, 7f);
                p1.lineTo(8f, 7f);
                p1.lineTo(16f, 17f);
                p1.lineTo(20f, 17f);
                c.drawPath(p1, st);
                Path a1 = new Path();
                a1.moveTo(17.2f, 14.2f);
                a1.lineTo(20f, 17f);
                a1.lineTo(17.2f, 19.8f);
                c.drawPath(a1, st);
                Path p2 = new Path();
                p2.moveTo(3f, 17f);
                p2.lineTo(8f, 17f);
                p2.lineTo(16f, 7f);
                p2.lineTo(20f, 7f);
                c.drawPath(p2, st);
                Path a2 = new Path();
                a2.moveTo(17.2f, 4.2f);
                a2.lineTo(20f, 7f);
                a2.lineTo(17.2f, 9.8f);
                c.drawPath(a2, st);
                break;
            }
            case REPEAT:
            case REPEAT_ONE: {
                Path pTop = new Path();
                pTop.moveTo(8f, 7f);
                pTop.lineTo(15f, 7f);
                pTop.quadTo(19f, 7f, 19f, 11f);
                pTop.lineTo(19f, 13f);
                c.drawPath(pTop, st);
                Path bot = new Path();
                bot.moveTo(16f, 17f);
                bot.lineTo(9f, 17f);
                bot.quadTo(5f, 17f, 5f, 13f);
                bot.lineTo(5f, 11f);
                c.drawPath(bot, st);
                Path a = new Path();
                a.moveTo(8f, 7f);
                a.lineTo(10.6f, 4.4f);
                a.moveTo(8f, 7f);
                a.lineTo(10.6f, 9.6f);
                a.moveTo(16f, 17f);
                a.lineTo(13.4f, 14.4f);
                a.moveTo(16f, 17f);
                a.lineTo(13.4f, 19.6f);
                c.drawPath(a, st);
                if (kind == REPEAT_ONE) {
                    Paint n = new Paint(st);
                    n.setStrokeWidth(1.8f);
                    Path one = new Path();
                    one.moveTo(11.6f, 10.6f);
                    one.lineTo(12.6f, 9.6f);
                    one.lineTo(12.6f, 14.6f);
                    c.drawPath(one, n);
                }
                break;
            }
            case SEARCH: {
                c.drawCircle(10.5f, 10.5f, 5.8f, st);
                c.drawLine(15f, 15f, 20f, 20f, st);
                break;
            }
            case CLOSE: {
                c.drawLine(6.2f, 6.2f, 17.8f, 17.8f, st);
                c.drawLine(17.8f, 6.2f, 6.2f, 17.8f, st);
                break;
            }
            case NOTE: {
                c.save();
                c.rotate(-20f, 10f, 16.3f);
                c.drawOval(new RectF(6.7f, 14.2f, 13.3f, 18.6f), fl);
                c.restore();
                Paint stm = new Paint(st);
                stm.setStrokeWidth(1.9f);
                c.drawLine(13.1f, 15.6f, 13.1f, 5f, stm);
                Path flag = new Path();
                flag.moveTo(13.1f, 5f);
                flag.quadTo(17.6f, 5.6f, 18.2f, 9.6f);
                c.drawPath(flag, stm);
                break;
            }
            case CHECK: {
                Paint ck = new Paint(st);
                ck.setStrokeWidth(2.4f);
                Path p = new Path();
                p.moveTo(5f, 12.5f);
                p.lineTo(10f, 17.5f);
                p.lineTo(19f, 7.5f);
                c.drawPath(p, ck);
                break;
            }
            case CROSSFEED: {
                Paint cfp = new Paint(st);
                cfp.setStrokeWidth(1.8f);
                c.drawLine(3f, 8f, 20f, 8f, cfp);
                Path a1 = new Path();
                a1.moveTo(16.6f, 4.8f);
                a1.lineTo(20f, 8f);
                a1.lineTo(16.6f, 11.2f);
                c.drawPath(a1, cfp);
                c.drawLine(21f, 16f, 4f, 16f, cfp);
                Path a2 = new Path();
                a2.moveTo(7.4f, 12.8f);
                a2.lineTo(4f, 16f);
                a2.lineTo(7.4f, 19.2f);
                c.drawPath(a2, cfp);
                break;
            }
            case TUNE432: {
                txt.setTextSize(10.2f);
                Paint.FontMetrics fm = txt.getFontMetrics();
                float base = 12f - (fm.ascent + fm.descent) / 2f;
                c.drawText("432", 12f, base, txt);
                break;
            }
            case MORE: {
                c.drawCircle(5.2f, 12f, 1.7f, fl);
                c.drawCircle(12f, 12f, 1.7f, fl);
                c.drawCircle(18.8f, 12f, 1.7f, fl);
                break;
            }
            case HEART:
            case HEART_FILL: {
                Path h = new Path();
                h.moveTo(12f, 20.2f);
                h.cubicTo(4.6f, 15.2f, 2.4f, 11.8f, 2.4f, 8.9f);
                h.cubicTo(2.4f, 6.0f, 4.7f, 3.8f, 7.6f, 3.8f);
                h.cubicTo(9.5f, 3.8f, 11.2f, 4.9f, 12f, 6.6f);
                h.cubicTo(12.8f, 4.9f, 14.5f, 3.8f, 16.4f, 3.8f);
                h.cubicTo(19.3f, 3.8f, 21.6f, 6.0f, 21.6f, 8.9f);
                h.cubicTo(21.6f, 11.8f, 19.4f, 15.2f, 12f, 20.2f);
                h.close();
                if (kind == HEART_FILL) {
                    c.drawPath(h, fl);
                } else {
                    Paint hs = new Paint(st);
                    hs.setStrokeWidth(1.8f);
                    c.drawPath(h, hs);
                }
                break;
            }
            case VOL_LOW:
            case VOL_HIGH: {
                Path sp = new Path();
                sp.moveTo(3f, 9.4f);
                sp.lineTo(6.6f, 9.4f);
                sp.lineTo(11f, 5.4f);
                sp.lineTo(11f, 18.6f);
                sp.lineTo(6.6f, 14.6f);
                sp.lineTo(3f, 14.6f);
                sp.close();
                c.drawPath(sp, fl);
                Paint vs = new Paint(st);
                vs.setStrokeWidth(1.8f);
                c.drawArc(new RectF(9.6f, 8.4f, 16.4f, 15.6f), -58f, 116f, false, vs);
                if (kind == VOL_HIGH) {
                    c.drawArc(new RectF(9.6f, 4.8f, 21.6f, 19.2f), -62f, 124f, false, vs);
                }
                break;
            }
            case QUEUE: {
                Path tr = new Path();
                tr.moveTo(3.4f, 5.6f);
                tr.lineTo(8.4f, 8.6f);
                tr.lineTo(3.4f, 11.6f);
                tr.close();
                c.drawPath(tr, fl);
                Paint qp = new Paint(st);
                qp.setStrokeWidth(1.9f);
                c.drawLine(11.2f, 8.6f, 20.4f, 8.6f, qp);
                c.drawLine(3.4f, 14.6f, 20.4f, 14.6f, qp);
                c.drawLine(3.4f, 18.6f, 20.4f, 18.6f, qp);
                break;
            }
            case STOP: {
                c.drawRoundRect(new RectF(6f, 6f, 18f, 18f), 2.2f, 2.2f, fl);
                break;
            }
            default:
                break;
        }
        c.restore();
    }
}
