# Countermand

A simultaneous-turn strategy game for Android and Linux. Both sides plan in secret, then both plans play out at the same moment. Its rules started from ARMED! by Sickhead Games (Windows Phone and Windows 8, 2012); the art, sound, maps, campaign and name are our own, and the rules go their own way wherever that plays better.

It is built for touch first. Mouse, keyboard and controllers come second.

## Status

The game is moving from a browser version to a native one on the same Kotlin base as Holotrace. Right now:

- `core/` holds the rules and the bots in plain Kotlin. The rules are checked against 117 recorded turns from the browser version and match it exactly. The bots finish matches on every map and their four levels rank in order.
- `reference/web/` is the browser version (2.0.0) the game grew out of. Everything it could do is in the native game now; it stays as the reference the Kotlin rules are checked against.
- `app/` is the Android app: battles against bots, a campaign, multiplayer by room code or on the local network, and a map editor, with the browser version's models, terrain, lighting and buttons. It updates itself from the releases here.
- `pc/` is the Linux version: the same game and screens in a window, with mouse, keyboard, sound and its own updater.
- [docs/Porting.md](docs/Porting.md) has how the pieces fit together and what was checked.

Downloads and a guide are on the [website](https://lionblaze55.github.io/countermand/).

## Screenshots

![An orbital strike being set](site/assets/shots/orders.webp)

![The build list](site/assets/shots/build-list.webp)

## Features

- Plan, then watch: everyone gives orders at the same time, and a short action phase resolves them together.
- Eight hex maps, up to 61 by 41 tiles, with power stations to capture and concrete pads to build on.
- Six structures and seven vehicles with upgrades. Vehicles come from factories.
- A campaign of seven missions. The first one teaches the game step by step.
- Multiplayer for two to six players, in teams or every base for itself: by room code over the internet, on the local network, or passing one device round. Bots fill empty bases.
- Every battle is saved after each turn. Go on with it later, with bots or with friends; any player can open a shared battle again.
- Watch the last turn again, faster or slower.
- A map editor made for touch, for maps and for scenarios with units already on them, with your maps playable against bots and in multiplayer.
- Groups of vehicles and paths with several stops.

## Building

Needs a JDK (17 or newer). Everything else is downloaded by the wrapper.

```
./gradlew :core:test      # replays the recorded matches against the Kotlin rules and plays bot matches
./gradlew :desktop:run    # plays a battle off-screen through the game's own touch code and saves pictures, buttons included, to desktop/out/
./gradlew :app:assembleRelease   # the Android app (needs the Android SDK); unsigned, see docs/Releasing.md
./gradlew :pc:run         # the Linux version, in a window
tools/pack-linux.sh       # the Linux download, with Java inside it
```

The browser version builds with Node, see `reference/web/build.mjs`.

## More

- [docs/How-to-play.md](docs/How-to-play.md): the turn, energy, what to build, and the touch controls.
- [docs/Porting.md](docs/Porting.md): what is done, what comes next, and how the two versions are kept in step.
- [docs/Releasing.md](docs/Releasing.md): how a build is made and signed.
- [docs/Research.md](docs/Research.md): what is known about the original game and where each fact comes from.

## Third-party parts

kotlinx.serialization and kotlinx.coroutines (Apache 2.0), Jetpack Compose (Apache 2.0), and the Saira typeface (SIL Open Font License; the two weights in `shared/src/main/assets/fonts/` were cut from its variable font, licence beside them). The models are written with three.js (MIT) and stored as plain triangles by `tools/models/bake.mjs`; the game itself has no three.js. The browser version also uses Saira Semi Condensed (SIL Open Font License), ws (MIT) and Electron (MIT).
