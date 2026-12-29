// Looks at a map's scenery from every side. For each kind of tile on a map (trees, cover, cliffs,
// water, pads,
// the map's edge) it finds a spot with plenty of it and takes four close pictures from four
// directions, with the
// fog of war off, joined into one sheet. For checking that everything on the board looks right from
// all angles.
//   ./gradlew :desktop:run --args="look"            (sheets land in
// desktop/out/look/<map>-<what>.png)
//   ./gradlew :desktop:run --args="look slag keep"  (only these maps)
//   ./gradlew :desktop:run --args="look far keep"   (zoomed out instead of close)
//   ./gradlew :desktop:run --args="look lava"       (water and lava side by side on every kind of
// land)
//   ./gradlew :desktop:run --args="look buildings"  (every building, and a station at each stage of
// being rebuilt)
package io.github.lionblaze55.countermand.desktop

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.Tile
import io.github.lionblaze55.countermand.core.game.GameScreen
import io.github.lionblaze55.countermand.core.game.MapEdit
import io.github.lionblaze55.countermand.core.game.execute
import io.github.lionblaze55.countermand.core.gfx.wx
import io.github.lionblaze55.countermand.core.sim.Hex
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

fun look(args: List<String>) {
    if ("buildings" in args) {
        buildings()
        return
    }
    val far = "far" in args
    val maps = (args - "far").flatMap { if (it == "lava") hot() else listOf(it) }
    val w = 800
    val h = 450
    val gfx = Headless(w, h)
    val dir = File("desktop/out/look").apply { mkdirs() }
    val kinds =
        listOf(
            "trees" to Tile.TREES,
            "cover" to Tile.COVER,
            "rock" to Tile.ROCK,
            "water" to Tile.WATER,
            "pad" to Tile.PAD,
            "tele" to Tile.TELE,
            "edge" to Tile.OUT,
        )
    for (id in maps.ifEmpty { Data.MAPS.keys.toList() }) {
        val game = GameScreen(gfx.gl, id, "easy", 2, seed = 5L)
        game.view.screenFbo = gfx.target
        game.resize(w, h)
        game.attract = true
        val m = game.sim.map
        fun code(x: Int, y: Int) =
            if (x in 0 until m.w && y in 0 until m.h) m.t[y * m.w + x] else Tile.OUT
        for ((name, kind) in kinds) {
            var best: IntArray? = null
            var score = 0
            for (y in 0 until m.h) for (x in 0 until m.w) {
                if (code(x, y) == Tile.OUT) continue
                val s =
                    Hex.disc(x, y, 2).count { code(it[0], it[1]) == kind } * 4 +
                        Hex.disc(x, y, 2).map { code(it[0], it[1]) }.distinct().size
                if (Hex.disc(x, y, 2).any { code(it[0], it[1]) == kind } && s > score) {
                    score = s
                    best = intArrayOf(x, y)
                }
            }
            val at = best ?: continue
            val sheet = BufferedImage(w * 2, h * 2, BufferedImage.TYPE_INT_RGB)
            val g = sheet.createGraphics()
            for (k in 0 until 4) {
                val r = game.view.rig
                repeat(3) {
                    r.tx = wx(Hex.planeX(at[0], at[1]))
                    r.tz = wx(Hex.planeY(at[1]))
                    r.td = if (far) 40f else 14f
                    r.ty = k * (Math.PI / 2).toFloat() + 0.4f
                    game.view.jump()
                    gfx.bindTarget()
                    game.frame(0.016f)
                }
                val f = File(dir, "tmp.png")
                gfx.save(f)
                g.drawImage(ImageIO.read(f), (k % 2) * w, (k / 2) * h, null)
                f.delete()
            }
            g.dispose()
            ImageIO.write(sheet, "png", File(dir, "$id-$name${if (far) "-far" else ""}.png"))
            println("$id-$name: ${m.theme} around ${at[0]},${at[1]}")
        }
    }
}

/** A small map of every kind with a lake that is half water and half lava, and a river of each. */
private fun hot() =
    MapEdit.THEMES.map { theme ->
        val e = MapEdit.blank("Hot $theme", theme, 21, 15)
        for ((ch, xs) in listOf('~' to 6..9, MapEdit.LAVA to 10..13)) {
            e.brush = ch
            for (x in xs) for (y in 2..5) e.paint(x, y)
            for (y in 9..14) e.paint(xs.first + 1, y)
        }
        e.map("u_hot_$theme").also { Data.register(it) }.id
    }

private fun buildings() {
    val gfx = Headless(1000, 560)
    val dir = File("desktop/out/look").apply { mkdirs() }
    val game = GameScreen(gfx.gl, "gulch", "easy", 2, seed = 5L)
    game.view.screenFbo = gfx.target
    game.resize(1000, 560)
    game.attract = true
    val sim = game.sim
    fun picture(x: Int, y: Int, dist: Float, name: String) {
        repeat(40) {
            game.view.rig.let {
                it.tx = wx(Hex.planeX(x, y))
                it.tz = wx(Hex.planeY(y))
                it.td = dist
                it.ty = 0.2f
            }
            game.view.jump()
            gfx.bindTarget()
            game.frame(0.016f)
        }
        gfx.save(File(dir, "$name.png"))
        println(name)
    }
    val open =
        Hex.disc(sim.w / 2, sim.h / 2, 7)
            .filter { (x, y) -> sim.free("tank", x, y) }
            .sortedBy { it[1] * 100 + it[0] }
    Data.STRUCTURES.forEachIndexed { i, kind ->
        val at = open[i * 2]
        sim.spawn(kind, i % 2, at[0], at[1])
    }
    sim.occupancy()
    sim.refresh()
    val mid = open[Data.STRUCTURES.size]
    picture(mid[0], mid[1], 24f, "buildings")
    for ((k, i) in Data.STRUCTURES.withIndex()) if (i in setOf("reactor", "aegis"))
        open[k * 2].let { picture(it[0], it[1], 11f, "building-$i") }
    // everything at each step of being hurt
    val full = sim.s.ents.associateWith { it.hp }
    for ((name, f) in listOf("knocked" to 0.6, "hurt" to 0.4, "nearly" to 0.12)) {
        for ((e, hp) in full) e.hp = hp * f
        picture(mid[0], mid[1], 24f, "damage-$name")
    }
    for ((e, hp) in full) e.hp = hp
    val n = sim.s.nodes[0]
    n.owner = 0
    // a droid at work on a turret, in the middle of a turn
    val post = open[open.size - 4]
    val gun = sim.spawn("laser", 0, post[0], post[1])
    val beside = Hex.around(post[0], post[1]).first { (x, y) -> sim.free("droid", x, y) }
    sim.spawn("droid", 0, beside[0], beside[1])
    gun.hp = 40.0
    sim.occupancy()
    sim.refresh()
    game.attract = false
    game.execute()
    repeat(70) {
        game.view.look(post[0], post[1], 9f)
        game.view.jump()
        gfx.bindTarget()
        game.frame(0.016f)
    }
    gfx.save(File(dir, "droid.png"))
    // and driving, beside a tank for its size
    Hex.disc(post[0], post[1], 2)
        .last { (x, y) -> sim.free("tank", x, y) }
        .let { (x, y) -> sim.spawn("tank", 0, x, y) }
    sim.occupancy()
    gun.hp = 150.0
    repeat(4) { sim.step() }
    game.attract = true
    picture(post[0], post[1], 9f, "droid-size")
    game.attract = true
    for ((name, f) in listOf("knocked" to 0.6, "hurt" to 0.4, "nearly" to 0.12)) {
        n.body.hp = sim.stats(n.body).hp * f
        picture(n.x, n.y, 11f, "station-$name")
    }
    // the moment it falls, in six pictures
    n.wreck = true
    n.body.hp = 0.0
    for (i in 0 until 6) {
        repeat(if (i == 0) 6 else 14) {
            gfx.bindTarget()
            game.frame(0.016f)
        }
        gfx.save(File(dir, "falling-$i.png"))
    }
    for (stage in 0..3) {
        n.body.hp = stage * sim.stats(n.body).hp / 4 + 1
        picture(n.x, n.y, 11f, "station-$stage")
    }
}
