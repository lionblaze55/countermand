package io.github.lionblaze55.countermand.core.gfx

/** How every unit and structure looks: a handful of boxes and prisms each, in grey with the owner's colour. */
object Models {
    private const val LIGHT = 0xcfd6dc
    private const val DARK = 0x4a5560
    private const val BLACK = 0x23292f
    private const val HOT = 0xff8a2a
    private const val HEAL = 0x56e39a
    const val NEUTRAL = 0xaab4be

    /** How far above the ground each flyer hangs. */
    fun lift(kind: String) = when (kind) { "drone" -> 0.85f; "striker" -> 0.75f; "hover" -> 0.2f; else -> 0f }
    /** Height of the top of the model, for health bars. */
    fun top(kind: String) = when (kind) { "hq" -> 1.5f; "mech" -> 1.3f; "plasma" -> 1.15f; "factory" -> 0.95f; "drone", "striker" -> 0.35f; "hover" -> 0.45f; else -> 0.8f }

    /** Draws at the builder's current position and heading. [team] is the owner's colour, [t] runs with the clock. */
    fun unit(b: MeshBuilder, kind: String, team: Int, t: Float) {
        fun both(f: (Float) -> Unit) { f(-1f); f(1f) }
        when (kind) {
            "hq" -> {
                b.prism(0f, 0f, 0f, 0.54f, 0.48f, 0.2f, 6, DARK); b.prism(0f, 0.2f, 0f, 0.36f, 0.3f, 0.55f, 6, LIGHT)
                for (i in 0 until 3) { val a = i * 2.094f; b.box(kotlin.math.sin(a) * 0.4f, 0.32f, kotlin.math.cos(a) * 0.4f, 0.2f, 0.26f, 0.2f, team) }
                b.prism(0f, 0.75f, 0f, 0.3f, 0.22f, 0.12f, 6, team); b.prism(0f, 0.87f, 0f, 0.1f, 0f, 0.55f, 6, team)
            }
            "factory" -> {
                b.box(0f, 0.22f, 0f, 0.8f, 0.44f, 0.64f, LIGHT); b.box(0f, 0.47f, 0f, 0.62f, 0.08f, 0.5f, team)
                both { s -> b.box(s * 0.26f, 0.66f, -0.16f, 0.12f, 0.36f, 0.12f, DARK) }; b.box(0f, 0.17f, 0.33f, 0.42f, 0.32f, 0.04f, BLACK)
            }
            "laser" -> { base(b); b.box(0f, 0.34f, 0f, 0.3f, 0.24f, 0.34f, LIGHT); b.box(0f, 0.38f, 0.34f, 0.08f, 0.08f, 0.5f, team); b.box(0f, 0.38f, 0.6f, 0.12f, 0.12f, 0.05f, 0xffffff) }
            "rocket" -> { base(b); b.box(0f, 0.42f, 0f, 0.46f, 0.3f, 0.42f, LIGHT); b.box(0f, 0.44f, 0.22f, 0.4f, 0.24f, 0.03f, team); both { s -> b.box(s * 0.1f, 0.44f, 0.24f, 0.1f, 0.1f, 0.03f, BLACK) } }
            "incend" -> {
                base(b); for (i in 0 until 3) { val a = i * 2.094f + 1f; b.prism(kotlin.math.sin(a) * 0.3f, 0.2f, kotlin.math.cos(a) * 0.3f, 0.12f, 0.12f, 0.34f, 8, team) }
                b.box(0f, 0.42f, 0.1f, 0.2f, 0.2f, 0.42f, DARK); b.box(0f, 0.44f, 0.32f, 0.14f, 0.14f, 0.04f, HOT)
            }
            "repair" -> { base(b); b.prism(0f, 0.2f, 0f, 0.2f, 0.2f, 0.42f, 8, LIGHT); b.box(0f, 0.72f, 0f, 0.5f, 0.08f, 0.14f, HEAL); b.box(0f, 0.72f, 0f, 0.14f, 0.08f, 0.5f, HEAL); b.prism(0f, 0.62f, 0f, 0.26f, 0.26f, 0.05f, 8, team) }
            "silo" -> { b.prism(0f, 0f, 0f, 0.48f, 0.44f, 0.24f, 8, DARK); b.prism(0f, 0.24f, 0f, 0.32f, 0.32f, 0.06f, 8, team); b.prism(0f, 0.3f, 0f, 0.2f, 0f, 0.34f, 8, LIGHT) }
            "tank" -> {
                both { s -> b.box(s * 0.2f, 0.12f, 0.17f, 0.09f, 0.24f, 0.1f, DARK); b.box(s * 0.2f, 0.12f, -0.17f, 0.09f, 0.24f, 0.1f, DARK) }
                b.box(0f, 0.3f, 0f, 0.42f, 0.16f, 0.5f, LIGHT); b.box(0f, 0.44f, -0.04f, 0.26f, 0.14f, 0.28f, team); b.box(0f, 0.46f, 0.28f, 0.06f, 0.06f, 0.42f, DARK)
            }
            "hover" -> {
                b.box(0f, 0.06f, 0f, 0.46f, 0.1f, 0.6f, LIGHT); both { s -> b.box(s * 0.3f, 0.05f, -0.05f, 0.14f, 0.13f, 0.42f, team) }
                b.box(0f, 0.16f, -0.1f, 0.24f, 0.1f, 0.24f, DARK); b.box(0f, 0.1f, 0.36f, 0.1f, 0.08f, 0.2f, HOT)
            }
            "spider" -> {
                both { s -> for (i in -1..1) b.box(s * 0.3f, 0.14f, i * 0.2f, 0.26f, 0.05f, 0.05f, DARK).also { b.box(s * 0.42f, 0.07f, i * 0.2f, 0.05f, 0.14f, 0.05f, DARK) } }
                b.box(0f, 0.3f, 0f, 0.34f, 0.14f, 0.42f, LIGHT); b.box(0f, 0.42f, -0.08f, 0.2f, 0.1f, 0.2f, team); b.box(0f, 0.44f, 0.24f, 0.07f, 0.07f, 0.72f, DARK)
            }
            "drone" -> { b.box(0f, 0f, 0f, 0.2f, 0.09f, 0.26f, LIGHT); both { s -> b.prism(s * 0.2f, 0.03f, 0.2f, 0.12f, 0.12f, 0.02f, 8, team); b.prism(s * 0.2f, 0.03f, -0.2f, 0.12f, 0.12f, 0.02f, 8, team) } }
            "striker" -> { b.box(0f, 0f, 0f, 0.14f, 0.1f, 0.7f, LIGHT); b.box(0f, 0f, -0.08f, 0.8f, 0.03f, 0.24f, team); b.box(0f, 0.1f, -0.3f, 0.03f, 0.16f, 0.14f, team); b.box(0f, 0.02f, 0.38f, 0.08f, 0.06f, 0.1f, DARK) }
            "mech" -> {
                both { s -> b.box(s * 0.16f, 0.3f, 0f, 0.14f, 0.6f, 0.2f, DARK); b.box(s * 0.37f, 0.74f, 0.04f, 0.14f, 0.46f, 0.18f, team) }
                b.box(0f, 0.8f, 0f, 0.5f, 0.42f, 0.32f, LIGHT); b.box(0f, 0.82f, 0.17f, 0.3f, 0.2f, 0.03f, team); b.box(0f, 1.09f, 0.02f, 0.16f, 0.14f, 0.16f, DARK)
            }
            "plasma" -> {
                for (i in 0 until 3) { val a = i * 2.094f; b.box(kotlin.math.sin(a) * 0.32f, 0.15f, kotlin.math.cos(a) * 0.32f, 0.1f, 0.3f, 0.1f, DARK) }
                b.prism(0f, 0.3f, 0f, 0.36f, 0.3f, 0.2f, 6, LIGHT); b.prism(0f, 0.5f, 0f, 0.22f, 0.22f, 0.3f, 8, team); b.prism(0f, 0.8f, 0f, 0.22f, 0f, 0.2f + 0.04f * kotlin.math.sin(t * 5), 8, 0xffffff)
            }
        }
    }

    private fun base(b: MeshBuilder) = b.prism(0f, 0f, 0f, 0.36f, 0.32f, 0.2f, 8, DARK)

    /** A power station: a pylon with a ring in its owner's colour. */
    fun station(b: MeshBuilder, owner: Int, t: Float) {
        b.prism(0f, 0f, 0f, 0.42f, 0.36f, 0.14f, 6, DARK); b.prism(0f, 0.14f, 0f, 0.13f, 0.1f, 0.95f, 6, LIGHT)
        b.prism(0f, 0.55f + 0.05f * kotlin.math.sin(t * 2), 0f, 0.32f, 0.32f, 0.07f, 10, owner); b.prism(0f, 1.09f, 0f, 0.11f, 0f, 0.22f, 6, owner)
    }
}
