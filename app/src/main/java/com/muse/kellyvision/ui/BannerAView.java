package com.muse.kellyvision.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;

import com.muse.kellyvision.data.Program;

/**
 * Banner A — the classic cable banner shown on every tune
 * (banner-a-classic.png): big number, channel, current show with a
 * progress bar, and what's on next. Drawn after draw_banners.py.
 */
public class BannerAView extends BaseView {
    public String number = "";
    public String name = "";
    public String sub = "";
    public String title = "";
    public String timeText = "";
    /** 0..1 through the current program, or -1 for no progress bar. */
    public float progress = -1;
    public String nextLabel = "";
    public String nextTitle = "";

    public BannerAView(Context ctx) {
        super(ctx);
    }

    public void setChannel(String number, String name, String sub,
                           Program now, Program next, boolean is247, long nowMs) {
        this.number = number;
        this.name = name;
        this.sub = sub == null ? "" : sub;
        if (is247) {
            this.title = name;
            this.timeText = "Plays all day";
            this.progress = -1;
            this.nextLabel = "";
            this.nextTitle = "";
        } else if (now != null) {
            this.title = now.title;
            this.timeText = Ui.rangeLabel(now);
            long span = now.stopMs - now.startMs;
            this.progress = span > 0
                    ? Math.max(0f, Math.min(1f, (nowMs - now.startMs) / (float) span)) : -1;
            if (next != null) {
                this.nextLabel = "NEXT at " + Ui.hourLabel(next.startMs);
                this.nextTitle = next.title;
            } else {
                this.nextLabel = "";
                this.nextTitle = "";
            }
        } else {
            this.title = "No guide info";
            this.timeText = "";
            this.progress = -1;
            this.nextLabel = "";
            this.nextTitle = "";
        }
        invalidate();
    }

    @Override
    protected void drawDesign(Canvas c) {
        float by0 = 516, by1 = 696;
        Ui.topRoundedGradient(c, new RectF(0, by0, 1280, by1), 12,
                android.graphics.Color.rgb(16, 48, 128),
                android.graphics.Color.rgb(10, 36, 112));
        Paint gold = new Paint();
        gold.setColor(Ui.GOLD_LINE);
        c.drawRect(12, by0, 1268, by0 + 3, gold);

        Paint numP = Ui.paint(62, true, Ui.GOLD);
        Ui.textTop(c, number, 30, by0 + 22, numP);
        float nameX = 30 + numP.measureText(number) + 24;
        nameX = Math.max(nameX, 128);
        // The channel name lives between nameX and the divider at
        // x=330: shrink it to fit that zone, then ellipsize. (Bug in
        // v0.1.2: the fit budget ignored the divider, so a wide name
        // like "Movie Classics" crossed it and collided with the
        // show title.)
        float nameW = 330 - 16 - nameX;
        Paint nameP = Ui.fitPaint(name, 38, 24, true, Color.WHITE, nameW);
        Ui.textTop(c, Ui.fit(name, nameP, nameW), nameX, by0 + 30, nameP);
        if (!sub.isEmpty()) {
            Paint subP = Ui.paint(22, false, Ui.PALE);
            Ui.textTop(c, Ui.fit(sub, subP, nameW), nameX, by0 + 78, subP);
        }

        Paint div = new Paint();
        div.setColor(Ui.BORDER);
        div.setStrokeWidth(2);
        c.drawLine(330, by0 + 18, 330, by1 - 18, div);

        Paint titleP = Ui.fitPaint(title, 36, 27, true, Color.WHITE, 548);
        Ui.textTop(c, Ui.fit(title, titleP, 548), 356, by0 + 24, titleP);
        if (!timeText.isEmpty()) {
            Ui.textTop(c, timeText, 356, by0 + 70, Ui.paint(24, false, Ui.PALE_TEXT));
        }
        if (progress >= 0) {
            Ui.roundRect(c, new RectF(356, by0 + 118, 356 + 520, by0 + 132), 7, Ui.GRID_BOT);
            if (progress > 0.01f) {
                float fw = Math.max(14, Math.min(520, 520 * progress));
                Ui.roundGradient(c, new RectF(356, by0 + 118, 356 + fw, by0 + 132),
                        7, Ui.GOLD_TOP, Ui.GOLD_BOT);
            }
        }

        if (!nextTitle.isEmpty()) {
            c.drawLine(920, by0 + 18, 920, by1 - 18, div);
            Paint nextLabelP = Ui.paint(21, false, Ui.PALE);
            Ui.textTop(c, Ui.fit(nextLabel, nextLabelP, 320), 946, by0 + 28, nextLabelP);
            Paint nextP = Ui.fitPaint(nextTitle, 30, 22, true, Color.WHITE, 320);
            Ui.textTop(c, Ui.fit(nextTitle, nextP, 320), 946, by0 + 58, nextP);
        }
    }
}
