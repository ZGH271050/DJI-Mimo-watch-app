package com.watch.osmo.ui;

import android.graphics.Color;

import java.util.ArrayList;
import java.util.List;

/**
 * One colour theme.
 *
 * <p>Colours used to be {@code public static final int} fields on {@link Ui}, which made them
 * compile-time constants and therefore impossible to switch at runtime. A theme is now a value
 * object and {@link Ui#applyTheme(Theme)} copies the palette into those fields, so every existing
 * {@code Ui.BG} / {@code Ui.ACCENT} call site keeps working and still picks up the new colours after
 * a theme change.
 *
 * <p>Seven palettes. The five dark ones are built the same way — a deep, slightly tinted background,
 * a card one step up from it, and a saturated accent that is the only bright thing on screen — so
 * they read as one family. {@code graphite} is the neutral one: no hue at all, silver accent.
 * {@code daylight} is the light theme. All of them are checked for contrast at 9-16sp on a 480px
 * panel: the accent carries the one primary action per screen, {@code onAccent} is the text drawn on
 * top of it, and {@code track} is the quiet fill of an unselected switch or segment.
 */
public final class Theme {

    public final String id;
    public final String name;
    public final int bg;
    public final int card;
    public final int cardPressed;
    public final int accent;
    public final int accentDim;
    public final int text;
    public final int textDim;
    public final int ok;
    public final int warn;
    public final int err;
    public final int onAccent;
    /** Translucent black (or white, on the light theme) for badges drawn on top of a thumbnail. */
    public final int scrim;
    /** Fill of a selected grid cell's frame. */
    public final int selFrame;
    /** Unselected switch / segment fill. */
    public final int track;

    private Theme(String id, String name, String bg, String card, String cardPressed, String accent,
                  String accentDim, String text, String textDim, String ok, String warn, String err,
                  String onAccent, String scrim, String selFrame, String track) {
        this.id = id;
        this.name = name;
        this.bg = Color.parseColor(bg);
        this.card = Color.parseColor(card);
        this.cardPressed = Color.parseColor(cardPressed);
        this.accent = Color.parseColor(accent);
        this.accentDim = Color.parseColor(accentDim);
        this.text = Color.parseColor(text);
        this.textDim = Color.parseColor(textDim);
        this.ok = Color.parseColor(ok);
        this.warn = Color.parseColor(warn);
        this.err = Color.parseColor(err);
        this.onAccent = Color.parseColor(onAccent);
        this.scrim = Color.parseColor(scrim);
        this.selFrame = Color.parseColor(selFrame);
        this.track = Color.parseColor(track);
    }

    /** Every theme, in the order the settings page shows them. */
    public static final List<Theme> ALL = new ArrayList<Theme>();

    static {
        ALL.add(new Theme("midnight", "深空蓝",
                "#0A0F1E", "#152036", "#1E2D4B", "#4DA8FF", "#1D3A66",
                "#EAF2FF", "#8FA6C8", "#3DDC84", "#FFC145", "#FF6B6B",
                "#041022", "#B3000000", "#4DA8FF", "#22304D"));
        ALL.add(new Theme("graphite", "灰黑",
                "#101113", "#1B1D20", "#26292D", "#C9CED6", "#3A3F45",
                "#F3F5F7", "#9AA1AA", "#5BD68A", "#F0B429", "#F26D6D",
                "#101113", "#B3000000", "#C9CED6", "#2B2F34"));
        ALL.add(new Theme("amber", "琥珀",
                "#140F07", "#241A0C", "#332512", "#FFB627", "#5A3B0A",
                "#FFF3E0", "#C2A67A", "#4ADE80", "#FFD166", "#FF7A6B",
                "#231503", "#B3000000", "#FFB627", "#3A2B14"));
        ALL.add(new Theme("emerald", "翡翠",
                "#07130E", "#0F2419", "#163526", "#34E5A0", "#0F5B3A",
                "#E9FBF2", "#86B8A0", "#34E5A0", "#FFC145", "#FF7A7A",
                "#03210F", "#B3000000", "#34E5A0", "#17382A"));
        ALL.add(new Theme("rose", "玫瑰",
                "#150B10", "#25141C", "#351D29", "#FF6B9E", "#5C1B33",
                "#FFEDF3", "#C79AAA", "#4ADE80", "#FFC145", "#FF8A8A",
                "#2B0714", "#B3000000", "#FF6B9E", "#3B202B"));
        ALL.add(new Theme("violet", "紫夜",
                "#100B1C", "#1C1530", "#281F45", "#B692FF", "#3E2A8C",
                "#F1ECFF", "#A79FD0", "#4ADE80", "#FFC145", "#FF7A7A",
                "#150A33", "#B3000000", "#B692FF", "#2B2247"));
        ALL.add(new Theme("daylight", "极昼",
                "#F2F5FA", "#FFFFFF", "#E4EAF3", "#2F6BFF", "#C7D7FF",
                "#0E1524", "#5A6B82", "#12B76A", "#F79009", "#F04438",
                "#FFFFFF", "#B3FFFFFF", "#2F6BFF", "#DCE4EF"));
    }

    public static final String DEFAULT_ID = "midnight";

    /** Never null: an unknown or removed id falls back to the default theme. */
    public static Theme byId(String id) {
        for (Theme t : ALL) {
            if (t.id.equals(id)) {
                return t;
            }
        }
        return ALL.get(0);
    }
}
