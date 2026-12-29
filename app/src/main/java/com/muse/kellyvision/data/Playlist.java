package com.muse.kellyvision.data;

import android.util.JsonReader;
import android.util.JsonToken;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The channel catalog, loaded STREAMING and filtered as it arrives.
 *
 * Why streaming (v0.1.8): the old loader read the whole
 * get.php?type=m3u_plus response into one String and built a Channel
 * for every entry in it — live channels plus the provider's entire
 * VOD library, tens of thousands of entries. On a real panel that is
 * an OutOfMemoryError, and because the loader threads only caught
 * Exception (an OOM is an Error), the process died on every launch.
 * See BUILD_NOTES.md (v0.1.8 audit).
 *
 * Now: only channels in the config's categories (main + 24/7) are
 * ever retained; everything else is discarded as the bytes stream
 * past. Nothing in here ever holds a full response in memory. All
 * methods block — call from a background thread.
 */
public class Playlist {
    public final List<Channel> channels = new ArrayList<>();
    /** Category name -> channels, in playlist order. */
    public final Map<String, List<Channel>> byCategory = new LinkedHashMap<>();
    /** EPG URL advertised by the M3U header (url-tvg), if any. */
    public String headerEpgUrl;

    /** Categories worth retaining: the config's main + 24/7 lists. */
    public static Set<String> wantedCategories(Config cfg) {
        Set<String> out = new HashSet<>();
        for (Config.MainEntry me : cfg.mainList) out.add(me.category);
        out.addAll(cfg.guide247);
        return out;
    }

    /**
     * Load the catalog for a config from the network, streaming.
     * Xtream configs go through the player_api (live-only, the same
     * source the setup app uses); M3U configs stream-parse the
     * playlist URL line by line.
     */
    public static Playlist load(Config cfg) throws IOException {
        Set<String> wanted = wantedCategories(cfg);
        if (Config.TYPE_XTREAM.equals(cfg.serviceType)) {
            if (cfg.xtreamHost == null) throw new IOException("No service host");
            return loadXtream(cfg, wanted);
        }
        if (cfg.m3uUrl == null || cfg.m3uUrl.isEmpty()) {
            throw new IOException("No playlist URL");
        }
        try (InputStream in = HttpUtil.openStream(cfg.m3uUrl)) {
            return parseM3u(in, wanted);
        }
    }

    /** Load the catalog back from the on-disk cache file (streaming). */
    public static Playlist loadCache(File f, Config cfg) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            return parseM3u(in, wantedCategories(cfg));
        }
    }

    // ---------------- Xtream player_api (streaming JSON) ----------------

    private static Playlist loadXtream(Config cfg, Set<String> wanted) throws IOException {
        Map<String, String> catNames;
        try (InputStream in = HttpUtil.openStream(cfg.playerApiUrl("get_live_categories"))) {
            catNames = parseXtreamCategories(in);
        }
        if (catNames.isEmpty()) throw new IOException("Service listed no categories");
        Playlist p;
        try (InputStream in = HttpUtil.openStream(cfg.playerApiUrl("get_live_streams"))) {
            p = parseXtreamStreams(in, cfg, catNames, wanted);
        }
        if (p.channels.isEmpty()) throw new IOException("Service listed no live channels");
        return p;
    }

    /**
     * Stream-parse the get_live_categories answer into an
     * id -> name map. Categories are few; the map is small.
     */
    static Map<String, String> parseXtreamCategories(InputStream in) throws IOException {
        Map<String, String> catNames = new LinkedHashMap<>();
        try (JsonReader r = newReader(in)) {
            if (r.peek() == JsonToken.BEGIN_ARRAY) {
                r.beginArray();
                while (r.hasNext()) {
                    String id = null, name = null;
                    try {
                        r.beginObject();
                        while (r.hasNext()) {
                            String field = r.nextName();
                            if ("category_id".equals(field)) id = flexString(r);
                            else if ("category_name".equals(field)) name = flexString(r);
                            else r.skipValue();
                        }
                        r.endObject();
                    } catch (Exception e) {
                        skipQuietly(r);
                    }
                    if (id != null && name != null) catNames.put(id, name);
                }
                r.endArray();
            }
        }
        return catNames;
    }

    /**
     * Stream-parse the get_live_streams answer, retaining only
     * channels in wanted categories and discarding the rest as the
     * bytes flow past — the answer can carry tens of thousands of
     * entries and is never held whole.
     */
    static Playlist parseXtreamStreams(InputStream in, Config cfg,
                                       Map<String, String> catNames,
                                       Set<String> wanted) throws IOException {
        Playlist p = new Playlist();
        Set<String> seen = new HashSet<>(); // category + \0 + key, first wins
        try (JsonReader r = newReader(in)) {
            if (r.peek() != JsonToken.BEGIN_ARRAY) {
                throw new IOException("Service answered in a way I don't understand");
            }
            r.beginArray();
            while (r.hasNext()) {
                String name = null, streamId = null, icon = null, epgId = null, catId = null;
                try {
                    r.beginObject();
                    while (r.hasNext()) {
                        String field = r.nextName();
                        switch (field) {
                            case "name": name = flexString(r); break;
                            case "stream_id": streamId = flexString(r); break;
                            case "stream_icon": icon = flexString(r); break;
                            case "epg_channel_id": epgId = flexString(r); break;
                            case "category_id": catId = flexString(r); break;
                            default: r.skipValue();
                        }
                    }
                    r.endObject();
                } catch (Exception e) {
                    // One malformed entry must never kill the load.
                    skipQuietly(r);
                    continue;
                }
                if (name == null || name.trim().isEmpty()
                        || streamId == null || streamId.trim().isEmpty()) continue;
                String category = catId == null ? null : catNames.get(catId);
                if (category == null) category = "Channels";
                if (!wanted.contains(category)) continue; // discard as it streams
                String epg = emptyToNull(epgId == null ? null : epgId.trim());
                Channel ch = new Channel(
                        keyFor(epg, name),
                        epg,
                        name.trim(),
                        category,
                        cfg.xtreamHlsUrl(streamId.trim()),
                        emptyToNull(icon == null ? null : icon.trim()));
                if (seen.add(category + "\0" + ch.key)) p.add(ch);
            }
            r.endArray();
        }
        return p;
    }

    private static JsonReader newReader(InputStream in) {
        JsonReader r = new JsonReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        // Real panels are sloppy (stray text, single quotes, …).
        r.setLenient(true);
        return r;
    }

    /**
     * Read a JSON value that panels variously send as a string, a
     * number, a boolean, or null — the player_api is not consistent
     * about quoting ids.
     */
    private static String flexString(JsonReader r) throws IOException {
        JsonToken t = r.peek();
        switch (t) {
            case STRING:
            case NUMBER:
                return r.nextString();
            case BOOLEAN:
                return String.valueOf(r.nextBoolean());
            case NULL:
                r.nextNull();
                return null;
            default:
                r.skipValue();
                return null;
        }
    }

    private static void skipQuietly(JsonReader r) {
        try { r.skipValue(); } catch (Exception ignored) { }
    }

    // ---------------- M3U (streaming, line by line) ----------------

    /**
     * Stream-parse M3U/M3U-Plus from an open stream. Only channels in
     * {@code wanted} categories are retained; VOD entries (movies and
     * series episodes) are filtered out with the same URL rules the
     * setup app uses. Channel keys follow CONFIG.md: the tvg-id when
     * present, else "name:" + the lowercased name.
     */
    public static Playlist parseM3u(InputStream in, Set<String> wanted) throws IOException {
        Playlist p = new Playlist();
        Set<String> seen = new HashSet<>(); // category + \0 + key, first wins
        BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String line;
        Pending pend = null;
        while ((line = r.readLine()) != null) {
            line = line.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#EXTM3U")) {
                p.headerEpgUrl = firstNonEmpty(
                        attr(line, "url-tvg"), attr(line, "x-tvg-url"));
            } else if (line.startsWith("#EXTINF")) {
                pend = new Pending();
                pend.epgId = attr(line, "tvg-id");
                pend.logo = attr(line, "tvg-logo");
                pend.group = attr(line, "group-title");
                pend.name = extinfName(line);
            } else if (line.startsWith("#")) {
                // Other directives ignored; a pending EXTINF stays
                // pending until its URL line.
            } else if (pend != null) {
                String category = pend.group == null || pend.group.isEmpty()
                        ? "Channels" : pend.group;
                if (wanted.contains(category) && !isVodUrl(line)) {
                    String epg = emptyToNull(pend.epgId);
                    Channel ch = new Channel(
                            keyFor(epg, pend.name),
                            epg,
                            pend.name,
                            category,
                            line,
                            emptyToNull(pend.logo));
                    if (seen.add(category + "\0" + ch.key)) p.add(ch);
                }
                pend = null;
            }
        }
        return p;
    }

    /** Display name of an #EXTINF line: the text after the attrs. */
    private static String extinfName(String line) {
        // Walk the key="value" pairs after the duration token; the
        // name is whatever follows the last pair (minus its comma).
        int i = line.indexOf(':') + 1;
        int n = line.length();
        while (i < n) {
            char c = line.charAt(i);
            if (c == ' ' || c == '\t' || c == '-' || (c >= '0' && c <= '9') || c == '.') {
                i++; // duration token and separators
                continue;
            }
            int eq = line.indexOf('=', i);
            int q = eq < 0 ? -1 : line.indexOf('"', eq);
            int close = q < 0 ? -1 : line.indexOf('"', q + 1);
            if (close < 0) break;
            i = close + 1;
            while (i < n && (line.charAt(i) == ' ' || line.charAt(i) == '\t')) i++;
        }
        String rest = line.substring(Math.min(i, n)).trim();
        if (rest.startsWith(",")) rest = rest.substring(1).trim();
        return rest.isEmpty() ? "Channel" : rest;
    }

    /**
     * The setup app's VOD test, mirrored: movies live under /movie/,
     * series episodes under /series/, and VOD files carry a
     * movie-file extension. Live channels (.ts, .m3u8, extensionless)
     * are not VOD.
     */
    static boolean isVodUrl(String u) {
        int cut = u.length();
        int q = u.indexOf('?');
        if (q >= 0) cut = Math.min(cut, q);
        int h = u.indexOf('#');
        if (h >= 0) cut = Math.min(cut, h);
        String low = u.substring(0, cut).toLowerCase();
        if (low.contains("/movie/") || low.contains("/series/")) return true;
        return low.endsWith(".mp4") || low.endsWith(".mkv") || low.endsWith(".avi")
                || low.endsWith(".mov") || low.endsWith(".mpg");
    }

    // ---------------- cache write-back ----------------

    /**
     * Serialize the retained channels as M3U (the cache format).
     * Only the filtered catalog is ever written, so the cache file
     * stays small no matter how big the provider's full list is.
     */
    public void writeM3u(Writer w, String epgUrl) throws IOException {
        w.write("#EXTM3U");
        if (epgUrl != null && !epgUrl.isEmpty()) {
            w.write(" url-tvg=\"" + attrSafe(epgUrl) + "\"");
        }
        w.write("\n");
        for (Channel ch : channels) {
            w.write("#EXTINF:-1");
            if (ch.epgId != null) w.write(" tvg-id=\"" + attrSafe(ch.epgId) + "\"");
            if (ch.logoUrl != null) w.write(" tvg-logo=\"" + attrSafe(ch.logoUrl) + "\"");
            w.write(" group-title=\"" + attrSafe(ch.category) + "\","
                    + oneLine(ch.name) + "\n");
            w.write(ch.streamUrl + "\n");
        }
    }

    private static String attrSafe(String s) {
        return s.replace('"', '\'').replace('\n', ' ').replace('\r', ' ');
    }

    private static String oneLine(String s) {
        return s.replace('\n', ' ').replace('\r', ' ');
    }

    // ---------------- shared helpers ----------------

    private void add(Channel ch) {
        channels.add(ch);
        byCategory.computeIfAbsent(ch.category, k -> new ArrayList<>()).add(ch);
    }

    /** CONFIG.md channel key: tvg-id, else "name:" + lowercased name. */
    static String keyFor(String epgId, String name) {
        if (epgId != null && !epgId.isEmpty()) return epgId;
        return "name:" + (name == null ? "" : name.trim().toLowerCase());
    }

    private static String emptyToNull(String s) {
        return s == null || s.isEmpty() ? null : s;
    }

    /** Extract attr="value" from an EXTINF/EXTM3U line (manual scan). */
    private static String attr(String line, String name) {
        String pat = name + "=\"";
        int i = line.indexOf(pat);
        if (i < 0) return null;
        int start = i + pat.length();
        int end = line.indexOf('"', start);
        return end < 0 ? null : line.substring(start, end);
    }

    private static String firstNonEmpty(String a, String b) {
        if (a != null && !a.isEmpty()) return a;
        if (b != null && !b.isEmpty()) return b;
        return null;
    }

    private static class Pending {
        String epgId, logo, group, name;
    }
}
