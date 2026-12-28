package virtualscreens;

import arc.Core;
import arc.func.Prov;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.scene.Element;
import arc.scene.event.Touchable;
import arc.scene.style.BaseDrawable;
import arc.scene.style.Drawable;
import arc.scene.ui.ImageButton;
import arc.scene.ui.Label;
import arc.scene.ui.TextButton;
import arc.scene.ui.Tooltip;
import arc.scene.ui.layout.Scl;
import arc.scene.ui.layout.Table;
import arc.util.Time;
import mindustry.ui.Styles;

/** Widgets and drawing shared by the camera windows, their tabs, the HUD bar and the settings preview. */
final class CameraUi {
    /** Icon size as part of the button size. */
    private static final float ICON_PART = 22f / 32f;
    private static final float GLOW_SIZE = 14f;

    /** Floating panels, such as menus and tooltips. */
    static final Drawable PANEL = new Live((x, y, w, h, alpha) ->
            panel(x, y, w, h, RoundDraw.ALL, UiTheme.PANEL, UiTheme.PANEL, alpha));
    /** A bar that may lie against the edge of the screen. Corners that touch the edge stay square. */
    static final Drawable BAR = new Live((x, y, w, h, alpha) ->
            panel(x, y, w, h, screenCorners(x, y, w, h), UiTheme.BAR_TOP, UiTheme.BAR, alpha));
    /** Dark background for text over a camera view. */
    static final Drawable BADGE = new Live((x, y, w, h, alpha) ->
            RoundDraw.fill(x, y, w, h, radius(), RoundDraw.ALL, Color.black, 0.6f * alpha));
    private static final Drawable HOVER = button(UiTheme.HOVER);
    private static final Drawable PRESSED = button(UiTheme.PRESSED);

    private interface Painter {
        void draw(float x, float y, float w, float h, float alpha);
    }

    /** A background that reads the theme whenever it is drawn. */
    private static class Live extends BaseDrawable {
        private final Painter painter;

        Live(Painter painter) {
            this.painter = painter;
        }

        @Override
        public void draw(float x, float y, float w, float h) {
            painter.draw(x, y, w, h, Draw.getColor().a);
        }
    }

    private CameraUi() {
    }

    private static Drawable button(Color color) {
        return new Live((x, y, w, h, alpha) ->
                RoundDraw.fill(x, y, w, h, Math.min(w, h) / 2f * UiTheme.buttonCorners, RoundDraw.ALL, color, alpha));
    }

    /** Corner radius of windows and panels, in pixels. */
    static float radius() {
        return Scl.scl(UiTheme.corners);
    }

    /** Whether tabs and bars are drawn as shapes of their own, instead of as flat boxes. */
    private static boolean isShaped() {
        return UiTheme.corners > 0f || UiTheme.glow;
    }

    private static void panel(float x, float y, float w, float h, int corners, Color top, Color bottom, float alpha) {
        if (UiTheme.glow) RoundDraw.glow(x, y, w, h, radius(), Scl.scl(GLOW_SIZE * 0.7f), Color.black, 0.35f * alpha);
        RoundDraw.fill(x, y, w, h, radius(), corners, top, bottom, UiTheme.PANEL_ALPHA * alpha);
        if (isShaped()) RoundDraw.ring(x, y, w, h, radius(), quietBorder(), corners, UiTheme.BORDER, alpha);
    }

    /** The corners that do not touch the edge of the screen. */
    static int screenCorners(float x, float y, float w, float h) {
        int corners = RoundDraw.ALL;
        if (x < 1f) corners &= ~(RoundDraw.TOP_LEFT | RoundDraw.BOTTOM_LEFT);
        if (y < 1f) corners &= ~RoundDraw.BOTTOM;
        if (x + w > Core.graphics.getWidth() - 1f) corners &= ~(RoundDraw.TOP_RIGHT | RoundDraw.BOTTOM_RIGHT);
        if (y + h > Core.graphics.getHeight() - 1f) corners &= ~RoundDraw.TOP;
        return corners;
    }

    /** Border width of things that are not in use, in pixels. */
    static float quietBorder() {
        return Scl.scl(Math.max(1f, UiTheme.border - 1f));
    }

    /** Space between the edge of a window and its view. The border must fit in it. */
    static float viewPad() {
        return Math.max(2f, UiTheme.border);
    }

    /**
     * Draws the background of a window. The glow goes from a plain shadow at 0 to the camera's color at 1.
     */
    static void drawWindow(float x, float y, float w, float h, float headerH, int corners, Color color, float glow, float alpha) {
        // Only floating windows have free space around them.
        if (UiTheme.glow && corners == RoundDraw.ALL) {
            float blur = Scl.scl(GLOW_SIZE);
            RoundDraw.glow(x, y, w, h, radius(), blur, Color.black, 0.4f * (1f - glow) * alpha);
            if (glow > 0.01f) RoundDraw.glow(x, y, w, h, radius(), blur, color, 0.6f * glow * alpha);
        }
        float split = y + h - headerH;
        RoundDraw.fill(x, split, w, headerH, radius(), corners & RoundDraw.TOP,
                UiTheme.BAR_TOP, UiTheme.BAR, UiTheme.PANEL_ALPHA * alpha);
        RoundDraw.fill(x, y, w, h - headerH, radius(), corners & RoundDraw.BOTTOM, UiTheme.PANEL, UiTheme.PANEL_ALPHA * alpha);
    }

    /** Radius that keeps a view parallel to the rounded window around it. */
    static float viewRadius() {
        return Math.max(0f, radius() - Scl.scl(viewPad()));
    }

    /** The line in the camera's color under a header. While the window is used, a highlight runs along it. */
    static void drawStrip(float x, float y, float w, float h, Color color, float highlight, float alpha) {
        if (h <= 0f) return;
        RoundDraw.fade(x, y, w, h, color, alpha, UiTheme.gradient ? 0.2f * alpha : alpha);
        if (!UiTheme.glow || highlight <= 0.01f) return;
        float reach = w * 0.2f;
        float middle = (Time.globalTime / 150f) % 1f * (w + reach * 2f) - reach;
        float from = Math.max(0f, middle - reach), to = Math.min(w, middle + reach);
        float peak = 0.8f * highlight * alpha;
        if (middle > 0f && middle < w) {
            RoundDraw.fade(x + from, y, middle - from, h, Color.white, peak * (1f - (middle - from) / reach), peak);
            RoundDraw.fade(x + middle, y, to - middle, h, Color.white, peak, peak * (1f - (to - middle) / reach));
        }
    }

    /** A dot in a camera's color. A dark rim keeps it visible on a bar of a similar color. */
    static void drawDot(float centerX, float centerY, float radius, Color color, float alpha) {
        RoundDraw.circle(centerX, centerY, radius + Scl.scl(1.5f), UiTheme.VIEW_EMPTY, alpha);
        RoundDraw.circle(centerX, centerY, radius, color, alpha);
    }

    /** A camera's name: on a pill in its color, or as plain text in that color. */
    static class NameTag extends Table {
        final Label label = new Label("", Styles.defaultLabel);

        NameTag(Color color) {
            touchable = Touchable.disabled;
            background(new Live((x, y, w, h, alpha) -> {
                if (!UiTheme.tags) return;
                RoundDraw.fill(x, y, w, h, UiTheme.corners > 0f ? h / 2f : 0f, RoundDraw.ALL, color, alpha);
            }));
            add(label);
            update(() -> label.setColor(UiTheme.tags ? Color.white : color));
            applySizes();
        }

        /** Has to be called when the theme's revision changes. */
        void applySizes() {
            // Outlined text can be read on any color.
            label.setStyle(UiTheme.tags ? Styles.outlineLabel : Styles.defaultLabel);
            float side = UiTheme.tags ? 9f : 0f;
            margin(0f, side, 0f, side);
            invalidateHierarchy();
        }
    }

    /** An icon button. Its icon is highlighted while the button is checked. */
    static ImageButton iconButton(Drawable icon, Prov<CharSequence> tooltip, Runnable onClick) {
        ImageButton.ImageButtonStyle style = new ImageButton.ImageButtonStyle();
        style.up = Styles.none;
        style.over = HOVER;
        style.down = PRESSED;
        style.checked = HOVER;
        style.disabled = Styles.none;
        style.imageUp = icon;
        style.imageUpColor = Color.white;
        style.imageCheckedColor = UiTheme.ACCENT;
        style.imageDisabledColor = Color.gray;

        ImageButton button = new ImageButton(style);
        sizeIcon(button);
        button.clicked(onClick);
        button.addListener(new Tooltip(t -> {
            t.background(PANEL).margin(6f);
            t.label(tooltip);
        }));
        return button;
    }

    /** Fits the icon to the button size of the theme. */
    static void sizeIcon(ImageButton button) {
        button.resizeImage(UiTheme.button * ICON_PART);
    }

    /** Style for rows in menus and for tabs. */
    static TextButton.TextButtonStyle rowStyle() {
        TextButton.TextButtonStyle style = new TextButton.TextButtonStyle(Styles.cleart);
        if (isShaped()) {
            style.up = Styles.none;
            style.over = HOVER;
            style.down = PRESSED;
        }
        return style;
    }

    /** Marks a tab with its camera's color: a dot, or a stripe down the side of a flat tab. */
    static void addTabMark(Table tab, Color cameraColor) {
        boolean dot = isShaped();
        tab.add(new Element() {
            @Override
            public void draw() {
                float alpha = parentAlpha * color.a;
                if (dot) drawDot(x + width / 2f, y + height / 2f, Scl.scl(5f), cameraColor, alpha);
                else RoundDraw.fill(x, y, width, height, 0f, RoundDraw.NONE, cameraColor, alpha);
            }
        }).width(dot ? 14f : 4f).growY().padLeft(dot ? 8f : 0f);
    }
}
