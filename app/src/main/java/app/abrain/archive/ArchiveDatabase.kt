package app.abrain.archive

import androidx.room.Dao
import androidx.room.Database
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow
import app.abrain.memory.MemoryDao
import app.abrain.memory.MemoryDimension
import app.abrain.memory.MemoryRevision
import app.abrain.memory.MemorySource

@Entity(tableName = "sessions")
data class Session(
    @androidx.room.PrimaryKey val id: String,
    val createdAt: Long,
    val status: String = "recording",
    val reason: String? = null,
    @ColumnInfo(defaultValue = "'listening'") val kind: String = "listening",
)

@Entity(
    tableName = "segments",
    primaryKeys = ["sessionId", "sequence"],
    foreignKeys = [
        ForeignKey(entity = Session::class, parentColumns = ["id"], childColumns = ["sessionId"]),
    ],
)
data class Segment(val sessionId: String, val sequence: Int, val startMs: Long, val frames: Int)

@Entity(
    tableName = "voice_lines",
    primaryKeys = ["sessionId", "ordinal"],
    foreignKeys = [
        ForeignKey(entity = Session::class, parentColumns = ["id"], childColumns = ["sessionId"]),
    ],
)
data class VoiceLine(
    val sessionId: String,
    val ordinal: Int,
    val speaker: String,
    val text: String,
    val interrupted: Boolean,
)

@Entity(tableName = "listening_lines", primaryKeys = ["sessionId", "itemKey"],
    foreignKeys = [ForeignKey(entity = Session::class, parentColumns = ["id"], childColumns = ["sessionId"])])
data class ListeningLine(
    val sessionId: String,
    val itemKey: String,
    val offsetMs: Long,
    val text: String,
    val status: String,
    @ColumnInfo(defaultValue = "NULL") val endMs: Long? = null,
    @ColumnInfo(defaultValue = "'[]'") val wordsJson: String = "[]",
    @ColumnInfo(defaultValue = "''") val rawJson: String = "",
    @ColumnInfo(defaultValue = "''") val model: String = "",
)

@Entity(tableName = "recognition_tasks")
data class RecognitionTask(
    @androidx.room.PrimaryKey val taskId: String,
    val sessionId: String,
    val model: String,
    val optionsJson: String,
    val rawJson: String,
    val duration: Long,
    val inputTokens: Long,
    val outputTokens: Long,
    val totalTokens: Long,
    val finished: Boolean,
)

@Entity(tableName = "listening_summaries")
data class ListeningSummary(
    @androidx.room.PrimaryKey val sessionId: String,
    val markdown: String,
    val status: String,
    val error: String,
)

@Entity(tableName = "imported_audio")
data class ImportedAudio(
    @androidx.room.PrimaryKey val sessionId: String,
    val name: String,
    val format: String,
    @ColumnInfo(defaultValue = "0") val decoded: Boolean = false,
)

@Dao
interface ArchiveDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun saveTask(task: RecognitionTask)
    @Query("SELECT * FROM recognition_tasks WHERE sessionId = :id ORDER BY taskId")
    fun recognitionTasks(id: String): List<RecognitionTask>
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun saveSummary(summary: ListeningSummary)
    @Query("SELECT * FROM listening_summaries WHERE sessionId = :id")
    fun summary(id: String): ListeningSummary?
    @Query("SELECT * FROM listening_summaries WHERE sessionId = :id")
    fun observeSummary(id: String): Flow<ListeningSummary?>
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun saveImport(audio: ImportedAudio)
    @Query("SELECT * FROM imported_audio WHERE sessionId = :id")
    fun importedAudio(id: String): ImportedAudio?
    @Query("DELETE FROM recognition_tasks WHERE sessionId = :id")
    fun deleteRecognitionTasks(id: String)
    @Query("DELETE FROM listening_summaries WHERE sessionId = :id")
    fun deleteSummary(id: String)
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun saveListeningLine(line: ListeningLine)
    @Query("SELECT * FROM listening_lines WHERE sessionId = :id ORDER BY offsetMs, itemKey")
    fun listeningLines(id: String): List<ListeningLine>
    @Insert fun insertSession(session: Session)
    @Insert fun insertVoiceLine(line: VoiceLine)

    @Query("SELECT * FROM voice_lines WHERE sessionId = :id ORDER BY ordinal")
    fun voiceLines(id: String): List<VoiceLine>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertSegment(segment: Segment)

    @Query("SELECT * FROM sessions WHERE id = :id")
    fun session(id: String): Session?

    @Query("SELECT * FROM segments WHERE sessionId = :id ORDER BY sequence")
    fun segments(id: String): List<Segment>

    @Query("UPDATE sessions SET status = :status, reason = :reason WHERE id = :id")
    fun setState(id: String, status: String, reason: String?)

    @Query("UPDATE sessions SET status = 'interrupted', reason = '上次录音意外中断' WHERE status IN ('recording', 'paused')")
    fun markInterrupted()

    @Query(
        """SELECT sessions.*, COALESCE(SUM(segments.frames), 0) AS frameCount
            FROM sessions LEFT JOIN segments ON sessions.id = segments.sessionId
            GROUP BY sessions.id ORDER BY sessions.createdAt DESC""",
    )
    fun summaries(): Flow<List<SessionSummaryRow>>
}

data class SessionSummaryRow(@androidx.room.Embedded val session: Session, val frameCount: Long)

@Database(
    entities = [Session::class, Segment::class, VoiceLine::class, ListeningLine::class,
        RecognitionTask::class, ListeningSummary::class, ImportedAudio::class, MemorySource::class,
        MemoryDimension::class, MemoryRevision::class],
    version = 7,
)
abstract class ArchiveDatabase : RoomDatabase() {
    abstract fun archive(): ArchiveDao
    abstract fun memory(): MemoryDao
}
