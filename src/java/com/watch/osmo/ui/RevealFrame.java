package com.watch.osmo.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import android.widget.FrameLayout;

/**
 * One transition's worth of container: it draws its child through a circle that grows out of the
 * control the user tapped.
 *
 * <p>This replaces {@code ViewAnimationUtils.createCircularReveal}. That one animates a clip on the
 * view's RenderNode, and on this watch it only ever played the first time a view was drawn — every
 * later reveal on the same view finished in 3-5 ms, i.e. an instant swap. The log made it plain:
 * 340 ms the first time, 5 ms the second. A canvas mask carries no such state, it is just a circle
 * drawn over a layer, so it plays the same on the first switch and on the hundredth.
 *
 * <p>The wrapper draws nothing of its own, so whatever sits underneath it in the parent — the screen
 * being replaced — stays visible outside the circle.
 */
final class RevealFrame extends FrameLayout {

    private final Path path = new Path();
    private float centerX;
    private float centerY;
    /** Negative means "no clip": the child draws in full. */
    private float radius = -1f;

    RevealFrame(Context context) {
        super(context);
        setClipChildren(false);
        setClipToPadding(false);
    }

    /** Clips the child to a circle. The caller animates {@code radius} outwards from 0. */
    void setCircle(float cx, float cy, float radius) {
        this.centerX = cx;
        this.centerY = cy;
        this.radius = radius < 0f ? 0f : radius;
        invalidate();
    }

    /** Drops the clip, so the child draws in full. */
    void clearCircle() {
        radius = -1f;
        invalidate();
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        if (radius < 0f) {
            super.dispatchDraw(canvas);
            return;
        }
        // A plain circular clip. Two fancier routes were tried and both failed on this watch: the
        // RenderNode reveal clip of ViewAnimationUtils only plays once per view, and masking a layer
        // with a DST_IN circle ran every frame (the radius reached dispatchDraw) yet never showed up
        // in the composited pixels. A clip path is recorded into the display list like any other op.
        path.reset();
        path.addCircle(centerX, centerY, radius, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(path);
        super.dispatchDraw(canvas);
        canvas.restore();
    }
}
