package io.github.lionblaze55.countermand.core.net

import com.sun.net.httpserver.HttpServer
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** The updater against a small web server standing in for GitHub. */
class UpdatesTest {
    private lateinit var server: HttpServer
    private val file = ByteArray(300_000) { (it * 31).toByte() }
    private var checksum =
        MessageDigest.getInstance("SHA-256").digest(file).joinToString("") { "%02x".format(it) }
    private var tag = "v3.0.2"
    private val was = Updates.latest

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val base = "http://127.0.0.1:${server.address.port}"
        fun serve(path: String, body: () -> ByteArray) =
            server.createContext(path) { x ->
                val b = body()
                x.sendResponseHeaders(200, b.size.toLong())
                x.responseBody.use { it.write(b) }
            }
        serve("/latest") {
            """{"tag_name":"$tag","body":"## 3.0.2\n\n- **Fixed** a thing\n  that wrapped.\n\n**Install:** open it.","assets":[
            {"name":"countermand-3.0.2.apk.sha256","browser_download_url":"$base/app.apk.sha256","size":90},
            {"name":"countermand-3.0.2.apk","browser_download_url":"$base/app.apk","size":${file.size}},
            {"name":"countermand-3.0.2-linux-x64.tar.gz","browser_download_url":"$base/linux.tar.gz","size":5}]}"""
                .toByteArray()
        }
        serve("/app.apk.sha256") { "$checksum  countermand-3.0.2.apk\n".toByteArray() }
        serve("/app.apk") { file }
        server.start()
        Updates.latest = "$base/latest"
    }

    @After
    fun stop() {
        server.stop(0)
        Updates.latest = was
    }

    @Test
    fun versionsCompareNumberByNumber() {
        assertTrue(Updates.isNewer("3.0.2", "3.0.1"))
        assertTrue(Updates.isNewer("v3.10.0", "3.9.9"))
        assertTrue(Updates.isNewer("3.0.1", "3.0.0-preview1"))
        assertFalse(Updates.isNewer("3.0.1", "3.0.1"))
        assertFalse(Updates.isNewer("3.0.1", "3.1"))
    }

    @Test
    fun findsANewerReleaseAndPicksThisPlatformsFile() = runBlocking {
        val apk = Updates.newer("3.0.1", ".apk")!!
        assertEquals("3.0.2", apk.version)
        assertTrue(apk.url.endsWith("/app.apk"))
        assertEquals(file.size.toLong(), apk.size)
        assertEquals("3.0.2\n\n• Fixed a thing that wrapped.", apk.notes)
        assertTrue(Updates.newer("3.0.1", "-linux-x64.tar.gz")!!.url.endsWith("/linux.tar.gz"))
        assertNull(Updates.newer("3.0.2", ".apk"))
        assertNull(Updates.newer("3.1.0", ".apk"))
    }

    @Test
    fun downloadsAndChecksTheFile() = runBlocking {
        val to = File.createTempFile("update", ".apk")
        var last = 0f
        Updates.download(Updates.newer("3.0.1", ".apk")!!, to) { last = it }
        assertArrayEquals(file, to.readBytes())
        assertEquals(1f, last, 0f)
        to.delete()
        Unit
    }

    /**
     * Against GitHub itself: only when COUNTERMAND_LIVE is set, since it needs the internet and a
     * published release.
     */
    @Test
    fun findsAndDownloadsTheRealLatestRelease() = runBlocking {
        org.junit.Assume.assumeTrue(System.getenv("COUNTERMAND_LIVE") != null)
        Updates.latest = was
        val r = Updates.newer("3.0.0", ".apk")!!
        val to = File.createTempFile("update", ".apk")
        Updates.download(r, to) {}
        println("live: version ${r.version}, ${to.length()} bytes, checksum matches")
        assertEquals(r.size, to.length())
        to.delete()
        Unit
    }

    @Test
    fun refusesAFileThatDoesNotMatchItsChecksum() = runBlocking {
        checksum = "0".repeat(64)
        val to = File.createTempFile("update", ".apk")
        try {
            Updates.download(Updates.newer("3.0.1", ".apk")!!, to) {}
            fail("accepted a bad file")
        } catch (e: IOException) {
            assertFalse(to.exists())
        }
    }
}
