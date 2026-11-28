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

@Dao
interface ArchiveDao {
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
    entities = [Session::class, Segment::class, VoiceLine::class, MemorySource::class,
        MemoryDimension::class, MemoryRevision::class],
    version = 3,
)
abstract class ArchiveDatabase : RoomDatabase() {
    abstract fun archive(): ArchiveDao
    abstract fun memory(): MemoryDao
}
