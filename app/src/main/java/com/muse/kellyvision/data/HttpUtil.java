package com.muse.kellyvision.data;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;

/** Minimal blocking HTTP GET helper. Call only from background threads. */
public class HttpUtil {
    public static final String USER_AGENT = "KellyVision/0.1 (Android TV)";

    public static InputStream openStream(String urlStr) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(15000);
        // 60 s per read: big panels can take a while to generate a
        // live-streams answer before the first byte moves.
        conn.setReadTimeout(60000);
        conn.setRequestProperty("User-Agent", USER_AGENT);
        conn.setInstanceFollowRedirects(true);
        int code = conn.getResponseCode();
        if (code < 200 || code >= 300) {
            throw new IOException("HTTP " + code + " for " + urlStr);
        }
        InputStream in = conn.getInputStream();
        String enc = conn.getContentEncoding();
        if ((enc != null && enc.contains("gzip")) || urlStr.endsWith(".gz")) {
            in = new GZIPInputStream(in);
        }
        return in;
    }

    /**
     * Read a whole response as one String. ONLY for small payloads —
     * never for playlists or guide files: materializing a provider's
     * full catalog as a String is what OOM-crashed v0.1.7 (see
     * BUILD_NOTES). Catalog/EPG loading streams via openStream.
     */
    public static String getString(String urlStr) throws IOException {
        try (InputStream in = openStream(urlStr);
             BufferedReader r = new BufferedReader(
                     new InputStreamReader(in, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[8192];
            int n;
            while ((n = r.read(buf)) != -1) sb.append(buf, 0, n);
            return sb.toString();
        }
    }
}
