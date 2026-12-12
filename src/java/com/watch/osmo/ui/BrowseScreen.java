package com.watch.osmo.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.watch.osmo.core.CameraStatus;
import com.watch.osmo.proto.MediaFile;
import com.watch.osmo.util.Diag;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Media browser: a full-bleed square thumbnail grid under floating controls.
 *
 * <p>Modelled on the phone app the user pointed at: **square tiles with a right-angle frame, pushed
 * out to the panel edges**, five across. The round panel crops the outermost column's corners, which
 * is the price of using the whole width — and it is the point: the inner three columns are always
 * inside, and the outer two are always still tappable because their centres are well within the
 * circle even when their corners are shaved.
 *
 * <p>What the round panel adds on top of that square grid:
 * <ul>
 *   <li>{@link EdgeFadeView} fades the last third of the radius into the background, so tiles
 *       dissolve into the glass instead of ending in a straight cut;</li>
 *   <li>the three actions sit on the bottom arc ({@link ArcRow}) rather than in a straight row, which
 *       is what lets them be 66px tall without their corners leaving the panel;</li>
 *   <li>the header and the type tabs float over the artwork, so no band is reserved for them.</li>
 * </ul>
 *
 * <pre>
 *   header     y=[ 34,  78]   244px   model, then count / battery / free space
 *   tabs       y=[ 78, 118]           全部 / 照片 / 视频
 *   grid       full screen behind everything, cell = 480 / columns, edge to edge
 *   summary    y=[290, 314]   302px   "已选 3 项 · 24.1 MB", or the last result
 *   actions    on the arc     3 x 79x66 at r=176px, spread 33 degrees
 * </pre>
 */
public class BrowseScreen extends FrameLayout implements Themed {

    /** What the user asked for; the activity forwards these to the {@link Controller}. */
    public interface Listener {
        void onDownload(List<MediaFile> files);

        void onSelectAll();

        void onClearSelection();

        void onOpenQueue();

        /** Long-press on the model name: hand the camera's Wi-Fi back and return to the scan screen. */
        void onDisconnect();

        /** The grid was dragged to the bottom and an older page has not been fetched yet. */
        void onLoadMore();
    }

    /** Fired whenever the tick set changes, so the activity can keep its own copy in step. */
    public interface SelectionListener {
        void onSelectionChanged(List<MediaFile> selected);
    }

    /** Grid filters, in tab order. */
    public static final int FILTER_ALL = 0;
    public static final int FILTER_PHOTO = 1;
    public static final int FILTER_VIDEO = 2;

    private static final int PANEL_PX = 480;
    /** Gap between tiles. Zero: the tiles are edge to edge, the frame is the inset around the art. */
    private static final int GAP_PX = 0;
    private static final int HEADER_TOP_PX = 34;
    private static final int HEADER_HEIGHT_PX = 44;
    private static final int TABS_TOP_PX = 78;
    private static final int TABS_HEIGHT_PX = 40;
    private static final int TOP_OVERLAY_HEIGHT_PX = 126;
    /** The bottom band carries the scrim and the summary chip; the actions live on the arc below it. */
    private static final int BOTTOM_OVERLAY_HEIGHT_PX = 200;
    private static final int SUMMARY_TOP_PX = 10;
    /**
     * Scroll room above and below the tiles.
     *
     * <p>At y=0 the outermost columns' centres are 271px from the centre of the panel — outside the
     * 240px radius, so a tile there cannot be tapped; padding is what lets the first and last row be
     * dragged into the wide band.
     *
     * <p>The top value is <b>122px</b>: the floating header + type tabs occupy y=[34,118], so the first
     * row starts just below them with a 14px gap, and its tiles' centres are still well inside the
     * circle.
     */
    private static final int GRID_PAD_TOP_PX = 122;
    /**
     * Bottom room, 190px: at maximum scroll the last row's bottom edge lands at y=290, clear of the
     * summary chip (290..314) and of the arc buttons (354..449).
     */
    private static final int GRID_PAD_BOTTOM_PX = 190;
    /** Above this the grid is truncated: 240 cells is far more than the watch can scroll usefully. */
    private static final int MAX_CELLS = 240;
    private static final float BUTTON_RADIUS_DP = 14f;
    /** Height of the "older page is loading" strip under the grid, in dp. */
    private static final int FOOTER_HEIGHT_DP = 24;
    /** If the older page has not landed after this long, stop pretending it is on its way. */
    private static final long LOAD_MORE_TIMEOUT_MS = 15000L;

    private final Context context;
    private final Listener listener;
    private final Thumbs thumbs;

    private int columns;
    private int cellPx;

    private RoundGrid grid;
    private final ScrollView scroller;
    /** The scroller's single child: the grid, plus the loading hint underneath it. */
    private LinearLayout content;
    private LinearLayout footer;
    private TextView footerText;
    private LoadingDots loadingDots;
    /** Text the footer shows when it is neither loading nor done; empty means "show nothing". */
    private String footerNote = "";

    private TextView headerLine1;
    private TextView headerLine2;
    private TextView summary;
    private TextView selectButton;
    private TextView queueButton;
    private TextView downloadButton;
    private final TextView[] tabs = new TextView[3];

    /** Everything the camera reported, in manifest order. */
    private final List<MediaFile> allMedia = new ArrayList<MediaFile>();
    /** What the grid currently shows, i.e. {@link #allMedia} through {@link #filter}. */
    private final List<MediaFile> media = new ArrayList<MediaFile>();
    private final Set<String> selectedPaths = new LinkedHashSet<String>();
    private final List<Cell> cells = new ArrayList<Cell>();

    private SelectionListener selectionListener;
    private CameraStatus cameraStatus;
    private String statusText = "";
    private String note = "";
    private String model = "";
    private int filter = FILTER_ALL;
    private boolean truncated;
    /** Dev-only: paint placeholder tiles with photo-like colours so screenshots show the real density. */
    private boolean previewMode;
    /** True while the client says at least one store still has an older page. */
    private boolean hasMore;
    /** True from the moment a page was asked for until it lands, so one drag cannot queue two. */
    private boolean loadingMore;
    /** Set on a real finger move, so merely opening a gallery never auto-walks the whole card. */
    private boolean dragged;

    public BrowseScreen(Context context, Listener listener, Thumbs thumbs) {
        super(context);
        this.context = context;
        this.listener = listener;
        this.thumbs = thumbs;
        this.columns = Prefs.columns();
        this.cellPx = PANEL_PX / columns;

        // ---- grid first: it owns the whole panel ------------------------------------------------
        // The tiles are the content, so they get the full circle and the controls float on top of
        // them. An earlier version reserved a 44px band at the top and a 126px band at the bottom for
        // the header and the buttons, which left the photos squeezed into the middle and no picture
        // ever reaching the panel's edges.
        grid = new RoundGrid(context, columns, cellPx, GAP_PX);
        scroller = new ScrollView(context);
        scroller.setVerticalScrollBarEnabled(false);
        scroller.setOverScrollMode(View.OVER_SCROLL_NEVER);
        // **Not** fillViewport. It re-measures its child with EXACTLY(viewport - padding), so a
        // grid of five rows spent its life clipped to four rows with a scroll range of one row —
        // which is exactly what "the gallery cannot scroll" was. Short pages are centred with padding
        // instead, see updateScrollPadding().
        scroller.setFillViewport(false);
        // THE important line: without it the padding also *clips* the child, so the bottom pad
        // turned the photo area into a small window with a black band below it. With
        // clipToPadding=false the grid draws all the way to the panel edge (and fades under the
        // floating controls), while the padding still buys the scroll range that lets the last row
        // rise above them.
        scroller.setClipToPadding(false);
        scroller.setPadding(0, GRID_PAD_TOP_PX, 0, GRID_PAD_BOTTOM_PX);
        // A ScrollView takes exactly one child, and the hint about older pages has to scroll with the
        // content: it is only meaningful when the last row is actually on screen. So the child is this
        // column — the grid, then the footer under it.
        content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        scroller.addView(content, new LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT));
        content.addView(grid, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        buildFooter();
        // Thumbs.clear() cancels every queued download on touch, and nothing used to ask again — so
        // after one swipe the cells that had not loaded yet stayed placeholders forever. Re-request
        // whatever is visible once the finger has been still for a moment.
        //
        // A per-view scroll listener, not a ViewTreeObserver one: the scroller is detached and
        // re-attached when the theme changes, and a listener registered on the window's tree observer
        // is not guaranteed to survive that round trip.
        scroller.setOnScrollChangeListener(new android.view.View.OnScrollChangeListener() {
            @Override
            public void onScrollChange(View v, int scrollX, int scrollY, int oldScrollX,
                                        int oldScrollY) {
                scheduleBindVisible();
                maybeLoadMore();
            }
        });
        scroller.setOnTouchListener(new OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
                    if (action == MotionEvent.ACTION_MOVE) {
                        dragged = true;
                    }
                    if (thumbs != null) {
                        // A finger is dragging: stop fetching thumbnails that are sliding off the panel.
                        thumbs.clear();
                    }
                }
                return false;
            }
        });

        buildChrome();

        if (thumbs != null) {
            thumbs.setObserver(new Thumbs.Observer() {
                @Override
                public void onThumbReady(MediaFile file) {
                    rebindSoon(file);
                }
            });
        }
        updateHeader();
        updateTabs();
        updateSummary();
    }

    /**
     * The hint under the last row: three pulsing dots while an older page is on its way, and
     * "已经是最早的了" once the camera says there is nothing older. It lives inside the scroller, so it
     * only appears when the user has actually reached the bottom — which is exactly the moment they
     * are asking "is anything else coming?".
     */
    private void buildFooter() {
        footer = new LinearLayout(context);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER);
        footer.setVisibility(INVISIBLE);

        loadingDots = new LoadingDots(context);
        footer.addView(loadingDots, new LinearLayout.LayoutParams(Ui.dp(context, 26),
                Ui.dp(context, 8)));

        footerText = Ui.text(context, "正在载入更早的…", 8.5f, Ui.TEXT_DIM);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        textParams.leftMargin = Ui.dp(context, 5);
        footer.addView(footerText, textParams);

        content.addView(footer, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT,
                Ui.dp(context, FOOTER_HEIGHT_DP)));
    }

    /**
     * Puts the footer into the state this moment needs.
     *
     * <p>Four states, in priority order: a page was asked for (dots, accent); the request timed out
     * (one line of text, warn colour, drag again); the camera says it is the end (dim text); otherwise
     * nothing — but the strip stays reserved so showing it never shifts the grid.
     */
    private void updateFooter() {
        if (footer == null) {
            return;
        }
        if (loadingMore) {
            footerNote = "";
            footerText.setText("正在载入更早的…");
            footerText.setTextColor(Ui.ACCENT);
            loadingDots.setVisibility(VISIBLE);
            loadingDots.start();
            footer.setVisibility(VISIBLE);
            return;
        }
        loadingDots.stop();
        loadingDots.setVisibility(GONE);
        if (!footerNote.isEmpty()) {
            footerText.setText(footerNote);
            footerText.setTextColor(Ui.WARN);
            footer.setVisibility(VISIBLE);
        } else if (!hasMore && !media.isEmpty()) {
            footerText.setText("已经是最早的了");
            footerText.setTextColor(Ui.TEXT_DIM);
            footer.setVisibility(VISIBLE);
        } else {
            footer.setVisibility(INVISIBLE);
        }
    }

    /**
     * If the older page never answers, stop claiming it is on its way: the dots give way to one line
     * of text that says a fresh drag will ask again, and {@link #loadingMore} is cleared so it does.
     */
    private final Runnable loadMoreTimeout = new Runnable() {
        @Override
        public void run() {
            if (!loadingMore) {
                return;
            }
            loadingMore = false;
            footerNote = "没等到更早的一页 · 往下滑再试";
            updateFooter();
            Diag.w("读取更早的一页超时");
        }
    };

    /**
     * Everything that floats over the grid: the edge fade, the header, the tabs, the summary chip and
     * the arc actions. Kept apart from the constructor so a theme change can rebuild the chrome
     * without touching the grid, its cells or the scroll position.
     */
    private void buildChrome() {
        setBackgroundColor(Ui.BG);
        // No vignette: the tiles are meant to run to the glass and be cropped by it, hard edge and
        // all. An earlier version faded the outer third of the radius into the background and it read
        // as fog over the photos.
        addView(scroller, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // ---- floating top bar --------------------------------------------------------------------
        DragThroughLayout topOverlay = new DragThroughLayout(context);
        topOverlay.setScrollTarget(scroller);
        topOverlay.setBackground(Ui.scrim(true));
        addView(topOverlay, new LayoutParams(LayoutParams.MATCH_PARENT, TOP_OVERLAY_HEIGHT_PX,
                Gravity.TOP));

        headerLine1 = Ui.text(context, "已连接相机", 10.5f, Ui.TEXT);
        headerLine1.setShadowLayer(3f, 0f, 1f, 0xCC000000);
        headerLine2 = Ui.text(context, "共 0 项", 9f, Ui.TEXT_DIM);
        headerLine2.setShadowLayer(3f, 0f, 1f, 0xCC000000);
        // The only way out of the gallery. While the session is alive the watch is bound to the
        // camera's AP on purpose — that is what the whole app is for — so leaving through the
        // system's Wi-Fi switch fights the app for ~28 s. A long press here releases the network and
        // unpins the process, which lets the watch fall back to its own Wi-Fi immediately.
        // Android plays its own haptic for a handled long press (HapticFeedbackConstants.LONG_PRESS,
        // performed by View.performLongClick) and that path does not go through Haptics/Prefs at all.
        // That is why turning 震动反馈 off still left this one buzz firing. Switch the framework's copy
        // off for this view and give the buzz ourselves, so the setting stays the single source of
        // truth.
        headerLine1.setHapticFeedbackEnabled(false);
        headerLine1.setOnLongClickListener(new OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                Haptics.confirm();
                if (BrowseScreen.this.listener != null) {
                    BrowseScreen.this.listener.onDisconnect();
                }
                return true;
            }
        });
        LinearLayout head = Ui.column(context);
        head.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL);
        head.addView(headerLine1, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT));
        head.addView(headerLine2, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT));
        // Ui.HEADER_LIMIT &c. are already PIXELS; running them through Ui.dp() again is what made a
        // 654px-wide log box on a 480px panel once.
        FrameLayout.LayoutParams headParams = new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, HEADER_HEIGHT_PX, Gravity.TOP);
        headParams.topMargin = HEADER_TOP_PX;
        topOverlay.addView(Ui.roundRect(context, head, Ui.HEADER_LIMIT), headParams);

        LinearLayout tabRow = Ui.row(context);
        tabRow.setGravity(Gravity.CENTER);
        String[] labels = {"全部", "照片", "视频"};
        int tabWidth = 92;
        for (int i = 0; i < tabs.length; i++) {
            final int which = i;
            TextView tab = Ui.pill(context, labels[i], Ui.CARD, Ui.TEXT_DIM, 10.5f,
                    Ui.dp(context, 18), 3f, 9f);
            Ui.setPressable(tab);
            tab.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    setFilter(which);
                }
            });
            tabs[i] = tab;
            if (i > 0) {
                tabRow.addView(new View(context), new LinearLayout.LayoutParams(Ui.dp(context, 3), 0));
            }
            tabRow.addView(tab, new LinearLayout.LayoutParams(tabWidth, TABS_HEIGHT_PX));
        }
        FrameLayout.LayoutParams tabParams = new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, TABS_HEIGHT_PX, Gravity.TOP);
        tabParams.topMargin = TABS_TOP_PX;
        topOverlay.addView(Ui.roundRect(context, tabRow, 3 * tabWidth + 2 * Ui.dp(context, 3)),
                tabParams);

        // ---- floating bottom band ---------------------------------------------------------------
        DragThroughLayout bottomOverlay = new DragThroughLayout(context);
        bottomOverlay.setScrollTarget(scroller);
        bottomOverlay.setBackground(Ui.scrim(false));
        addView(bottomOverlay, new LayoutParams(LayoutParams.MATCH_PARENT, BOTTOM_OVERLAY_HEIGHT_PX,
                Gravity.BOTTOM));

        summary = Ui.text(context, "", 9.5f, Ui.TEXT);
        // It floats over artwork, so it gets a translucent chip rather than a shadow alone: at 9.5sp a
        // shadow is not enough over a bright photo.
        summary.setShadowLayer(3.5f, 0f, 1f, 0xE6000000);
        summary.setBackground(Ui.rounded(Ui.alpha(Ui.BG, 0.66f), Ui.dp(context, 9)));
        int summaryPadH = Ui.dp(context, 8);
        summary.setPadding(summaryPadH, 0, summaryPadH, 0);
        summary.setIncludeFontPadding(false);
        summary.setGravity(Gravity.CENTER);
        summary.setSingleLine(true);
        summary.setEllipsize(android.text.TextUtils.TruncateAt.END);
        // WRAP_CONTENT, not a fixed band: the fixed 18/24/28px boxes each clipped the glyphs, which
        // read on the watch as "the buttons are covering the hint". Let the chip be as tall as its line.
        FrameLayout.LayoutParams summaryParams = new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP);
        summaryParams.topMargin = SUMMARY_TOP_PX;
        bottomOverlay.addView(Ui.roundRect(context, summary, Ui.SUMMARY_LIMIT), summaryParams);

        // ---- actions on the arc -----------------------------------------------------------------
        ArcRow arc = new ArcRow(context);
        arc.setRadiusFraction(0.7333f);
        arc.setSpread(33f);
        int buttonW = Ui.dp(context, 37);
        int buttonH = Ui.dp(context, 31);
        arc.setChildSize(buttonW, buttonH);

        selectButton = arcButton("全选");
        Ui.setPressable(selectButton);
        selectButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleSelectAll();
                if (BrowseScreen.this.listener != null) {
                    if (selectedPaths.isEmpty()) {
                        BrowseScreen.this.listener.onClearSelection();
                    } else {
                        BrowseScreen.this.listener.onSelectAll();
                    }
                }
            }
        });

        queueButton = arcButton("队列");
        Ui.setPressable(queueButton);
        queueButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (BrowseScreen.this.listener != null) {
                    BrowseScreen.this.listener.onOpenQueue();
                }
            }
        });

        downloadButton = arcButton("下载");
        Ui.setPressable(downloadButton);
        downloadButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (BrowseScreen.this.listener != null) {
                    BrowseScreen.this.listener.onDownload(selected());
                }
            }
        });

        arc.addView(selectButton);
        arc.addView(queueButton);
        arc.addView(downloadButton);
        addView(arc, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    /** One arc button. All three go through here, so they cannot drift apart. */
    private TextView arcButton(String label) {
        return Ui.arcButton(context, label, Ui.CARD, Ui.TEXT, 10.5f,
                Ui.dp(context, 37), Ui.dp(context, 31));
    }

    private static int previewTint(String path) {
        int[] palette = {0xFF3B5A4A, 0xFF5A4A3B, 0xFF3B465A, 0xFF5A3B47, 0xFF4A5A3B,
                0xFF2F4F4F, 0xFF4F2F3F, 0xFF3F3F5F};
        int h = path == null ? 0 : path.hashCode();
        return palette[Math.abs(h) % palette.length];
    }

    @Override
    public void applyTheme() {
        int keepY = scroller.getScrollY();
        removeAllViews();
        buildChrome();
        refreshSelection();
        updateHeader();
        updateTabs();
        updateSummary();
        scroller.scrollTo(0, keepY);
    }

    // ---- public API used by the activity -----------------------------------------------------------

    /** Replaces the list. Ticks are kept by path, so a refresh does not lose the user's selection. */
    public void setMedia(List<MediaFile> files) {
        allMedia.clear();
        if (files != null) {
            allMedia.addAll(files);
        }
        note = "";
        loadingMore = false;
        removeCallbacks(loadMoreTimeout);
        footerNote = "";
        dragged = false;
        if (thumbs != null) {
            thumbs.clear();
        }
        applyFilter();
        updateFooter();
    }

    /**
     * Appends an older page. The tiles already on screen keep their views and their decoded
     * thumbnails, and the scroll position is restored after the grid regrows — a plain
     * {@link #setMedia(List)} would jump back to the top of the list the user just scrolled down.
     */
    public void appendMedia(List<MediaFile> added) {
        loadingMore = false;
        removeCallbacks(loadMoreTimeout);
        footerNote = "";
        if (added == null || added.isEmpty()) {
            updateFooter();
            return;
        }
        allMedia.addAll(added);
        applyFilter(true);
        updateFooter();
    }

    /** The client's answer to "is there an older page?"; the scroll trigger reads it. */
    public void setHasMore(boolean more) {
        hasMore = more;
        if (!more) {
            loadingMore = false;
            removeCallbacks(loadMoreTimeout);
        }
        updateFooter();
    }

    /** Dev-only: the preview screen calls this so its fake tiles read as artwork, not dark squares. */
    public void setPreviewMode(boolean value) {
        previewMode = value;
    }

    /** Free-form stage text or error, shown in place of the count line. */
    public void setStatus(String text) {
        statusText = text == null ? "" : text;
        updateHeader();
    }

    /** Battery and free space from the camera snapshot; the model name comes from {@link #setModel}. */
    public void setStatus(CameraStatus status) {
        this.cameraStatus = status;
        updateHeader();
    }

    /** Camera model shown at the top of the header. */
    public void setModel(String modelName) {
        model = modelName == null ? "" : modelName;
        updateHeader();
    }

    /**
     * A one-shot result line ("已保存 1 个文件") that replaces the selection summary until the next
     * tick change. Empty clears it.
     */
    public void setNote(String text) {
        note = text == null ? "" : text;
        updateSummary();
    }

    /** Installs the selection callback. Replaces any previous one, so it is safe to call twice. */
    public void setSelectionListener(SelectionListener selectionListener) {
        this.selectionListener = selectionListener;
    }

    /** Snapshot of the ticked files, in manifest order — including ones the current tab hides. */
    public List<MediaFile> selected() {
        List<MediaFile> out = new ArrayList<MediaFile>();
        for (MediaFile f : allMedia) {
            if (selectedPaths.contains(f.getPath())) {
                out.add(f);
            }
        }
        return out;
    }

    /** Switches the 全部 / 照片 / 视频 tab. */
    public void setFilter(int which) {
        int next = which < 0 || which > FILTER_VIDEO ? FILTER_ALL : which;
        if (next == filter) {
            return;
        }
        filter = next;
        note = "";
        if (thumbs != null) {
            thumbs.clear();
        }
        applyFilter();
    }

    /**
     * Changes the grid density (4 or 5 columns). The tiles keep their edge-to-edge width, so a cell is
     * always {@code 480 / columns} px; the scroll position is kept.
     */
    public void setColumns(int value) {
        int next = value == 4 ? 4 : 5;
        if (next == columns) {
            return;
        }
        columns = next;
        cellPx = PANEL_PX / columns;
        int keepY = scroller.getScrollY();
        content.removeAllViews();
        grid = new RoundGrid(context, columns, cellPx, GAP_PX);
        content.addView(grid, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        content.addView(footer, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT,
                Ui.dp(context, FOOTER_HEIGHT_DP)));
        buildCells();
        updateScrollPadding();
        scroller.scrollTo(0, keepY);
    }

    /** Drops every decoded thumbnail and asks again; used when the quality preset changed. */
    public void reloadThumbs() {
        if (thumbs != null) {
            thumbs.clear();
        }
        refreshAll();
    }

    /** Ticks everything visible in the current tab, or clears everything if it is already ticked. */
    public void toggleSelectAll() {
        List<MediaFile> visible = visible();
        if (visible.isEmpty()) {
            selectedPaths.clear();
        } else {
            boolean allTicked = true;
            for (MediaFile f : visible) {
                if (!selectedPaths.contains(f.getPath())) {
                    allTicked = false;
                    break;
                }
            }
            if (allTicked) {
                for (MediaFile f : visible) {
                    selectedPaths.remove(f.getPath());
                }
            } else {
                for (MediaFile f : visible) {
                    selectedPaths.add(f.getPath());
                }
            }
        }
        note = "";
        refreshSelection();
        notifySelection();
    }

    public void clearSelection() {
        selectedPaths.clear();
        note = "";
        refreshSelection();
        notifySelection();
    }

    // ---- filtering / cells -------------------------------------------------------------------------

    private List<MediaFile> visible() {
        List<MediaFile> out = new ArrayList<MediaFile>();
        for (MediaFile f : allMedia) {
            if (filter == FILTER_PHOTO && f.isVideo()) {
                continue;
            }
            if (filter == FILTER_VIDEO && !f.isVideo()) {
                continue;
            }
            out.add(f);
            if (out.size() >= MAX_CELLS) {
                break;
            }
        }
        return out;
    }

    private void applyFilter() {
        applyFilter(false);
    }

    /**
     * Rebuilds or extends the grid from {@link #allMedia}.
     *
     * <p>{@code keepScroll} is what makes an appended page feel like "more below" instead of a jump
     * back to the first row. When the new list is the old one plus more at the end — the infinite
     * scroll case — the cells already on screen are left completely alone and only the new ones are
     * added. Rebuilding used to blank every visible tile and re-request all of them, so loading the
     * next page always arrived as a flash across the whole gallery.
     */
    private void applyFilter(boolean keepScroll) {
        final int keepY = scroller.getScrollY();
        List<MediaFile> visible = visible();
        truncated = visible.size() >= MAX_CELLS;
        if (keepScroll && startsWith(visible, media)) {
            if (visible.size() == media.size()) {
                // The page that just landed holds nothing this tab shows (a video page on the 照片
                // tab). Nothing to add, and crucially nothing to rebuild: keep the grid as it is.
                updateHeader();
                updateTabs();
                updateSummary();
                return;
            }
            int from = media.size();
            int padBefore = scroller.getPaddingTop();
            media.clear();
            media.addAll(visible);
            appendCells(from);
            pruneSelection();
            updateScrollPadding();
            // Centring padding shrinks as the list grows; compensate so the rows already on screen do
            // not step upwards when a page lands.
            final int targetY = Math.max(0, keepY + padBefore - scroller.getPaddingTop());
            updateHeader();
            updateTabs();
            updateSummary();
            scroller.post(new Runnable() {
                @Override
                public void run() {
                    scroller.scrollTo(0, targetY);
                }
            });
            return;
        }
        media.clear();
        media.addAll(visible);
        buildCells();
        pruneSelection();
        updateScrollPadding();
        updateHeader();
        updateTabs();
        updateSummary();
        if (keepScroll) {
            scroller.post(new Runnable() {
                @Override
                public void run() {
                    scroller.scrollTo(0, keepY);
                }
            });
        } else {
            scroller.scrollTo(0, 0);
        }
    }

    /** True when {@code longer} begins with exactly the files in {@code prefix}, in order. */
    private static boolean startsWith(List<MediaFile> longer, List<MediaFile> prefix) {
        if (longer.size() < prefix.size()) {
            return false;
        }
        for (int i = 0; i < prefix.size(); i++) {
            if (!longer.get(i).getPath().equals(prefix.get(i).getPath())) {
                return false;
            }
        }
        return true;
    }

    /** Adds cells for {@code media[fromIndex..]} without touching the cells already on screen. */
    private void appendCells(int fromIndex) {
        int art = cellPx - 4;
        for (int i = fromIndex; i < media.size(); i++) {
            Cell cell = buildCell(media.get(i), art);
            cells.add(cell);
            grid.addView(cell.frame, new RoundGrid.LayoutParams(cellPx, cellPx));
            applySelection(cell);
            if (thumbs != null && thumbs.bind(cell.file, cell.thumb)) {
                cell.loaded = true;
                cell.glyph.setVisibility(GONE);
            }
        }
    }

    /**
     * Infinite scroll: once the finger has dragged the grid to its bottom and the client says an older
     * page exists, ask for it — once. {@link #dragged} only turns true on a real finger move, so
     * opening a gallery never starts walking the card by itself.
     */
    private void maybeLoadMore() {
        if (!dragged || !hasMore || loadingMore || listener == null) {
            return;
        }
        int viewport = scroller.getHeight() - scroller.getPaddingTop() - scroller.getPaddingBottom();
        if (viewport <= 0 || grid.getHeight() <= 0) {
            return;
        }
        int bottom = scroller.getScrollY() + viewport;
        if (bottom < grid.getHeight() - cellPx) {
            return;
        }
        loadingMore = true;
        footerNote = "";
        updateFooter();
        removeCallbacks(loadMoreTimeout);
        postDelayed(loadMoreTimeout, LOAD_MORE_TIMEOUT_MS);
        Diag.i("滑到底部，读取更早的一页");
        listener.onLoadMore();
    }

    /**
     * Vertical padding for the scroller: enough to clear the floating bars when there is content to
     * scroll, or exactly enough to centre the grid when there is not.
     *
     * <p>This replaces {@code setFillViewport(true)}. The two jobs were conflated: fillViewport is
     * about stretching a short child, and its mechanism — re-measuring the child with an exact
     * viewport-minus-padding height — silently clipped any grid taller than that. Doing the centring
     * with padding leaves the child's real height alone, so the scroller's range is honest.
     */
    private void updateScrollPadding() {
        int rows = (media.size() + columns - 1) / columns;
        // The footer strip is reserved even when idle (INVISIBLE, not GONE), so the centring maths has
        // to count it; otherwise a short page sits 24dp low.
        int contentH = rows * cellPx + Ui.dp(context, FOOTER_HEIGHT_DP);
        int screen = getResources().getDisplayMetrics().heightPixels;
        // Centre only the *spare* space, so the top padding never drops below the safe area: the old
        // "centre everything" form pushed a three-row page back under the tab bar.
        int spare = screen - contentH - GRID_PAD_TOP_PX - GRID_PAD_BOTTOM_PX;
        int extra = spare > 0 ? spare / 2 : 0;
        scroller.setPadding(0, GRID_PAD_TOP_PX + extra, 0, GRID_PAD_BOTTOM_PX + extra);
    }

    private static final class Cell {
        final MediaFile file;
        /** True once a real bitmap has landed. Drawable introspection is not reliable here: the
         * ImageView can report a non-null drawable before any image was set, which made every cell
         * look "already loaded" and silently disabled the scroll-time re-request. */
        boolean loaded;
        final FrameLayout frame;
        final ImageView thumb;
        final TextView glyph;
        final TextView badge;
        final TextView check;

        Cell(MediaFile file, FrameLayout frame, ImageView thumb, TextView glyph, TextView badge,
             TextView check) {
            this.file = file;
            this.frame = frame;
            this.thumb = thumb;
            this.glyph = glyph;
            this.badge = badge;
            this.check = check;
        }
    }

    private void buildCells() {
        cells.clear();
        grid.removeAllViews();
        // The frame is the border: 2px of it shows around every tile, which at GAP_PX = 0 is what
        // separates two neighbours and what turns accent-coloured on selection.
        int art = cellPx - 4;
        for (MediaFile file : media) {
            Cell cell = buildCell(file, art);
            cells.add(cell);
            grid.addView(cell.frame, new RoundGrid.LayoutParams(cellPx, cellPx));
        }
        refreshAll();
    }

    private Cell buildCell(final MediaFile file, int artPx) {
        FrameLayout frame = new FrameLayout(context);
        frame.setClickable(true);
        Ui.setPressable(frame);
        frame.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                toggle(file);
            }
        });

        // Right-angle corners, like the phone app's album: no rounded outline, no clipping needed.
        FrameLayout art = new FrameLayout(context);
        art.setBackgroundColor(previewMode ? previewTint(file.getPath()) : Ui.TRACK);
        FrameLayout.LayoutParams artParams =
                new FrameLayout.LayoutParams(artPx, artPx, Gravity.CENTER);
        frame.addView(art, artParams);

        ImageView thumb = new ImageView(context);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.addView(thumb, new FrameLayout.LayoutParams(artPx, artPx));

        TextView glyph = Ui.text(context, file.isVideo() ? "▶" : "▣", 15f, Ui.TEXT_DIM);
        art.addView(glyph, new FrameLayout.LayoutParams(artPx, artPx, Gravity.CENTER));

        // A small corner chip, not a full-width caption bar: on a square edge-to-edge tile a black
        // strip across the bottom turns the whole grid into rows of labels.
        TextView badge = Ui.overlayBadge(context, badgeOf(file), 7f);
        FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.dp(context, 9), Gravity.BOTTOM | Gravity.START);
        badgeParams.leftMargin = Ui.dp(context, 1);
        badgeParams.bottomMargin = Ui.dp(context, 1);
        art.addView(badge, badgeParams);

        TextView check = Ui.text(context, "✓", 9f, Ui.ON_ACCENT);
        check.setBackground(Ui.rounded(Ui.ACCENT, 0));
        check.setVisibility(GONE);
        FrameLayout.LayoutParams checkParams =
                new FrameLayout.LayoutParams(Ui.dp(context, 9), Ui.dp(context, 9),
                        Gravity.TOP | Gravity.END);
        checkParams.topMargin = Ui.dp(context, 3);
        checkParams.rightMargin = Ui.dp(context, 3);
        frame.addView(check, checkParams);

        return new Cell(file, frame, thumb, glyph, badge, check);
    }

    private static String badgeOf(MediaFile file) {
        if (file.isVideo()) {
            int seconds = file.getDurationSec();
            return seconds > 0 ? "▶" + Ui.duration(seconds) : "▶ 视频";
        }
        return "照片";
    }

    private void toggle(MediaFile file) {
        String path = file.getPath();
        boolean turnedOn = !selectedPaths.remove(path);
        if (turnedOn) {
            selectedPaths.add(path);
        }
        note = "";
        // Only the frame and tick change: re-binding here would blank and re-fetch on every tap.
        refreshSelection();
        if (turnedOn) {
            for (Cell cell : cells) {
                if (cell.file == file) {
                    Fx.pop(cell.check);
                    break;
                }
            }
        }
        notifySelection();
    }

    /** Debounced "finger has stopped": ask Thumbs for the rows that are on screen now. */
    private final Runnable bindVisibleTask = new Runnable() {
        @Override
        public void run() {
            bindVisibleThumbs();
        }
    };

    private void scheduleBindVisible() {
        removeCallbacks(bindVisibleTask);
        postDelayed(bindVisibleTask, 180L);
    }

    /**
     * Re-issues thumbnail requests for the cells that are currently visible and still have no bitmap.
     * Cells that already show art are skipped, so this never blanks a loaded tile; duplicates are
     * deduplicated inside {@link Thumbs}.
     */
    private void bindVisibleThumbs() {
        if (thumbs == null || cells.isEmpty()) {
            return;
        }
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        int asked = 0;
        for (Cell cell : cells) {
            if (cell.loaded) {
                continue;
            }
            if (Thumbs.visible(cell.frame, w, h, 0.05f)) {
                // A cache hit paints synchronously; only a real miss keeps the placeholder.
                if (thumbs.bind(cell.file, cell.thumb)) {
                    cell.loaded = true;
                    cell.glyph.setVisibility(GONE);
                }
                asked++;
            }
        }
        if (asked > 0) {
            Diag.i("滚动后补取缩略图 " + asked + " 张 — " + thumbs.stats());
        }
    }

    /** Full pass: used when the grid is (re)built, so every cell gets its thumbnail request. */
    private void refreshAll() {
        for (Cell cell : cells) {
            applySelection(cell);
            cell.loaded = false;
            // Cached bitmaps paint synchronously, so a rebuild no longer flashes placeholders over
            // tiles the user could already see; only genuinely missing art keeps its glyph.
            if (thumbs != null && thumbs.bind(cell.file, cell.thumb)) {
                cell.loaded = true;
                cell.glyph.setVisibility(GONE);
            } else {
                cell.glyph.setVisibility(VISIBLE);
            }
        }
    }

    /** Cheap pass: frame, tick and summary only. */
    private void refreshSelection() {
        for (Cell cell : cells) {
            applySelection(cell);
        }
        updateSummary();
    }

    private void applySelection(Cell cell) {
        boolean on = selectedPaths.contains(cell.file.getPath());
        // Square frame, square corners: colour only.
        cell.frame.setBackgroundColor(on ? Ui.SEL_FRAME : Ui.TRACK);
        cell.check.setVisibility(on ? VISIBLE : GONE);
    }

    private void pruneSelection() {
        Set<String> live = new LinkedHashSet<String>();
        for (MediaFile f : allMedia) {
            live.add(f.getPath());
        }
        selectedPaths.retainAll(live);
    }

    /**
     * Rebinds one cell when its thumbnail lands, instead of redrawing the whole grid.
     *
     * <p>The caller is {@link Thumbs.Observer#onThumbReady}, i.e. a bitmap really did decode — which
     * is the only reliable signal to drop the placeholder.
     */
    private void rebindSoon(MediaFile file) {
        if (file == null || thumbs == null) {
            return;
        }
        for (Cell cell : cells) {
            if (cell.file == file) {
                if (cell.loaded) {
                    // Already showing this file: rebinding here would blank the tile and fade it
                    // back in mid-scroll, which is the other half of the flicker.
                    return;
                }
                thumbs.bind(file, cell.thumb);
                cell.glyph.setVisibility(GONE);
                cell.loaded = true;
                Fx.fadeIn(cell.thumb, 160L);
                return;
            }
        }
    }

    // ---- header / tabs / footer --------------------------------------------------------------------

    private void updateHeader() {
        if (headerLine1 == null) {
            return;
        }
        headerLine1.setText(model.isEmpty() ? "已连接相机" : model);
        // Two short lines only: a third would not fit the band, so a status message takes the count's
        // place instead of adding one.
        if (!statusText.isEmpty()) {
            headerLine2.setText(statusText);
            return;
        }
        StringBuilder sb = new StringBuilder("共 ").append(media.size()).append(" 项");
        if (truncated) {
            sb.append("(前 ").append(MAX_CELLS).append(')');
        }
        if (cameraStatus != null) {
            if (cameraStatus.hasBattery()) {
                sb.append(" · 电 ").append(cameraStatus.batteryPercent).append('%');
            }
            if (cameraStatus.hasStorage()) {
                sb.append(" · 剩 ").append(Ui.bytes(cameraStatus.freeBytes));
            }
        }
        headerLine2.setText(sb.toString());
    }

    private void updateTabs() {
        if (tabs[0] == null) {
            return;
        }
        int[] counts = {allMedia.size(), 0, 0};
        for (MediaFile f : allMedia) {
            counts[f.isVideo() ? FILTER_VIDEO : FILTER_PHOTO]++;
        }
        String[] labels = {"全部", "照片", "视频"};
        for (int i = 0; i < tabs.length; i++) {
            boolean on = i == filter;
            tabs[i].setText(labels[i] + (counts[i] > 0 ? " " + counts[i] : ""));
            tabs[i].setTextColor(on ? Ui.ON_ACCENT : Ui.TEXT_DIM);
            tabs[i].setBackground(Ui.rounded(on ? Ui.ACCENT : Ui.CARD, Ui.dp(context, 9)));
        }
    }

    private void updateSummary() {
        if (summary == null) {
            return;
        }
        int n = selectedPaths.size();
        long bytes = 0;
        for (MediaFile f : allMedia) {
            if (selectedPaths.contains(f.getPath())) {
                bytes += Math.max(0, f.getSizeBytes());
            }
        }

        if (!note.isEmpty()) {
            summary.setText(note);
            summary.setTextColor(Ui.OK);
        } else if (n > 0) {
            // The figure the user asked for: how many are ticked and how much they will cost.
            summary.setText("已选 " + n + " 项 · " + Ui.bytes(bytes));
            summary.setTextColor(Ui.ACCENT);
        } else if (media.isEmpty()) {
            summary.setText(filter == FILTER_PHOTO ? "没有照片"
                    : filter == FILTER_VIDEO ? "没有视频" : "相机里没有文件");
            summary.setTextColor(Ui.TEXT_DIM);
        } else {
            summary.setText("点图选择 · 长按标题断开");
            summary.setTextColor(Ui.TEXT_DIM);
        }

        boolean enabled = n > 0;
        downloadButton.setText(enabled ? "下载 " + n : "下载");
        downloadButton.setEnabled(enabled);
        downloadButton.setTextColor(enabled ? Ui.ON_ACCENT : Ui.TEXT_DIM);
        downloadButton.setBackground(Ui.rounded(enabled ? Ui.ACCENT : Ui.CARD,
                Ui.dp(context, 18)));

        // "全选"/"清空" follows what this tab shows, not the global tick count: a photo ticked in 全部
        // must not turn the button into 清空 while the 视频 tab has nothing ticked.
        int visibleSelected = 0;
        for (MediaFile f : media) {
            if (selectedPaths.contains(f.getPath())) {
                visibleSelected++;
            }
        }
        boolean all = !media.isEmpty() && visibleSelected >= media.size();
        selectButton.setText(all ? "清空" : "全选");
        selectButton.setBackground(Ui.rounded(Ui.CARD, Ui.dp(context, 18)));
        queueButton.setBackground(Ui.rounded(Ui.CARD, Ui.dp(context, 18)));
    }

    private void notifySelection() {
        SelectionListener l = selectionListener;
        if (l != null) {
            l.onSelectionChanged(selected());
        }
    }
}
