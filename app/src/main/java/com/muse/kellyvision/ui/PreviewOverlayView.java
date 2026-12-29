package com.muse.kellyvision.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;

/**
 * Draws over the guide's preview window: its border and the LIVE
 * bar naming the tuned channel. The video itself is the VideoView
 * underneath. On a stream error it fills the window with a calm
 * message instead.
 */
public class PreviewOverlayView extends BaseView {
    private String line = "";
    private boolean error;

    public PreviewOverlayView(Context ctx) {
        super(ctx);
    }

    public void setLine(String s) {
        line = s == null ? "" : s;
        invalidate();
    }

    public void setError(boolean e) {
        error = e;
        invalidate();
    }

    @Override
    protected void drawDesign(Canvas c) {
        RectF r = GuideView.PREVIEW;
        if (error) {
            Ui.roundGradient(c, r, 12, Ui.PANEL_TOP, Ui.PANEL_BOT);
            Paint p = Ui.paint(20, true, Color.WHITE);
            String s = "Can't play this channel";
            Ui.textTop(c, s, r.centerX() - p.measureText(s) / 2, r.centerY() - 26, p);
            Paint p2 = Ui.paint(18, false, Ui.PALE);
            String s2 = "right now — try another one";
            Ui.textTop(c, s2, r.centerX() - p2.measureText(s2) / 2, r.centerY() + 4, p2);
        } else {
            // LIVE bar across the bottom of the preview (gradient).
            RectF bar = new RectF(r.left, r.bottom - 44, r.right, r.bottom);
            Ui.vGradient(c, bar, Color.argb(232, 10, 26, 66),
                    Color.argb(232, 4, 12, 38));
            Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
            dot.setColor(Ui.LIVE_RED);
            c.drawCircle(r.left + 20, r.bottom - 22, 7, dot);
            Paint live = Ui.paint(21, true, Ui.LIVE_TEXT);
            Ui.textTop(c, "LIVE", r.left + 36, r.bottom - 35, live);
            float x = r.left + 36 + live.measureText("LIVE ");
            Paint tp = Ui.paint(21, true, Color.WHITE);
            Ui.textTop(c, Ui.fit(line, tp, r.right - x - 10), x, r.bottom - 35, tp);
        }
        Ui.roundRectStroke(c, r, 12, Ui.PREVIEW_BORDER, 2);
    }
}
