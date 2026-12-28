/* Things the Linux game and the preview tool both need from Java on a computer. */
package io.github.lionblaze55.countermand.desk

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import io.github.lionblaze55.countermand.core.game.PORTRAIT_H
import io.github.lionblaze55.countermand.core.game.PORTRAIT_W
import java.awt.image.BufferedImage

/** One of the game's small pictures of a unit, from its pixels, as a picture for the buttons. */
fun portrait(px: IntArray): ImageBitmap =
    BufferedImage(PORTRAIT_W, PORTRAIT_H, BufferedImage.TYPE_INT_ARGB)
        .also { it.setRGB(0, 0, PORTRAIT_W, PORTRAIT_H, px, 0, PORTRAIT_W) }
        .toComposeImageBitmap()
