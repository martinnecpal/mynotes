package sk.peropoznamky.update

import android.content.pm.PackageInstaller
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import sk.peropoznamky.R
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import kotlin.concurrent.thread

class UpdateTest {
    private var answer: Pair<Int, ByteArray> = 200 to ByteArray(0)
    private val server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1")).also { srv ->
        thread(isDaemon = true) {
            while (!srv.isClosed) runCatching {
                srv.accept().use { s ->
                    val input = s.getInputStream().bufferedReader()
                    while (input.readLine().isNotEmpty()) Unit
                    val (code, data) = answer
                    s.getOutputStream().apply {
                        write("HTTP/1.1 $code X\r\nContent-Length: ${data.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(data)
                        flush()
                    }
                }
            }
        }
    }
    private val url = "http://127.0.0.1:${server.localPort}"
    private val client = ReleaseClient(url)

    @After fun stop() = server.close()

    private fun json(tag: String = "v0.4-build42", asset: String = "PeroPoznamky.apk") =
        """{"tag_name":"$tag","assets":[{"name":"$asset","size":8092201,"digest":"sha256:1bbe","browser_download_url":"https://x/a.apk"}]}"""

    private fun release(data: ByteArray, sha: String? = null) = AppRelease("0.5", 43, url, data.size.toLong(), sha)

    @Test fun latestReadsRelease() {
        answer = 200 to json().toByteArray()
        val r = client.latest()!!
        assertEquals("0.4", r.name)
        assertEquals(142, r.versionCode)
        assertEquals("https://x/a.apk", r.url)
        assertEquals(8092201L, r.size)
        assertEquals("1bbe", r.sha256)
    }

    @Test fun unexpectedReleaseIsIgnored() {
        assertNull(ReleaseClient.parse(json(tag = "pr-19")))
        assertNull(ReleaseClient.parse(json(asset = "ine.zip")))
        assertThrows(IOException::class.java) { ReleaseClient.parse("<html>") }
    }

    @Test fun serverErrorIsIOException() {
        answer = 403 to "{}".toByteArray()
        assertThrows(IOException::class.java) { client.latest() }
    }

    @Test fun downloadChecksSizeAndHash() {
        val data = ByteArray(200_000) { it.toByte() }
        val sha = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
        answer = 200 to data
        val out = ByteArrayOutputStream()
        var last = 0f
        client.download(release(data, sha), out) { last = it }
        assertArrayEquals(data, out.toByteArray())
        assertEquals(1f, last)
        assertThrows(IOException::class.java) { client.download(release(data, "00"), ByteArrayOutputStream()) {} }
        assertThrows(IOException::class.java) { client.download(release(ByteArray(5)), ByteArrayOutputStream()) {} }
    }

    @Test fun playProtectRejectionIsExplained() {
        val aborted = PackageInstaller.STATUS_FAILURE_ABORTED
        assertNull(installError(aborted, "INSTALL_FAILED_ABORTED: User rejected permissions"))
        assertNull(installError(aborted, null))
        val text = installError(aborted, "INSTALL_FAILED_VERIFICATION_FAILURE: Install not allowed for file:///data/app/vmdl870158939.tmp")
        assertEquals(R.string.install_play_protect, text)
    }

    @Test fun checksOncePerInterval() {
        val t = 1_000_000_000_000L
        assertTrue(UpdateSchedule.shouldCheck(t, 0))
        assertFalse(UpdateSchedule.shouldCheck(t, t - UpdateSchedule.CHECK_INTERVAL + 1))
        assertTrue(UpdateSchedule.shouldCheck(t, t - UpdateSchedule.CHECK_INTERVAL))
        assertTrue(UpdateSchedule.shouldCheck(t, t + 1)) // hodiny posunuté dozadu
    }

    @Test fun offersOnlyNewerAndRespectsLater() {
        val t = 1_000_000_000_000L
        assertTrue(UpdateSchedule.shouldOffer(t, 142, 143, 0, 0))
        assertFalse(UpdateSchedule.shouldOffer(t, 142, 142, 0, 0))
        assertFalse(UpdateSchedule.shouldOffer(t, 143, 142, 0, 0)) // testovacie APK z PR je novšie
        assertFalse(UpdateSchedule.shouldOffer(t, 142, 143, 143, t - 1))
        assertTrue(UpdateSchedule.shouldOffer(t, 142, 144, 143, t - 1))
        assertTrue(UpdateSchedule.shouldOffer(t, 142, 143, 143, t - UpdateSchedule.SNOOZE))
    }
}
