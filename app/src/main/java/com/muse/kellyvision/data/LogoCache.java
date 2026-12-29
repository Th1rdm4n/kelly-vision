package com.muse.kellyvision.data;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Channel logo loading: memory LruCache, background fetch, failures
 * remembered for the session so a dead logo URL isn't retried on
 * every redraw. Views register a listener and invalidate on arrival.
 */
public class LogoCache {
    public interface Listener {
        void onLogoReady(String url);
    }

    private final LruCache<String, Bitmap> cache =
            new LruCache<String, Bitmap>(6 * 1024 * 1024) {
                @Override
                protected int sizeOf(String key, Bitmap b) {
                    return b.getByteCount();
                }
            };
    private final Set<String> failed = new HashSet<>();
    private final Set<String> inFlight = new HashSet<>();
    /** url -> true when the logo's artwork is predominantly light
     *  and its tile should render dark navy (v0.1.13). Decided once
     *  at fetch time, alongside the bitmap it describes. */
    private final java.util.Map<String, Boolean> darkTile =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final ExecutorService exec = Executors.newFixedThreadPool(2);
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Listener listener;

    public void setListener(Listener l) {
        listener = l;
    }

    /**
     * True when the cached logo at {@code url} is predominantly
     * light artwork (white / pale / thin-stroke network art) whose
     * tile should be the guide's dark navy so the art reads. False
     * for dark or colored artwork — and false until the logo has
     * been fetched and measured, so an unknown logo gets the
     * standard light tile.
     */
    public boolean wantsDarkTile(String url) {
        if (url == null) return false;
        Boolean b = darkTile.get(url);
        return b != null && b;
    }

    /** Cached bitmap or null; kicks off a fetch when worth trying. */
    public Bitmap get(String url) {
        if (url == null || url.isEmpty()) return null;
        Bitmap b = cache.get(url);
        if (b != null) return b;
        synchronized (inFlight) {
            if (failed.contains(url) || inFlight.contains(url)) return null;
            inFlight.add(url);
        }
        exec.execute(() -> fetch(url));
        return null;
    }

    private void fetch(String url) {
        Bitmap bmp = null;
        try (InputStream in = HttpUtil.openStream(url)) {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = 2;
            bmp = BitmapFactory.decodeStream(in, null, opts);
        } catch (Exception ignored) { }
        if (bmp != null) {
            // Measure the RAW artwork first (v0.1.13): predominantly
            // light art gets a dark navy tile at draw time and needs
            // no halo — the v0.1.11 halo alone left white and
            // thin-stroke logos (Crime+ Investigation, Wild Basin,
            // Discovery Turbo's outline art) still ghosting on the
            // light tile in Matthew's photos. Dark/colored art keeps
            // the light tile and the faint halo, which only adds a
            // definition edge there.
            boolean light = isLightArt(bmp);
            darkTile.put(url, light);
            if (!light) bmp = addHalo(bmp);
        }
        final Bitmap result = bmp;
        synchronized (inFlight) {
            inFlight.remove(url);
            if (result == null) failed.add(url);
        }
        if (result != null) {
            cache.put(url, result);
            ui.post(() -> {
                if (listener != null) listener.onLogoReady(url);
            });
        }
    }

    /** The guide's dark navy (locked design #0a2470), used for the halo. */
    private static final int HALO_NAVY = Color.rgb(10, 36, 112);

    /** Alpha at/above which a pixel counts as artwork (not padding). */
    private static final int OPAQUE_ALPHA = 128;
    /** Mean luminance (0-255) above which artwork counts as
     *  predominantly light. White art measures ~255, pale grays
     *  ~200+, gold ~170, saturated colors and dark art well under;
     *  178 keeps the logos Matthew's photos show reading well on
     *  the light tile (MGM+ gold, OWN purple, Destination
     *  America's badge) on that tile, and flips the ghosting white
     *  and outline art to the navy tile. */
    private static final double LIGHT_LUMINANCE = 178.0;

    /**
     * True when a logo's artwork is predominantly light: the mean
     * luminance of its opaque pixels (alpha >= {@link #OPAQUE_ALPHA})
     * exceeds {@link #LIGHT_LUMINANCE}. Measured on the raw decoded
     * bitmap, before any compositing. A logo with no opaque pixels,
     * or any measurement failure, counts as dark (light tile — the
     * long-standing default).
     */
    private static boolean isLightArt(Bitmap bmp) {
        try {
            int w = bmp.getWidth(), h = bmp.getHeight();
            if (w <= 0 || h <= 0) return false;
            int[] px = new int[w * h];
            bmp.getPixels(px, 0, w, 0, 0, w, h);
            long sum = 0;
            int n = 0;
            for (int argb : px) {
                if (Color.alpha(argb) < OPAQUE_ALPHA) continue;
                sum += Math.round(0.299 * Color.red(argb)
                        + 0.587 * Color.green(argb)
                        + 0.114 * Color.blue(argb));
                n++;
            }
            return n > 0 && (sum / (double) n) > LIGHT_LUMINANCE;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Pre-composite a soft navy halo behind a logo (v0.1.11). Many
     * networks ship white/light artwork meant for dark backgrounds;
     * on the guide's light logo tiles it washed out to near-invisible
     * (AMC, TV Land, AXS TV in Matthew's Dec 28 photo), while dark
     * logos looked perfect. The halo follows the logo's own alpha
     * silhouette — the bitmap drawn through a navy SRC_IN color
     * filter — blurred by a downscale/upscale pass, with the original
     * drawn on top. Transparent padding stays transparent (no
     * rectangle), dark logos only gain a faint definition edge, and
     * opaque logos get a soft shadow fringe. Done once here so every
     * logo the cache serves carries it; any failure falls back to the
     * raw bitmap.
     *
     * Since v0.1.13 the halo is applied only to dark/colored artwork
     * (where it is just a faint edge on the light tile): light
     * artwork gets a dark navy tile instead and no halo — the halo
     * alone wasn't enough for it.
     */
    private static Bitmap addHalo(Bitmap src) {
        try {
            int w = src.getWidth(), h = src.getHeight();
            if (w <= 0 || h <= 0) return src;
            int pad = Math.max(2, Math.min(10, Math.min(w, h) / 8));
            Bitmap out = Bitmap.createBitmap(w + pad * 2, h + pad * 2,
                    Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(out);

            int sw = Math.max(1, w / 4), sh = Math.max(1, h / 4);
            Bitmap small = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
            Canvas sc = new Canvas(small);
            Paint tint = new Paint(Paint.FILTER_BITMAP_FLAG);
            tint.setColorFilter(new PorterDuffColorFilter(
                    HALO_NAVY, PorterDuff.Mode.SRC_IN));
            sc.drawBitmap(src, null, new RectF(0, 0, sw, sh), tint);

            Paint up = new Paint(Paint.FILTER_BITMAP_FLAG);
            RectF dst = new RectF(pad, pad, pad + w, pad + h);
            // Two passes: the upscale blur spreads the alpha thin, so a
            // second draw deepens the halo to a readable level.
            canvas.drawBitmap(small, null, dst, up);
            canvas.drawBitmap(small, null, dst, up);
            small.recycle();

            canvas.drawBitmap(src, pad, pad, null);
            return out;
        } catch (Throwable t) {
            return src;
        }
    }
}
