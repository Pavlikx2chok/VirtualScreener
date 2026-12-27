package virtualscreens;

import arc.Core;
import arc.Events;
import arc.graphics.Color;
import arc.input.KeyBind;
import arc.input.KeyCode;
import arc.math.Mathf;
import arc.scene.Element;
import arc.scene.event.InputEvent;
import arc.scene.event.InputListener;
import arc.scene.event.Touchable;
import arc.scene.ui.Label;
import arc.scene.ui.TextButton;
import arc.scene.ui.layout.Table;
import arc.util.Log;
import mindustry.Vars;
import mindustry.game.EventType;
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
    /** Player following and tile inspection. Off unless the player opts in. */
    static final String ASSIST_SETTING = "virtualscreens.assist";

    private static KeyBind toggleScreensKey;
    private static KeyBind spawnScreenKey;

    private Table hudControlTable;

    @Override
    public void init() {
        registerKeyBinds();
        registerSettings();
        attachHudControls();

        Events.run(EventType.Trigger.postDraw, manager::onPostDraw);
        Events.run(EventType.Trigger.update, this::handleHotkeys);
        Events.on(EventType.ResetEvent.class, e -> manager.clearAll());

        Log.info("[VirtualScreener] Initialized (client-side).");
    }

    private void registerKeyBinds() {
        toggleScreensKey = KeyBind.add("virtualscreens_toggle", KeyCode.f8, "virtualscreener");
        spawnScreenKey = KeyBind.add("virtualscreens_spawn", KeyCode.f9, "virtualscreener");
    }

    private void handleHotkeys() {
        if (Vars.state == null || !Vars.state.isGame()) return;
        if (Core.scene != null && Core.scene.hasField()) return;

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
            table.sliderPref("virtualscreens.fps", 30, 5, 60, 5, i -> i + " FPS");
            table.sliderPref("virtualscreens.opacity", 85, 20, 100, 5, i -> i + "%");
            table.sliderPref("virtualscreens.splitRatio", 40, 25, 60, 5, i -> i + "%");

            table.pref(new SectionTitle("virtualscreens.section.assist"));
            table.checkPref(ASSIST_SETTING, false, this::onAssistToggled);

            table.pref(new SectionTitle("virtualscreens.section.experimental"));
            table.checkPref("virtualscreens.popout", false);
        });
    }

    /** Keeps the setting off until the player has accepted the warning. */
    private void onAssistToggled(boolean enabled) {
        if (!enabled) return;
        Core.settings.put(ASSIST_SETTING, false);
        Vars.ui.showConfirm("@virtualscreens.assist.warning.title", "@virtualscreens.assist.warning.text",
                () -> Core.settings.put(ASSIST_SETTING, true));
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

        hudControlTable = new Table(Styles.black6);
        hudControlTable.touchable = Touchable.enabled;
        hudControlTable.margin(4f);

        Label grip = new Label("::", Styles.outlineLabel);
        grip.setColor(Color.lightGray);
        grip.setFontScale(0.85f);
        grip.touchable = Touchable.disabled;

        TextButton addBtn = new TextButton("+Cam", Styles.flatBordert);
        addBtn.getLabel().setFontScale(0.80f);
        addBtn.getLabelCell().padLeft(5f).padRight(5f);
        addBtn.clicked(manager::spawnWindow);

        TextButton visBtn = new TextButton("Eye", Styles.flatBordert);
        visBtn.getLabel().setFontScale(0.80f);
        visBtn.getLabelCell().padLeft(5f).padRight(5f);
        visBtn.clicked(manager::toggleVisibility);

        hudControlTable.add(grip).padLeft(3f).padRight(5f);
        hudControlTable.add(addBtn).height(28f).minWidth(54f).padRight(3f);
        hudControlTable.add(visBtn).height(28f).minWidth(44f);
        hudControlTable.pack();

        float defaultX = 180f;
        float defaultY = Math.max(8f, Core.graphics.getHeight() - hudControlTable.getHeight() - 8f);
        float savedX = Core.settings.getFloat("virtualscreens.barX", defaultX);
        float savedY = Core.settings.getFloat("virtualscreens.barY", defaultY);
        hudControlTable.setPosition(
                Mathf.clamp(savedX, 0f, Math.max(0f, Core.graphics.getWidth() - hudControlTable.getWidth())),
                Mathf.clamp(savedY, 0f, Math.max(0f, Core.graphics.getHeight() - hudControlTable.getHeight()))
        );

        // Allow dragging the bar by its grip or background (excluding the buttons).
        hudControlTable.addListener(new InputListener() {
            float offsetX, offsetY;
            boolean dragging = false;

            @Override
            public boolean touchDown(InputEvent event, float x, float y, int pointer, KeyCode button) {
                if (button != KeyCode.mouseLeft) return false;
                if (isInsideButton(event.targetActor)) return false;
                offsetX = event.stageX - hudControlTable.x;
                offsetY = event.stageY - hudControlTable.y;
                dragging = true;
                hudControlTable.toFront();
                return true;
            }

            @Override
            public void touchDragged(InputEvent event, float x, float y, int pointer) {
                if (!dragging) return;
                hudControlTable.setPosition(
                        Mathf.clamp(event.stageX - offsetX, 0f, Math.max(0f, Core.graphics.getWidth() - hudControlTable.getWidth())),
                        Mathf.clamp(event.stageY - offsetY, 0f, Math.max(0f, Core.graphics.getHeight() - hudControlTable.getHeight()))
                );
            }

            @Override
            public void touchUp(InputEvent event, float x, float y, int pointer, KeyCode button) {
                if (dragging) {
                    dragging = false;
                    Core.settings.put("virtualscreens.barX", hudControlTable.x);
                    Core.settings.put("virtualscreens.barY", hudControlTable.y);
                }
            }
        });

        // Keep bar clamped inside the viewport if the game window is resized.
        hudControlTable.update(() -> {
            float clampedX = Mathf.clamp(hudControlTable.x, 0f, Math.max(0f, Core.graphics.getWidth() - hudControlTable.getWidth()));
            float clampedY = Mathf.clamp(hudControlTable.y, 0f, Math.max(0f, Core.graphics.getHeight() - hudControlTable.getHeight()));
            if (clampedX != hudControlTable.x || clampedY != hudControlTable.y) {
                hudControlTable.setPosition(clampedX, clampedY);
            }
        });

        // Attach cleanly without touching or clearing any existing HUD tables.
        Vars.ui.hudGroup.addChild(hudControlTable);
    }

    private boolean isInsideButton(Element actor) {
        Element cur = actor;
        while (cur != null && cur != hudControlTable) {
            if (cur instanceof TextButton) return true;
            cur = cur.parent;
        }
        return false;
    }
}
