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
package io.github.lionblaze55.countermand.desktop

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.Tile
import io.github.lionblaze55.countermand.core.game.GameScreen
import io.github.lionblaze55.countermand.core.gfx.wx
import io.github.lionblaze55.countermand.core.sim.Hex
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

fun look(args: List<String>) {
    val far = "far" in args
    val maps = args - "far"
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
