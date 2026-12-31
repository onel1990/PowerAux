package com.tirex.poweraux;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/** MediaStore backed music library. */
public final class Library {

    public static final class Song {
        public long id;
        public String title;
        public String artist;
        public String album;
        public long albumId;
        public long durationMs;
        public String uri;

        public String displayArtist() {
            return (artist == null || artist.trim().isEmpty() || "<unknown>".equalsIgnoreCase(artist))
                    ? "Unknown artist" : artist;
        }

        public String displayAlbum() {
            return (album == null || album.trim().isEmpty() || "<unknown>".equalsIgnoreCase(album))
                    ? "Unknown album" : album;
        }
    }

    public static final class Album {
        public long id;
        public String name;
        public String artist;
        public final List<Song> songs = new ArrayList<>();
    }

    public static final class Artist {
        public String name;
        public String key;
        public int albumCount;
        public final List<Song> songs = new ArrayList<>();
    }

    private Library() {}

    /** Queries all MusicStore audio with IS_MUSIC set, sorted by title. */
    public static List<Song> scan(Context c) {
        List<Song> out = new ArrayList<>();
        ContentResolver cr = c.getContentResolver();
        String[] cols = {
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.DURATION,
        };
        Cursor cur = null;
        try {
            cur = cr.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cols,
                    MediaStore.Audio.Media.IS_MUSIC + " != 0 AND " + MediaStore.Audio.Media.DURATION + " > 1500",
                    null, null);
            if (cur != null) {
                while (cur.moveToNext()) {
                    long id = cur.getLong(0);
                    Song s = new Song();
                    s.id = id;
                    s.title = cur.getString(1) == null ? "Unknown title" : cur.getString(1);
                    s.artist = cur.getString(2);
                    s.album = cur.getString(3);
                    s.albumId = cur.getLong(4);
                    s.durationMs = cur.getLong(5);
                    s.uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id).toString();
                    out.add(s);
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (cur != null) cur.close();
        }
        Collections.sort(out, new Comparator<Song>() {
            @Override
            public int compare(Song a, Song b) {
                int r = String.CASE_INSENSITIVE_ORDER.compare(a.title, b.title);
                return r != 0 ? r : String.CASE_INSENSITIVE_ORDER.compare(a.displayArtist(), b.displayArtist());
            }
        });
        return out;
    }

    /** Groups songs into albums, keeping MediaStore album order by name. */
    public static List<Album> albums(List<Song> songs) {
        LinkedHashMap<Long, Album> map = new LinkedHashMap<>();
        for (Song s : songs) {
            Album a = map.get(s.albumId);
            if (a == null) {
                a = new Album();
                a.id = s.albumId;
                a.name = s.displayAlbum();
                a.artist = s.displayArtist();
                map.put(s.albumId, a);
            }
            a.songs.add(s);
        }
        List<Album> res = new ArrayList<>(map.values());
        Collections.sort(res, new Comparator<Album>() {
            @Override
            public int compare(Album a, Album b) {
                return String.CASE_INSENSITIVE_ORDER.compare(a.name, b.name);
            }
        });
        return res;
    }

    /** Groups songs by displayed artist name, sorted case-insensitively. */
    public static List<Artist> artists(List<Song> songs) {
        LinkedHashMap<String, Artist> map = new LinkedHashMap<>();
        for (Song s : songs) {
            String name = s.displayArtist().trim();
            if (name.isEmpty()) name = "Unknown artist";
            String key = name.toLowerCase(Locale.ROOT);
            Artist a = map.get(key);
            if (a == null) {
                a = new Artist();
                a.name = name;
                a.key = key;
                map.put(key, a);
            }
            a.songs.add(s);
        }
        for (Artist a : map.values()) {
            HashSet<Long> albumIds = new HashSet<>();
            for (Song s : a.songs) albumIds.add(s.albumId);
            a.albumCount = albumIds.size();
        }
        List<Artist> res = new ArrayList<>(map.values());
        Collections.sort(res, new Comparator<Artist>() {
            @Override
            public int compare(Artist a, Artist b) {
                return String.CASE_INSENSITIVE_ORDER.compare(a.name, b.name);
            }
        });
        return res;
    }

    public static String fmtDuration(long ms) {
        long s = Math.max(0, ms / 1000);
        long h = s / 3600;
        long m = (s % 3600) / 60;
        long sec = s % 60;
        if (h > 0) return String.format("%d:%02d:%02d", h, m, sec);
        return String.format("%d:%02d", m, sec);
    }
}
