package app.notchclip.model

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.util.Log
import app.notchclip.core.SettingsRepository
import app.notchclip.transcribe.WhisperEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import kotlin.coroutines.coroutineContext

sealed interface ModelState {
    data object NotInstalled : ModelState
    data class Downloading(val downloaded: Long, val total: Long, val bytesPerSecond: Long) : ModelState {
        val fraction: Float get() = if (total > 0) downloaded.toFloat() / total else 0f
    }
    data class Paused(val downloaded: Long, val total: Long) : ModelState
    data class Verifying(val progress: Float) : ModelState
    data class Failed(val message: String, val downloaded: Long, val total: Long) : ModelState
    data object Installed : ModelState
}

/** Where the active model lives and what it is. */
data class ActiveModel(val id: String, val title: String, val file: File)

/**
 * Installs, verifies, imports and deletes speech models in app-private, non-backed-up storage.
 * A model only counts as installed after its size and SHA-256 match (or, for a manual import,
 * after whisper.cpp successfully loads it). Downloads go to a ".part" file and are renamed
 * atomically, so an interrupted or corrupted download can never be used.
 */
class ModelStore(
    private val context: Context,
    private val settings: SettingsRepository,
    private val engine: WhisperEngine,
    private val scope: CoroutineScope,
) {
    val dir: File = File(context.noBackupFilesDir, "models").apply { mkdirs() }
    private val customFile = File(dir, "custom-model.bin")

    private val _states = MutableStateFlow<Map<String, ModelState>>(emptyMap())
    val states: StateFlow<Map<String, ModelState>> = _states.asStateFlow()

    private val _active = MutableStateFlow<ActiveModel?>(null)
    val active: StateFlow<ActiveModel?> = _active.asStateFlow()

    private val jobs = HashMap<String, Job>()

    fun fileFor(spec: ModelSpec) = File(dir, spec.fileName)
    private fun partFor(spec: ModelSpec) = File(dir, spec.fileName + ".part")

    /** Fast scan on startup: sizes only. Full hashes are checked after download/import. */
    suspend fun refresh() = withContext(Dispatchers.IO) {
        val map = HashMap<String, ModelState>()
        for (spec in ModelCatalog.all) {
            val f = fileFor(spec)
            val part = partFor(spec)
            map[spec.id] = when {
                f.exists() && f.length() == spec.sizeBytes -> ModelState.Installed
                part.exists() && part.length() > 0 -> ModelState.Paused(part.length(), spec.sizeBytes)
                else -> ModelState.NotInstalled
            }
        }
        if (customFile.exists()) map[ModelCatalog.CUSTOM_ID] = ModelState.Installed
        // Keep in-flight states.
        _states.update { old -> map + old.filterValues { it is ModelState.Downloading || it is ModelState.Verifying } }
        resolveActive()
    }

    private suspend fun resolveActive() {
        val s = settings.current()
        var model: ActiveModel? = when (s.modelId) {
            ModelCatalog.CUSTOM_ID -> customFile.takeIf { it.exists() }?.let { ActiveModel(ModelCatalog.CUSTOM_ID, "Imported model", it) }
            else -> ModelCatalog.byId(s.modelId)?.let { spec ->
                fileFor(spec).takeIf { it.exists() && it.length() == spec.sizeBytes }?.let { ActiveModel(spec.id, spec.title, it) }
            }
        }
        if (model == null) {
            // Fall back to any installed model (e.g. the active one was deleted).
            val spec = ModelCatalog.all.firstOrNull { fileFor(it).let { f -> f.exists() && f.length() == it.sizeBytes } }
            model = spec?.let { ActiveModel(it.id, it.title, fileFor(it)) }
                ?: customFile.takeIf { it.exists() }?.let { ActiveModel(ModelCatalog.CUSTOM_ID, "Imported model", it) }
            if (model != null && model.id != s.modelId) settings.update { it.copy(modelId = model.id) }
        }
        _active.value = model
    }

    /**
     * The active model, scanning now if the startup scan hasn't found it yet. A tile, widget,
     * shortcut or shake can arrive in a freshly started process before that scan finishes; it
     * must not be mistaken for "no model installed". The scan only checks file sizes.
     */
    suspend fun activeOrScan(): ActiveModel? {
        active.value?.let { return it }
        refresh()
        return active.value
    }

    /** [activeOrScan] for callers on the main thread that must decide right away. */
    fun activeOrScanBlocking(): ActiveModel? = active.value ?: kotlinx.coroutines.runBlocking { activeOrScan() }

    suspend fun select(id: String) {
        settings.update { it.copy(modelId = id) }
        resolveActive()
    }

    fun freeBytes(): Long = runCatching { StatFs(dir.absolutePath).availableBytes }.getOrDefault(0L)

    fun requiredBytes(spec: ModelSpec): Long {
        val have = partFor(spec).length()
        return (spec.sizeBytes - have).coerceAtLeast(0) + HEADROOM
    }

    fun isDownloading(): Boolean = synchronized(jobs) { jobs.values.any { it.isActive } }

    /** Starts or resumes a download. Returns false if storage is insufficient. */
    fun download(spec: ModelSpec, onFinished: () -> Unit = {}): Boolean {
        if (freeBytes() < requiredBytes(spec)) {
            setState(spec.id, ModelState.Failed("Not enough free storage", partFor(spec).length(), spec.sizeBytes))
            onFinished()
            return false
        }
        synchronized(jobs) {
            if (jobs[spec.id]?.isActive == true) return true
            jobs[spec.id] = scope.launch(Dispatchers.IO) {
                try {
                    runDownload(spec)
                } finally {
                    synchronized(jobs) { jobs.remove(spec.id) }
                    onFinished()
                }
            }
        }
        return true
    }

    fun pause(spec: ModelSpec) {
        synchronized(jobs) { jobs.remove(spec.id) }?.cancel()
        val have = partFor(spec).length()
        setState(spec.id, if (have > 0) ModelState.Paused(have, spec.sizeBytes) else ModelState.NotInstalled)
    }

    suspend fun delete(spec: ModelSpec) = withContext(Dispatchers.IO) {
        synchronized(jobs) { jobs.remove(spec.id) }?.cancel()
        if (_active.value?.id == spec.id) engine.release()
        fileFor(spec).delete()
        partFor(spec).delete()
        setState(spec.id, ModelState.NotInstalled)
        resolveActive()
    }

    suspend fun deleteCustom() = withContext(Dispatchers.IO) {
        if (_active.value?.id == ModelCatalog.CUSTOM_ID) engine.release()
        customFile.delete()
        _states.update { it - ModelCatalog.CUSTOM_ID }
        resolveActive()
    }

    private fun setState(id: String, state: ModelState) = _states.update { it + (id to state) }

    private suspend fun runDownload(spec: ModelSpec) {
        val part = partFor(spec)
        var attempt = 0
        while (coroutineContext.isActive) {
            try {
                transfer(spec, part)
                break
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                attempt++
                val have = part.length()
                Log.w(TAG, "download attempt $attempt failed: ${e.javaClass.simpleName}")
                if (attempt >= MAX_ATTEMPTS) {
                    setState(spec.id, ModelState.Failed(describe(e), have, spec.sizeBytes))
                    return
                }
                setState(spec.id, ModelState.Downloading(have, spec.sizeBytes, 0))
                delay(1_500L * (1 shl attempt).coerceAtMost(16)) // 3 s, 6 s, 12 s, ...
            }
        }
        coroutineContext.ensureActive()
        if (part.length() != spec.sizeBytes) {
            part.delete()
            setState(spec.id, ModelState.Failed("The download was incomplete. Please try again.", 0, spec.sizeBytes))
            return
        }
        setState(spec.id, ModelState.Verifying(0f))
        val sha = Sha256.of(part) { p -> setState(spec.id, ModelState.Verifying(p)) }
        if (!sha.equals(spec.sha256, ignoreCase = true)) {
            part.delete()
            setState(spec.id, ModelState.Failed("The file failed its integrity check and was removed. Please download again.", 0, spec.sizeBytes))
            return
        }
        val target = fileFor(spec)
        target.delete()
        if (!part.renameTo(target)) {
            setState(spec.id, ModelState.Failed("Could not save the model.", 0, spec.sizeBytes))
            return
        }
        setState(spec.id, ModelState.Installed)
        val current = _active.value
        if (current == null) settings.update { it.copy(modelId = spec.id) }
        resolveActive()
    }

    private suspend fun transfer(spec: ModelSpec, part: File) {
        var have = part.length()
        if (have > spec.sizeBytes) { part.delete(); have = 0 }
        if (have == spec.sizeBytes) return
        setState(spec.id, ModelState.Downloading(have, spec.sizeBytes, 0))
        val conn = (URL(spec.url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 20_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "NotchClip-Android")
            setRequestProperty("Accept-Encoding", "identity")
            if (have > 0) setRequestProperty("Range", "bytes=$have-")
        }
        try {
            val code = conn.responseCode
            val append = when (code) {
                HttpURLConnection.HTTP_PARTIAL -> true
                HttpURLConnection.HTTP_OK -> false
                416 -> { part.delete(); throw IOException("Range not satisfiable") }
                else -> throw IOException("HTTP $code")
            }
            if (!append) have = 0
            FileOutputStream(part, append).use { out ->
                conn.inputStream.use { input ->
                    val buf = ByteArray(256 * 1024)
                    var lastTime = System.nanoTime()
                    var lastBytes = have
                    var speed = 0.0
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        have += n
                        val now = System.nanoTime()
                        val dt = (now - lastTime) / 1e9
                        if (dt >= 0.4) {
                            val inst = (have - lastBytes) / dt
                            speed = if (speed == 0.0) inst else speed * 0.7 + inst * 0.3
                            lastTime = now
                            lastBytes = have
                            setState(spec.id, ModelState.Downloading(have, spec.sizeBytes, speed.toLong()))
                        }
                    }
                    out.fd.sync()
                }
            }
            if (have < spec.sizeBytes) throw IOException("Connection closed early")
        } finally {
            conn.disconnect()
        }
    }

    private fun describe(e: IOException): String = when (e) {
        is UnknownHostException -> "No internet connection. Your progress is saved."
        is SocketTimeoutException -> "The connection timed out. Your progress is saved."
        else -> "The download was interrupted. Your progress is saved."
    }

    /**
     * Imports a model chosen by the user. Known files are identified by SHA-256; other files
     * must be ggml whisper models that whisper.cpp can load.
     */
    suspend fun import(uri: Uri, onProgress: (String) -> Unit): Result<String> = withContext(Dispatchers.IO) {
        val tmp = File(dir, "import.part")
        try {
            onProgress("Copying…")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tmp).use { input.copyTo(it, 1 shl 16) }
            } ?: return@withContext Result.failure(IOException("Could not open the file"))
            if (!Sha256.looksLikeGgmlModel(tmp)) {
                tmp.delete()
                return@withContext Result.failure(IOException("This is not a whisper.cpp (ggml) model file."))
            }
            onProgress("Verifying…")
            val sha = Sha256.of(tmp)
            val spec = ModelCatalog.bySha(sha)
            if (spec != null) {
                fileFor(spec).delete()
                tmp.renameTo(fileFor(spec))
                partFor(spec).delete()
                setState(spec.id, ModelState.Installed)
                select(spec.id)
                return@withContext Result.success(spec.title)
            }
            onProgress("Testing the model…")
            if (!engine.validate(tmp)) {
                tmp.delete()
                return@withContext Result.failure(IOException("The model could not be loaded."))
            }
            engine.release()
            customFile.delete()
            tmp.renameTo(customFile)
            setState(ModelCatalog.CUSTOM_ID, ModelState.Installed)
            select(ModelCatalog.CUSTOM_ID)
            Result.success("Imported model")
        } catch (e: CancellationException) {
            tmp.delete(); throw e
        } catch (e: Exception) {
            tmp.delete()
            Result.failure(e)
        }
    }

    companion object {
        private const val TAG = "NotchClipModels"
        private const val MAX_ATTEMPTS = 6
        const val HEADROOM = 64L * 1024 * 1024
    }
}
