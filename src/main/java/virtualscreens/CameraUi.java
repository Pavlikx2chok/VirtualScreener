package virtualscreens;

import arc.func.Prov;
import arc.graphics.Color;
import arc.scene.style.Drawable;
import arc.scene.style.TextureRegionDrawable;
import arc.scene.ui.ImageButton;
import arc.scene.ui.Tooltip;
import mindustry.gen.Tex;
import mindustry.graphics.Pal;
import mindustry.ui.Styles;

/** Colors and widgets shared by the camera windows, their tabs and the HUD bar. */
final class CameraUi {
    static final float BUTTON_SIZE = 32f;
    private static final float ICON_SIZE = 22f;

    static final Color PANEL = Color.valueOf("1d2029f2");
    static final Color VIEW_EMPTY = Color.valueOf("0f1117");
    static final Color BORDER = Color.valueOf("454b5c");
    static final Color TEXT_DIM = Color.valueOf("a3a9ba");
    private static final Color HOVER = Color.valueOf("3a4051");
    private static final Color PRESSED = Color.valueOf("4b5368");

    /** One color per camera, so windows, tabs and borders are easy to match up. */
    private static final Color[] CAMERA_COLORS = {
            Color.valueOf("6ecbf5"), Color.valueOf("ffb35c"), Color.valueOf("8ee07f"), Color.valueOf("d59bff")
    };

    private CameraUi() {
    }

    static Color cameraColor(int screenId) {
        return CAMERA_COLORS[screenId % CAMERA_COLORS.length];
    }

    static Drawable fill(Color color) {
        return ((TextureRegionDrawable) Tex.whiteui).tint(color);
    }

    /** A flat icon button. Its icon turns yellow while the button is checked. */
    static ImageButton iconButton(Drawable icon, Prov<CharSequence> tooltip, Runnable onClick) {
        ImageButton.ImageButtonStyle style = new ImageButton.ImageButtonStyle();
        style.up = Styles.none;
        style.over = fill(HOVER);
        style.down = fill(PRESSED);
        style.checked = fill(HOVER);
        style.disabled = Styles.none;
        style.imageUp = icon;
        style.imageUpColor = Color.white;
        style.imageCheckedColor = Pal.accent;
        style.imageDisabledColor = Color.gray;

        ImageButton button = new ImageButton(style);
        button.resizeImage(ICON_SIZE);
        button.clicked(onClick);
        button.addListener(new Tooltip(t -> {
            t.background(fill(PANEL)).margin(6f);
            t.label(tooltip);
        }));
        return button;
    }
}
