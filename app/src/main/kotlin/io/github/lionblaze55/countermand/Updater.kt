/*
 * The Android side of updating: handing a downloaded release to Android's installer. When to look for one
 * is shared with Linux (shared/.../ui/Updating.kt), and so is finding and downloading it (core/net/Updates.kt).
 */
package io.github.lionblaze55.countermand

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.core.content.FileProvider
import io.github.lionblaze55.countermand.core.net.Release
import io.github.lionblaze55.countermand.core.net.Updates
import io.github.lionblaze55.countermand.ui.Updating
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/** [prefs] is where the two things an updater remembers are kept. */
class Updater(
    private val ctx: Activity,
    prefs: SharedPreferences = ctx.getSharedPreferences("countermand", Context.MODE_PRIVATE),
) :
    Updating(
        BuildConfig.VERSION_NAME,
        ".apk",
        CoroutineScope(Dispatchers.Main + SupervisorJob()),
        prefs.getBoolean("autoUpdate", true),
        prefs.getLong("updateCheck", 0L),
        { auto, checked ->
            prefs.edit().putBoolean("autoUpdate", auto).putLong("updateCheck", checked).apply()
        },
    ) {
    /**
     * Downloads the release, checks it, and hands it to Android's installer, which asks the player
     * to confirm (and, the first time, to allow installs from Countermand).
     */
    override suspend fun fetch(r: Release) {
        try {
            val dir =
                File(ctx.cacheDir, "updates").apply {
                    mkdirs()
                    listFiles()?.forEach { it.delete() }
                }
            val apk = File(dir, "countermand-${r.version}.apk")
            Updates.download(r, apk) { progress = it }
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", apk)
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK
                    )
            )
        } catch (e: Exception) {
            message = "The update couldn't be downloaded. Try again in a moment."
        }
        progress = null
    }

    fun close() = scope.cancel()
}
