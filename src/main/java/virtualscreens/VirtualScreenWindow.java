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
import arc.scene.ui.Button;
import arc.scene.ui.ImageButton;
import arc.scene.ui.Label;
import arc.scene.ui.ScrollPane;
import arc.scene.ui.TextButton;
import arc.scene.ui.layout.Scl;
import arc.scene.ui.layout.Table;
import arc.struct.Seq;
import arc.util.Align;
import arc.util.Strings;
import mindustry.Vars;
import mindustry.core.World;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Icon;
import mindustry.gen.Player;
import mindustry.gen.Tex;
import mindustry.graphics.Pal;
import mindustry.ui.Styles;
import mindustry.world.Tile;

import java.util.ArrayList;
import java.util.List;

/**
 * Draggable, resizable Picture-in-Picture virtual camera window attached to Vars.ui.hudGroup.
 */
public class VirtualScreenWindow extends Table {
    private static final float MIN_WINDOW_W = 340f;
    private static final float MIN_WINDOW_H = 190f;
    private static final float HEADER_H = 36f;
    private static final float RESIZE_SIZE = 22f;
    private static final float TAB_W = 130f;
    private static final float TAB_H = 34f;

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
    private Table header, colorStrip, body;
    /** Set while this camera is shown in a desktop window instead of in the game. */
    private ExperimentalPopout popout;
    /** Whether a new image has been drawn for the desktop window but not sent to it yet. */
    private boolean popoutFrameWaiting = false;

    private String statusText = "";
    private float statusTimer = 0f;

    private float preSnapX, preSnapY, preSnapW, preSnapH;

    private final Color cameraColor;
    private final Label titleLabel;
    private final Label positionLabel;
    private final Label overlayLabel;
    private final ImageButton followButton;
    private final ViewportElement viewport;

    public VirtualScreenWindow(int screenId, VirtualScreenManager manager, float startX, float startY) {
        this.screenId = screenId;
        this.manager = manager;
        this.camX = startX;
        this.camY = startY;
        if (Vars.renderer != null) {
            this.zoom = Mathf.clamp(Vars.renderer.getScale(), 0.5f, 6f);
        }

        cameraColor = CameraUi.cameraColor(screenId);
        background(CameraUi.fill(CameraUi.PANEL));
        touchable = Touchable.enabled;
        setSize(Scl.scl(420f), Scl.scl(290f));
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
        Table header = new Table();
        header.touchable = Touchable.enabled;

        titleLabel = new Label("", Styles.defaultLabel);
        titleLabel.setColor(cameraColor);
        titleLabel.touchable = Touchable.disabled;

        positionLabel = new Label("", Styles.defaultLabel);
        positionLabel.setColor(CameraUi.TEXT_DIM);
        positionLabel.setEllipsis(true);
        positionLabel.touchable = Touchable.disabled;

        ImageButton pinButton = CameraUi.iconButton(Icon.lockOpenSmall,
                () -> Core.bundle.get(pinned ? "virtualscreens.unpin" : "virtualscreens.pin"), this::togglePin);
        pinButton.update(() -> {
            pinButton.setChecked(pinned);
            pinButton.getStyle().imageUp = pinned ? Icon.lockSmall : Icon.lockOpenSmall;
        });

        followButton = CameraUi.iconButton(Icon.playersSmall,
                () -> Core.bundle.get(followPlayerId != -1 ? "virtualscreens.unfollow" : "virtualscreens.follow"), this::onFollowButton);
        followButton.update(() -> followButton.setChecked(followPlayerId != -1));

        ImageButton snapButton = CameraUi.iconButton(Icon.rightOpenOutSmall,
                () -> Core.bundle.get(snapped ? "virtualscreens.unsnap" : "virtualscreens.snap"), this::toggleSnap);
        snapButton.update(() -> snapButton.setChecked(snapped));

        ImageButton popoutButton = CameraUi.iconButton(Icon.exportSmall,
                () -> Core.bundle.get("virtualscreens.popout"), this::popOut);

        ImageButton closeButton = CameraUi.iconButton(Icon.cancelSmall,
                () -> Core.bundle.get("virtualscreens.close"), () -> manager.removeWindow(this));
        closeButton.getStyle().imageOverColor = Pal.remove;

        // Rebuilt when the setting changes, so a removed button leaves no gap.
        boolean[] showFollow = {assistEnabled()};
        boolean[] showPopout = {VirtualScreenManager.popoutsEnabled()};
        Runnable layoutHeader = () -> {
            header.clearChildren();
            header.add(titleLabel).padLeft(10f).padRight(8f);
            header.add(positionLabel).minWidth(0f).growX().left();
            header.add(pinButton).size(CameraUi.BUTTON_SIZE).padRight(2f);
            if (showFollow[0]) header.add(followButton).size(CameraUi.BUTTON_SIZE).padRight(2f);
            header.add(snapButton).size(CameraUi.BUTTON_SIZE).padRight(2f);
            if (showPopout[0]) header.add(popoutButton).size(CameraUi.BUTTON_SIZE).padRight(2f);
            header.add(closeButton).size(CameraUi.BUTTON_SIZE).padRight(2f);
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

        // Thin strip in the camera's color between header and viewport.
        colorStrip = new Table(CameraUi.fill(cameraColor));

        // Viewport + status pill + corner resize handle stacked cleanly.
        Table body = this.body = new Table();
        viewport = new ViewportElement();
        body.add(viewport).grow();

        overlayLabel = new Label("", Styles.outlineLabel);
        overlayLabel.touchable = Touchable.disabled;

        Table badge = new Table(Styles.black6);
        badge.touchable = Touchable.disabled;
        badge.margin(1f, 6f, 1f, 6f);
        badge.add(overlayLabel);

        Table overlayWrap = new Table();
        overlayWrap.touchable = Touchable.disabled;
        overlayWrap.bottom().left().add(badge).pad(5f);
        body.addChild(overlayWrap);

        Element resizeHandle = new ResizeHandle();
        body.addChild(resizeHandle);
        resizeHandle.toFront();

        layoutWindow();

        update(() -> {
            if (minimized) placeTab();
        });

        // Keep overlay badge and resize handle synced to body bounds.
        body.update(() -> {
            overlayWrap.setBounds(0f, 0f, body.getWidth(), body.getHeight());
            float handle = Scl.scl(RESIZE_SIZE);
            resizeHandle.setBounds(body.getWidth() - handle, 0f, handle, handle);
            resizeHandle.toFront();
        });
    }

    private void layoutWindow() {
        clearChildren();
        add(header).growX().height(HEADER_H).row();
        add(colorStrip).growX().height(2f).row();
        add(body).grow().pad(2f);
    }

    private static float minWidth() {
        return Scl.scl(MIN_WINDOW_W);
    }

    private static float minHeight() {
        return Scl.scl(MIN_WINDOW_H);
    }

    private String name() {
        return Core.bundle.format("virtualscreens.camera", screenId + 1);
    }

    private boolean isInsideButton(Element actor) {
        Element cur = actor;
        while (cur != null && cur != this) {
            if (cur instanceof Button) return true;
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

    @Override
    public void draw() {
        super.draw();
        // Yellow while pinned, the camera's color while used, otherwise a quiet gray.
        boolean active = hovered || interacting || snapped;
        Draw.color(minimized ? CameraUi.BORDER : pinned ? Pal.accent : active ? cameraColor : CameraUi.BORDER, color.a);
        Lines.stroke(Scl.scl(!minimized && (pinned || active) ? 2f : 1f));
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

    public VirtualCameraRenderer getCameraRenderer() {
        return cameraRenderer;
    }

    public void setCameraPosition(float x, float y) {
        this.camX = x;
        this.camY = y;
    }

    private void togglePin() {
        pinned = !pinned;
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
            showStatus(Core.bundle.get("virtualscreens.freecam"));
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

        Seq<Player> players = followablePlayers();

        Table list = new Table();
        list.defaults().growX().minWidth(200f);

        Team lastTeam = null;
        for (Player player : players) {
            if (player.team() != lastTeam) {
                lastTeam = player.team();
                list.add(lastTeam.localized()).color(lastTeam.color).left().padTop(6f).row();
            }
            addMenuButton(list, player.name, () -> followPlayer(player));
        }

        if (players.isEmpty()) {
            showStatus(Core.bundle.get("virtualscreens.noplayers"));
            return;
        }

        ScrollPane pane = new ScrollPane(list);
        pane.setScrollingDisabled(true, false);

        Table menu = new Table(CameraUi.fill(CameraUi.PANEL));
        menu.touchable = Touchable.enabled;
        menu.margin(6f);
        menu.add(pane).maxHeight(Math.min(320f, Core.graphics.getHeight() * 0.6f / Scl.scl()));
        menu.pack();

        // Open under the button, kept on screen.
        Vec2 pos = followButton.localToStageCoordinates(new Vec2(0f, 0f));
        menu.setPosition(
                Mathf.clamp(pos.x, 0f, Math.max(0f, Core.graphics.getWidth() - menu.getWidth())),
                Mathf.clamp(pos.y - menu.getHeight(), 0f, Math.max(0f, Core.graphics.getHeight() - menu.getHeight()))
        );

        menu.update(() -> {
            boolean clickedOutside = false;
            if (Core.input.keyTap(KeyCode.mouseLeft) || Core.input.keyTap(KeyCode.mouseRight)) {
                Element hit = Core.scene.hit(Core.input.mouseX(), Core.input.mouseY(), true);
                clickedOutside = hit == null || (!hit.isDescendantOf(menu) && !hit.isDescendantOf(followButton));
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

    /** Players this camera may follow: own team first, then the others by team id. */
    private Seq<Player> followablePlayers() {
        Seq<Player> players = new Seq<>();
        Groups.player.each(this::canFollow, players::add);
        players.sort((a, b) -> Integer.compare(teamOrder(a.team()), teamOrder(b.team())));
        return players;
    }

    /** The desktop window's follow button: stops following, or lists the players there. */
    private void onPopoutFollow() {
        if (followPlayerId != -1) {
            stopFollowing();
            return;
        }
        if (popout == null || !assistEnabled()) return;
        List<ExperimentalPopout.PlayerRow> rows = new ArrayList<>();
        for (Player player : followablePlayers()) {
            rows.add(new ExperimentalPopout.PlayerRow(player.id,
                    Strings.stripColors(player.name) + " (" + Strings.stripColors(player.team().localized()) + ")"));
        }
        if (rows.isEmpty()) {
            rows.add(new ExperimentalPopout.PlayerRow(-1, Core.bundle.get("virtualscreens.noplayers")));
        }
        popout.showPlayers(rows);
    }

    private static int teamOrder(Team team) {
        return Vars.player != null && team == Vars.player.team() ? -1 : team.id;
    }

    private void addMenuButton(Table list, String text, Runnable onClick) {
        TextButton button = new TextButton(text, Styles.cleart);
        button.getLabel().setWrap(false);
        button.getLabel().setAlignment(Align.left);
        button.getLabelCell().padLeft(10f).padRight(10f);
        button.clicked(() -> {
            onClick.run();
            closeFollowMenu();
        });
        list.add(button).height(34f).row();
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
        showStatus(Core.bundle.format("virtualscreens.following", target.name));
    }

    private void stopFollowing() {
        followPlayerId = -1;
    }

    /** Moves the camera into its own desktop window and hides the one in the game. */
    public void popOut() {
        if (popout != null || !ExperimentalPopout.isSupported()) return;
        closeFollowMenu();
        releaseScrollFocus();
        hovered = false;
        interacting = false;
        popout = new ExperimentalPopout(windowTitle(), Math.round(getWidth()), Math.round(getHeight()),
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

                    @Override
                    public void pinClicked() {
                        togglePin();
                    }

                    @Override
                    public void followClicked() {
                        onPopoutFollow();
                    }

                    @Override
                    public void playerChosen(int playerId) {
                        // They may have left while the list was open.
                        Player target = Groups.player.getByID(playerId);
                        if (target != null) followPlayer(target);
                    }
                });
        popout.setShown(!minimized);
        visible = minimized;
        manager.showFreezeHint();
    }

    /** Closes the desktop window and shows the camera in the game again. */
    public void popIn() {
        if (popout == null) return;
        popout.dispose();
        popout = null;
        popoutFrameWaiting = false;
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
            add(new Table(CameraUi.fill(cameraColor))).width(4f).growY();
            Button tab = new Button(Styles.cleart);
            tab.image(Icon.eyeOffSmall).size(20f).color(CameraUi.TEXT_DIM).padLeft(8f).padRight(8f);
            tab.add(name()).growX().left();
            tab.clicked(manager::toggleVisibility);
            add(tab).grow();
            setSize(Scl.scl(TAB_W), Scl.scl(TAB_H));
            placeTab();
        } else {
            minimized = false;
            layoutWindow();
            setBounds(fullX, fullY, fullW, fullH);
            applySnapBounds();
            invalidateHierarchy();
        }
    }

    /** Tabs stack down the right edge, one slot per camera, so they never overlap. */
    private void placeTab() {
        int slot = Math.max(0, manager.getWindows().indexOf(this, true));
        // Starts below the minimap.
        setPosition(Core.graphics.getWidth() - getWidth(),
                Core.graphics.getHeight() - Scl.scl(200f + slot * (TAB_H + 4f)));
    }

    public void toggleSnap() {
        if (!snapped) {
            preSnapX = x;
            preSnapY = y;
            preSnapW = getWidth();
            preSnapH = getHeight();
            snapped = true;
            applySnapBounds();
        } else {
            snapped = false;
            setBounds(preSnapX, preSnapY, preSnapW, preSnapH);
        }
    }

    public void applySnapBounds() {
        if (!snapped) return;
        float ratio = Mathf.clamp(Core.settings.getInt("virtualscreens.splitRatio", 40) / 100f, 0.2f, 0.65f);
        float w = Mathf.clamp(Core.graphics.getWidth() * ratio, minWidth(), VirtualCameraRenderer.MAX_WIDTH);
        float h = Mathf.clamp(Core.graphics.getHeight() - 80f, minHeight(), VirtualCameraRenderer.MAX_HEIGHT);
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
                positionLabel.setText(target.name);
            } else {
                stopFollowing();
            }
        }
        if (popout != null) {
            popout.setToolbar(new ExperimentalPopout.ToolbarState(pinned, followPlayerId != -1, assistEnabled()));
        }
        titleLabel.setText(name());
        if (followPlayerId == -1) {
            positionLabel.setText(World.toTile(camX) + ", " + World.toTile(camY));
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

    /** Title for the desktop window, which cannot show the game's color codes. */
    private String windowTitle() {
        return name() + " - " + Strings.stripColors(positionLabel.getText().toString());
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
        if (popoutFrameWaiting) return;
        int width = Math.max(1, popout.getViewWidth()), height = Math.max(1, popout.getViewHeight());
        // Desktop windows can be larger than the biggest camera image. Shrink it evenly, so it is not stretched.
        float shrink = Math.min(1f, Math.min((float) VirtualCameraRenderer.MAX_WIDTH / width, (float) VirtualCameraRenderer.MAX_HEIGHT / height));
        cameraRenderer.render(camX, camY, zoom * shrink, Math.round(width * shrink), Math.round(height * shrink));
        popoutFrameWaiting = cameraRenderer.hasFrame();
    }

    /** Sends the image drawn in an earlier frame to the desktop window, once that can take it. */
    public void sendPopoutFrame() {
        if (popout == null || !popoutFrameWaiting || !popout.isReady() || !cameraRenderer.hasFrame()) return;
        popoutFrameWaiting = false;
        popout.showImage(cameraRenderer.readPixels(), cameraRenderer.getWidth(), cameraRenderer.getHeight(),
                windowTitle());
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
                Draw.color(CameraUi.VIEW_EMPTY, parentAlpha * VirtualScreenWindow.this.color.a);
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
                        float newW = Mathf.clamp(startW - dx, minWidth(), Math.max(minWidth(), maxSnapW));
                        float newRatio = newW / Math.max(1f, Core.graphics.getWidth());
                        Core.settings.put("virtualscreens.splitRatio", Math.round(Mathf.clamp(newRatio, 0.2f, 0.65f) * 100f));
                        applySnapBounds();
                        VirtualScreenWindow.this.invalidateHierarchy();
                        VirtualScreenWindow.this.validate();
                        return;
                    }
                    float maxW = Math.min(VirtualCameraRenderer.MAX_WIDTH, Core.graphics.getWidth() - startWinX);
                    float maxH = Math.min(VirtualCameraRenderer.MAX_HEIGHT, startWinY + startH);
                    float newW = Mathf.clamp(startW + dx, minWidth(), Math.max(minWidth(), maxW));
                    float newH = Mathf.clamp(startH - dy, minHeight(), Math.max(minHeight(), maxH));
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
            Draw.color(cameraColor, alpha);
            Lines.stroke(Scl.scl(1.8f));
            // Clean diagonal corner grip lines inside the bottom-right handle.
            Lines.line(x + width - Scl.scl(16f), y + Scl.scl(3f), x + width - Scl.scl(3f), y + Scl.scl(16f));
            Lines.line(x + width - Scl.scl(11f), y + Scl.scl(3f), x + width - Scl.scl(3f), y + Scl.scl(11f));
            Lines.line(x + width - Scl.scl(6f), y + Scl.scl(3f), x + width - Scl.scl(3f), y + Scl.scl(6f));
            Draw.reset();
        }
    }
}
