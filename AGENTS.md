# Virtual Screener

A client-side Java mod for Mindustry (v160.9) that adds up to 4 picture-in-picture
camera windows for watching builds, units, factories or map areas. It runs on desktop and Android.
F2 hides the windows (they collapse into small tabs) or restores them, F4 adds one.

## Layout

All sources are in `src/main/java/virtualscreens/`.

| File | Role |
| --- | --- |
| `VirtualScreenerMod.java` | Entry point: keybinds, settings, HUD bar, event hooks |
| `VirtualScreenManager.java` | Window list, refresh throttling, render error handling |
| `VirtualCameraRenderer.java` | Renders one world view into an off-screen framebuffer |
| `BlockViewSwap.java` | Gives cameras their own visible-block lists (private game fields, by reflection) |
| `VirtualScreenWindow.java` | Window UI: drag, resize, pin, snap, follow, click info |
| `SplitView.java` | Split screen: moves the main view (only while drawing) and the game's HUD into the area snapped cameras leave free |
| `Device.java` | Touch and phone detection, and the area for the interface without notches |
| `UiTheme.java` | The New, Legacy and Custom looks: all colors, sizes and effects, read from the settings every frame |
| `StyleSettings.java` | Settings rows for the look: preset buttons, preview, custom sizes and colors |
| `RoundDraw.java` | Smooth rounded shapes, outlines, glows and gradients |
| `CameraUi.java` | Shared widgets and backgrounds for windows, tabs, the HUD bar and the preview |
| `ExperimentalPopout.java` | Shows one camera in its own desktop window (Swing); used when the popout setting is on |

`bundles/bundle.properties` holds setting names, tooltips and messages.
`mod.hjson` is the mod metadata. `build.gradle` holds the game and Arc dependencies.
`icon.png` is the icon shown in the mod list and mod browser.
`.github/workflows/` builds every push, and publishes a release for every version tag.

## Android

Tablets come first and phones are experimental. iOS cannot load Java mods.

- The `dex` task in `build.gradle` adds the `classes.dex` that Android loads instead of the class files.
- Android has no Swing or AWT. Only `ExperimentalPopout` may use them, and it must not be loaded there:
  check `VirtualScreenManager.popoutsSupported()` first.
- Touch behaviour depends on `Device.isTouch()`. Touches arrive as `KeyCode.mouseLeft` with a pointer number,
  and there is no hovering.
- Use `Device.width()` and `Device.height()` to place interface elements, not `Core.graphics`. Element positions
  start at the safe area's corner, while `event.stageX` and drawing use the whole screen.

## After every change to the mod

1. Raise the patch version by 0.0.1 (for example 1.0.6 to 1.0.7, 1.0.9 to 1.1.0) in **both**
   `mod.hjson` (`version`) and `build.gradle` (`version`). They must match.
2. Rebuild: `./gradlew clean deploy`
3. Check that the build succeeds and `build/deploy/VirtualScreener-<version>.jar` exists.

This applies to changes to code, metadata or the build. Documentation-only edits
do not need a new version.

The build does not install the mod. To test it, close Mindustry, then replace the old
`VirtualScreener-*.jar` in `~/.local/share/Mindustry/mods/` with the new one.

There are no automated tests; behaviour has to be checked in the game.

## Releasing

The Mindustry mod browser finds the repository by its `mindustry-mod` topic and installs the JAR
from the latest GitHub release. To release, push a tag that matches the version, such as `v1.1.9`.
The release workflow stops if the tag and the two version numbers differ.
Update `README.md` when controls or settings change.

## Rules for the code

- Stay client-side: keep `hidden: true`, add no content and send no network packets.
- Never reveal what the player's team cannot see. Camera views, click info and
  player-follow must respect fog of war and darkness.
- "Cheating pre-cautions" (`virtualscreens.precautions`) is on by default. While on, player
  following and tile inspection are unavailable and their buttons are not shown. Turning it
  off requires accepting a warning. Joining or hosting multiplayer turns it back on, unless
  `virtualscreens.precautionsOnMultiplayer` is off.
- Rendering a camera view must restore the game's camera, scale, `Draw` state, effect buffer and
  block lists, also after an error. When updating the game version, check that the fields in
  `BlockViewSwap`, the `SpriteBatch` fields in `VirtualCameraRenderer.resetDrawing` and
  `InputHandler.group` (used in `SplitView`) still exist.
- `renderWorldLayers` mirrors the game's `Renderer.draw()`, so new main-view layers do not
  appear in camera views automatically. Compare the two when updating the game version.
  Bloom, pixelation and HUD overlays are left out on purpose.
