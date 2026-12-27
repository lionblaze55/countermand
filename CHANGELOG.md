# Changelog

## 3.0.2

- **The game looks the way the browser version did.** Its unit and building models, the terrain with cliffs,
  trees and water, sunlight with shadows, fog of war, the tile grid, explosions, smoke and wreckage are all
  drawn by the native renderer now. Walkers plant their feet, turrets track, rotors spin.
- **The buttons are the browser version's too:** turn and sides top left, energy, clock and menu top right,
  Build and Upgrade bottom middle, undo and Execute turn bottom right, with a picture of each unit in the
  build list and on the selected unit's card.
- **Units beside a building are easier to pick.** A tap that lands on both a vehicle and a building takes the
  vehicle, and tapping the same spot again moves on to the next of your units there.
- Reset view is now the round compass button at the top right.
- The buttons of the menu stay on screen while the rest of it scrolls.

## 3.0.1

The first version of the native game. Countermand used to run inside a browser page; it is now a Kotlin app
with its own renderer, which is faster and is the base everything else will be built on.

- **Battles against bots** on all seven maps, at four levels. You take one base and a bot takes each of the
  others.
- **Touch controls.** Tap a unit and then a tile or an enemy, or drag from the unit. One finger moves the
  view, a pinch zooms, and a clear twist turns it.
- **Reset view.** Once the view has been turned or zoomed, a button at the top right puts it back. A twist
  that ends close to straight straightens itself.
- **Building.** Build lists the structures and marks the pads you can use. Tap a factory to order a vehicle.
  Upgrade appears when what you selected has upgrades.
- **Updates.** The game looks for a newer version when it starts, at most every six hours, and installs it
  when you say so. Menu › Updates turns this off or checks now.
- Not in this version yet: sound, special abilities and orbital strikes, unit groups, paths with several
  stops, the campaign, the map editor, multiplayer and the Linux build.
