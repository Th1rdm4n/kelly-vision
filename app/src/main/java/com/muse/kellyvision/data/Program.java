package com.muse.kellyvision.data;

/** One EPG programme on one channel. Times are epoch milliseconds. */
public class Program {
    public static final int GENRE_GENERAL = 0;
    public static final int GENRE_NEWS = 1;
    public static final int GENRE_MOVIE = 2;
    public static final int GENRE_SPORTS = 3;

    public String title;
    public String desc;
    public long startMs;
    public long stopMs;
    public int genre = GENRE_GENERAL;

    public Program(String title, String desc, long startMs, long stopMs, int genre) {
        this.title = title;
        this.desc = desc;
        this.startMs = startMs;
        this.stopMs = stopMs;
        this.genre = genre;
    }

    /** Map an XMLTV <category> string to a guide colour genre. */
    public static int genreFromCategory(String cat) {
        if (cat == null) return GENRE_GENERAL;
        String c = cat.toLowerCase();
        if (c.contains("news")) return GENRE_NEWS;
        if (c.contains("movie") || c.contains("film") || c.contains("cinema")) return GENRE_MOVIE;
        if (c.contains("sport")) return GENRE_SPORTS;
        return GENRE_GENERAL;
    }
}
