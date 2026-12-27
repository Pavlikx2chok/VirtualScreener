package virtualscreens;

import arc.Core;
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

    /** Strict global recursion guard for virtual render passes. */
    public static boolean isRenderingVirtual = false;

    private static boolean renderErrorLogged = false;
    private static boolean renderingDisabled = false;

    private final Seq<VirtualScreenWindow> windows = new Seq<>();
    private final ExperimentalPopout popout = new ExperimentalPopout();
    private boolean screensVisible = true;
    private long lastRenderNanos = 0L;
    private int nextId = 0;

    public static void reportRenderError(Throwable t) {
        if (!renderErrorLogged) {
            renderErrorLogged = true;
            renderingDisabled = true;
            Log.err("[VirtualScreener] Rendering error detected; disabling virtual camera passes to prevent crashes.", t);
        }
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
            Vars.ui.showInfoToast("Max " + MAX_SCREENS + " virtual screens reached.", 2f);
            return;
        }
        float x = Core.camera != null ? Core.camera.position.x : 0f;
        float y = Core.camera != null ? Core.camera.position.y : 0f;
        // Adding a camera while hidden would look like nothing happened, so show them all.
        if (!screensVisible) {
            toggleVisibility();
        }
        VirtualScreenWindow win = new VirtualScreenWindow(nextId++, this, x, y);
        windows.add(win);
        Vars.ui.hudGroup.addChild(win);
        win.toFront();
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
            win.visible = screensVisible;
            if (!screensVisible) {
                win.releaseScrollFocus();
            }
        }
    }

    public void clearAll() {
        for (VirtualScreenWindow win : windows) {
            win.remove();
            win.dispose();
        }
        windows.clear();
        screensVisible = true;
        popout.close();
        nextId = 0;
        renderErrorLogged = false;
        renderingDisabled = false;
    }

    /** Called on postDraw trigger. */
    public void onPostDraw() {
        if (renderingDisabled || isRenderingVirtual || !screensVisible || windows.isEmpty()) {
            if (popout.isOpen() && (!Core.settings.getBool("virtualscreens.popout", false) || windows.isEmpty())) {
                popout.close();
            }
            return;
        }
        if (Vars.state == null || !Vars.state.isGame()) {
            return;
        }

        float delta = Time.delta / 60f;
        for (VirtualScreenWindow win : windows) {
            win.updateState(delta);
            if (win.isPinned()) {
                win.toFront();
            }
        }

        int targetFps = Math.max(5, Math.min(60, Core.settings.getInt("virtualscreens.fps", 30)));
        long intervalNanos = 1_000_000_000L / targetFps;
        long now = Time.nanos();
        if (now - lastRenderNanos < intervalNanos) {
            return;
        }
        lastRenderNanos = now;

        for (VirtualScreenWindow win : windows) {
            win.renderVirtualFrame();
        }

        // Optional experimental OS window popout showing screen 0.
        if (Core.settings.getBool("virtualscreens.popout", false)) {
            popout.update(windows.first());
        } else if (popout.isOpen()) {
            popout.close();
        }
    }
}
