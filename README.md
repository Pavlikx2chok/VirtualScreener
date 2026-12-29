<p align="center"><img src="icon.png" width="128" alt=""></p>

# Virtual Screener

Watch several parts of the map at once. Virtual Screener is a client-side
[Mindustry](https://github.com/Anuken/Mindustry) mod that adds up to 4 live camera windows,
so you can keep an eye on a factory, a front line or a build while you play somewhere else.

<p align="center">
  <img src="docs/images/factory-camera.gif" width="720" alt="A camera window showing a distant factory while the player stays somewhere else">
</p>

- **Live camera windows** that you can move, resize, zoom and pin in place.
- **Split screen:** drag a window to an edge of the screen and the main view moves into the space that is left.
- **Corner snapping:** drag a window to a corner to park it there, over the main view.
- **Desktop windows** (experimental, desktop only): move cameras out of the game, for example to a second monitor.
- **Android support:** touch controls made for tablets. Phones work too, but are experimental.
- **Works on any server:** it runs only on your side, and servers do not need it.
- **Respects fog of war:** cameras never show anything your team cannot see.

## Screenshots

**Split screen:** a camera snapped to the right edge, with the main view and the game's menus in the space that is left.

<img src="docs/images/split-screen.png" width="800" alt="The main view on the left and a snapped camera on the right">

**Zoomed out:** a pinned camera showing a large part of the map.

<img src="docs/images/map-overview.gif" width="720" alt="A pinned, zoomed out camera window over the main view">

## Requirements

- Mindustry v8 (build 160). The mod is built against v160.9.
- One of these devices:

| Device | Support |
| --- | --- |
| Desktop (Windows, Linux, macOS) | Full |
| Android tablet | Supported, with touch controls |
| Android phone | Experimental: there is little room for camera windows, and they can slow the game down |
| iPhone and iPad | Not possible: the game cannot load Java mods on iOS |

- Desktop windows are not available on macOS and Android. Everything else in the mod does not depend on them.

## Installation

**From the game:** open **Mods → Mod Browser**, search for *Virtual Screener* and install it.

**By hand:** download the `.jar` from the [latest release](../../releases/latest), then use
**Mods → Import Mod → Import File** in the game.

Restart the game afterwards. The same `.jar` works on desktop and Android.

## Controls

### Desktop

| Action | Input |
| --- | --- |
| Add a camera at your current view | <kbd>F4</kbd> |
| Hide or show all cameras (adds one if there are none) | <kbd>F2</kbd> |
| Move the camera | Right-drag inside its window |
| Zoom | Scroll inside its window |
| Move the window | Drag its title bar |
| Resize the window | Drag its corner |
| Snap the window | Drag it to an edge or corner of the screen |
| Unsnap the window | Drag its title bar away from the edge |

Both keys can be changed under **Settings → Virtual Screener** or in the game's controls settings. Hidden cameras collapse into small tabs.
A small bar on the left of the screen also adds and hides cameras, and can be dragged anywhere.

### Android

| Action | Touch |
| --- | --- |
| Add a camera at your current view | Tap **+** on the small bar on the left of the screen |
| Hide or show all cameras | Tap the eye on the bar, or a camera's tab |
| Move the camera | Drag inside its window with one finger |
| Zoom | Pinch inside its window |
| Move the window | Drag its title bar |
| Resize the window | Drag its corner |
| Snap the window | Drag it to an edge or corner of the screen |

Buttons are larger than on desktop, and cameras are kept inside the area that notches leave free.
The keys above also work with a keyboard connected.

### Desktop windows

In a desktop window, drag with the mouse to move the camera. Closing the window puts the
camera back in the game.

## Settings

Found under **Settings → Virtual Screener**.

| Setting | Default | What it does |
| --- | --- | --- |
| Camera refresh rate | 30 FPS (20 on Android) | Lower it if cameras slow the game down |
| Window opacity when not in use | 85% | Fades floating windows you are not using |
| Snapped window size | 50% | Part of the screen used by cameras at the edges |
| Corner window size | 50% | Part of the screen used by cameras in the corners |
| Split screen with snapped cameras | On | Moves the main view and the game's menus into the free part of the screen |
| Keys | <kbd>F4</kbd>, <kbd>F2</kbd> | Changes the keys that add and hide cameras (desktop only) |
| Style | New | How the mod looks, see below |
| Cheating pre-cautions | On | See below |
| Turn pre-cautions on when joining or hosting | On | Turns them back on for every multiplayer game |
| Show cameras in desktop windows | Off | Opens each camera in its own window outside the game (experimental, desktop only) |

### Styles

- **New:** rounded plum bars, glowing borders and a bright color for each camera.
- **Legacy:** the flat, dark look from before version 1.2.0.
- **Custom:** your own look. Choose the corner rounding, sizes, effects and every color. You can start
  from a copy of either of the other two.

A preview in the settings shows the result, and open cameras change at once.
Desktop windows keep their plain look.

### Cheating pre-cautions

The mod can also follow players with a camera and show information about a tile you click or tap in a
camera window. Some servers may see this as an unfair advantage and kick or ban you for it, so
both are unavailable until you turn **Cheating pre-cautions** off and accept the warning.
Fog of war still applies to them. Check the server's rules first.

<img src="docs/images/player-follow.gif" width="560" alt="A camera window following another player as they move and mine">

## Compatibility

- **Foo's Client:** current v8 builds are based on the same game version (160.9) and still contain
  all the game code this mod uses, so the two should work together.
- **Quality of life mods:** works with Auto Drill, Extended UI, UI Lib, Schematic Browser and CLaJ, tested
  together in regular play sessions. Virtual Screener adds no blocks, units or other content and does not
  replace the game's menus, so other interface, schematic and building mods should work too.
- **Mods that change drawing or the HUD:** these are the most likely to conflict. Things they draw
  over the map may not appear in camera windows. If the game's menus end up in the wrong place, turn off
  *Split screen with snapped cameras*.

The default keys, <kbd>F2</kbd> and <kbd>F4</kbd>, are not used by the game or by Foo's Client. Before version
1.2.1 they were <kbd>F8</kbd> and <kbd>F9</kbd>. Keys you changed yourself stay as they are.

Found a mod that does not work with this one? Please open an [issue](../../issues).

## Troubleshooting

- **Cameras slow down my phone or tablet.** Lower *Camera refresh rate*, make the windows smaller
  or use fewer of them.
- **Cameras freeze while I use a desktop window.** Turn off *Pause In Background* and
  *Fullscreen* in the game settings.
- **"Cameras stopped after a drawing error".** The windows show *Camera stopped*. Press *Retry* in
  any of them to start all cameras again. If it keeps happening, please open an [issue](../../issues)
  with your game version, your other mods and the game's log.

## Building

You need JDK 17 or newer. The Android SDK is not needed.

```sh
./gradlew clean deploy
```

The mod is written to `build/deploy/VirtualScreener-<version>.jar`, for both desktop and Android. Use `gradlew.bat` on Windows.

## License

Copyright (C) 2026 pavlo

Virtual Screener is free software under the [GNU General Public License v3.0](LICENSE),
the same license as Mindustry.
