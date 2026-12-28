package io.github.lionblaze55.countermand.desk

import java.awt.AWTEvent
import java.awt.ActiveEvent
import java.awt.EventQueue
import java.awt.Toolkit
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher

/**
 * Work for the thread that draws: the screens' effects, and anything another thread wants done
 * there. Left to itself Compose uses a thread of Java's for some of it, and the two can lock up or
 * race. Whoever owns the drawing thread calls [takeOver] once and then [runWaiting] every frame.
 */
object MainThread : CoroutineDispatcher() {
    private val waiting = ConcurrentLinkedQueue<Runnable>()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        waiting += block
    }

    fun post(r: Runnable) {
        waiting += r
    }

    fun runWaiting() {
        repeat(waiting.size) { waiting.poll()?.run() }
    }

    /**
     * Sends what Java would do on its own window-event thread here instead. Call it before anything
     * of Compose's.
     */
    fun takeOver() {
        System.setProperty("java.awt.headless", "true")
        Toolkit.getDefaultToolkit()
            .systemEventQueue
            .push(
                object : EventQueue() {
                    override fun postEvent(e: AWTEvent) {
                        if (e is ActiveEvent) post { e.dispatch() }
                    }
                }
            )
    }
}
