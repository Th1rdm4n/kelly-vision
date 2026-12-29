package com.muse.kellyvision.data;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Kelly Vision setup config — the exact JSON the Windows companion app
 * will produce. Format is documented in CONFIG.md at the project root;
 * keep the two in sync.
 */
public class Config {
    public static final String TYPE_M3U = "m3u";
    public static final String TYPE_XTREAM = "xtream";

    public String serviceType = TYPE_M3U;
    public String m3uUrl;
    public String xtreamHost;
    public String xtreamUser;
    public String xtreamPass;
    /** Optional explicit EPG (XMLTV) URL; null = derive from service. */
    public String epgUrl;

    /** One entry of main_list: a playlist category plus curation. */
    public static class MainEntry {
        public String category;
        /** Optional explicit channel-key order (subset allowed). */
        public List<String> order = new ArrayList<>();
        /** Channel keys to hide from this category. */
        public List<String> hide = new ArrayList<>();
    }

    public List<MainEntry> mainList = new ArrayList<>();
    /** Channel key -> display number string for the main guide. */
    public Map<String, String> channelNumbers = new LinkedHashMap<>();
    /** Category names to merge, in order, into the 24/7 guide. */
    public List<String> guide247 = new ArrayList<>();
    /** Channel key -> 1-based position in the built 24/7 list (the
     *  setup app's drag order). Empty for configs sent before the
     *  field existed; GuideData then merges the 24/7 guide exactly
     *  as it always has. */
    public Map<String, String> guide247Numbers = new LinkedHashMap<>();
    /** The config's top-level "hidden" map, category -> channel
     *  keys, kept whole: MainEntry.hide carries the main guide's
     *  share, and GuideData consults this map for the 24/7 guide
     *  too (v0.1.9+). */
    public Map<String, List<String>> hidden = new LinkedHashMap<>();
    /** Optional per-channel descriptions (24/7 info panel). */
    public Map<String, String> channelDescriptions = new LinkedHashMap<>();

    /** True for the bundled demo config (never saved to disk). */
    public boolean demo;

    public static Config fromJson(JSONObject o) throws JSONException {
        Config c = new Config();
        JSONObject svc = o.getJSONObject("service");
        c.serviceType = svc.optString("type", TYPE_M3U);
        c.m3uUrl = svc.optString("m3u_url", null);
        // Xtream login: CONFIG.md puts host/username/password flat on
        // the service object; the older nested "xtream" object is
        // still accepted so previously saved configs keep working.
        JSONObject x = svc.optJSONObject("xtream");
        if (x != null) {
            c.xtreamHost = x.optString("host", null);
            c.xtreamUser = x.optString("username", null);
            c.xtreamPass = x.optString("password", null);
        } else {
            c.xtreamHost = svc.optString("host", null);
            c.xtreamUser = svc.optString("username", null);
            c.xtreamPass = svc.optString("password", null);
        }
        c.epgUrl = svc.optString("epg_url", null);
        if (c.epgUrl != null && c.epgUrl.isEmpty()) c.epgUrl = null;

        // The top-level "hidden" map (category -> channel keys),
        // kept whole for the 24/7 guide as well as the main one.
        JSONObject hiddenObj = o.optJSONObject("hidden");
        if (hiddenObj != null) {
            JSONArray hnames = hiddenObj.names();
            if (hnames != null) {
                for (int i = 0; i < hnames.length(); i++) {
                    String cat = hnames.getString(i);
                    JSONArray keys = hiddenObj.optJSONArray(cat);
                    List<String> list = new ArrayList<>();
                    if (keys != null) {
                        for (int j = 0; j < keys.length(); j++) list.add(keys.getString(j));
                    }
                    c.hidden.put(cat, list);
                }
            }
        }

        // Main list: CONFIG.md sends "main_categories" (names, in
        // order) plus a top-level "hidden" map of category -> keys.
        // The older "main_list" entry shape is still accepted.
        JSONArray mc = o.optJSONArray("main_categories");
        if (mc != null) {
            JSONObject hidden = o.optJSONObject("hidden");
            for (int i = 0; i < mc.length(); i++) {
                MainEntry me = new MainEntry();
                me.category = mc.getString(i);
                if (hidden != null) {
                    JSONArray hide = hidden.optJSONArray(me.category);
                    if (hide != null) {
                        for (int j = 0; j < hide.length(); j++) me.hide.add(hide.getString(j));
                    }
                }
                c.mainList.add(me);
            }
        } else {
            JSONArray ml = o.optJSONArray("main_list");
            if (ml != null) {
                for (int i = 0; i < ml.length(); i++) {
                    JSONObject e = ml.getJSONObject(i);
                    MainEntry me = new MainEntry();
                    me.category = e.getString("category");
                    JSONArray ord = e.optJSONArray("order");
                    if (ord != null) for (int j = 0; j < ord.length(); j++) me.order.add(ord.getString(j));
                    JSONArray hide = e.optJSONArray("hide");
                    if (hide != null) for (int j = 0; j < hide.length(); j++) me.hide.add(hide.getString(j));
                    c.mainList.add(me);
                }
            }
        }
        JSONObject nums = o.optJSONObject("channel_numbers");
        if (nums != null) {
            JSONArray names = nums.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    String k = names.getString(i);
                    c.channelNumbers.put(k, nums.getString(k));
                }
            }
        }
        // 24/7 categories: CONFIG.md calls them
        // "guide247_categories"; the older key was "guide247".
        JSONArray g = o.optJSONArray("guide247_categories");
        if (g == null) g = o.optJSONArray("guide247");
        if (g != null) for (int i = 0; i < g.length(); i++) c.guide247.add(g.getString(i));
        JSONObject nums247 = o.optJSONObject("guide247_numbers");
        if (nums247 != null) {
            JSONArray names = nums247.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    String k = names.getString(i);
                    c.guide247Numbers.put(k, nums247.getString(k));
                }
            }
        }
        JSONObject descs = o.optJSONObject("channel_descriptions");
        if (descs != null) {
            JSONArray names = descs.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    String k = names.getString(i);
                    c.channelDescriptions.put(k, descs.getString(k));
                }
            }
        }
        return c;
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("version", 1);
        JSONObject svc = new JSONObject();
        svc.put("type", serviceType);
        if (m3uUrl != null) svc.put("m3u_url", m3uUrl);
        if (xtreamHost != null) {
            JSONObject x = new JSONObject();
            x.put("host", xtreamHost);
            x.put("username", xtreamUser);
            x.put("password", xtreamPass);
            svc.put("xtream", x);
        }
        if (epgUrl != null) svc.put("epg_url", epgUrl);
        o.put("service", svc);
        JSONArray ml = new JSONArray();
        for (MainEntry me : mainList) {
            JSONObject e = new JSONObject();
            e.put("category", me.category);
            if (!me.order.isEmpty()) e.put("order", new JSONArray(me.order));
            if (!me.hide.isEmpty()) e.put("hide", new JSONArray(me.hide));
            ml.put(e);
        }
        o.put("main_list", ml);
        o.put("channel_numbers", new JSONObject(channelNumbers));
        o.put("guide247", new JSONArray(guide247));
        if (!guide247Numbers.isEmpty()) {
            o.put("guide247_numbers", new JSONObject(guide247Numbers));
        }
        if (!channelDescriptions.isEmpty()) {
            o.put("channel_descriptions", new JSONObject(channelDescriptions));
        }
        return o;
    }

    /**
     * The playlist URL of an M3U config. Xtream configs no longer
     * fetch a playlist file at all: since v0.1.8 the catalog comes
     * from the player_api (see {@link #playerApiUrl}), because the
     * get.php m3u_plus download mixes the whole VOD library in with
     * the live channels and was far too big to load safely.
     */
    public String derivedPlaylistUrl() {
        return m3uUrl;
    }

    /** A player_api.php endpoint for this config's Xtream login. */
    public String playerApiUrl(String action) {
        return trimSlash(xtreamHost) + "/player_api.php?username=" + enc(xtreamUser)
                + "&password=" + enc(xtreamPass) + "&action=" + action;
    }

    /**
     * The live-stream URL for one Xtream stream id — the same address
     * the provider's own playlist carries:
     * {host}/live/{username}/{password}/{stream_id}.ts. Credentials
     * go in unencoded, exactly as the playlist (and the setup app)
     * present them. Since v0.1.10 this is the FALLBACK form: the
     * catalog stores the HLS form (see {@link #xtreamHlsUrl}) and
     * playback drops back to this one only when HLS won't start.
     */
    public String xtreamStreamUrl(String streamId) {
        return trimSlash(xtreamHost) + "/live/" + xtreamUser + "/" + xtreamPass
                + "/" + streamId + ".ts";
    }

    /**
     * The HLS form of the same stream:
     * {host}/live/{username}/{password}/{stream_id}.m3u8. The
     * framework player buffers HLS segment by segment, which plays
     * markedly smoother than the raw .ts form on most panels — so
     * since v0.1.10 this is the form the catalog stores and the one
     * playback tries first.
     */
    public String xtreamHlsUrl(String streamId) {
        return trimSlash(xtreamHost) + "/live/" + xtreamUser + "/" + xtreamPass
                + "/" + streamId + ".m3u8";
    }

    /**
     * True when {@code url} is one of this config's own Xtream live
     * URLs (either extension). Playback uses this to decide whether
     * a channel may be re-pointed between the .m3u8 and .ts forms;
     * URLs from anywhere else (an M3U playlist's own addresses, the
     * demo streams) are never rewritten.
     */
    public boolean isXtreamLiveUrl(String url) {
        if (url == null || xtreamHost == null) return false;
        String prefix = trimSlash(xtreamHost) + "/live/" + xtreamUser + "/" + xtreamPass + "/";
        return url.startsWith(prefix) && (url.endsWith(".m3u8") || url.endsWith(".ts"));
    }

    /** The .m3u8 form of one of this config's live URLs. */
    public String hlsForm(String url) {
        return url.endsWith(".ts") ? url.substring(0, url.length() - 3) + ".m3u8" : url;
    }

    /** The .ts form of one of this config's live URLs. */
    public String tsForm(String url) {
        return url.endsWith(".m3u8") ? url.substring(0, url.length() - 5) + ".ts" : url;
    }

    /** Derived EPG URL when the config doesn't name one explicitly. */
    public String derivedEpgUrl() {
        if (epgUrl != null) return epgUrl;
        if (TYPE_XTREAM.equals(serviceType) && xtreamHost != null) {
            return trimSlash(xtreamHost) + "/xmltv.php?username=" + enc(xtreamUser)
                    + "&password=" + enc(xtreamPass);
        }
        return null; // M3U: taken from the playlist header by Playlist
    }

    /**
     * Identity of the service this config points at. Used to key the
     * on-disk playlist/EPG cache so a new config never reads the old
     * service's cache. Deliberately not the password itself.
     */
    public String cacheKey() {
        String raw;
        if (TYPE_XTREAM.equals(serviceType)) {
            raw = "xtream|" + xtreamHost + "|" + xtreamUser + "|" + xtreamPass;
        } else {
            raw = "m3u|" + m3uUrl;
        }
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(raw.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) sb.append(String.format("%02x", d[i]));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(raw.hashCode());
        }
    }

    static String trimSlash(String h) {
        return h.endsWith("/") ? h.substring(0, h.length() - 1) : h;
    }

    static String enc(String s) {
        try {
            return java.net.URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return s;
        }
    }
}
