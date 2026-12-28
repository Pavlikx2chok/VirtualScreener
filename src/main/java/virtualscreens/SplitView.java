package virtualscreens;

import arc.Core;
import arc.math.Mathf;
import arc.math.geom.Rect;
import arc.scene.event.Touchable;
import arc.scene.ui.layout.WidgetGroup;
import arc.util.Reflect;
import arc.util.Time;
import mindustry.Vars;
import mindustry.input.InputHandler;

/**
 * Moves the game's own view and HUD into the part of the screen that snapped cameras leave free, like a
 * split screen.
 *
 * <p>The camera position itself belongs to the game, which also moves it and sends it to servers. It is only
 * shifted while the world is drawn. The camera's matrix keeps the shift until the next frame, and it is what
 * turns the mouse position into a world position, so clicks and aiming match what is on screen.
 */
public class SplitView {
    static final String SETTING = "virtualscreens.splitView";
    private final VirtualScreenManager manager;
    private final Rect free = new Rect();

    /** Where the view's center is drawn, in pixels from the middle of the screen. Moves smoothly. */
    private float offsetX, offsetY;
    /** What was added to the camera position, in world units, and has to be taken off again. */
    private float shiftX, shiftY;
    private boolean hudMoved = false;
    /** Holds chat and console once the screen has been split. */
    private WidgetGroup chatGroup;

    public SplitView(VirtualScreenManager manager) {
        this.manager = manager;
    }

    /** Called right before the game updates its camera matrix and draws the world. */
    public void beforeDraw() {
        afterDraw();
        updateOffset();
        if (offsetX == 0f && offsetY == 0f) return;
        // To show the center further right, the camera has to look further left.
        shiftX = -offsetX * Core.camera.width / Core.graphics.getWidth();
        shiftY = -offsetY * Core.camera.height / Core.graphics.getHeight();
        Core.camera.position.add(shiftX, shiftY);
    }

    /** Called when the world is drawn. Gives the game its own position back, but leaves the matrix alone. */
    public void afterDraw() {
        if (shiftX == 0f && shiftY == 0f) return;
        Core.camera.position.sub(shiftX, shiftY);
        shiftX = shiftY = 0f;
    }

    public void reset() {
        offsetX = offsetY = 0f;
    }

    /** The area for the main view and the game's HUD: the whole screen unless cameras split it. */
    void findArea(Rect out) {
        if (Core.settings.getBool(SETTING, true) && Vars.state.isGame()) {
            manager.findFreeArea(out);
        } else {
            out.set(0f, 0f, Device.width(), Device.height());
        }
    }

    /** Lays the game's HUD out inside the free area. Called every frame, before the interface is updated. */
    public void updateHud() {
        WidgetGroup hud = Vars.ui.hudGroup;
        float screenW = Device.width(), screenH = Device.height();
        findArea(free);
        // The full-screen map is part of the HUD, but needs the whole screen.
        boolean split = (free.width < screenW || free.height < screenH) && !Vars.ui.minimapfrag.shown();
        if (!split && !hudMoved) return;

        hudMoved = split;
        hud.setFillParent(!split);
        if (!split) free.set(0f, 0f, screenW, screenH);
        hud.setBounds(free.x, free.y, free.width, free.height);
        if (chatGroup == null) chatGroup = wrapChat();
        chatGroup.setFillParent(!split);
        chatGroup.setBounds(free.x, free.y, free.width, free.height);
        chatGroup.setTransform(split);

        // Block menus are placed next to their block in screen positions, so their group stays on the whole screen.
        WidgetGroup popups = blockPopups();
        if (popups != null) {
            popups.setFillParent(!split);
            popups.setBounds(-free.x, -free.y, screenW, screenH);
        }
    }

    /**
     * Puts chat and console, which are not part of the HUD, in a group of their own. They draw at fixed screen
     * positions, so moving them takes a group that transforms its drawing.
     */
    private static WidgetGroup wrapChat() {
        WidgetGroup group = new WidgetGroup();
        group.touchable = Touchable.childrenOnly;
        Core.scene.root.addChildBefore(Vars.ui.chatfrag, group);
        group.addChild(Vars.ui.chatfrag);
        group.addChild(Vars.ui.consolefrag);
        return group;
    }

    /** The group that holds block inventories and settings. It is a private field in the game. */
    private static WidgetGroup blockPopups() {
        try {
            return Reflect.get(InputHandler.class, Vars.control.input, "group");
        } catch (RuntimeException e) {
            return null;
        }
    }

    private void updateOffset() {
        float targetX = 0f, targetY = 0f;
        // Cutscenes frame their own shot, and pixelation needs the camera at whole pixels.
        if (!Vars.renderer.isCutscene() && !Vars.renderer.pixelate) {
            findArea(free);
            // In a direction that is not split, the view stays on the whole screen, as in the game itself.
            if (free.width < Device.width()) {
                targetX = Core.scene.marginLeft + free.x + free.width / 2f - Core.graphics.getWidth() / 2f;
            }
            if (free.height < Device.height()) {
                targetY = Core.scene.marginBottom + free.y + free.height / 2f - Core.graphics.getHeight() / 2f;
            }
        }
        offsetX = approach(offsetX, targetX);
        offsetY = approach(offsetY, targetY);
    }

    private static float approach(float value, float target) {
        // Ends exactly on the target, so nothing is shifted once no camera is snapped.
        return Math.abs(value - target) < 0.5f ? target : Mathf.lerp(value, target, Math.min(1f, Time.delta * 0.2f));
    }
}
