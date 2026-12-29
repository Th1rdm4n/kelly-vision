package com.muse.kellyvision.data;

import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.InputStream;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

/**
 * XMLTV guide data. Parsed streaming (pull parser over the socket
 * stream — the file is never held in memory), kept only for the
 * channels we actually list and only around "now" (past 2h to
 * +48h), so a big provider file stays cheap. Queries are
 * binary-search lookups.
 */
public class Epg {
    private final Map<String, List<Program>> byChannel = new HashMap<>();

    public static Epg load(String url, Set<String> wantedEpgIds) throws Exception {
        Epg epg = new Epg();
        long now = System.currentTimeMillis();
        long from = now - 2L * 3600_000L;
        long to = now + 48L * 3600_000L;
        try (InputStream in = HttpUtil.openStream(url)) {
            XmlPullParser p = Xml.newPullParser();
            p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
            p.setInput(in, null);
            String curChannel = null;
            String curStart = null, curStop = null;
            String curTitle = null, curDesc = null, curCat = null;
            String text = null;
            int ev = p.getEventType();
            while (ev != XmlPullParser.END_DOCUMENT) {
                switch (ev) {
                    case XmlPullParser.START_TAG:
                        if ("programme".equals(p.getName())) {
                            curChannel = p.getAttributeValue(null, "channel");
                            curStart = p.getAttributeValue(null, "start");
                            curStop = p.getAttributeValue(null, "stop");
                            curTitle = null; curDesc = null; curCat = null;
                        }
                        break;
                    case XmlPullParser.TEXT:
                        text = p.getText();
                        break;
                    case XmlPullParser.END_TAG:
                        String tag = p.getName();
                        if (curChannel != null && text != null) {
                            if ("title".equals(tag) && curTitle == null) curTitle = text;
                            else if ("desc".equals(tag) && curDesc == null) curDesc = text;
                            else if ("category".equals(tag) && curCat == null) curCat = text;
                        }
                        if ("programme".equals(tag) && curChannel != null) {
                            // Per-programme guard: one malformed
                            // event is skipped, never fatal.
                            try {
                                if (wantedEpgIds == null || wantedEpgIds.contains(curChannel)) {
                                    long s = parseXmltvTime(curStart);
                                    long e = parseXmltvTime(curStop);
                                    if (s > 0 && e > s && e >= from && s <= to) {
                                        epg.byChannel.computeIfAbsent(curChannel, k -> new ArrayList<>())
                                                .add(new Program(
                                                        curTitle == null ? "" : curTitle,
                                                        curDesc == null ? "" : curDesc,
                                                        s, e, Program.genreFromCategory(curCat)));
                                    }
                                }
                            } catch (Exception ignored) { }
                            curChannel = null;
                        }
                        text = null;
                        break;
                }
                ev = p.next();
            }
        }
        for (List<Program> list : epg.byChannel.values()) {
            list.sort((a, b) -> Long.compare(a.startMs, b.startMs));
        }
        return epg;
    }

    private static final SimpleDateFormat FMT_TZ =
            new SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US);
    private static final SimpleDateFormat FMT_LOCAL =
            new SimpleDateFormat("yyyyMMddHHmmss", Locale.US);

    static long parseXmltvTime(String s) {
        if (s == null) return -1;
        s = s.trim();
        try {
            synchronized (FMT_TZ) {
                Date d = FMT_TZ.parse(s);
                if (d != null) return d.getTime();
            }
        } catch (ParseException ignored) { }
        try {
            synchronized (FMT_LOCAL) {
                FMT_LOCAL.setTimeZone(TimeZone.getDefault());
                Date d = FMT_LOCAL.parse(s);
                if (d != null) return d.getTime();
            }
        } catch (ParseException ignored) { }
        return -1;
    }

    /** Build an Epg from already-parsed data (the on-disk cache). */
    public static Epg fromMap(Map<String, List<Program>> map) {
        Epg e = new Epg();
        e.byChannel.putAll(map);
        for (List<Program> list : e.byChannel.values()) {
            list.sort((a, b) -> Long.compare(a.startMs, b.startMs));
        }
        return e;
    }

    /** EPG channel ids present in this data set (for cache writing). */
    public java.util.Set<String> channelIds() {
        return byChannel.keySet();
    }

    /** Programs stored for one EPG channel id (for cache writing). */
    public List<Program> programs(String epgId) {
        List<Program> l = byChannel.get(epgId);
        return l == null ? Collections.emptyList() : l;
    }

    private List<Program> listFor(Channel ch) {
        if (ch == null || ch.epgId == null) return Collections.emptyList();
        List<Program> l = byChannel.get(ch.epgId);
        return l == null ? Collections.emptyList() : l;
    }

    /** Program on at time t, or null. */
    public Program at(Channel ch, long t) {
        for (Program p : listFor(ch)) {
            if (t >= p.startMs && t < p.stopMs) return p;
            if (p.startMs > t) break;
        }
        return null;
    }

    public Program now(Channel ch) {
        return at(ch, System.currentTimeMillis());
    }

    /** First program starting at/after the end of `p` (or after t). */
    public Program next(Channel ch, Program p) {
        long after = p != null ? p.stopMs : System.currentTimeMillis();
        for (Program q : listFor(ch)) {
            if (q.startMs >= after - 1) return q;
        }
        return null;
    }

    /** All programs overlapping [fromMs, toMs), clipped not included. */
    public List<Program> inWindow(Channel ch, long fromMs, long toMs) {
        List<Program> out = new ArrayList<>();
        for (Program p : listFor(ch)) {
            if (p.stopMs <= fromMs) continue;
            if (p.startMs >= toMs) break;
            out.add(p);
        }
        return out;
    }

    /** First program whose stop is after t (the "current or next" one). */
    public Program currentOrNext(Channel ch, long t) {
        for (Program p : listFor(ch)) {
            if (p.stopMs > t) return p;
        }
        return null;
    }

    /**
     * One horizontal slice of a channel's guide row: either a
     * programme or a no-data gap. {@link #cells} returns slices that
     * are contiguous, non-overlapping, and together cover the whole
     * requested window, so a stretch with no EPG is a real, drawable,
     * focusable thing instead of bare background (v0.1.13 — before
     * this, only a window with NO programmes at all got a substitute
     * block; holes before, between, and after programmes rendered
     * as nothing).
     */
    public static class Cell {
        public final long startMs;
        public final long stopMs;
        /** The programme filling this slice, or null for a gap. */
        public final Program program;

        public Cell(long startMs, long stopMs, Program program) {
            this.startMs = startMs;
            this.stopMs = stopMs;
            this.program = program;
        }

        public boolean isGap() {
            return program == null;
        }
    }

    /** The channel's row over [fromMs, toMs) as programme + gap
     *  cells, clipped to the window. Overlapping programmes in bad
     *  data are flattened (the earlier one wins the overlap) so the
     *  cells never overlap. */
    public List<Cell> cells(Channel ch, long fromMs, long toMs) {
        List<Cell> out = new ArrayList<>();
        if (toMs <= fromMs) return out;
        long cursor = fromMs;
        for (Program p : inWindow(ch, fromMs, toMs)) {
            long s = Math.max(p.startMs, fromMs);
            long e = Math.min(p.stopMs, toMs);
            if (e <= s) continue;
            if (s > cursor) out.add(new Cell(cursor, s, null));
            long cs = Math.max(s, cursor);
            if (e > cs) {
                out.add(new Cell(cs, e, p));
                cursor = e;
            }
        }
        if (cursor < toMs) out.add(new Cell(cursor, toMs, null));
        return out;
    }

    /** The cell covering time t on this channel in [fromMs, toMs),
     *  or null when t is outside the window. */
    public Cell cellAt(Channel ch, long t, long fromMs, long toMs) {
        if (t < fromMs || t >= toMs) return null;
        for (Cell cell : cells(ch, fromMs, toMs)) {
            if (t >= cell.startMs && t < cell.stopMs) return cell;
        }
        return null;
    }

    /** Latest programme stop anywhere in the loaded data — the
     *  guide's forward horizon. 0 when no EPG is loaded at all. */
    public long maxStopMs() {
        long m = 0;
        for (List<Program> l : byChannel.values()) {
            for (Program p : l) if (p.stopMs > m) m = p.stopMs;
        }
        return m;
    }
}
