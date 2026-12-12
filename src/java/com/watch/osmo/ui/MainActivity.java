package com.watch.osmo.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;

import com.watch.osmo.core.CameraInfo;
import com.watch.osmo.core.CameraStatus;
import com.watch.osmo.core.OsmoClient;
import com.watch.osmo.proto.MediaFile;
import com.watch.osmo.util.Diag;
import com.watch.osmo.util.Plain;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The only activity. Owns the client, the screens, the settings and the theme.
 *
 * <p>Screen switching is a swap of the content view rather than a fragment or a pager: the watch
 * screen is 480px across, only one of these screens is ever meaningful at a time, and a swap keeps
 * the question of animating between two layouts that both have to fit a circle down to one thing —
 * an iris that grows out of the middle of the panel (see {@link Fx}).
 *
 * <p>The client's callbacks all arrive on the main thread, so the listener below touches views
 * directly. Everything that is not a callback -- exporting the log, reading the media directory --
 * is pushed onto a worker thread so the round-screen layout never misses a frame because of file IO.
 */
public class MainActivity extends Activity implements Controller {

    // Permission names as constants. BLUETOOTH_SCAN / BLUETOOTH_CONNECT / POST_NOTIFICATIONS do not
    // exist on API 30, so referring to Manifest.permission.* directly would be a lint error against
    // this project's compileSdk; the strings are identical either way.
    private static final String PERM_BT_SCAN = "android.permission.BLUETOOTH_SCAN";
    private static final String PERM_BT_CONNECT = "android.permission.BLUETOOTH_CONNECT";
    private static final String PERM_FINE_LOCATION = "android.permission.ACCESS_FINE_LOCATION";
    private static final String PERM_POST_NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS";

    private static final int REQ_PERMISSIONS = 1001;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<CameraInfo> cameraCache = new ArrayList<CameraInfo>();
    private final List<MediaFile> mediaCache = new ArrayList<MediaFile>();
    private final List<QueueScreen.TransferItem> transferItems =
            new ArrayList<QueueScreen.TransferItem>();

    private FrameLayout root;
    private DeviceScreen deviceScreen;
    private BrowseScreen browseScreen;
    private QueueScreen queueScreen;
    private SettingsScreen settingsScreen;
    private LogScreen logScreen;
    /** Which screen is mounted, so a background state change cannot yank it away. */
    private View currentScreen;
    /** Where 「返回」 on the settings screen goes back to. */
    private View settingsReturn;
    /**
     * The transition in flight: the wrapper around the incoming screen, the animator driving it and
     * the screen it is replacing. At most one at a time — a second tap settles the first.
     */
    private RevealFrame shell;
    private ValueAnimator shellAnim;
    private View shellOld;
    /** How long the circle takes to cover the panel. */
    private static final long IRIS_MS = 420L;

    private Thumbs thumbs;
    private OsmoClient client;
    private CameraStatus cameraStatus;
    private OsmoClient.State state = OsmoClient.State.IDLE;
    /** Camera model kept across READY/LISTING so the browse header survives a null status object. */
    private String connectedModel = "";
    /** The theme the screens were last built with, so a change can be detected. */
    private String appliedThemeId = Theme.DEFAULT_ID;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Prefs.init(this);
        Haptics.init(this);
        appliedThemeId = Prefs.theme();
        Ui.applyTheme(Theme.byId(appliedThemeId));

        // The internal copy is what "导出日志" copies out; the external one is what plain adb can pull
        // later, when the watch is back on its own network and the session is long gone.
        Diag.init(getFilesDir(), getExternalFilesDir(null));
        long swept = 0L;
        try {
            swept = com.watch.osmo.store.FileSaver.sweepCache(this);
        } catch (Throwable t) {
            Diag.w("清理缓存失败: " + t);
        }
        if (swept > 0) {
            Diag.i("已清理 " + (swept / 1024) + " KB 过期的未完成下载");
        }
        Diag.i(Diag.usage());
        Diag.i("应用目录：" + (dirSize(getFilesDir()) / 1024) + " KB 文件 / "
                + (dirSize(getCacheDir()) / 1024) + " KB 缓存");
        Diag.i("主题 " + Ui.theme().name + "，动画 " + (Prefs.animations() ? "开" : "关")
                + "，每行 " + Prefs.columns() + " 格，缩略图 " + Prefs.thumbPx() + "px");

        // Thumbnails are decoded down to a fixed size and held in a bounded in-memory cache; there is
        // no room on the watch for a disk cache of camera imagery.
        thumbs = new Thumbs();
        thumbs.setTargetPx(Prefs.thumbPx());

        buildScreens();
        setContentView(root);
        // Show the device screen immediately. Without this the activity starts with an empty root:
        // showDeviceScreen() is only reached from the state machine, and the state machine only runs
        // once something is tapped - which needs the screen that was never shown. On the watch this
        // was a blank panel with no way out.
        switchTo(deviceScreen);
        applyKeepScreenOn();
        log("MainActivity onCreate，圆屏 480x480 c=(240,240) r=240");

        requestRuntimePermissions();

        // Constructing the client can touch Bluetooth and Wi-Fi; keep it off the first frame.
        main.post(new Runnable() {
            @Override
            public void run() {
                try {
                    client = new OsmoClient(MainActivity.this, listener);
                    Diag.i("OsmoClient 已创建");
                } catch (Throwable t) {
                    Diag.e("OsmoClient 创建失败", t);
                    deviceScreen.setStatus("客户端不可用\n" + t);
                }
                maybeSelfTest();
                maybePreview();
            }
        });
    }

    /** Set by {@code --ez selftest true}: auto-fetch one older page, then disconnect so adb returns. */
    private boolean selfTest;
    private Runnable selfTestTimeout;

    /**
     * Adb aid, not a user feature: a connection takes the watch off its home Wi-Fi, so a paging test
     * used to strand the device on the camera AP with no way to read the log. With this flag the app
     * fetches exactly one older page and then tears the session down itself.
     */
    private void maybeSelfTest() {
        try {
            selfTest = getIntent() != null && getIntent().getBooleanExtra("selftest", false);
        } catch (RuntimeException ignored) {
            selfTest = false;
        }
        if (selfTest) {
            Diag.i("自检模式：列出后自动再取一页，然后断开");
        }
    }

    private void finishSelfTest(String why) {
        if (!selfTest) {
            return;
        }
        selfTest = false;
        if (selfTestTimeout != null) {
            main.removeCallbacks(selfTestTimeout);
            selfTestTimeout = null;
        }
        Diag.i("自检结束（" + why + "），断开相机并退出");
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (client != null) {
                    client.disconnect();
                }
                finish();
            }
        }, 1200);
    }

    /**
     * Layout preview, for developing the round-screen design without a camera on the bench.
     *
     * <pre>
     *   adb shell am start -n com.watch.osmo/.ui.MainActivity --es preview grid
     *   adb shell am start -n com.watch.osmo/.ui.MainActivity --es preview queue
     *   adb shell am start -n com.watch.osmo/.ui.MainActivity --es preview settings
     * </pre>
     *
     * <p>Fake data only: no camera, no BLE, no network. It exists because the browse and transfer
     * screens are otherwise unreachable until a real camera has been paired and listed, and both have
     * shipped layout bugs that only a screenshot could have caught (a zero-width row, text clipped on
     * the right).
     */
    private void maybePreview() {
        String which = null;
        try {
            which = getIntent() == null ? null : getIntent().getStringExtra("preview");
        } catch (RuntimeException ignored) {
            return;
        }
        if (which == null) {
            return;
        }
        Diag.i("预览模式：" + which);
        if ("queue".equals(which)) {
            previewQueue();
        } else if ("settings".equals(which)) {
            switchTo(settingsScreen);
        } else {
            previewGrid();
        }
    }

    private void previewGrid() {
        browseScreen.setPreviewMode(true);
        mediaCache.clear();
        // 23 entries = five full rows, so the grid fills the panel and the floating bars really do sit
        // on top of artwork instead of over empty space.
        String[] names = {
                "DJI_20261011214912_0013_D.JPG", "DJI_20260923151209_0011_D.MP4",
                "DJI_20260923154803_0012_D.JPG", "DJI_20260922105207_0010_D.MP4",
                "DJI_20260922105143_0008_D.JPG", "DJI_20260922105136_0006_D.JPG",
                "DJI_20260911194652_0004_D.JPG", "DJI_20260910172128_0003_D.MP4",
                "DJI_20260907193723_0001_D.JPG", "DJI_20260906113723_0002_D.JPG",
                "DJI_20260905193723_0003_D.JPG", "DJI_20260904193723_0004_D.MP4",
                "DJI_20260903193723_0005_D.JPG", "DJI_20260902193723_0006_D.JPG",
                "DJI_20260901193723_0007_D.JPG", "DJI_20260831193723_0008_D.MP4",
                "DJI_20260830193723_0009_D.JPG", "DJI_20260829193723_0010_D.JPG",
                "DJI_20260828193723_0011_D.JPG", "DJI_20260827193723_0012_D.JPG",
                "DJI_20260826193723_0013_D.MP4", "DJI_20260825193723_0014_D.JPG",
                "DJI_20260824193723_0015_D.JPG",
        };
        for (int i = 0; i < names.length; i++) {
            boolean video = names[i].endsWith(".MP4");
            mediaCache.add(new MediaFile.Builder()
                    .path("DCIM/DJI_001/" + names[i])
                    .sizeBytes(video ? 48L * 1024 * 1024 + i * 1024L * 1024 : 4_100_000L + i * 137_000L)
                    .durationSec(video ? 12 + i * 7 : 0)
                    .build());
        }
        cameraStatus = new CameraStatus("Osmo Pocket 4P", 82,
                21L * 1024 * 1024 * 1024, 32L * 1024 * 1024 * 1024, true);
        browseScreen.setModel("Osmo Pocket 4P");
        browseScreen.setStatus(cameraStatus);
        browseScreen.setMedia(mediaCache);
        browseScreen.setNote("");
        switchTo(browseScreen);
        // A couple of ticks so the selected border, the tick badge and the total are all visible.
        browseScreen.clearSelection();
        browseScreen.setNote("");
        Diag.i("预览：相册 " + mediaCache.size() + " 项");
    }

    private void previewQueue() {
        transferItems.clear();
        String[] names = {"DJI_20260923151209_0011_D.MP4", "DJI_20261011214912_0013_D.JPG",
                "DJI_20260922105207_0010_D.MP4"};
        long[] totals = {48L * 1024 * 1024, 4_100_000L, 12L * 1024 * 1024};
        for (int i = 0; i < names.length; i++) {
            transferItems.add(new QueueScreen.TransferItem(names[i], "DCIM/DJI_001/" + names[i],
                    totals[i]));
        }
        queueScreen.setItems(transferItems);
        queueScreen.setOverall(1, transferItems.size());
        queueScreen.setCurrent(names[1], (long) (totals[1] * 0.42), totals[1]);
        queueScreen.onProgress(names[1], (long) (totals[1] * 0.42), totals[1]);
        queueScreen.onFinished(names[0]);
        switchTo(queueScreen);
        Diag.i("预览：传输页");
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        sessionPower(false);
        if (thumbs != null) {
            thumbs.shutdown();
            thumbs = null;
        }
        if (client != null) {
            try {
                client.disconnect();
            } catch (Throwable t) {
                Diag.w("断开连接失败: " + t);
            }
        }
    }

    /** Recursive size of one app-private directory, for the "why is it bigger than the APK" line. */
    private static long dirSize(java.io.File dir) {
        if (dir == null) {
            return 0L;
        }
        java.io.File[] children = dir.listFiles();
        if (children == null) {
            return dir.length();
        }
        long total = 0L;
        for (java.io.File child : children) {
            total += child.isDirectory() ? dirSize(child) : child.length();
        }
        return total;
    }

    private WifiManager.WifiLock wifiLock;
    private PowerManager.WakeLock cpuLock;

    /**
     * Hold the radio and the CPU open for as long as a camera session runs.
     *
     * <p>Wear OS turns Wi-Fi off to save power when the watch is off its charger, and it treats a
     * network with no internet as not worth keeping. Both are exactly wrong here: the camera's AP is
     * internet-less by definition and a transfer runs for minutes. Without these two locks the session
     * is dropped mid-listing with no error anywhere — which is the "connects, then disconnects" the
     * watch showed.
     */
    private void sessionPower(boolean on) {
        try {
            PowerManager pm = (PowerManager) getApplicationContext()
                    .getSystemService(Context.POWER_SERVICE);
            WifiManager wm = (WifiManager) getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (on) {
                if (cpuLock == null && pm != null) {
                    cpuLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "osmo:cpu");
                    cpuLock.setReferenceCounted(false);
                }
                if (cpuLock != null && !cpuLock.isHeld()) {
                    cpuLock.acquire(30L * 60L * 1000L);
                    Diag.i("已持有 CPU 锁");
                }
                if (wifiLock == null && wm != null) {
                    wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "osmo:wifi");
                    wifiLock.setReferenceCounted(false);
                }
                if (wifiLock != null && !wifiLock.isHeld()) {
                    wifiLock.acquire();
                    Diag.i("已持有 WiFi 锁（防止系统把相机热点断掉）");
                }
            } else {
                if (wifiLock != null && wifiLock.isHeld()) {
                    wifiLock.release();
                    Diag.i("已释放 WiFi 锁");
                }
                if (cpuLock != null && cpuLock.isHeld()) {
                    cpuLock.release();
                    Diag.i("已释放 CPU 锁");
                }
            }
        } catch (Throwable t) {
            Diag.w("电源锁失败: " + t);
        }
    }

    /**
     * The panel powers itself down mid-transfer otherwise, and a half-written file is worse than no
     * transfer at all — so a running transfer always keeps the screen on, whatever the setting says.
     */
    private void applyKeepScreenOn() {
        boolean on = Prefs.keepScreenOn() || state == OsmoClient.State.TRANSFERRING;
        if (on) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    // ---- screens -----------------------------------------------------------------------------------

    private void buildScreens() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);

        deviceScreen = new DeviceScreen(this, new DeviceScreen.Listener() {
            @Override
            public void onScanToggled(boolean start) {
                scan(start);
            }

            @Override
            public void onCameraPicked(CameraInfo camera) {
                connect(camera);
            }

            @Override
            public void onOpenSettings(View origin) {
                showSettings(origin);
            }
        });

        browseScreen = new BrowseScreen(this, new BrowseScreen.Listener() {
            @Override
            public void onDownload(List<MediaFile> files) {
                if (files == null || files.isEmpty()) {
                    deviceScreen.setStatus("没有选中任何文件");
                    return;
                }
                transferItems.clear();
                for (MediaFile f : files) {
                    transferItems.add(QueueScreen.itemFor(f));
                }
                queueScreen.setItems(transferItems);
                queueScreen.setOverall(0, transferItems.size());
                switchTo(queueScreen);
                download(files);
            }

            @Override
            public void onSelectAll() {
                // BrowseScreen already applied the flip; nothing else to do here.
            }

            @Override
            public void onClearSelection() {
                // Same: the screen owns the tick set, the activity only hears about it.
            }

            @Override
            public void onOpenQueue() {
                queueScreen.setItems(transferItems);
                switchTo(queueScreen);
            }

            @Override
            public void onDisconnect() {
                Diag.i("用户长按标题，主动断开相机");
                disconnect();
            }

            @Override
            public void onLoadMore() {
                if (client == null || !client.loadMore()) {
                    // The client refused (not READY, or nothing older): clear the grid's pending flag,
                    // otherwise one refused request would block every later drag.
                    browseScreen.appendMedia(null);
                }
            }
        }, thumbs);
        browseScreen.setSelectionListener(new BrowseScreen.SelectionListener() {
            @Override
            public void onSelectionChanged(List<MediaFile> selected) {
                Diag.i("已选中 " + selected.size() + " 项");
            }
        });

        queueScreen = new QueueScreen(this, new QueueScreen.Listener() {
            @Override
            public void onCancelAll() {
                cancelTransfers();
            }

            @Override
            public void onBack() {
                cancelTransfers();
                // Straight back to the gallery, NOT through a re-list: the manifest has not changed,
                // and re-reading it used to drop the user on the connect screen and re-handshake the
                // camera after every single file.
                switchTo(browseScreen);
            }
        });

        settingsScreen = new SettingsScreen(this, new SettingsScreen.Listener() {
            @Override
            public void onChanged() {
                applyPreferences();
            }

            @Override
            public void onOpenLog(View origin) {
                showLogScreen(origin);
            }

            @Override
            public void onBack() {
                View back = settingsReturn == null ? deviceScreen : settingsReturn;
                settingsReturn = null;
                switchTo(back);
            }
        });

        logScreen = new LogScreen(this, new LogScreen.Listener() {
            @Override
            public void onExport() {
                exportLog();
            }

            @Override
            public void onCleanup() {
                cleanupAll();
            }

            @Override
            public void onBack() {
                switchTo(settingsScreen);
            }
        });
        logScreen.setArmListener(new LogScreen.ArmListener() {
            @Override
            public void onCleanupArmed() {
                if (state == OsmoClient.State.TRANSFERRING) {
                    // Deleting the .part file under a running download would destroy the transfer it is
                    // describing; the queue page owns that decision.
                    Diag.w("传输进行中，先取消下载再清理");
                    logScreen.setText("传输进行中，先取消下载再清理");
                    return;
                }
                Diag.i("清理：再点一次「确认」将清空日志与未完成的下载缓存");
                refreshLog();
            }
        });

        showDeviceScreen();
    }

    private void showDeviceScreen() {
        deviceScreen.setCameras(cameraCache);
        switchTo(deviceScreen);
    }

    private void showSettings(View origin) {
        if (currentScreen != settingsScreen) {
            settingsReturn = currentScreen;
        }
        switchTo(settingsScreen, origin);
    }

    /**
     * Mounts {@code screen}, opening it as an iris out of the panel's centre (or out of the control
     * that was tapped) when animations are on.
     *
     * <p>Mounting the same screen again is a no-op: the state machine calls switchTo() on every
     * transition, and re-adding the view would reset the scroll position and restart the iris.
     */
    private void switchTo(View screen) {
        switchTo(screen, null);
    }

    private void switchTo(final View screen, final View origin) {
        // A transition still in flight is settled first, so nothing is ever left half-wrapped.
        settleTransition();
        if (screen == null) {
            root.removeAllViews();
            currentScreen = null;
            return;
        }
        if (screen == currentScreen && screen.getParent() == root) {
            return;
        }
        final View old = currentScreen;
        currentScreen = screen;
        Diag.i("切换页面 " + (old == null ? "无" : old.getClass().getSimpleName()) + " -> "
                + screen.getClass().getSimpleName() + "，动画=" + Fx.on()
                + "，起点=" + (origin == null ? "中心" : origin.getClass().getSimpleName()));

        // Drop whatever an interrupted transition left behind, so the stack never grows.
        for (int i = root.getChildCount() - 1; i >= 0; i--) {
            View child = root.getChildAt(i);
            if (child != old) {
                root.removeView(child);
            }
        }

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        detachFromParent(screen);
        screen.setVisibility(View.VISIBLE);
        if (old == null || old == screen || !Fx.on()) {
            root.removeAllViews();
            root.addView(screen, lp);
            return;
        }

        // The incoming screen is wrapped in a RevealFrame that draws it through a growing circle,
        // and the screen it replaces stays underneath, visible outside the circle. This used to be
        // ViewAnimationUtils.createCircularReveal on the screen itself, which on this watch only ever
        // played once per view — 340ms the first time, 5ms after that — see RevealFrame.
        final RevealFrame frame = new RevealFrame(this);
        frame.addView(screen, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        int w = root.getWidth() > 0 ? root.getWidth() : 480;
        int h = root.getHeight() > 0 ? root.getHeight() : 480;
        float cx = origin == null ? -1f : Fx.centerX(origin, root);
        float cy = origin == null ? -1f : Fx.centerY(origin, root);
        if (cx < 0f || cy < 0f) {
            cx = w / 2f;
            cy = h / 2f;
        }
        // The circle has to reach every visible pixel. From an off-centre start that is the distance
        // to the panel centre plus the panel radius; the old code used the radius alone, so the far
        // side of the panel was still uncovered when the animation ended and the last frame popped.
        float end = (float) Math.hypot(cx - w / 2f, cy - h / 2f) + Math.min(w, h) / 2f;

        frame.setCircle(cx, cy, 0f);
        root.addView(frame, lp);
        shell = frame;
        shellOld = old;
        final float startX = cx;
        final float startY = cy;
        Diag.i("转场：圆形扩散 " + IRIS_MS + "ms，起点(" + (int) cx + "," + (int) cy
                + ")，半径到 " + (int) end);

        ValueAnimator anim = ValueAnimator.ofFloat(0f, end);
        anim.setDuration(IRIS_MS);
        // A gentle ease-out. The stronger curve this started with put 80% of the radius inside the
        // first 150ms, which reads as a pop rather than a reveal.
        anim.setInterpolator(new DecelerateInterpolator(0.8f));
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                frame.setCircle(startX, startY, (Float) animation.getAnimatedValue());
            }
        });
        anim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                finishShell();
            }

            @Override
            public void onAnimationCancel(Animator animation) {
                finishShell();
            }
        });
        shellAnim = anim;
        anim.start();
    }

    /**
     * Ends a transition that is still running: the wrapper comes off and the screen it carried takes
     * its place in {@code root}. Safe to call when nothing is in flight.
     */
    private void settleTransition() {
        if (shellAnim != null) {
            ValueAnimator anim = shellAnim;
            shellAnim = null;
            anim.cancel();
        }
        if (shell != null) {
            finishShell();
        }
    }

    /** Unwraps the screen that was being revealed and drops the one it replaced. */
    private void finishShell() {
        RevealFrame frame = shell;
        if (frame == null) {
            return;
        }
        View old = shellOld;
        shell = null;
        shellOld = null;
        shellAnim = null;
        frame.clearCircle();
        View screen = frame.getChildCount() > 0 ? frame.getChildAt(0) : null;
        if (screen != null) {
            frame.removeView(screen);
            if (screen == currentScreen && screen.getParent() == null) {
                root.addView(screen, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
        }
        if (frame.getParent() == root) {
            root.removeView(frame);
        }
        dropScreen(old);
        Diag.i("转场：完成");
    }

    private static void detachFromParent(View view) {
        if (view.getParent() instanceof ViewGroup) {
            ((ViewGroup) view.getParent()).removeView(view);
        }
    }

    private void dropScreen(View screen) {
        if (screen != null && screen.getParent() == root) {
            root.removeView(screen);
            Diag.i("转场：撤下 " + screen.getClass().getSimpleName());
        }
    }

    // ---- settings / theme --------------------------------------------------------------------------

    /**
     * Something changed in the settings. Re-reads the preferences and applies whatever they now say;
     * a theme change rebuilds every screen, because colours are baked into views at construction.
     */
    private void applyPreferences() {
        String themeId = Prefs.theme();
        if (!themeId.equals(appliedThemeId)) {
            appliedThemeId = themeId;
            applyThemeChange();
        }
        if (thumbs != null && thumbs.setTargetPx(Prefs.thumbPx())) {
            browseScreen.reloadThumbs();
        }
        browseScreen.setColumns(Prefs.columns());
        applyKeepScreenOn();
    }

    private void applyThemeChange() {
        // A theme change rebuilds the mounted screen; a transition still in flight must not be left
        // wrapping it.
        settleTransition();
        Ui.applyTheme(Theme.byId(appliedThemeId));
        root.setBackgroundColor(Ui.BG);
        deviceScreen.applyTheme();
        browseScreen.applyTheme();
        queueScreen.applyTheme();
        settingsScreen.applyTheme();
        logScreen.applyTheme();
        Diag.i("主题切换为 " + Ui.theme().name);

        View screen = currentScreen;
        if (screen != null && screen.getParent() == root) {
            root.removeView(screen);
            root.addView(screen, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            Fx.fadeIn(screen, 220L);
        }
    }

    // ---- Controller --------------------------------------------------------------------------------

    @Override
    public void scan(boolean start) {
        if (!start && client != null && client.isBusy()) {
            // The button reads 「取消连接」 while an attempt runs.
            client.cancelConnect();
            deviceScreen.setScanning(false);
            return;
        }
        deviceScreen.setScanning(start);
        if (client == null) {
            deviceScreen.setStatus("客户端还没准备好");
            return;
        }
        if (start) {
            cameraCache.clear();
            deviceScreen.setCameras(cameraCache);
            client.startScan();
        } else {
            client.stopScan();
        }
    }

    @Override
    public void connect(CameraInfo camera) {
        if (client == null) {
            deviceScreen.setStatus("客户端还没准备好");
            return;
        }
        if (client.isBusy()) {
            // Repeated taps used to open a second BLE session and a second Wi-Fi request for the same
            // SSID, and the two then cancelled each other. One tap = one connection, with its own
            // internal retries.
            deviceScreen.setStatus("正在连接中…（点「取消连接」可以停下）");
            return;
        }
        deviceScreen.setScanning(false);
        deviceScreen.setSubtitle(camera.modelName + " → 手表");
        deviceScreen.setStatus("正在连接 " + camera.modelName + " …");
        client.connect(camera);
    }

    @Override
    public void disconnect() {
        if (client != null) {
            client.disconnect();
        }
        cameraStatus = null;
        deviceScreen.setSubtitle("DJI 相机 → 手表");
        mediaCache.clear();
        browseScreen.setMedia(mediaCache);
        deviceScreen.setStatus("已断开");
        showDeviceScreen();
    }

    @Override
    public void refreshMedia() {
        if (client != null) {
            client.refreshMedia();
        }
    }

    @Override
    public void download(List<MediaFile> files) {
        if (client == null) {
            deviceScreen.setStatus("客户端还没准备好");
            return;
        }
        try {
            client.download(files);
        } catch (Throwable t) {
            Diag.e("开始下载失败", t);
            queueScreen.setDone(0, files == null ? 0 : files.size(), "开始下载失败");
        }
    }

    @Override
    public void cancelTransfers() {
        if (client != null) {
            client.cancelTransfers();
        }
    }

    @Override
    public List<CameraInfo> cameras() {
        return new ArrayList<CameraInfo>(cameraCache);
    }

    @Override
    public List<MediaFile> media() {
        return new ArrayList<MediaFile>(mediaCache);
    }

    @Override
    public String logTail(int lines) {
        return Diag.tail(lines);
    }

    // ---- OsmoClient callbacks ----------------------------------------------------------------------

    private final OsmoClient.Listener listener = new OsmoClient.Listener() {
        @Override
        public void onState(OsmoClient.State newState, String detail) {
            handleState(newState, detail);
        }

        @Override
        public void onCameras(List<CameraInfo> cameras) {
            cameraCache.clear();
            if (cameras != null) {
                cameraCache.addAll(cameras);
            }
            deviceScreen.setCameras(cameraCache);
            if (cameraCache.size() == 1) {
                deviceScreen.setSubtitle(cameraCache.get(0).modelName + " → 手表");
            } else {
                deviceScreen.setSubtitle("DJI 相机 → 手表");
            }
            deviceScreen.setStatus(cameraCache.isEmpty()
                    ? "还没找到相机，确认 DJI 相机已开机" : "找到 " + cameraCache.size() + " 台相机");
        }

        @Override
        public void onCameraList(List<MediaFile> files, CameraStatus status) {
            // Real data: drop the dev preview tint if this process ever showed the fake grid.
            browseScreen.setPreviewMode(false);
            mediaCache.clear();
            if (files != null) {
                mediaCache.addAll(files);
            }
            cameraStatus = status;
            if (status != null && status.modelName != null) {
                connectedModel = status.modelName;
            }
            browseScreen.setStatus(status);
            browseScreen.setModel(connectedModel);
            browseScreen.setMedia(mediaCache);
            browseScreen.setHasMore(client != null && client.hasMore());
            Diag.i("媒体列表 " + mediaCache.size() + " 项");
            if (selfTest) {
                main.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (client != null) {
                            Diag.i("自检：请求更早的一页");
                            client.loadMore();
                        }
                    }
                }, 1200);
                selfTestTimeout = new Runnable() {
                    @Override
                    public void run() {
                        finishSelfTest("等不到下一页");
                    }
                };
                main.postDelayed(selfTestTimeout, 25000);
            }
        }

        @Override
        public void onPageLoaded(List<MediaFile> added, boolean more) {
            int n = added == null ? 0 : added.size();
            if (n > 0) {
                mediaCache.addAll(added);
            }
            browseScreen.appendMedia(added);
            browseScreen.setHasMore(more);
            if (!more) {
                browseScreen.setNote("已全部载入");
            }
            Diag.i("追加 " + n + " 项，还有更早的=" + more);
            if (selfTest) {
                finishSelfTest("追加 " + n + " 项");
            }
        }

        @Override
        public void onTransfer(int doneCount, int totalCount, String currentName,
                               long bytesDone, long bytesTotal) {
            queueScreen.setOverall(doneCount, totalCount);
            queueScreen.setCurrent(currentName, bytesDone, bytesTotal);
            queueScreen.onProgress(currentName, bytesDone, bytesTotal);
        }

        @Override
        public void onTransferDone(int ok, int failed, String summary) {
            queueScreen.setDone(ok, failed, summary);
            for (QueueScreen.TransferItem item : transferItems) {
                queueScreen.onFinished(item.name());
            }
            Haptics.confirm();
            // Stay in the gallery. Re-reading the manifest here is what sent the user back to the
            // connect screen after every download, and it is not even needed: nothing on the card
            // changed. The tick set is cleared so the next pick starts clean.
            browseScreen.setNote(failed > 0
                    ? "完成 " + ok + " · 失败 " + failed
                    : "已保存 " + ok + " 个到相册");
            browseScreen.clearSelection();
            switchTo(browseScreen);
            Diag.i("传输结束，已回到相册：" + summary);
        }

        @Override
        public void onError(String message) {
            Diag.e("客户端错误: " + message);
            String plain = Plain.of(message);
            deviceScreen.setStatus(plain);
            browseScreen.setStatus(plain);
            // A failure that ends the attempt must also give the button back: it was left reading
            // 「取消连接」 after the sixth failed try, with nothing left to cancel.
            deviceScreen.setBusy(false);
            deviceScreen.setScanning(false);
        }

        @Override
        public void onLog(String line) {
            deviceScreen.onLog(line);
        }
    };

    private void handleState(OsmoClient.State newState, String detail) {
        if (newState == null) {
            return;
        }
        state = newState;
        applyKeepScreenOn();
        boolean connecting = client != null && client.isBusy()
                && (newState == OsmoClient.State.PAIRING || newState == OsmoClient.State.WIFI
                || newState == OsmoClient.State.LINK || newState == OsmoClient.State.LISTING);
        deviceScreen.setBusy(connecting);
        if (newState == OsmoClient.State.WIFI || newState == OsmoClient.State.LINK
                || newState == OsmoClient.State.LISTING || newState == OsmoClient.State.READY
                || newState == OsmoClient.State.TRANSFERRING) {
            sessionPower(true);
        } else if (newState == OsmoClient.State.IDLE) {
            // Only IDLE gives the radio back. ERROR is frequently recoverable — a single failed
            // download lands there while the camera link is still perfectly alive — and releasing the
            // lock on it is what let Wear OS power the Wi-Fi down mid-session (the "kicked off" the
            // watch showed). The client itself hands the camera AP back when the session really ends.
            sessionPower(false);
        }
        switch (newState) {
            case IDLE:
                deviceScreen.setScanning(false);
                deviceScreen.setStatus(detail != null && !detail.isEmpty() ? detail : "点「扫描相机」开始");
                showDeviceScreen();
                break;
            case SCANNING:
                deviceScreen.setScanning(true);
                deviceScreen.setStatus(stage(detail, "正在扫描附近的相机"));
                switchTo(deviceScreen);
                break;
            case PAIRING:
                deviceScreen.setScanning(false);
                deviceScreen.setStatus(stage(detail, "正在配对"));
                switchTo(deviceScreen);
                break;
            case WIFI:
                deviceScreen.setStatus(stage(detail, "正在连相机 Wi-Fi"));
                switchTo(deviceScreen);
                break;
            case LINK:
                deviceScreen.setStatus(stage(detail, "正在建立链路"));
                switchTo(deviceScreen);
                break;
            case LISTING:
                deviceScreen.setStatus(stage(detail, "正在读取文件列表"));
                // Only show the connect screen if the user is not already looking at the gallery:
                // a background re-list must never yank the grid out from under a thumb.
                if (currentScreen != browseScreen) {
                    switchTo(deviceScreen);
                }
                break;
            case READY:
                browseScreen.setStatus(cameraStatus);
                switchTo(browseScreen);
                break;
            case TRANSFERRING:
                queueScreen.setOverall(0, transferItems.size());
                switchTo(queueScreen);
                break;
            case ERROR:
                deviceScreen.setScanning(false);
                deviceScreen.setStatus(stage(detail, "出错了"));
                showDeviceScreen();
                break;
            default:
                break;
        }
    }

    private static String stage(String detail, String fallback) {
        return detail != null && !detail.isEmpty() ? detail : fallback;
    }

    // ---- permissions -------------------------------------------------------------------------------

    private String[] requiredPermissions() {
        List<String> wanted = new ArrayList<String>();
        if (Build.VERSION.SDK_INT >= 31) {
            wanted.add(PERM_BT_SCAN);
            wanted.add(PERM_BT_CONNECT);
        }
        wanted.add(PERM_FINE_LOCATION);
        if (Build.VERSION.SDK_INT >= 33) {
            wanted.add(PERM_POST_NOTIFICATIONS);
        }
        List<String> missing = new ArrayList<String>();
        for (String p : wanted) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) {
                missing.add(p);
            }
        }
        return missing.toArray(new String[0]);
    }

    private void requestRuntimePermissions() {
        try {
            String[] missing = requiredPermissions();
            if (missing.length == 0) {
                Diag.i("运行时权限已齐备");
                return;
            }
            Diag.i("请求权限: " + java.util.Arrays.toString(missing));
            requestPermissions(missing, REQ_PERMISSIONS);
        } catch (Throwable t) {
            Diag.e("请求权限失败", t);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != REQ_PERMISSIONS) {
            return;
        }
        StringBuilder denied = new StringBuilder();
        for (int i = 0; i < permissions.length && i < results.length; i++) {
            if (results[i] != PackageManager.PERMISSION_GRANTED) {
                if (denied.length() > 0) {
                    denied.append('\n');
                }
                denied.append(permissions[i]);
            }
        }
        if (denied.length() > 0) {
            Diag.w("权限被拒: " + denied);
            deviceScreen.setStatus("权限未授予，扫描会失败：" + denied);
        } else {
            Diag.i("权限全部授予");
        }
    }

    // ---- diagnostics screen ------------------------------------------------------------------------

    /** The log page, reached from the settings screen. */
    private void showLogScreen(View origin) {
        logScreen.resetCleanup();
        refreshLog();
        switchTo(logScreen, origin);
    }

    private void cleanupAll() {
        if (state == OsmoClient.State.TRANSFERRING) {
            Diag.w("传输进行中，先取消下载再清理");
            logScreen.setText("传输进行中，先取消下载再清理");
            return;
        }
        long cache = 0L;
        try {
            cache = com.watch.osmo.store.FileSaver.clearCache(this);
        } catch (Throwable t) {
            Diag.w("清缓存失败: " + t);
        }
        long logs = Diag.clearAll();
        Diag.i("已清理：缓存 " + (cache / 1024) + " KB，日志 " + (logs / 1024) + " KB");
        refreshLog();
    }

    private void refreshLog() {
        if (logScreen != null) {
            logScreen.setText(Diag.tail(30));
        }
    }

    /** Copies the diagnostic file into the app's external directory so it can be pulled off the watch. */
    private void exportLog() {
        final File source = Diag.file();
        if (source == null || !source.exists()) {
            logScreen.setText("还没有日志文件");
            return;
        }
        logScreen.setText("正在导出 " + source.getName() + " …");
        new Thread(new Runnable() {
            @Override
            public void run() {
                String message;
                try {
                    File dir = getExternalFilesDir(null);
                    if (dir == null) {
                        dir = getFilesDir();
                    }
                    if (!dir.exists() && !dir.mkdirs()) {
                        message = "导出失败：无法创建目录";
                    } else {
                        File target = new File(dir, source.getName());
                        copy(source, target);
                        message = "已导出 " + target.getAbsolutePath()
                                + " (" + target.length() + "B)";
                    }
                } catch (Throwable t) {
                    Diag.e("导出日志失败", t);
                    message = "导出失败：" + t;
                }
                // A final copy, so the callback below can capture it.
                final String result = message;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        Diag.i(result);
                        refreshLog();
                        logScreen.append("\n" + result);
                    }
                });
            }
        }, "osmo-log-export").start();
    }

    private static void copy(File from, File to) throws IOException {
        FileInputStream in = null;
        FileOutputStream out = null;
        try {
            in = new FileInputStream(from);
            out = new FileOutputStream(to, false);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            out.flush();
        } finally {
            closeQuietly(in);
            closeQuietly(out);
        }
    }

    private static void closeQuietly(java.io.Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (IOException ignored) {
                // A failed close on a log copy is not worth reporting.
            }
        }
    }

    /** Seeds the three-line log tail with whatever the diagnostics ring already holds. */
    private void log(String message) {
        Diag.i(message);
        String tail = Diag.tail(3);
        if (tail == null || tail.isEmpty()) {
            return;
        }
        // The device screen keeps its own rolling three lines, so feed it only the newest.
        String[] lines = tail.split("\n");
        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].isEmpty()) {
                deviceScreen.onLog(lines[i]);
            }
        }
    }
}
