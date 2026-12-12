package com.watch.osmo.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * The scan indicator: concentric rings on the glass plus a slow sweep.
 *
 * <p>A linear "scanning…" label is the one thing a round panel cannot use — there is no wide row to
 * put it on. Rings that fill the screen say the same thing and use the shape that is already there.
 *
 * <p>Full-screen, non-clickable overlay drawn behind the content. Animation is a redraw per frame
 * while {@link #setScanning(boolean)} is true and nothing at all when it is false, so an idle screen
 * costs no frames. With animations switched off the rings are drawn statically.
 */
public class ScanRadar extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();

    private boolean scanning;
    private float phase;

    public ScanRadar(Context context) {
        super(context);
        setClickable(false);
        setFocusable(false);
        paint.setStyle(Paint.Style.STROKE);
    }

    public void setScanning(boolean value) {
        if (scanning == value) {
            return;
        }
        scanning = value;
        phase = 0f;
        invalidate();
        if (scanning && Fx.on()) {
            postInvalidateOnAnimation();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        float cx = w / 2f;
        float cy = h / 2f;
        float radius = Math.min(w, h) / 2f;

        // Three rings, always there: they are the "nothing found yet" state too, just without motion.
        float[] fractions = {0.34f, 0.58f, 0.82f};
        for (int i = 0; i < fractions.length; i++) {
            float r = radius * fractions[i];
            float pulse = scanning ? 0.5f + 0.5f * (float) Math.sin(phase * 2f + i * 1.1f) : 0.35f;
            paint.setStrokeWidth(Ui.dp(getContext(), 1.2f));
            paint.setColor(Ui.alpha(Ui.ACCENT, scanning ? 0.18f + 0.22f * pulse : 0.14f));
            canvas.drawCircle(cx, cy, r, paint);
        }

        if (!scanning) {
            return;
        }

        // A 40 degree wedge sweeping once every ~2.4 s.
        float sweep = 40f;
        float start = phase * 150f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(radius * 0.05f);
        paint.setColor(Ui.alpha(Ui.ACCENT, 0.5f));
        oval.set(cx - radius * 0.82f, cy - radius * 0.82f, cx + radius * 0.82f, cy + radius * 0.82f);
        canvas.drawArc(oval, start, sweep, false, paint);

        if (Fx.on()) {
            phase += 1f / 144f;
            postInvalidateOnAnimation();
        }
    }
}
