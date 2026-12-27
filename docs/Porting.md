# Moving to the native game

Countermand started as a browser game wrapped in an Android WebView and in Electron. It is being rebuilt on the Kotlin base that Holotrace uses, for speed on phones and so both games share one way of building, releasing and updating.

## Layout

The same modules as Holotrace:

| Module | What it is | State |
|---|---|---|
| `:core` | The game in plain Kotlin: rules, data, maps, bots, renderer, what a finger does (`core/game/GameScreen.kt`), the updater, then sound. No Android code, so it builds and tests anywhere | Rules, data, maps, bots, the renderer and a first planning interface done |
| `:desktop` | Plays a battle off-screen through `GameScreen`, synthetic fingers included, draws the real buttons over it, and saves PNGs. How the picture and the touch code are checked without a phone | Done |
| `:pc` | Linux: window, mouse and keyboard, sound, updater | Done: the same game and screens as Android. No controller support |
| `:app` | Android: game view, touch controls, updater | Battles against bots, with the updater |
| `shared/` | Compose screens (and later the match loop and networking), built into `:app`, `:desktop` and `:pc` | The battle HUD is done |
| `reference/web` | The browser version. Reference for behaviour until the port is complete | Complete (2.0.0) |

## Keeping the two in step

Every device in a multiplayer match works out each turn by itself, so the rules must give exactly the same result everywhere. The same property lets us prove the port:

1. `reference/web/tests/golden.mjs` plays bot matches with the browser rules and records every order and, after every turn, the units, energy and checksum. It also exports every balance number and built-in map to `data.json`.
2. `core/src/test/.../GoldenTest.kt` feeds the same orders to the Kotlin rules and compares after every turn.

Five matches are recorded: a duel, a map with teleporters and 8-second turns, a 2 v 2, a six-player free for all, and a four-player match with 3-second turns. All 117 turns match.

To change a rule while both versions exist: change `reference/web/src/sim.js` (or `data.js`), run `node tests/golden.mjs <folder>`, copy `data.json` to `core/src/main/resources/countermand/` and the `golden/` files to `core/src/test/resources/golden/`, then make the same change in `Sim.kt` until the test passes. Once the browser version is retired, the Kotlin rules become the reference and the recorded matches stay as a regression test.

Things that would break the match between devices, and so are not allowed in `core/sim`: random numbers other than `Sim.roll`, sin, cos or other functions whose last digit can differ between machines, clocks, and iteration over hash maps where order matters.

## Order of work

1. **Rules.** Done.
2. **Bots.** Done (`core/ai/Bot.kt`). Bots use ordinary random numbers, so `BotTest` checks them by results: matches end on all seven maps, and over 40 matches each, Hard beat Easy 38 times, Normal beat Easy 34, Hard beat Normal 30 and Insane beat Hard 36.
3. **Graphics.** Done: `core/gfx` is a port of the browser version's renderer (`Renderer.kt`, `RenderUnits.kt`, `RenderFx.kt`, `Terrain.kt`, `Shaders.kt`): the same models, terrain, water, sunlight with shadows, fog of war, effects and health bars. The models themselves are still written in `reference/web/src/models.js` and `world.js`; `tools/models/bake.mjs` stores their triangles in `core/src/main/resources/countermand/models.bin.gz`, which is what the game loads. Not ported: bloom on the highest quality, the stars under the space station, the resolution scaler. Sound is `core/audio`: the browser version's effects (`Sounds.kt`) and a new arrangement of its score (`Music.kt`).
4. **The planning interface, Android first.** Done: `shared/ui` holds the HUD in Compose (`Theme.kt`, `GameUi.kt`), built into `:app`, `:pc` and `:desktop`. Groups, saved groups and paths with several stops are in. Not carried over from the browser version: the label above the finger, replay and speed, the small map.
5. **Campaign.** Done: `core/game/Campaign.kt`. A mission is a map, who sits where, rules, a set-up step and, for guided missions, steps that each know when they are done. `CampaignTest` plays the first mission the way its guide says and checks every step is noticed and that it can be won.
6. **Map editor.** Done: `core/game/MapEdit.kt` (the rules of painting, what stops a map being playable, saving) and `shared/ui/EditUi.kt`. Maps are text (`core/data/MapText.kt`).
7. **Multiplayer.** Done: `core/net/Rooms.kt` (local network over TCP with UDP announcements; room codes over public MQTT relays, encrypted with a key made from the code), `Session.kt` (lobby, ready, turns, checksums, bots for players who drop out) and `shared/ui/NetUi.kt`. `NetTest` runs three devices over both and compares checksums every turn. Never tried against the real public relays from the build machine, which cannot reach them.
8. **Updater, releases and website.** Done for Android: Holotrace's updater (`core/net/Updates.kt`), its release scripts and workflows, and its site builder, with releases signed by the existing Countermand key (see Releasing.md). The Linux half follows with `:pc`.

Windows is not planned.

## Touch first

Decided while building and testing the browser version, and kept:

- Drag from a unit to draw its path. Drag a stop to change it. End on an enemy to attack, on a friend to follow.
- A label above the finger says what letting go will do.
- One finger on the ground pans. Pinch zooms. The view only turns after a clear twist.
- Hold a unit to pick up every unit of its kind. Hold a group button and drag a box with another finger to fill the group.
- Every control is at least 44 points and nothing overlaps on a 360 x 740 phone.
- Buttons live in the corners, where thumbs are: undo and execute bottom right with build, upgrade and special beside them; groups bottom left.

From the video of the original (see Research.md), to be adopted in the native interface:

- Buying is two steps: pick an item in a grid, read about it, press Buy. Then, for a structure, pick one of the marked pads.
- Yellow marks for "selected" and "can be picked", a ring where a path ends, and the weapon's reach as tinted tiles.
- A steep camera, so a finger lands on the tile it means.

## Campaign

Missions are maps plus a script: starting units, objectives, messages, and events that fire on turns or conditions. The plan:

1. **First mission, and the tutorial.** A small map and an enemy that does not attack. It teaches, one step at a time and waiting for each: moving the view, building a factory, ordering a tank, drawing a path, taking a power station, building a turret, an upgrade, and destroying the enemy headquarters. Impossible to lose.
2. Each later mission adds one idea and then tests it: holding a bridge, flyers and anti-air, artillery and sight, cover and ambush, teleporters, the heavy units, a two-front defence, and a final assault with everything.

Missions unlock in order, with three bot strengths per mission.

## Map editor

Works on custom-map data that the rules already accept (`reference/web/src/maps.js`: `buildRaw`, `rawFrom`, `blankMap`, `checkMap`):

- Start from an empty map or from a copy of a built-in one.
- Paint tiles with one finger; two fingers move and zoom. Tools: ground, cliff, water, trees, rubble, pad, teleporter, station, base, map edge.
- A symmetry switch paints both halves at once so maps stay fair.
- The editor lists what stops a map from being playable (a base that cannot be reached, too few pads) and offers a test game against a bot.
- Maps are saved on the device, can be exported, and travel to the other players when the host picks one.

## How long a turn's action lasts

The original ran 8 seconds; Countermand runs 5 and lets the host choose. Measured over 24 bot matches each on the two-player maps:

| | 5 seconds | 8 seconds |
|---|---|---|
| Turns in a match (median) | 16 | 13 |
| First power station taken | turn 4 | turn 3 |
| First shots | turn 6 | turn 5 |
| Units destroyed from full health inside a single turn | 29% | 40% |

Longer turns mean fewer decisions and more losses you had no chance to answer: a tank covers 4 tiles in 5 seconds and 6.4 in 8, and fires 5 times or 8, while income, the rocket volley and the silo missile stay once a turn. Prices, incomes and those once-a-turn weapons are balanced for 5 seconds; a different default would need them retuned.

## Rules still open

The original was not followed everywhere, and need not be. Three of its ideas look like improvements for a touch game and are candidates:

- Vehicle upgrades bought once at the headquarters for the whole army, instead of unit by unit.
- A factory upgrade that lets it build two vehicles a turn.
- Big upgrades that take a few turns to finish.
