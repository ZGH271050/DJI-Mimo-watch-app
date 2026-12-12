package com.watch.osmo.ui;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/**
 * A row of controls placed <b>on the circle</b>, not in a straight line.
 *
 * <p>This is the layout a round display gives you for free and a rectangular one never can: the
 * bottom of the panel is an arc, so a straight row of buttons either floats in the middle of the
 * screen — wasting the widest band — or gets its outer corners shaved by the glass. Placing each
 * button's centre at an angle on a circle concentric with the panel lets the row hug the edge, keeps
 * every corner inside, and still leaves the middle of the screen for content.
 *
 * <p>Children are laid out upright (never rotated): tilted Chinese labels are unreadable at 11sp.
 *
 * <p>The view is meant to be added as a full-screen, non-clickable overlay: it draws nothing, and
 * because neither it nor its own {@code onTouchEvent} claims touches, a drag that starts between two
 * buttons falls through to the screen underneath.
 *
 * <p>Geometry used by the app (panel 480px, r=240), every corner verified inside the glass:
 * <pre>
 *   device   2 x 124x64  r=172  spread 24 deg   outer corner 230.5px
 *   browse   3 x  78x66  r=176  spread 33 deg   outer corner 225.0px
 *   single   1 x 150x64  r=176  centre          outer corner 221.0px
 * </pre>
 */
public class ArcRow extends ViewGroup {

    private float radiusFraction = 0.73f;
    private float centerAngle = 90f;
    private float spread = 33f;
    private int childWidth;
    private int childHeight;

    public ArcRow(Context context) {
        super(context);
        setClickable(false);
        setFocusable(false);
        setClipChildren(false);
        int w = Ui.dp(context, 58);
        int h = Ui.dp(context, 30);
        this.childWidth = w;
        this.childHeight = h;
    }

    /** Radius as a fraction of half the smaller side. 0.73 of 240px is 175px. */
    public void setRadiusFraction(float fraction) {
        this.radiusFraction = fraction;
        requestLayout();
    }

    /** Degrees, 90 = bottom of the circle, -90 = top. */
    public void setCenterAngle(float degrees) {
        this.centerAngle = degrees;
        requestLayout();
    }

    /** Degrees between two neighbouring children. */
    public void setSpread(float degrees) {
        this.spread = degrees;
        requestLayout();
    }

    /** Fixed size for every child, in px. */
    public void setChildSize(int widthPx, int heightPx) {
        this.childWidth = widthPx;
        this.childHeight = heightPx;
        requestLayout();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = MeasureSpec.getSize(heightMeasureSpec);
        int exactW = MeasureSpec.makeMeasureSpec(Math.max(0, childWidth), MeasureSpec.EXACTLY);
        int exactH = MeasureSpec.makeMeasureSpec(Math.max(0, childHeight), MeasureSpec.EXACTLY);
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() != GONE) {
                child.measure(exactW, exactH);
            }
        }
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int width = r - l;
        int height = b - t;
        float cx = width / 2f;
        float cy = height / 2f;
        float radius = Math.min(width, height) / 2f * radiusFraction;

        int visible = 0;
        for (int i = 0; i < getChildCount(); i++) {
            if (getChildAt(i).getVisibility() != GONE) {
                visible++;
            }
        }
        int index = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) {
                continue;
            }
            // Screen y points down, so a larger angle sits further LEFT on the bottom arc. Negating
            // the offset keeps child 0 on the left, i.e. the row reads left to right.
            double angle = Math.toRadians(centerAngle - (index - (visible - 1) / 2f) * spread);
            index++;
            int w = child.getMeasuredWidth();
            int h = child.getMeasuredHeight();
            int left = (int) (cx + radius * Math.cos(angle) - w / 2f);
            int top = (int) (cy + radius * Math.sin(angle) - h / 2f);
            child.layout(left, top, left + w, top + h);
        }
    }
}
