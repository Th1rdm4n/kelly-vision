package com.muse.kellyvision.data;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Bundled demo service: 18 channels in 5 categories plus 12 "24/7"
 * show channels, all pointing at public test HLS streams. Program
 * data is generated relative to now at runtime, so the guide always
 * shows a living schedule. No network needed.
 */
public class Demo {
    private static final String[] STREAMS = {
            "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8",
            "https://devstreaming-cdn.apple.com/videos/streaming/examples/bipbop_16x9/bipbop_16x9_variant.m3u8",
            "https://test-streams.mux.dev/pts_shift/master.m3u8",
            "https://test-streams.mux.dev/test_001/stream.m3u8",
            "https://demo.unified-streaming.com/k8s/features/stable/video/tears-of-steel/tears-of-steel.ism/.m3u8",
    };

    private static class Show {
        final String title, desc;
        final int genre, durMin;
        Show(String t, String d, int g, int dur) { title = t; desc = d; genre = g; durMin = dur; }
    }

    private static Show[] shows(String... flat) {
        // flat groups of 4: title, desc, genre, minutes
        List<Show> out = new ArrayList<>();
        for (int i = 0; i + 3 < flat.length; i += 4) {
            out.add(new Show(flat[i], flat[i + 1],
                    Integer.parseInt(flat[i + 2]), Integer.parseInt(flat[i + 3])));
        }
        return out.toArray(new Show[0]);
    }

    private static final Show[] LOCAL = shows(
            "Morning News", "Local headlines, weather and traffic to start the day.", "1", "60",
            "Midday News", "The latest local news and the afternoon forecast.", "1", "30",
            "The Talk", "A friendly hour of talk, guests and giveaways.", "0", "60",
            "Judge Judy", "Court is in session: real cases, sharp verdicts.", "0", "30",
            "Evening News", "The day's top stories from around the region.", "1", "60",
            "Prime Drama", "An hour of prime-time drama.", "0", "60",
            "Late News", "The final word on today's news, plus tomorrow's weather.", "1", "30",
            "Night Movie", "A late-night classic film.", "2", "120");
    private static final Show[] NEWS = shows(
            "News Now Live", "Breaking coverage and live reports as they happen.", "1", "60",
            "World Report", "The big stories from around the world.", "1", "30",
            "Headlines", "Every headline that matters, in fifteen minutes.", "1", "15",
            "Weather Now", "Radar, forecasts and storm tracking.", "1", "15",
            "News Tonight", "The evening wrap-up of the day in news.", "1", "60");
    private static final Show[] HOME = shows(
            "Love It or List It", "A couple has outgrown their house. Hilary renovates it to make them stay, while David hunts for a new one across town.", "0", "60",
            "Home Town", "A small-town couple helps families find and renovate the perfect home.", "0", "60",
            "Fixer House", "A run-down house gets a head-to-toe transformation.", "0", "60",
            "Garden Makeovers", "Overgrown yards become gardens worth sitting in.", "0", "30",
            "Dream Kitchens", "Big kitchen remodels with even bigger reveals.", "0", "30",
            "Tiny House Living", "Small spaces, clever ideas.", "0", "30");
    private static final Show[] MOVIES = shows(
            "A Christmas Wish", "A small-town baker finds a wish list that changes her holidays.", "2", "120",
            "The Christmas House", "A family comes home for Christmas and redecorates everything.", "2", "120",
            "Classic Cinema", "A golden-age favourite, presented without interruption.", "2", "120",
            "Family Matinee", "A feel-good film the whole family can watch together.", "2", "90",
            "Evening Movie", "Tonight's featured film.", "2", "120");
    private static final Show[] SPORTS = shows(
            "Sports Live", "Live coverage with pre-game analysis.", "3", "120",
            "The Big Game", "Full game coverage, live.", "3", "180",
            "Sports Talk", "The panel argues about last night's games.", "3", "60",
            "Golf Today", "Highlights and interviews from the tour.", "3", "60",
            "Championship Replay", "A classic game, shown in full.", "3", "120");

    public static GuideData build() {
        GuideData d = new GuideData();
        d.demo = true;
        Map<String, List<Program>> epgMap = new HashMap<>();

        // name, number, category-label(shown as sub-line), pool
        Object[][] defs = {
                {"KDKA", "2", "CBS", LOCAL}, {"WTAE", "4", "ABC", LOCAL},
                {"WPXI", "11", "NBC", LOCAL}, {"WPGH", "53", "FOX", LOCAL},
                {"News Now", "12", "News", NEWS}, {"World Report", "13", "News", NEWS},
                {"Weather Now", "14", "Weather", NEWS},
                {"HGTV", "21", "Home", HOME}, {"Kitchen TV", "23", "Home", HOME},
                {"Garden & Home", "24", "Home", HOME}, {"Fixer House TV", "25", "Home", HOME},
                {"Hallmark", "22", "Movies", MOVIES}, {"Cinema", "26", "Movies", MOVIES},
                {"Movie Classics", "27", "Movies", MOVIES}, {"Family Movies", "28", "Movies", MOVIES},
                {"Sports One", "31", "Sports", SPORTS}, {"Sports Live", "32", "Sports", SPORTS},
                {"Golf Channel", "33", "Sports", SPORTS},
        };
        String[] cats = {"Locals", "Locals", "Locals", "Locals", "News", "News", "News",
                "Home", "Home", "Home", "Home", "Movies", "Movies", "Movies", "Movies",
                "Sports", "Sports", "Sports"};
        for (int i = 0; i < defs.length; i++) {
            String name = (String) defs[i][0];
            Channel ch = new Channel("demo-" + i, "demo-" + i, name, cats[i],
                    STREAMS[i % STREAMS.length], null);
            ch.number = (String) defs[i][1];
            ch.sub = (String) defs[i][2];
            d.mainList.add(ch);
            epgMap.put(ch.epgId, generate((Show[]) defs[i][3], i));
        }

        String[][] shows247 = {
                {"The Office", "The everyday lives of the Dunder Mifflin crew in Scranton. Episodes back to back, all day, every day."},
                {"Star Trek", "The voyages of the starship Enterprise. Every episode, on a loop."},
                {"Friends", "Six friends, one coffee house. Back-to-back episodes all day."},
                {"Home Improvement", "Tim the Tool Man Taylor, all day long."},
                {"Law & Order", "In the criminal justice system... all day, every day."},
                {"Seinfeld", "The show about nothing, on all the time."},
                {"Classic Movies", "Golden-age films, one after another."},
                {"Cooking All Day", "Recipes and kitchen tips around the clock."},
                {"Nature Planet", "Documentaries about the natural world, all day."},
                {"Crime Files", "True-crime stories, back to back."},
                {"Comedy Rewind", "Classic sitcoms and stand-up, all day."},
                {"Western Roundup", "Cowboys and frontier classics, all day long."},
        };
        for (int i = 0; i < shows247.length; i++) {
            Channel ch = new Channel("demo247-" + i, null, shows247[i][0], "24/7",
                    STREAMS[(i + 2) % STREAMS.length], null);
            ch.is247 = true;
            ch.description = shows247[i][1];
            d.list247.add(ch);
        }
        d.epg = Epg.fromMap(epgMap);
        return d;
    }

    /** Lay a channel's show pool back-to-back from yesterday to +30h. */
    private static List<Program> generate(Show[] pool, int channelIndex) {
        List<Program> out = new ArrayList<>();
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        cal.add(Calendar.DAY_OF_YEAR, -1);
        long t = cal.getTimeInMillis();
        long end = System.currentTimeMillis() + 30L * 3600_000L;
        Random rnd = new Random(1234L + channelIndex * 77L
                + cal.get(Calendar.DAY_OF_YEAR));
        int idx = rnd.nextInt(pool.length);
        // Stagger channels so they don't all change shows together.
        t -= (channelIndex % 4) * 15L * 60_000L;
        while (t < end) {
            Show s = pool[idx % pool.length];
            long dur = s.durMin * 60_000L;
            out.add(new Program(s.title, s.desc, t, t + dur, s.genre));
            t += dur;
            idx++;
        }
        return out;
    }
}
