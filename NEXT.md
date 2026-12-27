# In the next version

Work that is in the repository but not in a release yet. When the version is published this moves into
CHANGELOG.md.

- **Campaign.** Seven missions, opened one after another; progress is kept. The first, First orders, is a
  guided walk through the game on a small map of its own: build a factory, build a tank, take a power
  station, build a turret, destroy a base that hardly fights back. A panel down the left says what to do and
  moves on when it has been done. The other six are battles with a briefing and a twist each: less starting
  energy, no orbital strikes, two against two with an allied bot, a four-way battle with eight-second turns,
  three against three.
- **Maps written as text** (`core/data/MapText.kt`): one character a tile. The campaign's own map is written
  this way, and it is the format the map editor will save.
