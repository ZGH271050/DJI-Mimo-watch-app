package com.watch.osmo.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/**
 * Three dots that pulse in turn, for the "an older page is on its way" footer under the gallery.
 *
 * <p>Drawn rather than animated with three {@code View}s: this runs while the camera link is busy, so
 * it has to cost one canvas pass every {@value #FRAME_MS}ms and no layout at all. The colour is read
 * from {@link Ui#ACCENT} on every frame, so a theme change needs no extra plumbing.
 */
public class LoadingDots extends View {

    private static final long FRAME_MS = 80L;
    /** Phase step per frame: three dots complete a pulse roughly every 1.3s. */
    private static final float STEP = 0.06f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float phase;
    private boolean running;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!running) {
                return;
            }
            phase += STEP;
            if (phase >= 1f) {
                phase -= 1f;
            }
            invalidate();
            postDelayed(this, FRAME_MS);
        }
    };

    public LoadingDots(Context context) {
        super(context);
        paint.setStyle(Paint.Style.FILL);
        setContentDescription("正在载入");
    }

    /** Starts the pulse. Safe to call twice; the second call is a no-op. */
    public void start() {
        if (running) {
            return;
        }
        running = true;
        postDelayed(tick, 0L);
    }

    /** Stops the pulse and leaves the last frame on screen. */
    public void stop() {
        running = false;
        removeCallbacks(tick);
    }

    @Override
    protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) {
            return;
        }
        paint.setColor(Ui.ACCENT);
        float gap = w / 3f;
        float radius = Math.min(h / 2f, gap / 2.8f);
        float cy = h / 2f;
        for (int i = 0; i < 3; i++) {
            float wave = (float) Math.sin((phase + i * 0.18f) * 2 * Math.PI);
            int alpha = (int) (255 * (0.28f + 0.72f * (0.5f + 0.5f * wave)));
            paint.setAlpha(alpha);
            canvas.drawCircle(gap * (i + 0.5f), cy, radius, paint);
        }
    }
}
