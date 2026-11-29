package app.abrain.memory

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import app.abrain.archive.Session
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.ZoneId

@Entity(tableName = "memory_sources")
data class MemorySource(
    @PrimaryKey val id: String,
    val title: String,
    val day: String,
    val raw: String,
    @androidx.room.ColumnInfo(defaultValue = "0") val importedAt: Long = 0,
)

data class SourceHeader(val ref: String, val title: String, val day: String, val createdAt: Long = 0) {
    val conversation get() = ref.startsWith("v:")
}

@Entity(tableName = "memory_dimensions", indices = [Index(value = ["profile", "name"], unique = true)])
data class MemoryDimension(
    @PrimaryKey val id: String,
    val profile: String,
    val name: String,
    val mode: String,
    val rulesMode: String,
    val criteria: String,
)

@Entity(
    tableName = "memory_revisions",
    primaryKeys = ["dimensionId", "layer", "day", "version"],
    foreignKeys = [
        ForeignKey(entity = MemoryDimension::class, parentColumns = ["id"], childColumns = ["dimensionId"]),
    ],
)
data class MemoryRevision(
    val dimensionId: String,
    val layer: Int,
    val day: String,
    val version: Int,
    val markdown: String,
    val sourceRefs: String,
    val savedAt: Long,
)

internal const val DOCUMENT = "document"
internal const val DAILY = "daily"

internal fun conversationHeader(session: Session): SourceHeader {
    val start = Instant.ofEpochMilli(session.createdAt).atZone(ZoneId.systemDefault())
    return SourceHeader("v:${session.id}", if (session.kind.startsWith("listening")) "倾听记录" else "实时对话",
        start.toLocalDate().toString(), session.createdAt)
}

@Dao
interface MemoryDao {
    @Insert fun insertSource(source: MemorySource)
    @Insert fun insertDimension(dimension: MemoryDimension)
    @Update fun updateDimension(dimension: MemoryDimension)
    @Insert fun saveRevision(revision: MemoryRevision)

    @Query("SELECT 'd:' || id AS ref, title, day, importedAt AS createdAt FROM memory_sources ORDER BY importedAt DESC, id DESC")
    fun imports(): Flow<List<SourceHeader>>

    @Query("DELETE FROM memory_sources WHERE id = :id")
    fun deleteImport(id: String)

    @Query("""DELETE FROM voice_lines WHERE sessionId = :id
        AND EXISTS(SELECT 1 FROM sessions WHERE id = :id AND status IN ('complete', 'interrupted'))""")
    fun deleteConversation(id: String)

    @Query("""DELETE FROM listening_lines WHERE sessionId = :id
        AND EXISTS(SELECT 1 FROM sessions WHERE id = :id AND status IN ('complete', 'interrupted'))""")
    fun deleteListening(id: String)

    @Query("SELECT * FROM memory_sources WHERE id = :id")
    fun source(id: String): MemorySource?

    @Query(
        """SELECT * FROM sessions WHERE status IN ('complete', 'interrupted')
           AND (EXISTS(SELECT 1 FROM voice_lines WHERE sessionId = sessions.id)
                OR EXISTS(SELECT 1 FROM listening_lines WHERE sessionId = sessions.id))
           ORDER BY createdAt DESC, id DESC""",
    )
    fun conversations(): Flow<List<Session>>

    @Query("SELECT * FROM memory_dimensions ORDER BY profile, rowid")
    fun dimensions(): Flow<List<MemoryDimension>>

    @Query("SELECT * FROM memory_dimensions WHERE id = :id")
    fun dimension(id: String): MemoryDimension?

    @Query("SELECT * FROM memory_revisions WHERE dimensionId = :id ORDER BY layer, day DESC, version DESC")
    fun revisions(id: String): List<MemoryRevision>

    @Query(
        """SELECT * FROM memory_revisions WHERE dimensionId = :id AND layer = :layer AND day = :day
           ORDER BY version DESC LIMIT 1""",
    )
    fun latest(id: String, layer: Int, day: String): MemoryRevision?
}
