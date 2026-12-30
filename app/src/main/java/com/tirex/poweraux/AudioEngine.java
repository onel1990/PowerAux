package com.tirex.poweraux;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Decode -> DSP (crossfeed, 432 Hz resample) -> PCM AudioTrack pipeline.
 * One worker thread owns all media objects; control calls only flip flags.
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
        boolean inputEos = false, finished = false, finishedNotified = false;
        boolean trackPaused = true, syncPos = false;
        long durUs = 0, posUs = 0, lastReportMs = -1;
        String curUri = null;
        float lastVol = -1f, lastCfAmt = -1f;
        boolean last432 = false;

        try {
            while (true) {
                String wantUri;
                boolean wantPaused, wantQuit, wantCf, want432;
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
                        codec = MediaCodec.createDecoderByType(mime);
                        codec.configure(fmt, null, null, 0);
                        codec.start();
                        durUs = fmt.containsKey(MediaFormat.KEY_DURATION) ? fmt.getLong(MediaFormat.KEY_DURATION) : 0L;
                        sampleRate = fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE) ? fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 44100;
                        channels = fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT) ? fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 2;
                        pcmEnc = AudioFormat.ENCODING_PCM_16BIT;
                        cf = new Dsp.Crossfeed(sampleRate);
                        rs.reset();
                        at = buildTrack(sampleRate);
                        if (at == null) throw new IOException("AudioTrack init failed @" + sampleRate);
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
                if (at != null && wantVol != lastVol) {
                    at.setVolume(wantVol);
                    lastVol = wantVol;
                }

                // (E) drain pending PCM into the AudioTrack
                if (bufs.pendLen > 0) {
                    int w = at.write(bufs.pend, bufs.pendOff, bufs.pendLen, AudioTrack.WRITE_NON_BLOCKING);
                    if (w > 0) {
                        bufs.pendOff += w;
                        bufs.pendLen -= w;
                        if (bufs.pendLen == 0) bufs.pendOff = 0;
                    } else if (w < 0) {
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
                    pcmEnc = (nenc == AudioFormat.ENCODING_PCM_FLOAT || nenc == AudioFormat.ENCODING_PCM_16BIT)
                            ? nenc : AudioFormat.ENCODING_PCM_16BIT;
                    if (nsr > 0 && nsr != sampleRate) {
                        sampleRate = nsr;
                        AudioTrack nt = buildTrack(sampleRate);
                        if (nt != null) {
                            releaseTrack(at);
                            at = nt;
                            lastVol = -1f;
                            if (!wantPaused) {
                                at.play();
                                trackPaused = false;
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
                            bufs.ensureShort(n * 2);
                            short[] pend = bufs.pend;
                            for (int i = 0; i < n; i++) {
                                pend[i * 2] = clamp16(srcL[i]);
                                pend[i * 2 + 1] = clamp16(srcR[i]);
                            }
                            bufs.pendOff = 0;
                            bufs.pendLen = n * 2;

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

    private static short clamp16(float v) {
        int s = (int) (v * 32767f + (v >= 0 ? 0.5f : -0.5f));
        if (s > 32767) s = 32767;
        else if (s < -32768) s = -32768;
        return (short) s;
    }

    private AudioTrack buildTrack(int sr) {
        try {
            int min = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
            if (min <= 0) return null;
            int buf = Math.max(min * 2, sr * 4 / 5); // roughly 200 ms
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
            AudioFormat af = new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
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
