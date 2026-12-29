# Countermand

A simultaneous-turn strategy game for Android and Linux. Both sides plan in secret, then both plans play out at the same moment. Its rules started from ARMED! by Sickhead Games (Windows Phone and Windows 8, 2012); the art, sound, maps, campaign and name are our own, and the rules go their own way wherever that plays better.

It is built for touch first. Mouse and keyboard come second.

## Layout

- `core/` is the whole game in plain Kotlin: rules, bots, maps, renderer, multiplayer, sound. It has no Android code, so it builds and tests on any computer.
- `shared/` holds the screens, written once in Compose and built into both versions.
- `app/` is the Android app and `pc/` the Linux version. Each adds only what its system needs: a window or an activity, sound output, and how an update is installed.
- `desktop/` runs the real game off-screen with made-up fingers and checks every screen. Nothing in it ships.
- `tools/` has the release scripts and the model baker, `site/` the website, `docs/` the wiki pages.

[docs/Development.md](docs/Development.md) says how the pieces fit together and how to check a change.

Downloads and a guide are on the [website](https://lionblaze55.github.io/countermand/).

## Screenshots

![An orbital strike being set](site/assets/shots/orders.webp)

![The build list](site/assets/shots/build-list.webp)

## Features

- Plan, then watch: everyone gives orders at the same time, and a short action phase resolves them together.
- Eight hex maps, up to 61 by 41 tiles, with power stations to capture and concrete pads to build on.
- Eight structures and eight vehicles with upgrades. Vehicles come from factories.
- A campaign of ten missions. The first one teaches the game step by step.
- Multiplayer for two to six players, in teams or every base for itself: by room code over the internet, on the local network, or passing one device round. Bots fill empty bases.
- Every battle is saved after each turn. Go on with it later, with bots or with friends; any player can open a shared battle again.
- Watch the last turn again, faster or slower.
- A map editor and a scenario editor made for touch. Scenarios have units, goals, messages and reinforcements, and like maps they can be played against bots and in multiplayer and sent to a friend as a file.
- Groups of vehicles and paths with several stops.

## Building

Needs a JDK (17 or newer). Everything else is downloaded by the wrapper.

```
./gradlew :core:test             # the rules, bots, rooms, maps and saved battles
./gradlew :pc:run                # the Linux version, in a window
./gradlew :desktop:run           # plays through every screen off-screen and saves pictures to desktop/out/
./gradlew :app:assembleRelease   # the Android app (needs the Android SDK); unsigned, see docs/Releasing.md
tools/pack-linux.sh              # the Linux download, with Java inside it
```

## More

- [docs/How-to-play.md](docs/How-to-play.md): the turn, energy, what to build, and the touch controls.
- [docs/Development.md](docs/Development.md): how the code is laid out, how to check a change, and the rules that must hold.
- [docs/Releasing.md](docs/Releasing.md): how a build is made and signed.
- [docs/Research.md](docs/Research.md): what is known about the original game and where each fact comes from.

## Third-party parts

kotlinx.serialization and kotlinx.coroutines (Apache 2.0), Jetpack Compose (Apache 2.0), and the Saira typeface (SIL Open Font License; the two weights in `shared/src/main/assets/fonts/` were cut from its variable font, licence beside them). The models are written with three.js (MIT) and stored as plain triangles by `tools/models/bake.mjs`; the game itself has no three.js.
