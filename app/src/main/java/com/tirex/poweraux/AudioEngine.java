package com.tirex.poweraux;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Decode -> DSP (crossfeed, 432 Hz resample) -> PCM AudioTrack pipeline.
 * One worker thread owns all media objects; control calls only flip flags.
 *
 * HRA engine: when enabled, the AudioTrack runs in ENCODING_PCM_FLOAT at the
 * source sample rate, so the whole path stays 32-bit float. Decoders are asked
 * for float PCM too, except passthrough audio/raw decoders: they claim the
 * requested pcm-encoding in their output format without converting samples
 * (Android 17 exposes FLAC as audio/raw, 16-bit PCM), so reading their output
 * as float yields pure noise. Raw sources keep their declared encoding.
 */
public final class AudioEngine {

    public interface Callback {
        void onTrackReady(long durationMs, int sampleRate);
        void onProgress(long positionMs);
        void onEnded();
        void onError(String message);
    }

    private final Context appCtx;
    private final Callback cb;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Object lock = new Object();

    // commands, guarded by lock
    private String pendingUri;
    private boolean paused = true;
    private long seekReqUs = -1;
    private boolean cfOn;
    private int cfAmount = 50;
    private boolean tune432;
    private boolean hraOn = true;
    private float volume = 1f;
    private boolean quit;

    private final Thread worker;

    public AudioEngine(Context ctx, Callback cb) {
        this.appCtx = ctx.getApplicationContext();
        this.cb = cb;
        this.worker = new Thread(new Runnable() {
            @Override
            public void run() {
                workerMain();
            }
        }, "PowerAuxEngine");
        this.worker.start();
    }

    public void setSource(String uri) {
        synchronized (lock) {
            pendingUri = uri;
            paused = true;
            lock.notifyAll();
        }
    }

    public void play() {
        synchronized (lock) {
            paused = false;
            lock.notifyAll();
        }
    }

    public void pause() {
        synchronized (lock) {
            paused = true;
            lock.notifyAll();
        }
    }

    public void seekTo(long ms) {
        synchronized (lock) {
            seekReqUs = Math.max(0L, ms) * 1000L;
            lock.notifyAll();
        }
    }

    public void setCrossfeed(boolean on, int amount) {
        synchronized (lock) {
            cfOn = on;
            cfAmount = Math.max(0, Math.min(100, amount));
            lock.notifyAll();
        }
    }

    public void setTuning432(boolean on) {
        synchronized (lock) {
            tune432 = on;
            lock.notifyAll();
        }
    }

    public void setHra(boolean on) {
        synchronized (lock) {
            hraOn = on;
            lock.notifyAll();
        }
    }

    public void setVolume(float v) {
        synchronized (lock) {
            volume = Math.max(0f, Math.min(1f, v));
            lock.notifyAll();
        }
    }

    public void release() {
        synchronized (lock) {
            quit = true;
            lock.notifyAll();
        }
        try {
            worker.join(900);
        } catch (InterruptedException ignored) {
        }
    }

    // ------------------------------------------------------------------

    private static final class Bufs {
        float[] l = new float[8192];
        float[] r = new float[8192];
        float[] ol = new float[8704];
        float[] or = new float[8704];
        short[] pend = new short[16384];
        int pendOff, pendLen;
        float[] pendF = new float[16384];
        int pendOffF, pendLenF;

        void ensureIn(int frames) {
            if (l.length < frames) {
                l = new float[frames];
                r = new float[frames];
            }
        }

        void ensureOut(int frames) {
            int need = frames + frames / 8 + 32;
            if (ol.length < need) {
                ol = new float[need];
                or = new float[need];
            }
        }

        void ensureShort(int n) {
            if (pend.length < n) pend = new short[n];
        }

        void ensureFloat(int n) {
            if (pendF.length < n) pendF = new float[n];
        }
    }

    private void workerMain() {
        MediaExtractor ex = null;
        MediaCodec codec = null;
        AudioTrack at = null;
        Dsp.Crossfeed cf = null;
        Dsp.Resampler rs = new Dsp.Resampler(Dsp.RATIO_432);
        Bufs bufs = new Bufs();
        MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();

        int sampleRate = 44100;
        int channels = 2;
        int pcmEnc = AudioFormat.ENCODING_PCM_16BIT;
        int trackEnc = AudioFormat.ENCODING_PCM_16BIT;
        boolean rawPassthrough = false;
        boolean inputEos = false, finished = false, finishedNotified = false;
        boolean trackPaused = true, syncPos = false;
        boolean floatOut = false, lastHra = true;
        long durUs = 0, posUs = 0, lastReportMs = -1;
        String curUri = null;
        float lastVol = -1f, lastCfAmt = -1f;
        boolean last432 = false;

        try {
            while (true) {
                String wantUri;
                boolean wantPaused, wantQuit, wantCf, want432, wantHra;
                int wantCfAmount;
                long wantSeek;
                float wantVol;
                synchronized (lock) {
                    wantUri = pendingUri;
                    wantPaused = paused;
                    wantQuit = quit;
                    wantCf = cfOn;
                    wantCfAmount = cfAmount;
                    want432 = tune432;
                    wantHra = hraOn;
                    wantVol = volume;
                    wantSeek = seekReqUs;
                    seekReqUs = -1;
                }
                if (wantQuit) break;

                // (A) nothing loaded yet -> open the requested source
                if (curUri == null) {
                    if (wantUri == null) {
                        Thread.sleep(20);
                        continue;
                    }
                    try {
                        ex = new MediaExtractor();
                        ex.setDataSource(appCtx, Uri.parse(wantUri), null);
                        int ti = -1;
                        for (int i = 0; i < ex.getTrackCount(); i++) {
                            MediaFormat f = ex.getTrackFormat(i);
                            String mime = f.getString(MediaFormat.KEY_MIME);
                            if (mime != null && mime.startsWith("audio/")) {
                                ti = i;
                                break;
                            }
                        }
                        if (ti < 0) throw new IOException("no audio track");
                        MediaFormat fmt = ex.getTrackFormat(ti);
                        String mime = fmt.getString(MediaFormat.KEY_MIME);
                        ex.selectTrack(ti);
                        durUs = fmt.containsKey(MediaFormat.KEY_DURATION) ? fmt.getLong(MediaFormat.KEY_DURATION) : 0L;
                        sampleRate = fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE) ? fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 44100;
                        channels = fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT) ? fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 2;
                        trackEnc = normalizePcmEncoding(fmt.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT));
                        rawPassthrough = "audio/raw".equals(mime);
                        codec = MediaCodec.createDecoderByType(mime);
                        boolean floatSink = wantHra && floatSupported(sampleRate) && !rawPassthrough;
                        if (floatSink) {
                            // HRA: ask the decoder for float PCM (24-bit+ sources keep their headroom).
                            fmt.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_FLOAT);
                        }
                        try {
                            codec.configure(fmt, null, null, 0);
                        } catch (Exception ce) {
                            if (!floatSink) throw ce;
                            fmt.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT);
                            codec.configure(fmt, null, null, 0);
                        }
                        codec.start();
                        pcmEnc = rawPassthrough ? trackEnc : AudioFormat.ENCODING_PCM_16BIT;
                        cf = new Dsp.Crossfeed(sampleRate);
                        rs.reset();
                        at = buildTrack(sampleRate, wantHra);
                        if (at == null) throw new IOException("AudioTrack init failed @" + sampleRate);
                        floatOut = isFloatTrack(at);
                        lastHra = wantHra;
                        lastVol = -1f;
                        lastCfAmt = -1f;
                        trackPaused = true;
                        inputEos = false;
                        finished = false;
                        finishedNotified = false;
                        posUs = 0;
                        syncPos = true;
                        lastReportMs = -1;
                        bufs = new Bufs();
                        curUri = wantUri;
                        final long durMs = durUs / 1000L;
                        final int sr = sampleRate;
                        post(new Runnable() {
                            @Override
                            public void run() {
                                cb.onTrackReady(durMs, sr);
                            }
                        });
                    } catch (Exception e) {
                        closeQuietly(codec);
                        codec = null;
                        if (ex != null) {
                            try {
                                ex.release();
                            } catch (Exception ignored) {
                            }
                            ex = null;
                        }
                        releaseTrack(at);
                        at = null;
                        curUri = null;
                        final String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                        post(new Runnable() {
                            @Override
                            public void run() {
                                cb.onError("Cannot play: " + msg);
                            }
                        });
                        synchronized (lock) {
                            if (wantUri.equals(pendingUri)) {
                                pendingUri = null;
                                paused = true;
                            }
                        }
                    }
                    continue;
                }

                // (B) source switched or cleared
                if (wantUri == null || !wantUri.equals(curUri)) {
                    closeQuietly(codec);
                    codec = null;
                    if (ex != null) {
                        try {
                            ex.release();
                        } catch (Exception ignored) {
                        }
                        ex = null;
                    }
                    releaseTrack(at);
                    at = null;
                    curUri = null;
                    finished = false;
                    continue;
                }

                // (C) seek request (works while paused too)
                if (wantSeek >= 0 && ex != null && codec != null) {
                    try {
                        if (at != null) {
                            at.pause();
                            at.flush();
                        }
                        ex.seekTo(wantSeek, MediaExtractor.SEEK_TO_CLOSEST_SYNC);
                        codec.flush();
                        codec.start();
                    } catch (Exception ignored) {
                    }
                    posUs = wantSeek;
                    syncPos = true;
                    inputEos = false;
                    finished = false;
                    finishedNotified = false;
                    bufs.pendOff = 0;
                    bufs.pendLen = 0;
                    bufs.pendOffF = 0;
                    bufs.pendLenF = 0;
                    if (cf != null) cf.reset();
                    rs.reset();
                    lastReportMs = -1;
                    if (!wantPaused && at != null) {
                        at.play();
                        trackPaused = false;
                    } else {
                        trackPaused = true;
                    }
                    continue;
                }

                // (D) paused
                if (wantPaused) {
                    if (!trackPaused && at != null) {
                        at.pause();
                        trackPaused = true;
                    }
                    Thread.sleep(20);
                    continue;
                }
                if (trackPaused && at != null && !finished) {
                    at.play();
                    trackPaused = false;
                }

                // live-updatable settings
                if (want432 != last432) {
                    last432 = want432;
                    rs.reset();
                    if (cf != null) cf.reset();
                }
                if (cf != null) {
                    float amt = wantCf ? wantCfAmount / 100f : 0f;
                    if (amt != lastCfAmt) {
                        cf.retune(sampleRate, amt);
                        lastCfAmt = amt;
                    }
                }
                // HRA toggle: swap the AudioTrack between 16-bit and 32-bit float
                if (at != null && wantHra != lastHra) {
                    lastHra = wantHra;
                    AudioTrack nt = buildTrack(sampleRate, wantHra);
                    if (nt != null) {
                        boolean wasPlaying = !trackPaused && !wantPaused;
                        releaseTrack(at);
                        at = nt;
                        floatOut = isFloatTrack(at);
                        lastVol = -1f;
                        bufs.pendOff = 0;
                        bufs.pendLen = 0;
                        bufs.pendOffF = 0;
                        bufs.pendLenF = 0;
                        if (wasPlaying) {
                            at.play();
                            trackPaused = false;
                        } else {
                            trackPaused = true;
                        }
                    }
                }
                if (at != null && wantVol != lastVol) {
                    at.setVolume(wantVol);
                    lastVol = wantVol;
                }

                // (E) drain pending PCM into the AudioTrack
                if (floatOut && bufs.pendLenF > 0) {
                    int w = at.write(bufs.pendF, bufs.pendOffF, bufs.pendLenF, AudioTrack.WRITE_NON_BLOCKING);
                    if (w > 0) {
                        bufs.pendOffF += w;
                        bufs.pendLenF -= w;
                        if (bufs.pendLenF == 0) bufs.pendOffF = 0;
                    } else if (w < 0) {
                        reportWriteError(w);
                    } else {
                        Thread.sleep(1);
                    }
                    continue;
                }
                if (!floatOut && bufs.pendLen > 0) {
                    int w = at.write(bufs.pend, bufs.pendOff, bufs.pendLen, AudioTrack.WRITE_NON_BLOCKING);
                    if (w > 0) {
                        bufs.pendOff += w;
                        bufs.pendLen -= w;
                        if (bufs.pendLen == 0) bufs.pendOff = 0;
                    } else if (w < 0) {
                        reportWriteError(w);
                    } else {
                        Thread.sleep(1);
                    }
                    continue;
                }

                // (F) stream ended and everything was played
                if (finished) {
                    if (!finishedNotified) {
                        finishedNotified = true;
                        post(new Runnable() {
                            @Override
                            public void run() {
                                cb.onEnded();
                            }
                        });
                    }
                    Thread.sleep(15);
                    continue;
                }

                // (G) decode one step
                boolean did = false;
                if (!inputEos) {
                    int inIdx = codec.dequeueInputBuffer(0);
                    if (inIdx >= 0) {
                        ByteBuffer ib = codec.getInputBuffer(inIdx);
                        int sz = ex.readSampleData(ib, 0);
                        if (sz < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputEos = true;
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sz, ex.getSampleTime(), 0);
                            ex.advance();
                        }
                        did = true;
                    }
                }
                int outIdx = codec.dequeueOutputBuffer(bi, 0);
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = codec.getOutputFormat();
                    int nsr = of.getInteger(MediaFormat.KEY_SAMPLE_RATE, 0);
                    int nch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT, 0);
                    int nenc = of.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT);
                    if (nch > 0) channels = nch;
                    // A raw passthrough decoder echoes the requested encoding without
                    // converting samples; the track format carries the real encoding.
                    pcmEnc = rawPassthrough ? trackEnc : normalizePcmEncoding(nenc);
                    if (nsr > 0 && nsr != sampleRate) {
                        sampleRate = nsr;
                        AudioTrack nt = buildTrack(sampleRate, wantHra);
                        if (nt != null) {
                            releaseTrack(at);
                            at = nt;
                            floatOut = isFloatTrack(at);
                            bufs.pendOff = 0;
                            bufs.pendLen = 0;
                            bufs.pendOffF = 0;
                            bufs.pendLenF = 0;
                            lastVol = -1f;
                            if (!wantPaused) {
                                at.play();
                                trackPaused = false;
                            } else {
                                trackPaused = true;
                            }
                        }
                        cf = new Dsp.Crossfeed(sampleRate);
                        lastCfAmt = -1f;
                    }
                    did = true;
                } else if (outIdx >= 0) {
                    if (bi.size > 0) {
                        ByteBuffer ob = codec.getOutputBuffer(outIdx);
                        int frames = pcmToStereo(ob, bi, channels, pcmEnc, bufs);
                        if (frames > 0) {
                            if (wantCf && cf != null) cf.process(bufs.l, bufs.r, frames);
                            float[] srcL, srcR;
                            int n;
                            if (want432) {
                                bufs.ensureOut(frames);
                                n = rs.process(bufs.l, bufs.r, frames, bufs.ol, bufs.or);
                                srcL = bufs.ol;
                                srcR = bufs.or;
                            } else {
                                srcL = bufs.l;
                                srcR = bufs.r;
                                n = frames;
                            }
                            if (floatOut) {
                                // HRA: hand 32-bit float straight to the AudioTrack
                                bufs.ensureFloat(n * 2);
                                float[] pendF = bufs.pendF;
                                for (int i = 0; i < n; i++) {
                                    float L = srcL[i], R = srcR[i];
                                    pendF[i * 2] = L > 1f ? 1f : (L < -1f ? -1f : L);
                                    pendF[i * 2 + 1] = R > 1f ? 1f : (R < -1f ? -1f : R);
                                }
                                bufs.pendOffF = 0;
                                bufs.pendLenF = n * 2;
                            } else {
                                bufs.ensureShort(n * 2);
                                short[] pend = bufs.pend;
                                for (int i = 0; i < n; i++) {
                                    pend[i * 2] = clamp16(srcL[i]);
                                    pend[i * 2 + 1] = clamp16(srcR[i]);
                                }
                                bufs.pendOff = 0;
                                bufs.pendLen = n * 2;
                            }

                            if (bi.presentationTimeUs >= 0) {
                                posUs = bi.presentationTimeUs;
                                if (syncPos) syncPos = false;
                            }
                            long endUs = posUs + (long) frames * 1000000L / Math.max(1, sampleRate);
                            long posMs = endUs / 1000L;
                            if (posMs >= lastReportMs + 200) {
                                lastReportMs = posMs;
                                final long rep = posMs;
                                post(new Runnable() {
                                    @Override
                                    public void run() {
                                        cb.onProgress(rep);
                                    }
                                });
                            }
                        }
                    }
                    boolean eos = (bi.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    codec.releaseOutputBuffer(outIdx, false);
                    if (eos) finished = true;
                    did = true;
                }
                if (!did) Thread.sleep(2);
            }
        } catch (Throwable t) {
            final String msg = t.getClass().getSimpleName() + (t.getMessage() != null ? ": " + t.getMessage() : "");
            post(new Runnable() {
                @Override
                public void run() {
                    cb.onError("Engine error: " + msg);
                }
            });
        } finally {
            closeQuietly(codec);
            if (ex != null) {
                try {
                    ex.release();
                } catch (Exception ignored) {
                }
            }
            releaseTrack(at);
        }
    }

    private static int pcmToStereo(ByteBuffer bb, MediaCodec.BufferInfo bi, int channels, int enc, Bufs b) {
        bb.order(ByteOrder.LITTLE_ENDIAN);
        int ch = Math.max(1, channels);
        int off = bi.offset;
        if (enc == AudioFormat.ENCODING_PCM_FLOAT) {
            int frames = bi.size / (4 * ch);
            if (frames <= 0) return 0;
            b.ensureIn(frames);
            for (int f = 0; f < frames; f++) {
                int p = off + f * 4 * ch;
                float L = bb.getFloat(p);
                float R = ch > 1 ? bb.getFloat(p + 4) : L;
                b.l[f] = L;
                b.r[f] = R;
            }
            return frames;
        } else if (enc == AudioFormat.ENCODING_PCM_32BIT) {
            int frames = bi.size / (4 * ch);
            if (frames <= 0) return 0;
            b.ensureIn(frames);
            for (int f = 0; f < frames; f++) {
                int p = off + f * 4 * ch;
                float L = bb.getInt(p) / 2147483648f;
                float R = ch > 1 ? bb.getInt(p + 4) / 2147483648f : L;
                b.l[f] = L;
                b.r[f] = R;
            }
            return frames;
        } else if (enc == AudioFormat.ENCODING_PCM_24BIT_PACKED) {
            int frames = bi.size / (3 * ch);
            if (frames <= 0) return 0;
            b.ensureIn(frames);
            for (int f = 0; f < frames; f++) {
                int p = off + f * 3 * ch;
                float L = pcm24(bb, p) / 8388608f;
                float R = ch > 1 ? pcm24(bb, p + 3) / 8388608f : L;
                b.l[f] = L;
                b.r[f] = R;
            }
            return frames;
        } else {
            int frames = bi.size / (2 * ch);
            if (frames <= 0) return 0;
            b.ensureIn(frames);
            for (int f = 0; f < frames; f++) {
                int p = off + f * 2 * ch;
                float L = bb.getShort(p) / 32768f;
                float R = ch > 1 ? bb.getShort(p + 2) / 32768f : L;
                b.l[f] = L;
                b.r[f] = R;
            }
            return frames;
        }
    }

    /** Signed 24-bit little-endian sample, sign-extended to int. */
    private static int pcm24(ByteBuffer bb, int p) {
        return (bb.get(p) & 0xFF) | ((bb.get(p + 1) & 0xFF) << 8) | (bb.get(p + 2) << 16);
    }

    private static int normalizePcmEncoding(int enc) {
        if (enc == AudioFormat.ENCODING_PCM_FLOAT
                || enc == AudioFormat.ENCODING_PCM_32BIT
                || enc == AudioFormat.ENCODING_PCM_24BIT_PACKED) {
            return enc;
        }
        return AudioFormat.ENCODING_PCM_16BIT;
    }

    private static short clamp16(float v) {
        int s = (int) (v * 32767f + (v >= 0 ? 0.5f : -0.5f));
        if (s > 32767) s = 32767;
        else if (s < -32768) s = -32768;
        return (short) s;
    }

    /** HRA on: try a 32-bit float sink first, fall back to 16-bit PCM. */
    private static AudioTrack buildTrack(int sr, boolean hra) {
        if (hra) {
            AudioTrack t = buildTrack(sr, AudioFormat.ENCODING_PCM_FLOAT);
            if (t != null) return t;
        }
        return buildTrack(sr, AudioFormat.ENCODING_PCM_16BIT);
    }

    private static AudioTrack buildTrack(int sr, int encoding) {
        try {
            int min = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_STEREO, encoding);
            if (min <= 0) return null;
            int bytesPerFrame = encoding == AudioFormat.ENCODING_PCM_FLOAT ? 8 : 4;
            int buf = Math.max(min * 2, sr * bytesPerFrame / 5); // roughly 200 ms
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
            AudioFormat af = new AudioFormat.Builder()
                    .setEncoding(encoding)
                    .setSampleRate(sr)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build();
            AudioTrack t = new AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(af)
                    .setBufferSizeInBytes(buf)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();
            if (t.getState() != AudioTrack.STATE_INITIALIZED) {
                t.release();
                return null;
            }
            return t;
        } catch (Throwable e) {
            return null;
        }
    }

    private static boolean isFloatTrack(AudioTrack t) {
        return t != null && t.getFormat().getEncoding() == AudioFormat.ENCODING_PCM_FLOAT;
    }

    private static final ConcurrentHashMap<Integer, Boolean> FLOAT_CACHE = new ConcurrentHashMap<>();

    /**
     * True if this device can open a 32-bit float stereo AudioTrack at the given
     * sample rate (0 = 48000). Result is cached per rate.
     */
    public static boolean floatSupported(int sampleRate) {
        int sr = sampleRate > 0 ? sampleRate : 48000;
        Boolean cached = FLOAT_CACHE.get(sr);
        if (cached != null) return cached;
        AudioTrack t = buildTrack(sr, AudioFormat.ENCODING_PCM_FLOAT);
        boolean ok = isFloatTrack(t);
        releaseTrack(t);
        FLOAT_CACHE.put(sr, ok);
        return ok;
    }

    private void reportWriteError(final int w) {
        final String msg = "AudioTrack write error " + w;
        post(new Runnable() {
            @Override
            public void run() {
                cb.onError(msg);
            }
        });
        synchronized (lock) {
            paused = true;
        }
    }

    private static void releaseTrack(AudioTrack at) {
        if (at == null) return;
        try {
            at.pause();
            at.flush();
            at.release();
        } catch (Exception ignored) {
        }
    }

    private static void closeQuietly(MediaCodec c) {
        if (c == null) return;
        try {
            c.stop();
        } catch (Exception ignored) {
        }
        try {
            c.release();
        } catch (Exception ignored) {
        }
    }

    private void post(Runnable r) {
        main.post(r);
    }
}
