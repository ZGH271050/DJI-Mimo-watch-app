package com.watch.osmo.ui;

import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;

/**
 * The app's motion vocabulary: the small movements that are not page transitions.
 *
 * <p>Two ideas, both chosen because the panel is round:
 * <ul>
 *   <li><b>press</b> — a control dips 6% while the finger is down, instead of only dimming;</li>
 *   <li><b>pop</b> — a tick or a swatch overshoots into place, so small state changes read as
 *       changes rather than as a repaint.</li>
 * </ul>
 *
 * <p>The page transition — a circle growing out of the control that was tapped — is not here: it has
 * to wrap the incoming screen rather than animate it in place, so it lives in {@link RevealFrame}.
 *
 * <p>Everything is a no-op when animations are switched off in the settings, and every method is
 * safe on a detached or zero-sized view.
 */
public final class Fx {

    private static final long PRESS_IN_MS = 90L;
    private static final long PRESS_OUT_MS = 170L;
    private static final long POP_MS = 230L;

    private Fx() {
    }

    public static boolean on() {
        return Prefs.animations();
    }

    /** Press feedback. Falls back to the old alpha-only dim when animations are off. */
    public static void press(View view, boolean down) {
        if (view == null) {
            return;
        }
        if (!on()) {
            view.setAlpha(down ? 0.6f : 1f);
            return;
        }
        view.animate().cancel();
        view.animate()
                .scaleX(down ? 0.94f : 1f)
                .scaleY(down ? 0.94f : 1f)
                .alpha(down ? 0.86f : 1f)
                .setDuration(down ? PRESS_IN_MS : PRESS_OUT_MS)
                .start();
    }

    /** Scale a small control into place with a little overshoot. */
    public static void pop(View view) {
        if (view == null || !on()) {
            return;
        }
        view.setScaleX(0.6f);
        view.setScaleY(0.6f);
        view.animate().cancel();
        view.animate().scaleX(1f).scaleY(1f).setDuration(POP_MS)
                .setInterpolator(new OvershootInterpolator(1.8f)).start();
    }

    /** Fade a view in from transparent. */
    public static void fadeIn(View view, long durationMs) {
        if (view == null) {
            return;
        }
        if (!on()) {
            view.setAlpha(1f);
            return;
        }
        view.setAlpha(0f);
        view.animate().cancel();
        view.animate().alpha(1f).setDuration(durationMs)
                .setInterpolator(new DecelerateInterpolator()).start();
    }

    /** Centre of {@code view} in {@code parent}'s coordinates, for a reveal that grows from a control. */
    public static float centerX(View view, View parent) {
        if (view == null || parent == null) {
            return -1f;
        }
        int[] a = new int[2];
        int[] b = new int[2];
        view.getLocationInWindow(a);
        parent.getLocationInWindow(b);
        return a[0] - b[0] + view.getWidth() / 2f;
    }

    public static float centerY(View view, View parent) {
        if (view == null || parent == null) {
            return -1f;
        }
        int[] a = new int[2];
        int[] b = new int[2];
        view.getLocationInWindow(a);
        parent.getLocationInWindow(b);
        return a[1] - b[1] + view.getHeight() / 2f;
    }
}
