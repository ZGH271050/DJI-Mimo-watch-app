package com.watch.osmo.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/**
 * A title written along the top arc of the panel.
 *
 * <p>A straight title at the top of a round screen is the first thing that looks wrong: the chord
 * there is narrow, so the text has to shrink or lose its ends. Curving it along the glass lets it
 * stay large and stay inside the panel, and it is the one place where text itself can say "this
 * screen is round".
 *
 * <p>Full-screen, non-clickable overlay. Glyphs stay upright relative to the arc (each one follows
 * the path), which is what {@link Canvas#drawTextOnPath} does; the baseline sits on the arc.
 */
public class ArcTextView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF oval = new RectF();

    private String text = "";
    private float sizePx;
    private float radiusFraction = 0.8f;
    /** Degrees either side of the top of the circle that the path covers. */
    private float halfSweep = 70f;

    public ArcTextView(Context context) {
        super(context);
        setClickable(false);
        setFocusable(false);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextAlign(Paint.Align.LEFT);
        sizePx = Ui.sp(context, 15f);
    }

    public void setText(String value) {
        this.text = value == null ? "" : value;
        invalidate();
    }

    public void setTextSizePx(float px) {
        this.sizePx = px;
        invalidate();
    }

    /** Baseline radius as a fraction of half the smaller side. */
    public void setRadiusFraction(float fraction) {
        this.radiusFraction = fraction;
        invalidate();
    }

    public void setHalfSweep(float degrees) {
        this.halfSweep = degrees;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0 || text.isEmpty()) {
            return;
        }
        float cx = w / 2f;
        float cy = h / 2f;
        float radius = Math.min(w, h) / 2f * radiusFraction;

        paint.setTextSize(sizePx);
        paint.setColor(Ui.TEXT);

        oval.set(cx - radius, cy - radius, cx + radius, cy + radius);
        path.reset();
        // 270 degrees is the top of the circle; going clockwise from 270-sweep leaves the path running
        // left to right across the top, which is the direction glyphs must advance in.
        path.addArc(oval, 270f - halfSweep, halfSweep * 2f);

        float textWidth = paint.measureText(text);
        float pathLength = (float) (radius * Math.toRadians(halfSweep * 2f));
        float offset = (pathLength - textWidth) / 2f;
        canvas.drawTextOnPath(text, path, offset, 0f, paint);
    }
}
