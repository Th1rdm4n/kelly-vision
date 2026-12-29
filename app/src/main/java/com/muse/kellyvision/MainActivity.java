package com.muse.kellyvision;

import android.app.Activity;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.VideoView;

import com.muse.kellyvision.data.Cache;
import com.muse.kellyvision.data.Channel;
import com.muse.kellyvision.data.Config;
import com.muse.kellyvision.data.Demo;
import com.muse.kellyvision.data.Epg;
import com.muse.kellyvision.data.GuideData;
import com.muse.kellyvision.data.LogoCache;
import com.muse.kellyvision.data.Playlist;
import com.muse.kellyvision.data.Program;
import com.muse.kellyvision.ui.BannerAView;
import com.muse.kellyvision.ui.BannerCView;
import com.muse.kellyvision.ui.BaseView;
import com.muse.kellyvision.ui.GuideView;
import com.muse.kellyvision.ui.LoadingView;
import com.muse.kellyvision.ui.NumEntryView;
import com.muse.kellyvision.ui.PreviewOverlayView;
import com.muse.kellyvision.ui.SetupView;
import com.muse.kellyvision.ui.WatchErrorView;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Kelly Vision — one activity, four states (LOADING, SETUP, GUIDE,
 * WATCHING). All remote keys are routed here so the guide's focus can
 * never be lost to the Android focus system.
 *
 * Data policy (per Matthew's spec): cache-first — a saved config
 * loads its cached playlist+EPG from disk immediately, then a
 * background refresh swaps fresh data in without touching playback
 * or focus; refresh repeats every 6 hours and right after a config
 * push; a failed fetch just keeps the cache. EPG is only fetched and
 * kept for channels in the two lists.
 */
public class MainActivity extends Activity {
    private static final int STATE_LOADING = 0;
    private static final int STATE_SETUP = 1;
    private static final int STATE_GUIDE = 2;
    private static final int STATE_WATCHING = 3;
    private static final int SETUP_FIRST_RUN = -1;
    private static final long REFRESH_MS = 6L * 3600_000L;
    /** How long an Xtream tune may take to its first frame before
     *  the app gives up on that stream form (v0.1.10). */
    private static final long FIRST_FRAME_TIMEOUT_MS = 12_000;
    /** Prebuffer fill window for tunes on the .ts form: playback
     *  starts early if the buffer reports this full, and no later
     *  than this long after the tune (v0.1.10). */
    private static final long PREBUFFER_MS = 1_800;
    private static final int PREBUFFER_PCT = 25;
    /** Prove-it window (v0.1.12): a first frame alone doesn't make
     *  an attempt a success — the attempt is only "proven" once it
     *  has kept playing this long without an unrecovered stall.
     *  A completion or a stall inside the window is an attempt
     *  failure and falls back to the other stream form. */
    private static final long PROVE_MS = 6_000;

    private FrameLayout root;
    private VideoView video;
    private GuideView guide;
    private PreviewOverlayView previewOverlay;
    private BannerAView bannerA;
    private BannerCView bannerC;
    private WatchErrorView watchError;
    private NumEntryView numEntry;
    private LoadingView loading;
    private SetupView setup;

    private int state = STATE_LOADING;
    private Config activeConfig;
    private GuideData data;
    private LogoCache logos;
    private Cache cache;
    private boolean loadFailed;
    private boolean refreshing;
    private boolean refreshLoopStarted;

    private Channel currentChannel;
    private List<Channel> currentList;
    private Channel previousChannel;
    private List<Channel> previousList;
    private boolean streamError;
    // Stream-form fallback state (v0.1.10, extended v0.1.12): the
    // channel the player is currently attempting, whether that
    // attempt is the HLS form, and whether a frame has rendered
    // yet. tsPreferred / hlsPreferred remember, per channel key and
    // for this session only, the form a channel had to fall back
    // TO, so later tunes start on the surviving form instead of
    // re-paying the failed one. attemptList247 records which guide
    // the current tune came from: it picks the first form tried
    // (24/7 -> .ts first, main -> HLS first). attemptProven is the
    // v0.1.12 trust flag: an attempt earns it only by playing
    // through the prove-it window (see PROVE_MS); until then an
    // error, a completion, or a dead stall all count as an attempt
    // failure and fall back.
    private final Set<String> tsPreferred = new HashSet<>();
    private final Set<String> hlsPreferred = new HashSet<>();
    private Channel attemptChannel;
    private boolean attemptHls;
    private boolean attemptIsFallback;
    private boolean attemptList247;
    private boolean attemptProven;
    private boolean stallSeen;
    private int posAtFirstFrame;
    private boolean firstFrameSeen;
    private boolean holdPending;
    private int attemptSeq;
    private long attemptStartMs;
    private Runnable watchdogRunnable;
    private Runnable prebufferRunnable;
    private Runnable proveRunnable;
    private boolean browsing;
    private int browseIndex;

    private PairingServer server;
    private int setupReturn = SETUP_FIRST_RUN;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final StringBuilder numBuffer = new StringBuilder();

    // Long-press tracking for BACK (Exit), GUIDE (setup bonus),
    // and INFO (setup). The remote's MENU button is hijacked by the
    // TCL system (it opens the TV's quick-settings over the app), so
    // nothing uses it.
    private boolean backLongFired, guideLongFired, infoLongFired;
    private final Runnable backLong = () -> { backLongFired = true; onLongBack(); };
    private final Runnable guideLong = () -> { guideLongFired = true; onLongGuide(); };
    private final Runnable infoLong = () -> { infoLongFired = true; onLongInfo(); };
    private final Runnable hideA = () -> bannerA.animate().alpha(0f).setDuration(300)
            .withEndAction(() -> bannerA.setVisibility(View.GONE)).start();
    private final Runnable hideC = () -> {
        browsing = false;
        bannerC.animate().alpha(0f).setDuration(300)
                .withEndAction(() -> bannerC.setVisibility(View.GONE)).start();
    };
    private final Runnable numCommit = this::commitNumber;
    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            if (state == STATE_GUIDE) {
                guide.invalidate();
                updatePreviewLine();
            }
            ui.postDelayed(this, 20_000);
        }
    };
    private final Runnable refreshTick = new Runnable() {
        @Override
        public void run() {
            startBackgroundRefresh();
            ui.postDelayed(this, REFRESH_MS);
        }
    };

    // ---------------- lifecycle ----------------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        video = new VideoView(this);
        root.addView(video, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        guide = new GuideView(this);
        guide.setVisibility(View.GONE);
        root.addView(guide, matchParent());
        previewOverlay = new PreviewOverlayView(this);
        previewOverlay.setVisibility(View.GONE);
        root.addView(previewOverlay, matchParent());
        bannerA = new BannerAView(this);
        bannerA.setVisibility(View.GONE);
        root.addView(bannerA, matchParent());
        bannerC = new BannerCView(this);
        bannerC.setVisibility(View.GONE);
        root.addView(bannerC, matchParent());
        watchError = new WatchErrorView(this);
        watchError.setVisibility(View.GONE);
        root.addView(watchError, matchParent());
        numEntry = new NumEntryView(this);
        numEntry.setVisibility(View.GONE);
        root.addView(numEntry, matchParent());
        loading = new LoadingView(this);
        root.addView(loading, matchParent());
        setup = new SetupView(this);
        setup.setVisibility(View.GONE);
        root.addView(setup, matchParent());
        setContentView(root);

        try {
            loading.logo = BitmapFactory.decodeStream(getAssets().open("logo.png"));
            setup.logo = loading.logo;
        } catch (Exception ignored) { }

        logos = new LogoCache();
        logos.setListener(url -> {
            if (state == STATE_GUIDE) guide.invalidate();
        });
        guide.logos = logos;

        video.setOnErrorListener((mp, what, extra) -> {
            // An error while the attempt is still unproven may
            // just mean this stream form won't play — the attempt
            // gets its chance to fall back to the other form
            // before it's a real failure. (v0.1.10 keyed this off
            // the first frame; v0.1.12 keys it off proven playback,
            // because a form can render one frame and still be
            // dead — see the prove-it window.)
            if (!attemptProven && attemptChannel != null) {
                onAttemptFailed();
            } else {
                onStreamError();
            }
            return true;
        });
        video.setOnPreparedListener(mp -> {
            streamError = false;
            watchError.setVisibility(View.GONE);
            previewOverlay.setError(false);
            updatePreviewLine();
        });
        video.setOnInfoListener((mp, what, extra) -> {
            if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                if (!firstFrameSeen) {
                    firstFrameSeen = true;
                    cancelPlaybackTimers(); // first-frame watchdog off
                    if (fallbackEligible(attemptChannel)) {
                        // A frame is not proof (v0.1.12): panels
                        // serve some channels — the 24/7 created
                        // channels especially — as HLS that renders
                        // a frame and then stalls or ends. The
                        // attempt still has to survive the prove-it
                        // window before fallback decisions stop.
                        posAtFirstFrame = safePosition();
                        armProveTimer(attemptSeq);
                    } else {
                        // M3U / demo streams have no second form;
                        // a first frame settles them, as before.
                        attemptProven = true;
                    }
                }
            } else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) {
                if (firstFrameSeen && !attemptProven) stallSeen = true;
            } else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END) {
                stallSeen = false;
            }
            return false;
        });
        video.setOnCompletionListener(mp -> {
            if (attemptChannel != null && fallbackEligible(attemptChannel)) {
                // A live channel never legitimately "completes".
                // A finite (VOD-style) playlist reaching its end —
                // the shape panels give 24/7 created channels in
                // HLS form — is this form failing, not the channel
                // ending: fall back if unproven, error if it had
                // proven itself and then ended. (v0.1.10 looped
                // every completion, which swallowed exactly this
                // case and left 24/7 channels on a dead frame.)
                if (!attemptProven) onAttemptFailed();
                else onStreamError();
                return;
            }
            // Demo streams are VOD — loop them so the "channel" never ends.
            try { video.start(); } catch (Exception ignored) { }
        });

        Config saved = readConfigFile(new File(getFilesDir(), "config.json"));
        if (saved != null) {
            activeConfig = saved;
            startLoad(saved);
        } else {
            File ext = getExternalFilesDir(null);
            Config test = ext != null
                    ? readConfigFile(new File(ext, "kelly-vision-config.json")) : null;
            if (test != null) {
                activeConfig = test;
                startLoad(test);
            } else {
                openSetup(SETUP_FIRST_RUN);
            }
        }
        ui.postDelayed(clockTick, 20_000);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopServer();
        ui.removeCallbacksAndMessages(null);
    }

    /** Coming back from Home (or any backgrounding): VideoView loses
     *  its surface while the app is away and never restarts the
     *  stream on its own, so the app used to return to a frozen frame
     *  that looked like it had stopped listening (Matthew: "not
     *  responsive when you try to go back in"). Keys were never the
     *  problem — dispatchKeyEvent lives on the activity — the player
     *  was. Fix: if we have a channel and the player isn't playing,
     *  retune it from scratch, and redraw the guide so the screen is
     *  alive the moment we're back. */
    @Override
    protected void onResume() {
        super.onResume();
        if (currentChannel != null
                && (state == STATE_WATCHING || state == STATE_GUIDE)) {
            if (!video.isPlaying()) {
                attemptList247 = data != null && currentList == data.list247;
                startAttempt(currentChannel);
            }
            if (state == STATE_GUIDE) guide.invalidate();
        }
    }

    private static FrameLayout.LayoutParams matchParent() {
        return new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
    }

    // ---------------- config persistence ----------------

    private Config readConfigFile(File f) {
        try {
            if (f == null || !f.isFile()) return null;
            byte[] bytes = new byte[(int) f.length()];
            try (FileInputStream in = new FileInputStream(f)) {
                int read = 0;
                while (read < bytes.length) {
                    int n = in.read(bytes, read, bytes.length - read);
                    if (n < 0) break;
                    read += n;
                }
            }
            return Config.fromJson(new JSONObject(new String(bytes, StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return null;
        }
    }

    private void saveConfig(JSONObject cfgJson) {
        try (FileOutputStream out = new FileOutputStream(new File(getFilesDir(), "config.json"))) {
            out.write(cfgJson.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) { }
    }

    // ---------------- loading / refresh ----------------

    private void showLoading(String message) {
        state = STATE_LOADING;
        loadFailed = false;
        loading.error = null;
        loading.message = message;
        loading.progress = 0.08f;
        loading.setVisibility(View.VISIBLE);
        setup.setVisibility(View.GONE);
        guide.setVisibility(View.GONE);
        previewOverlay.setVisibility(View.GONE);
        bannerA.setVisibility(View.GONE);
        bannerC.setVisibility(View.GONE);
        loading.invalidate();
    }

    private void startLoad(Config cfg) {
        showLoading("Getting your channels ready…");
        cache = new Cache(this, cfg.cacheKey());
        if (cache.hasPlaylist()) {
            new Thread(() -> {
                try {
                    Playlist pl = Playlist.loadCache(cache.playlistFile(), cfg);
                    GuideData d = GuideData.assemble(cfg, pl);
                    try {
                        d.epg = cache.readEpg();
                    } catch (Throwable t) {
                        d.epg = new Epg();
                    }
                    ui.post(() -> {
                        data = d;
                        finishLoad();
                        startBackgroundRefresh(); // fresh data right behind the cache
                    });
                } catch (Throwable t) {
                    // A cache that can't load is just a cache miss.
                    // Catching Throwable (not just Exception) is the
                    // v0.1.8 rule for the whole load pipeline: an
                    // OutOfMemoryError is an Error, and letting one
                    // escape a loader thread is what crashed v0.1.7
                    // on every launch with a real config.
                    ui.post(() -> networkLoad(cfg, true));
                }
            }, "kelly-cache-load").start();
        } else {
            networkLoad(cfg, true);
        }
    }

    /** Full network load; used when there is no usable cache. */
    private void networkLoad(Config cfg, boolean showErrors) {
        new Thread(() -> {
            try {
                Playlist pl = Playlist.load(cfg);
                try {
                    String eu = cfg.derivedEpgUrl();
                    cache.writePlaylist(pl, eu != null ? eu : pl.headerEpgUrl);
                } catch (Throwable ignored) { }
                ui.post(() -> loading.progress = 0.45f);
                GuideData d = GuideData.assemble(cfg, pl);
                fetchEpgInto(cfg, pl, d);
                ui.post(() -> {
                    data = d;
                    finishLoad();
                });
            } catch (Throwable t) {
                if (showErrors) {
                    ui.post(() -> {
                        loadFailed = true;
                        loading.error = "Couldn't load your channels.";
                        loading.errorHint = "Check the TV's internet, then press OK to try again.";
                        loading.invalidate();
                    });
                }
            }
        }, "kelly-net-load").start();
    }

    /** Fetch EPG (filtered to listed channels) into d and cache it. */
    private void fetchEpgInto(Config cfg, Playlist pl, GuideData d) {
        String epgUrl = cfg.derivedEpgUrl();
        if (epgUrl == null) epgUrl = pl.headerEpgUrl;
        if (epgUrl == null) {
            d.epg = new Epg();
            return;
        }
        try {
            d.epg = Epg.load(epgUrl, d.wantedEpgIds());
            try { cache.writeEpg(d.epg); } catch (Throwable ignored) { }
        } catch (Throwable t) {
            d.epg = new Epg(); // guide degrades to "No guide info"
        }
    }

    /** Background refresh: swap fresh data in, touch nothing else. */
    private void startBackgroundRefresh() {
        if (refreshing || activeConfig == null || (data != null && data.demo)) return;
        refreshing = true;
        Config cfg = activeConfig;
        new Thread(() -> {
            try {
                Playlist pl = Playlist.load(cfg);
                GuideData d = GuideData.assemble(cfg, pl);
                fetchEpgInto(cfg, pl, d);
                try {
                    String eu = cfg.derivedEpgUrl();
                    cache.writePlaylist(pl, eu != null ? eu : pl.headerEpgUrl);
                } catch (Throwable ignored) { }
                ui.post(() -> {
                    refreshing = false;
                    swapData(d);
                });
            } catch (Throwable t) {
                refreshing = false; // keep the cache; next cycle retries
            }
        }, "kelly-refresh").start();
    }

    private void swapData(GuideData d) {
        Channel focusCh = guide.focusedChannel();
        String focusKey = focusCh != null ? focusCh.key : null;
        long focusStart = guide.focusStartMs;
        data = d;
        guide.data = d;
        if (focusKey != null) {
            List<Channel> l = guide.list();
            for (int i = 0; i < l.size(); i++) {
                if (l.get(i).key.equals(focusKey)) {
                    guide.focusIndex = i;
                    break;
                }
            }
        }
        guide.focusStartMs = focusStart;
        guide.onDataSwapped();
        updatePreviewLine();
        // Playback is deliberately untouched: the playing channel
        // keeps its existing stream even if the new data moved it.
    }

    private void finishLoad() {
        state = STATE_GUIDE;
        loading.setVisibility(View.GONE);
        setup.setVisibility(View.GONE);
        guide.data = data;
        guide.setVisibility(View.VISIBLE);
        previewOverlay.setVisibility(View.VISIBLE);
        Channel first = !data.mainList.isEmpty() ? data.mainList.get(0)
                : (!data.list247.isEmpty() ? data.list247.get(0) : null);
        if (first != null) {
            boolean inMain = data.mainList.contains(first);
            guide.mode247 = !inMain;
            tune(first, inMain ? data.mainList : data.list247);
            guide.focusChannel(first);
        }
        applyVideoLayout();
        if (!data.demo && !refreshLoopStarted) {
            refreshLoopStarted = true;
            ui.postDelayed(refreshTick, REFRESH_MS);
        }
    }

    private void enterDemo() {
        stopServer();
        activeConfig = null;
        data = Demo.build();
        setup.setVisibility(View.GONE);
        finishLoad();
    }

    // ---------------- playback ----------------

    private void tune(Channel ch, List<Channel> list) {
        if (ch == null) return;
        if (currentChannel != null && currentChannel != ch) {
            previousChannel = currentChannel;
            previousList = currentList;
        }
        currentChannel = ch;
        currentList = list;
        // Which guide this tune came from picks the first stream
        // form tried (v0.1.12): 24/7 -> .ts first, main -> HLS.
        attemptList247 = data != null && list == data.list247;
        streamError = false;
        watchError.setVisibility(View.GONE);
        previewOverlay.setError(false);
        startAttempt(ch);
        updatePreviewLine();
        if (state == STATE_WATCHING) {
            browsing = false;
            bannerC.setVisibility(View.GONE);
            showBannerA();
        }
    }

    // ---------------- stream forms: per-list order, automatic fallback ----------------
    //
    // An Xtream channel has two playable forms of the same stream.
    // HLS (.m3u8) is buffered segment by segment by the framework
    // player and plays markedly smoother; the raw .ts form is
    // handled with a thin startup buffer — Matthew's "buffers ONCE
    // after a few seconds, then solid" on the main stations was
    // that thin buffer draining before steady state.
    //
    // Which form is tried FIRST depends on the guide (v0.1.12):
    // main-list tunes keep HLS first (proven — it fixed the main
    // stations' buffering), but 24/7 tunes start on .ts, their
    // known-good form, because many panels serve 24/7 channels
    // only in raw form and their .m3u8 answer never really plays.
    // Whichever form a channel had to fall back TO is remembered
    // for the session (tsPreferred / hlsPreferred) and leads next
    // time, whichever guide the tune comes from.
    //
    // A tune gets one automatic retry in the other form when its
    // first form fails to PROVE itself: no first frame within
    // FIRST_FRAME_TIMEOUT_MS, a player error, a completion (a live
    // channel never legitimately ends — a finite playlist is a
    // failed form, see the completion listener), or a stall that
    // opens inside the prove-it window (PROVE_MS) and hasn't
    // recovered by its end. v0.1.10 stopped watching at the first
    // frame and looped completions away, which is how a 24/7
    // channel whose HLS rendered a frame and then died sat on a
    // frozen picture forever with no fallback (v0.1.12 audit).
    // Tunes that land on .ts get a short prebuffer hold before the
    // picture moves, absorbing the one startup stall while the
    // screen is still. Only this config's own Xtream URLs are ever
    // swapped between forms; M3U playlist URLs and demo streams
    // are played exactly as given, exactly as before.

    /** True when this channel's URL may be swapped between forms. */
    private boolean fallbackEligible(Channel ch) {
        return ch != null && activeConfig != null
                && Config.TYPE_XTREAM.equals(activeConfig.serviceType)
                && activeConfig.isXtreamLiveUrl(ch.streamUrl);
    }

    /**
     * The form a fresh attempt on this channel tries first: the
     * session-remembered survivor when there is one, else the
     * list's default (24/7 -> .ts, main -> HLS).
     */
    private boolean firstFormHls(Channel ch) {
        if (hlsPreferred.contains(ch.key)) return true;
        if (tsPreferred.contains(ch.key)) return false;
        return !attemptList247;
    }

    /** Point the player at a channel, in its first-choice form. */
    private void startAttempt(Channel ch) {
        startAttempt(ch, firstFormHls(ch), false);
    }

    /** One attempt on a channel, in the given form. */
    private void startAttempt(Channel ch, boolean hls, boolean isFallback) {
        attemptChannel = ch;
        attemptIsFallback = isFallback;
        attemptProven = false;
        stallSeen = false;
        posAtFirstFrame = -1;
        final int seq = ++attemptSeq;
        firstFrameSeen = false;
        holdPending = false;
        cancelPlaybackTimers();
        boolean eligible = fallbackEligible(ch);
        String url = !eligible ? ch.streamUrl
                : (hls ? activeConfig.hlsForm(ch.streamUrl)
                        : activeConfig.tsForm(ch.streamUrl));
        attemptHls = eligible && url.endsWith(".m3u8");
        try {
            video.setVideoURI(Uri.parse(url));
            if (eligible && !attemptHls) {
                // .ts form: prebuffer hold. The player is loaded but
                // not started; the hold releases early when the
                // buffer reports a healthy fill, and in any case
                // after PREBUFFER_MS — the fill happens while the
                // previous picture (or black) is still up, so the
                // startup stall never reaches the viewer.
                holdPending = true;
                attemptStartMs = SystemClock.uptimeMillis();
                armPrebuffer(seq);
            } else {
                video.start();
                if (eligible) armWatchdog(seq);
            }
        } catch (Exception e) {
            onAttemptFailed();
        }
    }

    /** Fail this attempt if no first frame arrives in time. */
    private void armWatchdog(final int seq) {
        watchdogRunnable = () -> {
            if (seq == attemptSeq && !firstFrameSeen) onAttemptFailed();
        };
        ui.postDelayed(watchdogRunnable, FIRST_FRAME_TIMEOUT_MS);
    }

    /**
     * The prove-it window (v0.1.12), armed at the first frame: the
     * attempt is proven if it simply keeps playing to the end of
     * the window. If the player reported a stall inside the
     * window, the attempt must also show its position advancing —
     * a form that rendered one frame and then hung (dead segment
     * URLs, a playlist that never advances) fails here and falls
     * back instead of freezing on that frame forever.
     */
    private void armProveTimer(final int seq) {
        proveRunnable = () -> {
            if (seq != attemptSeq || attemptProven) return;
            if (!stallSeen) {
                attemptProven = true;
                cancelPlaybackTimers();
                return;
            }
            int pos = safePosition();
            if (posAtFirstFrame >= 0 && pos > posAtFirstFrame + 1000) {
                attemptProven = true;
                cancelPlaybackTimers();
            } else {
                onAttemptFailed();
            }
        };
        ui.postDelayed(proveRunnable, PROVE_MS);
    }

    /** Player position in ms, or -1 when it can't be read. */
    private int safePosition() {
        try {
            return video.getCurrentPosition();
        } catch (Exception e) {
            return -1;
        }
    }

    private void armPrebuffer(final int seq) {
        prebufferRunnable = new Runnable() {
            @Override
            public void run() {
                if (seq != attemptSeq || !holdPending) return;
                int pct = -1;
                try { pct = video.getBufferPercentage(); } catch (Exception ignored) { }
                if (pct >= PREBUFFER_PCT
                        || SystemClock.uptimeMillis() - attemptStartMs >= PREBUFFER_MS) {
                    releaseHold(seq);
                } else {
                    ui.postDelayed(this, 200);
                }
            }
        };
        ui.postDelayed(prebufferRunnable, 200);
    }

    private void releaseHold(int seq) {
        if (seq != attemptSeq || !holdPending) return;
        holdPending = false;
        try {
            video.start();
        } catch (Exception e) {
            onAttemptFailed();
            return;
        }
        armWatchdog(seq);
    }

    private void cancelPlaybackTimers() {
        if (watchdogRunnable != null) {
            ui.removeCallbacks(watchdogRunnable);
            watchdogRunnable = null;
        }
        if (prebufferRunnable != null) {
            ui.removeCallbacks(prebufferRunnable);
            prebufferRunnable = null;
        }
        if (proveRunnable != null) {
            ui.removeCallbacks(proveRunnable);
            proveRunnable = null;
        }
    }

    /**
     * The current attempt failed to prove itself: it errored,
     * stalled, completed, or never reached a first frame. A tune's
     * first form gets one automatic retry in the other form, and
     * the surviving form is remembered for the session so later
     * tunes start there; a failure on the retry is genuine and
     * lands on the usual error handling.
     */
    private void onAttemptFailed() {
        cancelPlaybackTimers();
        holdPending = false;
        if (attemptChannel != null && !attemptIsFallback
                && fallbackEligible(attemptChannel)) {
            if (attemptHls) tsPreferred.add(attemptChannel.key);
            else hlsPreferred.add(attemptChannel.key);
            startAttempt(attemptChannel, !attemptHls, true);
            return;
        }
        onStreamError();
    }

    private void onStreamError() {
        cancelPlaybackTimers();
        holdPending = false;
        streamError = true;
        if (state == STATE_WATCHING) {
            watchError.setVisibility(View.VISIBLE);
        } else if (state == STATE_GUIDE) {
            previewOverlay.setError(true);
        }
    }

    private String displayNumberFor(Channel ch, List<Channel> list) {
        if (data != null && list == data.list247) {
            int i = list.indexOf(ch);
            return i >= 0 ? String.valueOf(i + 1) : "";
        }
        return ch.number == null ? "" : ch.number;
    }

    private void updatePreviewLine() {
        if (currentChannel == null || data == null) {
            previewOverlay.setLine("");
            return;
        }
        String num = displayNumberFor(currentChannel, currentList);
        String line;
        if (currentList == data.list247) {
            line = num + " - 24/7 " + currentChannel.name;
        } else {
            Program now = data.epg.now(currentChannel);
            line = num + " " + currentChannel.name + (now != null ? " - " + now.title : "");
        }
        previewOverlay.setLine(line);
    }

    private void showBannerA() {
        if (currentChannel == null || data == null) return;
        boolean is247 = currentList == data.list247;
        Program now = is247 ? null : data.epg.now(currentChannel);
        Program next = now != null ? data.epg.next(currentChannel, now) : null;
        bannerA.setChannel(displayNumberFor(currentChannel, currentList),
                currentChannel.name,
                currentChannel.sub != null ? currentChannel.sub : currentChannel.category,
                now, next, is247, System.currentTimeMillis());
        bannerC.setVisibility(View.GONE);
        bannerA.animate().cancel();
        bannerA.setAlpha(1f);
        bannerA.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hideA);
        ui.postDelayed(hideA, 5000);
    }

    private void showBannerC() {
        if (currentChannel == null || currentList == null) return;
        Channel brow = currentList.get(browseIndex);
        boolean cur247 = currentList == data.list247;
        Program curProg = cur247 ? null : data.epg.now(currentChannel);
        Program browProg = cur247 ? null : data.epg.now(brow);
        bannerC.setBrowse(displayNumberFor(currentChannel, currentList),
                currentChannel.name, curProg,
                displayNumberFor(brow, currentList), brow.name, browProg, cur247);
        bannerA.setVisibility(View.GONE);
        bannerC.animate().cancel();
        bannerC.setAlpha(1f);
        bannerC.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hideC);
        ui.postDelayed(hideC, 6000);
    }

    private void zap(int delta) {
        if (currentList == null || currentList.isEmpty() || currentChannel == null) return;
        int i = currentList.indexOf(currentChannel);
        int n = (i + delta + currentList.size()) % currentList.size();
        tune(currentList.get(n), currentList);
    }

    private void goPreviousChannel() {
        if (previousChannel == null) return;
        List<Channel> list = previousList != null ? previousList : currentList;
        tune(previousChannel, list);
        if (state == STATE_GUIDE && list.contains(previousChannel)) {
            guide.focusChannel(previousChannel);
        }
    }

    // ---------------- guide open/close + video layout ----------------

    private void openGuide(boolean mode247) {
        if (data == null) return;
        state = STATE_GUIDE;
        guide.mode247 = mode247;
        bannerA.setVisibility(View.GONE);
        bannerC.setVisibility(View.GONE);
        watchError.setVisibility(View.GONE);
        browsing = false;
        guide.setVisibility(View.VISIBLE);
        previewOverlay.setVisibility(View.VISIBLE);
        previewOverlay.setError(streamError);
        if (currentChannel != null && guide.list().contains(currentChannel)) {
            guide.focusChannel(currentChannel);
        } else {
            guide.focusFirst();
        }
        guide.invalidate();
        applyVideoLayout();
    }

    private void closeToWatching() {
        state = STATE_WATCHING;
        guide.setVisibility(View.GONE);
        previewOverlay.setVisibility(View.GONE);
        applyVideoLayout();
        showBannerA();
    }

    private void applyVideoLayout() {
        if (root.getWidth() == 0) {
            root.post(this::applyVideoLayout);
            return;
        }
        int w = root.getWidth(), h = root.getHeight();
        FrameLayout.LayoutParams lp;
        if (state == STATE_GUIDE) {
            float s = BaseView.scaleFor(w, h);
            float ox = BaseView.offXFor(w, h), oy = BaseView.offYFor(w, h);
            lp = new FrameLayout.LayoutParams(
                    (int) (GuideView.PREVIEW.width() * s), (int) (GuideView.PREVIEW.height() * s));
            lp.leftMargin = (int) (ox + GuideView.PREVIEW.left * s);
            lp.topMargin = (int) (oy + GuideView.PREVIEW.top * s);
        } else {
            lp = new FrameLayout.LayoutParams(w, h);
        }
        video.setLayoutParams(lp);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) applyVideoLayout();
    }

    // ---------------- setup / pairing ----------------

    private void openSetup(int returnState) {
        setupReturn = returnState;
        state = STATE_SETUP;
        stopServer();
        String code = String.valueOf(100000 + (int) (Math.random() * 900000));
        setup.pairingCode = code;
        setup.ipAddress = localIp();
        setup.status = "Waiting for your computer…";
        setup.showDemoHint = returnState == SETUP_FIRST_RUN;
        loading.setVisibility(View.GONE);
        guide.setVisibility(View.GONE);
        previewOverlay.setVisibility(View.GONE);
        bannerA.setVisibility(View.GONE);
        bannerC.setVisibility(View.GONE);
        watchError.setVisibility(View.GONE);
        setup.setVisibility(View.VISIBLE);
        setup.invalidate();
        if (currentChannel != null) video.pause();
        server = new PairingServer(code, cfgJson -> {
            saveConfig(cfgJson);
            try {
                Config cfg = Config.fromJson(cfgJson);
                ui.post(() -> {
                    setup.status = "Setup received!";
                    setup.invalidate();
                    ui.postDelayed(() -> {
                        stopServer();
                        activeConfig = cfg;
                        startLoad(cfg); // refresh-after-push is built into startLoad
                    }, 700);
                });
            } catch (Exception ignored) { }
        });
        server.start();
    }

    private void closeSetup() {
        stopServer();
        setup.setVisibility(View.GONE);
        if (setupReturn == STATE_WATCHING && currentChannel != null) {
            state = STATE_WATCHING;
            applyVideoLayout();
            video.start();
            showBannerA();
        } else if (data != null) {
            state = STATE_GUIDE;
            guide.setVisibility(View.VISIBLE);
            previewOverlay.setVisibility(View.VISIBLE);
            applyVideoLayout();
            video.start();
        } else {
            // Setup was opened from a failed load and there is no
            // data to go back to: return to the loading/error screen
            // (it still offers OK = retry) instead of stranding the
            // app on a blank screen (v0.1.8).
            state = STATE_LOADING;
            loading.setVisibility(View.VISIBLE);
            loading.invalidate();
        }
    }

    private void stopServer() {
        if (server != null) {
            server.stop();
            server = null;
        }
    }

    private String localIp() {
        try {
            java.util.Enumeration<java.net.NetworkInterface> ifs =
                    java.net.NetworkInterface.getNetworkInterfaces();
            while (ifs.hasMoreElements()) {
                java.net.NetworkInterface ni = ifs.nextElement();
                java.util.Enumeration<java.net.InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    java.net.InetAddress a = addrs.nextElement();
                    if (!a.isLoopbackAddress() && a instanceof java.net.Inet4Address) {
                        return a.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) { }
        return "";
    }

    // ---------------- keys ----------------

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN
                || code == KeyEvent.KEYCODE_VOLUME_MUTE || code == KeyEvent.KEYCODE_POWER) {
            return super.dispatchKeyEvent(e);
        }
        // KEYCODE_MENU is not intercepted at all: on the TCL Google TV
        // the system takes it for its quick-settings panel before the
        // app could ever see it, so it is left to the system.
        if (code == KeyEvent.KEYCODE_MENU) {
            return super.dispatchKeyEvent(e);
        }
        // BACK, GUIDE, and INFO are handled here, in the activity,
        // before any view can see them (all custom views are
        // non-focusable, and the activity's dispatch runs first
        // anyway). Each has a short-press action (fired on key-up)
        // and a long-press action (650 ms timer); a fired long-press
        // suppresses the short-press action so the two never stack.
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_GUIDE
                || code == KeyEvent.KEYCODE_INFO) {
            handleLongPressKey(e, code);
            return true;
        }
        if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
        routeKey(code);
        return true;
    }

    private void handleLongPressKey(KeyEvent e, int code) {
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
            if (code == KeyEvent.KEYCODE_BACK) {
                backLongFired = false;
                ui.postDelayed(backLong, 650);
            } else if (code == KeyEvent.KEYCODE_GUIDE) {
                guideLongFired = false;
                ui.postDelayed(guideLong, 650);
            } else {
                infoLongFired = false;
                ui.postDelayed(infoLong, 650);
            }
        } else if (e.getAction() == KeyEvent.ACTION_UP) {
            if (code == KeyEvent.KEYCODE_BACK) {
                ui.removeCallbacks(backLong);
                if (!backLongFired) onShortBack();
            } else if (code == KeyEvent.KEYCODE_GUIDE) {
                ui.removeCallbacks(guideLong);
                if (!guideLongFired) onShortGuide();
            } else {
                ui.removeCallbacks(infoLong);
                if (!infoLongFired) onShortInfo();
            }
        }
    }

    /** BACK toggles between the guide and watching (the cable-box
     *  model Matthew asked for): in a guide it returns to watching;
     *  while watching it opens the guide. A banner that's up is
     *  closed first. A short BACK never exits the app — the real
     *  Exit is long-press BACK (see onLongBack). (v0.1.2's
     *  unwind-to-exit model was rejected on the TV: "you get
     *  stuck.") */
    private void onShortBack() {
        switch (state) {
            case STATE_GUIDE:
                closeToWatching();
                break;
            case STATE_WATCHING:
                if (browsing) {
                    dismissBannerC();
                } else if (bannerA.getVisibility() == View.VISIBLE) {
                    dismissBannerA();
                } else {
                    openGuide(data != null && currentList == data.list247);
                }
                break;
            case STATE_SETUP:
                if (setupReturn != SETUP_FIRST_RUN) closeSetup();
                break;
            default:
                break;
        }
    }

    /** Long BACK: a real Exit (Matthew's ask — he wasn't happy with
     *  "leave with Home, come back to a half-dead app"). Playback
     *  stops, the activity finishes, and the process is killed, so
     *  the next launch starts completely fresh. Previous-channel
     *  ("Last") lives on DPAD_LEFT since v0.1.3, so nothing is lost. */
    private void onLongBack() {
        if (state == STATE_WATCHING || state == STATE_GUIDE) exitApp();
    }

    private void exitApp() {
        try { video.stopPlayback(); } catch (Exception ignored) { }
        stopServer();
        finish();
        android.os.Process.killProcess(android.os.Process.myPid());
        System.exit(0);
    }

    /** Short GUIDE: open the guide from watching; toggle guides
     *  when already in one. */
    private void onShortGuide() {
        switch (state) {
            case STATE_GUIDE:
                toggleGuideMode();
                break;
            case STATE_WATCHING:
                openGuide(data != null && currentList == data.list247);
                break;
            case STATE_LOADING:
                if (loadFailed) openSetup(SETUP_FIRST_RUN);
                break;
            default:
                break;
        }
    }

    /** Long GUIDE: the setup/pairing path (replaces long-press MENU,
     *  which the TV system intercepts). On the setup screen itself it
     *  goes back to where setup was opened from. */
    private void onLongGuide() {
        if (state == STATE_SETUP) {
            if (setupReturn != SETUP_FIRST_RUN) closeSetup();
        } else if (state == STATE_GUIDE || state == STATE_WATCHING
                || state == STATE_LOADING) {
            openSetup(state);
        }
    }

    /** Short INFO: the primary guide switch (confirmed on Matthew's
     *  TCL — KEYCODE_INFO is the key that actually reaches the app;
     *  the TV-icon GUIDE key does not present as a toggle there). In
     *  a guide it flips main <-> 24/7; while watching it brings up
     *  Banner A for the current channel (restarting its timer). */
    private void onShortInfo() {
        switch (state) {
            case STATE_GUIDE:
                toggleGuideMode();
                break;
            case STATE_WATCHING:
                showBannerA();
                break;
            default:
                break;
        }
    }

    /** Long INFO: the primary setup/pairing path (long-press GUIDE
     *  still works as a bonus). On the setup screen itself it goes
     *  back to where setup was opened from. */
    private void onLongInfo() {
        if (state == STATE_SETUP) {
            if (setupReturn != SETUP_FIRST_RUN) closeSetup();
        } else if (state == STATE_GUIDE || state == STATE_WATCHING
                || state == STATE_LOADING) {
            openSetup(state);
        }
    }

    /** Flip the guide between the main list and the 24/7 list,
     *  keeping focus on the playing channel when it is listed. */
    private void toggleGuideMode() {
        guide.mode247 = !guide.mode247;
        if (currentChannel != null && guide.list().contains(currentChannel)) {
            guide.focusChannel(currentChannel);
        } else {
            guide.focusFirst();
        }
        guide.invalidate();
    }

    private void dismissBannerA() {
        ui.removeCallbacks(hideA);
        bannerA.animate().alpha(0f).setDuration(200)
                .withEndAction(() -> bannerA.setVisibility(View.GONE)).start();
    }

    private void dismissBannerC() {
        browsing = false;
        ui.removeCallbacks(hideC);
        bannerC.animate().alpha(0f).setDuration(200)
                .withEndAction(() -> bannerC.setVisibility(View.GONE)).start();
    }

    private void routeKey(int code) {
        // Digits work in guide + watching.
        if ((state == STATE_GUIDE || state == STATE_WATCHING)
                && code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9) {
            appendDigit(code - KeyEvent.KEYCODE_0);
            return;
        }
        if ((state == STATE_GUIDE || state == STATE_WATCHING)
                && code >= KeyEvent.KEYCODE_NUMPAD_0 && code <= KeyEvent.KEYCODE_NUMPAD_9) {
            appendDigit(code - KeyEvent.KEYCODE_NUMPAD_0);
            return;
        }
        switch (state) {
            case STATE_SETUP:
                if ((code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER)
                        && setup.showDemoHint) {
                    enterDemo();
                }
                break;
            case STATE_LOADING:
                if (loadFailed && (code == KeyEvent.KEYCODE_DPAD_CENTER
                        || code == KeyEvent.KEYCODE_ENTER) && activeConfig != null) {
                    startLoad(activeConfig);
                }
                break;
            case STATE_GUIDE: {
                // KEYCODE_INFO never reaches here — dispatchKeyEvent
                // handles it (short = toggle guides, long = setup).
                int act = guide.onKey(code);
                if (act == GuideView.ACT_TUNE) {
                    Channel ch = guide.focusedChannel();
                    if (ch != null) {
                        tune(ch, guide.list());
                        closeToWatching();
                    }
                } else {
                    guide.invalidate();
                }
                break;
            }
            case STATE_WATCHING:
                routeWatchingKey(code);
                break;
        }
    }

    private void routeWatchingKey(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_CHANNEL_UP:
            case KeyEvent.KEYCODE_PAGE_UP:
                zap(-1);
                break;
            case KeyEvent.KEYCODE_CHANNEL_DOWN:
            case KeyEvent.KEYCODE_PAGE_DOWN:
                zap(1);
                break;
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN: {
                if (currentList == null || currentList.isEmpty()) break;
                if (!browsing) {
                    browsing = true;
                    browseIndex = Math.max(0, currentList.indexOf(currentChannel));
                }
                int delta = code == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1;
                browseIndex = (browseIndex + delta + currentList.size()) % currentList.size();
                showBannerC();
                break;
            }
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (streamError) {
                    openGuide(data != null && currentList == data.list247);
                } else if (browsing) {
                    Channel target = currentList.get(browseIndex);
                    browsing = false;
                    bannerC.setVisibility(View.GONE);
                    tune(target, currentList);
                } else {
                    showBannerA();
                }
                break;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                // Left while watching = previous channel ("Last") —
                // since v0.1.6 this is the only previous-channel key;
                // long-press BACK is Exit now. tune() closes Banner C
                // if it was open and shows Banner A for the channel
                // landed on.
                goPreviousChannel();
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (!browsing) showBannerA();
                break;
            // KEYCODE_INFO and KEYCODE_GUIDE never reach here —
            // dispatchKeyEvent handles them (INFO: short = toggle
            // guides / Banner A, long = setup; GUIDE likewise).
        }
    }

    // ---------------- number entry ----------------

    private void appendDigit(int d) {
        if (numBuffer.length() >= 4) numBuffer.setLength(0);
        numBuffer.append(d);
        numEntry.digits = numBuffer.toString();
        numEntry.setVisibility(View.VISIBLE);
        numEntry.invalidate();
        ui.removeCallbacks(numCommit);
        ui.postDelayed(numCommit, 1200);
    }

    private void commitNumber() {
        String s = numBuffer.toString();
        numBuffer.setLength(0);
        numEntry.setVisibility(View.GONE);
        if (s.isEmpty() || data == null) return;
        int n;
        try {
            n = Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return;
        }
        if (state == STATE_WATCHING && currentList != null) {
            for (Channel ch : currentList) {
                if (numberEquals(ch, currentList, n)) {
                    tune(ch, currentList);
                    return;
                }
            }
        } else if (state == STATE_GUIDE) {
            List<Channel> l = guide.list();
            for (Channel ch : l) {
                if (numberEquals(ch, l, n)) {
                    guide.focusChannel(ch);
                    guide.invalidate();
                    return;
                }
            }
        }
    }

    private boolean numberEquals(Channel ch, List<Channel> list, int n) {
        try {
            return Integer.parseInt(displayNumberFor(ch, list)) == n;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
