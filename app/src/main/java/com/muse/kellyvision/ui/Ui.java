package com.muse.kellyvision.ui;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

import com.muse.kellyvision.data.Program;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Shared drawing kit. Everything is drawn in the mockups' 1280x720
 * design space (see BaseView); coordinates and text sizes in this
 * codebase are design units copied from the approved mockup scripts
 * in ~/workspace/kelly-tv-guide/.
 */
public class Ui {
    // Palette, from the approved mockups (v3 polish pass values).
    public static final int NAVY_TOP = Color.rgb(9, 25, 74);
    public static final int NAVY_BOT = Color.rgb(15, 44, 112);
    public static final int HEADER_TOP = Color.rgb(20, 62, 160);
    public static final int HEADER_BOT = Color.rgb(11, 38, 112);
    public static final int GOLD_LINE = Color.rgb(245, 197, 24);
    public static final int GOLD = Color.rgb(255, 217, 77);
    public static final int GOLD_TOP = Color.rgb(255, 226, 110);
    public static final int GOLD_BOT = Color.rgb(243, 192, 20);
    public static final int FOCUS_TEXT = Color.rgb(18, 39, 94);
    public static final int PALE = Color.rgb(157, 184, 236);
    public static final int PALE_TEXT = Color.rgb(201, 216, 248);
    public static final int NEAR_WHITE = Color.rgb(238, 243, 255);
    public static final int BORDER = Color.rgb(53, 87, 159);
    public static final int DIVIDER = Color.rgb(39, 69, 127);
    public static final int PANEL_BG = Color.rgb(8, 24, 66);
    public static final int PANEL_TOP = Color.rgb(11, 32, 84);
    public static final int PANEL_BOT = Color.rgb(8, 23, 62);
    public static final int PANEL_LINE = Color.rgb(70, 105, 175);
    public static final int GRID_BG = Color.rgb(8, 26, 74);
    public static final int GRID_TOP = Color.rgb(10, 30, 80);
    public static final int GRID_BOT = Color.rgb(8, 24, 66);
    public static final int CHAN_BG = Color.rgb(13, 42, 110);
    public static final int CHAN_TOP = Color.rgb(15, 46, 118);
    public static final int CHAN_BOT = Color.rgb(12, 38, 100);
    public static final int CHIP_BG = Color.rgb(28, 70, 168);
    public static final int CHIP_TOP = Color.rgb(36, 84, 186);
    public static final int CHIP_BOT = Color.rgb(24, 62, 152);
    public static final int CHIP_LINE = Color.rgb(90, 130, 210);
    public static final int PREVIEW_BORDER = Color.rgb(140, 170, 228);
    public static final int LIVE_RED = Color.rgb(255, 59, 48);
    public static final int LIVE_TEXT = Color.rgb(255, 107, 100);
    public static final int NOW_RED = Color.rgb(255, 84, 72);
    public static final int LOGO_TILE = Color.rgb(232, 238, 252);
    /** Dark tile (#0a2470, the guide's locked navy) used behind
     *  predominantly light logo artwork, which ghosts on LOGO_TILE
     *  no matter the halo (v0.1.13). Chosen per logo by LogoCache. */
    public static final int LOGO_TILE_DARK = Color.rgb(10, 36, 112);

    // Calmer, desaturated genre palette from the v3 polish mockup.
    public static final int[] GENRE_TOP = {
            Color.rgb(64, 96, 150),    // general steel blue
            Color.rgb(48, 99, 168),    // news
            Color.rgb(112, 62, 162),   // movie purple
            Color.rgb(52, 128, 72)};   // sports green
    public static final int[] GENRE_BOT = {
            Color.rgb(48, 74, 118),
            Color.rgb(36, 76, 132),
            Color.rgb(86, 46, 124),
            Color.rgb(38, 96, 54)};

    public static Paint paint(float size, boolean bold, int color) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTextSize(size);
        p.setColor(color);
        p.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        return p;
    }

    /** Draw text with y as the TOP of the text (PIL-style), not baseline. */
    public static void textTop(Canvas c, String s, float x, float yTop, Paint p) {
        Paint.FontMetrics fm = p.getFontMetrics();
        c.drawText(s, x, yTop - fm.ascent, p);
    }

    public static float textWidth(String s, Paint p) {
        return p.measureText(s);
    }

    /** Truncate with an ellipsis so the text fits maxWidth. */
    public static String fit(String s, Paint p, float maxWidth) {
        if (s == null || s.isEmpty()) return "";
        if (p.measureText(s) <= maxWidth) return s;
        String ell = "…";
        int lo = 0, hi = s.length();
        while (lo < hi) {
            int mid = (lo + hi + 1) / 2;
            if (p.measureText(s.substring(0, mid) + ell) <= maxWidth) lo = mid;
            else hi = mid - 1;
        }
        return lo <= 0 ? ell : s.substring(0, lo).trim() + ell;
    }

    /** Paint starting at startSize, shrunk in 1-unit steps (never below
     *  minSize) until the text fits maxWidth. Pair with fit() on the
     *  returned paint for the final ellipsize, so a label first gets
     *  smaller and only then gets cut — and can never overflow its
     *  zone into a neighbor. */
    public static Paint fitPaint(String s, float startSize, float minSize,
                                 boolean bold, int color, float maxWidth) {
        Paint p = paint(startSize, bold, color);
        if (s == null) return p;
        float size = startSize;
        while (size > minSize && p.measureText(s) > maxWidth) {
            size -= 1;
            p.setTextSize(size);
        }
        return p;
    }

    /** Word-wrap to maxWidth, at most maxLines lines (last truncated). */
    public static List<String> wrap(String s, Paint p, float maxWidth, int maxLines) {
        List<String> out = new ArrayList<>();
        if (s == null || s.isEmpty()) return out;
        String cur = "";
        for (String word : s.split("\\s+")) {
            String next = cur.isEmpty() ? word : cur + " " + word;
            if (p.measureText(next) <= maxWidth || cur.isEmpty()) {
                cur = next;
            } else {
                out.add(cur);
                if (out.size() == maxLines) return out;
                cur = word;
            }
        }
        if (!cur.isEmpty() && out.size() < maxLines) out.add(cur);
        if (out.size() == maxLines) {
            int last = out.size() - 1;
            out.set(last, fit(out.get(last), p, maxWidth));
        }
        return out;
    }

    public static void vGradient(Canvas c, RectF r, int top, int bot) {
        Paint p = new Paint();
        p.setShader(new LinearGradient(0, r.top, 0, r.bottom, top, bot,
                Shader.TileMode.CLAMP));
        c.drawRect(r, p);
    }

    public static void roundRect(Canvas c, RectF r, float radius, int fill) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);
        p.setColor(fill);
        c.drawRoundRect(r, radius, radius, p);
    }

    public static void roundRectStroke(Canvas c, RectF r, float radius, int color, float width) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(width);
        p.setColor(color);
        c.drawRoundRect(r, radius, radius, p);
    }

    public static void roundGradient(Canvas c, RectF r, float radius, int top, int bot) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, r.top, 0, r.bottom, top, bot,
                Shader.TileMode.CLAMP));
        c.drawRoundRect(r, radius, radius, p);
    }

    /** Soft drop shadow: two cheap dark rounded rects offset down
     *  behind a panel (no blur bitmaps — this redraws on focus moves). */
    public static void shadow(Canvas c, RectF r, float radius) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb(46, 0, 0, 0));
        c.drawRoundRect(new RectF(r.left - 2, r.top + 9, r.right + 2, r.bottom + 9),
                radius + 2, radius + 2, p);
        p.setColor(Color.argb(84, 0, 0, 0));
        c.drawRoundRect(new RectF(r.left, r.top + 6, r.right, r.bottom + 6),
                radius, radius, p);
    }

    /** Vertical gradient clipped to a rect with only the TOP corners
     *  rounded (the banners sit flush with the bottom of the screen). */
    public static void topRoundedGradient(Canvas c, RectF r, float radius, int top, int bot) {
        Path path = new Path();
        path.moveTo(r.left, r.bottom);
        path.lineTo(r.left, r.top + radius);
        path.quadTo(r.left, r.top, r.left + radius, r.top);
        path.lineTo(r.right - radius, r.top);
        path.quadTo(r.right, r.top, r.right, r.top + radius);
        path.lineTo(r.right, r.bottom);
        path.close();
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, r.top, 0, r.bottom, top, bot,
                Shader.TileMode.CLAMP));
        c.drawPath(path, p);
    }

    /** Draw text with extra letter spacing (design units); returns the
     *  x just past the last character. */
    public static float trackedText(Canvas c, String s, float x, float yTop, Paint p,
                                    float tracking) {
        for (int i = 0; i < s.length(); i++) {
            String ch = s.substring(i, i + 1);
            textTop(c, ch, x, yTop, p);
            x += p.measureText(ch) + tracking;
        }
        return x;
    }

    /** The small KV logo mark from the polish mockup header: a rounded
     *  square, gold outline, "KV" in gold. Box is 42x36 at (x, y). */
    public static void kvMark(Canvas c, float x, float y) {
        RectF box = new RectF(x, y, x + 42, y + 36);
        roundRect(c, box, 8, PANEL_BG);
        roundRectStroke(c, box, 8, GOLD, 2);
        Paint p = paint(21, true, GOLD);
        textTop(c, "KV", x + 21 - p.measureText("KV") / 2, y + 7, p);
    }

    /** Darken a color toward black (for block outlines). */
    public static int darken(int color, float f) {
        return Color.rgb((int) (Color.red(color) * f),
                (int) (Color.green(color) * f), (int) (Color.blue(color) * f));
    }

    /** Gradient key chip with a 1px lighter outline (radius 6). */
    public static void chipRect(Canvas c, RectF r) {
        roundGradient(c, r, 6, CHIP_TOP, CHIP_BOT);
        roundRectStroke(c, r, 6, CHIP_LINE, 1);
    }

    /** Replica of the remote's Info button: a ring with a lowercase
     *  "i" (dot + stem), drawn from Canvas primitives — no glyph font,
     *  so it reads as the actual button at any size. (cx, cy) is the
     *  centre, r the ring's outer radius. */
    public static void infoButton(Canvas c, float cx, float cy, float r, int color) {
        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(Math.max(1.6f, r * 0.18f));
        ring.setColor(color);
        c.drawCircle(cx, cy, r - ring.getStrokeWidth() / 2, ring);
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(color);
        c.drawCircle(cx, cy - r * 0.40f, r * 0.17f, fill);   // dot
        float sw = r * 0.32f;                               // stem
        c.drawRoundRect(new RectF(cx - sw / 2, cy - r * 0.08f,
                cx + sw / 2, cy + r * 0.52f), sw / 2, sw / 2, fill);
    }

    /** Footer hint whose chip carries the drawn Info-button icon
     *  instead of a text key name (Matthew: "show an icon of the
     *  actual button, so it's idiot proof"). Same geometry and
     *  advance contract as hint(). */
    public static float hintInfo(Canvas c, float x, float y, String label) {
        float kw = 42;
        chipRect(c, new RectF(x, y, x + kw, y + 30));
        infoButton(c, x + kw / 2, y + 15, 10.5f, Color.WHITE);
        Paint lp = paint(20, false, PALE_TEXT);
        textTop(c, label, x + kw + 8, y + 4, lp);
        return x + kw + 8 + lp.measureText(label) + 22;
    }

    /** Footer key chip (blue pill with the key name) + its label. */
    public static float hint(Canvas c, float x, float y, String key, String label) {
        Paint kp = paint(19, true, Color.WHITE);
        float kw = kp.measureText(key) + 18;
        chipRect(c, new RectF(x, y, x + kw, y + 30));
        textTop(c, key, x + 9, y + 4, kp);
        Paint lp = paint(20, false, PALE_TEXT);
        textTop(c, label, x + kw + 8, y + 4, lp);
        return x + kw + 8 + lp.measureText(label) + 22;
    }

    // ---------- time formatting, matching the mockups ----------

    private static final SimpleDateFormat CLOCK_FMT =
            new SimpleDateFormat("EEE, MMM d  •  h:mm a", Locale.US);
    private static final SimpleDateFormat HOUR_FMT =
            new SimpleDateFormat("h:mm a", Locale.US);
    private static final SimpleDateFormat HOUR_SHORT =
            new SimpleDateFormat("h:mm", Locale.US);

    public static String clockText(long nowMs) {
        synchronized (CLOCK_FMT) {
            return CLOCK_FMT.format(new Date(nowMs));
        }
    }

    /** "4:00 PM" style label. */
    public static String hourLabel(long ms) {
        synchronized (HOUR_FMT) {
            return HOUR_FMT.format(new Date(ms));
        }
    }

    /** "4:00 - 5:00 PM" (shared meridiem collapsed, as in the mockups). */
    public static String rangeLabel(Program p) {
        if (p == null) return "";
        String start, stop;
        synchronized (HOUR_FMT) {
            String sFull = HOUR_FMT.format(new Date(p.startMs));
            String eFull = HOUR_FMT.format(new Date(p.stopMs));
            boolean sameMeridiem = sFull.endsWith("AM") == eFull.endsWith("AM")
                    && sFull.substring(sFull.length() - 2).equals(eFull.substring(eFull.length() - 2));
            if (sameMeridiem) {
                start = HOUR_SHORT.format(new Date(p.startMs));
                stop = eFull;
            } else {
                start = sFull;
                stop = eFull;
            }
        }
        return start + " - " + stop;
    }

    public static int genreTop(int genre) {
        return GENRE_TOP[genre >= 0 && genre < GENRE_TOP.length ? genre : 0];
    }

    public static int genreBot(int genre) {
        return GENRE_BOT[genre >= 0 && genre < GENRE_BOT.length ? genre : 0];
    }
}
