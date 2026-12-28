package virtualscreens;

import arc.Core;
import mindustry.Vars;

/**
 * What the mod needs to know about the device it runs on.
 *
 * <p>On Android the interface is kept clear of notches and rounded corners, so its area can be smaller than
 * the screen. Windows and bars are placed in that area, with 0, 0 at its bottom left corner.
 */
final class Device {
    /** Android's own limit between phones and tablets: the shorter side in density-independent pixels. */
    private static final float TABLET_MIN_SIDE = 600f;

    private Device() {
    }

    /** Whether the mod is used with fingers. Always the case on Android, and never on desktop. */
    static boolean isTouch() {
        return Vars.mobile;
    }

    /** Phones work, but are experimental: the mod is made for tablets first. */
    static boolean isPhone() {
        float shortSide = Math.min(Core.graphics.getWidth(), Core.graphics.getHeight());
        return isTouch() && shortSide / Math.max(0.1f, Core.graphics.getDensity()) < TABLET_MIN_SIDE;
    }

    /** Width of the area for the interface, in pixels. */
    static float width() {
        return Core.graphics.getWidth() - Core.scene.marginLeft - Core.scene.marginRight;
    }

    /** Height of the area for the interface, in pixels. */
    static float height() {
        return Core.graphics.getHeight() - Core.scene.marginTop - Core.scene.marginBottom;
    }
}
