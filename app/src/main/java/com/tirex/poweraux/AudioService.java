package com.tirex.poweraux;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Foreground playback service: queue, MediaSession, notification, audio focus. */
public final class AudioService extends Service implements AudioEngine.Callback {

    public static final String ACTION_TOGGLE = "com.tirex.poweraux.TOGGLE";
    public static final String ACTION_NEXT = "com.tirex.poweraux.NEXT";
    public static final String ACTION_PREV = "com.tirex.poweraux.PREV";
    public static final String ACTION_STOP = "com.tirex.poweraux.STOP";

    private static final String CHANNEL = "playback";
    private static final int NOTIF_ID = 1;

    public interface Listener {
        void onServiceUpdate();
    }

    private static AudioService inst;

    public static AudioService get() {
        return inst;
    }

    private final List<Library.Song> queue = new ArrayList<>();
    private final List<Integer> order = new ArrayList<>();
    private int orderPos = 0;
    private int repeat = 0;
    private boolean shuffle = false;
    private boolean playing = false;
    private boolean prepared = false;
    private boolean fg = false;
    private boolean resumeOnFocus = false;
    private boolean cfOn = false;
    private int cfAmount = 50;
    private boolean tune432 = false;
    private boolean hra = true;
    private long posMs = 0;
    private long durationMs = 0;

    private AudioEngine engine;
    private Prefs prefs;
    private MediaSession session;
    private AudioManager am;
    private AudioFocusRequest focusReq;
    private NotificationManager nm;
    private Listener listener;
    private BroadcastReceiver noisy;
    private final Handler main = new Handler(Looper.getMainLooper());

    // ------------------------------------------------------------------
    // lifecycle
    // ------------------------------------------------------------------

    @Override
    public void onCreate() {
        super.onCreate();
        inst = this;
        prefs = new Prefs(this);
        repeat = prefs.repeat();
        shuffle = prefs.shuffle();
        cfOn = prefs.crossfeed();
        cfAmount = prefs.crossfeedAmount();
        tune432 = prefs.tune432();
        hra = prefs.hra();

        engine = new AudioEngine(this, this);
        engine.setCrossfeed(cfOn, cfAmount);
        engine.setTuning432(tune432);
        engine.setHra(hra);
        engine.setVolume(prefs.volume());

        nm = getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Playback", NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(ch);

        am = getSystemService(AudioManager.class);

        session = new MediaSession(this, "PowerAux");
        session.setCallback(new MediaSession.Callback() {
            @Override
            public void onPlay() {
                play();
            }

            @Override
            public void onPause() {
                pause();
            }

            @Override
            public void onSkipToNext() {
                next();
            }

            @Override
            public void onSkipToPrevious() {
                prev();
            }

            @Override
            public void onSeekTo(long pos) {
                seekTo(pos);
            }

            @Override
            public void onStop() {
                stopPlayback();
            }
        });
        session.setActive(true);

        noisy = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction()) && playing) {
                    pause();
                }
            }
        };
        IntentFilter f = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(noisy, f, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(noisy, f);
        }

        session.setMetadata(null);
        session.setPlaybackState(new PlaybackState.Builder()
                .setState(PlaybackState.STATE_STOPPED, 0, 0f)
                .build());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent == null ? null : intent.getAction();
        if (ACTION_TOGGLE.equals(a)) {
            togglePlay();
        } else if (ACTION_NEXT.equals(a)) {
            next();
        } else if (ACTION_PREV.equals(a)) {
            prev();
        } else if (ACTION_STOP.equals(a)) {
            stopPlayback();
        }
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        inst = null;
        if (engine != null) engine.release();
        if (session != null) {
            session.setActive(false);
            session.release();
        }
        if (am != null && focusReq != null) am.abandonAudioFocusRequest(focusReq);
        try {
            if (noisy != null) unregisterReceiver(noisy);
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }

    public void setListener(Listener l) {
        listener = l;
    }

    private void notifyListener() {
        if (listener != null) listener.onServiceUpdate();
    }

    // ------------------------------------------------------------------
    // queue control
    // ------------------------------------------------------------------

    public void playQueue(List<Library.Song> songs, int startIndex) {
        if (songs == null || songs.isEmpty()) return;
        queue.clear();
        queue.addAll(songs);
        int idx = Math.max(0, Math.min(startIndex, queue.size() - 1));
        buildOrder(idx);
        startTrackAt(orderPos, true);
    }

    private void buildOrder(int pos) {
        order.clear();
        int n = queue.size();
        if (!shuffle) {
            for (int i = 0; i < n; i++) order.add(i);
            orderPos = pos;
        } else {
            List<Integer> rest = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                if (i != pos) rest.add(i);
            }
            Collections.shuffle(rest);
            order.add(pos);
            order.addAll(rest);
            orderPos = 0;
        }
    }

    private void startTrackAt(int op, boolean autoPlay) {
        if (op < 0 || op >= order.size()) return;
        orderPos = op;
        Library.Song s = queue.get(order.get(orderPos));
        prepared = false;
        posMs = 0;
        durationMs = s.durationMs;
        engine.setSource(s.uri);
        if (autoPlay) {
            playing = true;
            requestFocus();
            engine.play();
        }
        updateSession();
        updateNotification();
        notifyListener();
    }

    public void play() {
        if (queue.isEmpty()) return;
        if (durationMs > 0 && posMs >= durationMs - 300) {
            restartCurrent();
            return;
        }
        playing = true;
        requestFocus();
        engine.play();
        updateSession();
        updateNotification();
        notifyListener();
    }

    public void pause() {
        playing = false;
        resumeOnFocus = false;
        engine.pause();
        updateSession();
        updateNotification();
        notifyListener();
    }

    public void togglePlay() {
        if (queue.isEmpty()) return;
        if (playing) pause();
        else play();
    }

    public void next() {
        nextInternal(false);
    }

    private void nextInternal(boolean auto) {
        if (queue.isEmpty()) return;
        if (auto && repeat == 2) {
            restartCurrent();
            return;
        }
        int op = orderPos + 1;
        if (op < order.size()) {
            startTrackAt(op, true);
            return;
        }
        if (repeat == 1 || !auto) {
            startTrackAt(0, true);
            return;
        }
        playing = false;
        posMs = durationMs;
        engine.pause();
        updateSession();
        updateNotification();
        notifyListener();
    }

    private void restartCurrent() {
        posMs = 0;
        engine.seekTo(0);
        playing = true;
        requestFocus();
        engine.play();
        updateSession();
        updateNotification();
        notifyListener();
    }

    public void prev() {
        if (queue.isEmpty()) return;
        if (posMs > 3000) {
            seekTo(0);
            return;
        }
        int op = orderPos - 1;
        if (op < 0) op = repeat == 1 ? order.size() - 1 : 0;
        startTrackAt(op, true);
    }

    public void seekTo(long ms) {
        if (queue.isEmpty()) return;
        long d = Math.max(0, ms);
        engine.seekTo(d);
        posMs = d;
        notifyListener();
    }

    public void stopPlayback() {
        playing = false;
        prepared = false;
        resumeOnFocus = false;
        engine.setSource(null);
        queue.clear();
        order.clear();
        orderPos = 0;
        posMs = 0;
        durationMs = 0;
        if (session != null) {
            session.setMetadata(null);
            session.setPlaybackState(new PlaybackState.Builder()
                    .setState(PlaybackState.STATE_STOPPED, 0, 0f)
                    .build());
        }
        if (fg) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            fg = false;
        }
        if (nm != null) nm.cancel(NOTIF_ID);
        notifyListener();
    }

    // ------------------------------------------------------------------
    // settings / fx
    // ------------------------------------------------------------------

    public void setShuffle(boolean on) {
        if (shuffle == on) return;
        shuffle = on;
        prefs.setShuffle(on);
        if (!order.isEmpty() && !queue.isEmpty()) {
            int cur = order.get(orderPos);
            buildOrder(cur);
        }
        updateSession();
        notifyListener();
    }

    public void setRepeat(int mode) {
        repeat = Math.max(0, Math.min(2, mode));
        prefs.setRepeat(repeat);
        notifyListener();
    }

    public void setCrossfeed(boolean on, int amount) {
        cfOn = on;
        cfAmount = Math.max(0, Math.min(100, amount));
        prefs.setCrossfeed(on);
        prefs.setCrossfeedAmount(cfAmount);
        engine.setCrossfeed(cfOn, cfAmount);
    }

    public void setTuning432(boolean on) {
        tune432 = on;
        prefs.setTune432(on);
        engine.setTuning432(on);
    }

    public void setHra(boolean on) {
        hra = on;
        prefs.setHra(on);
        engine.setHra(on);
    }

    // ------------------------------------------------------------------
    // state getters
    // ------------------------------------------------------------------

    public Library.Song current() {
        if (queue.isEmpty() || order.isEmpty()) return null;
        return queue.get(order.get(orderPos));
    }

    public boolean isPlaying() {
        return playing;
    }

    public boolean isPrepared() {
        return prepared;
    }

    public long positionMs() {
        return posMs;
    }

    public long durationMs() {
        return durationMs;
    }

    public boolean isShuffle() {
        return shuffle;
    }

    public int repeatMode() {
        return repeat;
    }

    public boolean crossfeed() {
        return cfOn;
    }

    public int crossfeedAmount() {
        return cfAmount;
    }

    public boolean tune432() {
        return tune432;
    }

    public boolean hra() {
        return hra;
    }

    /** App volume 0..1 (independent of the system media stream gain). */
    public void setVolume(float v) {
        float c = Math.max(0f, Math.min(1f, v));
        engine.setVolume(c);
        prefs.setVolume(c);
    }

    public float volume() {
        return prefs.volume();
    }

    /** Queue in playback order (shuffle order included) for the Up Next list. */
    public List<Library.Song> queueInOrder() {
        List<Library.Song> out = new ArrayList<>();
        for (int i = 0; i < order.size(); i++) out.add(queue.get(order.get(i)));
        return out;
    }

    public int queuePos() {
        return orderPos;
    }

    public void jumpToQueuePos(int i) {
        if (i < 0 || i >= order.size()) return;
        startTrackAt(i, true);
    }

    // ------------------------------------------------------------------
    // engine callbacks (main thread)
    // ------------------------------------------------------------------

    @Override
    public void onTrackReady(long dur, int sampleRate) {
        prepared = true;
        if (dur > 0) durationMs = dur;
        updateSession();
        notifyListener();
    }

    @Override
    public void onProgress(long p) {
        posMs = p;
    }

    @Override
    public void onEnded() {
        nextInternal(true);
    }

    @Override
    public void onError(String message) {
        playing = false;
        prepared = false;
        updateSession();
        updateNotification();
        notifyListener();
    }

    // ------------------------------------------------------------------
    // audio focus
    // ------------------------------------------------------------------

    private AudioAttributes attrs() {
        return new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
    }

    private void requestFocus() {
        if (am == null) return;
        if (focusReq == null) {
            focusReq = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(attrs())
                    .setAcceptsDelayedFocusGain(false)
                    .setOnAudioFocusChangeListener(new AudioManager.OnAudioFocusChangeListener() {
                        @Override
                        public void onAudioFocusChange(int change) {
                            switch (change) {
                                case AudioManager.AUDIOFOCUS_LOSS:
                                    if (playing) pause();
                                    break;
                                case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
                                    if (playing) {
                                        pause();
                                        resumeOnFocus = true;
                                    }
                                    break;
                                case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
                                    engine.setVolume(0.25f);
                                    break;
                                case AudioManager.AUDIOFOCUS_GAIN:
                                    engine.setVolume(1f);
                                    if (resumeOnFocus) {
                                        resumeOnFocus = false;
                                        play();
                                    }
                                    break;
                                default:
                                    break;
                            }
                        }
                    })
                    .build();
        }
        am.requestAudioFocus(focusReq);
    }

    // ------------------------------------------------------------------
    // session / notification
    // ------------------------------------------------------------------

    private void updateSession() {
        if (session == null) return;
        Library.Song s = current();
        if (s == null) {
            session.setMetadata(null);
            session.setPlaybackState(new PlaybackState.Builder()
                    .setState(PlaybackState.STATE_STOPPED, 0, 0f)
                    .build());
            return;
        }
        MediaMetadata md = new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, s.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, s.displayArtist())
                .putString(MediaMetadata.METADATA_KEY_ALBUM, s.displayAlbum())
                .putLong(MediaMetadata.METADATA_KEY_DURATION, Math.max(durationMs, s.durationMs))
                .build();
        session.setMetadata(md);
        long actions = PlaybackState.ACTION_PLAY
                | PlaybackState.ACTION_PAUSE
                | PlaybackState.ACTION_PLAY_PAUSE
                | PlaybackState.ACTION_SKIP_TO_NEXT
                | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                | PlaybackState.ACTION_SEEK_TO
                | PlaybackState.ACTION_STOP;
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(actions)
                .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                        posMs, playing ? 1f : 0f)
                .build());
        main.removeCallbacks(posTick);
        if (playing) main.postDelayed(posTick, 1000);
    }

    /** keeps the MediaSession position (lock screen / system UI seek bar) fresh while playing */
    private final Runnable posTick = new Runnable() {
        @Override
        public void run() {
            if (playing && current() != null) updateSession();
        }
    };

    private PendingIntent svcPi(String action) {
        Intent i = new Intent(this, AudioService.class).setAction(action);
        return PendingIntent.getService(this, action.hashCode(), i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private PendingIntent openPi() {
        Intent i = new Intent(this, MainActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(this, 100, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification buildNotification() {
        Library.Song s = current();
        if (s == null) return null;
        Notification.Builder b = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle(s.title)
                .setContentText(s.displayArtist())
                .setSubText(s.displayAlbum())
                .setContentIntent(openPi())
                .setDeleteIntent(svcPi(ACTION_STOP))
                .setOngoing(playing)
                .setShowWhen(false)
                .setOnlyAlertOnce(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC);
        b.addAction(new Notification.Action.Builder(
                Icon.createWithResource(this, R.drawable.ic_prev), "Previous", svcPi(ACTION_PREV)).build());
        b.addAction(new Notification.Action.Builder(
                Icon.createWithResource(this, playing ? R.drawable.ic_pause : R.drawable.ic_play),
                playing ? "Pause" : "Play", svcPi(ACTION_TOGGLE)).build());
        b.addAction(new Notification.Action.Builder(
                Icon.createWithResource(this, R.drawable.ic_next), "Next", svcPi(ACTION_NEXT)).build());
        b.setStyle(new Notification.MediaStyle()
                .setMediaSession(session.getSessionToken())
                .setShowActionsInCompactView(0, 1, 2));
        return b.build();
    }

    private void updateNotification() {
        Library.Song s = current();
        if (s == null) return;
        Notification n = buildNotification();
        if (n == null) return;
        if (playing) {
            if (!fg) {
                if (Build.VERSION.SDK_INT >= 29) {
                    startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
                } else {
                    startForeground(NOTIF_ID, n);
                }
                fg = true;
            } else {
                nm.notify(NOTIF_ID, n);
            }
        } else {
            nm.notify(NOTIF_ID, n);
        }
    }
}
