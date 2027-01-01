# Development

How the project is put together, how to check a change, and the few rules that must not be broken.

## Layout

| Where | What it is |
|---|---|
| `core/` | The whole game in plain Kotlin, with no Android code, so it builds and tests anywhere. `sim` is the rules, `data` the numbers and maps, `ai` the bots, `gfx` the renderer, `game` what a finger does and everything a battle needs around the rules (see below), `net` multiplayer and the updater, `audio` sound and music. |
| `shared/` | The screens, in Compose (`src/main`), built into the three modules below. `src/desktop` is what the Linux version and the checks share: OpenGL through LWJGL and the main-thread queue. |
| `app/` | Android: the activity, sound output, how an update is installed. |
| `pc/` | Linux: the window, mouse and keyboard, sound, how an update is installed. |
| `desktop/` | The checks. It runs the real game off-screen, with the real screens over it and made-up fingers, and saves pictures to `desktop/out/`. Nothing here ships. |
| `site/`, `docs/` | The website. Every file in `docs/` becomes a wiki page (`site/build.py`). |
| `tools/` | Release scripts, the icon, the huge map, and the models with their baker. |

The screens in `shared/ui`:

| File | What is in it |
|---|---|
| `Theme.kt` | Colours, type sizes, buttons |
| `Parts.kt` | Pieces used on several screens: panels, lists, choices, map pictures |
| `GameUi.kt` | The main menu, and which screen is showing |
| `Setup.kt` | Setting up a battle: the map, players and rules pages, the same in a room and on one device |
| `Sides.kt` | A side on any screen: its letter, the map with the bases, and its line with level, team and buttons |
| `BattleUi.kt` | A battle: what stands along the edges of the board, and what goes where on which screen |
| `LessonUi.kt` | What a lesson adds to the battle: the coach's panel, and the marker on what to press next |
| `BattlePanels.kt` | What opens during a battle: the unit card, the build list, goals, the menu, the end |
| `NetUi.kt` | Multiplayer: hosting, joining, and the room around the pages of `Setup.kt` |
| `EditUi.kt` | The map editor, and what it shares with the scenario editor |
| `SceneUi.kt` | The scenario editor |
| `Typing.kt` | Boxes to type in |
| `Pages.kt` | Pause menu, settings, help, saved battles |

The game around the rules, in `core/game`. `GameScreen` is one class, and its functions are spread over files by
subject:

| File | What is in it |
|---|---|
| `GameScreen.kt` | What the game remembers, how a battle starts, and what happens every frame |
| `Plan.kt` | The plan for the coming turn, and handing it in |
| `Buttons.kt` | What each button of a battle does |
| `Touch.kt` | Fingers on the board, and the camera |
| `Marks.kt` | The plan drawn on the ground: ways, targets, pads |
| `Publish.kt` | Makes what the screens are shown, once a frame: which buttons show and what they say |
| `Hud.kt` | What the screens are shown, as plain data |
| `Editing.kt` | Both editors on the board. What is being made is an `Edit`: a map (`MapEdit.kt`, only the land) or a scenario (`SceneEdit.kt`). `MapStore.kt` keeps them as files, and `Unsaved.kt` what was not saved when the game closed |
| `SavedBattles.kt` | Saving, what is written down when the game closes (`away`), going back to a battle, finding the other players again, replaying a turn (`Battles.kt` keeps the files) |
| `Multiplayer.kt` | Rooms, one device passed round, and setting a battle up |
| `Campaign.kt`, `Backup.kt` | The missions; saving and restoring everything a player has |
| `Lesson.kt`, `Lessons.kt` | The coach of the lessons, which works out what to press next; the three lessons |

A function the screens call is public, one that other files of the game need is `internal`, and anything else is
private to its file. The fields are all in `GameScreen.kt`, under headings that name the file using them most.

## Building

Needs a JDK (17 or newer). The wrapper downloads the rest.

```
./gradlew :core:test             # the rules, bots, rooms, maps and saved battles
./gradlew :pc:run                # the Linux version, in a window
./gradlew :app:assembleRelease   # the Android app (needs the Android SDK); unsigned, see Releasing.md
tools/pack-linux.sh              # the Linux download, with Java inside it
```

## Formatting

`./gradlew format` lays every Kotlin file out the same way (ktfmt, Kotlin's own style: four spaces, lines up to
100 characters). Run it before a commit. The build on GitHub runs `./gradlew formatCheck` and fails if a file is
not laid out that way. The commit that first did this is listed in `.git-blame-ignore-revs`, so `git blame` looks
past it.

## Checking a change

`./gradlew :desktop:run` plays through the game off-screen and stops with a message at the first thing that is
wrong. With no arguments it runs all of these, one after the other, which takes about 45 minutes. Each starts a
fresh game (`Bench.kt`), so any of them runs alone too, or several: `--args="editor saves"`. Pictures of what it
saw land in `desktop/out/`.

| `--args=` | What it checks | Time |
|---|---|---|
| `pictures` `sounds` `menus` | Small pictures of the units, the sounds as files, the main menu and its pages | 1 min |
| `view` | Turning, zooming and putting the view back | 1 min |
| `battle` | The first turns: factory, tanks, orbital strike, stops, groups | 3 min |
| `endings` | Losing, and the planning timer | 1 min |
| `orders` `planning` | Every order a finger can give: fire at a tile, box, paths, new vehicles, group upgrades | 4 min |
| `editor` `scenario` | Painting maps; placing units, and the huge map | 4 min |
| `rooms` `allies` `device` | Host and guest, allies, two people on one device | 9 min |
| `saves` | Battles saved, continued, watched again and started over | 4 min |
| `walk` | Presses its way through every screen by the words on the buttons | 15 min |
| `scenes` | Makes a scenario through the editor's buttons, plays it, sends it out and brings it back | 4 min |
| `lessons` | Plays the three lessons by pressing only what the coach marks | 5 min |

These run only by name:

| `--args=` | What it does | Time |
|---|---|---|
| `screens` | Pictures of the fullest screens, for a look. `SHOT_W=640 SHOT_H=360` sets the size in dp; they go to `desktop/out/sizes/` | 4 min |
| `slips 3` | The lessons played by someone who keeps pressing other things too. Another number, other slips | 6 min |
| `duo 12` | A host and a guest on two real game screens for 12 turns, comparing battle and energy every turn | 8 min |
| `monkey 900 7` | 900 random presses, drags and pinches (run 7), then checks there is a way back to the menu | 9 min |
| `leak` | Starts battle after battle and reports memory | 4 min |
| `look far fords` | Pictures of maps from several distances | 2 min |
| `look buildings` | Pictures of every building, the droid, and a station at each stage of being rebuilt | 1 min |
| `look lava` | Water and lava side by side on every kind of land | 1 min |
| `film` | Films the trailer on the website from battles set up in `Shots.kt`, into `site/assets/video`. Needs ffmpeg. `film draft hq` makes a small sheet of pictures of one shot, `film hq` films only that one again | 15 min |

Before a release: `:core:test`, the full `:desktop:run`, `duo`, and `screens` at 640 by 360 and 800 by 360.

The checks find buttons by their text and insist that nothing to press is smaller than 44 dp.

## Rules that must hold

**Every device works the battle out by itself.** Only orders travel. So `core/sim` must give exactly the same
result everywhere: no random numbers other than `Sim.roll`, no sin, cos or other functions whose last digit can
differ between machines, no clocks, no iteration over hash maps where order matters. And nothing the screen or a
bot asks may change the battle: `Sim.sees` is for them, `spots` (which remembers) is for the rules. `StepTest`
checks this with two devices that draw at different moments.

**A change to the rules, a number or a built-in map raises `Net.RULES`.** Rooms then turn away devices on another
version, and battles saved by other rules are cleared, because replaying their orders would give another battle.
Campaign progress, settings and the player's own maps are not touched. `GoldenTest` fails when this was forgotten.

**Touch first.** Every control is at least 44 dp. Buttons sit in the corners, where thumbs are. A list that goes on
shows an arrow. Text is typed with the system's keyboard.

**A side is a letter, a colour is a player's.** Maps know sides A to F and nothing about colours. In a room a
player's colour goes with them to any base.

## Where the numbers and maps come from

- `core/src/main/resources/countermand/data.json`: every balance number.
- `core/src/main/resources/countermand/maps/`: every built-in map and scenario, in the format the editor exports.
  `country.map`, the huge one, is written by `tools/huge-map.py`.
- Maps are text, one character a tile. The format is described at the top of `core/data/MapText.kt`.
- `models.bin.gz`: every model. They are written as code in `tools/models/models.js` (units and structures) and `scenery.js`; `cd tools/models && npm install && npm run bake` turns them into this file.

## How damage looks

`core/gfx/Damage.kt` has one look for everything: `hurt` marks a unit, a building or a power station by the share of its
health that is left, in the same four steps, and `topple` brings down what is destroyed. A new unit gets both without
anything being added for it.

## Scenarios

A scenario is a map with a `Plot` (`core/data/Plot.kt`): a briefing, rules, goals and events. All of it is written in
the map's text, so files, rooms and saved battles needed nothing new.

Goals, what an event waits for and what it does are all a `Clause` of some `Kind`. A kind lists its parts (a side, a
place, how many turns), and from those come its line in the file, its checks, its sentence and its controls in the
editor. To add one: add the kind, say what it does in `core/sim/Story.kt`, and give it a sentence in `Clause.words`.

`Story` acts it out between turns, on every device alike, so nothing about it travels.

## Balance

What the numbers aim at, measured with bots on the four maps for two (160 battles a row):

- A battle takes about 25 turns.
- A bot that sits tight (`BotMemory.calm`) beats the usual one in about 45 of 100.
- The side with fewer stations on turn 10 still wins in about one of four.
- Turrets hold off about 1.2 to 1.5 times their own price in ground vehicles, and more in aircraft.
- A bot that fills its pads with Mini Reactors wins about 40 of 100: it works, but attacking is better.
- No unit or building decides a battle: a bot that may not build one kind wins 35 to 60 of 100 against one that may.

To measure again, play `Bot` against `Bot` as `BotTest` does, with many seeds.

## The recorded matches

`core/src/test/resources/golden/` holds six matches between bots, as the orders of every turn and a checksum after it.
`GoldenTest` plays them again. If one comes out differently, the rules have changed: raise `Net.RULES` and record them
again with `GOLDEN=record ./gradlew :core:test --tests '*GoldenTest*'`.

The game began as a browser version. It was removed after 3.5.0 and is in the repository's history: `reference/web/` at
the tag `v3.5.0`.

## Why a turn's action lasts 5 seconds

The game the rules started from ran 8. Over 24 bot matches each on the two-player maps:

| | 5 seconds | 8 seconds |
|---|---|---|
| Turns in a match (median) | 16 | 13 |
| First power station taken | turn 4 | turn 3 |
| First shots | turn 6 | turn 5 |
| Units destroyed from full health inside a single turn | 29% | 40% |

Longer turns mean fewer decisions and more losses there was no chance to answer. The host can still pick 3, 5, 8
or 10.

## Ideas not built

- Vehicle upgrades bought once for the whole army, instead of unit by unit.
- A factory upgrade that builds two vehicles a turn.
- Big upgrades that take a few turns to finish.
- Harvesters and natural energy sources (tried and taken out: too complicated for now).
- A difficulty setting for each mission, and missions with goals of their own.
- Names for the sides of a scenario, and sides that only a bot may have.
