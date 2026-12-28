/*
 * What the Android and the Linux updater have in common: when to look for a newer release, and what the screen
 * shows about it meanwhile. Finding and downloading is in core/net/Updates.kt; installing what was downloaded
 * is each device's own business (app/Updater.kt, pc/PcUpdater.kt).
 */
package io.github.lionblaze55.countermand.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.lionblaze55.countermand.core.net.Release
import io.github.lionblaze55.countermand.core.net.Updates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Everything here is read and changed on the main thread, which is where [scope] runs. [version] is
 * the one running and [file] the ending of this device's download. [auto] and [checked] are what
 * was remembered from last time (whether to look without being asked, and when it last looked);
 * [keep] remembers them again.
 */
abstract class Updating(
    private val version: String,
    private val file: String,
    protected val scope: CoroutineScope,
    auto: Boolean,
    private var checked: Long,
    private val keep: (auto: Boolean, checked: Long) -> Unit,
) : UpdateView {
    /** A newer release found on GitHub, for the update panel. */
    final override var release by mutableStateOf<Release?>(null)
        private set

    /** How far the download is, 0 to 1, or null when nothing is downloading. */
    final override var progress by mutableStateOf<Float?>(null)
        protected set

    /** One line about the last check or download, or empty. */
    final override var message by mutableStateOf("")
        protected set

    final override var checking by mutableStateOf(false)
        private set

    /** Whether the game looks for updates by itself when it starts. */
    final override var auto by mutableStateOf(auto)
        private set

    final override fun setAutomatic(on: Boolean) {
        auto = on
        keep(on, checked)
    }

    /** Looks by itself at most every six hours, and says nothing unless there is an update. */
    fun autoCheck() {
        if (auto && System.currentTimeMillis() - checked > 6 * 3_600_000L) check(false)
    }

    /**
     * Asks GitHub for the latest release. [manual] is true when the player pressed the button, and
     * then the answer is always shown.
     */
    final override fun check(manual: Boolean) {
        if (checking || progress != null) return
        checking = true
        if (manual) message = "Looking for updates"
        scope.launch {
            try {
                val r = Updates.newer(version, file)
                checked = System.currentTimeMillis()
                keep(auto, checked)
                if (r != null) {
                    release = r
                    message = ""
                } else if (manual) message = "You have the latest version"
            } catch (e: Exception) {
                if (manual) message = "Couldn't reach GitHub. Check your connection and try again."
            }
            checking = false
        }
    }

    final override fun later() {
        if (progress == null) {
            release = null
            message = ""
        }
    }

    /**
     * Downloads the release and installs it the way this device does. Call it once: a second call
     * while one runs does nothing.
     */
    final override fun install() {
        val r = release ?: return
        if (progress != null) return
        progress = 0f
        message = ""
        scope.launch { fetch(r) }
    }

    /**
     * The device's part of [install]. It moves [progress] along, and sets it back to null with a
     * [message] if it fails.
     */
    protected abstract suspend fun fetch(r: Release)
}
