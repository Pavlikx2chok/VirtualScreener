package virtualscreens;

import arc.Core;
import arc.graphics.Color;
import arc.scene.Element;
import arc.scene.event.Touchable;
import arc.scene.ui.Button;
import arc.scene.ui.Label;
import arc.scene.ui.TextButton;
import arc.scene.ui.layout.Scl;
import arc.scene.ui.layout.Table;
import mindustry.Vars;
import mindustry.gen.Icon;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.SettingsMenuDialog.SettingsTable;

/** The part of the settings that changes how the mod looks. Most of it is only shown for the custom look. */
final class StyleSettings {
    private static final float ROW_WIDTH = 500f;

    private StyleSettings() {
    }

    static void addTo(SettingsTable table) {
        UiTheme.registerDefaults();
        table.pref(new PresetSetting());
        table.pref(new PreviewSetting());
        table.pref(new CopySetting());
        for (UiTheme.Size size : UiTheme.SIZES) table.pref(new CustomSize(size));
        for (UiTheme.Toggle toggle : UiTheme.TOGGLES) table.pref(new CustomToggle(toggle));
        for (UiTheme.Paint paint : UiTheme.PAINTS) table.pref(new CustomColor(paint));
    }

    /** Shows or hides the custom settings. Posted, as this is called by a button that will be replaced. */
    private static void rebuildLater(SettingsTable table) {
        Core.app.post(table::rebuild);
    }

    private static float rowWidth() {
        return Math.min(Core.graphics.getWidth() / 1.2f / Scl.scl(), ROW_WIDTH);
    }

    private static class PresetSetting extends SettingsTable.Setting {
        PresetSetting() {
            super(UiTheme.PRESET_SETTING);
        }

        @Override
        public void add(SettingsTable table) {
            Table row = new Table();
            row.add(title).left().padRight(12f).growX();
            for (String preset : UiTheme.PRESETS) {
                TextButton button = new TextButton(Core.bundle.get("virtualscreens.preset." + preset), Styles.flatTogglet);
                button.clicked(() -> {
                    Core.settings.put(UiTheme.PRESET_SETTING, preset);
                    rebuildLater(table);
                });
                button.update(() -> button.setChecked(
                        preset.equals(Core.settings.getString(UiTheme.PRESET_SETTING, UiTheme.MODERN))));
                row.add(button).size(100f, 40f);
            }
            table.add(row).width(rowWidth()).left().padTop(4f).row();
        }
    }

    /** A small camera window without a camera, as real ones cannot be seen from the settings. */
    private static class PreviewSetting extends SettingsTable.Setting {
        PreviewSetting() {
            super(null);
        }

        @Override
        public void add(SettingsTable table) {
            Table holder = new Table();
            int[] revision = {UiTheme.revision};
            holder.add(new Preview()).size(340f, 150f);
            holder.update(() -> {
                if (revision[0] == UiTheme.revision) return;
                revision[0] = UiTheme.revision;
                holder.clearChildren();
                holder.add(new Preview()).size(340f, 150f);
            });
            table.add(holder).width(rowWidth()).left().pad(20f, 0f, 20f, 0f).row();
        }
    }

    private static class Preview extends Table {
        private final Table header = new Table();

        Preview() {
            touchable = Touchable.disabled;
            Color color = UiTheme.cameraColor(0);
            CameraUi.NameTag tag = new CameraUi.NameTag(color);
            tag.label.setText(Core.bundle.format("virtualscreens.camera", 1));
            Label position = new Label("120, 85", Styles.defaultLabel);
            position.update(() -> position.setColor(UiTheme.TEXT));
            header.add(tag).padLeft(10f).padRight(8f);
            header.add(position).growX().left();
            // One looks used, to show the highlight color.
            Button pin = CameraUi.iconButton(Icon.lockSmall, () -> "", () -> {
            });
            pin.setChecked(true);
            header.add(pin).size(UiTheme.button).padRight(2f);
            header.add(CameraUi.iconButton(Icon.cancelSmall, () -> "", () -> {
            })).size(UiTheme.button).padRight(headerEnd());

            add(header).growX().height(UiTheme.header).row();
            add(new Element() {
                @Override
                public void draw() {
                    CameraUi.drawStrip(x, y, width, height, UiTheme.cameraColor(0), 1f, parentAlpha);
                }
            }).growX().height(UiTheme.strip).row();
            add(new Element() {
                @Override
                public void draw() {
                    RoundDraw.fill(x, y, width, height, CameraUi.viewRadius(), RoundDraw.BOTTOM, UiTheme.VIEW_EMPTY, parentAlpha);
                    // All camera colors, to choose them side by side.
                    for (int i = 0; i < VirtualScreenManager.MAX_SCREENS; i++) {
                        float step = width / VirtualScreenManager.MAX_SCREENS;
                        CameraUi.drawDot(x + step * (i + 0.5f), y + height / 2f, Scl.scl(11f), UiTheme.cameraColor(i), parentAlpha);
                    }
                }
            }).grow().pad(CameraUi.viewPad());
        }

        @Override
        public void draw() {
            float alpha = parentAlpha * color.a;
            CameraUi.drawWindow(x, y, width, height, header.getHeight(), RoundDraw.ALL, UiTheme.cameraColor(0), 1f, alpha);
            super.draw();
            RoundDraw.ring(x, y, width, height, CameraUi.radius(), Scl.scl(UiTheme.border), RoundDraw.ALL,
                    UiTheme.cameraColor(0), alpha);
        }
    }

    /** Space after the last header button, so it stays clear of a rounded corner. */
    static float headerEnd() {
        return 2f + UiTheme.corners * 0.3f;
    }

    private static class CopySetting extends SettingsTable.Setting {
        CopySetting() {
            super(null);
        }

        @Override
        public void add(SettingsTable table) {
            if (!UiTheme.isCustom()) return;
            Table row = new Table();
            row.add("@virtualscreens.copyFrom").left().padRight(12f).growX();
            for (String preset : new String[]{UiTheme.MODERN, UiTheme.LEGACY}) {
                row.button(Core.bundle.get("virtualscreens.preset." + preset), Styles.flatt, () -> {
                    UiTheme.copyToCustom(preset.equals(UiTheme.LEGACY));
                    rebuildLater(table);
                }).size(100f, 40f);
            }
            table.add(row).width(rowWidth()).left().padTop(4f).row();
        }
    }

    private static class CustomSize extends SettingsTable.SliderSetting {
        CustomSize(UiTheme.Size size) {
            super(size.key(), Math.max(size.modern(), size.lowest()), size.lowest(), size.max(), size.step(), i -> i + size.unit(), i -> {
            });
        }

        @Override
        public void add(SettingsTable table) {
            if (UiTheme.isCustom()) super.add(table);
        }
    }

    private static class CustomToggle extends SettingsTable.CheckSetting {
        CustomToggle(UiTheme.Toggle toggle) {
            super(toggle.key(), toggle.modern(), null);
        }

        @Override
        public void add(SettingsTable table) {
            if (UiTheme.isCustom()) super.add(table);
        }
    }

    /** A color that opens the game's color picker. */
    private static class CustomColor extends SettingsTable.Setting {
        private final UiTheme.Paint paint;

        CustomColor(UiTheme.Paint paint) {
            super(paint.key());
            this.paint = paint;
        }

        @Override
        public void add(SettingsTable table) {
            if (!UiTheme.isCustom()) return;
            Button button = new Button(CameraUi.rowStyle());
            button.add(title).left().growX().padLeft(8f);
            button.add(new Element() {
                @Override
                public void draw() {
                    float radius = Math.min(CameraUi.radius(), height / 2f);
                    RoundDraw.fill(x, y, width, height, radius, RoundDraw.ALL, paint.color(), parentAlpha);
                    RoundDraw.ring(x, y, width, height, radius, Scl.scl(1f), RoundDraw.ALL, Color.white, 0.5f * parentAlpha);
                }
            }).size(70f, 26f).padRight(8f);
            button.clicked(() -> Vars.ui.picker.show(paint.color(), false,
                    color -> Core.settings.put(paint.key(), color.toString().substring(0, 6))));
            table.add(button).width(rowWidth()).height(40f).left().padTop(4f).row();
        }
    }
}
