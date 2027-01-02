package com.tirex.poweraux;

import android.content.Context;
import android.content.SharedPreferences;

/** Tiny wrapper around SharedPreferences for all app settings. */
public final class Prefs {
    private static final String FILE = "poweraux";

    private final SharedPreferences sp;

    public Prefs(Context c) {
        sp = c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    // --- appearance
    public int themeMode() { return sp.getInt("theme_mode", 0); }           // 0 system, 1 light, 2 dark
    public void setThemeMode(int v) { sp.edit().putInt("theme_mode", v).apply(); }

    public int themeSeed() { return sp.getInt("theme_seed", Theme.DEFAULT_SEED); } // -1 = wallpaper
    public void setThemeSeed(int v) { sp.edit().putInt("theme_seed", v).apply(); }

    // --- audio fx
    public boolean crossfeed() { return sp.getBoolean("crossfeed", false); }
    public void setCrossfeed(boolean v) { sp.edit().putBoolean("crossfeed", v).apply(); }

    public int crossfeedAmount() { return sp.getInt("cf_amount", 50); }     // 0..100
    public void setCrossfeedAmount(int v) { sp.edit().putInt("cf_amount", v).apply(); }

    public boolean tune432() { return sp.getBoolean("tune432", false); }
    public void setTune432(boolean v) { sp.edit().putBoolean("tune432", v).apply(); }

    /** HRA engine: 32-bit float pipeline, float AudioTrack at the source rate. On by default. */
    public boolean hra() { return sp.getBoolean("hra", true); }
    public void setHra(boolean v) { sp.edit().putBoolean("hra", v).apply(); }

    // --- playback
    public boolean shuffle() { return sp.getBoolean("shuffle", false); }
    public void setShuffle(boolean v) { sp.edit().putBoolean("shuffle", v).apply(); }

    public int repeat() { return sp.getInt("repeat", 0); }                  // 0 off, 1 all, 2 one
    public void setRepeat(int v) { sp.edit().putInt("repeat", v).apply(); }

    // --- misc
    public boolean permAsked() { return sp.getBoolean("perm_asked", false); }
    public void setPermAsked(boolean v) { sp.edit().putBoolean("perm_asked", v).apply(); }

    // --- player
    public float volume() { return sp.getFloat("volume", 1f); }
    public void setVolume(float v) { sp.edit().putFloat("volume", Math.max(0f, Math.min(1f, v))).apply(); }

    public boolean isFavorite(long songId) {
        return sp.getStringSet("favs", java.util.Collections.<String>emptySet())
                .contains(String.valueOf(songId));
    }

    public void setFavorite(long songId, boolean on) {
        java.util.Set<String> cur = new java.util.HashSet<>(
                sp.getStringSet("favs", java.util.Collections.<String>emptySet()));
        if (on) cur.add(String.valueOf(songId));
        else cur.remove(String.valueOf(songId));
        sp.edit().putStringSet("favs", cur).apply();
    }
}
