package com.muse.kellyvision.data;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The assembled, ready-to-show channel lists: Kelly's main list and
 * the merged 24/7 list, plus the EPG that goes with them. Built from a
 * Config + Playlist by {@link #assemble}; the demo builds its own.
 */
public class GuideData {
    public final List<Channel> mainList = new ArrayList<>();
    public final List<Channel> list247 = new ArrayList<>();
    public volatile Epg epg = new Epg();
    public boolean demo;

    public static GuideData assemble(Config cfg, Playlist pl) {
        GuideData d = new GuideData();
        int autoNum = 1;
        // Membership tests run against sets, not lists: a configured
        // category can hold thousands of channels and the setup app
        // compiles individual picks into a "hidden" list of every
        // unpicked channel, so list scans here were quadratic on real
        // data (v0.1.8).
        Set<Channel> inMain = new HashSet<>();
        for (Config.MainEntry me : cfg.mainList) {
            List<Channel> cat = pl.byCategory.get(me.category);
            if (cat == null) continue;
            Set<String> hide = new HashSet<>(me.hide);
            List<Channel> picked = new ArrayList<>();
            Set<String> pickedKeys = new HashSet<>();
            // Explicit order first (subset allowed), then the rest in
            // playlist order. Hidden keys are dropped entirely.
            if (!me.order.isEmpty()) {
                Map<String, Channel> byKey = new HashMap<>();
                for (Channel ch : cat) byKey.putIfAbsent(ch.key, ch);
                for (String key : me.order) {
                    Channel ch = byKey.get(key);
                    if (ch != null && !hide.contains(key) && pickedKeys.add(key)) {
                        picked.add(ch);
                    }
                }
            }
            for (Channel ch : cat) {
                if (!hide.contains(ch.key) && pickedKeys.add(ch.key)) picked.add(ch);
            }
            for (Channel ch : picked) {
                String num = cfg.channelNumbers.get(ch.key);
                ch.number = num != null ? num : String.valueOf(autoNum);
                autoNum++;
                if (inMain.add(ch)) d.mainList.add(ch);
            }
        }
        // channel_numbers are the main guide's ORDER, not just its
        // labels (v0.1.13 audit). The loop above assembles in
        // config-entry order — per category, playlist order within —
        // and the numbers were only ever stamped on as display text,
        // never used as a sort key (the 24/7 merge below has sorted
        // by guide247_numbers since v0.1.9; the main list never got
        // the same treatment). When the setup app's numbering does
        // not coincide with category assembly order — Discovery
        // Turbo numbered 24 but living in a category assembled after
        // the channels numbered 51-53 — the rows came out in
        // assembly order wearing out-of-sequence labels (Matthew's
        // Dec 28 photo: 51, 52, 53, 24, 54). Sort the assembled
        // list strictly by the assigned numbers; channels with no
        // usable number keep assembly order after the numbered ones
        // (the sort is stable). Labels are untouched.
        {
            List<Channel> numbered = new ArrayList<>();
            List<Channel> unnumbered = new ArrayList<>();
            for (Channel ch : d.mainList) {
                if (parseNum(cfg.channelNumbers.get(ch.key)) != null) numbered.add(ch);
                else unnumbered.add(ch);
            }
            numbered.sort((a, b) -> Integer.compare(
                    parseNum(cfg.channelNumbers.get(a.key)),
                    parseNum(cfg.channelNumbers.get(b.key))));
            d.mainList.clear();
            d.mainList.addAll(numbered);
            d.mainList.addAll(unnumbered);
        }
        // 24/7 guide: merge the named categories in order, first
        // occurrence of a channel wins, duplicates shown once.
        //
        // Configs carrying guide247_numbers (the setup app's built
        // 24/7 list, v0.1.9+) are honored exactly: "hidden" applies
        // to these categories as it does to the main ones, so a
        // channel removed from the middle of a category stays out —
        // except that a channel WITH a number is a pick and always
        // wins over hidden (in a category shared with the main list,
        // hidden holds the MAIN complement, which can name a 24/7
        // pick). The merged list is then ordered by number, with
        // channels that have no number keeping merge order after
        // the numbered ones. Configs without guide247_numbers
        // merge exactly as before: hidden is not consulted and
        // playlist order stands.
        boolean exact247 = !cfg.guide247Numbers.isEmpty();
        Set<String> seen = new HashSet<>();
        List<Channel> merged = new ArrayList<>();
        for (String catName : cfg.guide247) {
            List<Channel> cat = pl.byCategory.get(catName);
            if (cat == null) continue;
            Set<String> hide = null;
            if (exact247) {
                List<String> h = cfg.hidden.get(catName);
                if (h != null) hide = new HashSet<>(h);
            }
            for (Channel ch : cat) {
                if (seen.contains(ch.key)) continue;
                if (hide != null && hide.contains(ch.key)
                        && !cfg.guide247Numbers.containsKey(ch.key)) continue;
                seen.add(ch.key);
                merged.add(ch);
            }
        }
        if (exact247) {
            List<Channel> numbered = new ArrayList<>();
            List<Channel> unnumbered = new ArrayList<>();
            for (Channel ch : merged) {
                if (num247(cfg, ch.key) != null) numbered.add(ch);
                else unnumbered.add(ch);
            }
            numbered.sort((a, b) -> Integer.compare(
                    num247(cfg, a.key), num247(cfg, b.key)));
            merged = new ArrayList<>(numbered);
            merged.addAll(unnumbered);
        }
        for (Channel ch : merged) {
            ch.is247 = true;
            d.list247.add(ch);
        }
        // Optional per-channel descriptions from the config.
        for (Channel ch : pl.channels) {
            String desc = cfg.channelDescriptions.get(ch.key);
            if (desc != null) ch.description = desc;
        }
        return d;
    }

    /** Parsed guide247_numbers value for a key, or null when the
     *  channel has no usable number (absent or unparseable — a bad
     *  entry is ignored, never fatal). */
    private static Integer num247(Config cfg, String key) {
        return parseNum(cfg.guide247Numbers.get(key));
    }

    /** Parse a config number value, or null when absent/unusable. */
    private static Integer parseNum(String s) {
        if (s == null) return null;
        try {
            return Integer.valueOf(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** EPG ids worth fetching/keeping: only channels in the two lists. */
    public Set<String> wantedEpgIds() {
        Set<String> out = new HashSet<>();
        for (Channel ch : mainList) if (ch.epgId != null) out.add(ch.epgId);
        for (Channel ch : list247) if (ch.epgId != null) out.add(ch.epgId);
        return out;
    }

    public Channel findByKey(List<Channel> list, String key) {
        if (key == null) return null;
        for (Channel ch : list) if (ch.key.equals(key)) return ch;
        return null;
    }
}
