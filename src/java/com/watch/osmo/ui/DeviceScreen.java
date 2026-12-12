package com.watch.osmo.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.watch.osmo.core.CameraInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * Start screen, rebuilt around the circle.
 *
 * <p>Three concentric things, each in the band the round panel gives it:
 * <ul>
 *   <li>the title curves along the top arc ({@link ArcTextView}) — the chord at the top is too narrow
 *       for a straight 16sp title, and curving it is what a round screen is for;</li>
 *   <li>the middle band holds the status line and up to three cameras in a {@link RoundList}, with
 *       the scan rings ({@link ScanRadar}) drawn behind them;</li>
 *   <li>the two actions sit on the bottom arc ({@link ArcRow}), where the glass is widest, so they
 *       are large and can never be pushed off the panel by a long status message.</li>
 * </ul>
 *
 * <p>The diagnostics page moved to the settings screen; this screen's second button opens settings.
 */
public class DeviceScreen extends FrameLayout implements Themed {

    /** What the user can ask this screen to do; the activity wires it to a {@link Controller}. */
    public interface Listener {
        void onScanToggled(boolean start);

        void onCameraPicked(CameraInfo camera);

        void onOpenSettings(View origin);
    }

    private static final int MAX_CAMERAS = 3;
    /**
     * The list stops above the arc buttons (their top edge is at y=367) instead of running under
     * them: a row painted underneath a floating button is unreadable and looks like a layout bug.
     */
    private static final int SCROLL_HEIGHT_PX = 360;

    private final Listener listener;
    private final List<CameraInfo> shown = new ArrayList<CameraInfo>();

    private TextView subtitle;
    private TextView status;
    private final TextView[] cameraPills = new TextView[MAX_CAMERAS];
    private TextView scanButton;
    private TextView settingsButton;
    private ScanRadar radar;

    private String subtitleText = "DJI 相机 → 手表";
    private String statusText = "点「扫描相机」寻找 Osmo";
    private boolean scanning;
    /**
     * A whole connection attempt is running. The main button stops meaning "scan" and starts meaning
     * "cancel": one tap on the camera now buys up to six automatic attempts, so the user needs a way
     * out that is not "leave the app".
     */
    private boolean busy;

    public DeviceScreen(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        build();
    }

    private void build() {
        setBackgroundColor(Ui.BG);

        radar = new ScanRadar(getContext());
        addView(radar, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        subtitle = Ui.dim(getContext(), subtitleText, 11f);
        subtitle.setMinHeight(Ui.dp(getContext(), 8));

        status = Ui.text(getContext(), statusText, 12f, Ui.TEXT);
        status.setMinHeight(Ui.dp(getContext(), 19));
        // Hard cap: a retry line used to wrap to four or five lines and push the buttons off the
        // panel. Three lines is the most this screen ever needs now that the messages are one short
        // sentence (see util.Plain).
        status.setMaxLines(3);
        status.setEllipsize(android.text.TextUtils.TruncateAt.END);

        RoundList rows = new RoundList(getContext());
        rows.addView(subtitle);
        rows.addView(status);
        for (int i = 0; i < MAX_CAMERAS; i++) {
            final TextView pill = Ui.pill(getContext(), "", Ui.CARD, Ui.TEXT, 13f);
            pill.setVisibility(GONE);
            Ui.setPressable(pill);
            pill.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    int index = indexOfPill(v);
                    if (index >= 0 && index < shown.size() && DeviceScreen.this.listener != null) {
                        DeviceScreen.this.listener.onCameraPicked(shown.get(index));
                    }
                }
            });
            cameraPills[i] = pill;
            rows.addView(pill);
        }

        // 44dp (94px) of top padding clears the arc title. The viewport itself stops above the arc
        // buttons, so nothing can be scrolled underneath them.
        addView(Ui.scroller(getContext(), rows, 44, 16), new LayoutParams(
                LayoutParams.MATCH_PARENT, SCROLL_HEIGHT_PX));

        // The title goes on top of the scroller, not under it: a row dragged up to the top of the
        // panel would otherwise be painted over the glyphs. The scrim under it fades those rows out
        // instead of letting them collide with the title.
        View topScrim = new View(getContext());
        topScrim.setBackground(Ui.scrim(true));
        addView(topScrim, new LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(getContext(), 40)));

        ArcTextView title = new ArcTextView(getContext());
        title.setText("大疆传片");
        title.setRadiusFraction(0.8f);
        addView(title, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        ArcRow arc = new ArcRow(getContext());
        arc.setRadiusFraction(0.7167f);
        // ArcRow's spread is the angle between two neighbours, so a row of two gets half of it on
        // each side of the bottom point. 123px buttons need 46 degrees here to sit side by side:
        // at 24 degrees their centres were only 72px apart and the two pills overlapped.
        arc.setSpread(46f);
        arc.setChildSize(Ui.dp(getContext(), 58), Ui.dp(getContext(), 30));

        scanButton = Ui.arcButton(getContext(), "扫描相机", Ui.ACCENT, Ui.ON_ACCENT, 13f,
                Ui.dp(getContext(), 58), Ui.dp(getContext(), 30));
        Ui.setPressable(scanButton);
        scanButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (DeviceScreen.this.listener == null) {
                    return;
                }
                // While connecting the same button is the cancel button.
                DeviceScreen.this.listener.onScanToggled(!busy && !scanning);
            }
        });

        settingsButton = Ui.arcButton(getContext(), "设置", Ui.CARD, Ui.TEXT, 13f,
                Ui.dp(getContext(), 58), Ui.dp(getContext(), 30));
        Ui.setPressable(settingsButton);
        settingsButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (DeviceScreen.this.listener != null) {
                    DeviceScreen.this.listener.onOpenSettings(v);
                }
            }
        });

        arc.addView(scanButton);
        arc.addView(settingsButton);
        addView(arc, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        applyState();
    }

    /** Puts the stored state back after a rebuild, so a theme change loses nothing. */
    private void applyState() {
        subtitle.setText(subtitleText);
        status.setText(statusText);
        status.setVisibility(statusText.isEmpty() ? View.GONE : View.VISIBLE);
        for (int i = 0; i < MAX_CAMERAS; i++) {
            TextView pill = cameraPills[i];
            if (i < shown.size()) {
                pill.setText(label(shown.get(i)));
                pill.setVisibility(VISIBLE);
            } else {
                pill.setText("");
                pill.setVisibility(GONE);
            }
        }
        radar.setScanning(scanning);
        styleButtons();
    }

    private void styleButtons() {
        if (busy) {
            scanButton.setText("取消连接");
            scanButton.setBackground(Ui.rounded(Ui.WARN, Ui.dp(getContext(), 18)));
            scanButton.setTextColor(Ui.ON_ACCENT);
        } else if (scanning) {
            scanButton.setText("停止扫描");
            scanButton.setBackground(Ui.rounded(Ui.CARD, Ui.dp(getContext(), 18)));
            scanButton.setTextColor(Ui.TEXT);
        } else {
            scanButton.setText("扫描相机");
            scanButton.setBackground(Ui.rounded(Ui.ACCENT, Ui.dp(getContext(), 18)));
            scanButton.setTextColor(Ui.ON_ACCENT);
        }
        settingsButton.setBackground(Ui.rounded(Ui.CARD, Ui.dp(getContext(), 18)));
        settingsButton.setTextColor(Ui.TEXT);
    }

    private int indexOfPill(View pill) {
        for (int i = 0; i < cameraPills.length; i++) {
            if (cameraPills[i] == pill) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public void applyTheme() {
        removeAllViews();
        build();
    }

    // ---- public API used by the activity -----------------------------------------------------------

    /**
     * The "who -> 手表" line. Not a constant: the app talks to every Osmo body, so the name comes from
     * the camera that was actually found or connected, with a generic fallback.
     */
    public void setSubtitle(String text) {
        subtitleText = text == null || text.isEmpty() ? "DJI 相机 → 手表" : text;
        if (subtitle != null) {
            subtitle.setText(subtitleText);
        }
    }

    /** One line of stage text, or hand-written two-line text with {@code \n}. Wraps rather than clips. */
    public void setStatus(String text) {
        statusText = text == null ? "" : text;
        if (status == null) {
            return;
        }
        status.setText(statusText);
        status.setVisibility(statusText.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /** Rebuilds the tappable camera list. Only the first {@value #MAX_CAMERAS} entries are shown. */
    public void setCameras(List<CameraInfo> cameras) {
        shown.clear();
        if (cameras != null) {
            shown.addAll(cameras);
        }
        for (int i = 0; i < MAX_CAMERAS; i++) {
            TextView pill = cameraPills[i];
            if (pill == null) {
                continue;
            }
            if (i < shown.size()) {
                pill.setText(label(shown.get(i)));
                pill.setVisibility(VISIBLE);
                Fx.fadeIn(pill, 180L);
            } else {
                pill.setText("");
                pill.setVisibility(GONE);
            }
        }
        requestLayout();
    }

    /** While a connection runs, the primary button becomes 「取消连接」 instead of a scan toggle. */
    public void setBusy(boolean value) {
        if (busy == value) {
            return;
        }
        busy = value;
        if (scanButton != null) {
            styleButtons();
        }
    }

    /** Flips the main button between 扫描相机 and 停止扫描. */
    public void setScanning(boolean value) {
        this.scanning = value;
        if (radar != null) {
            radar.setScanning(value);
        }
        // While a connection attempt runs the button means 「取消连接」 and this call must only record
        // the state: the state machine calls setScanning(false) on every PAIRING transition, which used
        // to repaint the label back to 「扫描相机」 right after setBusy(true) had set it.
        if (!busy && scanButton != null) {
            styleButtons();
        }
    }

    /**
     * Kept for the activity's log plumbing: the start screen deliberately shows no log lines — the
     * detail lives in the settings screen's log page.
     */
    public void onLog(String line) {
        // no on-screen log
    }

    // ---- helpers -----------------------------------------------------------------------------------

    private static String label(CameraInfo camera) {
        if (camera == null) {
            return "未知相机";
        }
        String model = camera.modelName;
        if (model == null || model.isEmpty()) {
            model = camera.name;
        }
        if (model == null || model.isEmpty()) {
            model = "未知相机";
        }
        return model + " · " + signalLabel(camera.signalLevel());
    }

    private static String signalLabel(int level) {
        if (level >= 3) {
            return "信号强";
        }
        if (level == 2) {
            return "信号中";
        }
        return "信号弱";
    }
}
