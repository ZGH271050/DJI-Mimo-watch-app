package com.watch.osmo.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * The diagnostics page, now reached from the settings screen.
 *
 * <p>Two bands, because a log viewer needs its scroll area pinned and a {@link RoundColumn} stacks
 * from the middle: text in the top band (308px wide, starting at y=64 — a 308px box needs y>=56 for
 * its corners to be inside the glass), and the three actions on the bottom arc.
 *
 * <p>"清理" is a two-tap action: the first tap arms it and says what will go, the second wipes.
 */
public class LogScreen extends FrameLayout implements Themed {

    public interface Listener {
        void onExport();

        /** Second tap on 清理: wipe the log files and the unfinished-download cache. */
        void onCleanup();

        void onBack();
    }

    private static final int LOG_TOP_HEIGHT = 348;
    private static final int LOG_TOP_INSET = 64;

    private final Listener listener;

    private TextView body;
    private TextView cleanupButton;
    private boolean cleanupArmed;

    public LogScreen(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        build();
    }

    private void build() {
        setBackgroundColor(Ui.BG);

        ArcTextView title = new ArcTextView(getContext());
        title.setText("日志");
        title.setRadiusFraction(0.84f);
        title.setTextSizePx(Ui.sp(getContext(), 13f));
        addView(title, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        body = Ui.text(getContext(), "", 9f, Ui.TEXT_DIM);
        body.setTypeface(Typeface.MONOSPACE);
        body.setGravity(Gravity.LEFT | Gravity.TOP);
        body.setSingleLine(false);

        ScrollView scroll = new ScrollView(getContext());
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setBackground(Ui.rounded(Ui.CARD, Ui.dp(getContext(), 14)));
        int pad = Ui.dp(getContext(), 8);
        body.setPadding(pad, pad, pad, pad);
        scroll.addView(body, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout top = new FrameLayout(getContext());
        top.addView(scroll, new FrameLayout.LayoutParams(Ui.ROUND_COLUMN_LIMIT,
                ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER_HORIZONTAL));
        FrameLayout.LayoutParams topParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, LOG_TOP_HEIGHT - LOG_TOP_INSET, Gravity.TOP);
        topParams.topMargin = LOG_TOP_INSET;
        addView(top, topParams);

        ArcRow arc = new ArcRow(getContext());
        arc.setChildSize(Ui.dp(getContext(), 37), Ui.dp(getContext(), 28));

        TextView export = Ui.arcButton(getContext(), "导出", Ui.CARD, Ui.TEXT, 11f,
                Ui.dp(getContext(), 37), Ui.dp(getContext(), 28));
        Ui.setPressable(export);
        export.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onExport();
                }
            }
        });

        cleanupButton = Ui.arcButton(getContext(), "清理", Ui.CARD, Ui.TEXT, 11f,
                Ui.dp(getContext(), 37), Ui.dp(getContext(), 28));
        Ui.setPressable(cleanupButton);
        cleanupButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                onCleanupTapped();
            }
        });

        TextView back = Ui.arcButton(getContext(), "返回", Ui.CARD, Ui.TEXT, 11f,
                Ui.dp(getContext(), 37), Ui.dp(getContext(), 28));
        Ui.setPressable(back);
        back.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                resetCleanup();
                if (listener != null) {
                    listener.onBack();
                }
            }
        });

        arc.addView(export);
        arc.addView(cleanupButton);
        arc.addView(back);
        addView(arc, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    private void onCleanupTapped() {
        if (!cleanupArmed) {
            cleanupArmed = true;
            cleanupButton.setText("确认");
            cleanupButton.setBackground(Ui.rounded(Ui.WARN, Ui.dp(getContext(), 18)));
            cleanupButton.setTextColor(Ui.ON_ACCENT);
            Fx.pop(cleanupButton);
            if (armListener != null) {
                armListener.onCleanupArmed();
            }
            return;
        }
        resetCleanup();
        if (listener != null) {
            listener.onCleanup();
        }
    }

    /** First tap only: the page shows what a second tap would delete. */
    public interface ArmListener {
        void onCleanupArmed();
    }

    private ArmListener armListener;

    public void setArmListener(ArmListener armListener) {
        this.armListener = armListener;
    }

    /** Re-arms nothing and restores the button after a theme rebuild. */
    public void resetCleanup() {
        cleanupArmed = false;
        if (cleanupButton == null) {
            return;
        }
        cleanupButton.setText("清理");
        cleanupButton.setBackground(Ui.rounded(Ui.CARD, Ui.dp(getContext(), 18)));
        cleanupButton.setTextColor(Ui.TEXT);
    }

    public void setText(String text) {
        if (body != null) {
            body.setText(text == null ? "" : text);
        }
    }

    public void append(String text) {
        if (body != null && text != null) {
            body.append(text);
        }
    }

    @Override
    public void applyTheme() {
        String keep = body == null ? "" : body.getText().toString();
        removeAllViews();
        build();
        body.setText(keep);
    }
}
