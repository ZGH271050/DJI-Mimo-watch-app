package com.watch.osmo.ui;

import android.content.Context;
import android.os.VibrationEffect;
import android.os.Vibrator;

/**
 * Haptic feedback for taps.
 *
 * <p>Deliberately tiny: a watch buzzes on the wrist, and a 30ms pulse per tap is already a lot. All
 * calls are no-ops when the user turned vibration off in the settings.
 */
public final class Haptics {

    private static Vibrator vibrator;

    private Haptics() {
    }

    public static void init(Context context) {
        if (vibrator == null && context != null) {
            try {
                vibrator = (Vibrator) context.getApplicationContext()
                        .getSystemService(Context.VIBRATOR_SERVICE);
            } catch (Throwable ignored) {
                vibrator = null;
            }
        }
    }

    /** A tap: the default for every button. */
    public static void tick() {
        buzz(12L);
    }

    /** A state change that matters: theme switched, transfer finished. */
    public static void confirm() {
        buzz(26L);
    }

    private static void buzz(long ms) {
        if (!Prefs.vibrate() || vibrator == null) {
            return;
        }
        try {
            if (!vibrator.hasVibrator()) {
                return;
            }
            vibrator.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
        } catch (Throwable ignored) {
            // A missing vibrator must never break a tap.
        }
    }
}
