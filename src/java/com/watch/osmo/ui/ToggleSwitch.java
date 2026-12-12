package com.watch.osmo.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * A pill switch whose knob slides.
 *
 * <p>Drawn rather than assembled from two views so the knob can actually move: on a watch a state
 * change that only repaints colour is easy to miss, and a 100ms slide is the cheapest possible
 * "something happened".
 */
public class ToggleSwitch extends View {

    public interface Listener {
        void onCheckedChanged(boolean checked);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF track = new RectF();

    private boolean checked;
    private float position;
    private Listener listener;

    public ToggleSwitch(Context context) {
        super(context);
        setClickable(true);
        setFocusable(true);
        setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                setChecked(!checked, true);
                Haptics.tick();
                if (listener != null) {
                    listener.onCheckedChanged(checked);
                }
            }
        });
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public boolean isChecked() {
        return checked;
    }

    public void setChecked(boolean value, boolean animate) {
        checked = value;
        float target = value ? 1f : 0f;
        if (animate && Fx.on()) {
            android.animation.ValueAnimator anim = android.animation.ValueAnimator.ofFloat(position, target);
            anim.setDuration(140L);
            anim.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(android.animation.ValueAnimator animation) {
                    position = (Float) animation.getAnimatedValue();
                    invalidate();
                }
            });
            anim.start();
        } else {
            position = target;
            invalidate();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = Ui.dp(getContext(), 30);
        int h = Ui.dp(getContext(), 17);
        setMeasuredDimension(resolveSize(w, widthMeasureSpec), resolveSize(h, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        float inset = h * 0.08f;
        track.set(inset, inset, w - inset, h - inset);
        float radius = (h - inset * 2f) / 2f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(checked ? Ui.ACCENT : Ui.TRACK);
        canvas.drawRoundRect(track, radius, radius, paint);

        float knobRadius = radius - h * 0.1f;
        float travel = (w - inset * 2f) - knobRadius * 2f;
        float knobX = inset + knobRadius + travel * position;
        paint.setColor(checked ? Ui.ON_ACCENT : Ui.TEXT_DIM);
        canvas.drawCircle(knobX, h / 2f, knobRadius, paint);
    }
}
