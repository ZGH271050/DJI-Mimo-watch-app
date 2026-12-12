package com.watch.osmo.ui;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * User settings, backed by one small SharedPreferences file.
 *
 * <p>Every read is safe before {@link #init(Context)} (it returns the default), so a screen that
 * asks for a preference during construction can never crash the first frame.
 */
public final class Prefs {

    private static final String FILE = "osmo-settings";
    private static final String K_THEME = "theme";
    private static final String K_ANIM = "animations";
    private static final String K_VIBRATE = "vibrate";
    private static final String K_COLUMNS = "columns";
    private static final String K_THUMB = "thumb";
    private static final String K_KEEP_ON = "keep_on";

    /** Thumbnail quality presets, in settings order. */
    public static final int THUMB_LOW = 0;
    public static final int THUMB_STANDARD = 1;
    public static final int THUMB_SHARP = 2;

    private static SharedPreferences sp;

    private Prefs() {
    }

    public static void init(Context context) {
        if (sp == null && context != null) {
            sp = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
        }
    }

    public static String theme() {
        return sp == null ? Theme.DEFAULT_ID : sp.getString(K_THEME, Theme.DEFAULT_ID);
    }

    public static void theme(String id) {
        if (sp != null) {
            sp.edit().putString(K_THEME, id).apply();
        }
    }

    public static boolean animations() {
        return sp == null || sp.getBoolean(K_ANIM, true);
    }

    public static void animations(boolean value) {
        if (sp != null) {
            sp.edit().putBoolean(K_ANIM, value).apply();
        }
    }

    public static boolean vibrate() {
        return sp == null || sp.getBoolean(K_VIBRATE, true);
    }

    public static void vibrate(boolean value) {
        if (sp != null) {
            sp.edit().putBoolean(K_VIBRATE, value).apply();
        }
    }

    /** 4 or 5. Anything else is treated as 5. */
    public static int columns() {
        int v = sp == null ? 5 : sp.getInt(K_COLUMNS, 5);
        return v == 4 ? 4 : 5;
    }

    public static void columns(int value) {
        if (sp != null) {
            sp.edit().putInt(K_COLUMNS, value == 4 ? 4 : 5).apply();
        }
    }

    public static int thumb() {
        int v = sp == null ? THUMB_STANDARD : sp.getInt(K_THUMB, THUMB_STANDARD);
        return v < THUMB_LOW || v > THUMB_SHARP ? THUMB_STANDARD : v;
    }

    public static void thumb(int value) {
        if (sp != null) {
            sp.edit().putInt(K_THUMB, value).apply();
        }
    }

    /** Decode target in px for the current quality preset. 110px was the only value before. */
    public static int thumbPx() {
        switch (thumb()) {
            case THUMB_LOW:
                return 80;
            case THUMB_SHARP:
                return 160;
            default:
                return 110;
        }
    }

    public static boolean keepScreenOn() {
        return sp == null || sp.getBoolean(K_KEEP_ON, true);
    }

    public static void keepScreenOn(boolean value) {
        if (sp != null) {
            sp.edit().putBoolean(K_KEEP_ON, value).apply();
        }
    }
}
