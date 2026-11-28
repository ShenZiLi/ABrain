package app.abrain.archive

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "sessions")
data class Session(
    @androidx.room.PrimaryKey val id: String,
    val createdAt: Long,
    val status: String = "recording",
    val reason: String? = null,
)

@Entity(
    tableName = "segments",
    primaryKeys = ["sessionId", "sequence"],
    foreignKeys = [
        ForeignKey(entity = Session::class, parentColumns = ["id"], childColumns = ["sessionId"]),
    ],
)
data class Segment(val sessionId: String, val sequence: Int, val startMs: Long, val frames: Int)

@Dao
interface ArchiveDao {
    @Insert fun insertSession(session: Session)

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

@Database(entities = [Session::class, Segment::class], version = 1)
abstract class ArchiveDatabase : RoomDatabase() {
    abstract fun archive(): ArchiveDao
}
