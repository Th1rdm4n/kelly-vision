package com.muse.kellyvision.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;

/**
 * Loading screen after kelly-vision-loading.png: KV logo, wordmark,
 * a gold progress bar and "Getting your channels ready…". When a
 * load fails with no cache to fall back on, it shows a calm message
 * with what to press (Matthew-facing, not Kelly-facing).
 */
public class LoadingView extends BaseView {
    public Bitmap logo;
    public float progress = 0.05f;
    public String message = "Getting your channels ready…";
    public String error;      // non-null = error state
    public String errorHint;

    public LoadingView(Context ctx) {
        super(ctx);
    }

    @Override
    protected void drawDesign(Canvas c) {
        Ui.vGradient(c, new RectF(0, 0, 1280, 720), Ui.NAVY_BOT, Ui.NAVY_TOP);
        if (logo != null) {
            float w = 300, h = 300;
            c.drawBitmap(logo, null, new RectF(640 - w / 2, 84, 640 + w / 2, 84 + h),
                    new Paint(Paint.FILTER_BITMAP_FLAG));
        }
        Paint kelly = Ui.paint(64, true, Color.WHITE);
        Paint vision = Ui.paint(64, true, Ui.GOLD);
        String k = "KELLY ", v = "VISION";
        float total = kelly.measureText(k) + vision.measureText(v);
        float x = 640 - total / 2;
        Ui.textTop(c, k, x, 412, kelly);
        Ui.textTop(c, v, x + kelly.measureText(k), 412, vision);

        if (error != null) {
            Paint ep = Ui.paint(26, true, Color.WHITE);
            Ui.textTop(c, Ui.fit(error, ep, 900), 640 - ep.measureText(Ui.fit(error, ep, 900)) / 2,
                    520, ep);
            if (errorHint != null) {
                Paint hp = Ui.paint(22, false, Ui.PALE_TEXT);
                String h = Ui.fit(errorHint, hp, 900);
                Ui.textTop(c, h, 640 - hp.measureText(h) / 2, 562, hp);
            }
            return;
        }
        // Progress bar (design: x 340..940, y 520, h 26).
        Ui.roundRect(c, new RectF(340, 520, 940, 546), 13, Ui.GRID_BOT);
        Ui.roundRectStroke(c, new RectF(340, 520, 940, 546), 13, Ui.PANEL_LINE, 2);
        float fw = Math.max(26, 600 * Math.min(1f, progress));
        Ui.roundGradient(c, new RectF(343, 523, 340 + fw - 3, 543), 10,
                Ui.GOLD_TOP, Ui.GOLD_BOT);
        Paint mp = Ui.paint(27, false, Ui.PALE_TEXT);
        String m = Ui.fit(message, mp, 900);
        Ui.textTop(c, m, 640 - mp.measureText(m) / 2, 564, mp);
    }
}
