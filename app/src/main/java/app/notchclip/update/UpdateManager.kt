package app.notchclip.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import app.notchclip.BuildConfig
import app.notchclip.capture.CaptureController
import app.notchclip.core.SettingsRepository
import app.notchclip.core.isBusy
import app.notchclip.model.Sha256
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

/**
 * Keeps NotchClip up to date from its own GitHub repository.
 *
 * It reads download/latest.json, downloads the APK it names, and checks three things before
 * installing: the size and SHA-256 match latest.json, the file is NotchClip with a higher
 * version, and it is signed with the same certificate as the installed app. Then it installs
 * through Android's package installer, while you are not recording. The only thing sent is an
 * ordinary download request to GitHub: no recordings, text, settings or identifiers.
 */
class UpdateManager(
    private val context: Context,
    private val settings: SettingsRepository,
    private val controller: CaptureController,
    private val latestUrl: String = LATEST_URL,
    private val allowedSources: List<String> = Release.ALLOWED_HOSTS,
) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()
    private val lock = Mutex()
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val dir get() = File(context.filesDir, "updates").apply { mkdirs() }
    private val apk get() = File(dir, "NotchClip-update.apk")

    val lastCheckedAt: Long get() = prefs.getLong(KEY_CHECKED, 0L)

    /** Checks only if the last check is older than [maxAgeMs]. Used when the app opens. */
    suspend fun checkIfStale(maxAgeMs: Long = 6 * HOUR) {
        if (System.currentTimeMillis() - lastCheckedAt < maxAgeMs) return
        run(UpdatePolicy.Trigger.APP_OPEN)
    }

    /** Checks GitHub, downloads a newer build when allowed, and installs it when the moment is right. */
    suspend fun run(trigger: UpdatePolicy.Trigger): UpdateState = lock.withLock {
        val s = settings.current()
        if (trigger != UpdatePolicy.Trigger.MANUAL && !s.autoUpdate) return@withLock _state.value
        _state.value = UpdateState.Checking
        val release = try {
            fetchLatest()
        } catch (e: Exception) {
            Log.w(TAG, "update check failed: ${e.javaClass.simpleName}")
            return@withLock set(UpdateState.Failed("Couldn't reach GitHub. Check your connection."))
        }
        prefs.edit().putLong(KEY_CHECKED, System.currentTimeMillis()).apply()
        if (release == null) return@withLock set(UpdateState.Failed("The update information on GitHub isn't valid."))
        if (!UpdatePolicy.isNewer(release, installedVersionCode())) {
            apk.delete()
            return@withLock set(UpdateState.UpToDate(System.currentTimeMillis()))
        }
        if (!UpdatePolicy.shouldDownload(trigger, s.autoUpdate, s.updateWifiOnly, onUnmetered())) {
            return@withLock set(UpdateState.Available(release))
        }
        try {
            download(release)
            verify(release)
        } catch (e: Exception) {
            Log.w(TAG, "update download failed: ${e.javaClass.simpleName}")
            apk.delete()
            return@withLock set(UpdateState.Failed(e.message?.takeIf { e is VerifyException } ?: "The download didn't finish. NotchClip will try again later."))
        }
        set(UpdateState.Ready(release))
        val auto = trigger != UpdatePolicy.Trigger.MANUAL &&
            UpdatePolicy.shouldInstall(trigger, s.autoUpdate, busy(), AppVisibility.visible)
        if (auto) installLocked(release) else _state.value
    }

    /** The Install button: installs a downloaded update now, unless a recording is in progress. */
    suspend fun installReady(): UpdateState = lock.withLock {
        val r = (_state.value as? UpdateState.Ready)?.release
            ?: (_state.value as? UpdateState.NeedsConfirm)?.release
            ?: return@withLock _state.value
        if (!UpdatePolicy.shouldInstall(UpdatePolicy.Trigger.MANUAL, true, busy(), true)) {
            return@withLock set(UpdateState.Failed("Finish your recording first, then tap Install."))
        }
        if (!apk.isFile) return@withLock set(UpdateState.Failed("The download is gone. Tap Check now."))
        installLocked(r)
    }

    private fun installLocked(r: Release): UpdateState {
        _state.value = UpdateState.Installing(r)
        return try {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setSize(apk.length())
                setInstallReason(PackageManager.INSTALL_REASON_USER)
                // Android 12+: an app may update itself without a prompt once it installed the
                // current version. The first update, or a phone that insists, asks you once.
                if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            val id = installer.createSession(params)
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out, 256 * 1024) }
                    session.fsync(out)
                }
                val status = Intent(context, UpdateReceiver::class.java)
                    .setAction(UpdateReceiver.ACTION_STATUS)
                    .putExtra(UpdateReceiver.EXTRA_VERSION, r.versionName)
                // The installer fills in the result, so the intent must be mutable; it is explicit.
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                session.commit(PendingIntent.getBroadcast(context, REQUEST_STATUS, status, flags).intentSender)
            }
            prefs.edit().putString(KEY_PENDING, r.versionName).apply()
            _state.value
        } catch (e: Exception) {
            Log.w(TAG, "install failed to start: ${e.javaClass.simpleName}")
            set(UpdateState.Failed("Android didn't start the install. Tap Install to try again."))
        }
    }

    // Called by UpdateReceiver.
    internal fun onNeedsConfirm() {
        val r = (_state.value as? UpdateState.Installing)?.release ?: (_state.value as? UpdateState.Ready)?.release
        if (r != null) _state.value = UpdateState.NeedsConfirm(r)
    }

    internal fun onFailed(message: String) { _state.value = UpdateState.Failed(message) }

    /** Version name the updater handed to Android, so the updated app can say it arrived. */
    internal fun takePendingVersion(): String? =
        prefs.getString(KEY_PENDING, null).also { prefs.edit().remove(KEY_PENDING).apply() }

    /** Removes a downloaded file once it is installed (or obsolete). */
    fun cleanUp() {
        val f = apk
        if (!f.isFile) return
        val code = archiveInfo(f)?.let { if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else @Suppress("DEPRECATION") it.versionCode.toLong() }
        if (code == null || code <= installedVersionCode()) f.delete()
    }

    // ---- Steps -------------------------------------------------------------------------

    private suspend fun fetchLatest(): Release? = withContext(Dispatchers.IO) {
        val conn = open(latestUrl)
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${conn.responseCode}")
            val body = conn.inputStream.use { input -> input.readNBytesCompat(64 * 1024) }
            Release.parse(String(body, Charsets.UTF_8), allowedSources)
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun download(r: Release) = withContext(Dispatchers.IO) {
        // Already downloaded and intact: nothing to do.
        if (apk.isFile && apk.length() == r.size && Sha256.of(apk) == r.sha256) return@withContext
        val part = File(dir, "NotchClip-update.part")
        part.delete()
        _state.value = UpdateState.Downloading(r, 0f)
        val conn = open(r.url)
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${conn.responseCode}")
            var have = 0L
            FileOutputStream(part).use { out ->
                conn.inputStream.use { input ->
                    val buf = ByteArray(128 * 1024)
                    var lastShown = 0f
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        have += n
                        if (have > r.size) throw VerifyException("The download is larger than expected, so it wasn't installed.")
                        out.write(buf, 0, n)
                        val p = have.toFloat() / r.size
                        if (p - lastShown >= 0.02f) { lastShown = p; _state.value = UpdateState.Downloading(r, p) }
                    }
                }
                out.fd.sync()
            }
            if (have != r.size) throw IOException("Connection closed early")
            if (!part.renameTo(apk)) throw IOException("Couldn't save the download")
        } finally {
            conn.disconnect()
            part.delete()
        }
    }

    private suspend fun verify(r: Release) = withContext(Dispatchers.IO) {
        if (Sha256.of(apk) != r.sha256) throw VerifyException("The download didn't match GitHub's checksum, so it wasn't installed.")
        val info = archiveInfo(apk) ?: throw VerifyException("The download isn't a valid app, so it wasn't installed.")
        if (info.packageName != context.packageName) throw VerifyException("The download isn't NotchClip, so it wasn't installed.")
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
        if (code != r.versionCode.toLong() || code <= installedVersionCode()) throw VerifyException("The download has an unexpected version, so it wasn't installed.")
        // Android itself refuses an update signed with a different key. Checking here too means a
        // wrong file is caught before any prompt. If a phone can't report the certificate, Android's
        // own check still applies at install time.
        val theirs = signingCerts(info)
        val ours = signingCerts(installedInfo())
        if (theirs.isNotEmpty() && ours.isNotEmpty() && theirs != ours) {
            throw VerifyException("The download isn't signed by NotchClip's developer, so it wasn't installed.")
        }
    }

    // ---- Helpers -----------------------------------------------------------------------

    private fun set(s: UpdateState): UpdateState { _state.value = s; return s }

    private fun busy() = controller.state.value.isBusy

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = true
        connectTimeout = 20_000
        readTimeout = 30_000
        useCaches = false
        setRequestProperty("User-Agent", "NotchClip-Android")
        setRequestProperty("Accept-Encoding", "identity")
        setRequestProperty("Cache-Control", "no-cache")
    }

    private fun onUnmetered(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private fun installedVersionCode(): Long = BuildConfig.VERSION_CODE.toLong()

    private fun installedInfo(): PackageInfo {
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        return if (Build.VERSION.SDK_INT >= 33) context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        else @Suppress("DEPRECATION") context.packageManager.getPackageInfo(context.packageName, flags)
    }

    private fun archiveInfo(f: File): PackageInfo? {
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        return if (Build.VERSION.SDK_INT >= 33) context.packageManager.getPackageArchiveInfo(f.path, PackageManager.PackageInfoFlags.of(flags.toLong()))
        else @Suppress("DEPRECATION") context.packageManager.getPackageArchiveInfo(f.path, flags)
    }

    private fun signingCerts(info: PackageInfo): Set<String> = runCatching {
        val sigs = if (Build.VERSION.SDK_INT >= 28) {
            val si = info.signingInfo ?: return emptySet()
            if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory
        } else @Suppress("DEPRECATION") info.signatures
        sigs.orEmpty().map { Sha256.of(it.toByteArray().inputStream()) }.toSet()
    }.getOrDefault(emptySet())

    private class VerifyException(message: String) : IOException(message)

    companion object {
        private const val TAG = "NotchClipUpdate"
        const val LATEST_URL = "https://raw.githubusercontent.com/Sowan3k/NotchClip/main/download/latest.json"
        private const val KEY_CHECKED = "checked_at"
        private const val KEY_PENDING = "pending_version"
        private const val REQUEST_STATUS = 7101
        const val HOUR = 60L * 60L * 1000L
    }
}

private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(8192)
    while (out.size() < max) {
        val n = read(buf, 0, minOf(buf.size, max - out.size()))
        if (n < 0) break
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}

/** Whether a NotchClip screen is visible, so an automatic install never closes the app under you. */
object AppVisibility {
    @Volatile private var started = 0
    val visible: Boolean get() = started > 0
    fun onStart() { started++ }
    fun onStop() { started = (started - 1).coerceAtLeast(0) }
}
