package com.muse.kellyvision.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;

/** The little number echo shown while typing a channel number. */
public class NumEntryView extends BaseView {
    public String digits = "";

    public NumEntryView(Context ctx) {
        super(ctx);
    }

    @Override
    protected void drawDesign(Canvas c) {
        if (digits == null || digits.isEmpty()) return;
        Paint p = Ui.paint(40, true, Color.WHITE);
        String s = digits + "–";
        float w = p.measureText(s) + 36;
        RectF r = new RectF(1256 - w, 24, 1256, 84);
        Paint bg = new Paint();
        bg.setColor(Color.rgb(4, 12, 38));
        bg.setAlpha(220);
        c.drawRoundRect(r, 8, 8, bg);
        Ui.textTop(c, s, r.left + 18, 34, p);
    }
}
