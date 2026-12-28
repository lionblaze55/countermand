/*
 * The buttons and panels, drawn straight over the game in the same window. Compose (the toolkit the screens
 * are written in) draws with Skia; this gives Skia the window's own OpenGL context, sends Compose the mouse,
 * and cleans up the OpenGL state each of the two leaves behind for the other. The same approach as Holotrace.
 */
@file:OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)

package io.github.lionblaze55.countermand.pc

import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineDispatcher
import org.jetbrains.skia.BackendRenderTarget
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.FramebufferFormat
import org.jetbrains.skia.Surface
import org.jetbrains.skia.SurfaceColorFormat
import org.jetbrains.skia.SurfaceOrigin
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengles.GLES30.*

class UiLayer(dispatcher: CoroutineDispatcher, content: @Composable () -> Unit) {
    private val skia = DirectContext.makeGL()
    private var frame: BackendRenderTarget? = null
    private var surface: Surface? = null
    private var size = IntSize.Zero
    private val scene =
        CanvasLayersComposeScene(coroutineContext = dispatcher).apply { setContent(content) }
    /**
     * Window pixels per dp of the screens: they grow with the window but never get too small to
     * read.
     */
    var density = 1f
        private set

    /** Draws the buttons and panels over whatever is in the window, which is [w] by [h] pixels. */
    fun draw(w: Int, h: Int) {
        if (size != IntSize(w, h)) resize(w, h)
        density = (h / SCREEN_DP).coerceAtLeast(1f)
        if (scene.density.density != density) scene.density = Density(density)
        val s = surface ?: return
        skia.resetGLAll() // the game changed OpenGL's state behind Skia's back
        scene.render(s.canvas.asComposeCanvas(), System.nanoTime())
        skia.flush()
        cleanUp()
    }

    private fun resize(w: Int, h: Int) {
        size = IntSize(w, h)
        surface?.close()
        frame?.close()
        val rt = BackendRenderTarget.makeGL(w, h, 0, 8, 0, FramebufferFormat.GR_GL_RGBA8)
        frame = rt
        surface =
            Surface.makeFromBackendRenderTarget(
                skia,
                rt,
                SurfaceOrigin.BOTTOM_LEFT,
                SurfaceColorFormat.RGBA_8888,
                ColorSpace.sRGB,
            )
        scene.size = size
    }

    /** Puts back the OpenGL state the game's renderer takes for granted. */
    private fun cleanUp() {
        glBindVertexArray(0)
        glBindBuffer(GL_ARRAY_BUFFER, 0)
        glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0)
        glUseProgram(0)
        for (unit in 7 downTo 0) {
            glActiveTexture(GL_TEXTURE0 + unit)
            glBindSampler(unit, 0)
        }
        glPixelStorei(GL_UNPACK_ROW_LENGTH, 0)
        glPixelStorei(GL_UNPACK_ALIGNMENT, 4)
        glDisable(GL_SCISSOR_TEST)
        glDisable(GL_STENCIL_TEST)
        glColorMask(true, true, true, true)
        glBlendEquation(GL_FUNC_ADD)
    }

    fun close() {
        scene.close()
        surface?.close()
        frame?.close()
        skia.close()
    }

    // --- the mouse: every button goes to Compose, where the board behind the buttons takes what
    // they don't
    private var at = Offset.Zero
    private var left = false
    private var right = false
    private var middle = false

    private fun buttons() =
        PointerButtons(
            isPrimaryPressed = left,
            isSecondaryPressed = right,
            isTertiaryPressed = middle,
        )

    fun mouseMoved(x: Double, y: Double) {
        at = Offset(x.toFloat(), y.toFloat())
        scene.sendPointerEvent(PointerEventType.Move, at, buttons = buttons())
    }

    fun mouseButton(button: Int, down: Boolean) {
        val which =
            when (button) {
                GLFW_MOUSE_BUTTON_LEFT -> {
                    left = down
                    PointerButton.Primary
                }
                GLFW_MOUSE_BUTTON_RIGHT -> {
                    right = down
                    PointerButton.Secondary
                }
                GLFW_MOUSE_BUTTON_MIDDLE -> {
                    middle = down
                    PointerButton.Tertiary
                }
                else -> return
            }
        scene.sendPointerEvent(
            if (down) PointerEventType.Press else PointerEventType.Release,
            at,
            buttons = buttons(),
            button = which,
        )
    }

    fun scrolled(x: Double, y: Double) =
        scene.sendPointerEvent(
            PointerEventType.Scroll,
            at,
            Offset(-x.toFloat(), -y.toFloat()),
            buttons = buttons(),
        )

    private companion object {
        /**
         * How many of the screens' own units (dp) fit in the window's height. A phone on its side
         * has about 380; a monitor has room to spare.
         */
        const val SCREEN_DP = 620f
    }
}
