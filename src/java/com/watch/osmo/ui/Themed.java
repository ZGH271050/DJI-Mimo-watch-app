package com.watch.osmo.ui;

/**
 * A screen that can re-skin itself when the theme changes.
 *
 * <p>Rebuilding the view tree is the whole strategy: every screen is built in code from
 * {@link Ui}'s current palette, so "apply the new theme" is "build it again and put the state
 * back". That keeps the screens free of per-view colour bookkeeping, which is where a theme system
 * usually rots.
 */
public interface Themed {

    /** Rebuild this screen's views with the palette currently loaded in {@link Ui}. */
    void applyTheme();
}
