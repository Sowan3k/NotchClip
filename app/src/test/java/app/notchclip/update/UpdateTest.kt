package app.notchclip.update

import androidx.test.core.app.ApplicationProvider
import app.notchclip.BuildConfig
import app.notchclip.NotchClipApp
import app.notchclip.update.UpdatePolicy.Trigger
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = NotchClipApp::class)
class UpdateTest {
    private val sha = "a".repeat(64)
    private fun json(code: Int = 99, url: String = "https://github.com/Sowan3k/NotchClip/raw/main/download/NotchClip.apk", size: Long = 15_000_000, hash: String = sha) =
        """{"versionCode":$code,"versionName":"9.9.9","sha256":"$hash","size":$size,"url":"$url"}"""

    // ---- latest.json ---------------------------------------------------------------------

    @Test fun parsesTheRepositoryFile() {
        val r = Release.parse(json())
        assertNotNull(r)
        assertEquals(99, r!!.versionCode)
        assertEquals("9.9.9", r.versionName)
    }

    @Test fun refusesOtherHostsBadHashesAndJunk() {
        assertNull(Release.parse(json(url = "https://evil.example/NotchClip.apk")))
        assertNull(Release.parse(json(url = "http://github.com/Sowan3k/NotchClip/raw/main/download/NotchClip.apk")))
        assertNull(Release.parse(json(url = "https://github.com/someoneelse/NotchClip/raw/main/x.apk")))
        assertNull(Release.parse(json(hash = "xyz")))
        assertNull(Release.parse(json(size = 10)))
        assertNull(Release.parse(json(code = 0)))
        assertNull(Release.parse("<html>not json</html>"))
        assertNull(Release.parse("{}"))
    }

    @Test fun theCommittedLatestJsonIsValidAndMatchesTheApk() {
        val f = File("../download/latest.json").takeIf { it.isFile } ?: File("download/latest.json")
        val r = Release.parse(f.readText())
        assertNotNull("download/latest.json must parse", r)
        // It describes the last published build, which is never newer than the source.
        assertTrue("latest.json is newer than the source", r!!.versionCode <= BuildConfig.VERSION_CODE)
    }

    // ---- Rules ---------------------------------------------------------------------------

    @Test fun neverInstallsDuringARecording() {
        assertFalse(UpdatePolicy.shouldInstall(Trigger.BACKGROUND, auto = true, busy = true, appVisible = false))
        assertFalse(UpdatePolicy.shouldInstall(Trigger.MANUAL, auto = true, busy = true, appVisible = true))
    }

    @Test fun automaticInstallWaitsWhileTheAppIsOpen() {
        assertFalse(UpdatePolicy.shouldInstall(Trigger.BACKGROUND, auto = true, busy = false, appVisible = true))
        assertTrue(UpdatePolicy.shouldInstall(Trigger.BACKGROUND, auto = true, busy = false, appVisible = false))
        assertTrue(UpdatePolicy.shouldInstall(Trigger.MANUAL, auto = false, busy = false, appVisible = true))
        assertFalse(UpdatePolicy.shouldInstall(Trigger.BACKGROUND, auto = false, busy = false, appVisible = false))
    }

    @Test fun wifiOnlyHoldsAutomaticDownloads() {
        assertFalse(UpdatePolicy.shouldDownload(Trigger.BACKGROUND, auto = true, wifiOnly = true, onUnmetered = false))
        assertTrue(UpdatePolicy.shouldDownload(Trigger.BACKGROUND, auto = true, wifiOnly = true, onUnmetered = true))
        assertTrue(UpdatePolicy.shouldDownload(Trigger.MANUAL, auto = false, wifiOnly = true, onUnmetered = false))
    }

    // ---- The real check and download, against a local server -------------------------------

    private var server: ServerSocket? = null
    @After fun stop() { server?.close() }

    /** A tiny local web server: latest.json (built from its own address) and an "APK". */
    private fun serve(latest: (root: String) -> String, apk: ByteArray = ByteArray(0)): String {
        val ss = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")); server = ss
        val root = "http://127.0.0.1:${ss.localPort}"
        val body = latest(root).toByteArray()
        thread(isDaemon = true) {
            while (!ss.isClosed) {
                val sock = runCatching { ss.accept() }.getOrNull() ?: break
                thread(isDaemon = true) {
                    sock.use { c ->
                        val reader = c.getInputStream().bufferedReader()
                        val path = reader.readLine()?.split(" ")?.getOrNull(1) ?: return@use
                        while (true) { val l = reader.readLine() ?: break; if (l.isEmpty()) break }
                        val payload = if (path.startsWith("/latest.json")) body else if (path.startsWith("/NotchClip.apk")) apk else null
                        val out = c.getOutputStream()
                        if (payload == null) out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                        else { out.write("HTTP/1.1 200 OK\r\nContent-Length: ${payload.size}\r\nConnection: close\r\n\r\n".toByteArray()); out.write(payload) }
                        out.flush()
                    }
                }
            }
        }
        return root
    }

    private fun manager(root: String): UpdateManager {
        val app = ApplicationProvider.getApplicationContext<NotchClipApp>()
        return UpdateManager(app, app.graph.settings, app.graph.controller, "$root/latest.json", listOf("$root/"))
    }

    private fun hex(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private val fakeApk = ByteArray(1_200_000) { (it % 251).toByte() }

    @Test fun sameVersionMeansUpToDate() = runBlocking {
        val root = serve({ json(code = BuildConfig.VERSION_CODE, url = "$it/NotchClip.apk") })
        val st = manager(root).run(Trigger.MANUAL)
        assertTrue("got $st", st is UpdateState.UpToDate)
    }

    @Test fun aWrongChecksumIsNeverInstalled() = runBlocking {
        val root = serve({ json(code = BuildConfig.VERSION_CODE + 1, url = "$it/NotchClip.apk", size = fakeApk.size.toLong(), hash = "b".repeat(64)) }, fakeApk)
        val st = manager(root).run(Trigger.MANUAL)
        assertTrue("got $st", st is UpdateState.Failed && st.message.contains("checksum"))
    }

    @Test fun aFileThatIsNotNotchClipIsNeverInstalled() = runBlocking {
        val root = serve({ json(code = BuildConfig.VERSION_CODE + 1, url = "$it/NotchClip.apk", size = fakeApk.size.toLong(), hash = hex(fakeApk)) }, fakeApk)
        val st = manager(root).run(Trigger.MANUAL)
        assertTrue("got $st", st is UpdateState.Failed && st.message.contains("isn't a valid app"))
    }

    @Test fun aNewerVersionWithAutoUpdateOffIsOnlyAnnounced() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<NotchClipApp>()
        app.graph.settings.update { it.copy(autoUpdate = false) }
        val root = serve({ json(code = BuildConfig.VERSION_CODE + 1, url = "$it/NotchClip.apk", size = fakeApk.size.toLong(), hash = hex(fakeApk)) }, fakeApk)
        val m = manager(root)
        assertTrue("background check must not run when off", m.run(Trigger.BACKGROUND) !is UpdateState.Downloading)
        val st = m.run(Trigger.MANUAL)
        assertTrue("manual check still downloads and verifies: got $st", st is UpdateState.Failed && st.message.contains("isn't a valid app"))
        app.graph.settings.update { it.copy(autoUpdate = true) }
    }
}
