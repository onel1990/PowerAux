package com.tirex.poweraux;

/**
 * Pure-Java stereo DSP: crossfeed + 432 Hz tuning resampler.
 * No Android imports so it can be unit-tested on a desktop JVM.
 */
public final class Dsp {

    /** A4=432 Hz instead of 440 Hz: 432/440 = 0.981818... (about -0.32 semitone). */
    public static final double RATIO_432 = 432.0 / 440.0;

    private Dsp() {}

    /**
     * BS2B-inspired crossfeed: each ear gets a low-passed copy of the opposite
     * channel. Speaker-like blend, keeps hard-panned content centred.
     */
    public static final class Crossfeed {
        private float a;        // one-pole low-pass coefficient
        private float gain;     // crossfeed gain 0..0.6
        private float direct;   // direct path attenuation
        private float lpL, lpR; // filter state

        public Crossfeed(int sampleRate) {
            retune(sampleRate, 0f);
        }

        /** @param amount01 0 = bypass, 1 = full crossfeed */
        public void retune(int sampleRate, float amount01) {
            float amt = Math.max(0f, Math.min(1f, amount01));
            int sr = Math.max(8000, sampleRate);
            a = (float) (1.0 - Math.exp(-2.0 * Math.PI * 700.0 / sr));
            gain = amt * 0.60f;
            direct = 1f - 0.30f * gain;
        }

        public void reset() {
            lpL = 0f;
            lpR = 0f;
        }

        public void process(float[] l, float[] r, int n) {
            float a = this.a, g = this.gain, d = this.direct;
            float sL = lpL, sR = lpR;
            for (int i = 0; i < n; i++) {
                float L = l[i], R = r[i];
                sL += a * (L - sL);
                sR += a * (R - sR);
                l[i] = d * L + g * sR;
                r[i] = d * R + g * sL;
            }
            lpL = sL;
            lpR = sR;
        }
    }

    /**
     * Streaming 4-point cubic (Catmull-Rom) resampler.
     * Output frame count is input / ratio, so playback pitch and speed both
     * scale by ratio (432/440 => slightly lower and slightly slower).
     */
    public static final class Resampler {
        private final double step; // input samples consumed per output sample (= ratio)
        private float[] bl = new float[4096];
        private float[] br = new float[4096];
        private int count;
        private double pos;
        private boolean primed;

        public Resampler(double ratio) {
            if (ratio <= 0.1 || ratio > 4.0) throw new IllegalArgumentException("ratio");
            this.step = ratio;
        }

        public void reset() {
            count = 0;
            pos = 0;
            primed = false;
        }

        /**
         * @return frames written into outL/outR.
         * Caller must size outputs for at least n/ratio + 8 frames.
         */
        public int process(float[] l, float[] r, int n, float[] outL, float[] outR) {
            ensure(count + n + 4);
            System.arraycopy(l, 0, bl, count, n);
            System.arraycopy(r, 0, br, count, n);
            count += n;
            if (!primed) {
                System.arraycopy(bl, 0, bl, 2, count);
                System.arraycopy(br, 0, br, 2, count);
                bl[0] = bl[1] = bl[2];
                br[0] = br[1] = br[2];
                count += 2;
                pos = 2.0;
                primed = true;
            }
            int out = 0;
            while (pos + 2.0 <= count) {
                int i = (int) pos;
                float t = (float) (pos - i);
                outL[out] = cubic(bl[i - 1], bl[i], bl[i + 1], bl[i + 2], t);
                outR[out] = cubic(br[i - 1], br[i], br[i + 1], br[i + 2], t);
                out++;
                pos += step;
            }
            int drop = (int) Math.floor(pos) - 1;
            if (drop > 0) {
                int keep = count - drop;
                System.arraycopy(bl, drop, bl, 0, keep);
                System.arraycopy(br, drop, br, 0, keep);
                count = keep;
                pos -= drop;
            }
            return out;
        }

        private static float cubic(float y0, float y1, float y2, float y3, float t) {
            float c0 = y1;
            float c1 = 0.5f * (y2 - y0);
            float c2 = y0 - 2.5f * y1 + 2f * y2 - 0.5f * y3;
            float c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2);
            return ((c3 * t + c2) * t + c1) * t + c0;
        }

        private void ensure(int need) {
            if (bl.length >= need) return;
            int cap = Math.max(need, bl.length * 2);
            bl = java.util.Arrays.copyOf(bl, cap);
            br = java.util.Arrays.copyOf(br, cap);
        }
    }
}
