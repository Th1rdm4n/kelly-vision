package com.muse.kellyvision.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;

import com.muse.kellyvision.data.Program;

/**
 * Banner C — the browse banner (banner-c-browse.png): while Kelly
 * arrows through channels, her show keeps playing; this banner shows
 * the channel she's browsing, and OK is what switches to it.
 */
public class BannerCView extends BaseView {
    public String curLine = "";      // "21 HGTV - Love It or List It"
    public String browNumber = "";
    public String browName = "";
    public String browProg = "";     // "A Christmas Wish - until 5:00 PM"

    public BannerCView(Context ctx) {
        super(ctx);
    }

    public void setBrowse(String curNumber, String curName, Program curProg,
                          String bNumber, String bName, Program bProg, boolean bIs247) {
        curLine = curNumber + " " + curName
                + (curProg != null ? " - " + curProg.title : "");
        browNumber = bNumber;
        browName = bName;
        if (bIs247) {
            browProg = "Plays all day";
        } else if (bProg != null) {
            browProg = bProg.title + " - until " + Ui.hourLabel(bProg.stopMs);
        } else {
            browProg = "No guide info";
        }
        invalidate();
    }

    @Override
    protected void drawDesign(Canvas c) {
        float by0 = 500, by1 = 696;
        Ui.topRoundedGradient(c, new RectF(0, by0, 1280, by1), 12,
                Color.rgb(16, 48, 128), Color.rgb(10, 36, 112));
        Paint gold = new Paint();
        gold.setColor(Ui.GOLD_LINE);
        c.drawRect(12, by0, 1268, by0 + 3, gold);

        Ui.textTop(c, "YOU'RE WATCHING", 30, by0 + 16, Ui.paint(19, true, Ui.PALE));
        Paint curP = Ui.fitPaint(curLine, 26, 20, true, Color.WHITE, 1190);
        Ui.textTop(c, Ui.fit(curLine, curP, 1190), 30, by0 + 42, curP);
        Paint div = new Paint();
        div.setColor(Ui.BORDER);
        div.setStrokeWidth(2);
        c.drawLine(30, by0 + 88, 1250, by0 + 88, div);

        Paint browNumP = Ui.paint(52, true, Ui.GOLD);
        Ui.textTop(c, browNumber, 30, by0 + 106, browNumP);
        // Name/program start after the number (a 3-digit number is
        // wider than the mockup's fixed offset) and must stop before
        // the OK chip at x=952: shrink to fit, then ellipsize.
        float nameX = Math.max(112, 30 + browNumP.measureText(browNumber) + 20);
        float nameW = 952 - 16 - nameX;
        Paint browNameP = Ui.fitPaint(browName, 34, 24, true, Color.WHITE, nameW);
        Ui.textTop(c, Ui.fit(browName, browNameP, nameW), nameX, by0 + 104, browNameP);
        Paint browProgP = Ui.fitPaint(browProg, 24, 18, false, Ui.PALE_TEXT, nameW);
        Ui.textTop(c, Ui.fit(browProg, browProgP, nameW), nameX, by0 + 146, browProgP);

        Paint kp = Ui.paint(19, true, Color.WHITE);
        float kw = kp.measureText("OK") + 18;
        Ui.chipRect(c, new RectF(952, by0 + 108, 952 + kw, by0 + 138));
        Ui.textTop(c, "OK", 952 + 9, by0 + 112, kp);
        Ui.textTop(c, "Watch this channel", 952 + kw + 10, by0 + 111,
                Ui.paint(23, false, Color.WHITE));
        Ui.textTop(c, "▲▼ Keep browsing", 952 + kw + 10, by0 + 148,
                Ui.paint(21, false, Ui.PALE));
    }
}
