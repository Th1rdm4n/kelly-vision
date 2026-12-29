package com.muse.kellyvision.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;

/**
 * Pairing screen: the TV shows a 6-digit code and its LAN address;
 * the Windows setup app finds it and pushes the config (see
 * PairingServer / CONFIG.md). Reached on first run (no config) or by
 * long-pressing the remote's Info (ⓘ) button — long-pressing the
 * Guide button (TV icon) works too — never by wandering. (The
 * remote's MENU button is taken by the TV system and never reaches
 * the app.)
 */
public class SetupView extends BaseView {
    public Bitmap logo;
    public String pairingCode = "------";
    public String ipAddress = "";
    public String status = "Waiting for your computer…";
    public boolean showDemoHint;

    public SetupView(Context ctx) {
        super(ctx);
    }

    @Override
    protected void drawDesign(Canvas c) {
        Ui.vGradient(c, new RectF(0, 0, 1280, 720), Ui.NAVY_BOT, Ui.NAVY_TOP);
        if (logo != null) {
            c.drawBitmap(logo, null, new RectF(640 - 70, 36, 640 + 70, 176),
                    new Paint(Paint.FILTER_BITMAP_FLAG));
        }
        Paint title = Ui.paint(44, true, Color.WHITE);
        String t = "Set up Kelly Vision";
        Ui.textTop(c, t, 640 - title.measureText(t) / 2, 196, title);
        Paint body = Ui.paint(26, false, Ui.PALE_TEXT);
        String b1 = "Open Kelly Vision Setup on your PC and type in this code:";
        Ui.textTop(c, b1, 640 - body.measureText(b1) / 2, 262, body);

        RectF codePanel = new RectF(340, 292, 940, 442);
        Ui.shadow(c, codePanel, 12);
        Ui.roundGradient(c, codePanel, 12, Ui.PANEL_TOP, Ui.PANEL_BOT);
        Ui.roundRectStroke(c, codePanel, 12, Ui.PANEL_LINE, 2);
        Paint code = Ui.paint(110, true, Ui.GOLD);
        String spaced = pairingCode.length() == 6
                ? pairingCode.substring(0, 3) + " " + pairingCode.substring(3) : pairingCode;
        Ui.textTop(c, spaced, 640 - code.measureText(spaced) / 2, 310, code);

        if (!ipAddress.isEmpty()) {
            Paint ip = Ui.paint(24, false, Ui.PALE);
            String s = "This TV: " + ipAddress;
            Ui.textTop(c, s, 640 - ip.measureText(s) / 2, 452, ip);
        }
        Paint st = Ui.paint(24, true, Color.WHITE);
        Ui.textTop(c, status, 640 - st.measureText(status) / 2, 500, st);
        if (!showDemoHint) {
            // Drawn Info-button icon inline at the start of the line
            // (same idiot-proof treatment as the guide footers).
            Paint back = Ui.paint(20, false, Ui.PALE);
            String bk = "Long-press the Info button to go back.";
            float iconD = 21, gap = 7;
            float total = iconD + gap + back.measureText(bk);
            float sx = 640 - total / 2;
            Ui.infoButton(c, sx + iconD / 2, 544 + 12, iconD / 2, Ui.PALE);
            Ui.textTop(c, bk, sx + iconD + gap, 544, back);
        }
        if (showDemoHint) {
            Paint hint = Ui.paint(22, false, Ui.PALE);
            String h = "No PC handy? Press OK to look at the demo channels.";
            Ui.textTop(c, h, 640 - hint.measureText(h) / 2, 580, hint);
        }
    }
}
