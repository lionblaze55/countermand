/*
 * The Android side of updating: when to look for a newer release, and handing a downloaded one to Android's
 * installer. Finding and downloading is shared code (core/net/Updates.kt).
 */
package io.github.lionblaze55.countermand

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import io.github.lionblaze55.countermand.core.net.Release
import io.github.lionblaze55.countermand.core.net.Updates
import io.github.lionblaze55.countermand.ui.UpdateView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File

/** What the screen shows about updates. Everything here is read and changed on the main thread. */
class Updater(private val ctx: Activity) : UpdateView {
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val prefs = ctx.getSharedPreferences("countermand", Context.MODE_PRIVATE)

    /** A newer release found on GitHub, for the update panel. */
    override var release by mutableStateOf<Release?>(null); private set
    /** How far the download is, 0 to 1, or null when nothing is downloading. */
    override var progress by mutableStateOf<Float?>(null); private set
    /** One line about the last check or download, or empty. */
    override var message by mutableStateOf(""); private set
    override var checking by mutableStateOf(false); private set
    /** Whether the game looks for updates by itself when it starts. */
    override var auto by mutableStateOf(prefs.getBoolean("autoUpdate", true)); private set

    override fun setAutomatic(on: Boolean) { auto = on; prefs.edit().putBoolean("autoUpdate", on).apply() }

    /** Looks by itself at most every six hours, and says nothing unless there is an update. */
    fun autoCheck() { if (auto && System.currentTimeMillis() - prefs.getLong("updateCheck", 0L) > 6 * 3_600_000L) check(false) }

    /** Asks GitHub for the latest release. [manual] is true when the player pressed the button, and then the answer is always shown. */
    override fun check(manual: Boolean) {
        if (checking || progress != null) return
        checking = true; if (manual) message = "Looking for updates"
        scope.launch {
            try {
                val r = Updates.newer(BuildConfig.VERSION_NAME, ".apk")
                prefs.edit().putLong("updateCheck", System.currentTimeMillis()).apply()
                if (r != null) { release = r; message = "" } else if (manual) message = "You have the latest version"
            } catch (e: Exception) { if (manual) message = "Couldn't reach GitHub. Check your connection and try again." }
            checking = false
        }
    }

    override fun later() { if (progress == null) { release = null; message = "" } }

    /** Downloads the release, checks it, and hands it to Android's installer, which asks the player to confirm (and, the first time, to allow installs from Countermand). */
    override fun install() {
        val r = release ?: return
        if (progress != null) return
        progress = 0f; message = ""
        scope.launch {
            try {
                val dir = File(ctx.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
                val apk = File(dir, "countermand-${r.version}.apk")
                Updates.download(r, apk) { progress = it }
                val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", apk)
                ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: Exception) { message = "The update couldn't be downloaded. Try again in a moment." }
            progress = null
        }
    }

    fun close() = scope.cancel()
}
