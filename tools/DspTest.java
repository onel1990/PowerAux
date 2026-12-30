import com.tirex.poweraux.Dsp;

public final class DspTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    public static void main(String[] args) {
        int sr = 44100;
        // --- 1. resampler: length ratio
        Dsp.Resampler rs = new Dsp.Resampler(Dsp.RATIO_432);
        float[] l = new float[1024], r = new float[1024];
        float[] ol = new float[4096], or = new float[4096];
        long total = 0;
        for (int b = 0; b < 43; b++) {
            for (int i = 0; i < 1024; i++) {
                double t = (b * 1024 + i) / (double) sr;
                l[i] = (float) Math.sin(2 * Math.PI * 1000.0 * t);
                r[i] = l[i];
            }
            total += rs.process(l, r, 1024, ol, or);
        }
        double expect = 43 * 1024 / Dsp.RATIO_432;
        System.out.println("resampler frames=" + total + " expected~" + Math.round(expect));
        check(Math.abs(total - expect) < 8, "resampler output length matches ratio");

        // --- 2. resampler: frequency scales with ratio
        Dsp.Resampler rs2 = new Dsp.Resampler(Dsp.RATIO_432);
        int inN = sr * 2, outN = 0;
        float[] bufL = new float[2048], bufR = new float[2048];
        float[] bigL = new float[200000], bigR = new float[200000];
        float[] tmpL = new float[4096], tmpR = new float[4096];
        for (int off = 0; off < inN; off += 2048) {
            for (int i = 0; i < 2048; i++) {
                double t = (off + i) / (double) sr;
                bufL[i] = (float) Math.sin(2 * Math.PI * 1000.0 * t);
                bufR[i] = bufL[i];
            }
            int n = rs2.process(bufL, bufR, 2048, tmpL, tmpR);
            System.arraycopy(tmpL, 0, bigL, outN, n);
            outN += n;
        }
        // measure frequency via zero crossings in steady-state region
        int starts = 20000, ends = outN - 20000;
        int zc = 0;
        for (int i = starts + 1; i < ends; i++) if (bigL[i - 1] < 0 && bigL[i] >= 0) zc++;
        double secs = (ends - starts) / (double) sr;
        double freq = zc / secs;
        System.out.println("measured tone=" + Math.round(freq) + " Hz (expect ~981.8)");
        check(Math.abs(freq - 1000.0 * 432.0 / 440.0) < 2.0, "432 tuning shifts 1000Hz tone to ~981.8Hz");

        // --- 3. crossfeed: L constant 1, R 0
        Dsp.Crossfeed cf = new Dsp.Crossfeed(sr);
        cf.retune(sr, 1.0f);
        float[] cl = new float[sr], cr = new float[sr];
        for (int i = 0; i < 1024; i++) { cl[i] = 1f; cr[i] = 0f; }
        cf.process(cl, cr, 1024);
        // last sample should be near steady state: outL ~ direct(0.82), outR ~ gain(0.6)
        check(Math.abs(cl[1023] - (1f - 0.30f * 0.6f)) < 0.01f, "crossfeed direct path attenuated to ~0.82: " + cl[1023]);
        check(Math.abs(cr[1023] - 0.6f) < 0.01f, "crossfeed opposite channel ~0.6: " + cr[1023]);

        // --- 4. crossfeed bypass when amount=0
        Dsp.Crossfeed cf0 = new Dsp.Crossfeed(sr);
        cf0.retune(sr, 0f);
        float[] bl2 = new float[256], br2 = new float[256];
        for (int i = 0; i < 256; i++) { bl2[i] = 0.5f; br2[i] = -0.25f; }
        cf0.process(bl2, br2, 256);
        check(bl2[255] == 0.5f && br2[255] == -0.25f, "crossfeed amount 0 is a true bypass");

        // --- 5. no NaN/Inf on random garbage
        Dsp.Crossfeed cf2 = new Dsp.Crossfeed(sr);
        cf2.retune(sr, 0.7f);
        boolean ok = true;
        for (int i = 0; i < 4096; i++) { cl[i] = (float) Math.sin(i * 0.3) * 1.5f; cr[i] = (float) Math.cos(i * 0.11); }
        cf2.process(cl, cr, 4096);
        for (int i = 0; i < 4096; i++) if (Float.isNaN(cl[i]) || Float.isInfinite(cl[i]) || Float.isNaN(cr[i]) || Float.isInfinite(cr[i])) ok = false;
        check(ok, "no NaN/Inf with oversized input");

        System.out.println(fails == 0 ? "ALL DSP TESTS PASSED" : (fails + " FAILURES"));
        if (fails != 0) System.exit(1);
    }
}
