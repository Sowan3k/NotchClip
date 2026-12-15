package app.notchclip.screentext

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.languageid.LanguageIdentificationOptions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale

/**
 * ML Kit on-device translation and language detection.
 *
 * Language packs (about 30 MB each) download only when the user asks for one. After that,
 * translation runs entirely on the phone. Nothing here ever sends screen text anywhere: ML Kit
 * translates locally, and pack downloads fetch model files only.
 */
class TranslationManager {
    private val models = RemoteModelManager.getInstance()
    private val langId by lazy {
        LanguageIdentification.getClient(LanguageIdentificationOptions.Builder().setConfidenceThreshold(0.45f).build())
    }
    private val translators = LinkedHashMap<String, Translator>()
    private val lock = Mutex()

    /** Packs this session saw download successfully, in case ML Kit's list leaves one out. */
    private val confirmed = HashSet<String>()
    private val _downloaded = MutableStateFlow<Set<String>>(emptySet())
    val downloaded: StateFlow<Set<String>> = _downloaded.asStateFlow()
    private val _downloading = MutableStateFlow<Set<String>>(emptySet())
    val downloading: StateFlow<Set<String>> = _downloading.asStateFlow()
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    /** All languages ML Kit can translate, sorted by name. */
    val languages: List<String> by lazy { TranslateLanguage.getAllLanguages().sortedBy { displayName(it) } }

    suspend fun refresh() {
        val set = runCatching { models.getDownloadedModels(TranslateRemoteModel::class.java).await().map { it.language }.toSet() }
            .getOrDefault(_downloaded.value)
        _downloaded.value = set + synchronized(confirmed) { confirmed.toSet() }
        _loaded.value = true
    }

    fun isDownloaded(code: String) = code in _downloaded.value

    /** Downloads one language pack. Runs only when the user asks. */
    suspend fun download(code: String, wifiOnly: Boolean): Result<Unit> {
        _downloading.update { it + code }
        return try {
            val cond = DownloadConditions.Builder().apply { if (wifiOnly) requireWifi() }.build()
            models.download(TranslateRemoteModel.Builder(code).build(), cond).await()
            synchronized(confirmed) { confirmed.add(code) }
            refresh()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            _downloading.update { it - code }
        }
    }

    suspend fun delete(code: String): Result<Unit> = try {
        lock.withLock {
            translators.entries.removeAll { (k, t) -> if (code in k.split('>')) { t.close(); true } else false }
        }
        models.deleteDownloadedModel(TranslateRemoteModel.Builder(code).build()).await()
        synchronized(confirmed) { confirmed.remove(code) }
        refresh()
        Result.success(Unit)
    } catch (e: Exception) {
        Result.failure(e)
    }

    /** Detects the language of [text] on device. Returns an ML Kit translate code, or null. */
    suspend fun identify(text: String): String? {
        if (text.count { it.isLetter() } < 4) return null
        val tag = runCatching { langId.identifyLanguage(text.take(1500)).await() }.getOrNull() ?: return null
        if (tag == "und") return null
        return TranslateLanguage.fromLanguageTag(tag)
    }

    suspend fun translate(text: String, from: String, to: String): String {
        val t = lock.withLock {
            val key = "$from>$to"
            translators.remove(key)?.also { translators[key] = it }
                ?: Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(from).setTargetLanguage(to).build()).also {
                    translators[key] = it
                    // Keep a few pairs warm; each holds its models in memory.
                    while (translators.size > 3) {
                        val oldest = translators.keys.first()
                        translators.remove(oldest)?.close()
                    }
                }
        }
        return t.translate(text).await()
    }

    /** Frees translator memory once the overlay closes. Packs stay on disk. */
    suspend fun release() = lock.withLock {
        translators.values.forEach { it.close() }
        translators.clear()
    }

    companion object {
        const val PACK_SIZE_MB = 30

        fun displayName(code: String): String {
            val loc = Locale.forLanguageTag(code)
            val name = loc.getDisplayLanguage(Locale.getDefault())
            return if (name.isBlank() || name == code) code else name.replaceFirstChar { it.titlecase(Locale.getDefault()) }
        }

        /** The language's own name for itself, e.g. বাংলা for Bengali. */
        fun nativeName(code: String): String {
            val loc = Locale.forLanguageTag(code)
            return loc.getDisplayLanguage(loc).replaceFirstChar { it.titlecase(loc) }
        }
    }
}
