package com.muse.kellyvision.data;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * On-disk cache for one service's catalog and filtered EPG.
 * Cache-first policy: at startup the app loads this immediately so
 * the guide is never blank, then refreshes from the network in the
 * background (see MainActivity). Files are keyed by Config.cacheKey()
 * so a new config never reads the previous service's cache.
 *
 * The catalog is cached as an M3U containing ONLY the channels the
 * loader retained (the config's categories) — the provider's full
 * list is never written to disk, so the cache stays small and is
 * stream-parsed back on load (v0.1.8; the pre-v0.1.8 cache held the
 * raw playlist text and was read back as one String, the same
 * out-of-memory hazard as the network path).
 *
 * EPG is stored in a compact line format, already filtered to the
 * channels in the active lists:
 *   C\t<epgId>
 *   P\t<startMs>\t<stopMs>\t<genre>\t<title>\t<desc>
 * Tabs/newlines inside titles and descriptions are escaped.
 */
public class Cache {
    private final File dir;

    public Cache(Context ctx, String cacheKey) {
        dir = new File(ctx.getFilesDir(), "cache/" + cacheKey);
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
    }

    private File epgFile() { return new File(dir, "epg.txt"); }

    /** The cached catalog file (filtered M3U — see class comment). */
    public File playlistFile() { return new File(dir, "playlist.m3u"); }

    public boolean hasPlaylist() {
        return playlistFile().isFile() && playlistFile().length() > 0;
    }

    /** Write the retained catalog to the cache (via a temp file). */
    public void writePlaylist(Playlist pl, String epgUrl) throws IOException {
        File tmp = new File(dir, "playlist.m3u.tmp");
        try (Writer w = new OutputStreamWriter(
                new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
            pl.writeM3u(w, epgUrl);
        }
        //noinspection ResultOfMethodCallIgnored
        tmp.renameTo(playlistFile());
    }

    public void writeEpg(Epg epg) throws IOException {
        try (Writer w = new OutputStreamWriter(
                new FileOutputStream(epgFile()), StandardCharsets.UTF_8)) {
            for (String id : epg.channelIds()) {
                w.write("C\t" + esc(id) + "\n");
                for (Program p : epg.programs(id)) {
                    w.write("P\t" + p.startMs + "\t" + p.stopMs + "\t" + p.genre
                            + "\t" + esc(p.title) + "\t" + esc(p.desc) + "\n");
                }
            }
        }
    }

    public Epg readEpg() throws IOException {
        Map<String, List<Program>> map = new LinkedHashMap<>();
        List<Program> cur = null;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                new FileInputStream(epgFile()), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.startsWith("C\t")) {
                    cur = new ArrayList<>();
                    map.put(unesc(line.substring(2)), cur);
                } else if (line.startsWith("P\t") && cur != null) {
                    String[] f = line.split("\t", -1);
                    if (f.length >= 6) {
                        try {
                            cur.add(new Program(unesc(f[4]), unesc(f[5]),
                                    Long.parseLong(f[1]), Long.parseLong(f[2]),
                                    Integer.parseInt(f[3])));
                        } catch (NumberFormatException ignored) { }
                    }
                }
            }
        }
        return Epg.fromMap(map);
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\t", "\\t")
                .replace("\n", "\\n").replace("\r", "\\r");
    }

    private static String unesc(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                switch (n) {
                    case 't': sb.append('\t'); break;
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    default: sb.append(n);
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

}
