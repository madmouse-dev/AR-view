package com.arview.cardboard.gl;

import android.content.Context;
import android.graphics.Bitmap;
import android.opengl.Matrix;
import android.os.BatteryManager;
import android.os.SystemClock;
import android.view.MotionEvent;

import com.arview.cardboard.R;
import com.arview.cardboard.Settings;
import com.arview.cardboard.browser.BrowserController;
import com.arview.cardboard.hands.HandState;
import com.arview.cardboard.ui.AppsPanel;
import com.arview.cardboard.ui.Chip;
import com.arview.cardboard.ui.DockPanel;
import com.arview.cardboard.ui.Drawing;
import com.arview.cardboard.ui.DrawingPanel;
import com.arview.cardboard.ui.EnvironmentPanel;
import com.arview.cardboard.ui.Panel;
import com.arview.cardboard.ui.SettingsPanel;
import com.arview.cardboard.ui.Theme;
import com.arview.cardboard.ui.Workspace;

import java.util.Date;

/**
 * Everything the user sees and presses inside the headset: which screen is
 * open, where it hangs and what the pointer does to it. GL thread only.
 */
final class Shell {
    enum Screen {NONE, BROWSER, SETTINGS, APPS, ENVIRONMENT, DRAWING, GAME}

    interface Host {
        /** A press that belongs to the running game. */
        void gamePress();

        void recenter();

        void exit();

        void settingsChanged();

        void click();
    }

    /** What drives the cursor in this frame. */
    static final class Pointer {
        static final int NONE = 0;
        static final int HAND = 1;
        static final int GAZE = 2;
        static final int TOUCH = 3;

        int source = NONE;
        float x;
        float y;
        boolean pressed;
        float strength;
    }

    /** A panel together with its texture and size. */
    private static final class Window {
        final Panel panel;
        final PanelTexture texture = new PanelTexture();
        final float unit;

        Window(Panel panel, float unit) {
            this.panel = panel;
            this.unit = unit;
        }

        float width() {
            return panel.width * unit;
        }

        float height() {
            return panel.height * unit;
        }

        void refresh() {
            Bitmap bitmap = panel.refresh();
            if (bitmap != null || texture.id() == 0) {
                if (bitmap == null) {
                    panel.invalidate();
                    bitmap = panel.refresh();
                }
                texture.upload(bitmap);
            }
        }
    }

    private static final int CAPTURE_NONE = 0;
    private static final int CAPTURE_PANEL = 1;
    private static final int CAPTURE_GRAB = 2;
    private static final int CAPTURE_RESIZE = 3;
    private static final int CAPTURE_BROWSER = 4;
    private static final int CAPTURE_GAME = 5;
    private static final int CAPTURE_IGNORED = 6;

    private static final float MM = 0.001f;
    private static final float MAIN_BOTTOM = -0.50f;
    private static final float DOCK_TOP = -0.56f;
    private static final float BROWSER_WIDTH = 1.75f;
    private static final float BROWSER_HEIGHT = 1.09375f;
    private static final float GRIP_GAP = 0.05f;
    private static final float GRIP_REACH = 0.075f;
    private static final long REPEAT_DELAY_MS = 420L;
    private static final long REPEAT_MS = 85L;
    private static final long CONFIRM_MS = 3000L;
    private static final long STATUS_MS = 5000L;
    /** In a game the dock folds into its handle after this long without use. */
    private static final long FOLD_MS = 4000L;
    private static final float HANDLE_Y = DOCK_TOP - 0.236f;

    private final Context context;
    private final Settings settings;
    private final Host host;
    private final BrowserController browser;
    private final GameRenderer games;
    private final BrowserTexture browserTexture;
    private final Drawing drawing;
    private final PanelTexture strokes = new PanelTexture();

    final Workspace workspace = new Workspace();
    private final Window dock;
    private final Window settingsWindow;
    private final Window apps;
    private final Window environment;
    private final Window board;
    private final Window[] windows;
    private final DockPanel dockPanel;
    private final SettingsPanel settingsPanel;
    private final AppsPanel appsPanel;
    private final Chip hudChip;
    private final Chip messageChip;
    private final Window hud;
    private final Window message;

    private Screen screen;
    /** What closing a panel returns to. */
    private Screen base;
    private int runningApp;
    private boolean dockVisible = true;
    private boolean alignPending = true;
    private float windowScale = 1f;

    private float dockAlpha;
    private float mainAlpha;
    private int capture = CAPTURE_NONE;
    private Window captureWindow;
    private Panel.Target captureTarget;
    private boolean pressedBefore;
    private long nextRepeatMs;
    private float resizeStartScale;
    private float resizeStartHeight;
    private float touchStartX;
    private float touchStartY;
    private float touchX;
    private float touchY;
    private boolean touchMoved;

    private Window hoverWindow;
    private Panel.Target hover;
    private boolean gripHover;
    private boolean handleHover;
    private long dockUsedMs;
    private boolean onBrowser;
    private boolean onSurface;
    private boolean planeHit;
    private float cursorX;
    private float cursorY;
    private float cursorStrength;
    private float cursorAlpha;
    private int cursorSource;
    private boolean cursorPressed;
    private boolean dragRequested;

    private long exitArmedMs;
    private long statusMs;
    private long warningSinceMs;
    private String warning;
    private boolean hudShown;
    private boolean messageShown;
    private final boolean[] menuFired = new boolean[2];
    private final float[] model = new float[16];
    private final float[] inverseHead = new float[16];

    Shell(Context context, Settings settings, BrowserController browser, GameRenderer games,
          Host host) {
        this.context = context;
        this.settings = settings;
        this.browser = browser;
        this.games = games;
        this.host = host;
        browserTexture = new BrowserTexture(browser);
        Theme theme = new Theme(context);
        drawing = new Drawing(context);
        dockPanel = new DockPanel(theme, this::onDock);
        settingsPanel = new SettingsPanel(theme, settings, new SettingsPanel.Listener() {
            @Override
            public void onSettingChanged() {
                host.settingsChanged();
            }

            @Override
            public void onHelp() {
                open(Screen.BROWSER);
                Shell.this.browser.showHelpPage();
            }

            @Override
            public void onReset() {
                settings.reset();
                host.settingsChanged();
            }
        });
        appsPanel = new AppsPanel(theme, this::onApp);
        dock = new Window(dockPanel, MM);
        settingsWindow = new Window(settingsPanel, MM);
        apps = new Window(appsPanel, MM);
        environment = new Window(new EnvironmentPanel(theme, settings, host::settingsChanged),
                MM);
        board = new Window(new DrawingPanel(theme, drawing), 1.35f * MM);
        hudChip = new Chip(theme);
        messageChip = new Chip(theme);
        hud = new Window(hudChip, MM);
        message = new Window(messageChip, MM);
        windows = new Window[]{dock, settingsWindow, apps, environment, board, hud, message};
        screen = browser == null ? Screen.NONE : Screen.BROWSER;
        base = screen;
        applySettings();
    }

    /** The EGL context is new: every texture has to be uploaded again. */
    void init() {
        for (Window window : windows) {
            window.texture.lost();
        }
        strokes.lost();
        drawing.markDirty();
        browserTexture.lost();
        cancelInteraction();
    }

    void applySettings() {
        float oldX = workspace.offsetX;
        float oldY = workspace.offsetY;
        float oldDistance = workspace.distance;
        workspace.distance = settings.getScreenDistanceCm() / 100f;
        workspace.scale = settings.getScreenSizePercent() / 100f;
        workspace.offsetX = settings.getScreenOffsetXCm() / 100f;
        workspace.offsetY = settings.getScreenOffsetYCm() / 100f;
        windowScale = settings.getWindowScalePercent() / 100f;
        if (!alignPending && (oldX != workspace.offsetX || oldY != workspace.offsetY
                || oldDistance != workspace.distance)) {
            workspace.refit(oldX, oldY);
        }
        environment.panel.invalidate();
        settingsPanel.invalidate();
    }

    /** Hangs everything in front of the gaze on the next frame. */
    void align() {
        alignPending = true;
    }

    boolean isClimbing() {
        return base == Screen.GAME && games.isClimbMode();
    }

    boolean isGame() {
        return base == Screen.GAME;
    }

    /** The game stands still while a panel is open in front of it. */
    boolean isPlaying() {
        return screen == Screen.GAME;
    }

    boolean consumeDragRequest() {
        boolean requested = dragRequested;
        dragRequested = false;
        return requested;
    }

    void setWarning(String text) {
        long now = SystemClock.uptimeMillis();
        if (text == null) {
            warningSinceMs = 0L;
            warning = null;
        } else {
            if (warningSinceMs == 0L) {
                warningSinceMs = now;
            }
            // Short losses recover on their own and are not worth a message.
            warning = now - warningSinceMs > 700L ? text : null;
        }
    }

    void cancelInteraction() {
        if (capture == CAPTURE_BROWSER && browser != null) {
            browser.cancelTouch();
        } else if (capture == CAPTURE_PANEL && captureTarget.drag) {
            captureWindow.panel.release(captureTarget.id);
        }
        capture = CAPTURE_NONE;
        // A finger or a pinch that is still down must not press again.
        pressedBefore = true;
        cursorAlpha = 0f;
    }

    // Navigation.

    private void open(Screen next) {
        if (next == screen) {
            return;
        }
        if (screen == Screen.BROWSER && browser != null) {
            browser.dismissKeyboardForOverlay();
        }
        if (screen == Screen.GAME) {
            games.pause();
        }
        boolean overlay = next == Screen.SETTINGS || next == Screen.APPS
                || next == Screen.ENVIRONMENT;
        if (!overlay && base != next) {
            if (base == Screen.GAME) {
                games.cancelInteraction();
            }
            if (next != Screen.GAME && next != Screen.DRAWING) {
                runningApp = 0;
            }
            base = next;
        }
        screen = next;
        dockVisible = next != Screen.GAME;
        mainAlpha = 0f;
        appsPanel.setRunning(runningApp);
        settingsPanel.invalidate();
    }

    private void onDock(int id) {
        if (id != DockPanel.EXIT) {
            exitArmedMs = 0L;
        }
        switch (id) {
            case DockPanel.BROWSER:
                open(screen == Screen.BROWSER || browser == null
                        ? Screen.NONE : Screen.BROWSER);
                break;
            case DockPanel.APPS:
                open(screen == Screen.APPS ? base : Screen.APPS);
                break;
            case DockPanel.ENVIRONMENT:
                open(screen == Screen.ENVIRONMENT ? base : Screen.ENVIRONMENT);
                break;
            case DockPanel.SETTINGS:
                open(screen == Screen.SETTINGS ? base : Screen.SETTINGS);
                break;
            case DockPanel.CENTER:
                host.recenter();
                break;
            case DockPanel.EXIT:
                long now = SystemClock.uptimeMillis();
                if (exitArmedMs != 0L && now - exitArmedMs < CONFIRM_MS) {
                    host.exit();
                } else {
                    exitArmedMs = now;
                }
                break;
            default:
                break;
        }
    }

    private void onApp(int id) {
        if (id == runningApp) {
            open(browser == null ? Screen.NONE : Screen.BROWSER);
            return;
        }
        if (id != AppsPanel.DRAWING && !games.isInitialized()) {
            return;
        }
        if (base == Screen.GAME) {
            games.cancelInteraction();
        }
        runningApp = id;
        if (id == AppsPanel.DRAWING) {
            open(Screen.DRAWING);
        } else {
            games.setGameMode(id == AppsPanel.SANDBOX, id == AppsPanel.CLIMB);
            open(Screen.GAME);
            // The scene of a game starts in front of the player.
            host.recenter();
        }
    }

    /** The menu gesture: hide the dock, or bring it to where the user looks. */
    private void toggleDock(float[] headView, float[] proj) {
        boolean seen = workspace.inView(0f, DOCK_TOP - 0.1f, headView, proj);
        if (dockVisible && seen) {
            dockVisible = false;
            return;
        }
        showDock();
        if (!seen) {
            workspace.align();
        }
        host.click();
    }

    private void showDock() {
        dockVisible = true;
        dockUsedMs = SystemClock.uptimeMillis();
    }

    private boolean isFolded() {
        return screen == Screen.GAME && !dockVisible;
    }

    // Frame.

    void update(float dt, float[] headView, float[] proj, Pointer pointer, HandState hands) {
        long now = SystemClock.uptimeMillis();
        if (!workspace.update(headView, proj, dt)) {
            return;
        }
        if (alignPending) {
            alignPending = false;
            workspace.align();
        }
        updateStatus(now);
        for (int s = 0; s < 2; s++) {
            boolean complete = hands.present[s] && hands.menuProgress[s] >= 1f;
            if (complete && !menuFired[s]) {
                toggleDock(headView, proj);
            }
            menuFired[s] = complete;
        }

        float k = 1f - (float) Math.exp(-dt / 0.07f);
        dockAlpha += ((dockVisible ? 1f : 0f) - dockAlpha) * k;
        mainAlpha += (1f - mainAlpha) * k;

        planeHit = pointer.source != Pointer.NONE && workspace.cast(pointer.x, pointer.y);
        float x = workspace.hitX;
        float y = workspace.hitY;
        if (capture == CAPTURE_NONE) {
            findHover(x, y, pointer.source);
        }
        if (hoverWindow == dock) {
            dockUsedMs = now;
        } else if (isPlaying() && dockVisible && now - dockUsedMs > FOLD_MS) {
            dockVisible = false;
        }
        boolean down = pointer.pressed && !pressedBefore;
        boolean up = !pointer.pressed && pressedBefore;
        pressedBefore = pointer.pressed;
        if (down) {
            pressDown(x, y, now, pointer, headView, proj, hands);
        } else if (pointer.pressed && capture != CAPTURE_NONE) {
            hold(x, y, now, pointer);
        }
        if (up || (!pointer.pressed && capture != CAPTURE_NONE)) {
            releasePress();
        }

        boolean overGame = screen == Screen.GAME && !onSurface && capture == CAPTURE_NONE;
        boolean show = planeHit && !overGame && capture != CAPTURE_GAME
                && (pointer.source == Pointer.HAND
                || (pointer.source == Pointer.GAZE && onSurface));
        if (show) {
            cursorX = x;
            cursorY = y;
        }
        cursorSource = pointer.source;
        cursorPressed = pointer.pressed;
        cursorStrength += (pointer.strength - cursorStrength) * Math.min(1f, dt / 0.03f);
        float wanted = !show ? 0f : onSurface || capture != CAPTURE_NONE ? 1f : 0.45f;
        cursorAlpha += (wanted - cursorAlpha) * Math.min(1f, dt / 0.05f);

        int active = screen == Screen.BROWSER ? DockPanel.BROWSER
                : screen == Screen.SETTINGS ? DockPanel.SETTINGS
                : screen == Screen.ENVIRONMENT ? DockPanel.ENVIRONMENT
                : screen == Screen.NONE ? 0 : DockPanel.APPS;
        if (exitArmedMs != 0L && now - exitArmedMs >= CONFIRM_MS) {
            exitArmedMs = 0L;
        }
        settingsPanel.tick();
        dockPanel.setState(active, hoverWindow == dock && hover != null ? hover.id : 0,
                exitArmedMs != 0L);
        updateMessages(pointer);
        uploadTextures();
    }

    private void updateStatus(long now) {
        if (statusMs != 0L && now - statusMs < STATUS_MS) {
            return;
        }
        statusMs = now;
        String time = android.text.format.DateFormat.format(
                android.text.format.DateFormat.is24HourFormat(context) ? "HH:mm" : "h:mm",
                new Date()).toString();
        BatteryManager battery =
                (BatteryManager) context.getSystemService(Context.BATTERY_SERVICE);
        int percent = battery == null ? -1
                : battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        dockPanel.setStatus(time, percent < 0 || percent > 100 ? ""
                : context.getString(R.string.value_percent, percent));
    }

    private void updateMessages(Pointer pointer) {
        String text = warning;
        if (text == null && !settings.isHintDone()) {
            text = context.getString(settings.isMonoView() ? R.string.hint_touch
                    : settings.isHandTracking() ? R.string.hint_hand : R.string.hint_gaze);
        }
        messageShown = text != null;
        if (messageShown) {
            messageChip.setText(text);
        }
        hudShown = isPlaying();
        if (hudShown) {
            hudChip.setText(gameText());
        }
    }

    private String gameText() {
        boolean touch = settings.isMonoView();
        if (games.isClimbMode()) {
            int height = games.getClimbHeightMeters();
            if (games.isClimbFinished()) {
                return context.getString(R.string.hud_climb_done, height);
            }
            if (height == 0 && games.getClimbHeldCount() == 0) {
                return context.getString(touch
                        ? R.string.hud_climb_touch : R.string.hud_climb_start);
            }
            return context.getString(R.string.hud_climb, height);
        }
        if (games.isSandboxMode()) {
            return context.getString(touch
                    ? R.string.hud_sandbox_touch : R.string.hud_sandbox);
        }
        return games.getHits() == 0 ? context.getString(touch
                ? R.string.hud_shooter_touch : R.string.hud_shooter_start)
                : context.getString(R.string.hud_shooter, games.getHits());
    }

    private void uploadTextures() {
        dock.refresh();
        Window main = mainWindow();
        if (main != null) {
            main.refresh();
        }
        if (screen == Screen.DRAWING) {
            Bitmap bitmap = drawing.refresh();
            if (bitmap != null) {
                strokes.upload(bitmap);
            }
        }
        if (hudShown) {
            hud.refresh();
        }
        if (messageShown) {
            message.refresh();
        }
        browserTexture.update(screen == Screen.BROWSER);
    }

    // Geometry of the open window, in plane coordinates.

    private Window mainWindow() {
        switch (screen) {
            case SETTINGS:
                return settingsWindow;
            case APPS:
                return apps;
            case ENVIRONMENT:
                return environment;
            case DRAWING:
                return board;
            default:
                return null;
        }
    }

    private static float dockY() {
        return DOCK_TOP - 0.14f;
    }

    private float browserWidth() {
        return BROWSER_WIDTH * windowScale;
    }

    private float browserHeight() {
        return BROWSER_HEIGHT * windowScale;
    }

    private static float panelX(Window window, float x) {
        return x / window.unit + window.panel.width * 0.5f;
    }

    private static float panelY(Window window, float centerY, float y) {
        return (centerY - y) / window.unit + window.panel.height * 0.5f;
    }

    private float centerY(Window window) {
        return window == dock ? dockY() : MAIN_BOTTOM + window.height() * 0.5f;
    }

    private void findHover(float x, float y, int source) {
        int previous = hover == null ? -1 : hover.id;
        Window before = hoverWindow;
        hover = null;
        hoverWindow = null;
        gripHover = false;
        onBrowser = false;
        onSurface = false;
        handleHover = false;
        if (!planeHit) {
            return;
        }
        if (isFolded()) {
            handleHover = Math.abs(x) < 0.23f && Math.abs(y - HANDLE_Y) < 0.07f;
            onSurface = handleHover;
            return;
        }
        if (dockVisible) {
            hover = dock.panel.hit(panelX(dock, x), panelY(dock, dockY(), y),
                    before == dock ? previous : -1);
            if (hover != null) {
                hoverWindow = dock;
                onSurface = true;
                return;
            }
            float bar = 0.188f;
            if (Math.abs(x) < dock.width() * 0.5f && y < DOCK_TOP && y > DOCK_TOP - bar) {
                onSurface = true;
                return;
            }
        }
        if (screen == Screen.BROWSER) {
            float gx = browserWidth() * 0.5f + GRIP_GAP;
            float gy = MAIN_BOTTOM + browserHeight() + GRIP_GAP;
            float reach = GRIP_REACH * (gripHoverBefore ? 1.3f : 1f);
            gripHover = Math.hypot(x - gx, y - gy) < reach;
            gripHoverBefore = gripHover;
            onBrowser = !gripHover && Math.abs(x) <= browserWidth() * 0.5f
                    && y >= MAIN_BOTTOM && y <= MAIN_BOTTOM + browserHeight();
            onSurface = gripHover || onBrowser;
            return;
        }
        Window main = mainWindow();
        if (main != null) {
            float cy = centerY(main);
            hover = main.panel.hit(panelX(main, x), panelY(main, cy, y),
                    before == main ? previous : -1);
            hoverWindow = hover == null ? null : main;
            onSurface = hover != null || (Math.abs(x) <= main.width() * 0.5f
                    && Math.abs(y - cy) <= main.height() * 0.5f);
        }
    }

    private boolean gripHoverBefore;

    // Presses.

    private void pressDown(float x, float y, long now, Pointer pointer, float[] headView,
                           float[] proj, HandState hands) {
        if (hover != null) {
            settings.setHintDone(true);
            if (hoverWindow == dock && hover.id == DockPanel.GRAB) {
                capture = CAPTURE_GRAB;
                workspace.beginDrag(pointer.x, pointer.y);
                dragRequested = true;
                return;
            }
            capture = CAPTURE_PANEL;
            captureWindow = hoverWindow;
            captureTarget = hover;
            nextRepeatMs = now + REPEAT_DELAY_MS;
            dragRequested = hover.drag;
            if (!hover.drag) {
                host.click();
            }
            captureWindow.panel.press(hover.id, panelX(captureWindow, x),
                    panelY(captureWindow, centerY(captureWindow), y));
        } else if (handleHover) {
            capture = CAPTURE_IGNORED;
            showDock();
            host.click();
        } else if (gripHover) {
            capture = CAPTURE_RESIZE;
            resizeStartScale = windowScale;
            resizeStartHeight = Math.max(0.1f, y - MAIN_BOTTOM);
            dragRequested = true;
        } else if (onBrowser && browser != null) {
            settings.setHintDone(true);
            capture = CAPTURE_BROWSER;
            touchStartX = touchX = browserPixelX(x);
            touchStartY = touchY = browserPixelY(y);
            touchMoved = false;
            browser.dispatchTouch(touchX, touchY, MotionEvent.ACTION_DOWN);
        } else if (onSurface) {
            capture = CAPTURE_IGNORED;
        } else if (screen == Screen.GAME) {
            capture = CAPTURE_GAME;
            host.gamePress();
        } else {
            capture = CAPTURE_IGNORED;
            boolean seen = dockVisible
                    && workspace.inView(0f, DOCK_TOP - 0.1f, headView, proj);
            // Pinching the air means nothing, but a tap on the glass asks for the menu.
            if (pointer.source != Pointer.HAND && !seen) {
                toggleDock(headView, proj);
            }
        }
    }

    private void hold(float x, float y, long now, Pointer pointer) {
        switch (capture) {
            case CAPTURE_GRAB:
                workspace.drag(pointer.x, pointer.y);
                break;
            case CAPTURE_RESIZE:
                if (planeHit) {
                    float scale = resizeStartScale * (y - MAIN_BOTTOM) / resizeStartHeight;
                    windowScale = Math.max(Settings.MIN_WINDOW_SCALE_PCT / 100f,
                            Math.min(Settings.MAX_WINDOW_SCALE_PCT / 100f, scale));
                }
                break;
            case CAPTURE_PANEL:
                if (captureTarget.drag) {
                    if (planeHit) {
                        captureWindow.panel.drag(captureTarget.id, panelX(captureWindow, x),
                                panelY(captureWindow, centerY(captureWindow), y));
                    }
                } else if (captureTarget.repeat && now >= nextRepeatMs) {
                    nextRepeatMs = now + REPEAT_MS;
                    captureWindow.panel.press(captureTarget.id, 0f, 0f);
                }
                break;
            case CAPTURE_BROWSER:
                if (planeHit) {
                    float px = browserPixelX(x);
                    float py = browserPixelY(y);
                    if (!touchMoved && Math.hypot(px - touchStartX, py - touchStartY) < 14) {
                        break;
                    }
                    if (Math.hypot(px - touchX, py - touchY) > 0.5) {
                        touchMoved = true;
                        touchX = px;
                        touchY = py;
                        browser.dispatchTouch(px, py, MotionEvent.ACTION_MOVE);
                    }
                }
                break;
            default:
                break;
        }
    }

    private void releasePress() {
        switch (capture) {
            case CAPTURE_PANEL:
                captureWindow.panel.release(captureTarget.id);
                break;
            case CAPTURE_RESIZE:
                settings.setWindowScalePercent(Math.round(windowScale * 100f));
                break;
            case CAPTURE_BROWSER:
                browser.dispatchTouch(touchX, touchY, MotionEvent.ACTION_UP);
                break;
            case CAPTURE_GAME:
                games.onPinchUp();
                break;
            default:
                break;
        }
        capture = CAPTURE_NONE;
    }

    private float browserPixelX(float x) {
        return (x / browserWidth() + 0.5f) * BrowserController.WIDTH;
    }

    private float browserPixelY(float y) {
        return (1f - (y - MAIN_BOTTOM) / browserHeight()) * BrowserController.HEIGHT;
    }

    // Drawing.

    /** @param pixelAngle size of one screen pixel at one metre */
    void draw(Quads quads, float[] eyeView, float[] headView, float[] proj, float pixelAngle) {
        quads.beginWorld(eyeView, proj, pixelAngle * workspace.distance);
        float s = workspace.scale;
        float pop = 0.96f + 0.04f * mainAlpha;
        if (screen == Screen.BROWSER) {
            float w = browserWidth();
            float h = browserHeight();
            workspace.model(0f, MAIN_BOTTOM + h * 0.5f, pop, model);
            if (browserTexture.id() != 0) {
                quads.texture(browserTexture.id(), model, w, h, 0.045f, mainAlpha, true);
            } else {
                quads.shape(model, w, h, 0.045f, 0f, Theme.PANEL, mainAlpha, 1f);
            }
            boolean resizing = capture == CAPTURE_RESIZE;
            workspace.model(w * 0.5f + GRIP_GAP, MAIN_BOTTOM + h + GRIP_GAP, 1f, model);
            float size = gripHover || resizing ? 0.062f : 0.046f;
            quads.shape(model, size, size, size * 0.5f, resizing ? 0f : 0.009f, 0xFFFFFFFF,
                    mainAlpha * (gripHover || resizing ? 1f : 0.6f), 1f);
        } else {
            Window main = mainWindow();
            if (main != null) {
                float cy = centerY(main);
                workspace.model(0f, cy, pop, model);
                quads.texture(main.texture.id(), model, main.width(), main.height(), 0f,
                        mainAlpha, false);
                if (main == board) {
                    float h = Drawing.HEIGHT * main.unit;
                    workspace.model(0f, cy + main.height() * 0.5f - h * 0.5f, pop, model);
                    quads.texture(strokes.id(), model, main.width(), h, 0f, mainAlpha, false);
                }
                highlight(quads, main, cy);
            }
        }
        if (dockAlpha > 0.01f) {
            workspace.model(0f, dockY(), 0.96f + 0.04f * dockAlpha, model);
            quads.texture(dock.texture.id(), model, dock.width(), dock.height(), 0f, dockAlpha,
                    false);
            highlight(quads, dock, dockY());
        }
        if (isFolded()) {
            workspace.model(0f, HANDLE_Y, 1f, model);
            quads.shape(model, 0.264f, handleHover ? 0.026f : 0.018f, 0.013f, 0f, 0xFFFFFFFF,
                    (1f - dockAlpha) * (handleHover ? 1f : 0.7f), 1f);
        }
        if (hudShown || messageShown) {
            Matrix.invertM(inverseHead, 0, headView, 0);
            if (hudShown) {
                chip(quads, hud, 0.78f, proj);
            }
            if (messageShown) {
                chip(quads, message, -0.80f, proj);
            }
        }
        if (cursorAlpha > 0.01f) {
            cursor(quads, s);
        }
    }

    private void highlight(Quads quads, Window window, float cy) {
        if (hover == null || hoverWindow != window || hover.plain) {
            return;
        }
        boolean held = capture == CAPTURE_PANEL && captureTarget == hover;
        float x = (hover.rect.centerX() - window.panel.width * 0.5f) * window.unit;
        float y = cy + (window.panel.height * 0.5f - hover.rect.centerY()) * window.unit;
        workspace.model(x, y, 1f, model);
        int color = hover.light ? 0xFF000000 : 0xFFFFFFFF;
        quads.shape(model, hover.rect.width() * window.unit, hover.rect.height() * window.unit,
                hover.radius * window.unit, 0f, color, held ? 0.26f : 0.11f, 1f);
    }

    /** A message that stays put in front of the eyes. */
    private void chip(Quads quads, Window window, float ndcY, float[] proj) {
        float depth = 2.2f;
        float k = 3.1f / proj[5];
        Matrix.translateM(model, 0, inverseHead, 0, 0f, ndcY * depth / proj[5], -depth);
        quads.texture(window.texture.id(), model, window.width() * k, window.height() * k, 0f,
                1f, false);
    }

    /** Used instead of the scene while there is nothing to show yet. */
    void drawStatus(Quads quads, String text, float aspect, int viewportHeight) {
        messageChip.setText(text);
        message.refresh();
        quads.beginScreen(aspect, viewportHeight);
        Matrix.setIdentityM(model, 0);
        float w = Math.min(1.7f * aspect, 1.5f);
        quads.texture(message.texture.id(), model, w,
                w * messageChip.height / messageChip.width, 0f, 1f, false);
    }

    private void cursor(Quads quads, float s) {
        float unit = workspace.distance / 3f / s;
        workspace.model(cursorX, cursorY, 1f, model);
        float size = (cursorPressed ? 0.024f : 0.046f - 0.016f * cursorStrength) * unit;
        quads.shape(model, size + 0.012f * unit, size + 0.012f * unit, 1f, 0f, 0x80000000,
                cursorAlpha, 1f);
        boolean solid = cursorPressed || cursorSource == Pointer.GAZE;
        if (solid) {
            size = 0.026f * unit;
        }
        quads.shape(model, size, size, 1f, solid ? 0f : 0.008f * unit, 0xFFFFFFFF, cursorAlpha,
                1f);
    }

    boolean cursorVisible() {
        return cursorAlpha > 0.05f && cursorSource == Pointer.HAND;
    }

    /** World position of the cursor, for the beam that leads to it. */
    void cursorPosition(float[] out3) {
        workspace.model(cursorX, cursorY, 1f, model);
        System.arraycopy(model, 12, out3, 0, 3);
    }
}
