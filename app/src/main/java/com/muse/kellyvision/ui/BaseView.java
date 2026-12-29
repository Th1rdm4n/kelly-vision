package com.muse.kellyvision.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.view.View;

/**
 * A full-screen view that draws in the 1280x720 design space of the
 * approved mockups, scaled (letterboxed) to the real screen. All
 * Kelly Vision screens extend this so mockup geometry is preserved
 * at any TV resolution.
 */
public abstract class BaseView extends View {
    public static final float DW = 1280f;
    public static final float DH = 720f;

    protected float scale = 1f;
    protected float offX = 0f;
    protected float offY = 0f;

    public BaseView(Context ctx) {
        super(ctx);
        setFocusable(false);
    }

    public static float scaleFor(int w, int h) {
        return Math.min(w / DW, h / DH);
    }

    public static float offXFor(int w, int h) {
        return (w - DW * scaleFor(w, h)) / 2f;
    }

    public static float offYFor(int w, int h) {
        return (h - DH * scaleFor(w, h)) / 2f;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        scale = scaleFor(w, h);
        offX = offXFor(w, h);
        offY = offYFor(w, h);
    }

    @Override
    protected final void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.save();
        canvas.translate(offX, offY);
        canvas.scale(scale, scale);
        drawDesign(canvas);
        canvas.restore();
    }

    /** Draw in 1280x720 design coordinates. */
    protected abstract void drawDesign(Canvas c);
}
