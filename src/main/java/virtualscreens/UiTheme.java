package virtualscreens;

import arc.Core;
import arc.graphics.Color;
import arc.math.Mathf;

/**
 * The look of the mod's interface: one of two fixed presets, or the player's own choices.
 *
 * <p>The colors are changed in place, and drawing code reads everything here each frame, so a new look shows
 * at once. Layouts depend on sizes, and have to be rebuilt when {@link #revision} changes.
 */
final class UiTheme {
    static final String PRESET_SETTING = "virtualscreens.uiPreset";
    static final String MODERN = "new", LEGACY = "legacy", CUSTOM = "custom";
    static final String[] PRESETS = {MODERN, LEGACY, CUSTOM};

    /** A number with its value in both presets. The new look is also where a custom one starts. */
    record Size(String key, int min, int max, int step, int modern, int legacy, String unit, int touchMin) {
        Size(String key, int min, int max, int step, int modern, int legacy, String unit) {
            this(key, min, max, step, modern, legacy, unit, min);
        }

        /** The smallest value that can be used here. Fingers need larger buttons than a mouse. */
        int lowest() {
            return Device.isTouch() ? touchMin : min;
        }

        int get() {
            int size = switch (preset) {
                case LEGACY -> legacy;
                case CUSTOM -> Mathf.clamp(Core.settings.getInt(key, modern), min, max);
                default -> modern;
            };
            return Math.max(size, lowest());
        }
    }

    record Toggle(String key, boolean modern, boolean legacy) {
        boolean get() {
            return switch (preset) {
                case LEGACY -> legacy;
                case CUSTOM -> Core.settings.getBool(key, modern);
                default -> modern;
            };
        }
    }

    /** A color setting. Its current value is kept in {@code color}. */
    record Paint(String key, String modern, String legacy, Color color) {
        Paint(String key, String modern, String legacy) {
            this(key, modern, legacy, new Color());
        }

        void refresh() {
            String hex = switch (preset) {
                case LEGACY -> legacy;
                case CUSTOM -> Core.settings.getString(key, modern);
                default -> modern;
            };
            try {
                Color.valueOf(color, hex);
            } catch (RuntimeException e) {
                Color.valueOf(color, modern);
            }
            color.a = 1f;
        }
    }

    private static final Size CORNERS = new Size("virtualscreens.ui.corners", 0, 24, 1, 14, 0, " px");
    private static final Size BUTTON_CORNERS = new Size("virtualscreens.ui.buttonCorners", 0, 100, 10, 100, 0, "%");
    private static final Size HEADER = new Size("virtualscreens.ui.header", 28, 60, 2, 40, 36, " px", 48);
    private static final Size BUTTON = new Size("virtualscreens.ui.button", 24, 56, 2, 32, 32, " px", 44);
    private static final Size BORDER_WIDTH = new Size("virtualscreens.ui.border", 1, 6, 1, 2, 2, " px");
    private static final Size STRIP = new Size("virtualscreens.ui.strip", 0, 8, 1, 3, 2, " px");
    static final Size[] SIZES = {CORNERS, BUTTON_CORNERS, HEADER, BUTTON, BORDER_WIDTH, STRIP};

    private static final Toggle GLOW = new Toggle("virtualscreens.ui.glow", true, false);
    private static final Toggle GRADIENT = new Toggle("virtualscreens.ui.gradient", true, false);
    private static final Toggle TAGS = new Toggle("virtualscreens.ui.tags", true, false);
    static final Toggle[] TOGGLES = {GLOW, GRADIENT, TAGS};

    private static final Paint BAR_PAINT = new Paint("virtualscreens.ui.barColor", "5e2750", "1d2029");
    private static final Paint PANEL_PAINT = new Paint("virtualscreens.ui.panelColor", "2a1124", "1d2029");
    private static final Paint BORDER_PAINT = new Paint("virtualscreens.ui.borderColor", "8a3f77", "454b5c");
    private static final Paint TEXT_PAINT = new Paint("virtualscreens.ui.textColor", "e6cbdd", "a3a9ba");
    private static final Paint ACCENT_PAINT = new Paint("virtualscreens.ui.accentColor", "ffd37f", "ffd37f");
    /** One color per camera, so windows, tabs and borders are easy to match up. */
    private static final Paint[] CAMERA_PAINTS = {
            new Paint("virtualscreens.ui.camera1", "e34a4a", "6ecbf5"),
            new Paint("virtualscreens.ui.camera2", "96e34a", "ffb35c"),
            new Paint("virtualscreens.ui.camera3", "4ae3e3", "8ee07f"),
            new Paint("virtualscreens.ui.camera4", "964ae3", "d59bff")
    };
    static final Paint[] PAINTS = {BAR_PAINT, PANEL_PAINT, BORDER_PAINT, TEXT_PAINT, ACCENT_PAINT,
            CAMERA_PAINTS[0], CAMERA_PAINTS[1], CAMERA_PAINTS[2], CAMERA_PAINTS[3]};

    // Kept up to date by refresh(). Do not change or copy these colors elsewhere.
    static final Color BAR = BAR_PAINT.color, PANEL = PANEL_PAINT.color, BORDER = BORDER_PAINT.color,
            TEXT = TEXT_PAINT.color, ACCENT = ACCENT_PAINT.color;
    /** Top of the bars. The same as {@link #BAR} without gradients. */
    static final Color BAR_TOP = new Color();
    static final Color HOVER = new Color(), PRESSED = new Color(), VIEW_EMPTY = new Color();

    /** How solid bars and panels are. */
    static final float PANEL_ALPHA = 0.95f;

    /** Sizes before interface scaling. */
    static float corners, header, button, border, strip;
    /** 0 for square buttons, 1 for round ones. */
    static float buttonCorners;
    /** Shadows, glowing borders and moving highlights. */
    static boolean glow;
    static boolean gradient;
    /** Whether camera names are shown on a pill in the camera's color. */
    static boolean tags;
    /** Changes whenever layouts have to be rebuilt. */
    static int revision = 0;

    private static String preset = MODERN;
    private static int layoutHash = 0;

    private UiTheme() {
    }

    static boolean isCustom() {
        return CUSTOM.equals(Core.settings.getString(PRESET_SETTING, MODERN));
    }

    static Color cameraColor(int screenId) {
        return CAMERA_PAINTS[screenId % CAMERA_PAINTS.length].color;
    }

    /** Registers the default values, which are those of the new look. */
    static void registerDefaults() {
        Core.settings.defaults(PRESET_SETTING, MODERN);
        for (Size size : SIZES) Core.settings.defaults(size.key, size.modern);
        for (Toggle toggle : TOGGLES) Core.settings.defaults(toggle.key, toggle.modern);
        for (Paint paint : PAINTS) Core.settings.defaults(paint.key, paint.modern);
    }

    /** Overwrites the custom look with a copy of a preset. */
    static void copyToCustom(boolean legacy) {
        for (Size size : SIZES) Core.settings.put(size.key, legacy ? size.legacy : size.modern);
        for (Toggle toggle : TOGGLES) Core.settings.put(toggle.key, legacy ? toggle.legacy : toggle.modern);
        for (Paint paint : PAINTS) Core.settings.put(paint.key, legacy ? paint.legacy : paint.modern);
    }

    /** Reads the settings. Called every frame, as they can also be changed by the reset button. */
    static void refresh() {
        String chosen = Core.settings.getString(PRESET_SETTING, MODERN);
        preset = LEGACY.equals(chosen) ? LEGACY : CUSTOM.equals(chosen) ? CUSTOM : MODERN;

        corners = CORNERS.get();
        buttonCorners = BUTTON_CORNERS.get() / 100f;
        button = BUTTON.get();
        // Buttons always fit in their bar.
        header = Math.max(HEADER.get(), button + 4f);
        border = BORDER_WIDTH.get();
        strip = STRIP.get();
        glow = GLOW.get();
        gradient = GRADIENT.get();
        tags = TAGS.get();

        for (Paint paint : PAINTS) paint.refresh();
        BAR_TOP.set(BAR).lerp(Color.white, gradient ? 0.16f : 0f);
        HOVER.set(BAR).lerp(Color.white, 0.18f);
        PRESSED.set(BAR).lerp(Color.white, 0.28f);
        VIEW_EMPTY.set(PANEL).lerp(Color.black, 0.47f);
        if (preset.equals(LEGACY)) {
            Color.valueOf(HOVER, "3a4051");
            Color.valueOf(PRESSED, "4b5368");
            Color.valueOf(VIEW_EMPTY, "0f1117");
        }

        int hash = 0;
        for (Size size : SIZES) hash = hash * 31 + size.get();
        for (Toggle toggle : TOGGLES) hash = hash * 31 + (toggle.get() ? 1 : 0);
        if (hash != layoutHash) {
            layoutHash = hash;
            revision++;
        }
    }
}
