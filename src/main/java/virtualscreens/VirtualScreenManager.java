package virtualscreens;

import arc.Core;
import arc.math.geom.Rect;
import arc.scene.event.Touchable;
import arc.scene.ui.layout.WidgetGroup;
import arc.struct.Seq;
import arc.util.Log;
import arc.util.Time;
import mindustry.Vars;

/**
 * Manages active virtual camera windows, refresh throttling, recursion guards,
 * and graceful error disabling so other mods (Foo's Client, Scheme Size) never crash.
 */
public class VirtualScreenManager {
    public static final int MAX_SCREENS = 4;
    /** Smaller free areas than this part of the screen are not used. */
    private static final float MIN_FREE = 0.15f;

    /** Strict global recursion guard for virtual render passes. */
    public static boolean isRenderingVirtual = false;

    private static boolean renderErrorLogged = false;
    private static boolean renderingDisabled = false;

    private final Seq<VirtualScreenWindow> windows = new Seq<>();
    private WidgetGroup layer;
    private boolean screensVisible = true;
    private boolean popoutsWereOn = false;
    /** The last freeze hint shown, so it is not repeated for every camera. */
    private String freezeHint = "";
    private long lastFrameNanos = 0L;
    /** Camera refreshes that are due. Grows with time and drops by one per refresh. */
    private float refreshesDue = 0f;
    private int nextRefresh = 0;

    public static void reportRenderError(Throwable t) {
        if (!renderErrorLogged) {
            renderErrorLogged = true;
            renderingDisabled = true;
            Log.err("[VirtualScreener] Rendering error detected; disabling virtual camera passes to prevent crashes.", t);
            // Posted, because this is called while a camera view is still being drawn.
            Core.app.post(() -> Vars.ui.showInfoToast(Core.bundle.get("virtualscreens.renderError"), 6f));
        }
    }

    /** Whether a drawing error has stopped all cameras. */
    static boolean isStopped() {
        return renderingDisabled;
    }

    /** Starts the cameras again after a drawing error. If it happens again, they stop again. */
    static void retry() {
        renderErrorLogged = false;
        renderingDisabled = false;
    }

    public Seq<VirtualScreenWindow> getWindows() {
        return windows;
    }

    public boolean isScreensVisible() {
        return screensVisible;
    }

    public void spawnWindow() {
        if (Vars.ui == null || Vars.ui.hudGroup == null || Vars.state == null || !Vars.state.isGame()) {
            return;
        }
        if (windows.size >= MAX_SCREENS) {
            Vars.ui.showInfoToast(Core.bundle.format("virtualscreens.max", MAX_SCREENS), 2f);
            return;
        }
        float x = Core.camera != null ? Core.camera.position.x : 0f;
        float y = Core.camera != null ? Core.camera.position.y : 0f;
        // Adding a camera while hidden would look like nothing happened, so show them all.
        if (!screensVisible) {
            toggleVisibility();
        }
        VirtualScreenWindow win = new VirtualScreenWindow(freeId(), this, x, y);
        windows.add(win);
        getLayer().addChild(win);
        win.toFront();
        if (popoutsEnabled()) win.popOut();
    }

    /** The lowest camera number not in use, so closing and adding cameras keeps them at 1 to 4. */
    private int freeId() {
        int id = 0;
        while (isUsed(id)) id++;
        return id;
    }

    boolean isUsed(int id) {
        return windows.contains(win -> win.getScreenId() == id);
    }

    public void removeWindow(VirtualScreenWindow win) {
        if (win == null) return;
        win.remove();
        win.dispose();
        windows.remove(win, true);
        if (windows.isEmpty()) {
            screensVisible = true;
        }
    }

    public void toggleVisibility() {
        if (windows.isEmpty()) return;
        screensVisible = !screensVisible;
        for (VirtualScreenWindow win : windows) {
            win.setMinimized(!screensVisible);
        }
    }

    public void clearAll() {
        for (VirtualScreenWindow win : windows) {
            win.remove();
            win.dispose();
        }
        windows.clear();
        screensVisible = true;
        retry();
    }

    /**
     * Called on the update trigger, before the game draws. Reading a camera image waits for all drawing
     * queued so far, so doing it here avoids waiting for the frame the game is about to draw.
     */
    public void onUpdate() {
        if (renderingDisabled || !screensVisible) return;
        for (VirtualScreenWindow win : windows) {
            win.sendPopoutFrame();
        }
    }

    /** Called on postDraw trigger. */
    public void onPostDraw() {
        if (isRenderingVirtual || !screensVisible || windows.isEmpty()) {
            return;
        }
        if (Vars.state == null || !Vars.state.isGame()) {
            return;
        }

        applyPopoutSetting();

        float delta = Time.delta / 60f;
        for (VirtualScreenWindow win : windows) {
            win.updateState(delta);
            if (win.isPinned()) {
                win.toFront();
            }
        }

        // Windows stay usable while stopped, only their views do not.
        if (!renderingDisabled) refreshCameras();
    }

    /** The layer for camera windows. It covers the whole screen, while the game's HUD may be moved. */
    WidgetGroup getLayer() {
        if (layer == null) {
            layer = new WidgetGroup();
            layer.setFillParent(true);
            layer.touchable = Touchable.childrenOnly;
            layer.visible(() -> Vars.ui.hudGroup.visible);
            Core.scene.root.addChildAfter(Vars.ui.hudGroup, layer);
        }
        return layer;
    }

    /** The part of the screen that cameras at its edges leave free. Ones in corners do not count. */
    void findFreeArea(Rect out) {
        float left = 0f, bottom = 0f, right = Device.width(), top = Device.height();
        if (screensVisible) {
            for (VirtualScreenWindow win : windows) {
                VirtualScreenWindow.Edge edge = win.getSnapEdge();
                if (edge == null) continue;
                switch (edge) {
                    case left -> left = Math.max(left, win.x + win.getWidth());
                    case right -> right = Math.min(right, win.x);
                    case top -> top = Math.min(top, win.y);
                    case bottom -> bottom = Math.max(bottom, win.y + win.getHeight());
                    default -> {
                    }
                }
            }
        }
        // With too little left in one direction, act as if nothing was covered there.
        if (right - left < Device.width() * MIN_FREE) {
            left = 0f;
            right = Device.width();
        }
        if (top - bottom < Device.height() * MIN_FREE) {
            bottom = 0f;
            top = Device.height();
        }
        out.set(left, bottom, right - left, top - bottom);
    }

    /** Whether cameras open in their own desktop windows. */
    public static boolean popoutsEnabled() {
        return Core.settings.getBool("virtualscreens.popout", false) && popoutsSupported();
    }

    /** Android has no Swing, so there the popout class must not even be loaded. */
    static boolean popoutsSupported() {
        return !Device.isTouch() && ExperimentalPopout.isSupported();
    }

    /** Android devices are weaker and run on a battery. */
    static int defaultFps() {
        return Device.isTouch() ? 20 : 30;
    }

    /** Tells the player when a game setting will freeze cameras once a desktop window is clicked. */
    void showFreezeHint() {
        // Like the game itself, which never pauses multiplayer.
        boolean pauses = Core.settings.getBool("backgroundpause", true) && !Vars.net.active();
        boolean fullscreen = Core.settings.getBool("fullscreen", false);
        if (!pauses && !fullscreen) return;
        String hint = pauses && fullscreen ? "virtualscreens.freezeHint.both"
                : pauses ? "virtualscreens.freezeHint.pause" : "virtualscreens.freezeHint.fullscreen";
        if (hint.equals(freezeHint)) return;
        freezeHint = hint;
        Vars.ui.showInfoToast(Core.bundle.get(hint), 8f);
    }

    /** Moves every camera out of or back into the game when the setting is changed. */
    private void applyPopoutSetting() {
        boolean on = popoutsEnabled();
        if (on == popoutsWereOn) return;
        popoutsWereOn = on;
        for (VirtualScreenWindow win : windows) {
            if (on) win.popOut();
            else win.popIn();
        }
    }

    /**
     * Refreshes cameras in turn at the chosen rate. Spreading them over frames avoids the stutter
     * of drawing every camera in the same one.
     */
    private void refreshCameras() {
        int targetFps = Math.max(5, Math.min(60, Core.settings.getInt("virtualscreens.fps", defaultFps())));
        long now = Time.nanos();
        float seconds = (now - lastFrameNanos) / 1_000_000_000f;
        lastFrameNanos = now;
        // After a long pause, refresh each camera once instead of catching up. The fraction above that is
        // kept, as dropping it would make a single camera slower than the chosen rate.
        refreshesDue = Math.min(refreshesDue + seconds * targetFps * windows.size, windows.size + 0.99f);

        while (refreshesDue >= 1f && !renderingDisabled) {
            refreshesDue -= 1f;
            nextRefresh = (nextRefresh + 1) % windows.size;
            windows.get(nextRefresh).renderVirtualFrame();
        }
    }
}
