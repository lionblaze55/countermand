# Countermand

A simultaneous-turn strategy game for Android and Linux. Both sides plan in secret, then both plans play out at the same moment. Its rules started from ARMED! by Sickhead Games (Windows Phone and Windows 8, 2012); the art, sound, maps, campaign and name are our own, and the rules go their own way wherever that plays better.

It is built for touch first. Mouse, keyboard and controllers come second.

## Status

The game is moving from a browser version to a native one on the same Kotlin base as Holotrace. Right now:

- `core/` holds the rules and the bots in plain Kotlin. The rules are checked against 117 recorded turns from the browser version and match it exactly. The bots finish matches on every map and their four levels rank in order.
- `reference/web/` is the complete, playable browser version (version 2.0.0). It is the reference the Kotlin code is checked against, and it goes away when the native game can do everything it can.
- Graphics, the touch interface, the campaign, the map editor, multiplayer and the updater are not ported yet. [docs/Porting.md](docs/Porting.md) has the order of work.

## Screenshots

From the browser version. The native game keeps this look.

![Desktop](docs/media/desktop.jpg)

![Phone](docs/media/phone.jpg)

## Features

- Plan, then watch: everyone gives orders at the same time, and a short action phase resolves them together.
- Hex maps with power stations to capture and concrete pads to build on.
- Six structures and seven vehicles with upgrades. Vehicles come from factories.
- Teams, free for all and co-op against bots, on maps for two to six players.

Planned for the native game: a campaign whose first mission teaches the game, a map editor, room-code and local-network play, and an updater.

## Building

Needs a JDK (17 or newer). Everything else is downloaded by the wrapper.

```
./gradlew :core:test      # replays the recorded matches against the Kotlin rules and plays bot matches
```

The browser version builds with Node, see `reference/web/build.mjs`.

## More

- [docs/Porting.md](docs/Porting.md): what is done, what comes next, and how the two versions are kept in step.
- [docs/Research.md](docs/Research.md): what is known about the original game and where each fact comes from.

## Third-party parts

kotlinx.serialization (Apache 2.0). The browser version uses three.js (MIT), Saira Semi Condensed (SIL Open Font License), ws (MIT) and Electron (MIT).
