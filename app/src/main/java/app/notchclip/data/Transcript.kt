package app.notchclip.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "transcripts", indices = [Index("created_at")])
data class Transcript(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "duration_ms") val durationMs: Long,
    val text: String,
    val pinned: Boolean = false,
    val model: String = "",
    @ColumnInfo(name = "edited_at") val editedAt: Long? = null,
    /** File name of retained audio in app storage, only when the user enabled audio retention. */
    @ColumnInfo(name = "audio_file") val audioFile: String? = null,
)

@Dao
interface TranscriptDao {
    @Insert
    suspend fun insert(t: Transcript): Long

    @Query("SELECT * FROM transcripts WHERE id = :id")
    fun observe(id: Long): Flow<Transcript?>

    @Query("SELECT * FROM transcripts WHERE id = :id")
    suspend fun get(id: Long): Transcript?

    /** Pinned first, then newest first. Bounded by [limit]; the list grows as the user scrolls. */
    @Query("SELECT * FROM transcripts ORDER BY pinned DESC, created_at DESC LIMIT :limit")
    fun page(limit: Int): Flow<List<Transcript>>

    @Query("SELECT * FROM transcripts WHERE text LIKE '%' || :q || '%' ESCAPE '\\' ORDER BY pinned DESC, created_at DESC LIMIT :limit")
    fun search(q: String, limit: Int): Flow<List<Transcript>>

    @Query("SELECT * FROM transcripts ORDER BY created_at DESC LIMIT 1")
    fun latest(): Flow<Transcript?>

    @Query("SELECT * FROM transcripts ORDER BY created_at DESC LIMIT 1")
    suspend fun latestOnce(): Transcript?

    @Query("SELECT COUNT(*) FROM transcripts")
    fun count(): Flow<Int>

    @Query("UPDATE transcripts SET text = :text, edited_at = :editedAt WHERE id = :id")
    suspend fun updateText(id: Long, text: String, editedAt: Long)

    @Query("UPDATE transcripts SET pinned = :pinned WHERE id IN (:ids)")
    suspend fun setPinned(ids: List<Long>, pinned: Boolean)

    @Query("SELECT * FROM transcripts WHERE id IN (:ids) ORDER BY created_at ASC")
    suspend fun getMany(ids: List<Long>): List<Transcript>

    @Query("DELETE FROM transcripts WHERE id IN (:ids)")
    suspend fun delete(ids: List<Long>)

    @Query("SELECT audio_file FROM transcripts WHERE audio_file IS NOT NULL AND (id IN (:ids))")
    suspend fun audioFiles(ids: List<Long>): List<String>

    @Query("SELECT audio_file FROM transcripts WHERE audio_file IS NOT NULL")
    suspend fun allAudioFiles(): List<String>

    @Query("SELECT audio_file FROM transcripts WHERE audio_file IS NOT NULL AND pinned = 0 AND created_at < :before")
    suspend fun expiredAudio(before: Long): List<String>

    @Query("DELETE FROM transcripts WHERE pinned = 0 AND created_at < :before")
    suspend fun deleteOlderThan(before: Long): Int

    @Query("SELECT COUNT(*) FROM transcripts WHERE pinned = 0 AND created_at < :before")
    suspend fun countOlderThan(before: Long): Int

    @Query("DELETE FROM transcripts")
    suspend fun clear()
}

@Database(entities = [Transcript::class], version = 1, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun transcripts(): TranscriptDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "notchclip.db").build()
    }
}
