package com.muse.kellyvision.data;

/** One playable channel, from the playlist (or the demo generator). */
public class Channel {
    /** Stable key used by the config file: M3U tvg-id (or name when no
     *  tvg-id), Xtream stream_id as a string. See CONFIG.md. */
    public String key;
    /** Id used to look this channel up in the XMLTV EPG. May be null. */
    public String epgId;
    public String name;
    /** Playlist category / group-title this channel came from. */
    public String category;
    public String streamUrl;
    public String logoUrl;
    /** Display number in the main guide (string: "2", "53", "21"...). */
    public String number = "";
    /** True when this channel belongs to the merged 24/7 list. A channel
     *  can be in both lists; list membership is tracked by GuideData,
     *  this flag only marks "came from a 24/7 category" for display. */
    public boolean is247;
    /** Optional description (24/7 info panel; from config or demo). */
    public String description;
    /** Optional sub-line for the guide channel cell (network name,
     *  e.g. "CBS"); falls back to the category when null. */
    public String sub;

    public Channel(String key, String epgId, String name, String category,
                   String streamUrl, String logoUrl) {
        this.key = key;
        this.epgId = epgId;
        this.name = name;
        this.category = category;
        this.streamUrl = streamUrl;
        this.logoUrl = logoUrl;
    }
}
