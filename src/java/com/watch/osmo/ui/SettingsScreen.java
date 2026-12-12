package com.watch.osmo.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Settings: theme, motion, haptics, gallery density, thumbnail quality, screen wake — and the
 * diagnostics page, which used to be a button on the start screen.
 *
 * <p>Built as a round list rather than a card stack: every row is a pill whose width comes from the
 * circle (see {@link RoundList}), the switches are drawn so their knob can slide, and the only
 * button sits on the bottom arc ({@link ArcRow}) instead of at the end of the list, where it would
 * be pushed off the glass by a long list.
 *
 * <p>The screen writes straight to {@link Prefs} and then tells the activity that something
 * changed; the activity is the one place that knows what a change means (re-theme, rebuild the
 * grid, drop the thumbnail cache).
 */
public class SettingsScreen extends FrameLayout implements Themed {

    public interface Listener {
        /** Some preference changed. The activity re-reads {@link Prefs} and applies it. */
        void onChanged();

        void onOpenLog(View origin);

        void onBack();
    }

    private static final int SCROLL_HEIGHT_PX = 378;

    private final Listener listener;
    private ArcTextView title;
    private SwatchRow swatches;
    private ToggleSwitch animSwitch;
    private ToggleSwitch vibrateSwitch;
    private ToggleSwitch keepOnSwitch;
    private SegmentRow columnsRow;
    private SegmentRow thumbRow;
    private TextView themeName;

    public SettingsScreen(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        build();
    }

    private void build() {
        setBackgroundColor(Ui.BG);

        RoundList rows = new RoundList(getContext());

        // ---- theme -------------------------------------------------------------------------------
        rows.addView(sectionLabel("主题"));
        themeName = Ui.text(getContext(), Ui.theme().name, 11f, Ui.TEXT_DIM);
        rows.addView(themeName);
        swatches = new SwatchRow(getContext(), new SwatchRow.Listener() {
            @Override
            public void onPicked(Theme picked) {
                if (picked.id.equals(Prefs.theme())) {
                    return;
                }
                Prefs.theme(picked.id);
                themeName.setText(picked.name);
                swatches.setSelected(picked.id);
                Haptics.confirm();
                if (listener != null) {
                    listener.onChanged();
                }
            }
        });
        rows.addView(swatches);

        // ---- switches ----------------------------------------------------------------------------
        rows.addView(sectionLabel("体验"));
        animSwitch = switchRow(rows, "过渡动画", Prefs.animations(), new ToggleSwitch.Listener() {
            @Override
            public void onCheckedChanged(boolean checked) {
                Prefs.animations(checked);
                notifyChanged();
            }
        });
        vibrateSwitch = switchRow(rows, "震动反馈", Prefs.vibrate(), new ToggleSwitch.Listener() {
            @Override
            public void onCheckedChanged(boolean checked) {
                Prefs.vibrate(checked);
                notifyChanged();
            }
        });
        keepOnSwitch = switchRow(rows, "屏幕常亮", Prefs.keepScreenOn(), new ToggleSwitch.Listener() {
            @Override
            public void onCheckedChanged(boolean checked) {
                Prefs.keepScreenOn(checked);
                notifyChanged();
            }
        });

        // ---- gallery -----------------------------------------------------------------------------
        rows.addView(sectionLabel("相册"));
        columnsRow = new SegmentRow(getContext(), "每行格数", new String[]{"4 列", "5 列"},
                Prefs.columns() == 4 ? 0 : 1, new SegmentRow.Listener() {
            @Override
            public void onPicked(int index) {
                Prefs.columns(index == 0 ? 4 : 5);
                notifyChanged();
            }
        });
        rows.addView(columnsRow);

        thumbRow = new SegmentRow(getContext(), "缩略图", new String[]{"省流", "标准", "清晰"},
                Prefs.thumb(), new SegmentRow.Listener() {
            @Override
            public void onPicked(int index) {
                Prefs.thumb(index);
                notifyChanged();
            }
        });
        rows.addView(thumbRow);

        // ---- diagnostics -------------------------------------------------------------------------
        rows.addView(sectionLabel("诊断"));
        TextView logEntry = Ui.pill(getContext(), "自检 · 日志", Ui.CARD, Ui.TEXT, 12.5f,
                Ui.dp(getContext(), 40), 10f, 18f);
        Ui.setPressable(logEntry);
        logEntry.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onOpenLog(v);
                }
            }
        });
        rows.addView(logEntry);

        // Top padding clears the arc title (its glyphs sit around y=20..50). The viewport stops above
        // the arc button (its top edge is at y=383), so a row can never be scrolled under it.
        addView(Ui.scroller(getContext(), rows, 44, 16), new LayoutParams(
                LayoutParams.MATCH_PARENT, SCROLL_HEIGHT_PX));

        // On top of the scroller, so a row dragged to the top cannot paint over the title; the scrim
        // under it fades those rows out instead of letting them collide with the glyphs.
        View topScrim = new View(getContext());
        topScrim.setBackground(Ui.scrim(true));
        addView(topScrim, new LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(getContext(), 40)));

        title = new ArcTextView(getContext());
        title.setText("设置");
        title.setRadiusFraction(0.8f);
        addView(title, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        ArcRow arc = new ArcRow(getContext());
        arc.setChildSize(Ui.dp(getContext(), 70), Ui.dp(getContext(), 30));
        final TextView back = Ui.arcButton(getContext(), "返回", Ui.CARD, Ui.TEXT, 12.5f,
                Ui.dp(getContext(), 70), Ui.dp(getContext(), 30));
        Ui.setPressable(back);
        back.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onBack();
                }
            }
        });
        arc.addView(back);
        addView(arc, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    private void notifyChanged() {
        if (listener != null) {
            listener.onChanged();
        }
    }

    private TextView sectionLabel(String text) {
        TextView label = Ui.text(getContext(), text, 9.5f, Ui.TEXT_DIM);
        label.setGravity(Gravity.CENTER);
        label.setPadding(0, Ui.dp(getContext(), 6), 0, 0);
        return label;
    }

    private ToggleSwitch switchRow(ViewGroup parent, String label, boolean checked,
                                   ToggleSwitch.Listener onChange) {
        LinearLayout row = Ui.row(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(getContext(), 14), Ui.dp(getContext(), 4), Ui.dp(getContext(), 10),
                Ui.dp(getContext(), 4));
        row.setBackground(Ui.rounded(Ui.CARD, Ui.dp(getContext(), 16)));

        TextView text = Ui.text(getContext(), label, 12.5f, Ui.TEXT);
        text.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        row.addView(text, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        ToggleSwitch toggle = new ToggleSwitch(getContext());
        toggle.setChecked(checked, false);
        toggle.setListener(onChange);
        row.addView(toggle, new LinearLayout.LayoutParams(Ui.dp(getContext(), 30),
                Ui.dp(getContext(), 17)));

        parent.addView(row);
        return toggle;
    }

    @Override
    public void applyTheme() {
        removeAllViews();
        build();
    }

    // ---- theme swatches ---------------------------------------------------------------------------

    /**
     * The six themes as colour dots. The selected one gets a ring, and the whole row is a single
     * control: a tap anywhere on a dot picks that theme.
     */
    static final class SwatchRow extends View {

        interface Listener {
            void onPicked(Theme picked);
        }

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Listener listener;
        private String selectedId;

        SwatchRow(Context context, Listener listener) {
            super(context);
            this.listener = listener;
            this.selectedId = Prefs.theme();
            setClickable(true);
            setFocusable(true);
            setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    Theme picked = themeAt(lastTouchX);
                    if (picked != null) {
                        SwatchRow.this.listener.onPicked(picked);
                    }
                }
            });
        }

        private float lastTouchX = -1f;

        @Override
        public boolean onTouchEvent(android.view.MotionEvent event) {
            if (event.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                lastTouchX = event.getX();
                Haptics.tick();
            }
            return super.onTouchEvent(event);
        }

        void setSelected(String id) {
            selectedId = id;
            invalidate();
        }

        private Theme themeAt(float x) {
            int n = Theme.ALL.size();
            float slot = getWidth() / (float) n;
            if (slot <= 0f || x < 0f) {
                return null;
            }
            int index = (int) (x / slot);
            if (index < 0 || index >= n) {
                return null;
            }
            return Theme.ALL.get(index);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int width = MeasureSpec.getSize(widthMeasureSpec);
            setMeasuredDimension(width, Ui.dp(getContext(), 30));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int n = Theme.ALL.size();
            if (n == 0 || getWidth() <= 0) {
                return;
            }
            float slot = getWidth() / (float) n;
            float radius = Math.min(slot / 2f - Ui.dp(getContext(), 3f), Ui.dp(getContext(), 11f));
            float cy = getHeight() / 2f;
            for (int i = 0; i < n; i++) {
                Theme t = Theme.ALL.get(i);
                float cx = slot * (i + 0.5f);
                boolean on = t.id.equals(selectedId);
                if (on) {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(Ui.dp(getContext(), 1.6f));
                    paint.setColor(Ui.TEXT);
                    canvas.drawCircle(cx, cy, radius + Ui.dp(getContext(), 3f), paint);
                }
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(t.accent);
                canvas.drawCircle(cx, cy, radius, paint);
                // The dot's own background, so a theme reads as "accent on background" not just a hue.
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Ui.dp(getContext(), 1f));
                paint.setColor(t.bg);
                canvas.drawCircle(cx, cy, radius * 0.45f, paint);
            }
        }
    }

    // ---- segmented choice -------------------------------------------------------------------------

    /** A label with two or three exclusive pills. The selected one fills with the accent. */
    static final class SegmentRow extends LinearLayout {

        interface Listener {
            void onPicked(int index);
        }

        private final TextView[] pills;
        private int selected;

        SegmentRow(Context context, String label, String[] options, int initial,
                   final Listener listener) {
            super(context);
            setOrientation(VERTICAL);
            setPadding(Ui.dp(context, 10), Ui.dp(context, 6), Ui.dp(context, 10),
                    Ui.dp(context, 8));
            setBackground(Ui.rounded(Ui.CARD, Ui.dp(context, 16)));

            TextView text = Ui.text(context, label, 11f, Ui.TEXT_DIM);
            text.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
            addView(text, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

            LinearLayout row = Ui.row(context);
            row.setGravity(Gravity.CENTER);
            pills = new TextView[options.length];
            for (int i = 0; i < options.length; i++) {
                final int index = i;
                TextView pill = Ui.pill(context, options[i], Ui.TRACK, Ui.TEXT_DIM, 11f,
                        Ui.dp(context, 28), 4f, 14f);
                Ui.setPressable(pill);
                pill.setOnClickListener(new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (index == selected) {
                            return;
                        }
                        selected = index;
                        style();
                        Fx.pop(pills[index]);
                        if (listener != null) {
                            listener.onPicked(index);
                        }
                    }
                });
                pills[i] = pill;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                        Ui.dp(context, 28), 1f);
                if (i > 0) {
                    lp.leftMargin = Ui.dp(context, 4);
                }
                row.addView(pill, lp);
            }
            addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            selected = initial < 0 || initial >= options.length ? 0 : initial;
            style();
        }

        private void style() {
            for (int i = 0; i < pills.length; i++) {
                boolean on = i == selected;
                pills[i].setTextColor(on ? Ui.ON_ACCENT : Ui.TEXT_DIM);
                pills[i].setBackground(Ui.rounded(on ? Ui.ACCENT : Ui.TRACK,
                        Ui.dp(getContext(), 14)));
            }
        }
    }
}
