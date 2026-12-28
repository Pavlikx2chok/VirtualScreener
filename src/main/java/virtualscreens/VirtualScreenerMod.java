package virtualscreens;

import arc.Core;
import arc.Events;
import arc.func.Boolc;
import arc.graphics.Color;
import arc.input.KeyBind;
import arc.input.KeyCode;
import arc.math.Mathf;
import arc.math.geom.Rect;
import arc.math.geom.Vec2;
import arc.scene.Element;
import arc.scene.event.InputEvent;
import arc.scene.event.InputListener;
import arc.scene.event.Touchable;
import arc.scene.ui.Button;
import arc.scene.ui.Dialog;
import arc.scene.ui.Image;
import arc.scene.ui.ImageButton;
import arc.scene.ui.Label;
import arc.scene.ui.Tooltip;
import arc.scene.ui.layout.Scl;
import arc.scene.ui.layout.Table;
import arc.util.Align;
import arc.util.Log;
import mindustry.Vars;
import mindustry.game.EventType;
import mindustry.gen.Icon;
import mindustry.graphics.Pal;
import mindustry.mod.Mod;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.SettingsMenuDialog;

/**
 * VirtualScreener: Client-side PiP virtual camera windows for Mindustry v8 (v160.9).
 * Strictly client-side (hidden: true, no custom Content, no network packets).
 */
public class VirtualScreenerMod extends Mod {
    public static final VirtualScreenManager manager = new VirtualScreenManager();
    /** "Cheating pre-cautions": while on (the default), player following and tile inspection are removed. */
    static final String PRECAUTIONS_SETTING = "virtualscreens.precautions";
    /** Whether joining or hosting multiplayer turns the pre-cautions back on. */
    static final String PRECAUTIONS_RESET_SETTING = "virtualscreens.precautionsOnMultiplayer";

    private static final String PHONE_NOTICE_SETTING = "virtualscreens.phoneNoticeShown";

    private final SplitView splitView = new SplitView(manager);
    private boolean wasOnline = false;

    private static KeyBind toggleScreensKey;
    private static KeyBind spawnScreenKey;

    private Table hudControlTable;
    /** Where the player left the bar. */
    private float barX, barY;
    private final Rect barArea = new Rect();

    @Override
    public void init() {
        registerKeyBinds();
        // First, because everything after this uses the sizes and colors.
        UiTheme.refresh();
        registerSettings();
        attachHudControls();

        Events.run(EventType.Trigger.preDraw, splitView::beforeDraw);
        Events.run(EventType.Trigger.postDraw, manager::onPostDraw);
        // Last, because drawing camera views also restores the shifted matrix.
        Events.run(EventType.Trigger.postDraw, splitView::afterDraw);
        Events.run(EventType.Trigger.update, UiTheme::refresh);
        Events.run(EventType.Trigger.update, manager::onUpdate);
        Events.run(EventType.Trigger.update, splitView::updateHud);
        Events.run(EventType.Trigger.update, this::handleHotkeys);
        Events.run(EventType.Trigger.update, this::checkMultiplayerStart);
        // Also covers switching straight from one server to another.
        Events.on(EventType.ClientServerConnectEvent.class, e -> applyMultiplayerPrecautions());
        Events.on(EventType.ResetEvent.class, e -> {
            manager.clearAll();
            splitView.reset();
        });
        // An open desktop window would keep the game process running after it quits.
        Events.on(EventType.DisposeEvent.class, e -> manager.clearAll());

        // The menu has to be there first for the dialog to stay on top.
        Events.on(EventType.ClientLoadEvent.class, e -> showPhoneNotice());

        Log.info("[VirtualScreener] Initialized (client-side).");
    }

    /** Tells players on a phone, once, that the mod is made for larger screens. */
    private static void showPhoneNotice() {
        if (!Device.isPhone() || Core.settings.getBool(PHONE_NOTICE_SETTING, false)) return;
        Core.settings.put(PHONE_NOTICE_SETTING, true);
        Vars.ui.showInfoText("@virtualscreens.phone.title", "@virtualscreens.phone.text");
    }

    /** The defaults are keys that neither the game nor Foo's Client uses. */
    private void registerKeyBinds() {
        toggleScreensKey = KeyBind.add("virtualscreens_toggle", KeyCode.f2, "virtualscreener");
        spawnScreenKey = KeyBind.add("virtualscreens_spawn", KeyCode.f4, "virtualscreener");
    }

    private void handleHotkeys() {
        if (Vars.state == null || !Vars.state.isGame()) return;
        // Dialogs are included so that choosing a key in the settings does not also use it.
        if (Core.scene != null && (Core.scene.hasField() || Core.scene.hasDialog())) return;
        if (Vars.ui != null && (Vars.ui.settings.isShown() || Vars.ui.controls.isShown())) return;

        if (toggleScreensKey != null && Core.input.keyTap(toggleScreensKey)) {
            if (manager.getWindows().isEmpty()) {
                manager.spawnWindow();
            } else {
                manager.toggleVisibility();
            }
        }
        if (spawnScreenKey != null && Core.input.keyTap(spawnScreenKey)) {
            manager.spawnWindow();
        }
    }

    private void registerSettings() {
        if (Vars.ui == null || Vars.ui.settings == null) return;
        Vars.ui.settings.addCategory("Virtual Screener", table -> {
            table.pref(new SectionTitle("virtualscreens.section.display"));
            table.sliderPref("virtualscreens.fps", VirtualScreenManager.defaultFps(), 5, 60, 5, i -> i + " FPS");
            table.sliderPref("virtualscreens.opacity", 85, 20, 100, 5, i -> i + "%");
            table.sliderPref(VirtualScreenWindow.SNAP_SETTING, VirtualScreenWindow.SNAP_DEFAULT,
                    VirtualScreenWindow.SNAP_MIN, VirtualScreenWindow.SNAP_MAX, 5, i -> i + "%");

            table.sliderPref(VirtualScreenWindow.CORNER_SETTING, VirtualScreenWindow.SNAP_DEFAULT,
                    VirtualScreenWindow.SNAP_MIN, VirtualScreenWindow.SNAP_MAX, 5, i -> i + "%");
            addCheck(table, SplitView.SETTING, true, null);

            // With a keyboard on Android, the keys can still be changed in the game's controls settings.
            if (!Device.isTouch()) {
                table.pref(new SectionTitle("virtualscreens.section.keys"));
                table.pref(new KeySetting(spawnScreenKey));
                table.pref(new KeySetting(toggleScreensKey));
            }

            table.pref(new SectionTitle("virtualscreens.section.style"));
            StyleSettings.addTo(table);

            table.pref(new SectionTitle("virtualscreens.section.precautions"));
            addCheck(table, PRECAUTIONS_SETTING, true, this::onPrecautionsToggled);
            addCheck(table, PRECAUTIONS_RESET_SETTING, true, null);

            // The only experiment needs a desktop.
            if (Device.isTouch()) return;
            table.pref(new SectionTitle("virtualscreens.section.experimental"));
            addCheck(table, "virtualscreens.popout", false, null);
        });
    }

    /** Keeps the pre-cautions on until the player has accepted the warning. */
    private void onPrecautionsToggled(boolean enabled) {
        if (enabled) return;
        Core.settings.put(PRECAUTIONS_SETTING, true);
        Vars.ui.showConfirm("@virtualscreens.precautions.warning.title", "@virtualscreens.precautions.warning.text",
                () -> Core.settings.put(PRECAUTIONS_SETTING, false));
    }

    /** Turns the pre-cautions back on when a multiplayer session starts, unless the player opted out. */
    private void applyMultiplayerPrecautions() {
        if (Core.settings.getBool(PRECAUTIONS_RESET_SETTING, true)) {
            Core.settings.put(PRECAUTIONS_SETTING, true);
        }
    }

    private void checkMultiplayerStart() {
        boolean online = Vars.net != null && Vars.net.active();
        if (online && !wasOnline) {
            applyMultiplayerPrecautions();
        }
        wasOnline = online;
    }

    /** Like the game's checkPref, but with a description that stays on screen. */
    private static void addCheck(SettingsMenuDialog.SettingsTable table, String name, boolean def, Boolc changed) {
        Core.settings.defaults(name, def);
        table.pref(new CheckSetting(name, def, changed));
    }

    /** The game shows descriptions on a single line, which runs off the screen when they are long. */
    private static class CheckSetting extends SettingsMenuDialog.SettingsTable.CheckSetting {
        CheckSetting(String name, boolean def, Boolc changed) {
            super(name, def, changed);
        }

        @Override
        public void addDesc(Element element) {
            if (description != null) element.addListener(new DescriptionTooltip(description));
        }
    }

    /** Looks like the game's description tooltip, but wraps its text and stays inside the screen. */
    private static class DescriptionTooltip extends Tooltip {
        private static final float MAX_WIDTH = 500f;

        DescriptionTooltip(String text) {
            super(t -> {
                t.background(Styles.black8).margin(4f);
                Label label = new Label(text);
                float limit = Math.min(Scl.scl(MAX_WIDTH), Core.graphics.getWidth() - Scl.scl(20f));
                float width = Math.min(label.getPrefWidth(), limit);
                label.setWrap(true);
                // One extra unit, so rounding never wraps a text that fits.
                t.add(label).width(width / Scl.scl() + 1f).color(Color.lightGray);
            });
            allowMobile = true;
        }

        @Override
        protected void setContainerPosition(Element element, float x, float y) {
            targetActor = element;
            container.pack();
            Vec2 pos = element.localToStageCoordinates(new Vec2(0f, 0f));
            float left = Mathf.clamp(pos.x, 0f, Math.max(0f, Core.graphics.getWidth() - container.getWidth()));
            // Below the setting, or above it when there is no room.
            float bottom = pos.y - container.getHeight();
            if (bottom < 0f) bottom = pos.y + element.getHeight();
            container.setPosition(left, bottom);
            container.setOrigin(0f, element.getHeight());
        }
    }

    /** Changes the same key as the game's controls settings, which save it. */
    private static class KeySetting extends SettingsMenuDialog.SettingsTable.Setting {
        private final KeyBind bind;

        KeySetting(KeyBind bind) {
            super(null);
            this.bind = bind;
        }

        @Override
        public void add(SettingsMenuDialog.SettingsTable table) {
            Table row = new Table();
            row.add(name(bind)).left().growX();
            row.label(() -> bind.value.key.getName()).color(Pal.accent).padLeft(12f).padRight(12f);
            row.button("@settings.rebind", Styles.grayt, () -> showRebind(bind)).size(110f, 40f);
            row.button("@settings.resetKey", Styles.grayt, bind::resetToDefault)
                    .disabled(b -> bind.isDefault()).size(110f, 40f).padLeft(4f);
            table.add(row).width(Math.min(Core.graphics.getWidth() / 1.2f / Scl.scl(), 500f)).left().padTop(4f).row();
        }

        private static String name(KeyBind bind) {
            return Core.bundle.get("keybind." + bind.name + ".name");
        }

        private static void showRebind(KeyBind bind) {
            Dialog dialog = new Dialog(name(bind));
            dialog.title.setAlignment(Align.center);
            dialog.cont.add("@virtualscreens.pressKey").pad(40f);
            dialog.buttons.button("@back", Icon.left, dialog::hide).size(210f, 64f);
            dialog.buttons.button("@settings.unbindKey", Icon.cancel, () -> {
                bind.unset();
                bind.save();
                dialog.hide();
            }).size(210f, 64f);
            dialog.keyDown(key -> {
                if (key != KeyCode.escape && key != KeyCode.back) {
                    bind.value = new KeyBind.Axis(key);
                    bind.save();
                }
                dialog.hide();
            });
            dialog.show();
        }
    }

    /** A heading row in the settings list. Its text comes from the mod bundle. */
    private static class SectionTitle extends SettingsMenuDialog.SettingsTable.Setting {
        SectionTitle(String name) {
            super(name);
        }

        @Override
        public void add(SettingsMenuDialog.SettingsTable table) {
            table.add(title).color(Pal.accent).left().padTop(18f).row();
            table.image().color(Pal.accent).height(3f).growX().padBottom(6f).row();
        }
    }

    private void attachHudControls() {
        if (Vars.ui == null || Vars.ui.hudGroup == null) return;

        hudControlTable = new Table(CameraUi.BAR);
        hudControlTable.touchable = Touchable.enabled;

        // Dots that mark the bar as draggable.
        Table grip = new Table();
        grip.touchable = Touchable.disabled;
        for (int i = 0; i < 6; i++) {
            Image dot = grip.image().size(3f).pad(1.5f).get();
            dot.update(() -> dot.setColor(UiTheme.TEXT));
            if (i % 2 == 1) grip.row();
        }

        ImageButton addBtn = CameraUi.iconButton(Icon.addSmall, () -> Core.bundle.get("virtualscreens.add"), manager::spawnWindow);
        addBtn.update(() -> addBtn.setDisabled(manager.getWindows().size >= VirtualScreenManager.MAX_SCREENS));

        // Open eye while cameras are shown, crossed-out and highlighted while hidden.
        ImageButton visBtn = CameraUi.iconButton(Icon.eyeSmall,
                () -> Core.bundle.get(manager.isScreensVisible() ? "virtualscreens.hide" : "virtualscreens.show"), manager::toggleVisibility);
        visBtn.update(() -> {
            boolean hidden = !manager.isScreensVisible();
            visBtn.setChecked(hidden);
            visBtn.getStyle().imageUp = hidden ? Icon.eyeOffSmall : Icon.eyeSmall;
            visBtn.setDisabled(manager.getWindows().isEmpty());
        });

        Label count = new Label("0/" + VirtualScreenManager.MAX_SCREENS);
        count.touchable = Touchable.disabled;
        count.update(() -> {
            count.setText(manager.getWindows().size + "/" + VirtualScreenManager.MAX_SCREENS);
            count.setColor(UiTheme.TEXT);
        });

        Runnable layoutBar = () -> {
            hudControlTable.clearChildren();
            hudControlTable.margin(UiTheme.tags ? 5f : 3f);
            CameraUi.sizeIcon(addBtn);
            CameraUi.sizeIcon(visBtn);
            hudControlTable.add(grip).padLeft(5f).padRight(6f);
            if (UiTheme.tags) hudControlTable.add(new CameraDots()).size(60f, 14f).padRight(4f);
            else hudControlTable.add(count).padRight(4f);
            hudControlTable.add(addBtn).size(UiTheme.button);
            hudControlTable.add(visBtn).size(UiTheme.button);
            hudControlTable.pack();
        };
        layoutBar.run();
        int[] themeRevision = {UiTheme.revision};

        // The left edge at mid-height is free of the game's own HUD.
        float defaultX = 0f;
        float defaultY = Device.height() * 0.5f;
        barX = Core.settings.getFloat("virtualscreens.barX", defaultX);
        barY = Core.settings.getFloat("virtualscreens.barY", defaultY);
        placeBar();

        // Allow dragging the bar by its grip or background (excluding the buttons).
        hudControlTable.addListener(new InputListener() {
            float offsetX, offsetY;
            boolean dragging = false;

            @Override
            public boolean touchDown(InputEvent event, float x, float y, int pointer, KeyCode button) {
                if (button != KeyCode.mouseLeft) return false;
                if (isInsideButton(event.targetActor)) return false;
                if (dragging && pointer != 0) return false;
                offsetX = event.stageX - hudControlTable.x;
                offsetY = event.stageY - hudControlTable.y;
                dragging = true;
                hudControlTable.toFront();
                return true;
            }

            @Override
            public void touchDragged(InputEvent event, float x, float y, int pointer) {
                if (!dragging) return;
                barX = event.stageX - offsetX;
                barY = event.stageY - offsetY;
                placeBar();
                // Forget how far the mouse went past the edge.
                barX = hudControlTable.x;
                barY = hudControlTable.y;
            }

            @Override
            public void touchUp(InputEvent event, float x, float y, int pointer, KeyCode button) {
                if (dragging) {
                    dragging = false;
                    Core.settings.put("virtualscreens.barX", barX);
                    Core.settings.put("virtualscreens.barY", barY);
                }
            }
        });

        // Follow the game's HUD, and stay on screen when the game window is resized.
        hudControlTable.update(() -> {
            if (themeRevision[0] != UiTheme.revision) {
                themeRevision[0] = UiTheme.revision;
                layoutBar.run();
            }
            // Stay reachable when a snapped camera covers this part of the screen.
            if (hudControlTable.parent != null && hudControlTable.parent.getChildren().peek() != hudControlTable) {
                hudControlTable.toFront();
            }
            placeBar();
        });

        // Attach cleanly without touching or clearing any existing HUD tables.
        manager.getLayer().addChild(hudControlTable);
    }

    /** One dot per camera, lit while that camera is open. */
    private static class CameraDots extends Element {
        CameraDots() {
            touchable = Touchable.disabled;
        }

        @Override
        public void draw() {
            float step = width / VirtualScreenManager.MAX_SCREENS;
            for (int i = 0; i < VirtualScreenManager.MAX_SCREENS; i++) {
                CameraUi.drawDot(x + step * (i + 0.5f), y + height / 2f, Scl.scl(4f),
                        manager.isUsed(i) ? UiTheme.cameraColor(i) : UiTheme.BORDER, parentAlpha * color.a);
            }
        }
    }

    /** Puts the bar where the player left it, or as near to that as the game's part of the screen allows. */
    private void placeBar() {
        splitView.findArea(barArea);
        hudControlTable.setPosition(
                Mathf.clamp(barX, barArea.x, Math.max(barArea.x, barArea.x + barArea.width - hudControlTable.getWidth())),
                Mathf.clamp(barY, barArea.y, Math.max(barArea.y, barArea.y + barArea.height - hudControlTable.getHeight()))
        );
    }

    private boolean isInsideButton(Element actor) {
        Element cur = actor;
        while (cur != null && cur != hudControlTable) {
            if (cur instanceof Button) return true;
            cur = cur.parent;
        }
        return false;
    }
}
