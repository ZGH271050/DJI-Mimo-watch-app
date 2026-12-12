package com.watch.osmo.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * Progress drawn as one ring hugging the panel edge.
 *
 * <p>This is the one control a round display does better than a rectangular one: a horizontal bar
 * spends the widest part of the screen on one short line, while an arc can use the whole
 * circumference for free and still leave the middle for text.
 *
 * <p>A single ring, deliberately. The first version drew a second inner arc for the file currently
 * moving; on the panel the two rings are 6px apart and read as one thick smudge, and the same number
 * is already spelled out in the byte line ("本个 42%"). One ring, one meaning: the whole transfer.
 *
 * <p>The drawn value eases towards the reported one instead of jumping: a download reports progress
 * in chunks, and a ring that teleports looks broken. With animations off it snaps, as before.
 *
 * <p>It is an overlay View: it covers the whole panel but is neither clickable nor focusable, so
 * touches fall through to whatever is underneath.
 */
public class ArcMeter extends View {

    private static final float STROKE = 12f;
    /**
     * Distance from the physical edge, in px. Zero: the stroke's outer edge sits exactly on the panel
     * circle, so the ring is flush with the glass instead of floating inside it. It used to be 10px,
     * which read as a margin between the progress and the edge of the screen.
     */
    private static final float EDGE_INSET = 0f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();

    /** What the downloader reported. */
    private float fraction;
    /** What is on screen; eases towards {@link #fraction}. */
    private float shown;
    private int color;
    private boolean indeterminate;
    private ValueAnimator animator;

    public ArcMeter(Context context) {
        super(context);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        setClickable(false);
        setFocusable(false);
        setWillNotDraw(false);
        this.color = Ui.ACCENT;
    }

    /** Overall progress, 0..1. A negative value shows the indeterminate sweep. */
    public void setOverall(float value) {
        boolean sweep = value < 0;
        float f = value < 0f ? 0f : (value > 1f ? 1f : value);
        if (!sweep && !indeterminate && Math.abs(f - fraction) < 0.002f) {
            return;
        }
        indeterminate = sweep;
        fraction = f;
        if (!Fx.on()) {
            shown = f;
            invalidate();
            return;
        }
        if (animator != null) {
            animator.cancel();
        }
        animator = ValueAnimator.ofFloat(shown, f);
        animator.setDuration(220L);
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                shown = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        animator.start();
    }

    public void setColor(int value) {
        color = value;
        invalidate();
    }

    public void reset() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        fraction = 0;
        shown = 0;
        indeterminate = false;
        color = Ui.ACCENT;
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        super.onDetachedFromWindow();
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
        float radius = Math.min(w, h) / 2f - EDGE_INSET - STROKE / 2f;

        paint.setStrokeWidth(STROKE);
        paint.setColor(Ui.alpha(Ui.TEXT, 0.14f));
        oval.set(cx - radius, cy - radius, cx + radius, cy + radius);
        canvas.drawArc(oval, -90f, 360f, false, paint);

        paint.setColor(color);
        canvas.drawArc(oval, -90f, 360f * (indeterminate ? 0.16f : shown), false, paint);
    }
}
