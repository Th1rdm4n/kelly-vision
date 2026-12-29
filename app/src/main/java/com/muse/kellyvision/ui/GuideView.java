package com.muse.kellyvision.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.KeyEvent;

import com.muse.kellyvision.data.Channel;
import com.muse.kellyvision.data.Epg;
import com.muse.kellyvision.data.GuideData;
import com.muse.kellyvision.data.LogoCache;
import com.muse.kellyvision.data.Program;

import java.util.List;

/**
 * The guide screens (main EPG grid + 24/7 list), drawn after the
 * approved mockups in ~/workspace/kelly-tv-guide/. The view owns the
 * focus model; MainActivity routes keys here and acts on ACT_TUNE.
 * The preview window rect is left unpainted — the VideoView sits
 * under this view and shows through; PreviewOverlayView draws its
 * border and LIVE bar on top.
 */
public class GuideView extends BaseView {
    public static final int ACT_NONE = 0;
    public static final int ACT_TUNE = 1;

    // Geometry from draw_mockup_v1.py / draw_mockup_v2.py.
    public static final RectF PREVIEW = new RectF(24, 76, 424, 301);
    private static final float INFO_X = 442, INFO_Y = 76, INFO_R = 1256, INFO_B = 301;
    private static final float GX = 24, GY = 314, GR = 1256;
    private static final float CHAN_W = 220;
    private static final float PROG_X = GX + CHAN_W;      // 244
    private static final float PROG_W = GR - PROG_X;      // 1012
    private static final int ROWS = 5;
    private static final float ROW_H = 62;
    private static final long WIN_MIN = 120;

    public GuideData data;
    public LogoCache logos;
    public boolean mode247;

    // Focus model. focusIndex is into the current list; in main mode
    // focusStartMs is the focus ANCHOR: an instant inside the
    // focused cell (a programme, or a no-data gap when no programme
    // covers it). Before v0.1.13 it was always a programme's start,
    // which is what let focus — and the window dragged behind it —
    // leap hours across an EPG gap.
    public int focusIndex = 0;
    public long winStartMs;
    public long focusStartMs;

    public GuideView(Context ctx) {
        super(ctx);
        winStartMs = floor30(System.currentTimeMillis());
        focusStartMs = winStartMs;
    }

    public List<Channel> list() {
        if (data == null) return java.util.Collections.emptyList();
        return mode247 ? data.list247 : data.mainList;
    }

    public Channel focusedChannel() {
        List<Channel> l = list();
        if (l.isEmpty()) return null;
        return l.get(Math.max(0, Math.min(focusIndex, l.size() - 1)));
    }

    public Program focusedProgram() {
        if (mode247 || data == null) return null;
        Channel ch = focusedChannel();
        if (ch == null) return null;
        // The programme AT the focus anchor, or null when the anchor
        // sits in a no-data gap (the gap cell is then the focus).
        // Before v0.1.13 this fell back to currentOrNext, which
        // silently leapt across a gap to the next programme however
        // far away it was — half of the "guide kicked forward to
        // 5 AM" bug.
        return data.epg.at(ch, focusStartMs);
    }

    /** Display number for a channel in the current guide mode. */
    public String displayNumber(Channel ch) {
        if (mode247) {
            int i = list().indexOf(ch);
            return i >= 0 ? String.valueOf(i + 1) : "";
        }
        return ch.number == null ? "" : ch.number;
    }

    // ---------------- focus movement ----------------

    private static long floor30(long ms) {
        return ms - (ms % (30 * 60_000L));
    }

    /** The earliest the window may ever start: the half-hour block
     *  containing "now". The guide does not browse into the past. */
    private static long earliestWinMs() {
        return floor30(System.currentTimeMillis());
    }

    public void focusFirst() {
        focusIndex = 0;
        winStartMs = floor30(System.currentTimeMillis());
        refocusProgramAt(winStartMs);
        invalidate();
    }

    public void focusChannel(Channel ch) {
        int i = list().indexOf(ch);
        if (i >= 0) focusIndex = i;
        winStartMs = floor30(System.currentTimeMillis());
        refocusProgramAt(winStartMs);
    }

    /** After the focused channel changes, put the focus anchor at
     *  the given time on the newly focused channel (keeps your place
     *  when moving rows). The anchor is just an instant: whatever
     *  cell covers it — programme or gap — is the focus. Before
     *  v0.1.13 this resolved through currentOrNext and snapped the
     *  anchor to the next programme's start, dragging the window
     *  across gaps behind it. */
    private void refocusProgramAt(long t) {
        if (mode247 || data == null) {
            focusStartMs = t;
            return;
        }
        Channel ch = focusedChannel();
        if (ch == null) return;
        // Never anchor in the past: an anchor older than the
        // earliest browsable time looks up there instead (which
        // lands inside the programme on air now, when there is one).
        focusStartMs = Math.max(t, earliestWinMs());
        ensureFocusVisible();
    }

    private void ensureFocusVisible() {
        if (focusStartMs < winStartMs) {
            // Scroll back to keep the focus anchor visible, but
            // never into the past: the window's left edge stops at
            // the start of the current half-hour block. A programme
            // that started earlier but is still in progress overlaps
            // the first column and is drawn clipped (with a ◄
            // marker); it stays focusable even though its start is
            // off-window.
            winStartMs = Math.max(earliestWinMs(), floor30(focusStartMs));
        }
        while (focusStartMs >= winStartMs + WIN_MIN * 60_000L) {
            winStartMs += 30 * 60_000L;
        }
    }

    /** Data was swapped in (cache load / background refresh): keep the
     *  same channel + approximate program focus, never jump. */
    public void onDataSwapped() {
        List<Channel> l = list();
        if (focusIndex >= l.size()) focusIndex = Math.max(0, l.size() - 1);
        if (!mode247) refocusProgramAt(focusStartMs);
        invalidate();
    }

    /** Returns ACT_TUNE when OK was pressed on a channel. */
    public int onKey(int keyCode) {
        List<Channel> l = list();
        if (l.isEmpty()) return ACT_NONE;
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
                moveChannel(-1);
                return ACT_NONE;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                moveChannel(1);
                return ACT_NONE;
            case KeyEvent.KEYCODE_CHANNEL_UP:
            case KeyEvent.KEYCODE_PAGE_UP:
                moveChannel(-ROWS);
                return ACT_NONE;
            case KeyEvent.KEYCODE_CHANNEL_DOWN:
            case KeyEvent.KEYCODE_PAGE_DOWN:
                moveChannel(ROWS);
                return ACT_NONE;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (!mode247) moveProgram(-1);
                return ACT_NONE;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (!mode247) moveProgram(1);
                return ACT_NONE;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                return ACT_TUNE;
        }
        return ACT_NONE;
    }

    private void moveChannel(int delta) {
        List<Channel> l = list();
        int next = Math.max(0, Math.min(l.size() - 1, focusIndex + delta));
        if (next == focusIndex) return;
        focusIndex = next;
        if (!mode247) refocusProgramAt(focusStartMs);
        invalidate();
    }

    /**
     * Time navigation (v0.1.13): Left/Right step the WINDOW by a
     * fixed 30 minutes from its current start, and the focus anchor
     * rides along by the same delta, landing on whatever cell —
     * programme or gap — covers it on the focused channel. Before
     * this, Left/Right walked programme-to-programme and
     * ensureFocusVisible dragged the window behind the target: one
     * Right press on a channel whose next programme started at
     * 5:00 AM re-anchored the whole guide to 5 AM (Matthew's
     * report). The window is now anchored to itself, never to
     * programme boundaries.
     *
     * Clamps: forward stops at the last window that still
     * intersects the loaded EPG (the half-hour block containing
     * the final programme end); backward stops at the earliest
     * browsable window (the v0.1.5 no-past rule).
     */
    private void moveProgram(int dir) {
        if (data == null) return;
        Channel ch = focusedChannel();
        if (ch == null) return;
        long step = dir * 30 * 60_000L;
        long newWin = winStartMs + step;
        if (dir < 0) {
            newWin = Math.max(newWin, earliestWinMs());
        } else {
            long maxStop = data.epg.maxStopMs();
            if (maxStop <= 0) return; // no guide data: nowhere to go
            long lastWin = floor30(maxStop - 1);
            if (newWin > lastWin) newWin = lastWin;
        }
        long delta = newWin - winStartMs;
        if (delta == 0) return;
        winStartMs = newWin;
        focusStartMs += delta;
        // The anchor rides the window, so it stays inside it; the
        // clamps are belt-and-braces for anchors restored from a
        // data swap.
        if (focusStartMs < winStartMs) focusStartMs = winStartMs;
        if (focusStartMs >= winStartMs + WIN_MIN * 60_000L) {
            focusStartMs = winStartMs;
        }
        invalidate();
    }

    // ---------------- drawing ----------------

    @Override
    protected void drawDesign(Canvas c) {
        drawBackground(c);
        drawHeader(c);
        drawInfo(c);
        drawGrid(c);
        drawFooter(c);
    }

    private void drawBackground(Canvas c) {
        // Full-height vertical gradient, leaving the preview rect
        // clear so the video underneath shows through.
        Paint p = new Paint();
        p.setShader(new android.graphics.LinearGradient(0, 0, 0, 720,
                Ui.NAVY_TOP, Ui.NAVY_BOT, android.graphics.Shader.TileMode.CLAMP));
        float px0 = PREVIEW.left, py0 = PREVIEW.top, px1 = PREVIEW.right, py1 = PREVIEW.bottom;
        c.drawRect(0, 0, 1280, py0, p);
        c.drawRect(0, py1, 1280, 720, p);
        c.drawRect(0, py0, px0, py1, p);
        c.drawRect(px1, py0, 1280, py1, p);
    }

    private void drawHeader(Canvas c) {
        Ui.vGradient(c, new RectF(0, 0, 1280, 64), Ui.HEADER_TOP, Ui.HEADER_BOT);
        Paint fill = new Paint();
        fill.setColor(Ui.GOLD_LINE);
        c.drawRect(0, 61, 1280, 64, fill);
        Ui.kvMark(c, 24, 14);
        Paint white = Ui.paint(33, true, Color.WHITE);
        Paint gold = Ui.paint(33, true, Ui.GOLD);
        float x = 80;
        if (mode247) {
            x = Ui.trackedText(c, "24/7 ", x, 15, gold, 3);
            x = Ui.trackedText(c, "GUIDE", x, 15, white, 3);
        } else {
            x = Ui.trackedText(c, "TV ", x, 15, white, 3);
            x = Ui.trackedText(c, "GUIDE", x, 15, gold, 3);
        }
        if (data != null && data.demo) {
            float cx = x + 20;
            Paint dp = Ui.paint(16, true, Ui.GOLD);
            float tw = dp.measureText("DEMO") + 16;
            Ui.roundRectStroke(c, new RectF(cx, 20, cx + tw, 46), 5, Ui.GOLD, 2);
            Ui.textTop(c, "DEMO", cx + 8, 24, dp);
        }
        Paint clock = Ui.paint(26, true, Color.WHITE);
        String ct = Ui.clockText(System.currentTimeMillis());
        Ui.textTop(c, ct, 1254 - clock.measureText(ct), 17, clock);
    }

    private void drawInfo(Canvas c) {
        RectF panel = new RectF(INFO_X, INFO_Y, INFO_R, INFO_B);
        Ui.shadow(c, panel, 12);
        Ui.roundGradient(c, panel, 12, Ui.PANEL_TOP, Ui.PANEL_BOT);
        Ui.roundRectStroke(c, panel, 12, Ui.PANEL_LINE, 2);
        Paint hl = new Paint();
        hl.setColor(Color.rgb(110, 145, 205));
        hl.setStrokeWidth(1);
        c.drawLine(INFO_X + 12, INFO_Y + 2, INFO_R - 12, INFO_Y + 2, hl);
        Channel ch = focusedChannel();
        Paint meta = Ui.paint(22, false, Ui.PALE_TEXT);
        Paint descP = Ui.paint(22, false, Ui.NEAR_WHITE);
        String titleS, metaS, descS;
        if (ch == null) {
            titleS = "No channels";
            metaS = "";
            descS = "No channels are in this list yet.";
        } else if (mode247) {
            titleS = ch.name;
            metaS = "Channel " + displayNumber(ch) + "  •  24/7 - plays all day";
            descS = ch.description != null && !ch.description.isEmpty()
                    ? ch.description : "Plays all day, every day.";
        } else {
            Program p = focusedProgram();
            if (p != null) {
                titleS = p.title;
                metaS = displayNumber(ch) + " " + ch.name + "  •  " + Ui.rangeLabel(p);
                descS = p.desc != null && !p.desc.isEmpty()
                        ? p.desc : "No description for this program.";
            } else {
                titleS = "No guide info";
                metaS = displayNumber(ch) + " " + ch.name;
                descS = "We don't have guide information for this channel right now.";
            }
        }
        Paint titleFit = Ui.fitPaint(titleS, 31, 24, true, Ui.GOLD, 774);
        Ui.textTop(c, Ui.fit(titleS, titleFit, 774), INFO_X + 20, INFO_Y + 16, titleFit);
        Ui.textTop(c, Ui.fit(metaS, meta, 774), INFO_X + 20, INFO_Y + 58, meta);
        Paint dv = new Paint();
        dv.setColor(Color.rgb(45, 76, 140));
        dv.setStrokeWidth(1);
        c.drawLine(INFO_X + 22, INFO_Y + 88, INFO_R - 22, INFO_Y + 88, dv);
        java.util.List<String> lines = Ui.wrap(descS, descP, 760, 3);
        for (int i = 0; i < lines.size(); i++) {
            Ui.textTop(c, lines.get(i), INFO_X + 20, INFO_Y + 98 + i * 30, descP);
        }
        float hy = INFO_Y + 98 + lines.size() * 30 + 8;
        if (hy + 30 <= INFO_B + 2) {
            Ui.chipRect(c, new RectF(INFO_X + 20, hy, INFO_X + 62, hy + 30));
            Paint ok = Ui.paint(19, true, Color.WHITE);
            Ui.textTop(c, "OK", INFO_X + 29, hy + 4, ok);
            Ui.textTop(c, "to watch this channel", INFO_X + 70, hy + 4,
                    Ui.paint(20, false, Ui.PALE));
        }
    }

    private float xForMin(long minutesFromWinStart) {
        return PROG_X + (float) (PROG_W * minutesFromWinStart / (double) WIN_MIN);
    }

    private void drawGrid(Canvas c) {
        RectF outer = new RectF(GX, GY, GR, GY + 36 + ROWS * ROW_H);
        Ui.shadow(c, outer, 12);
        Ui.roundGradient(c, outer, 12, Ui.GRID_TOP, Ui.GRID_BOT);
        Ui.roundRectStroke(c, outer, 12, Ui.PANEL_LINE, 2);
        List<Channel> l = list();
        int pageTop = l.isEmpty() ? 0 : (focusIndex / ROWS) * ROWS;
        int visible = Math.min(ROWS, Math.max(0, l.size() - pageTop));

        // Ruler row
        Paint head = Ui.paint(19, false, Ui.PALE);
        String headS = "Showing " + visible + " of " + l.size();
        Ui.textTop(c, headS, GX + (CHAN_W - head.measureText(headS)) / 2, GY + 8, head);
        if (mode247) {
            Paint note = Ui.paint(22, true, Color.WHITE);
            String n = "Always on - pick one and it plays";
            Ui.textTop(c, n, PROG_X + (PROG_W - note.measureText(n)) / 2, GY + 6, note);
        } else {
            Paint tHour = Ui.paint(21, true, Color.WHITE);
            Paint tHalf = Ui.paint(20, false, Color.rgb(170, 195, 235));
            for (int i = 0; i < 4; i++) {
                long slot = winStartMs + i * 30 * 60_000L;
                Ui.textTop(c, Ui.hourLabel(slot), xForMin(i * 30L) + 14, GY + 7,
                        i % 2 == 0 ? tHour : tHalf);
            }
        }
        Paint line = new Paint();
        line.setColor(Ui.BORDER);
        line.setStrokeWidth(2);
        c.drawLine(PROG_X, GY + 6, PROG_X, GY + 32, line);
        Paint hair = new Paint();
        hair.setColor(Color.rgb(45, 76, 140));
        hair.setStrokeWidth(1);
        c.drawLine(GX + 8, GY + 36, GR - 8, GY + 36, hair);

        for (int r = 0; r < visible; r++) {
            int idx = pageTop + r;
            Channel ch = l.get(idx);
            float ry = GY + 36 + r * ROW_H;
            if (r > 0) {
                Paint div = new Paint();
                div.setColor(Color.rgb(35, 62, 116));
                div.setStrokeWidth(1);
                c.drawLine(GX + 8, ry, GR - 8, ry, div);
            }
            drawChanCell(c, ch, idx, ry);
            if (mode247) draw247Bar(c, ch, idx, ry);
            else drawBlocks(c, ch, idx, ry);
        }

        // NOW line (main guide, only when now is inside the window)
        if (!mode247) {
            long now = System.currentTimeMillis();
            long winEnd = winStartMs + WIN_MIN * 60_000L;
            if (now >= winStartMs && now < winEnd) {
                float nx = xForMin((now - winStartMs) / 60_000L);
                Paint glowP = new Paint(Paint.ANTI_ALIAS_FLAG);
                glowP.setColor(Color.argb(90, 255, 70, 60));
                glowP.setStrokeWidth(9);
                c.drawLine(nx, GY + 4, nx, GY + 36 + ROWS * ROW_H - 4, glowP);
                Paint np = new Paint(Paint.ANTI_ALIAS_FLAG);
                np.setColor(Ui.NOW_RED);
                np.setStrokeWidth(3);
                c.drawLine(nx, GY + 2, nx, GY + 36 + ROWS * ROW_H - 2, np);
                Path tri = new Path();
                tri.moveTo(nx - 7, GY + 2);
                tri.lineTo(nx + 7, GY + 2);
                tri.lineTo(nx, GY + 13);
                tri.close();
                np.setStyle(Paint.Style.FILL);
                c.drawPath(tri, np);
            }
        }
    }

    private void drawChanCell(Canvas c, Channel ch, int idx, float ry) {
        Ui.vGradient(c, new RectF(GX + 2, ry + 2, PROG_X - 2, ry + ROW_H - 2),
                Ui.CHAN_TOP, Ui.CHAN_BOT);
        String num = displayNumber(ch);
        Paint numP = Ui.paint(30, true, Ui.GOLD);
        Ui.textTop(c, num, GX + 58 - numP.measureText(num), ry + (mode247 ? 6 : 14), numP);
        Bitmap logo = logos != null ? logos.get(ch.logoUrl) : null;
        if (logo != null) {
            RectF tile = new RectF(GX + 68, ry + 10, GX + 182, ry + 52);
            // Per-logo adaptive tile (v0.1.13): predominantly light
            // artwork renders on the guide's dark navy, where white
            // art pops; dark/colored artwork keeps the light tile.
            // LogoCache measured the logo when it was fetched.
            int tileColor = logos.wantsDarkTile(ch.logoUrl)
                    ? Ui.LOGO_TILE_DARK : Ui.LOGO_TILE;
            Ui.roundRect(c, tile, 6, tileColor);
            float pad = 5;
            float availW = tile.width() - pad * 2, availH = tile.height() - pad * 2;
            float sc = Math.min(availW / logo.getWidth(), availH / logo.getHeight());
            float w = logo.getWidth() * sc, h = logo.getHeight() * sc;
            RectF dst = new RectF(tile.centerX() - w / 2, tile.centerY() - h / 2,
                    tile.centerX() + w / 2, tile.centerY() + h / 2);
            c.drawBitmap(logo, null, dst, new Paint(Paint.FILTER_BITMAP_FLAG));
        } else if (mode247) {
            Paint tag = Ui.paint(16, false, Ui.PALE);
            String t = "24/7";
            Ui.textTop(c, t, GX + 50 - tag.measureText(t) / 2, ry + 40, tag);
        } else {
            Paint name = Ui.paint(19, true, Color.WHITE);
            Ui.textTop(c, Ui.fit(ch.name, name, 146), GX + 70, ry + 11, name);
            String sub = ch.sub != null ? ch.sub : ch.category;
            Ui.textTop(c, Ui.fit(sub, Ui.paint(16, false, Ui.PALE), 146),
                    GX + 70, ry + 36, Ui.paint(16, false, Ui.PALE));
        }
    }

    private void drawBlocks(Canvas c, Channel ch, int idx, float ry) {
        long winEnd = winStartMs + WIN_MIN * 60_000L;
        // The row is drawn from Epg.cells: programmes AND the
        // no-data spans between them, clipped to the window and
        // covering it end to end (v0.1.13). Before this, a channel
        // with partial coverage rendered its gaps as bare grid
        // background — nothing to see, nothing to focus (ch 76's
        // empty row in Matthew's photo); only a fully empty window
        // got a substitute block. A gap is now a real cell labelled
        // "No information", and it takes the focus highlight like
        // any other cell (OK on it tunes the channel, as always).
        List<Epg.Cell> cells = data != null
                ? data.epg.cells(ch, winStartMs, winEnd)
                : java.util.Collections.emptyList();
        Program focus = idx == focusIndex ? focusedProgram() : null;
        for (Epg.Cell cell : cells) {
            long sMin = Math.max(0, (cell.startMs - winStartMs) / 60_000L);
            long eMin = Math.min(WIN_MIN, (cell.stopMs - winStartMs) / 60_000L);
            float bx0 = xForMin(sMin) + 3;
            float bx1 = xForMin(eMin) - 3;
            if (bx1 - bx0 < 10) continue;
            Program p = cell.program;
            boolean isFocus;
            if (p != null) {
                isFocus = focus != null && p.startMs == focus.startMs
                        && p.stopMs == focus.stopMs;
            } else {
                // Gap focus: this row is focused, no programme
                // covers the anchor, and the anchor sits in this gap.
                isFocus = idx == focusIndex && focus == null
                        && focusStartMs >= cell.startMs
                        && focusStartMs < cell.stopMs;
            }
            RectF b = new RectF(bx0, ry + 5, bx1, ry + ROW_H - 5);
            if (isFocus) {
                drawFocusGlow(c, b);
                Ui.roundGradient(c, b, 8, Ui.GOLD_TOP, Ui.GOLD_BOT);
                Ui.roundRectStroke(c, b, 8, Color.rgb(255, 244, 190), 2);
                Ui.roundRectStroke(c, new RectF(bx0 + 3, ry + 8, bx1 - 3, ry + ROW_H - 8),
                        6, Color.WHITE, 2);
            } else {
                int genre = p != null ? p.genre : Program.GENRE_GENERAL;
                Ui.roundGradient(c, b, 8, Ui.genreTop(genre), Ui.genreBot(genre));
                Ui.roundRectStroke(c, b, 8, Ui.darken(Ui.genreBot(genre), 0.75f), 1);
            }
            String label;
            if (p != null) {
                label = p.title;
                if (p.startMs < winStartMs) label = "◄ " + label;
                if (p.stopMs > winEnd) label = label + " ►";
            } else {
                label = "No information";
            }
            Paint tp = Ui.paint(21, true, isFocus ? Ui.FOCUS_TEXT
                    : p != null ? Color.WHITE : Ui.PALE_TEXT);
            Ui.textTop(c, Ui.fit(label, tp, bx1 - bx0 - 26), bx0 + 13, ry + 19, tp);
        }
    }

    /** Translucent gold halo behind the focused block (mockup glow). */
    private void drawFocusGlow(Canvas c, RectF b) {
        Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        glow.setStyle(Paint.Style.FILL);
        glow.setColor(Color.argb(110, 255, 205, 40));
        c.drawRoundRect(new RectF(b.left - 6, b.top - 6, b.right + 6, b.bottom + 6),
                12, 12, glow);
    }

    private void draw247Bar(Canvas c, Channel ch, int idx, float ry) {
        boolean isFocus = idx == focusIndex;
        RectF b = new RectF(PROG_X + 3, ry + 5, GR - 3, ry + ROW_H - 5);
        if (isFocus) {
            drawFocusGlow(c, b);
            Ui.roundGradient(c, b, 8, Ui.GOLD_TOP, Ui.GOLD_BOT);
            Ui.roundRectStroke(c, b, 8, Color.rgb(255, 244, 190), 2);
            Ui.roundRectStroke(c, new RectF(b.left + 3, ry + 8, b.right - 3, ry + ROW_H - 8),
                    6, Color.WHITE, 2);
        } else {
            Ui.roundGradient(c, b, 8, Ui.genreTop(Program.GENRE_GENERAL),
                    Ui.genreBot(Program.GENRE_GENERAL));
            Ui.roundRectStroke(c, b, 8,
                    Ui.darken(Ui.genreBot(Program.GENRE_GENERAL), 0.75f), 1);
        }
        Paint pillP = Ui.paint(17, true, isFocus ? Ui.GOLD : Ui.PALE_TEXT);
        String pill = "ALL DAY";
        float pw = pillP.measureText(pill) + 22;
        RectF pillR = new RectF(GR - pw - 12, ry + 17, GR - 12, ry + 45);
        Ui.roundRect(c, pillR, 13, isFocus ? Ui.FOCUS_TEXT : Ui.CHAN_BG);
        Ui.textTop(c, pill, GR - pw - 1, ry + 22, pillP);
        float nameW = (GR - pw - 24) - (PROG_X + 14);
        Paint nameP = Ui.fitPaint(ch.name, 25, 19, true,
                isFocus ? Ui.FOCUS_TEXT : Color.WHITE, nameW);
        Ui.textTop(c, Ui.fit(ch.name, nameP, nameW), PROG_X + 14, ry + 17, nameP);
    }

    private void drawFooter(Canvas c) {
        float fy = GY + 36 + ROWS * ROW_H + 14;
        float x = 24;
        x = Ui.hint(c, x, fy, "OK", "Watch");
        x = Ui.hint(c, x, fy, "▲▼", "Channels");
        x = Ui.hint(c, x, fy, "CH", "Page");
        if (mode247) {
            x = Ui.hintInfo(c, x, fy, "TV Guide");
        } else {
            x = Ui.hint(c, x, fy, "◄►", "Time");
            x = Ui.hintInfo(c, x, fy, "24/7 Guide");
        }
        x = Ui.hint(c, x, fy, "BACK", "Watching");
        x = Ui.hint(c, x, fy, "BACK", "Hold: Exit");
        List<Channel> l = list();
        int pageTop = l.isEmpty() ? 0 : (focusIndex / ROWS) * ROWS;
        String tail = null;
        if (pageTop + ROWS < l.size()) tail = "More channels below ▼";
        else if (pageTop > 0) tail = "More channels above ▲";
        if (tail != null) {
            // The hint row is long; shrink the tail to whatever
            // room is left rather than dropping or crowding it.
            Paint tp = Ui.fitPaint(tail, 21, 16, false, Ui.PALE_TEXT,
                    Math.max(40, GR - x - 4));
            Ui.textTop(c, tail, GR - tp.measureText(tail), fy + 4, tp);
        }
    }
}
