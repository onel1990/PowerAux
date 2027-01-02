package com.tirex.poweraux;

import android.content.ContentUris;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.util.Size;
import android.widget.ImageView;

import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Async album art loader with an in-memory LRU cache. */
public final class ArtLoader {

    private static final int MAX_BYTES = 24 * 1024 * 1024;
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(MAX_BYTES) {
        @Override
        protected int sizeOf(String key, Bitmap b) {
            return Math.max(1, b.getByteCount());
        }
    };
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private ArtLoader() {}

    /** Receives the decoded art bitmap on the main thread (null when the song has no art). */
    public interface Callback {
        void onBitmap(Bitmap b);
    }

    /** Delivers raw art to a custom view; callback always fires, with null when there is no art. */
    public static void load(final Context ctx, final Library.Song song, final int sizePx,
                            final Callback cb) {
        final String key = "raw@" + song.albumId + "@" + sizePx;
        Bitmap hit = CACHE.get(key);
        if (hit != null) {
            cb.onBitmap(hit);
            return;
        }
        final Context app = ctx.getApplicationContext();
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                final Bitmap b = loadBitmap(app, song, sizePx);
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        if (b != null) CACHE.put(key, b);
                        cb.onBitmap(b);
                    }
                });
            }
        });
    }

    public static void bind(final ImageView view, final String baseKey, final Library.Song song,
                            final int sizePx, final Drawable placeholder) {
        final String key = baseKey + "@" + sizePx;
        view.setTag(key);
        Bitmap hit = CACHE.get(key);
        if (hit != null) {
            view.setImageBitmap(hit);
            return;
        }
        view.setImageDrawable(placeholder);
        final Context app = view.getContext().getApplicationContext();
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                final Bitmap b = loadBitmap(app, song, sizePx);
                if (b == null) return;
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        CACHE.put(key, b);
                        if (key.equals(view.getTag())) view.setImageBitmap(b);
                    }
                });
            }
        });
    }

    private static Bitmap loadBitmap(Context ctx, Library.Song song, int sizePx) {
        Uri uri = Uri.parse(song.uri);
        Bitmap b = null;

        if (Build.VERSION.SDK_INT >= 29) {
            try {
                b = ctx.getContentResolver().loadThumbnail(uri, new Size(sizePx, sizePx), null);
            } catch (Throwable ignored) {
            }
        }
        if (b == null) {
            try {
                Uri art = ContentUris.withAppendedId(
                        Uri.parse("content://media/external/audio/albumart"), song.albumId);
                InputStream in = ctx.getContentResolver().openInputStream(art);
                if (in != null) {
                    try {
                        b = BitmapFactory.decodeStream(in);
                    } finally {
                        in.close();
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        if (b == null) {
            MediaMetadataRetriever mmr = new MediaMetadataRetriever();
            try {
                mmr.setDataSource(ctx, uri);
                byte[] data = mmr.getEmbeddedPicture();
                if (data != null) b = BitmapFactory.decodeByteArray(data, 0, data.length);
            } catch (Throwable ignored) {
            } finally {
                try {
                    mmr.release();
                } catch (Throwable ignored) {
                }
            }
        }
        if (b == null) return null;

        int w = b.getWidth();
        int h = b.getHeight();
        int m = Math.max(w, h);
        if (m > sizePx && m > 0) {
            float sc = (float) sizePx / m;
            Bitmap nb = Bitmap.createScaledBitmap(b, Math.max(1, Math.round(w * sc)),
                    Math.max(1, Math.round(h * sc)), true);
            if (nb != b) b.recycle();
            b = nb;
        }
        return b;
    }
}
