package virtualscreens;

import arc.Core;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.graphics.g2d.TextureRegion;
import arc.input.KeyCode;
import arc.math.Mathf;
import arc.scene.Element;
import arc.scene.event.InputEvent;
import arc.scene.event.InputListener;
import arc.scene.event.Touchable;
import arc.math.geom.Vec2;
import arc.scene.ui.Label;
import arc.scene.ui.ScrollPane;
import arc.scene.ui.TextButton;
import arc.scene.ui.layout.Table;
import arc.struct.Seq;
import arc.util.Align;
import mindustry.Vars;
import mindustry.core.World;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.gen.Tex;
import mindustry.ui.Styles;
import mindustry.world.Tile;

/**
 * Draggable, resizable Picture-in-Picture virtual camera window attached to Vars.ui.hudGroup.
 */
public class VirtualScreenWindow extends Table {
    private static final float MIN_WINDOW_W = 340f;
    private static final float MIN_WINDOW_H = 190f;
    private static final float HEADER_H = 38f;
    private static final float BUTTON_H = 30f;
    private static final float RESIZE_SIZE = 22f;
    private static final float TAB_W = 150f;
    private static final float TAB_H = 30f;

    private static final Color BORDER_IDLE = new Color(0.32f, 0.36f, 0.45f, 0.9f);
    private static final Color BORDER_HOVER = new Color(0.56f, 0.79f, 0.98f, 0.95f);
    private static final Color BORDER_PINNED = new Color(1.0f, 0.82f, 0.40f, 1.0f);
    private static final Color BORDER_SNAPPED = new Color(0.40f, 0.76f, 1.0f, 1.0f);

    private final int screenId;
    private final VirtualScreenManager manager;
    private final VirtualCameraRenderer cameraRenderer = new VirtualCameraRenderer();

    private float camX;
    private float camY;
    private float zoom = 4f; // world-to-pixel scale matching Mindustry scale feel

    private boolean pinned = false;
    private boolean snapped = false;
    private boolean hovered = false;
    private boolean interacting = false;
    private int followPlayerId = -1;
    private Table followMenu;
    private boolean minimized = false;
    private float fullX, fullY, fullW, fullH;
    private Table header, divider, body;
    /** Set while this camera is shown in a desktop window instead of in the game. */
    private ExperimentalPopout popout;

    private String statusText = "";
    private float statusTimer = 0f;

    private float preSnapX, preSnapY, preSnapW, preSnapH;

    private final Label titleLabel;
    private final Label overlayLabel;
    private final TextButton pinButton;
    private final TextButton playerButton;
    private final TextButton snapButton;
    private final TextButton popoutButton;
    private final ViewportElement viewport;

    public VirtualScreenWindow(int screenId, VirtualScreenManager manager, float startX, float startY) {
        this.screenId = screenId;
        this.manager = manager;
        this.camX = startX;
        this.camY = startY;
        if (Vars.renderer != null) {
            this.zoom = Mathf.clamp(Vars.renderer.getScale(), 0.5f, 6f);
        }

        background(Styles.black8);
        touchable = Touchable.enabled;
        setSize(420f, 290f);
        setPosition(
                Mathf.clamp(Core.graphics.getWidth() - getWidth() - 24f - (screenId * 24f), 20f, Math.max(20f, Core.graphics.getWidth() - getWidth() - 10f)),
                Mathf.clamp(Core.graphics.getHeight() - getHeight() - 90f - (screenId * 24f), 20f, Math.max(20f, Core.graphics.getHeight() - getHeight() - 10f))
        );

        // Hover tracking for unfocused transparency and capturing scroll focus so main camera never zooms.
        addListener(new InputListener() {
            @Override
            public void enter(InputEvent event, float x, float y, int pointer, Element fromActor) {
                if (pointer != -1) return;
                hovered = true;
                claimScrollFocus();
            }

            @Override
            public void exit(InputEvent event, float x, float y, int pointer, Element toActor) {
                if (pointer != -1) return;
                if (toActor != null && toActor.isDescendantOf(VirtualScreenWindow.this)) return;
                hovered = false;
                releaseScrollFocus();
            }
        });

        // Header bar (drag handle + mode buttons).
        Table header = new Table(Tex.whiteui);
        header.setColor(0.09f, 0.11f, 0.16f, 0.96f);
        header.touchable = Touchable.enabled;

        titleLabel = new Label("Cam " + (screenId + 1), Styles.outlineLabel);
        titleLabel.setFontScale(0.80f);
        titleLabel.setAlignment(Align.left);
        titleLabel.setEllipsis(true);
        titleLabel.touchable = Touchable.disabled;

        pinButton = makeHeaderButton("Pin", this::togglePin);

        playerButton = makeHeaderButton("Free cam", this::onFollowButton);

        snapButton = makeHeaderButton("Snap", this::toggleSnap);

        popoutButton = makeHeaderButton("Pop out", this::popOut);

        TextButton closeButton = makeHeaderButton("X", () -> manager.removeWindow(this));
        closeButton.setColor(Color.scarlet);

        // Rebuilt when the setting changes, so a removed button leaves no gap.
        boolean[] showFollow = {assistEnabled()};
        boolean[] showPopout = {VirtualScreenManager.popoutsEnabled()};
        Runnable layoutHeader = () -> {
            header.clearChildren();
            header.add(titleLabel).growX().minWidth(0f).left().padLeft(8f).padRight(6f);
            header.add(pinButton).height(BUTTON_H).minWidth(64f).padRight(4f);
            if (showFollow[0]) {
                header.add(playerButton).height(BUTTON_H).minWidth(80f).padRight(4f);
            }
            header.add(snapButton).height(BUTTON_H).minWidth(68f).padRight(4f);
            if (showPopout[0]) {
                header.add(popoutButton).height(BUTTON_H).minWidth(76f).padRight(4f);
            }
            header.add(closeButton).width(32f).height(BUTTON_H).padRight(4f);
        };
        layoutHeader.run();
        header.update(() -> {
            boolean follow = assistEnabled(), popouts = VirtualScreenManager.popoutsEnabled();
            if (showFollow[0] != follow || showPopout[0] != popouts) {
                showFollow[0] = follow;
                showPopout[0] = popouts;
                layoutHeader.run();
            }
        });

        // Drag window anywhere on the header bar except buttons (uses offset for zero drift).
        header.addListener(new InputListener() {
            float offsetX, offsetY;
            boolean dragging = false;

            @Override
            public boolean touchDown(InputEvent event, float x, float y, int pointer, KeyCode button) {
                if (button != KeyCode.mouseLeft || pinned || snapped) return false;
                if (event.targetActor != null && isInsideButton(event.targetActor)) return false;
                offsetX = event.stageX - VirtualScreenWindow.this.x;
                offsetY = event.stageY - VirtualScreenWindow.this.y;
                dragging = true;
                interacting = true;
                toFront();
                claimScrollFocus();
                return true;
            }

            @Override
            public void touchDragged(InputEvent event, float x, float y, int pointer) {
                if (!dragging || pinned || snapped) return;
                setPosition(
                        Mathf.clamp(event.stageX - offsetX, 0f, Math.max(0f, Core.graphics.getWidth() - getWidth())),
                        Mathf.clamp(event.stageY - offsetY, 0f, Math.max(0f, Core.graphics.getHeight() - getHeight()))
                );
            }

            @Override
            public void touchUp(InputEvent event, float x, float y, int pointer, KeyCode button) {
                dragging = false;
                interacting = false;
            }
        });

        this.header = header;
        add(header).growX().height(HEADER_H).row();

        // Thin divider line between header and viewport.
        Table divider = this.divider = new Table(Tex.whiteui);
        divider.setColor(0.26f, 0.30f, 0.38f, 0.85f);
        add(divider).growX().height(1f).row();

        // Viewport + status pill + corner resize handle stacked cleanly.
        Table body = this.body = new Table();
        viewport = new ViewportElement();
        body.add(viewport).grow();

        overlayLabel = new Label("", Styles.outlineLabel);
        overlayLabel.setFontScale(0.68f);
        overlayLabel.setAlignment(Align.left);
        overlayLabel.touchable = Touchable.disabled;

        Table badge = new Table(Styles.black6);
        badge.touchable = Touchable.disabled;
        badge.margin(2f, 5f, 2f, 5f);
        badge.add(overlayLabel);

        Table overlayWrap = new Table();
        overlayWrap.touchable = Touchable.disabled;
        overlayWrap.bottom().left().add(badge).pad(5f);
        body.addChild(overlayWrap);

        Element resizeHandle = new ResizeHandle();
        body.addChild(resizeHandle);
        resizeHandle.toFront();

        add(body).grow().pad(2f);

        update(() -> {
            if (minimized) placeTab();
        });

        // Keep overlay badge and resize handle synced to body bounds.
        body.update(() -> {
            overlayWrap.setBounds(0f, 0f, body.getWidth(), body.getHeight());
            resizeHandle.setBounds(body.getWidth() - RESIZE_SIZE, 0f, RESIZE_SIZE, RESIZE_SIZE);
            resizeHandle.toFront();
        });
    }

    private boolean isInsideButton(Element actor) {
        Element cur = actor;
        while (cur != null && cur != this) {
            if (cur instanceof TextButton) return true;
            cur = cur.parent;
        }
        return false;
    }

    private void claimScrollFocus() {
        if (Core.scene != null && viewport != null && !minimized) {
            Core.scene.setScrollFocus(viewport);
        }
    }

    public void releaseScrollFocus() {
        if (Core.scene != null && Core.scene.getScrollFocus() == viewport) {
            Core.scene.setScrollFocus(null);
        }
    }

    private TextButton makeHeaderButton(String text, Runnable onClick) {
        TextButton btn = new TextButton(text, Styles.flatBordert);
        btn.getLabel().setFontScale(0.82f);
        btn.getLabelCell().padLeft(5f).padRight(5f);
        btn.clicked(onClick);
        return btn;
    }

    @Override
    public void draw() {
        super.draw();
        // Crisp reactive border showing window state (pinned, snapped, hovered, idle).
        Color border = pinned ? BORDER_PINNED
                : snapped ? BORDER_SNAPPED
                : (hovered || interacting) ? BORDER_HOVER
                : BORDER_IDLE;
        Draw.color(border, color.a);
        Lines.stroke(pinned || snapped || hovered ? 2f : 1.5f);
        Lines.rect(x + 0.5f, y + 0.5f, width - 1f, height - 1f);
        Draw.reset();
    }

    public int getScreenId() {
        return screenId;
    }

    public boolean isPinned() {
        return pinned;
    }

    public boolean isSnapped() {
        return snapped;
    }

    public float getCamX() {
        return camX;
    }

    public float getCamY() {
        return camY;
    }

    public float getZoom() {
        return zoom;
    }

    public VirtualCameraRenderer getCameraRenderer() {
        return cameraRenderer;
    }

    public void setCameraPosition(float x, float y) {
        this.camX = x;
        this.camY = y;
    }

    private void togglePin() {
        pinned = !pinned;
        pinButton.setText(pinned ? "Pinned" : "Pin");
        pinButton.setColor(pinned ? Color.gold : Color.white);
        if (pinned) {
            toFront();
        }
    }

    /** Following and inspection are only available with the pre-cautions turned off. */
    private static boolean assistEnabled() {
        return !Core.settings.getBool(VirtualScreenerMod.PRECAUTIONS_SETTING, true);
    }

    /** Needs the pre-cautions off. With fog on, other teams' players must also be in sight. */
    private boolean canFollow(Player target) {
        if (!assistEnabled()) return false;
        if (!Vars.state.rules.fog || Vars.player == null || target.team() == Vars.player.team()) return true;
        return Vars.fogControl.isVisible(Vars.player.team(), target.x, target.y);
    }

    /** Stops following if a player is being followed, otherwise opens or closes the player list. */
    private void onFollowButton() {
        if (followPlayerId != -1) {
            stopFollowing();
            showStatus("Free camera");
            return;
        }
        toggleFollowMenu();
    }

    private void toggleFollowMenu() {
        if (followMenu != null && followMenu.parent != null) {
            closeFollowMenu();
            return;
        }
        if (!assistEnabled()) return;

        // Own team first, then the others by team id.
        Seq<Player> players = new Seq<>();
        Groups.player.each(this::canFollow, players::add);
        players.sort((a, b) -> Integer.compare(teamOrder(a.team()), teamOrder(b.team())));

        Table list = new Table();
        list.defaults().growX().minWidth(180f).pad(1f);

        Team lastTeam = null;
        for (Player player : players) {
            if (player.team() != lastTeam) {
                lastTeam = player.team();
                list.add(lastTeam.localized()).color(lastTeam.color).left().padTop(6f).row();
            }
            addMenuButton(list, player.name, () -> followPlayer(player));
        }

        if (players.isEmpty()) {
            showStatus("No players to follow");
            return;
        }

        ScrollPane pane = new ScrollPane(list);
        pane.setScrollingDisabled(true, false);

        Table menu = new Table(Styles.black8);
        menu.touchable = Touchable.enabled;
        menu.margin(6f);
        menu.add(pane).maxHeight(Math.min(320f, Core.graphics.getHeight() * 0.6f));
        menu.pack();

        // Open under the button, kept on screen.
        Vec2 pos = playerButton.localToStageCoordinates(new Vec2(0f, 0f));
        menu.setPosition(
                Mathf.clamp(pos.x, 0f, Math.max(0f, Core.graphics.getWidth() - menu.getWidth())),
                Mathf.clamp(pos.y - menu.getHeight(), 0f, Math.max(0f, Core.graphics.getHeight() - menu.getHeight()))
        );

        menu.update(() -> {
            boolean clickedOutside = false;
            if (Core.input.keyTap(KeyCode.mouseLeft) || Core.input.keyTap(KeyCode.mouseRight)) {
                Element hit = Core.scene.hit(Core.input.mouseX(), Core.input.mouseY(), true);
                clickedOutside = hit == null || (!hit.isDescendantOf(menu) && !hit.isDescendantOf(playerButton));
            }
            if (clickedOutside || getScene() == null || minimized || !assistEnabled() || Core.scene.hasDialog()) {
                closeFollowMenu();
            } else {
                menu.toFront();
                // Keep the mouse wheel on the list instead of the game camera.
                if (menu.hasMouse()) Core.scene.setScrollFocus(pane);
            }
        });

        followMenu = menu;
        Core.scene.add(menu);
    }

    private static int teamOrder(Team team) {
        return Vars.player != null && team == Vars.player.team() ? -1 : team.id;
    }

    private void addMenuButton(Table list, String text, Runnable onClick) {
        TextButton button = new TextButton(text, Styles.flatBordert);
        button.getLabel().setFontScale(0.82f);
        button.clicked(() -> {
            onClick.run();
            closeFollowMenu();
        });
        list.add(button).height(BUTTON_H).row();
    }

    private void closeFollowMenu() {
        if (followMenu == null) return;
        Element focus = Core.scene.getScrollFocus();
        if (focus != null && focus.isDescendantOf(followMenu)) {
            Core.scene.setScrollFocus(null);
        }
        followMenu.remove();
        followMenu = null;
    }

    /** Follows the given player, if that is still allowed. */
    private void followPlayer(Player target) {
        if (!canFollow(target)) return;
        followPlayerId = target.id;
        pinned = false;
        pinButton.setText("Pin");
        pinButton.setColor(Color.white);
        playerButton.setText("Following");
        playerButton.setColor(Color.cyan);
        showStatus("Following " + target.name);
    }

    private void stopFollowing() {
        followPlayerId = -1;
        playerButton.setText("Free cam");
        playerButton.setColor(Color.white);
    }

    /** Moves the camera into its own desktop window and hides the one in the game. */
    public void popOut() {
        if (popout != null || !ExperimentalPopout.isSupported()) return;
        closeFollowMenu();
        releaseScrollFocus();
        hovered = false;
        interacting = false;
        popout = new ExperimentalPopout(titleLabel.getText().toString(), Math.round(getWidth()), Math.round(getHeight()),
                new ExperimentalPopout.Listener() {
                    @Override
                    public void panned(float dx, float dy) {
                        pan(dx, dy);
                    }

                    @Override
                    public void zoomed(boolean in) {
                        zoomBy(in);
                    }

                    @Override
                    public void closed() {
                        popIn();
                    }
                });
        popout.setShown(!minimized);
        visible = minimized;
    }

    /** Closes the desktop window and shows the camera in the game again. */
    public void popIn() {
        if (popout == null) return;
        popout.dispose();
        popout = null;
        visible = true;
    }

    /** Moves the camera by a drag of this many view pixels. */
    private void pan(float dx, float dy) {
        if (pinned) return;
        // Manual pan breaks player-follow mode.
        if (followPlayerId != -1) {
            stopFollowing();
        }
        camX -= dx / zoom;
        camY -= dy / zoom;
    }

    private void zoomBy(boolean in) {
        zoom = Mathf.clamp(zoom * (in ? 1.18f : 0.85f), 0.25f, 8f);
    }

    /** Collapses the window into a small tab while cameras are hidden, or restores it. */
    public void setMinimized(boolean minimize) {
        if (minimize == minimized) return;
        // The tab is shown in the game even for a camera that is in a desktop window.
        visible = minimize || popout == null;
        if (popout != null) popout.setShown(!minimize);
        if (minimize) {
            closeFollowMenu();
            releaseScrollFocus();
            hovered = false;
            interacting = false;
            fullX = x;
            fullY = y;
            fullW = getWidth();
            fullH = getHeight();
            minimized = true;
            color.a = 1f;

            clearChildren();
            TextButton tab = makeHeaderButton("Cam " + (screenId + 1) + " (hidden)", manager::toggleVisibility);
            add(tab).grow();
            setSize(TAB_W, TAB_H);
            placeTab();
        } else {
            minimized = false;
            clearChildren();
            add(header).growX().height(HEADER_H).row();
            add(divider).growX().height(1f).row();
            add(body).grow().pad(2f);
            setBounds(fullX, fullY, fullW, fullH);
            applySnapBounds();
            invalidateHierarchy();
        }
    }

    /** Tabs stack down the right edge, one slot per camera, so they never overlap. */
    private void placeTab() {
        int slot = Math.max(0, manager.getWindows().indexOf(this, true));
        setPosition(Core.graphics.getWidth() - TAB_W - 10f,
                Core.graphics.getHeight() - 120f - slot * (TAB_H + 4f));
    }

    public void toggleSnap() {
        if (!snapped) {
            preSnapX = x;
            preSnapY = y;
            preSnapW = getWidth();
            preSnapH = getHeight();
            snapped = true;
            snapButton.setText("Unsnap");
            snapButton.setColor(Color.sky);
            applySnapBounds();
        } else {
            snapped = false;
            snapButton.setText("Snap");
            snapButton.setColor(Color.white);
            setBounds(preSnapX, preSnapY, preSnapW, preSnapH);
        }
    }

    public void applySnapBounds() {
        if (!snapped) return;
        float ratio = Mathf.clamp(Core.settings.getInt("virtualscreens.splitRatio", 40) / 100f, 0.2f, 0.65f);
        float w = Mathf.clamp(Core.graphics.getWidth() * ratio, MIN_WINDOW_W, VirtualCameraRenderer.MAX_WIDTH);
        float h = Mathf.clamp(Core.graphics.getHeight() - 80f, MIN_WINDOW_H, VirtualCameraRenderer.MAX_HEIGHT);
        setBounds(Core.graphics.getWidth() - w, 40f, w, h);
    }

    private void showStatus(String text) {
        this.statusText = text;
        this.statusTimer = 3.5f;
    }

    public void updateState(float delta) {
        if (statusTimer > 0f) {
            statusTimer -= delta;
            if (statusTimer <= 0f) {
                statusText = "";
            }
        }

        // Smoothly follow selected player if active.
        if (followPlayerId != -1) {
            Player target = Groups.player.getByID(followPlayerId);
            if (target != null && canFollow(target)) {
                float alpha = Math.min(1f, delta * 8f);
                camX = Mathf.lerp(camX, target.x, alpha);
                camY = Mathf.lerp(camY, target.y, alpha);
                titleLabel.setText("Cam " + (screenId + 1) + ": " + target.name);
            } else {
                stopFollowing();
                titleLabel.setText("Cam " + (screenId + 1));
            }
        } else {
            int tx = World.toTile(camX);
            int ty = World.toTile(camY);
            titleLabel.setText("Cam " + (screenId + 1) + (pinned ? " [PIN]" : "") + " (" + tx + "," + ty + ")");
        }

        // Keep snapped window fitted to viewport changes.
        if (snapped) {
            applySnapBounds();
        }

        // Unpinned unfocused windows fade only slightly while playing normally.
        float targetAlpha = (pinned || hovered || interacting)
                ? 1f
                : Mathf.clamp(Core.settings.getInt("virtualscreens.opacity", 85) / 100f, 0.2f, 1f);
        color.a = Mathf.lerp(color.a, targetAlpha, Math.min(1f, delta * 10f));

        if (!statusText.isEmpty()) {
            overlayLabel.setText(statusText);
        } else {
            overlayLabel.setText(String.format("%.1fx", zoom));
        }
    }

    public void renderVirtualFrame() {
        if (popout != null) {
            renderPopoutFrame();
            return;
        }
        int vw = Math.max(VirtualCameraRenderer.MIN_WIDTH, Math.round(viewport.getWidth()));
        int vh = Math.max(VirtualCameraRenderer.MIN_HEIGHT, Math.round(viewport.getHeight()));
        cameraRenderer.render(camX, camY, zoom, vw, vh);
    }

    private void renderPopoutFrame() {
        // Skip a refresh rather than draw images faster than the desktop can show them.
        if (!popout.isReady()) return;
        // Show the image from the last refresh, which the GPU has most likely finished by now.
        if (cameraRenderer.hasFrame()) {
            popout.showImage(cameraRenderer.readPixels(), cameraRenderer.getWidth(), cameraRenderer.getHeight(),
                    titleLabel.getText().toString());
        }

        int width = Math.max(1, popout.getViewWidth()), height = Math.max(1, popout.getViewHeight());
        // Desktop windows can be larger than the biggest camera image. Shrink it evenly, so it is not stretched.
        float shrink = Math.min(1f, Math.min((float) VirtualCameraRenderer.MAX_WIDTH / width, (float) VirtualCameraRenderer.MAX_HEIGHT / height));
        cameraRenderer.render(camX, camY, zoom * shrink, Math.round(width * shrink), Math.round(height * shrink));
    }

    public void dispose() {
        closeFollowMenu();
        releaseScrollFocus();
        popIn();
        cameraRenderer.dispose();
    }

    private void handleViewportClick(float localX, float localY) {
        if (!assistEnabled()) return;
        if (Vars.world == null || viewport.getWidth() <= 0f || viewport.getHeight() <= 0f) return;

        float nx = (localX / viewport.getWidth()) - 0.5f;
        float ny = (localY / viewport.getHeight()) - 0.5f;
        float worldW = viewport.getWidth() / zoom;
        float worldH = viewport.getHeight() / zoom;
        float wx = camX + nx * worldW;
        float wy = camY + ny * worldH;

        Tile tile = Vars.world.tileWorld(wx, wy);
        if (tile == null) return;

        Building build = tile.build;

        // As in the game itself, clicking into fog does nothing.
        if (Vars.state.rules.fog && Vars.player != null) {
            boolean hidden = build != null
                    ? build.inFogTo(Vars.player.team())
                    : !Vars.fogControl.isVisibleTile(Vars.player.team(), tile.x, tile.y);
            if (hidden) return;
        }

        if (build != null) {
            String info = build.block.localizedName + " (" + (int) build.health + "/" + (int) build.maxHealth + ")";
            if (build.items != null && build.items.total() > 0) {
                info += " | items: " + build.items.total();
            }
            if (build.power != null && build.block.consPower != null) {
                info += " | pwr: " + Math.round(build.power.status * 100f) + "%";
            }
            showStatus(info);

            // Allow client-side block config selection for player's own team blocks.
            if (Vars.player != null && build.team == Vars.player.team() && build.block.configurable && Vars.control != null && Vars.control.input != null) {
                Vars.control.input.config.showConfig(build);
            }
        } else {
            showStatus(tile.floor().localizedName + " (" + tile.x + "," + tile.y + ")");
        }
    }

    private class ViewportElement extends Element {
        ViewportElement() {
            touchable = Touchable.enabled;
            addListener(new InputListener() {
                float lastX, lastY;
                boolean rightDragging = false;

                @Override
                public boolean touchDown(InputEvent event, float x, float y, int pointer, KeyCode button) {
                    if (button == KeyCode.mouseRight) {
                        if (pinned) return false;
                        rightDragging = true;
                        interacting = true;
                        lastX = x;
                        lastY = y;
                        toFront();
                        claimScrollFocus();
                        return true;
                    }
                    if (button == KeyCode.mouseLeft) {
                        toFront();
                        claimScrollFocus();
                        handleViewportClick(x, y);
                        return true;
                    }
                    return false;
                }

                @Override
                public void touchDragged(InputEvent event, float x, float y, int pointer) {
                    if (!rightDragging || pinned) return;
                    float dx = x - lastX;
                    float dy = y - lastY;
                    lastX = x;
                    lastY = y;
                    pan(dx, dy);
                }

                @Override
                public void touchUp(InputEvent event, float x, float y, int pointer, KeyCode button) {
                    if (button == KeyCode.mouseRight) {
                        rightDragging = false;
                        interacting = false;
                    }
                }

                @Override
                public boolean scrolled(InputEvent event, float x, float y, float amountX, float amountY) {
                    zoomBy(amountY <= 0);
                    return true;
                }
            });
        }

        @Override
        public void draw() {
            TextureRegion region = cameraRenderer.getRegion();
            if (cameraRenderer.hasFrame() && region != null && region.texture != null) {
                Draw.color(Color.white, parentAlpha * VirtualScreenWindow.this.color.a);
                Draw.rect(region, x + width / 2f, y + height / 2f, width, height);
            } else {
                Draw.color(0.05f, 0.06f, 0.09f, parentAlpha * VirtualScreenWindow.this.color.a);
                Tex.whiteui.draw(x, y, width, height);
            }
            Draw.color();
        }
    }

    private class ResizeHandle extends Element {
        boolean handleHovered = false;

        ResizeHandle() {
            touchable = Touchable.enabled;
            addListener(new InputListener() {
                float startX, startY, startW, startH, startWinX, startWinY;
                boolean resizing = false;

                @Override
                public void enter(InputEvent event, float x, float y, int pointer, Element fromActor) {
                    if (pointer != -1) return;
                    handleHovered = true;
                }

                @Override
                public void exit(InputEvent event, float x, float y, int pointer, Element toActor) {
                    if (pointer != -1) return;
                    handleHovered = false;
                }

                @Override
                public boolean touchDown(InputEvent event, float x, float y, int pointer, KeyCode button) {
                    if (button != KeyCode.mouseLeft) return false;
                    event.stop();
                    startX = event.stageX;
                    startY = event.stageY;
                    startW = VirtualScreenWindow.this.getWidth();
                    startH = VirtualScreenWindow.this.getHeight();
                    startWinX = VirtualScreenWindow.this.x;
                    startWinY = VirtualScreenWindow.this.y;
                    resizing = true;
                    interacting = true;
                    toFront();
                    claimScrollFocus();
                    return true;
                }

                @Override
                public void touchDragged(InputEvent event, float x, float y, int pointer) {
                    if (!resizing) return;
                    float dx = event.stageX - startX;
                    float dy = event.stageY - startY;
                    if (snapped) {
                        float maxSnapW = Math.min(VirtualCameraRenderer.MAX_WIDTH, Core.graphics.getWidth() * 0.65f);
                        float newW = Mathf.clamp(startW - dx, MIN_WINDOW_W, Math.max(MIN_WINDOW_W, maxSnapW));
                        float newRatio = newW / Math.max(1f, Core.graphics.getWidth());
                        Core.settings.put("virtualscreens.splitRatio", Math.round(Mathf.clamp(newRatio, 0.2f, 0.65f) * 100f));
                        applySnapBounds();
                        VirtualScreenWindow.this.invalidateHierarchy();
                        VirtualScreenWindow.this.validate();
                        return;
                    }
                    float maxW = Math.min(VirtualCameraRenderer.MAX_WIDTH, Core.graphics.getWidth() - startWinX);
                    float maxH = Math.min(VirtualCameraRenderer.MAX_HEIGHT, startWinY + startH);
                    float newW = Mathf.clamp(startW + dx, MIN_WINDOW_W, Math.max(MIN_WINDOW_W, maxW));
                    float newH = Mathf.clamp(startH - dy, MIN_WINDOW_H, Math.max(MIN_WINDOW_H, maxH));
                    float newY = startWinY + (startH - newH);
                    VirtualScreenWindow.this.setBounds(startWinX, newY, newW, newH);
                    VirtualScreenWindow.this.invalidateHierarchy();
                    VirtualScreenWindow.this.validate();
                }

                @Override
                public void touchUp(InputEvent event, float x, float y, int pointer, KeyCode button) {
                    resizing = false;
                    interacting = false;
                }
            });
        }

        @Override
        public void draw() {
            float alpha = (handleHovered || interacting ? 1.0f : 0.72f) * parentAlpha * VirtualScreenWindow.this.color.a;
            Draw.color(0.75f, 0.87f, 1f, alpha);
            Lines.stroke(1.8f);
            // Clean diagonal corner grip lines inside the bottom-right handle.
            Lines.line(x + width - 16f, y + 3f, x + width - 3f, y + 16f);
            Lines.line(x + width - 11f, y + 3f, x + width - 3f, y + 11f);
            Lines.line(x + width - 6f, y + 3f, x + width - 3f, y + 6f);
            Draw.reset();
        }
    }
}
