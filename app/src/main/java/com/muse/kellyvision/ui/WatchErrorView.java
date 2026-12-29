package com.muse.kellyvision.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;

/** Calm full-screen-watching error panel: never scary, one way out. */
public class WatchErrorView extends BaseView {
    public WatchErrorView(Context ctx) {
        super(ctx);
    }

    @Override
    protected void drawDesign(Canvas c) {
        RectF panel = new RectF(390, 290, 890, 430);
        Ui.shadow(c, panel, 12);
        Ui.roundGradient(c, panel, 12, Ui.PANEL_TOP, Ui.PANEL_BOT);
        Ui.roundRectStroke(c, panel, 12, Ui.PANEL_LINE, 2);
        // Shrink-to-fit against the panel's inner width, so the text
        // can never spill past the panel edges.
        float maxW = panel.width() - 40;
        String s = "Can't play this channel right now";
        Paint p = Ui.fitPaint(s, 26, 20, true, Color.WHITE, maxW);
        s = Ui.fit(s, p, maxW);
        Ui.textTop(c, s, 640 - p.measureText(s) / 2, 322, p);
        String s2 = "Press OK to open the guide";
        Paint p2 = Ui.fitPaint(s2, 21, 16, false, Ui.PALE_TEXT, maxW);
        s2 = Ui.fit(s2, p2, maxW);
        Ui.textTop(c, s2, 640 - p2.measureText(s2) / 2, 366, p2);
    }
}
