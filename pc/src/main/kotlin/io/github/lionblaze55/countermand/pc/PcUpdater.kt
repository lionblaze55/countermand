/*
 * Updating on Linux. A new version is downloaded and unpacked beside the running one; then a small shell
 * script waits for the game to close, swaps the folders and starts the new one. If the swap fails, the old
 * version is put back. Only a game started from its packed folder can do this: run from source, or from a
 * folder it can't write to, there is no updater. The same approach as Holotrace.
 */
package io.github.lionblaze55.countermand.pc

import io.github.lionblaze55.countermand.core.net.Release
import io.github.lionblaze55.countermand.core.net.Updates
import io.github.lionblaze55.countermand.ui.Updating
import java.io.File
import java.io.IOException
import java.util.prefs.Preferences
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext

class PcUpdater(
    private val home: File,
    version: String,
    main: CoroutineDispatcher,
    prefs: Preferences = Preferences.userRoot().node("countermand"),
    private val quit: () -> Unit,
) :
    Updating(
        version,
        FILE,
        CoroutineScope(main + SupervisorJob()),
        prefs.getBoolean("autoUpdate", true),
        prefs.getLong("updateCheck", 0L),
        { auto, checked ->
            prefs.putBoolean("autoUpdate", auto)
            prefs.putLong("updateCheck", checked)
        },
    ) {
    private val work = File(home, ".update")

    /**
     * Downloads and unpacks the release, then closes the game; the script started here swaps the
     * new version in and starts it.
     */
    override suspend fun fetch(r: Release) {
        try {
            withContext(Dispatchers.IO) {
                work.deleteRecursively()
                if (!work.mkdir()) throw IOException("Can't write to $home")
            }
            val file = File(work, "download.tar.gz")
            Updates.download(r, file) { progress = it }
            withContext(Dispatchers.IO) {
                val tar =
                    ProcessBuilder("tar", "xzf", file.path, "-C", work.path)
                        .inheritIO()
                        .start()
                        .waitFor()
                if (tar != 0 || !File(work, "countermand/bin/countermand").canExecute())
                    throw IOException("The download couldn't be unpacked")
                file.delete()
            }
            ProcessBuilder(
                    "sh",
                    "-c",
                    SWAP,
                    "countermand-update",
                    ProcessHandle.current().pid().toString(),
                    home.path,
                )
                .inheritIO()
                .apply {
                    // the launcher leaves itself a note here, and a new launcher that found it
                    // would think it was half started already
                    environment().keys.removeAll { "JPACKAGE" in it }
                }
                .start()
            quit()
        } catch (e: Exception) {
            work.deleteRecursively()
            message = "The update couldn't be installed. Try again in a moment."
            progress = null
        }
    }

    companion object {
        const val FILE = "-linux-x64.tar.gz"

        /**
         * The folder of the packed game this is running from, or null where it can't update itself.
         */
        fun home(): File? {
            val launcher = File(System.getProperty("jpackage.app-path") ?: return null)
            val home = launcher.canonicalFile.parentFile?.parentFile ?: return null
            return if (listOf(home, File(home, "bin"), File(home, "lib")).all { it.canWrite() })
                home
            else null
        }

        /**
         * Takes the process to wait for and the game's folder. If the new version can't be moved
         * in, the old one goes back.
         */
        private val SWAP =
            """
            while kill -0 "$1" 2>/dev/null; do sleep 0.1; done
            cd "$2" || exit 1
            mkdir .update/old
            if ! { mv bin lib .update/old/ && mv .update/countermand/bin .update/countermand/lib . ; }; then
              for d in bin lib; do
                if [ -d .update/old/${'$'}d ]; then rm -rf "./${'$'}d"; mv ".update/old/${'$'}d" . ; fi
              done
            fi
            rm -rf ./.update
            exec bin/countermand
        """
                .trimIndent()
    }
}
