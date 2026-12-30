/*
 * A walk through making a scenario and playing it: units, sides, goals, events, the briefing and the
 * land, all through the buttons a player has. At another size of screen: SHOT_W=640.
 *
 *   ./gradlew :desktop:run --args="scenes"
 */
package io.github.lionblaze55.countermand.desktop

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.Kind
import io.github.lionblaze55.countermand.core.data.MapText
import io.github.lionblaze55.countermand.core.data.Placed
import io.github.lionblaze55.countermand.core.data.Side
import io.github.lionblaze55.countermand.core.game.SceneEdit
import io.github.lionblaze55.countermand.core.game.execute

internal fun walkScenes(walker: Walker) =
    with(walker) {
        host.playerName = "Ann"
        start()
        tap("Editor")
        tap("Scenarios")
        expect("New scenario on a map", "the scenario editor's list")
        shot("scenes-list")
        tap("Drydock Nine")
        until("the editor did not open") { nav.screen == "edit" }
        expect("Silo", "the list of units to place")
        step(40)
        val e = game.edit as SceneEdit
        // units for two sides, and none on a base
        tap("Walker")
        tapTile(11, 4)
        check(e.scene.units == listOf(Placed("tank", 0, 11, 4))) { "placed: ${e.scene.units}" }
        tap("B")
        tap("Mech")
        tapTile(13, 8)
        check(e.scene.units.last() == Placed("mech", 1, 13, 8)) { "placed: ${e.scene.units}" }
        shot("scenes-board")
        val base = e.land.starts[1]
        tapTile(base[0], base[1])
        check(e.scene.units.size == 2 && game.hud.edit!!.refused != "") { "a mech on a base" }
        shot("scenes-refused")
        // two against two, with the fourth side left to a bot
        tap("Setup")
        expect("Edit land", "the first page of Setup")
        tap("Tap to write a briefing. Players read it before the first turn.")
        expect("Briefing", "the box for the briefing")
        type("Hold the deck until the shuttle is away, and keep the mech off it.")
        shot("scenes-writing")
        tap("Use this")
        until("the briefing was not kept") { e.scene.plot.brief.startsWith("Hold the deck") }
        shot("scenes-story")
        tap("Sides")
        expect("Team 4", "the teams of the sides")
        for (n in listOf("Team 3", "Team 4")) tapBeside("Side C", n)
        for (n in listOf("Team 4", "Team 1")) tapBeside("Side D", n)
        tapBeside("Side D", "Bot")
        until("the sides were not set") {
            e.scene.sides == listOf(Side(0, false), Side(1, false), Side(0, false), Side(1, true))
        }
        tapBeside("Side A", "+")
        until("the energy of a side was not set") { e.scene.sides[0].energy == 0 }
        shot("scenes-sides")
        // goals: one about a unit on the board, one about an area
        tap("Goals")
        expect("Destroy a target", "the goals to add")
        shot("scenes-goals-none")
        tap("Destroy a target")
        expect("Cancel", "picking the target")
        shot("scenes-pick")
        tapTile(12, 5)
        expect("Tap a unit, a building", "nothing says what to tap", part = true)
        tapTile(13, 8)
        expect("Pick another", "the page of the goal")
        shot("scenes-goal")
        tap("Done")
        tap("Hold an area")
        expect("Tap the middle of the area", "picking an area")
        tapTile(12, 6)
        tap("+")
        until("the area did not grow") { e.picking?.clause?.r == 2 }
        shot("scenes-pick-area")
        tap("Done")
        expect("5 tiles across", "the page of the area")
        tap("C")
        tap("Done")
        until("the area was not kept") {
            e.scene.plot.goals.getOrNull(1).let {
                it?.kind == Kind.AREA && it.r == 2 && it.side == 2
            }
        }
        tap("Survive")
        expect("Turns", "the page of surviving")
        tap("B")
        tap("Done")
        shot("scenes-goals")
        // events: a message, and vehicles that come in every other turn
        tap("Events")
        shot("scenes-events-none")
        tap("A turn begins")
        expect("Only once", "the page of the event")
        tap("+", 1)
        tap("+", 1)
        expect("Every 2 turns", "the turns between did not change")
        tap("Show a message")
        expect("Message", "the box for the message")
        type("More of them. Fall back to the deck.")
        tap("Use this")
        until("the message was not kept") {
            e.scene.plot.events[0].acts.getOrNull(0)?.text == "More of them. Fall back to the deck."
        }
        shot("scenes-message")
        tap("Done")
        tap("Bring in vehicles")
        expect("Tap where they should appear", "picking where they come in")
        tapTile(11, 9)
        expect("How many", "the page of vehicles")
        tap("Striker")
        tap("B")
        shot("scenes-bring")
        tap("Done")
        shot("scenes-event")
        tap("Done")
        tap("An area is entered")
        expect("Cancel", "picking the area of the event")
        nav.back()
        step(6)
        tap("[Back]")
        shot("scenes-events")
        until("an event without a place is not a problem") { e.problems().isNotEmpty() }
        // the last Delete in the list is its own
        tap("[Delete]")
        until("deleting an event did nothing") { e.scene.plot.events.size == 1 }
        tap("Rules")
        tap("8 s")
        until("the rules were not kept") { e.scene.plot.rules.len == 8.0 }
        nav.back()
        step(6)
        // the land under it, and back
        tap("Edit land")
        expect("Use this land", "the map editor for the land")
        tap("Cliff")
        tapTile(11, 4)
        shot("scenes-land")
        tap("Use this land")
        expect("Silo", "the way back to the scenario")
        until("the unit on the new cliff is still there") {
            e.scene.units.map { it.kind } == listOf("mech")
        }
        check(e.scene.plot.goals.size == 3) { "goals were lost: ${e.scene.plot.goals}" }
        shot("scenes-ready")
        // played as it is, and back
        tap("Try it")
        until("trying it out did not start") { nav.screen == "play" }
        expect("Begin", "the briefing")
        shot("scenes-briefing")
        tap("Begin")
        gone("Begin", "the briefing stayed")
        shot("scenes-battle")
        check(game.sim.s.cfg.rules.len == 8.0) { "its rules are not used" }
        check(!sees("Your goals")) { "the goals are open by themselves" }
        for (n in 2..3) {
            game.execute()
            step(420) // eight seconds of action
            until("turn $n did not come") { game.hud.turn == n && game.hud.planning }
        }
        expect("OK", "the message in the battle")
        check(game.sim.s.ents.count { it.o == 1 && it.t == "striker" } == 2) { "nobody came in" }
        shot("scenes-note")
        tap("OK")
        gone("More of them. Fall back to the deck.", "the message stayed")
        tap("Destroy the marked Giant Mech")
        expect("Your goals", "the list of goals")
        shot("scenes-progress")
        tap("Back")
        nav.paused = true
        step(4)
        tap("Back to the editor")
        until("the editor did not come back") { nav.screen == "edit" }
        tap("Save")
        expect("Saved.", "saving it did not say so", part = true)
        nav.backs++
        step(6)
        menu()
        // it is a scenario and not a map, goes out as a file and comes back in as the same
        val name = "Drydock Nine scenario"
        val mine = Data.ownScenarios().single()
        check(mine.name == name && Data.ownMaps().none { it.name == name }) {
            "saved as ${mine.name}"
        }
        tap("Editor")
        expect("Start a new map", "the map editor's list")
        check(!sees(name)) { "a scenario is in the list of maps" }
        outside()
        menu()
        tap("Editor")
        tap("Scenarios")
        tapBeside(name, "Export")
        expect("Exported $name.", "exporting did not say so")
        tapBeside(name, "Delete")
        tap("Tap again")
        gone(name, "a deleted scenario stayed in the list")
        tap("Import")
        expect("Imported $name.", "importing did not say so")
        check(MapText.text(Data.ownScenarios().single()) == MapText.text(mine)) { "it changed" }
        outside()
        menu()
        // it sets the battle up: teams, bots and rules; and they go again with it
        tap("Play against bots")
        tap("Scenarios")
        expect("Last Light", "the scenarios to play")
        reachAcross(name)
        tap(name)
        until("picking it did not take") { game.hud.setup?.map == mine.id }
        shot("scenes-setup")
        tap("Players")
        expect("The map's", "the teams of the map are not offered")
        game.hud.setup!!.let {
            check(it.teams == "map" && it.slots.map { s -> s.team } == listOf(0, 1, 0, 1)) { "$it" }
            check(it.rules.len == 8.0) { "its rules are not in the room" }
        }
        shot("scenes-players")
        // the player's colour goes with them to another base
        val color = game.hud.setup!!.slots[0].color
        tapMap("C")
        until("the player did not move") { game.hud.setup!!.slots[2].mine }
        check(game.hud.setup!!.slots[2].color == color) { "the colour stayed behind" }
        tap("None")
        until("the teams were not taken apart") { game.hud.setup!!.teams == "each" }
        tap("The map's")
        until("the map's teams did not come back") { game.hud.setup!!.teams == "map" }
        tap("Start battle")
        expect("Begin", "the briefing")
        check(game.sim.s.cfg.players[2].kind == "human") { "${game.sim.s.cfg.players}" }
        tap("Begin")
        nav.paused = true
        step(4)
        tap("Abandon")
        tap("Tap again")
        menu()
        tap("Editor")
        tap("Scenarios")
        tapBeside(name, "Delete")
        tap("Tap again")
        gone(name, "a deleted scenario stayed in the list")
        outside()
        menu()
        close()
        println("walk through the scenario editor: ok")
    }
