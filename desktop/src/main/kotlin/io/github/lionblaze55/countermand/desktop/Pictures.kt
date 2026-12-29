// The checks that are mostly there to be looked at or listened to.
package io.github.lionblaze55.countermand.desktop

import io.github.lionblaze55.countermand.core.audio.Music
import io.github.lionblaze55.countermand.core.audio.Sounds
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.Tile
import io.github.lionblaze55.countermand.core.game.Campaign
import io.github.lionblaze55.countermand.core.game.MapEdit
import io.github.lionblaze55.countermand.core.game.SceneEdit
import io.github.lionblaze55.countermand.core.game.build
import io.github.lionblaze55.countermand.core.game.closeEdit
import io.github.lionblaze55.countermand.core.game.closeMenu
import io.github.lionblaze55.countermand.core.game.deselect
import io.github.lionblaze55.countermand.core.game.execute
import io.github.lionblaze55.countermand.core.game.fireAtTile
import io.github.lionblaze55.countermand.core.game.hostRoom
import io.github.lionblaze55.countermand.core.game.leaveNet
import io.github.lionblaze55.countermand.core.game.openEdit
import io.github.lionblaze55.countermand.core.game.saveGroup
import io.github.lionblaze55.countermand.core.game.selectKind
import io.github.lionblaze55.countermand.core.game.upgrades
import io.github.lionblaze55.countermand.core.game.zoom
import io.github.lionblaze55.countermand.core.sim.Hex
import io.github.lionblaze55.countermand.desk.portrait
import java.awt.image.BufferedImage
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.ImageIO
import org.lwjgl.opengles.GLES30

/** Every unit's small picture comes out whole, and large ones for the icon and the website. */
internal fun Bench.pictures() {
    // the small pictures for the lists come out whole whatever was drawn before them: on Linux the
    // buttons leave depth writing off, and they used to hide each other
    for (kind in Data.STRUCTURES + Data.VEHICLES + "hq") {
        GLES30.glDepthMask(true)
        val whole = game.view.portrait(kind, 0, 232, 192).count { it ushr 24 != 0 }
        GLES30.glDepthMask(false)
        val now = game.view.portrait(kind, 0, 232, 192).count { it ushr 24 != 0 }
        check(whole > 3000 && now > whole * 0.97) {
            "the picture of $kind has $now pixels and should have $whole"
        }
    }
    GLES30.glDepthMask(true)
    // large pictures of two models with nothing behind them, for the app icon and the website
    // (tools/icon.py)
    for (kind in listOf("tank", "hq")) {
        val n = 768
        val px = game.view.portrait(kind, 0, n, n)
        ImageIO.write(
            BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB).also {
                it.setRGB(0, 0, n, n, px, 0, n)
            },
            "png",
            File("desktop/out/model-$kind.png").also { it.parentFile.mkdirs() },
        )
    }
    // a space station has stars under it, and on High everything that shines glows
    game.newMatch("keep", "easy")
    frames(20)
    game.zoom(1.7f)
    frames(60)
    shot("30-station")
}

/** The music and every sound effect as files, to listen through. */
internal fun Bench.sounds() {
    val rate = Sounds.RATE
    // the score: the planning loop, then the action loop coming up over it and dying away again
    val calm = Music.calm()
    val heat = Music.heat()
    wav(
        "score-demo",
        ShortArray(rate * 44) { i ->
            val t = i.toFloat() / rate
            val h = ((t - 10f) / 2f).coerceIn(0f, 1f) * ((34f - t) / 4f).coerceIn(0f, 1f)
            val end = ((44f - t) / 2f).coerceIn(0f, 1f)
            ((calm[i % calm.size] * (1 - 0.3f * h) + heat[i % heat.size] * h * 0.9f) * 0.8f * end)
                .toInt()
                .coerceIn(-32767, 32767)
                .toShort()
        },
    )
    // every effect once, a third of a second apart
    val gap = ShortArray(rate / 3)
    wav("effects-demo", Sounds.names.map { Sounds.render(it) + gap }.reduce { a, b -> a + b })
}

private fun wav(name: String, sound: ShortArray) {
    val rate = Sounds.RATE
    val bytes = sound.size * 2
    val out = ByteBuffer.allocate(44 + bytes).order(ByteOrder.LITTLE_ENDIAN)
    out.put("RIFF".toByteArray()).putInt(36 + bytes).put("WAVEfmt ".toByteArray()).putInt(16)
    out.putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
    out.put("data".toByteArray()).putInt(bytes)
    for (v in sound) out.putShort(v)
    File("desktop/out/$name.wav").also { it.parentFile.mkdirs() }.writeBytes(out.array())
}

/** The main menu and its pages. */
internal fun Bench.menus() {
    game.attract = true
    frames(40)
    host.playerName = ""
    shot("0a-name-tag", menu = "")
    host.playerName = "Ann"
    shot("0-main-menu", menu = "")
    shot("0b-play-against-bots", menu = "bots")
    shot("0c-settings", menu = "settings")
    shot("0d-campaign", menu = "campaign")
}

/** The fullest screens, to see how they fit: SHOT_W=640 SHOT_H=360 for another size. */
internal fun Bench.screens() {
    host.playerName = "Ann"
    File("desktop/out/sizes").mkdirs()
    fun at(name: String, paused: Boolean = false, menu: String? = null) =
        shot("sizes/${wDp}x$hDp-$name", paused, menu)
    game.setOpt(game.opt.copy(auto = false))
    turn()
    game.attract = true
    for (m in
        listOf(
            "",
            "bots",
            "here",
            "campaign",
            "multi",
            "battles",
            "maps",
            "scenes",
            "settings",
            "help",
        )) at("menu-$m", menu = m)
    game.newMatch("crown", "easy")
    game.attract = false
    val hq = game.sim.s.ents.first { it.o == 0 && it.t == "hq" }
    val spots =
        (0 until game.sim.w * game.sim.h)
            .map { it % game.sim.w to it / game.sim.w }
            .filter { (x, y) ->
                game.sim.tile(x, y) == Tile.OPEN && Hex.dist(x, y, hq.x, hq.y) >= 2
            }
            .sortedBy { (x, y) -> Hex.dist(x, y, hq.x, hq.y) }
    val gun = game.sim.spawn("spider", 0, spots[0].first, spots[0].second)
    game.sim.spawn("spider", 0, spots[1].first, spots[1].second)
    game.sim.occupancy()
    game.sim.refresh()
    game.setOpt(game.opt.copy(mini = true))
    turn()
    tapUnit(gun.id)
    frames(30)
    at("unit")
    for (i in 0..2) game.saveGroup(i)
    game.fireAtTile()
    at("unit-hint")
    game.closeMenu()
    game.selectKind()
    at("unit-group")
    game.setOpt(game.opt.copy(left = true))
    frames(1)
    at("left")
    game.setOpt(game.opt.copy(left = false))
    game.build()
    at("build")
    game.closeMenu()
    game.deselect()
    at("battle")
    at("pause", paused = true)
    at("pause-settings", paused = true, menu = "settings")
    game.newMission(Campaign.MISSIONS[0])
    frames(5)
    at("mission")
    game.newMatch("crown", "easy")
    lose(0)
    game.execute()
    frames(340)
    at("result")
    val e = MapEdit.blank("My map", "desert", 21, 15)
    game.openEdit(e)
    frames(5)
    at("edit", menu = "edit")
    game.closeEdit()
    game.attract = true
    game.hostRoom("lan", "Ann")
    game.net {
        it.setMap("crown")
        for (i in 1..5) it.seat(i, "ai", "easy")
    }
    frames(5)
    at("room", menu = "multi")
    game.net {
        it.setMap("country")
        it.teams("far")
        it.move(0, 2)
    }
    frames(5)
    at("room-teams", menu = "multi")
    game.leaveNet()
    game.openEdit(SceneEdit(Data.map("s_causeway")))
    frames(25)
    at("edit-scene", menu = "edit")
    game.closeEdit()
    game.attract = true
    game.newMatch("fords", "easy")
    val z = game.sim.map.zone.entries.first { it.value == ("hq" to 0) }.key
    val f = game.sim.spawn("factory", 0, z % game.sim.w, z / game.sim.w)
    game.sim.occupancy()
    game.sim.refresh()
    turn()
    tapUnit(f.id)
    frames(20)
    at("vehicles")
    game.closeMenu()
    game.upgrades()
    frames(2)
    at("upgrades")
}
