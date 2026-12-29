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
import arc.math.geom.Rect;
import arc.math.geom.Vec2;
import arc.scene.ui.Button;
import arc.scene.ui.Image;
import arc.scene.ui.ImageButton;
import arc.scene.ui.Label;
import arc.scene.ui.ScrollPane;
import arc.scene.ui.TextButton;
import arc.scene.ui.layout.Scl;
import arc.scene.ui.layout.Table;
import arc.struct.Seq;
import arc.util.Align;
import arc.util.Strings;
import arc.util.Time;
import mindustry.Vars;
import mindustry.core.World;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Icon;
import mindustry.gen.Player;
import mindustry.graphics.Pal;
import mindustry.ui.Styles;
import mindustry.world.Tile;

import java.util.ArrayList;
import java.util.List;

/**
 * Draggable, resizable Picture-in-Picture virtual camera window in the mod's own layer above the game's HUD.
 */
public class VirtualScreenWindow extends Table {
    private static final float MIN_WINDOW_W = 340f;
    private static final float MIN_WINDOW_H = 190f;
    private static final float RESIZE_SIZE = 22f;
    /** Android screens are smaller, but fingers need more room than a mouse. */
    private static final float TOUCH_MIN_WINDOW_W = 260f, TOUCH_MIN_WINDOW_H = 170f, TOUCH_RESIZE_SIZE = 44f;
    private static final float TOUCH_ROW = 48f;
    /** How far a finger may move and still count as a tap. */
    private static final float TAP_DISTANCE = 10f;
    private static final float TAB_W = 130f;
    private static final float TAB_H = 34f;

    /** How close the mouse must be to a screen edge to snap a dragged window there. */
    private static final float SNAP_MOUSE = 12f;
    /** The same for a finger, which cannot reach the very edge as easily. */
    private static final float TOUCH_SNAP = 24f;
    /** How far past a screen edge a window must be dragged to snap there. */
    private static final float SNAP_PUSH = 40f;
    /** How far a snapped window must be dragged to come loose. */
    private static final float UNSNAP_DISTANCE = 10f;
    static final String SNAP_SETTING = "virtualscreens.snapSize";
    static final int SNAP_DEFAULT = 50, SNAP_MIN = 25, SNAP_MAX = 75;
    /** Desktop window images are copied through main memory, so they are kept smaller than in-game ones. */
    private static final int POPOUT_MAX_W = 1280, POPOUT_MAX_H = 720;

    /** How close to a corner the mouse must be, along a screen edge, to snap to the corner instead. */
    private static final float CORNER_ZONE = 60f;
    static final String CORNER_SETTING = "virtualscreens.cornerSize";

    /** Screen edges and corners a window can snap to. */
    enum Edge {
        left(-1, 0), right(1, 0), top(0, 1), bottom(0, -1),
        topLeft(-1, 1), topRight(1, 1), bottomLeft(-1, -1), bottomRight(1, -1);

        /** Direction from the middle of the screen: right and up are positive. */
        final int dirX, dirY;

        Edge(int dirX, int dirY) {
            this.dirX = dirX;
            this.dirY = dirY;
        }

        /** Left and right windows are full height, top and bottom ones fill the width that is left. */
        boolean isSide() {
            return dirX != 0 && dirY == 0;
        }

        /** Corner windows lie over the main view, which is only split by the other edges. */
        boolean isCorner() {
            return dirX != 0 && dirY != 0;
        }

        static Edge of(int dirX, int dirY) {
            for (Edge edge : values()) {
                if (edge.dirX == dirX && edge.dirY == dirY) return edge;
            }
            return null;
        }
    }

    private final int screenId;
    private final VirtualScreenManager manager;
    private final VirtualCameraRenderer cameraRenderer = new VirtualCameraRenderer();

    private float camX;
    private float camY;
    private float zoom = 4f; // world-to-pixel scale matching Mindustry scale feel

    private boolean pinned = false;
    /** The screen edge this window fills, or null while it floats. */
    private Edge edge;
    /** The edge the window would snap to if it was dropped now. */
    private Edge previewEdge;
    private boolean hovered = false;
    private boolean interacting = false;
    private int followPlayerId = -1;
    private Table followMenu;
    private boolean minimized = false;
    private float fullX, fullY, fullW, fullH;
    private Table header, body;
    private Element colorStrip;
    /** The theme version the current layout was made for. */
    private int themeRevision;
    /** How much the window looks used, from 0 to 1. Moves smoothly. */
    private float activeAmount = 0f;
    /** Set while this camera is shown in a desktop window instead of in the game. */
    private ExperimentalPopout popout;
    /** Whether a new image has been drawn for the desktop window but not sent to it yet. */
    private boolean popoutFrameWaiting = false;

    private String statusText = "";
    private float statusTimer = 0f;

    /** Size to return to when the window is dragged away from its edge. */
    private float floatW, floatH;
    private final Rect snapBounds = new Rect();

    private final Color cameraColor;
    private final CameraUi.NameTag nameTag;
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

        cameraColor = UiTheme.cameraColor(screenId);
        touchable = Touchable.enabled;
        if (Device.isTouch()) {
            setSize(Mathf.clamp(Device.width() * 0.45f, minWidth(), Math.max(minWidth(), Scl.scl(420f))),
                    Mathf.clamp(Device.height() * 0.45f, minHeight(), Math.max(minHeight(), Scl.scl(290f))));
        } else {
            setSize(Scl.scl(420f), Scl.scl(290f));
        }
        setPosition(
                Mathf.clamp(Device.width() - getWidth() - 24f - (screenId * 24f), 20f, Math.max(20f, Device.width() - getWidth() - 10f)),
                Mathf.clamp(Device.height() - getHeight() - 90f - (screenId * 24f), 20f, Math.max(20f, Device.height() - getHeight() - 10f))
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

        nameTag = new CameraUi.NameTag(cameraColor);

        positionLabel = new Label("", Styles.defaultLabel);
        positionLabel.update(() -> positionLabel.setColor(UiTheme.TEXT));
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

        ImageButton popoutButton = CameraUi.iconButton(Icon.exportSmall,
                () -> Core.bundle.get("virtualscreens.popout"), this::popOut);

        ImageButton closeButton = CameraUi.iconButton(Icon.cancelSmall,
                () -> Core.bundle.get("virtualscreens.close"), () -> manager.removeWindow(this));
        closeButton.getStyle().imageOverColor = Pal.remove;

        // Rebuilt when a setting changes, so a removed button leaves no gap.
        boolean[] showFollow = {assistEnabled()};
        boolean[] showPopout = {VirtualScreenManager.popoutsEnabled()};
        Runnable layoutHeader = () -> {
            header.clearChildren();
            nameTag.applySizes();
            for (ImageButton button : new ImageButton[]{pinButton, followButton, popoutButton, closeButton}) {
                CameraUi.sizeIcon(button);
            }
            header.add(nameTag).padLeft(10f).padRight(8f);
            header.add(positionLabel).minWidth(0f).growX().left();
            header.add(pinButton).size(UiTheme.button).padRight(2f);
            if (showFollow[0]) header.add(followButton).size(UiTheme.button).padRight(2f);
            if (showPopout[0]) header.add(popoutButton).size(UiTheme.button).padRight(2f);
            header.add(closeButton).size(UiTheme.button).padRight(StyleSettings.headerEnd());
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
            float offsetX, offsetY, startX, startY;
            boolean dragging = false;

            @Override
            public boolean touchDown(InputEvent event, float x, float y, int pointer, KeyCode button) {
                if (button != KeyCode.mouseLeft || pinned) return false;
                // A second finger must not take over the drag.
                if (dragging && pointer != 0) return false;
                if (event.targetActor != null && isInsideButton(event.targetActor)) return false;
                startX = event.stageX;
                startY = event.stageY;
                offsetX = startX - VirtualScreenWindow.this.x;
                offsetY = startY - VirtualScreenWindow.this.y;
                dragging = true;
                interacting = true;
                toFront();
                claimScrollFocus();
                return true;
            }

            @Override
            public void touchDragged(InputEvent event, float x, float y, int pointer) {
                if (!dragging || pinned) return;
                if (edge != null) {
                    if (Mathf.dst(startX, startY, event.stageX, event.stageY) < Scl.scl(UNSNAP_DISTANCE)) return;
                    // Keep the mouse at the same place along the header, which is now shorter.
                    float along = offsetX / Math.max(1f, getWidth());
                    float fromTop = getHeight() - offsetY;
                    edge = null;
                    setSize(floatW, floatH);
                    offsetX = along * floatW;
                    offsetY = floatH - fromTop;
                }
                float left = event.stageX - offsetX, bottom = event.stageY - offsetY;
                previewEdge = findSnapEdge(event.stageX - Core.scene.marginLeft, event.stageY - Core.scene.marginBottom, left, bottom);
                setPosition(
                        Mathf.clamp(left, 0f, Math.max(0f, Device.width() - getWidth())),
                        Mathf.clamp(bottom, 0f, Math.max(0f, Device.height() - getHeight()))
                );
            }

            @Override
            public void touchUp(InputEvent event, float x, float y, int pointer, KeyCode button) {
                if (!dragging || button != KeyCode.mouseLeft) return;
                dragging = false;
                interacting = false;
                if (previewEdge != null && !pinned && !minimized) snapTo(previewEdge);
                previewEdge = null;
            }
        });

        this.header = header;

        // Thin strip in the camera's color between header and viewport.
        colorStrip = new Element() {
            @Override
            public void draw() {
                CameraUi.drawStrip(x, y, width, height, cameraColor, activeAmount, parentAlpha);
            }
        };

        // Viewport + status pill + corner resize handle stacked cleanly.
        Table body = this.body = new Table();
        viewport = new ViewportElement();
        body.add(viewport).grow();

        overlayLabel = new Label("", Styles.outlineLabel);
        overlayLabel.touchable = Touchable.disabled;

        Table badge = new Table(CameraUi.BADGE);
        badge.touchable = Touchable.disabled;
        badge.margin(1f, 6f, 1f, 6f);
        badge.add(overlayLabel);

        Table overlayWrap = new Table();
        overlayWrap.touchable = Touchable.disabled;
        overlayWrap.bottom().left().add(badge);
        body.addChild(overlayWrap);

        Table stopped = stoppedMessage();
        body.addChild(stopped);

        Element resizeHandle = new ResizeHandle();
        body.addChild(resizeHandle);
        resizeHandle.toFront();

        layoutWindow();
        themeRevision = UiTheme.revision;

        update(() -> {
            if (themeRevision != UiTheme.revision) {
                themeRevision = UiTheme.revision;
                layoutHeader.run();
                if (minimized) layoutTab();
                else layoutWindow();
            }
            if (minimized) placeTab();
        });

        // Keep overlay badge and resize handle synced to body bounds.
        body.update(() -> {
            // Rounded corners push what is in them inwards.
            float inset = cornerInset();
            float handle = Scl.scl(Device.isTouch() ? TOUCH_RESIZE_SIZE : RESIZE_SIZE) + inset;
            overlayWrap.margin(5f + inset / Scl.scl());
            overlayWrap.invalidate();
            // Leave room for the resize handle when it is on the left.
            overlayWrap.setBounds(edge != null && edge.dirX > 0 && edge.dirY >= 0 ? handle : 0f, 0f, body.getWidth(), body.getHeight());
            stopped.setBounds(0f, 0f, body.getWidth(), body.getHeight());
            // In the corner that faces the rest of the screen.
            resizeHandle.setBounds(edge != null && edge.dirX > 0 ? 0f : body.getWidth() - handle,
                    edge != null && edge.dirY < 0 ? body.getHeight() - handle : 0f, handle, handle);
            resizeHandle.toFront();
        });
    }

    /** Covers the view after a drawing error, so that an old image is not taken for a live one. */
    private static Table stoppedMessage() {
        Table table = new Table();
        table.touchable = Touchable.childrenOnly;
        table.visible(VirtualScreenManager::isStopped);
        Label label = new Label("@virtualscreens.stopped", Styles.outlineLabel);
        label.setAlignment(Align.center);
        label.touchable = Touchable.disabled;
        table.add(label).row();
        TextButton retry = new TextButton("@virtualscreens.retry", CameraUi.rowStyle());
        retry.clicked(VirtualScreenManager::retry);
        Table back = new Table(CameraUi.PANEL);
        back.add(retry).size(120f, Device.isTouch() ? TOUCH_ROW : 34f);
        table.add(back).padTop(8f);
        return table;
    }

    private void layoutWindow() {
        clearChildren();
        add(header).growX().height(UiTheme.header).row();
        add(colorStrip).growX().height(UiTheme.strip).row();
        add(body).grow().pad(CameraUi.viewPad());
    }

    /** The corners that are rounded: all while floating, and none that would leave gaps at the edge of the screen. */
    private static int roundedCorners(Edge edge) {
        if (edge == null) return RoundDraw.ALL;
        if (!edge.isCorner()) return RoundDraw.NONE;
        if (edge.dirY > 0) return edge.dirX > 0 ? RoundDraw.BOTTOM_LEFT : RoundDraw.BOTTOM_RIGHT;
        return edge.dirX > 0 ? RoundDraw.TOP_LEFT : RoundDraw.TOP_RIGHT;
    }

    /** How far a rounded corner reaches into the view, in pixels. */
    private float cornerInset() {
        return (roundedCorners(edge) & RoundDraw.BOTTOM) == 0 ? 0f : CameraUi.viewRadius() * 0.3f;
    }

    private static float minWidth() {
        return Scl.scl(Device.isTouch() ? TOUCH_MIN_WINDOW_W : MIN_WINDOW_W);
    }

    private static float minHeight() {
        return Scl.scl(Device.isTouch() ? TOUCH_MIN_WINDOW_H : MIN_WINDOW_H);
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
        // There is no wheel on a touch screen, and nothing would give the focus back.
        if (Core.scene != null && viewport != null && !minimized && !Device.isTouch()) {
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
        if (previewEdge != null) drawSnapPreview();
        if (minimized) {
            super.draw();
            return;
        }
        boolean active = hovered || interacting || edge != null;
        float target = active || pinned ? 1f : 0f;
        activeAmount = UiTheme.glow ? Mathf.lerp(activeAmount, target, Math.min(1f, Time.delta * 0.2f)) : target;

        // Highlighted while pinned, the camera's color while used, otherwise a quiet color.
        Color highlight = pinned ? UiTheme.ACCENT : cameraColor;
        int corners = roundedCorners(edge);
        CameraUi.drawWindow(x, y, width, height, header.getHeight(), corners, highlight, activeAmount, color.a);
        super.draw();
        RoundDraw.ring(x, y, width, height, CameraUi.radius(), pinned || active ? Scl.scl(UiTheme.border) : CameraUi.quietBorder(),
                corners, pinned || active ? highlight : UiTheme.BORDER, color.a);
        Draw.reset();
    }

    public int getScreenId() {
        return screenId;
    }

    public boolean isPinned() {
        return pinned;
    }

    /** The edge this window takes up space at, or null if it floats or is in a desktop window. */
    Edge getSnapEdge() {
        return popout == null ? edge : null;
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

        Table menu = new Table(CameraUi.PANEL);
        menu.touchable = Touchable.enabled;
        menu.margin(6f);
        menu.add(pane).maxHeight(Math.min(320f, Device.height() * 0.6f / Scl.scl()));
        menu.pack();

        // Open under the button, kept on screen.
        Vec2 pos = followButton.localToStageCoordinates(new Vec2(0f, 0f))
                .sub(Core.scene.marginLeft, Core.scene.marginBottom);
        menu.setPosition(
                Mathf.clamp(pos.x, 0f, Math.max(0f, Device.width() - menu.getWidth())),
                Mathf.clamp(pos.y - menu.getHeight(), 0f, Math.max(0f, Device.height() - menu.getHeight()))
        );

        menu.update(() -> {
            boolean clickedOutside = false;
            if (Core.input.justTouched() || Core.input.keyTap(KeyCode.mouseRight)) {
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
        TextButton button = new TextButton(text, CameraUi.rowStyle());
        button.getLabel().setWrap(false);
        button.getLabel().setAlignment(Align.left);
        button.getLabelCell().padLeft(10f).padRight(10f);
        button.clicked(() -> {
            onClick.run();
            closeFollowMenu();
        });
        list.add(button).height(Device.isTouch() ? TOUCH_ROW : 34f).row();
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
        if (popout != null || !VirtualScreenManager.popoutsSupported()) return;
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
                    public void retryClicked() {
                        VirtualScreenManager.retry();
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

    /** Zooms by a pinch. The place between the fingers stays there, unless the camera is held in place. */
    private void pinch(float factor, float localX, float localY) {
        float before = zoom;
        zoom = Mathf.clamp(zoom * factor, 0.25f, 8f);
        if (pinned || followPlayerId != -1) return;
        float fromMiddleX = localX - viewport.getWidth() / 2f, fromMiddleY = localY - viewport.getHeight() / 2f;
        camX += fromMiddleX / before - fromMiddleX / zoom;
        camY += fromMiddleY / before - fromMiddleY / zoom;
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
            previewEdge = null;
            fullX = x;
            fullY = y;
            fullW = getWidth();
            fullH = getHeight();
            minimized = true;
            color.a = 1f;

            layoutTab();
            setSize(Scl.scl(TAB_W), Scl.scl(tabHeight()));
            placeTab();
        } else {
            minimized = false;
            background(null);
            layoutWindow();
            setBounds(fullX, fullY, fullW, fullH);
            applySnapBounds();
            invalidateHierarchy();
        }
    }

    private void layoutTab() {
        clearChildren();
        background(CameraUi.BAR);
        CameraUi.addTabMark(this, cameraColor);
        Button tab = new Button(CameraUi.rowStyle());
        Image eye = new Image(Icon.eyeOffSmall);
        eye.update(() -> eye.setColor(UiTheme.TEXT));
        tab.add(eye).size(20f).padLeft(8f).padRight(8f);
        tab.add(name()).growX().left();
        tab.clicked(manager::toggleVisibility);
        add(tab).grow();
    }

    /** Tabs stack down the right edge, one slot per camera, so they never overlap. */
    private void placeTab() {
        int slot = Math.max(0, manager.getWindows().indexOf(this, true));
        // Starts below the minimap, which is off by default on Android. Without it, tabs start higher to stay
        // clear of the block menu.
        float top = Device.isTouch() && !Core.settings.getBool("minimap") ? 60f : 200f;
        setPosition(Device.width() - getWidth(),
                Device.height() - Scl.scl(top + slot * (tabHeight() + 4f)));
    }

    private static float tabHeight() {
        return Device.isTouch() ? TOUCH_ROW : TAB_H;
    }

    /** Finds the edge a dragged window should snap to, from the mouse and the position it is pulled to. */
    private Edge findSnapEdge(float mouseX, float mouseY, float left, float bottom) {
        float screenW = Device.width(), screenH = Device.height();
        float near = Scl.scl(Device.isTouch() ? TOUCH_SNAP : SNAP_MOUSE), zone = Scl.scl(CORNER_ZONE);
        int dirX = side(mouseX, near, screenW), dirY = side(mouseY, near, screenH);
        if (dirX != 0 || dirY != 0) {
            // At one edge, being near its end is enough for the corner.
            if (dirX == 0) dirX = side(mouseX, zone, screenW);
            if (dirY == 0) dirY = side(mouseY, zone, screenH);
            return Edge.of(dirX, dirY);
        }

        // The window stops at the edge while the mouse goes on, so pushing it further also counts.
        float push = Scl.scl(SNAP_PUSH);
        dirX = left < -push ? -1 : left + getWidth() > screenW + push ? 1 : 0;
        dirY = bottom < -push ? -1 : bottom + getHeight() > screenH + push ? 1 : 0;
        return Edge.of(dirX, dirY);
    }

    /** -1 near the start of the screen, 1 near its end, otherwise 0. */
    private static int side(float position, float distance, float screen) {
        return position <= distance ? -1 : position >= screen - distance ? 1 : 0;
    }

    private void snapTo(Edge target) {
        floatW = getWidth();
        floatH = getHeight();
        edge = target;
        applySnapBounds();
    }

    private void applySnapBounds() {
        if (edge == null) return;
        findSnapBounds(edge, snapBounds);
        setBounds(snapBounds.x, snapBounds.y, snapBounds.width, snapBounds.height);
    }

    /** The area this window gets at an edge. Windows at the same edge share it evenly. */
    private void findSnapBounds(Edge target, Rect out) {
        float screenW = Device.width(), screenH = Device.height();
        int slots = 0, slot = 0;
        boolean leftUsed = false, rightUsed = false;
        for (VirtualScreenWindow win : manager.getWindows()) {
            if (win == this) {
                slot = slots++;
                continue;
            }
            Edge other = win.getSnapEdge();
            if (other == target) slots++;
            leftUsed |= other == Edge.left;
            rightUsed |= other == Edge.right;
        }

        float part = snapPart(target);
        if (target.isCorner()) {
            // Inside the free area, so it never covers a camera that fills an edge.
            manager.findFreeArea(out);
            float w = Math.max(out.width * part, Math.min(minWidth(), out.width));
            float h = Math.max(out.height * part, Math.min(minHeight(), out.height));
            float x = target.dirX < 0 ? out.x : out.x + out.width - w;
            float top = target.dirY < 0 ? out.y + h : out.y + out.height;
            h /= slots;
            out.set(x, top - h * (slot + 1), w, h);
            return;
        }
        if (target.isSide()) {
            // Two sides can never take more than the whole screen.
            boolean opposite = target == Edge.left ? rightUsed : leftUsed;
            float w = screenW * (opposite ? Math.min(part, 0.5f) : part);
            float h = screenH / slots;
            out.set(target == Edge.left ? 0f : screenW - w, screenH - h * (slot + 1), w, h);
            return;
        }
        float side = screenW * (leftUsed && rightUsed ? Math.min(part, 0.5f) : part);
        float from = leftUsed ? side : 0f, to = rightUsed ? screenW - side : screenW;
        // No useful room between the side windows, so cover them.
        if ((to - from) / slots < minWidth()) {
            from = 0f;
            to = screenW;
        }
        float w = (to - from) / slots, h = screenH * part;
        out.set(from + w * slot, target == Edge.bottom ? 0f : screenH - h, w, h);
    }

    private static String sizeSetting(Edge edge) {
        return edge.isCorner() ? CORNER_SETTING : SNAP_SETTING;
    }

    /** Part of the screen that windows snapped to this edge or corner take up. */
    private static float snapPart(Edge edge) {
        return Mathf.clamp(Core.settings.getInt(sizeSetting(edge), SNAP_DEFAULT), SNAP_MIN, SNAP_MAX) / 100f;
    }

    /** Shows where the window will go when it is dropped. */
    private void drawSnapPreview() {
        findSnapBounds(previewEdge, snapBounds);
        // Drawing happens in screen positions.
        snapBounds.x += Core.scene.marginLeft;
        snapBounds.y += Core.scene.marginBottom;
        int corners = roundedCorners(previewEdge);
        RoundDraw.fill(snapBounds.x, snapBounds.y, snapBounds.width, snapBounds.height, CameraUi.radius(), corners, cameraColor, 0.25f);
        RoundDraw.ring(snapBounds.x, snapBounds.y, snapBounds.width, snapBounds.height, CameraUi.radius(),
                Scl.scl(UiTheme.border), corners, cameraColor, 0.9f);
        Draw.reset();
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
            popout.setToolbar(new ExperimentalPopout.ToolbarState(pinned, followPlayerId != -1, assistEnabled(),
                    VirtualScreenManager.isStopped()));
        }
        nameTag.label.setText(name());
        if (followPlayerId == -1) {
            positionLabel.setText(World.toTile(camX) + ", " + World.toTile(camY));
        }

        // Keep snapped window fitted to viewport changes.
        applySnapBounds();
        if (Device.isTouch()) fitToScreen();

        // Unfocused floating windows fade only slightly while playing normally.
        float targetAlpha = (pinned || hovered || interacting || edge != null)
                ? 1f
                : Mathf.clamp(Core.settings.getInt("virtualscreens.opacity", 85) / 100f, 0.2f, 1f);
        color.a = Mathf.lerp(color.a, targetAlpha, Math.min(1f, delta * 10f));

        if (!statusText.isEmpty()) {
            overlayLabel.setText(statusText);
        } else {
            overlayLabel.setText(String.format("%.1fx", zoom));
        }
    }

    /** Keeps a floating window reachable after the device was turned. */
    private void fitToScreen() {
        if (edge != null || interacting || minimized) return;
        float w = Math.min(getWidth(), Device.width()), h = Math.min(getHeight(), Device.height());
        float left = Mathf.clamp(x, 0f, Device.width() - w), bottom = Mathf.clamp(y, 0f, Device.height() - h);
        if (w != getWidth() || h != getHeight() || left != x || bottom != y) setBounds(left, bottom, w, h);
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
        // Android screens have many small pixels, and weaker graphics chips to fill them.
        if (Device.isTouch()) renderView(vw, vh, VirtualCameraRenderer.TOUCH_MAX_SIZE, VirtualCameraRenderer.TOUCH_MAX_SIZE);
        else renderView(vw, vh, VirtualCameraRenderer.MAX_WIDTH, VirtualCameraRenderer.MAX_HEIGHT);
    }

    /** Draws the view for the given size. Above the limit, it is shrunk evenly, so it is not stretched. */
    private void renderView(int width, int height, int maxW, int maxH) {
        float shrink = Math.min(1f, Math.min((float) maxW / width, (float) maxH / height));
        cameraRenderer.render(camX, camY, zoom * shrink, Math.round(width * shrink), Math.round(height * shrink));
    }

    private void renderPopoutFrame() {
        // Skip a refresh rather than draw images faster than the desktop can show them.
        if (popoutFrameWaiting) return;
        int width = Math.max(1, popout.getViewWidth()), height = Math.max(1, popout.getViewHeight());
        renderView(width, height, POPOUT_MAX_W, POPOUT_MAX_H);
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

        // Nothing is told about tiles the darkness leaves (nearly) black. 3 is where the game stops lighting them.
        if (Vars.enableDarkness && Vars.world.getDarkness(tile.x, tile.y) >= 3f) return;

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
            if (Device.isTouch()) addListener(new TouchControls());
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
                        VirtualScreenWindow.this.toFront();
                        claimScrollFocus();
                        return true;
                    }
                    if (button == KeyCode.mouseLeft && !Device.isTouch()) {
                        VirtualScreenWindow.this.toFront();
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
            float alpha = parentAlpha * VirtualScreenWindow.this.color.a;
            int corners = roundedCorners(edge) & RoundDraw.BOTTOM;
            if (!VirtualScreenManager.isStopped() && cameraRenderer.hasFrame() && region != null && region.texture != null) {
                RoundDraw.image(region, x, y, width, height, CameraUi.viewRadius(), corners, alpha);
            } else {
                RoundDraw.fill(x, y, width, height, CameraUi.viewRadius(), corners, UiTheme.VIEW_EMPTY, alpha);
            }
            Draw.color();
        }
    }

    /** One finger moves the camera, two fingers zoom, and a tap is a click. */
    private class TouchControls extends InputListener {
        private static final int NONE = -1;

        private int first = NONE, second = NONE;
        private float firstX, firstY, secondX, secondY;
        /** Whether this touch has turned into a drag or pinch, and is no longer a tap. */
        private boolean moved = false;

        @Override
        public boolean touchDown(InputEvent event, float x, float y, int pointer, KeyCode button) {
            if (button != KeyCode.mouseLeft) return false;
            // The end of an earlier touch was missed.
            if (pointer == first || pointer == second) first = second = NONE;
            if (first == NONE) {
                first = pointer;
                firstX = x;
                firstY = y;
                moved = false;
            } else if (second == NONE) {
                second = pointer;
                secondX = x;
                secondY = y;
                moved = true;
            } else {
                return false;
            }
            interacting = true;
            toFront();
            return true;
        }

        @Override
        public void touchDragged(InputEvent event, float x, float y, int pointer) {
            if (pointer != first && pointer != second) return;
            if (second == NONE) {
                if (!moved && Mathf.dst(firstX, firstY, x, y) < Scl.scl(TAP_DISTANCE)) return;
                moved = true;
                pan(x - firstX, y - firstY);
                firstX = x;
                firstY = y;
                return;
            }

            float distance = Mathf.dst(firstX, firstY, secondX, secondY);
            float middleX = (firstX + secondX) / 2f, middleY = (firstY + secondY) / 2f;
            if (pointer == first) {
                firstX = x;
                firstY = y;
            } else {
                secondX = x;
                secondY = y;
            }
            float newMiddleX = (firstX + secondX) / 2f, newMiddleY = (firstY + secondY) / 2f;
            // A pinch zooms on a followed player, and only moving one finger stops following.
            if (followPlayerId == -1) pan(newMiddleX - middleX, newMiddleY - middleY);
            float smallest = Scl.scl(TAP_DISTANCE);
            pinch(Math.max(smallest, Mathf.dst(firstX, firstY, secondX, secondY)) / Math.max(smallest, distance),
                    newMiddleX, newMiddleY);
        }

        @Override
        public void touchUp(InputEvent event, float x, float y, int pointer, KeyCode button) {
            if (pointer == first) {
                // The other finger goes on as a normal drag.
                first = second;
                firstX = secondX;
                firstY = secondY;
                second = NONE;
            } else if (pointer == second) {
                second = NONE;
            } else {
                return;
            }
            if (first != NONE) return;
            interacting = false;
            if (!moved && !event.isTouchFocusCancel()) handleViewportClick(x, y);
        }
    }

    private class ResizeHandle extends Element {
        boolean handleHovered = false;

        ResizeHandle() {
            touchable = Touchable.enabled;
            addListener(new InputListener() {
                float startX, startY, startW, startH, startWinX, startWinY, startPart;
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
                    if (button != KeyCode.mouseLeft || (resizing && pointer != 0)) return false;
                    event.stop();
                    startX = event.stageX;
                    startY = event.stageY;
                    startW = VirtualScreenWindow.this.getWidth();
                    startH = VirtualScreenWindow.this.getHeight();
                    startWinX = VirtualScreenWindow.this.x;
                    startWinY = VirtualScreenWindow.this.y;
                    startPart = edge == null ? 0f : snapPart(edge);
                    resizing = true;
                    interacting = true;
                    VirtualScreenWindow.this.toFront();
                    claimScrollFocus();
                    return true;
                }

                @Override
                public void touchDragged(InputEvent event, float x, float y, int pointer) {
                    if (!resizing) return;
                    float dx = event.stageX - startX;
                    float dy = event.stageY - startY;
                    if (edge != null) {
                        // Follow the mouse with the side that faces the rest of the screen.
                        float partX = -edge.dirX * dx / Device.width();
                        float partY = -edge.dirY * dy / Device.height();
                        float part = startPart + (Math.abs(partX) > Math.abs(partY) ? partX : partY);
                        Core.settings.put(sizeSetting(edge), Mathf.clamp(Math.round(part * 100f), SNAP_MIN, SNAP_MAX));
                        applySnapBounds();
                        return;
                    }
                    float maxW = Math.min(VirtualCameraRenderer.MAX_WIDTH, Device.width() - startWinX);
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
            // Diagonal grip lines, turned towards the corner the handle is in.
            boolean flipX = edge != null && edge.dirX > 0, flipY = edge != null && edge.dirY < 0;
            for (float reach = 6f; reach <= 16f; reach += 5f) {
                Lines.line(gripX(reach, flipX), gripY(3f, flipY), gripX(3f, flipX), gripY(reach, flipY));
            }
            Draw.reset();
        }

        private float gripX(float inset, boolean flip) {
            return flip ? x + Scl.scl(inset) + cornerInset() : x + width - Scl.scl(inset) - cornerInset();
        }

        private float gripY(float inset, boolean flip) {
            return flip ? y + height - Scl.scl(inset) - cornerInset() : y + Scl.scl(inset) + cornerInset();
        }
    }
}
