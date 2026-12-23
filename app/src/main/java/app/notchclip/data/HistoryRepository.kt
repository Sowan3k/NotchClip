package app.notchclip.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

class HistoryRepository(context: Context, private val db: AppDatabase) {
    private val dao = db.transcripts()
    val audioDir: File = File(context.noBackupFilesDir, "audio").apply { mkdirs() }

    fun page(limit: Int): Flow<List<Transcript>> = dao.page(limit)
    fun search(query: String, limit: Int): Flow<List<Transcript>> =
        dao.search(query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_"), limit)
    fun latest(): Flow<Transcript?> = dao.latest()
    fun observe(id: Long): Flow<Transcript?> = dao.observe(id)
    fun count(): Flow<Int> = dao.count()

    suspend fun get(id: Long) = dao.get(id)
    suspend fun latestOnce() = dao.latestOnce()
    suspend fun insert(t: Transcript): Long = dao.insert(t)
    suspend fun updateText(id: Long, text: String) = dao.updateText(id, text, System.currentTimeMillis())
    suspend fun setPinned(ids: List<Long>, pinned: Boolean) = dao.setPinned(ids, pinned)
    suspend fun getMany(ids: List<Long>) = dao.getMany(ids)

    suspend fun delete(ids: List<Long>) = withContext(Dispatchers.IO) {
        dao.audioFiles(ids).forEach { File(audioDir, it).delete() }
        dao.delete(ids)
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        dao.allAudioFiles().forEach { File(audioDir, it).delete() }
        dao.clear()
        audioDir.listFiles()?.forEach { it.delete() }
    }

    /** How many transcripts a [days] auto-delete setting would remove now. Pinned ones don't count. */
    suspend fun countExpired(days: Int): Int = withContext(Dispatchers.IO) {
        if (days <= 0) 0 else dao.countOlderThan(System.currentTimeMillis() - days * 24L * 3600_000L)
    }

    /** Applies the auto-delete preference. Pinned transcripts are kept. */
    suspend fun applyRetention(days: Int) = withContext(Dispatchers.IO) {
        if (days <= 0) return@withContext
        val before = System.currentTimeMillis() - days * 24L * 3600_000L
        dao.expiredAudio(before).forEach { File(audioDir, it).delete() }
        dao.deleteOlderThan(before)
    }
}
